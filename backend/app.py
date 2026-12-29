"""The only server LEAP needs. /v1/route turns a question sentence into three routing codes.

That request cannot carry an amount, a payment or a ledger, because it has no field for one. /v1/agent passes one
step of the assistant between the phone and a model, see assistant.py. What either receives lives in memory for one
request. Nothing here writes it to a log, a file or the database.
"""
import json
import logging
import re
import time
from functools import partial

from fastapi import FastAPI, Request, Response
from fastapi.concurrency import run_in_threadpool
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from pydantic import BaseModel, ConfigDict, Field

from ml import routing, vendors

from . import assistant
from .integrity import NotReachable
from .limits import KST, Ledger, micros, today
from .sessions import TTL, Refused, Sessions

MAX_BODY = 24 * 1024  # A Play Integrity token is several kilobytes. A question is far smaller.
VENDOR_SECONDS = 4
log = logging.getLogger("leap.backend")

# The phone blocks these first. A modified client must not turn this server into a way out for them.
_private = re.compile(r"[0-9](?:[-. ]?[0-9]){3,}|@|://")


class SessionRequest(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    install: str = Field(pattern=r"^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$")
    integrity: str = Field(min_length=1, max_length=20_000)


class Question(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    question: str = Field(min_length=1, max_length=200)


def problem(status: int, code: str) -> JSONResponse:
    return JSONResponse({"code": code}, status)


def ceiling(model: vendors.Model, question: str) -> int:
    # UTF-8 bytes are more than any tokenizer produces for this text. 1,000 covers schema overhead.
    size = len((routing.PROMPT + question + json.dumps(routing.SCHEMA)).encode())
    return micros(model.cost(size + 1000, vendors.MAX_OUTPUT))


def create_app(*, sessions: Sessions, ledger: Ledger, engines: list[tuple[vendors.Model, str]], verify,
               monthly_usd: float, daily: int = 20, ask=None, now=time.time, helper: assistant.Assistant | None = None) -> FastAPI:
    """[engines] are tried in order. [verify] raises Refused unless the install is genuine. Without a [helper] there is no /v1/agent."""
    ask = ask or partial(vendors.ask, send=partial(vendors.https, timeout=VENDOR_SECONDS), attempts=1)
    cap = micros(monthly_usd)
    swept = 0
    app = FastAPI(docs_url=None, redoc_url=None, openapi_url=None, redirect_slashes=False)

    @app.exception_handler(RequestValidationError)
    async def invalid(_request, _error):
        return problem(422, "invalid")  # The default body repeats the input.

    @app.middleware("http")
    async def guard(request: Request, call_next):
        # What was only kept for a day goes with the first request after it, even a health check. Once a minute is enough.
        nonlocal swept
        if swept != int(now() // 60):
            swept = int(now() // 60)
            await run_in_threadpool(ledger.sweep, now())
        length = request.headers.get("content-length", "")
        if request.method == "POST" and not length.isdecimal():
            return problem(411, "invalid")
        talking = helper is not None and request.url.path == "/v1/agent"
        if length.isdecimal() and int(length) > (assistant.MAX_BODY if talking else MAX_BODY):
            return problem(413, "too_long" if talking else "invalid")
        if talking and request.method == "POST":
            # Before the body is read. Up to 256 KB have to be parsed even when they are refused afterwards.
            install = who(request)
            if install is None:
                return problem(401, "session")
            if not helper.welcome(install, now()):
                return problem(503, "busy")
            request.state.install = install
        response = await call_next(request)
        response.headers["Cache-Control"] = "no-store"
        return response

    def who(request: Request) -> str | None:
        scheme, _, token = request.headers.get("authorization", "").partition(" ")
        return sessions.install(token, now()) if scheme == "Bearer" else None

    @app.get("/health")
    def health():
        return {"status": "ok"}

    @app.post("/v1/session")
    def session(body: SessionRequest):
        try:
            verify(body.integrity, body.install)
        except Refused as reason:
            # The reason is a fixed word such as "device". It tells a wrong setting from an attack.
            log.info("session refused reason=%s", reason)
            return problem(403, "refused")
        except NotReachable:
            log.warning("session unavailable")
            return problem(503, "unavailable")
        return {"token": sessions.issue(body.install, now()), "expires_in": TTL}

    # Plain functions run in worker threads, so a slow vendor does not block other requests.
    @app.post("/v1/route")
    def route(body: Question, request: Request) -> Response:
        install = who(request)
        if install is None:
            return problem(401, "session")
        question = body.question.strip()
        if not question or _private.search(question):
            return problem(422, "invalid")
        day = today(now())
        if not ledger.take(install, day.strftime("%Y-%m-%d"), daily):
            return problem(429, "daily_limit")
        month = day.strftime("%Y-%m")
        for model, key in engines:
            reserved = ceiling(model, question)
            if not ledger.reserve(month, reserved, cap):
                log.warning("monthly cap reached")
                break
            try:
                answer, seconds = ask(model, key, routing.PROMPT, question, routing.SCHEMA)
            except vendors.VendorError as error:
                # Keep the reservation when the vendor may have charged for the failed request.
                if not error.billed:
                    ledger.settle(month, reserved, 0)
                log.warning("route failed model=%s reason=%s", model.key, error)
                continue
            ledger.settle(month, reserved, micros(model.cost(answer.tokens_in, answer.tokens_out)))
            try:
                codes = routing.parse(answer.text)
            except (ValueError, TypeError):
                log.warning("route failed model=%s reason=format", model.key)
                continue
            log.info("route ok model=%s ms=%d", model.key, seconds * 1000)
            return JSONResponse(dict(zip(routing.FIELDS, codes)))
        return problem(503, "unavailable")

    if helper is not None:
        @app.post("/v1/agent")
        def step(body: assistant.Question | assistant.Cancel | assistant.Next, request: Request) -> Response:
            status, reply = helper.step(body, request.state.install, now())
            return JSONResponse(reply, status)

    return app
