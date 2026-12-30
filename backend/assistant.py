"""One step of the assistant: the phone's words or tool results in, the model's calls or its answer out.

The server keeps no talk. What a vendor has to see again travels through the phone in a sealed state, and the
ledger knows only how far a talk has come, so each state works once. The instructions and the tools come from
ml/agent.json. A phone can fill their blanks but never word them.
"""
import logging
import secrets
import threading
import time
from collections import Counter
from contextlib import contextmanager
from datetime import date
from typing import Annotated, Literal

from pydantic import BaseModel, ConfigDict, Field

from ml import agent, vendors, wire

from .leaks import leaks
from .limits import Ledger, micros, resets_in, today
from .seal import Seal

MAX_BODY = 256 * 1024
MAX_STATE = 200 * 1024  # Leaves room for the next tool results.
MAX_REQUEST = 2 * 1024 * 1024  # Records and pages fill a state long before this. Blanks take no room there and stop here.
TTL = 5 * 60  # Counted from the latest moment the reply can leave.
STEPS = {"chat": 12, "daily": 12, "cancel": 60}
QUESTIONS = 20
DAILY_USD = 0.3
SECONDS = 50  # The phone gives up on a step after 60.
ENOUGH = 20  # The next vendor is not asked with less time than this.
AT_ONCE = 24  # Of the 40 threads that serve requests, so /v1/route keeps answering while models think.
EACH = 4  # Places of one phone: a question, the daily look, a cancellation and a step that nobody waits for any more.
# Requests of one phone in a minute, whatever comes of them. What is refused with 422 counts nowhere else and still has to be
# parsed and searched. A question, the daily look and a cancellation at once make about 90, with two seconds for each step.
A_MINUTE = 120
# A web page can hide instructions. Haiku followed them in 0 of 30 tries and Luna in 6 (docs/cancel.md), so OpenAI reads pages
# with its careful model.
PAGES = {"haiku": 0, "luna": 1}
log = logging.getLogger("leap.backend")

_SEEN = r"\S"  # Anthropic refuses a request that has only blanks in one of its texts.
Words = Annotated[str, Field(min_length=1, max_length=4_000, pattern=_SEEN)]
Label = Annotated[str, Field(max_length=300)]


class Strict(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)


class Card(Strict):
    title: Label
    rows: list[Annotated[list[Label], Field(min_length=2, max_length=2)]] = Field(max_length=30)


class Said(Strict):
    mine: bool
    text: str = Field(max_length=4_000)
    cards: list[Card] = Field([], max_length=12)
    state: Label | None = None


class Result(Strict):
    id: str = Field(min_length=1, max_length=200)
    content: str = Field(max_length=16_000)
    failed: bool = False


class First(Strict):
    edition: str = Field(pattern=r"^[0-9a-f]{8}$")
    today: str = Field(pattern=r"^20[0-9]{2}-[0-9]{2}-[0-9]{2}$")


class Question(First):
    kind: Literal["chat", "daily"]
    demo: bool
    shops: bool
    before: list[Said] = Field([], max_length=6)
    say: Words


class Cancel(First):
    """The only free text is a short name, and the server writes the request around it."""
    kind: Literal["cancel"]
    service: str = Field(pattern=r"^[\w .+&()\[\]·:/'!-]{1,40}$")
    site: str = Field(max_length=253, pattern=r"^[a-z0-9가-힣-]+(\.[a-z0-9가-힣-]+)+$")
    checked: bool
    """Whether this is the subscription whose steps were checked, not another one sold at the same site."""


class Next(Strict):
    state: str = Field(min_length=1, max_length=MAX_STATE)
    say: Words | None = None
    results: list[Result] | None = Field(None, min_length=1, max_length=64)
    note: Annotated[str, Field(min_length=1, max_length=1_000, pattern=_SEEN)] | None = None


# These end by themselves when the day does. The month is asked about once a day.
LIMITS = ("daily_limit", "daily_done", "daily_cost", "monthly_limit")


class Refusal(Exception):
    """An answer without a step. `spent` tells whether it uses up the question or the state: a vendor may charge for the
    request, or will never take it. Free and uncounted, refused words could be sent forever with LEAP's key."""

    def __init__(self, status: int, code: str, *, spent: bool = False):
        super().__init__(code)
        self.status, self.code, self.spent = status, code, spent


def _texts(value):
    if isinstance(value, str):
        yield value
    elif isinstance(value, (dict, list)):
        for part in value.values() if isinstance(value, dict) else value:
            yield from _texts(part)


def ceiling(model: vendors.Agent, tokens: int) -> int:
    """The most that one call can cost when its input has at most so many tokens. 1,000 covers what a vendor adds."""
    return micros(model.cost(0, 0, tokens + 1_000, vendors.MAX_AGENT_OUTPUT))


