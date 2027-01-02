"""One step of the assistant: the phone's words or tool results in, the model's calls or its answer out.

The server keeps no talk. What a vendor has to see again travels through the phone in a sealed state, and the
ledger knows only how far a talk has come, so each state works once. The instructions and the tools come from
ml/agent.json. A phone can fill their blanks but never word them.
"""
import logging
import re
import secrets
import threading
import time
import unicodedata
from collections import Counter
from contextlib import contextmanager
from datetime import date
from typing import Annotated, Literal

from pydantic import BaseModel, ConfigDict, FailFast, Field

from ml import agent, vendors, wire

from .leaks import leaks, unfold
from .limits import Ledger, Tally, Usage, date_of, micros, resets_in, today, usable
from .seal import Seal
from .sessions import Session

MAX_BODY = 256 * 1024
MAX_STATE = 200 * 1024  # Leaves room for the next tool results.
MAX_REQUEST = 2 * 1024 * 1024  # Records and pages fill a state long before this. Blanks take no room there and stop here.
TTL = 5 * 60  # Counted from the latest moment the reply can leave.
STEPS = {"chat": 12, "daily": 12, "cancel": 60}
AGAIN = 2  # How often the phone may have words after an answer. It asks for a correction twice at most.
MAX_ANSWER = 4_000  # The phone shows no longer answer and asks for a shorter one.
QUESTIONS = 20
DAILY_USD = 0.3
SECONDS = 50  # The phone gives up on a step after 60.
ENOUGH = 20  # The next vendor is not asked with less time than this.
AT_ONCE = 24  # Of the 40 threads that serve requests, so /v1/route keeps answering while models think.
CROWDED = 18  # From here on a phone gets one place, so a few of them cannot take the rest.
EACH = 4  # Places of one phone: a question, the daily look, a cancellation and a step that nobody waits for any more.
# Requests of one phone in a minute, whatever comes of them. What is refused with 422 counts nowhere else and still has to be
# parsed and searched. A question, the daily look and a cancellation at once make about 90, with two seconds for each step.
A_MINUTE = 120
CALLS_A_MINUTE = 30  # Of those, how many may reach a vendor. All of LEAP shares what a vendor takes in a minute.
SEARCH = 3  # Seconds that the search for secrets may take for one phone in a minute. Some texts take far longer than others.
MAX_TEXT = 300_000  # Characters in one request once they are unfolded. "ﷺ" alone becomes eighteen.
FRESH = 0.5  # The part of everyone's day that new installs may use.
FRESH_DAYS = 7  # How long an install is new. With one day, those made just before midnight would have the whole of the next day.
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
    rows: Annotated[list[Annotated[list[Label], Field(min_length=2, max_length=2)]], Field(max_length=30), FailFast()]


class Said(Strict):
    mine: bool
    text: str = Field(max_length=4_000)
    cards: Annotated[list[Card], Field(max_length=12), FailFast()] = []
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
    before: Annotated[list[Said], Field(max_length=6), FailFast()] = []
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
    results: Annotated[list[Result], Field(min_length=1, max_length=64), FailFast()] | None = None
    note: Annotated[str, Field(min_length=1, max_length=1_000, pattern=_SEEN)] | None = None


def shape(body: dict) -> type[Strict]:
    """The one model that a request can only mean. Trying all three would take three times as long."""
    return Next if "state" in body else Cancel if body.get("kind") == "cancel" else Question


# These end by themselves when the day does. The month is asked about once a day.
LIMITS = ("daily_limit", "daily_done", "daily_cost", "monthly_limit")


class Refusal(Exception):
    """An answer without a step. `spent` tells whether it uses up the question or the state: a vendor may charge for the
    request, or will never take it. Free and uncounted, refused words could be sent forever with LEAP's key. `vendor` tells
    that this one company failed, so the next may do better."""

    def __init__(self, status: int, code: str, *, spent: bool = False, vendor: bool = False):
        super().__init__(code)
        self.status, self.code, self.spent, self.vendor = status, code, spent, vendor


def _texts(value):
    if isinstance(value, str):
        yield value
    elif isinstance(value, (dict, list)):
        for part in value.values() if isinstance(value, dict) else value:
            yield from _texts(part)


