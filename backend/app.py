"""The only server LEAP needs. /v1/route turns a question sentence into three routing codes.

That request cannot carry an amount, a payment or a ledger, because it has no field for one. /v1/agent passes one
step of the assistant between the phone and a model, see assistant.py. What either receives lives in memory for one
request. Nothing here writes it to a log, a file or the database.
"""
import json
import logging
import re
import time
from collections import Counter
from contextlib import asynccontextmanager
from functools import partial
from typing import Annotated, Literal

import anyio
from fastapi import FastAPI, Request, Response
from fastapi.concurrency import run_in_threadpool
from fastapi.responses import JSONResponse
from pydantic import AfterValidator, BaseModel, ConfigDict, Field
from pydantic_core import from_json
from starlette.requests import ClientDisconnect

from ml import routing, vendors

from . import assistant
from .integrity import NotReachable
from .leaks import plain
from .limits import Ledger, Tally, Usage, date_of, micros, resets_in, usable
from .sessions import COMPANIES, TTL, Refused, Session, Sessions

MAX_BODY = 24 * 1024  # A Play Integrity token is several kilobytes. A question is far smaller.
VENDOR_SECONDS = 4
# Of the 40 threads that serve requests, how many may wait for Google at once: for installs that have passed before, for one of those and for
# all others. Anybody can keep the last ones busy, so those that have passed before do not wait for them.
KNOWN_CHECKS, ONE_CHECKS, NEW_CHECKS = 8, 2, 4
FAILURES = 3  # After so many refusals in a day an install that has passed before counts as one that never has. A genuine phone is hardly ever refused.
log = logging.getLogger("leap.backend")

# The phone blocks these first. A modified client must not turn this server into a way out for them.
_private = re.compile(r"[0-9](?:[-. ]?[0-9]){3,}|@|://")


def _different(names: list) -> list:
    if len(set(names)) < len(names):
        raise ValueError
    return names