class Assistant:
    def __init__(self, *, ledger: Ledger, secret: bytes, engines: list[tuple[vendors.Model, str]], monthly_usd: float, daily_usd: float = DAILY_USD,
                 everyone_usd: float | None = None, questions: int = QUESTIONS, editions: dict[str, agent.Edition] | None = None, send=vendors.https, clock=time.monotonic):
        """[engines] are companies with their keys, tried in order for the first step of a talk. [everyone_usd] is for all phones
        in one day. An install that starts anew gets a new day of its own, so without it a few dozen of them end everyone's month."""
        self._ledger, self._seal, self._send, self._clock = ledger, Seal(secret), send, clock
        self._engines = {model.key: (model, key) for model, key in engines}
        self._month, self._day, self._questions = micros(monthly_usd), micros(daily_usd), questions
        self._everyone = micros(monthly_usd / 10 if everyone_usd is None else everyone_usd)
        self._editions = editions or agent.editions()
        self._lock, self._places = threading.Lock(), Counter()
        self._minute, self._came = 0, Counter()

    def welcome(self, install: str, now: float) -> bool:
        """Count one request of this minute. False when the phone has sent too many. Nothing is kept of the minute before."""
        with self._lock:
            if self._minute != int(now // 60):
                self._minute, self._came = int(now // 60), Counter()
            self._came[install] += 1
            return self._came[install] <= A_MINUTE

    @contextmanager
    def _place(self, install: str):
        with self._lock:
            if self._places.total() >= AT_ONCE or self._places[install] >= EACH:
                raise Refusal(503, "busy")
            self._places[install] += 1
        try:
            yield
        finally:
            with self._lock:
                self._places[install] -= 1
                self._places += Counter()  # Forgets who has none.

    def step(self, body: Question | Cancel | Next, install: str, now: float) -> tuple[int, dict]:
        """The status and the body of the reply. [install] is the pseudonym of the session."""
        try:
            with self._place(install):
                if any(map(leaks, _texts(body.model_dump(exclude={"state"} if isinstance(body, Next) else None)))):
                    raise Refusal(422, "private")
                return 200, (self._next if isinstance(body, Next) else self._first)(body, install, now)
        except Refusal as refusal:
            return refusal.status, {"code": refusal.code, **({"resets_in": resets_in(now)} if refusal.code in LIMITS else {})}

    def _first(self, body: Question | Cancel, install: str, now: float) -> dict:
        edition = self._editions.get(body.edition)
        if edition is None:
            raise Refusal(409, "edition")
        try:
            behind = (today(now).date() - date.fromisoformat(body.today)).days
        except ValueError:
            raise Refusal(422, "invalid") from None
        if abs(behind) > 1:
            raise Refusal(422, "date")
        if body.kind == "cancel":
            if not body.service.strip():
                raise Refusal(422, "invalid")
            blanks, before, say = {"site": body.site if body.checked else ""}, [], edition.cancel(body.service)
        else:
            if any(said.mine and not said.text.strip() for said in body.before):
                raise Refusal(422, "invalid")
            blanks, before, say = {"demo": body.demo, "shops": body.shops}, [said.model_dump() for said in body.before], body.say
        day, count = today(now).strftime("%Y-%m-%d"), "looked" if body.kind == "daily" else "asked"
        if not self._ledger.ask(install, day, count, 1 if body.kind == "daily" else self._questions):
            raise Refusal(429, "daily_done" if body.kind == "daily" else "daily_limit")
        talk = {"kind": body.kind, "edition": body.edition, "today": body.today, "blanks": blanks, "step": 0, "until": now + SECONDS + TTL}
        end, spent, last = self._clock() + SECONDS, False, Refusal(503, "unavailable")
        for n, engine in enumerate(self._order(body.kind)):
            if n and end - self._clock() < ENOUGH:
                break
            talk |= {"id": secrets.token_hex(12), "engine": engine, "tokens": None, "messages": wire.opening(wire.WIRES[engine], before, say)}
            try:
                done = self._call(talk, talk["messages"], install, day, end)
            except Refusal as refusal:
                spent, last = spent or refusal.spent, refusal
                if refusal.code not in ("busy", "unavailable"):
                    break  # A limit is in the way of the next vendor too.
                continue
            self._ledger.begin(talk["id"], talk["until"])
            return self._reply(talk, done, install, day, now)
        if spent:
            raise Refusal(503, "unavailable")
        self._ledger.unask(install, day, count)
        raise last

    def _next(self, body: Next, install: str, now: float) -> dict:
        talk = self._seal.open(body.state, install)
        # One code for every state that cannot go on. The phone asks from the start in each case.
        if talk is None or now >= talk["until"] or talk["edition"] not in self._editions or talk["engine"] not in self._engines:
            raise Refusal(409, "state")
        words = wire.WIRES[talk["engine"]]
        if talk["waiting"]:
            # A vendor refuses the talk unless every call has its result.
            if body.say is not None or [one.id for one in body.results or []] != talk["waiting"]:
                raise Refusal(422, "invalid")
            if talk["kind"] == "cancel" and body.note is not None:  # The app never hurries a cancellation.
                raise Refusal(422, "invalid")
            added = words.results([one.model_dump() for one in body.results], body.note)
        else:
            if body.say is None or body.results is not None or body.note is not None:
                raise Refusal(422, "invalid")
            if talk["kind"] == "cancel" and body.say != self._editions[talk["edition"]].again:
                raise Refusal(422, "invalid")
            added = [words.message(True, [body.say])]
        if talk["step"] >= STEPS[talk["kind"]]:
            raise Refusal(429, "steps")
        talk |= {"messages": talk["messages"] + added, "until": now + SECONDS + TTL}
        if not self._ledger.turn(talk["id"], talk["step"], talk["until"]):
            raise Refusal(409, "state")
        day = today(now).strftime("%Y-%m-%d")
        try:
            done = self._call(talk, added, install, day, self._clock() + SECONDS)
        except Refusal as refusal:
            if not refusal.spent:  # Nothing happened, so the same request may come once more.
                self._ledger.turn_back(talk["id"], talk["step"])
            raise
        return self._reply(talk, done, install, day, now)

    def _order(self, kind: str) -> list[str]:
        if kind != "cancel":
            return list(self._engines)
        return sorted(self._engines, key=lambda engine: self._model(engine, kind).price_out)

    @staticmethod
    def _model(engine: str, kind: str) -> vendors.Agent:
        return vendors.AGENTS[engine][PAGES[engine] if kind == "cancel" else 0]

    def _call(self, talk: dict, added: list[dict], install: str, day: str, end: float) -> tuple[wire.Step, list[dict]]:
        """Ask the vendor once. The most it can cost is set aside before and replaced by the real cost after."""
        (vendor, key), model, edition = self._engines[talk["engine"]], self._model(talk["engine"], talk["kind"]), self._editions[talk["edition"]]
        request = wire.dumps(wire.body(
            model, edition.instructions(talk["kind"], date.fromisoformat(talk["today"]), **talk["blanks"]),
            wire.WIRES[vendor.key].tools(edition.tools(talk["kind"])), talk["messages"])).encode()
        if len(request) > MAX_REQUEST:
            raise Refusal(413, "too_long")
        # No tokenizer makes more tokens than bytes. The vendor has already counted everything up to its last answer.
        most = len(request) if talk["tokens"] is None else min(len(request), talk["tokens"] + len(wire.dumps(added).encode()))
        held = actual = ceiling(model, most)
        limit = self._ledger.hold(install, day, held, self._day, self._month, self._everyone)
        if limit:
            if limit != "day":
                log.warning("agent monthly cap reached" if limit == "month" else "agent daily cap of everyone reached")
            raise Refusal(503, "monthly_limit") if limit == "month" else Refusal(429, "daily_cost")
        started = self._clock()
        try:
            data = wire.ask(vendor, key, request, seconds=end - started, send=self._send)
            used = wire.used(vendor, data)
            actual = micros(model.cost(*used)) if used else held
            talk["tokens"] = sum(used) if used else None
            done = wire.read(vendor, data)
        except vendors.VendorError as error:
            actual = actual if error.billed else 0
            log.warning("agent failed model=%s step=%d reason=%s", model.key, talk["step"] + 1, error)
            raise Refusal(503, "busy" if error.busy else "unavailable", spent=error.billed or error.refused) from None
        finally:
            self._ledger.release(install, day, held, actual)
        log.info("agent %s model=%s step=%d ms=%d", done[0].stopped or "ok", model.key, talk["step"] + 1, (self._clock() - started) * 1000)
        return done

    def _reply(self, talk: dict, done: tuple[wire.Step, list[dict]], install: str, day: str, now: float) -> dict:
        step, items = done
        # Both belong to the moment the request came. The phone counts the seconds from when it sent it.
        left = {"left": max(self._questions - self._ledger.asked(install, day), 0), "resets_in": resets_in(now)}
        if step.stopped:
            return {"stopped": step.stopped, **left}
        state = self._seal.close({**talk, "step": talk["step"] + 1, "messages": talk["messages"] + items, "waiting": [call["id"] for call in step.calls]}, install)
        if step.calls:
            if len(state) > MAX_STATE:
                raise Refusal(413, "too_long")
            return {"state": state, "calls": list(step.calls), **left}
        # An answer that is too long to go on from is still an answer.
        return {"state": state if len(state) <= MAX_STATE else None, "says": step.says, **left}