# What the phone cannot take away again before it measures an answer (plain in AgentRunner.kt): it drops spaces, characters that nobody sees and
# marks like "- " and "**", and "[가게12]" becomes a name.
_unseen = "".join(one for one in map(chr, range(0x10000)) if unicodedata.category(one) == "Cf")
_kept = re.compile(f"\\[가게 ?[0-9]{{1,6}}\\]|[^\\s|:=_*#>•`{_unseen}-]")


def cut(text: str) -> str:
    """An answer that is too long, just long enough for the phone to see that. One that the phone could take for short stays whole, because
    cut it would be shown as if nothing were missing."""
    if len(text) <= MAX_ANSWER:
        return text
    last = next((found for n, found in enumerate(_kept.finditer(text)) if n == MAX_ANSWER), None)
    return text[:last.end()] if last else text


def ceiling(model: vendors.Agent, tokens: int) -> int:
    """The most that one call can cost when its input has at most so many tokens. 1,000 covers what a vendor adds."""
    return micros(model.cost(0, 0, tokens + 1_000, vendors.MAX_AGENT_OUTPUT))


class Assistant:
    def __init__(self, *, ledger: Ledger, secret: bytes, engines: list[tuple[vendors.Model, str]], monthly_usd: float, daily_usd: float = DAILY_USD,
                 everyone_usd: float | None = None, fresh_share: float = FRESH, cancel: bool = False, questions: int = QUESTIONS,
                 editions: dict[str, agent.Edition] | None = None, send=vendors.https, clock=time.monotonic):
        """[engines] are companies with their keys, tried in order for the first step of a talk. [everyone_usd] is for all phones
        in one day. An install that starts anew gets a new day of its own, so without it a few dozen of them end everyone's month,
        and without [fresh_share] everyone's day. [cancel] opens the kind "cancel", which the app does not use yet."""
        self._ledger, self._seal, self._send, self._clock = ledger, Seal(secret), send, clock
        self._engines = {model.key: (model, key) for model, key in engines}
        self._month, self._day, self._questions = micros(monthly_usd), micros(daily_usd), questions
        self._everyone = micros(monthly_usd / 10 if everyone_usd is None else everyone_usd)
        self._fresh, self._cancel = int(self._everyone * fresh_share), cancel
        self._editions = editions or agent.editions()
        self.refusals = Tally()
        # The first three are of this minute: requests, those that went to a vendor, and seconds of searching.
        self._minute, self._came, self._went, self._searched = 0, Counter(), Counter(), Counter()
        self._lock, self._inside, self._places = threading.Lock(), Counter(), Counter()

    def enter(self, install: str, now: float) -> bool:
        """Count one request before its body is read. False when the phone has sent too many in this minute or waits for too many. Otherwise
        it has to leave again. Nothing is kept of the minute before."""
        with self._lock:
            if self._minute != int(now // 60):
                self._minute, self._came, self._went, self._searched = int(now // 60), Counter(), Counter(), Counter()
            self._came[install] += 1
            if self._came[install] > A_MINUTE or self._inside[install] >= EACH:
                return False
            self._inside[install] += 1
            return True

    def leave(self, install: str):
        with self._lock:
            self._inside[install] -= 1
            self._inside += Counter()  # Forgets who has none.

    @contextmanager
    def _place(self, install: str):
        with self._lock:
            taken = self._places.total()
            if taken >= AT_ONCE or self._places[install] >= (1 if taken >= CROWDED else EACH):
                raise Refusal(503, "busy")
            self._places[install] += 1
        try:
            yield
        finally:
            with self._lock:
                self._places[install] -= 1
                self._places += Counter()

    def _search(self, install: str, *texts, said: bool = False):
        """Refuse a request with a secret in it. The time is measured, not the length: what takes long depends on the characters."""
        with self._lock:
            if self._searched[install] > SEARCH:
                raise Refusal(503, "busy")
        started, room = time.thread_time(), MAX_TEXT
        try:
            for text in map(unfold, _texts(list(texts))):
                room -= len(text)
                if room < 0:
                    raise Refusal(413, "too_long")
                if leaks(text, said=said):
                    raise Refusal(422, "private")
        finally:
            with self._lock:
                self._searched[install] += time.thread_time() - started

    def step(self, body: Question | Cancel | Next, session: Session, now: float, gone=lambda: False) -> tuple[int, dict]:
        """The status and the body of the reply. [gone] tells whether the phone has hung up."""
        try:
            with self._place(session.install):
                if self._ledger.closed(session.install, date_of(now), session.ids.values()):
                    raise Refusal(429, "daily_limit")
                return 200, self._next(body, session, now) if isinstance(body, Next) else self._first(body, session, now, gone)
        except Refusal as refusal:
            return refusal.status, {"code": refusal.code, **({"resets_in": resets_in(now)} if refusal.code in LIMITS else {})}

    def _first(self, body: Question | Cancel, session: Session, now: float, gone) -> dict:
        install, day = session.install, date_of(now)
        if body.kind == "cancel" and not self._cancel:
            raise Refusal(422, "invalid")
        edition, order = self._editions.get(body.edition), self._order(body.kind, session.companies)
        if edition is None or not order:  # A new app is the way to consent to another company.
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
            self._search(install, body.service, body.site)
            blanks, before, say = {"site": body.site if body.checked else ""}, [], edition.cancel(body.service)
        else:
            if any(said.mine and not said.text.strip() for said in body.before):
                raise Refusal(422, "invalid")
            blanks, before, say = {"demo": body.demo, "shops": body.shops}, [said.model_dump() for said in body.before], body.say
            self._search(install, before, say, said=True)
        count = "looked" if body.kind == "daily" else "asked"
        if not self._ledger.ask(install, day, count, 1 if body.kind == "daily" else self._questions):
            raise Refusal(429, "daily_done" if body.kind == "daily" else "daily_limit")
        talk = {"kind": body.kind, "edition": body.edition, "today": body.today, "blanks": blanks, "step": 0, "again": 0, "until": now + SECONDS + TTL}
        end, spent, last = self._clock() + SECONDS, False, Refusal(503, "unavailable")
        for n, engine in enumerate(order):
            if n and (end - self._clock() < ENOUGH or gone()):
                break
            talk |= {"id": secrets.token_hex(12), "engine": engine, "tokens": None, "messages": wire.opening(wire.WIRES[engine], before, say)}
            try:
                done = self._call(talk, talk["messages"], session, day, end, started_task=n == 0)
            except Refusal as refusal:
                spent, last = spent or refusal.spent, refusal
                if not refusal.vendor:
                    break  # A limit is in the way of the next company too.
                continue
            self._ledger.begin(talk["id"], talk["until"])
            return self._reply(talk, done, session, day, now)
        if spent:
            raise Refusal(503, "unavailable")
        self._ledger.unask(install, day, count)
        raise last

    def _next(self, body: Next, session: Session, now: float) -> dict:
        talk = self._seal.open(body.state, session.install)
        # One code for every state that cannot go on. The phone asks from the start in each case.
        if talk is None or now >= talk["until"] or talk["edition"] not in self._editions or talk["engine"] not in self._order(talk["kind"], session.companies) \
                or talk["kind"] == "cancel" and not self._cancel:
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
        if talk["step"] >= STEPS[talk["kind"]] or body.say is not None and talk["again"] >= AGAIN:
            raise Refusal(429, "steps")
        self._search(session.install, body.model_dump(exclude={"state"}))
        talk |= {"messages": talk["messages"] + added, "until": now + SECONDS + TTL, "again": talk["again"] + (body.say is not None)}
        if not self._ledger.turn(talk["id"], talk["step"], talk["until"]):
            raise Refusal(409, "state")
        day = date_of(now)
        try:
            done = self._call(talk, added, session, day, self._clock() + SECONDS)
        except Refusal as refusal:
            if not refusal.spent:  # Nothing happened, so the same request may come once more.
                self._ledger.turn_back(talk["id"], talk["step"])
            raise
        return self._reply(talk, done, session, day, now)

    def _order(self, kind: str, companies) -> list[str]:
        """Only the companies that this user consented to."""
        engines = [engine for engine, (vendor, _) in self._engines.items() if vendor.company in companies]
        return engines if kind != "cancel" else sorted(engines, key=lambda engine: self._model(engine, kind).price_out)

    @staticmethod
    def _model(engine: str, kind: str) -> vendors.Agent:
        return vendors.AGENTS[engine][PAGES[engine] if kind == "cancel" else 0]

    def _call(self, talk: dict, added: list[dict], session: Session, day: str, end: float, started_task: bool = False) -> tuple[wire.Step, list[dict]]:
        """Ask the vendor once. The most it can cost is set aside before and replaced by the real cost after."""
        install = session.install
        (vendor, key), model, edition = self._engines[talk["engine"]], self._model(talk["engine"], talk["kind"]), self._editions[talk["edition"]]
        request = wire.dumps(wire.body(
            model, edition.instructions(talk["kind"], date.fromisoformat(talk["today"]), **talk["blanks"]),
            wire.WIRES[vendor.key].tools(edition.tools(talk["kind"])), talk["messages"], vendor.user(session.ids[vendor.company]))).encode()
        if len(request) > MAX_REQUEST:
            raise Refusal(413, "too_long")
        with self._lock:
            if self._went[install] >= CALLS_A_MINUTE:
                raise Refusal(503, "busy")
            self._went[install] += 1
        # No tokenizer makes more tokens than bytes. The vendor has already counted everything up to its last answer.
        most = len(request) if talk["tokens"] is None else min(len(request), talk["tokens"] + len(wire.dumps(added).encode()))
        held = actual = ceiling(model, most)
        fresh = (date.fromisoformat(day) - date.fromisoformat(session.since)).days < FRESH_DAYS
        limit = self._ledger.hold(install, day, held, self._day, self._month, self._everyone, self._fresh if fresh else None)
        if limit == "busy":
            raise Refusal(503, "busy")
        if limit:
            if limit != "day":
                self.refusals.add(logging.WARNING, {"month": "agent monthly cap reached", "everyone": "agent daily cap of everyone reached", "fresh": "agent daily cap of new installs reached"}[limit])
            raise Refusal(503, "monthly_limit") if limit == "month" else Refusal(429, "daily_cost")
        usage = Usage(day, talk["kind"], model.key, started_task)
        started = self._clock()
        try:
            data = wire.ask(vendor, key, request, seconds=end - started, send=self._send)
            used = wire.used(vendor, data)
            # OpenAI reports total input including both cache counts. Negative or inconsistent usage cannot be priced.
            reported = (data.get("usage") or {}).get("input_tokens") if used else None
            if usable(used) and type(reported) is int and (vendor.key != "luna" or sum(used[:3]) == reported):
                usage.tokens = used
                usage.usd = model.cost(*used)
                actual = micros(usage.usd)
            talk["tokens"] = sum(used) if usage.tokens else None
            done = wire.read(vendor, data)
            # The first candidate only. A requested correction belongs to the same task. The phone verifies and approves separately.
            step = done[0]
            terminal = {"chat": {"draft_budget", "review_amounts"}, "daily": {"report_today"}, "cancel": {"finish"}}[talk["kind"]]
            final = (talk["kind"] == "chat" and step.says) or (len(step.calls) == 1 and step.calls[0]["name"] in terminal)
            if final and not talk.get("answered"):
                talk["answered"] = usage.answered = True
        except vendors.VendorError as error:
            usage.unbilled = not error.billed and not usage.tokens
            actual = actual if error.billed else 0
            if not error.declined:
                log.warning("agent failed model=%s step=%d reason=%s", model.key, talk["step"] + 1, error)
                raise Refusal(503, "busy" if error.busy else "unavailable", spent=error.billed or error.refused, vendor=True) from None
            done = wire.Step(stopped="refused"), []  # The same as a refusal in an answer, so the next company does not hear these words either.
        finally:
            self._ledger.release(install, day, held, actual, usage)
        if done[0].stopped == "refused":
            self._ledger.decline(install, day)
        log.info("agent %s model=%s step=%d ms=%d", done[0].stopped or "ok", model.key, talk["step"] + 1, (self._clock() - started) * 1000)
        return done

    def _reply(self, talk: dict, done: tuple[wire.Step, list[dict]], session: Session, day: str, now: float) -> dict:
        step, items = done
        # Both belong to the moment the request came. The phone counts the seconds from when it sent it.
        questions = 0 if self._ledger.closed(session.install, day, ()) else self._questions
        left = {"left": max(questions - self._ledger.asked(session.install, day), 0), "resets_in": resets_in(now)}
        if step.stopped:
            return {"stopped": step.stopped, **left}
        state = self._seal.close({**talk, "step": talk["step"] + 1, "messages": talk["messages"] + items, "waiting": [call["id"] for call in step.calls]}, session.install)
        if step.calls:
            if len(state) > MAX_STATE:
                raise Refusal(413, "too_long")
            return {"state": state, "calls": list(step.calls), **left}
        # An answer that is too long to go on from is still an answer.
        return {"state": state if len(state) <= MAX_STATE else None, "says": cut(step.says), **left}