class SessionRequest(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    install: str = Field(pattern=r"^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$")
    integrity: str = Field(min_length=1, max_length=20_000)
    companies: Annotated[list[Literal[COMPANIES]], Field(min_length=1, max_length=len(COMPANIES)), AfterValidator(_different)]
    """Those that the user consented to."""
    since: str | None = Field(None, max_length=200)
    """What the last session came with. The phone keeps the day of its first session, so that this server need not."""


class Question(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    question: str = Field(min_length=1, max_length=200)


def problem(status: int, code: str, **more) -> JSONResponse:
    return JSONResponse({"code": code, **more}, status)


async def body_of(request: Request) -> bytes:
    try:
        return await request.body()
    except ClientDisconnect:
        return b""  # Nobody waits for the answer to it.


def _modest(value) -> bool:
    """No request has more than seven fields in one object or more than 64 entries in one list."""
    if isinstance(value, (dict, list)):
        return len(value) <= (8 if isinstance(value, dict) else 64) and all(map(_modest, value.values() if isinstance(value, dict) else value))
    return True


def fit(raw: bytes, shape):
    """The body as the model that [shape] gives for it, or None. A list of everything that is wrong with a body can take hundreds of
    times its memory, and anybody can send one. So what is far from a request ends here, and of the rest nothing is asked but whether it fits."""
    try:
        data = from_json(raw, cache_strings="none")  # It would keep short texts for the requests after this one.
        return shape(data).model_validate(data) if isinstance(data, dict) and _modest(data) else None
    except ValueError:  # Also what pydantic raises. Its details are made only when they are read.
        return None


def ceiling(model: vendors.Model, question: str) -> int:
    # UTF-8 bytes are more than any tokenizer produces for this text. 1,000 covers schema overhead.
    size = len((routing.PROMPT + question + json.dumps(routing.SCHEMA)).encode())
    return micros(model.cost(size + 1000, vendors.MAX_OUTPUT))


def create_app(*, sessions: Sessions, ledger: Ledger, engines: list[tuple[vendors.Model, str]], verify,
               monthly_usd: float, daily: int = 20, ask=None, now=time.time, helper: assistant.Assistant | None = None) -> FastAPI:
    """[engines] are tried in order. [verify] raises Refused unless the install is genuine. Without [engines] there is no /v1/route,
    without a [helper] no /v1/agent."""
    ask = ask or partial(vendors.ask, send=partial(vendors.https, timeout=VENDOR_SECONDS), attempts=1)
    cap = micros(monthly_usd)
    refusals = helper.refusals if helper else Tally()
    swept, asking = 0, set()
    checking, failed = Counter(), Counter()  # By the pseudonym of an install that has passed before. The first has None for all others.

    @asynccontextmanager
    async def lifespan(_app):
        yield
        refusals.tell()

    app = FastAPI(docs_url=None, redoc_url=None, openapi_url=None, redirect_slashes=False, lifespan=lifespan)
    app.state.refusals = refusals

    @app.middleware("http")
    async def guard(request: Request, call_next):
        # What was only kept for a day goes with the first request after it, even a health check. Once a minute is enough.
        nonlocal swept
        if swept != int(now() // 60):
            if date_of(swept * 60) != date_of(now()):
                failed.clear()
            swept = int(now() // 60)
            await run_in_threadpool(ledger.sweep, now())
            refusals.tell()
        length = request.headers.get("content-length", "")
        # A body in chunks may have a length next to it that says nothing about its size.
        if request.method == "POST" and (not length.isdecimal() or "transfer-encoding" in request.headers):
            return problem(411, "invalid")
        talking = helper is not None and request.url.path == "/v1/agent"
        if length.isdecimal() and int(length) > (assistant.MAX_BODY if talking else MAX_BODY):
            return problem(413, "too_long" if talking else "invalid")
        # Only this request hears that the phone has hung up. The one that the handlers get is wrapped and does not.
        request.state.gone = request.is_disconnected
        if not talking or request.method != "POST":
            return kept(await call_next(request))
        # Before the body is read. Up to 256 KB have to be parsed even when they are refused afterwards.
        session = who(request)
        if session is None:
            return problem(401, "session")
        if not helper.enter(session.install, now()):
            return problem(503, "busy")
        try:
            request.state.session = session
            return kept(await call_next(request))
        finally:
            helper.leave(session.install)

    def kept(response: Response) -> Response:
        response.headers["Cache-Control"] = "no-store"
        return response

    def who(request: Request) -> Session | None:
        scheme, _, token = request.headers.get("authorization", "").partition(" ")
        return sessions.open(token, now()) if scheme == "Bearer" else None

    def gone(request: Request):
        """Asked from a worker thread, before what the phone sent goes to one more company."""
        return lambda: anyio.from_thread.run(request.state.gone)

    @app.get("/health")
    def health():
        return {"status": "ok"}

    @app.post("/v1/session")
    async def session(request: Request) -> Response:
        body = fit(await body_of(request), lambda _: SessionRequest)
        if body is None:
            return problem(422, "invalid")
        install = sessions.pseudonym(body.install)
        since = sessions.since(body.since, install)
        known = install if since and failed[install] < FAILURES else None
        if checking[known] >= (ONE_CHECKS if known else NEW_CHECKS) or known and checking.total() - checking[None] >= KNOWN_CHECKS:
            refusals.add(logging.WARNING, "session unavailable reason=busy")
            return problem(503, "unavailable")
        checking[known] += 1
        try:
            reply = await run_in_threadpool(admit, body, install, since, known)
        finally:
            checking[known] -= 1
            if not checking[known]:
                del checking[known]
        if known and reply.status_code == 403:
            failed[known] += 1
        return reply

    def admit(body: SessionRequest, install: str, since: str | None, known: str | None) -> Response:
        try:
            verify(body.integrity, body.install, known)
        except Refused as reason:
            # The reason is a fixed word such as "device". It tells a wrong setting from an attack.
            refusals.add(logging.INFO, f"session refused reason={reason}")
            return problem(403, "refused")
        except NotReachable as reason:
            # "limit" is our own, so a larger quota at Google does not end it.
            refusals.add(logging.WARNING, "session unavailable" + (f" reason={reason}" if reason.args else ""))
            return problem(503, "unavailable")
        since = since or date_of(now())
        return JSONResponse({"token": sessions.issue(install, body.companies, since, now()), "expires_in": TTL, "since": sessions.keep(install, since)})

    if engines:
        @app.post("/v1/route")
        async def route(request: Request) -> Response:
            session = who(request)
            if session is None:
                return problem(401, "session")
            body = fit(await body_of(request), lambda _: Question)
            question = body.question.strip() if body else ""
            if not question or _private.search(plain(question)):
                return problem(422, "invalid")
            if session.install in asking:  # The app asks one at a time. More at once would all be on their way before the first refusal counts.
                return problem(503, "busy")
            asking.add(session.install)
            try:
                return await run_in_threadpool(codes, question, session, gone(request))
            finally:
                asking.discard(session.install)

    # In a worker thread, so a slow vendor does not block other requests.
    def codes(question: str, session: Session, gone) -> Response:
        day, install = date_of(now()), session.install
        over = partial(problem, 429, "daily_limit", resets_in=resets_in(now()))
        if ledger.closed(install, day, session.ids.values()):
            return over()
        consented = [(model, key) for model, key in engines if model.company in session.companies]
        if not consented:  # A new app is the way to consent to another company.
            return problem(409, "edition")
        if not ledger.take(install, day, daily):
            return over()
        month = day[:7]
        for n, (model, key) in enumerate(consented):
            if n and gone():
                break
            reserved = ceiling(model, question)
            way = ledger.reserve(month, reserved, cap)
            if way:
                if way == "month":
                    refusals.add(logging.WARNING, "monthly cap reached")
                break
            actual = reserved
            usage = Usage(day, "route", model.key, started=n == 0)
            try:
                answer, seconds = ask(model, key, routing.PROMPT, question, routing.SCHEMA, user=session.ids[model.company])
                if usable((answer.tokens_in, answer.tokens_out)):
                    usage.tokens = (answer.tokens_in, 0, 0, answer.tokens_out)
                    usage.usd = model.cost(answer.tokens_in, answer.tokens_out)
                    actual = micros(usage.usd)
                try:
                    found = routing.parse(answer.text)
                except (ValueError, TypeError):
                    log.warning("route failed model=%s reason=format", model.key)
                    continue
                usage.answered = True
            except vendors.VendorError as error:
                # Count the most it can cost when the vendor may have charged for the failed request.
                usage.unbilled = not error.billed
                actual = reserved if error.billed else 0
                log.warning("route failed model=%s reason=%s", model.key, error)
                if error.declined:  # The next company does not hear these words.
                    ledger.decline(install, day)
                    break
                continue
            finally:
                ledger.settle(month, reserved, actual, usage)
            log.info("route ok model=%s ms=%d", model.key, seconds * 1000)
            return JSONResponse(dict(zip(routing.FIELDS, found)))
        return problem(503, "unavailable")

    if helper is not None:
        @app.post("/v1/agent")
        async def step(request: Request) -> Response:
            return await run_in_threadpool(talk, await body_of(request), request.state.session, gone(request))

    def talk(raw: bytes, session: Session, gone) -> Response:
        body = fit(raw, assistant.shape)
        if body is None:
            return problem(422, "invalid")
        status, reply = helper.step(body, session, now(), gone)
        return JSONResponse(reply, status)

    return app
