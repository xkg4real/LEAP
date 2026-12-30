import base64
import contextlib
import http.client
import io
import json
import logging
import re
import socket
import subprocess
import sys
import tempfile
import threading
import time
import unittest
import urllib.error
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime
from pathlib import Path
from unittest import mock

import uvicorn
from fastapi.testclient import TestClient

from backend import __main__ as start
from backend import app as backend_app
from backend import integrity
from backend.app import ceiling, create_app
from backend.integrity import GoogleAccess, NotReachable, PlayIntegrity
from backend.limits import KST, Ledger, micros
from backend.sessions import MAX_AGE, TTL, Refused, Sessions, check_verdict, digest, request_hash
from ml import vendors

INSTALL = "0f8fad5b-d9cb-469f-a165-70867728950e"
OTHER = "7c9e6679-7425-40de-944b-e07fc1f90ae7"
NOON = datetime(2026, 12, 24, 12, tzinfo=KST).timestamp()
QUESTION = "넷플 저번에 얼마 나갔더라"
LUNA, HAIKU = vendors.MODELS["luna"], vendors.MODELS["haiku"]
GOOD = '{"intent": "SUBSCRIPTIONS", "service": "netflix", "period": "last_month"}'


BOTH = ["anthropic", "openai"]


def entry(install=INSTALL, integrity="genuine", companies=BOTH, **more):
    """What the phone sends for a session."""
    return {"install": install, "integrity": integrity, "companies": companies, **more}


def verify(integrity, install, known):
    if integrity == "outage":
        raise NotReachable
    if integrity != "genuine":
        raise Refused("test")


class Vendor:
    """Answers or fails as told, and remembers exactly what it was sent."""

    def __init__(self, *replies):
        self.replies, self.sent, self.users, self.lock = list(replies), [], [], threading.Lock()

    def __call__(self, model, key, system, question, schema, user):
        with self.lock:
            self.sent.append((model.key, question))
            self.users.append((model.key, user))
            reply = self.replies.pop(0) if len(self.replies) > 1 else self.replies[0]
        if isinstance(reply, Exception):
            raise reply
        return vendors.Answer(reply, 1100, 22), 0.2


@contextlib.contextmanager
def served(app):
    """The app behind a real port. Only a real connection can be hung up."""
    server = uvicorn.Server(uvicorn.Config(app, log_level="critical", access_log=False))
    with socket.create_server(("127.0.0.1", 0)) as door:
        worker = threading.Thread(target=server.run, kwargs={"sockets": [door]})
        worker.start()
        try:
            while not server.started:
                time.sleep(0.01)
            yield door.getsockname()[1]
        finally:
            server.should_exit = True
            worker.join(20)


def raw(path: str, body: bytes, headers=()) -> bytes:
    lines = [f"POST {path} HTTP/1.1", "Host: leap", "Content-Type: application/json", f"Content-Length: {len(body)}", *(f"{name}: {value}" for name, value in dict(headers).items())]
    return "\r\n".join(lines).encode() + b"\r\n\r\n" + body


class BackendTest(unittest.TestCase):
    def setUp(self):
        self.folder = tempfile.TemporaryDirectory()
        self.addCleanup(self.folder.cleanup)
        self.path = str(Path(self.folder.name) / "limits.db")
        self.time = NOON

    def open(self, vendor=None, *, usd=1.0, daily=20, engines=None, verify=verify):
        self.vendor = vendor or Vendor(GOOD)
        self.ledger = Ledger(self.path)
        app = create_app(sessions=Sessions(b"s" * 32), ledger=self.ledger, verify=verify, monthly_usd=usd, daily=daily,
                         engines=engines or [(LUNA, "key-one"), (HAIKU, "key-two")], ask=self.vendor, now=lambda: self.time)
        return TestClient(app)

    def token(self, client, install=INSTALL, **more):
        reply = client.post("/v1/session", json=entry(install, **more))
        self.assertEqual(200, reply.status_code)
        return reply.json()["token"]

    def ask(self, client, token, question=QUESTION, **extra):
        return client.post("/v1/route", json={"question": question, **extra}, headers={"Authorization": f"Bearer {token}"})

    def test_a_question_becomes_three_codes_and_nothing_else(self):
        client = self.open()
        reply = self.ask(client, self.token(client))
        self.assertEqual({"intent": "SUBSCRIPTIONS", "service": "netflix", "period": "last_month"}, reply.json())
        self.assertEqual("no-store", reply.headers["cache-control"])
        self.assertEqual([("luna", QUESTION)], self.vendor.sent)

    def test_there_is_no_field_for_an_amount_or_a_record(self):
        client = self.open()
        token = self.token(client)
        for extra in ({"amount": 13500}, {"payments": []}, {"install": INSTALL}):
            self.assertEqual(422, self.ask(client, token, **extra).status_code)
        self.assertEqual([], self.vendor.sent)

    def test_private_text_is_refused_without_echo_or_vendor_call(self):
        client = self.open()
        token = self.token(client)
        for text in ("카드 1234-5678-9012 결제", "계좌 110 234 567890", "me@example.com 문의", "https://a.b 열어", "가" * 201, " "):
            reply = self.ask(client, token, text)
            self.assertEqual({"code": "invalid"}, reply.json(), text)
        self.assertEqual([], self.vendor.sent)
        self.assertEqual(200, self.ask(client, token, "12월 구독료 30일 전보다 늘었어?").status_code)

    def test_the_question_never_reaches_a_log_or_the_disk(self):
        with self.assertLogs(level=logging.DEBUG) as logs:
            client = self.open(Vendor(vendors.VendorError("HTTP 500"), GOOD))
            token = self.token(client)
            self.assertEqual(200, self.ask(client, token).status_code)
            self.ask(client, token, "비밀 1234567")
        written = "\n".join(logs.output) + repr([vars(r) for r in logs.records])
        disk = b"".join(p.read_bytes() for p in Path(self.folder.name).iterdir())
        for secret in (QUESTION, "비밀", INSTALL, token, "key-one", "key-two"):
            self.assertNotIn(secret, written)
            self.assertNotIn(secret.encode(), disk)
        self.assertIn("route ok model=haiku", written)

    def test_sessions_expire_and_cannot_be_forged_or_shared(self):
        client = self.open()
        token = self.token(client)
        expires, install, companies, since, signature = token.split(".")
        for bad in ("", "a.b.c", token + "x", f"{int(expires) + 999}.{install}.{companies}.{since}.{signature}", f"{expires}.{install}x.{companies}.{since}.{signature}",
                    f"{expires}.{install}.openai.{since}.{signature}", f"{expires}.{install}.{companies}.2026-01-01.{signature}", "가.나.다", f"{expires}.{install}.{signature}"):
            reply = client.post("/v1/route", json={"question": QUESTION}, headers={"Authorization": f"Bearer {bad}".encode()})
            self.assertEqual(401, reply.status_code, bad)
        self.assertEqual(401, client.post("/v1/route", json={"question": QUESTION}).status_code)
        self.time += TTL
        self.assertEqual(401, self.ask(client, token).status_code)
        self.assertEqual(403, client.post("/v1/session", json=entry(integrity="copied")).status_code)
        self.assertEqual(422, client.post("/v1/session", json=entry("x")).status_code)
        self.assertEqual([], self.vendor.sent)

    def test_a_refused_install_and_an_outage_get_different_answers(self):
        client = self.open()
        for integrity, expected in (("forged", (403, "refused")), ("outage", (503, "unavailable"))):
            reply = client.post("/v1/session", json=entry(integrity=integrity))
            self.assertEqual(expected, (reply.status_code, reply.json()["code"]))

    def test_the_daily_limit_is_per_install_survives_a_restart_and_resets_in_korean_time(self):
        client = self.open(daily=2)
        token = self.token(client)
        self.assertEqual([200, 200, 429], [self.ask(client, token).status_code for _ in range(3)])
        # A new session of the same install does not reset the count. Another install has its own.
        self.assertEqual({"code": "daily_limit", "resets_in": 43_200}, self.ask(client, self.token(client)).json())
        self.assertEqual(200, self.ask(client, self.token(client, OTHER)).status_code)
        client = self.open(daily=2)
        self.assertEqual(429, self.ask(client, self.token(client)).status_code)
        self.time = datetime(2026, 12, 25, 0, 0, 1, tzinfo=KST).timestamp()
        self.assertEqual(200, self.ask(client, self.token(client)).status_code)
        rows = self.ledger._db.execute("SELECT day FROM calls").fetchall()
        self.assertEqual([("2026-12-25",)], rows)

    def test_parallel_questions_cannot_pass_the_monthly_cap(self):
        one = ceiling(LUNA, QUESTION)
        ledger = Ledger(self.path)
        with ThreadPoolExecutor(16) as pool:
            taken = list(pool.map(lambda _: ledger.reserve("2026-12", one, one * 5), range(40)))
        self.assertEqual((5, 35), (taken.count(""), taken.count("busy")))
        self.assertEqual((0, one * 5), (ledger.spent("2026-12"), ledger.held("2026-12")))
        # A second process on the same file sees the same total.
        self.assertEqual("busy", Ledger(self.path).reserve("2026-12", one, one * 5))
        self.assertEqual("", ledger.reserve("2027-01", one, one * 5))
        # Only what is spent ends a month.
        ledger.settle("2026-12", one * 5, one * 5)
        self.assertEqual("month", ledger.reserve("2026-12", one, one * 5))

    def test_the_cap_stops_calls_and_real_cost_replaces_the_reservation(self):
        client = self.open(usd=ceiling(LUNA, QUESTION) * 1.5 / 1e6)
        token = self.token(client)
        self.assertEqual(200, self.ask(client, token).status_code)
        self.assertEqual(micros(LUNA.cost(1100, 22)), self.ledger.spent("2026-12"))
        while (reply := self.ask(client, token)).status_code == 200:
            self.assertLess(len(self.vendor.sent), 19)
        self.assertEqual((503, {"code": "unavailable"}), (reply.status_code, reply.json()))
        self.assertLessEqual(self.ledger.spent("2026-12"), micros(ceiling(LUNA, QUESTION) * 1.5 / 1e6))

    def test_the_second_model_answers_when_the_first_fails(self):
        for failure in (vendors.VendorError("HTTP 500"), "분류할 수 없습니다", '{"intent": "PAY", "service": "none", "period": "none"}'):
            client = self.open(Vendor(failure, GOOD))
            self.assertEqual(200, self.ask(client, self.token(client)).status_code)
            self.assertEqual(["luna", "haiku"], [name for name, _ in self.vendor.sent])
        client = self.open(Vendor(vendors.VendorError("연결 실패")))
        self.assertEqual((503, {"code": "unavailable"}), (lambda r: (r.status_code, r.json()))(self.ask(client, self.token(client))))

    def test_only_a_request_that_may_be_billed_keeps_its_reservation(self):
        client = self.open(Vendor(vendors.VendorError("HTTP 500")), engines=[(LUNA, "k")])
        self.ask(client, self.token(client))
        self.assertEqual(0, self.ledger.spent("2026-12"))
        client = self.open(Vendor(vendors.VendorError("시간 초과", billed=True)), engines=[(LUNA, "k")])
        self.ask(client, self.token(client))
        self.assertEqual(ceiling(LUNA, QUESTION), self.ledger.spent("2026-12"))

    # ---- What the user consented to ----

    def test_a_session_says_which_companies_the_user_consented_to(self):
        client = self.open()
        for companies in ([], ["google"], ["OpenAI"], ["openai", "openai"], ["openai", "anthropic", "openai"], "openai", None):
            self.assertEqual(422, client.post("/v1/session", json=entry(companies=companies)).status_code, companies)
        self.assertEqual(422, client.post("/v1/session", json={"install": INSTALL, "integrity": "genuine"}).status_code)
        for companies, asked in ((["openai"], ["luna"]), (["anthropic"], ["haiku"]), (["anthropic", "openai"], ["luna", "haiku"])):
            client = self.open(Vendor(vendors.VendorError("HTTP 500")))
            self.assertEqual(503, self.ask(client, self.token(client, companies=companies)).status_code)
            self.assertEqual(asked, [name for name, _ in self.vendor.sent])

    def test_a_server_without_a_consented_company_asks_for_a_new_app(self):
        client = self.open(engines=[(LUNA, "k")])
        reply = self.ask(client, self.token(client, companies=["anthropic"]))
        self.assertEqual((409, {"code": "edition"}), (reply.status_code, reply.json()))
        self.assertEqual([], self.vendor.sent)
        self.assertEqual(0, self.ledger._db.execute("SELECT COUNT(*) FROM calls").fetchone()[0])

    def test_the_phone_keeps_the_day_of_its_first_session(self):
        client = self.open()
        first = client.post("/v1/session", json=entry()).json()
        self.assertEqual({"token", "expires_in", "since"}, first.keys())
        self.assertLessEqual(len(first["since"]), 200)
        since = lambda token: Sessions(b"s" * 32).open(token, self.time).since
        self.assertEqual("2026-12-24", since(first["token"]))
        other = client.post("/v1/session", json=entry(OTHER)).json()
        self.time += 5 * 86_400
        later = client.post("/v1/session", json=entry(since=first["since"])).json()
        self.assertEqual((first["since"], "2026-12-24"), (later["since"], since(later["token"])))
        # Without it, or with one that this server did not write for this install, it is the first session.
        forged = "2020-01-01" + first["since"][10:]
        for text in (None, "", "x", "가", forged, first["since"] + "x", other["since"], "." * 200):
            new = client.post("/v1/session", json=entry(since=text)).json()
            self.assertEqual("2026-12-29", since(new["token"]), text)
            self.assertNotEqual(first["since"], new["since"])
        self.assertEqual(422, client.post("/v1/session", json=entry(since="x" * 201)).status_code)
        disk = b"".join(p.read_bytes() for p in Path(self.folder.name).iterdir())
        self.assertNotIn(b"2026-12-24", disk)

    def test_only_an_install_that_brings_its_first_day_is_a_known_one(self):
        asked = []
        app = create_app(sessions=Sessions(b"s" * 32), ledger=Ledger(":memory:"), verify=lambda *told: asked.append(told), monthly_usd=1, engines=[], now=lambda: self.time)
        client = TestClient(app)
        since = client.post("/v1/session", json=entry()).json()["since"]
        client.post("/v1/session", json=entry(since=since))
        client.post("/v1/session", json=entry(OTHER, since=since))
        self.assertEqual([("genuine", INSTALL, None), ("genuine", INSTALL, Sessions(b"s" * 32).pseudonym(INSTALL)), ("genuine", OTHER, None)], asked)

    def test_each_company_gets_its_own_number_for_a_user(self):
        client = self.open(Vendor(vendors.VendorError("HTTP 500")))
        for install in (INSTALL, INSTALL, OTHER):
            self.ask(client, self.token(client, install))
        users = self.vendor.users
        self.assertEqual(["luna", "haiku"] * 3, [name for name, _ in users])
        self.assertEqual(users[:2], users[2:4])
        self.assertEqual(4, len(set(users)))
        for _, number in users:
            self.assertRegex(number, "^[0-9a-f]{32}$")
            self.assertNotIn(number, (self.token(client).split(".")[1], INSTALL.replace("-", "")))

    # ---- Words that a company refuses, and users that it names ----

    def test_refused_words_go_to_no_other_company_and_three_of_them_end_the_day(self):
        no = vendors.VendorError("거절", billed=True, declined=True)
        client = self.open(Vendor(no))
        token = self.token(client)
        for _ in range(3):
            self.assertEqual((503, {"code": "unavailable"}), (lambda r: (r.status_code, r.json()))(self.ask(client, token)))
        self.assertEqual(["luna"] * 3, [name for name, _ in self.vendor.sent])
        self.vendor.replies = [GOOD]
        self.assertEqual((429, {"code": "daily_limit", "resets_in": 43_200}), (lambda r: (r.status_code, r.json()))(self.ask(client, token)))
        self.assertEqual(200, self.ask(client, self.token(client, OTHER)).status_code)
        self.time += 43_200
        self.assertEqual(200, self.ask(client, self.token(client)).status_code)

    def test_a_cut_answer_still_goes_to_the_next_company(self):
        client = self.open(Vendor(vendors.VendorError("잘린 답", billed=True), GOOD))
        self.assertEqual(200, self.ask(client, self.token(client)).status_code)
        self.assertEqual(["luna", "haiku"], [name for name, _ in self.vendor.sent])

    def test_one_install_asks_one_question_at_a_time(self):
        # All of a day's questions at once would reach the company before the first refusal of them counts.
        gate, sent = threading.Event(), []

        def refuse(model, *_, user):
            sent.append(user)
            gate.wait(5)
            raise vendors.VendorError("거절", billed=True, declined=True)
        with self.open(refuse) as client, ThreadPoolExecutor(20) as pool:
            token, other = self.token(client), self.token(client, OTHER)
            replies = [pool.submit(self.ask, client, token) for _ in range(20)]
            until = time.monotonic() + 5
            while sum(one.done() for one in replies) < 19:
                self.assertLess(time.monotonic(), until)
                time.sleep(0.01)
            self.assertEqual({(503, "busy")}, {(one.result().status_code, one.result().json()["code"]) for one in replies if one.done()})
            replies.append(pool.submit(self.ask, client, other))
            while len(sent) < 2:
                self.assertLess(time.monotonic(), until)
                time.sleep(0.01)
            gate.set()
            self.assertEqual(2, len(set(sent)))
            self.assertEqual({(503, "unavailable"), (503, "busy")}, {(one.result().status_code, one.result().json()["code"]) for one in replies})
            # Those that were turned away do not count, and the next one goes through.
            self.assertEqual([503, 503, 429], [self.ask(client, token).status_code for _ in range(3)])
        self.assertEqual(4, len(sent))

    def command(self, *argv, path=None):
        with mock.patch.dict("os.environ", {"LEAP_DATABASE": self.path if path is None else path}, clear=True), mock.patch.object(start.time, "time", lambda: self.time), \
                contextlib.redirect_stdout(io.StringIO()) as output, contextlib.redirect_stderr(io.StringIO()) as errors:
            return start.main(list(argv)), output.getvalue() + errors.getvalue()

    def test_the_operator_can_stop_the_user_that_a_company_names(self):
        for at in (0, 1):  # Either company may name the same user.
            self.time = NOON
            client = self.open(Vendor(vendors.VendorError("HTTP 500")))
            self.ask(client, self.token(client))
            number = self.vendor.users[at][1]
            self.assertEqual(0, self.command("--block", number, "--days", "2")[0])
            for _ in range(2):
                reply = self.ask(client, self.token(client))
                self.assertEqual((429, "daily_limit"), (reply.status_code, reply.json()["code"]))
                self.assertIn(reply.json()["resets_in"], range(1, 86_401))
                self.time += 86_400
            self.assertEqual(2, len(self.vendor.sent))
            self.assertEqual([(number, "2026-12-26")], self.ledger._db.execute("SELECT * FROM blocked").fetchall())
            self.vendor.replies = [GOOD]
            self.assertEqual(200, self.ask(client, self.token(client)).status_code)
            self.time += 60
            client.get("/health")
            self.assertEqual([], self.ledger._db.execute("SELECT * FROM blocked").fetchall())
            # Without --days it is a month, and it can be taken back.
            self.command("--block", number)
            self.assertEqual([("2027-01-25",)], self.ledger._db.execute("SELECT until FROM blocked").fetchall())
            self.assertEqual(200, self.ask(client, self.token(client, OTHER)).status_code)
            self.assertEqual(429, self.ask(client, self.token(client)).status_code)
            self.assertIn("풀었", self.command("--unblock", number)[1])
            self.assertIn("막혀 있지 않은", self.command("--unblock", number)[1])
            self.assertEqual(200, self.ask(client, self.token(client)).status_code)
            self.ledger._db.executescript("DELETE FROM calls; DELETE FROM days")

    def test_a_block_needs_a_number_a_file_and_days_that_the_terms_allow(self):
        self.open()
        for argv in (("--block", "x"), ("--block", ""), ("--block", "A" * 32), ("--unblock", "0" * 31)):
            self.assertEqual(2, self.command(*argv)[0], argv)
        missing = str(Path(self.folder.name, "other.db"))
        for path in ("", missing):
            self.assertEqual(2, self.command("--block", "0" * 32, path=path)[0])
        self.assertFalse(Path(missing).exists())
        for argv in (("--block", "0" * 32, "--days", "0"), ("--block", "0" * 32, "--days", "31"), ("--unblock", "0" * 32, "--days", "3"), ("--days", "3")):
            with self.assertRaises(SystemExit), contextlib.redirect_stderr(io.StringIO()):
                self.command(*argv)

    def test_the_next_company_is_not_asked_when_the_phone_has_hung_up(self):
        for hung_up in (True, False):
            gate, sent = threading.Event(), []

            def ask(model, *_, user):
                sent.append(model.key)
                gate.wait(5)
                raise vendors.VendorError("HTTP 500")
            app = create_app(sessions=Sessions(b"s" * 32), ledger=Ledger(self.path), verify=verify, monthly_usd=1, engines=[(LUNA, "k"), (HAIKU, "k")], ask=ask, now=lambda: self.time)
            token = TestClient(app).post("/v1/session", json=entry()).json()["token"]
            with served(app) as port, socket.create_connection(("127.0.0.1", port), 5) as phone:
                phone.sendall(raw("/v1/route", json.dumps({"question": QUESTION}).encode(), {"Authorization": f"Bearer {token}"}))
                while not sent:
                    time.sleep(0.01)
                if hung_up:
                    phone.close()
                    time.sleep(0.3)
                gate.set()
                if not hung_up:
                    self.assertIn(b"503", phone.recv(100))
            self.assertEqual(["luna"] if hung_up else ["luna", "haiku"], sent)

    # ---- Money that is set aside ----

    def test_what_was_set_aside_when_the_server_stopped_counts_as_spent(self):
        ledger = Ledger(self.path)
        ledger.reserve("2026-12", 100, 1_000)
        ledger.hold("a", "2026-12-24", 300, 1_000, 1_000)
        ledger.release("a", "2026-12-24", 100, 10)
        # Neither a second program nor the command that blocks a user may do this while calls are on their way.
        Ledger(self.path)
        self.assertEqual((0, 100), (ledger.spent("2026-12"), ledger.held("2026-12")))
        ledger = Ledger(self.path)
        ledger.carry()
        self.assertEqual((100, 0), (ledger.spent("2026-12"), ledger.held("2026-12")))
        self.assertEqual((210, 0), (ledger.spent("2026-12 agent"), ledger.held("2026-12 agent")))
        self.assertEqual([(210, 0)], ledger._db.execute("SELECT micros, held FROM days").fetchall())

    # ---- Requests that nobody has asked for ----

    def test_reasons_for_refusals_are_counted_in_one_line_a_minute(self):
        with self.assertLogs("leap.backend", logging.INFO) as logs:
            client = self.open()
            for integrity, times in (("forged", 40), ("outage", 30)):
                for _ in range(times):
                    client.post("/v1/session", json=entry(integrity=integrity))
            self.assertEqual([], logs.output)
            self.time += 60
            client.get("/health")
            client.get("/health")
        self.assertEqual(["INFO:leap.backend:session refused reason=test n=40", "WARNING:leap.backend:session unavailable n=30"], logs.output)
        # Those of the last minute are told when the server stops.
        with self.assertLogs("leap.backend", logging.INFO) as logs, self.open() as client:
            client.post("/v1/session", json=entry(integrity="forged"))
        self.assertEqual(["INFO:leap.backend:session refused reason=test n=1"], logs.output)

    def test_the_limit_of_this_server_is_not_logged_as_an_outage_of_google(self):
        def down(*_):
            raise OSError
        with self.assertLogs("leap.backend", logging.INFO) as logs, self.open(verify=PlayIntegrity("a.b", CERT, lambda: "access", send=down, now=lambda: self.time)) as client:
            self.assertEqual({503}, {client.post("/v1/session", json=entry()).status_code for _ in range(integrity.NEW_A_MINUTE + 5)})
        self.assertEqual(["WARNING:leap.backend:session unavailable n=60", "WARNING:leap.backend:session unavailable reason=limit n=5"], logs.output)

    def test_what_uvicorn_turns_away_is_counted_too(self):
        refusals, logger = backend_app.Tally(), logging.getLogger("leap.test.uvicorn")
        logger.addFilter(start.Grouped(refusals))
        with self.assertLogs(logger) as logs:
            for _ in range(5):
                logger.warning("Exceeded concurrency limit.")
            logger.error("kept")
        self.assertEqual(["ERROR:leap.test.uvicorn:kept"], logs.output)
        with self.assertLogs("leap.backend") as logs:
            refusals.tell()
        self.assertEqual(["WARNING:leap.backend:Exceeded concurrency limit. n=5"], logs.output)

    def test_only_a_few_sessions_wait_for_google_at_once(self):
        gate, waiting = threading.Event(), []

        def slow(integrity, install, known):
            if integrity == "slow":
                waiting.append(known)
                gate.wait(5)
        installs = [f"0f8fad5b-d9cb-469f-a165-{n:012d}" for n in range(8)]
        app = create_app(sessions=Sessions(b"s" * 32), ledger=Ledger(":memory:"), verify=slow, monthly_usd=1, engines=[])
        with TestClient(app) as client, ThreadPoolExecutor(60) as pool:
            def crowd(size, expected, **more):
                """[size] requests at once, of which [expected] wait and all others are turned away."""
                before = len(waiting)
                replies = [pool.submit(client.post, "/v1/session", json=entry(integrity="slow", **more)) for _ in range(size)]
                until = time.monotonic() + 5
                while len(waiting) < before + expected or sum(one.done() for one in replies) < size - expected:
                    self.assertLess(time.monotonic(), until)
                    time.sleep(0.01)
                self.assertEqual({(503, "unavailable")} if expected < size else set(), {(one.result().status_code, one.result().json()["code"]) for one in replies if one.done()})
                return replies
            since = {install: client.post("/v1/session", json=entry(install)).json()["since"] for install in installs}
            replies = crowd(20, 4)
            # Nobody else waits for them, least of all an install that has passed before.
            self.assertEqual(200, client.get("/health").status_code)
            for install in installs:
                self.assertEqual(200, client.post("/v1/session", json=entry(install, since=since[install])).status_code)
            # One of those cannot take the places of the others either.
            replies += crowd(5, 2, install=installs[0], since=since[installs[0]])
            for install in installs[1:7]:
                replies += crowd(1, 1, install=install, since=since[install])
            replies += crowd(1, 0, install=installs[7], since=since[installs[7]])
            self.assertEqual(8, len([known for known in waiting if known]))
            gate.set()
            self.assertEqual([200] * 12 + [503] * 20, sorted(one.result().status_code for one in replies))
            for more in ({}, {"install": installs[0], "since": since[installs[0]]}):
                self.assertEqual(200, client.post("/v1/session", json=entry(integrity="slow", **more)).status_code)

    def test_an_install_that_keeps_failing_loses_its_share_until_tomorrow(self):
        asked = []

        def told(integrity, install, known):
            asked.append(known)
            verify(integrity, install, known)
        client = TestClient(create_app(sessions=Sessions(b"s" * 32), ledger=Ledger(":memory:"), verify=told, monthly_usd=1, engines=[], now=lambda: self.time))
        since = client.post("/v1/session", json=entry()).json()["since"]
        other = client.post("/v1/session", json=entry(OTHER)).json()["since"]
        known, asked[:] = Sessions(b"s" * 32).pseudonym(INSTALL), []
        # An outage is not a failure of the phone, and what comes without the text says nothing about this install.
        for integrity, more, status in (("outage", {"since": since}, 503), ("forged", {}, 403)):
            for _ in range(5):
                self.assertEqual(status, client.post("/v1/session", json=entry(integrity=integrity, **more)).status_code)
        for _ in range(5):
            self.assertEqual(403, client.post("/v1/session", json=entry(integrity="forged", since=since)).status_code)
            self.time += 60
        self.assertEqual([known] * 5 + [None] * 5 + [known] * 3 + [None] * 2, asked)
        # It is asked about with the new installs now, and keeps its first day. The others notice nothing.
        reply = client.post("/v1/session", json=entry(since=since))
        self.assertEqual((200, since), (reply.status_code, reply.json()["since"]))
        client.post("/v1/session", json=entry(OTHER, since=other))
        self.assertEqual([None, Sessions(b"s" * 32).pseudonym(OTHER)], asked[-2:])
        self.time = datetime(2026, 12, 25, tzinfo=KST).timestamp()
        client.post("/v1/session", json=entry(since=since))
        self.assertEqual(known, asked[-1])

    def test_collected_installs_with_made_up_tokens_do_not_use_up_the_google_quota(self):
        came, sessions = [], Sessions(b"s" * 32)

        def google(url, headers, body):
            came.append(self.time)
            raise urllib.error.HTTPError(url, 400, "bad", {}, io.BytesIO(b"{}"))
        client = TestClient(create_app(sessions=sessions, ledger=Ledger(":memory:"), monthly_usd=1, engines=[], now=lambda: self.time,
                                       verify=PlayIntegrity("a.b", CERT, lambda: "access", send=google, now=lambda: self.time)))
        installs = [f"0f8fad5b-d9cb-469f-a165-{n:012d}" for n in range(50)]
        since = {install: sessions.keep(sessions.pseudonym(install), "2026-12-01") for install in installs}
        with mock.patch.object(integrity, "NEW_A_DAY", 100):  # 6,000 would take this test too long.
            for _ in range(10):
                for install in installs:
                    client.post("/v1/session", json=entry(install, "made-up", since=since[install]))
                self.time += 3_600
        self.assertEqual(50 * 3 + 100, len(came))
        self.assertLess(50 * backend_app.FAILURES + integrity.NEW_A_DAY, 10_000)

    def test_short_texts_are_not_kept_for_the_next_request(self):
        body = json.dumps({"question": "우울증 약값"}, ensure_ascii=False).encode()
        first, second = (backend_app.fit(body, lambda _: backend_app.Question).question for _ in range(2))
        self.assertEqual("우울증 약값", first)
        self.assertIsNot(first, second)

    def test_a_length_that_says_nothing_about_the_body_is_not_believed(self):
        with served(self.open().app) as port, socket.create_connection(("127.0.0.1", port), 5) as guest:
            guest.sendall(b"POST /v1/session HTTP/1.1\r\nHost: leap\r\nContent-Length: 2\r\nTransfer-Encoding: chunked\r\n\r\n")
            self.assertIn(b"411", guest.recv(100))

    def test_wide_digits_and_hidden_characters_do_not_hide_an_account_number(self):
        client = self.open()
        token = self.token(client)
        for text in ("계좌 １１０２３４５６７８９０", "계좌 ①②③④⑤⑥", "me＠example.com", "1\u200b2\u200b3\u200b4\u200b5", "110–234–567890"):
            self.assertEqual({"code": "invalid"}, self.ask(client, token, text).json(), text)
        self.assertEqual([], self.vendor.sent)
        self.assertEqual(200, self.ask(client, token, "１２월 ㈜넷플 얼마…").status_code)
        self.assertEqual([("luna", "１２월 ㈜넷플 얼마…")], self.vendor.sent)

    def test_without_models_for_questions_there_is_no_route(self):
        app = create_app(sessions=Sessions(b"s" * 32), ledger=Ledger(":memory:"), verify=verify, monthly_usd=0, engines=[])
        self.assertEqual(404, TestClient(app).post("/v1/route", json={"question": QUESTION}).status_code)

    def test_oversized_and_unknown_requests_are_rejected(self):
        client = self.open()
        self.assertEqual(413, client.post("/v1/session", content=b"{" + b" " * 30_000).status_code)
        self.assertEqual(411, client.post("/v1/session", content=iter([b"{}"])).status_code)
        for path in ("/docs", "/openapi.json", "/v1/route/"):
            self.assertEqual(404, client.get(path).status_code)


CERT = "AB:CD:EF:01:" * 7 + "AB:CD:EF:01"  # The way Play Console shows it.
CERT_IN_VERDICT = base64.urlsafe_b64encode(bytes.fromhex(CERT.replace(":", ""))).decode().rstrip("=")


class IntegrityTest(unittest.TestCase):
    rules = dict(install=INSTALL, package="io.github.xkg4real.leap", certificate=CERT, now=NOON)
    time = NOON

    def payload(self):
        return {
            "requestDetails": {"requestPackageName": "io.github.xkg4real.leap", "requestHash": request_hash(INSTALL),
                               "timestampMillis": str(int(NOON * 1000) - 1000)},
            "appIntegrity": {"appRecognitionVerdict": "PLAY_RECOGNIZED", "packageName": "io.github.xkg4real.leap",
                             "certificateSha256Digest": [CERT_IN_VERDICT]},
            "deviceIntegrity": {"deviceRecognitionVerdict": ["MEETS_DEVICE_INTEGRITY"]},
        }

    def test_a_genuine_install_passes(self):
        check_verdict(self.payload(), **self.rules)

    def test_every_single_mismatch_is_refused(self):
        changes = [
            ("requestDetails", "requestPackageName", "other"), ("requestDetails", "requestHash", request_hash(OTHER)),
            ("requestDetails", "timestampMillis", str(int((NOON - MAX_AGE - 1) * 1000))),
            ("requestDetails", "timestampMillis", str(int((NOON + 60) * 1000))), ("requestDetails", "timestampMillis", "soon"),
            ("appIntegrity", "appRecognitionVerdict", "UNRECOGNIZED_VERSION"), ("appIntegrity", "packageName", "other"),
            ("appIntegrity", "certificateSha256Digest", []), ("appIntegrity", "certificateSha256Digest", ["A" * 43]),
            ("accountDetails", "appLicensingVerdict", "UNLICENSED"), ("deviceIntegrity", "recentDeviceActivity", {"deviceActivityLevel": "LEVEL_4"}),
            ("appIntegrity", "certificateSha256Digest", ["CERT"]), ("deviceIntegrity", "deviceRecognitionVerdict", []), ("deviceIntegrity", "deviceRecognitionVerdict", ["MEETS_BASIC_INTEGRITY"]),
        ]
        for part, field, value in changes:
            payload = self.payload()
            payload.setdefault(part, {})[field] = value
            with self.assertRaises(Refused, msg=f"{field}={value}"):
                check_verdict(payload, **self.rules)
        for payload in ({}, {"requestDetails": None}):
            with self.assertRaises(Refused):
                check_verdict(payload, **self.rules)

    def test_what_google_could_not_tell_is_not_held_against_a_phone(self):
        for account, activity in (({}, None), (None, {}), ({"appLicensingVerdict": "UNEVALUATED"}, {"deviceActivityLevel": "UNEVALUATED"}), ({"appLicensingVerdict": "LICENSED"}, {"deviceActivityLevel": "LEVEL_3"})):
            payload = {**self.payload(), "accountDetails": account}
            payload["deviceIntegrity"]["recentDeviceActivity"] = activity
            check_verdict(payload, **self.rules)
        for account, activity in (("x", None), (None, "x")):
            payload = {**self.payload(), "accountDetails": account}
            payload["deviceIntegrity"]["recentDeviceActivity"] = activity
            with self.assertRaisesRegex(Refused, "^format$"):
                check_verdict(payload, **self.rules)

    def test_a_verdict_without_a_device_label_is_refused(self):
        payload = self.payload()
        payload["deviceIntegrity"] = {}  # Google leaves the list out when the device fails.
        with self.assertRaisesRegex(Refused, "^device$"):
            check_verdict(payload, **self.rules)

    def test_the_certificate_may_be_written_either_way(self):
        for text in (CERT, CERT.replace(":", "").lower(), CERT_IN_VERDICT, CERT_IN_VERDICT + "="):
            self.assertEqual(digest(CERT), digest(text))
        for text in ("", "CERT", CERT[:-3], "Z" * 64):
            with self.assertRaises(ValueError, msg=text):
                digest(text)

    def verifier(self, reply, **options):
        self.calls = []

        def send(url, headers, body):
            self.calls.append((url, headers, json.loads(body)))
            if isinstance(reply, Exception):
                raise reply
            return reply if isinstance(reply, bytes) else json.dumps(reply).encode()
        return PlayIntegrity(self.rules["package"], CERT, lambda: "access", send=send, now=lambda: self.time, **options)

    def test_google_decodes_the_token_and_the_verdict_is_checked(self):
        verify = self.verifier({"tokenPayloadExternal": self.payload()})
        verify("token", INSTALL, None)
        self.assertEqual([("https://playintegrity.googleapis.com/v1/io.github.xkg4real.leap:decodeIntegrityToken",
                           {"Authorization": "Bearer access", "Content-Type": "application/json"}, {"integrity_token": "token"})], self.calls)
        with self.assertRaisesRegex(Refused, "request"):
            verify("token", OTHER, None)

    def test_a_bad_token_is_refused_but_an_outage_is_not_a_refusal(self):
        def failed(code):
            return urllib.error.HTTPError("https://example.invalid", code, "secret detail", {}, io.BytesIO(b"{}"))
        for reply in (failed(400), {}, [], {"tokenPayloadExternal": None}, {"tokenPayloadExternal": {}}):
            with self.assertRaises(Refused):
                self.verifier(reply)("token", INSTALL, None)
        for reply in (failed(302), failed(401), failed(403), failed(429), failed(500), TimeoutError(), OSError(), b"not json", b"[" * 200_000, ConnectionResetError(), http.client.IncompleteRead(b"half"),
                      http.client.BadStatusLine("secret detail"), vendors.VendorError("응답이 너무 큼")):
            with self.assertRaises(NotReachable):
                self.verifier(reply)("token", INSTALL, None)
        for token in ("토큰", "a b", "a\n"):
            with self.assertRaises(Refused):
                self.verifier({})(token, INSTALL, None)
            self.assertEqual([], self.calls)

    def test_a_flood_of_strangers_uses_up_neither_the_google_quota_nor_the_share_of_the_others(self):
        def came(known, times, wait=0.0):
            passed = 0
            for _ in range(times):
                try:
                    verify("token", INSTALL, known)
                    passed += 1
                except NotReachable:
                    pass
                except Refused:  # The clock has gone on, so the verdict is old. Google was asked all the same.
                    passed += 1
                self.time += wait
            return passed
        verify = self.verifier({"tokenPayloadExternal": self.payload()})
        self.assertEqual(60, came(None, 100))
        # An install that has passed before is not in the same queue. It gets six in a minute, all of them 120.
        self.assertEqual(6, came("a", 10))
        self.assertEqual(114, sum(came(f"b{n}", 6) for n in range(30)))
        self.time += 60
        self.assertEqual((60, 6), (came(None, 100), came("a", 10)))
        self.time = NOON + 86_400 * 2
        self.calls.clear()
        # A stranger every second. The last 24 hours count whenever they began, because Google's own day ends at another time than ours.
        self.assertEqual(6_000, came(None, 80_000, 1.0))
        self.assertEqual((0, 1), (came(None, 1), came("a", 1)))
        self.time += 3 * 3_600
        self.assertEqual(1, came(None, 1))
        # Nor can an install that has passed once ask for all the others.
        self.assertEqual(200, came("c", 1_380, 60.0))
        self.assertEqual(6_202, len(self.calls))

class GoogleTest(unittest.TestCase):
    """The way to Google, against servers of this computer that play it."""

    @contextlib.contextmanager
    def play(self, *replies, wait=0.0):
        """Answers each connection with the next reply and the last one again and again."""
        came, left = [], list(replies)

        def answer(guest):
            with guest, contextlib.suppress(OSError):
                got, more = b"", True
                while more and (part := guest.recv(65_536)):
                    got += part
                    head, _, body = got.partition(b"\r\n\r\n")
                    length = re.search(rb"(?i)content-length: ([0-9]+)", head)
                    more = b"\r\n\r\n" not in got or length and len(body) < int(length[1])
                came.append(got)
                time.sleep(wait)
                guest.sendall(left.pop(0) if len(left) > 1 else left[0])

        def serve():
            with contextlib.suppress(OSError):
                while True:
                    threading.Thread(target=answer, args=(door.accept()[0],), daemon=True).start()
        with socket.create_server(("127.0.0.1", 0)) as door:
            threading.Thread(target=serve, daemon=True).start()
            try:
                yield f"http://127.0.0.1:{door.getsockname()[1]}/", came
            finally:
                door.shutdown(socket.SHUT_RDWR)

    @staticmethod
    def http(status, body=b"{}", *lines):
        return "\r\n".join([f"HTTP/1.1 {status} x", *lines, f"Content-Length: {len(body)}", "Connection: close"]).encode() + b"\r\n\r\n" + body

    def credentials(self, token_uri):
        """A service account that nobody else knows."""
        from cryptography.hazmat.primitives import serialization
        from cryptography.hazmat.primitives.asymmetric import rsa
        from google.oauth2 import service_account
        key = rsa.generate_private_key(65_537, 2_048).private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8, serialization.NoEncryption())
        return service_account.Credentials.from_service_account_info({"client_email": "leap@example.invalid", "token_uri": token_uri, "private_key": key.decode()}, scopes=[integrity.SCOPE])

    def test_neither_the_access_token_nor_the_signed_proof_follows_a_redirect(self):
        with self.play(self.http(200)) as (elsewhere, stolen):
            for status in (301, 302, 303, 307, 308):
                with self.play(self.http(status, b"", f"Location: {elsewhere}")) as (google, came):
                    with self.assertRaises(urllib.error.HTTPError) as caught:
                        integrity._send(google, {"Authorization": "Bearer access"}, b"{}")
                    caught.exception.close()
                    with self.assertRaises(NotReachable):
                        GoogleAccess(self.credentials(google))()
                    self.assertEqual(2, len(came))
            self.assertEqual([], stolen)

    def test_an_access_token_is_asked_for_once_and_used_until_it_ends(self):
        with self.play(self.http(200, b'{"access_token": "one", "expires_in": 3600}')) as (google, came):
            access = GoogleAccess(self.credentials(google))
            with ThreadPoolExecutor(8) as pool:
                self.assertEqual({"one"}, set(pool.map(lambda _: access(), range(16))))
            self.assertEqual(1, len(came))

    @mock.patch.object(integrity, "TIMEOUT", 0.4)
    def test_a_slow_sign_in_holds_nobody_for_long(self):
        clock = [100.0]
        with self.play(self.http(200, b'{"access_token": "one", "expires_in": 3600}'), wait=1.5) as (google, came):
            access = GoogleAccess(self.credentials(google))
            started = time.monotonic()
            with ThreadPoolExecutor(8) as pool:
                results = [pool.submit(access) for _ in range(8)]
                for one in results:
                    self.assertIsInstance(one.exception(), NotReachable)
            self.assertLess(time.monotonic() - started, 1.4)
            self.assertEqual(1, len(came))
        with self.play(self.http(503), self.http(200, b'{"access_token": "one", "expires_in": 3600}')) as (google, came):
            access = GoogleAccess(self.credentials(google), clock=lambda: clock[0])
            with mock.patch("time.sleep", lambda seconds: clock.__setitem__(0, clock[0] + seconds)):  # google-auth rests before it asks again.
                with self.assertRaises(NotReachable):
                    access()
            # For a few seconds nobody tries again, and then somebody does.
            for _ in range(5):
                with self.assertRaises(NotReachable):
                    access()
            self.assertEqual(1, len(came))
            clock[0] += integrity.REST
            self.assertEqual("one", access())


@unittest.skipUnless(Path("/proc/self/status").exists(), "Only Linux tells the most memory that a process has used.")
class FloodTest(unittest.TestCase):
    """What a stranger can do to the memory of the real server. It may use 512 MB, and it used 900 MB when it listed what was wrong with each body."""

    def setUp(self):
        with socket.create_server(("127.0.0.1", 0)) as free:
            self.port = free.getsockname()[1]
        self.server = subprocess.Popen([sys.executable, "-m", "backend", "--mock", "--port", str(self.port)], cwd=Path(__file__).resolve().parent.parent,
                                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        self.addCleanup(self.server.wait, 20)
        self.addCleanup(self.server.terminate)
        until = time.monotonic() + 30
        while True:
            with contextlib.suppress(OSError), socket.create_connection(("127.0.0.1", self.port), 1):
                return
            self.assertLess(time.monotonic(), until)
            time.sleep(0.05)

    def most(self) -> float:
        """Megabytes, the most since the server started."""
        return int(re.search(r"VmHWM:\s+([0-9]+)", Path(f"/proc/{self.server.pid}/status").read_text())[1]) / 1024

    def send(self, requests: list[bytes]) -> list[int]:
        """All of them at once: each waits for its last byte until the others have come."""
        guests = [socket.create_connection(("127.0.0.1", self.port), 30) for _ in requests]
        try:
            for guest, request in zip(guests, requests):
                guest.sendall(request[:-1])
            for guest, request in zip(guests, requests):
                guest.sendall(request[-1:])
            return [int(guest.recv(4_096).split()[1]) for guest in guests]
        finally:
            for guest in guests:
                guest.close()

    def test_bodies_full_of_unknown_fields_take_little_memory(self):
        before = self.most()
        body = json.dumps({f"x{n}": 1 for n in range(2_400)}, separators=(",", ":")).encode()
        self.assertIn(len(body), range(20_000, 24_576))
        self.assertEqual({422}, set(self.send([raw("/v1/session", body)] * 200)))
        nested = json.dumps(entry(integrity="local-trial", companies=[{f"x{n}": 1} for n in range(1_800)]), separators=(",", ":")).encode()
        self.assertEqual({422}, set(self.send([raw("/v1/session", nested)] * 200)))
        self.assertLess(self.most() - before, 100)
        # One session may send ten times as much, but only four requests at once.
        doors = []
        for n in range(6):
            with contextlib.closing(http.client.HTTPConnection("127.0.0.1", self.port, timeout=30)) as phone:
                phone.request("POST", "/v1/session", json.dumps(entry(f"0f8fad5b-d9cb-469f-a165-{n:012d}", "local-trial")))
                doors += [{"Authorization": "Bearer " + json.loads(phone.getresponse().read())["token"]}] * 4
        before = self.most()
        wide = json.dumps({f"x{n}": 1 for n in range(24_000)}, separators=(",", ":")).encode()
        deep = json.dumps({"state": "x", "results": [{f"x{n}": 1 for n in range(24_000)}]}, separators=(",", ":")).encode()
        # As many wrong things as the lists of the format have room for.
        rows = json.dumps({"before": [{"cards": [{"rows": [1] * 64}] * 64}] * 28}, separators=(",", ":")).encode()
        for body in (wide, deep, rows):
            self.assertIn(len(body), range(230_000, 262_144))
            self.assertEqual({422}, set(self.send([raw("/v1/agent", body, door) for door in doors])))
        self.assertLess(self.most() - before, 150)


class StartTest(unittest.TestCase):
    env = {"LEAP_PACKAGE": "io.github.xkg4real.leap", "LEAP_CERTIFICATE": CERT, "GOOGLE_APPLICATION_CREDENTIALS": "/run/secrets/google",
           "LEAP_LEGAL_REVIEW": "done", "LEAP_SESSION_SECRET": "a1" * 32, "LEAP_DATABASE": "a.db", "LEAP_MONTHLY_USD": "30", "LEAP_MODELS": "luna,haiku",
           "LEAP_ZERO_RETENTION": "luna,haiku", "OPENAI_API_KEY": "sk-" + "a" * 30, "ANTHROPIC_API_KEY": "sk-ant-" + "b" * 30}

    def test_all_conditions_give_settings_in_order(self):
        ready, missing = start.settings(self.env)
        self.assertEqual([], missing)
        self.assertEqual(["luna", "haiku"], [model.key for model, _ in ready.engines])

    def test_each_missing_condition_is_named_without_its_value(self):
        for name, value in (("LEAP_SESSION_SECRET", "short"), ("LEAP_SESSION_SECRET", "a" * 63), ("LEAP_SESSION_SECRET", "우리 회사 비밀 값 " * 8), ("LEAP_MODELS", "gemini"), ("OPENAI_API_KEY", "sk-" + "a" * 30 + "|sk-" + "a" * 29 + "c"), ("LEAP_DATABASE", ""), ("LEAP_MONTHLY_USD", "0"), ("LEAP_MONTHLY_USD", "nan"),
                            ("LEAP_MODELS", ""), ("LEAP_MODELS", "gpt"), ("LEAP_ZERO_RETENTION", "luna"), ("OPENAI_API_KEY", ""), ("LEAP_PACKAGE", "leap"),
                            ("LEAP_CERTIFICATE", "AB:CD"), ("GOOGLE_APPLICATION_CREDENTIALS", ""), ("LEAP_LEGAL_REVIEW", "yes")):
            ready, missing = start.settings({**self.env, name: value})
            self.assertIsNone(ready, name)
            self.assertIn(name, " ".join(missing))
            self.assertNotIn("a" * 30, " ".join(missing))

    def test_a_key_in_the_wrong_line_is_not_repeated(self):
        for name in ("LEAP_MODELS", "LEAP_AGENT_MODELS", "LEAP_ZERO_RETENTION", "LEAP_SESSION_SECRET", "LEAP_STATE_SECRET", "LEAP_AGENT_CANCEL", "LEAP_AGENT_FRESH_SHARE", "LEAP_CERTIFICATE", "LEAP_PACKAGE", "LEAP_MONTHLY_USD"):
            for value in ("sk-ant-api03-Zz9Yy8Xx7Ww6", "luna,sk-ant-api03-Zz9Yy8Xx7Ww6"):
                _, missing = start.settings({**self.env, "LEAP_AGENT_MODELS": "haiku", name: value})
                self.assertTrue(missing, name)
                self.assertNotIn("sk-", " ".join(missing))
        self.assertIn("LEAP_MODELS: 2번째 이름은", " ".join(start.settings({**self.env, "LEAP_MODELS": "luna,x"})[1]))

    def test_the_assistant_can_open_alone(self):
        env = {**self.env, "LEAP_MODELS": "", "LEAP_MONTHLY_USD": "", "LEAP_AGENT_MODELS": "haiku", "LEAP_AGENT_MONTHLY_USD": "20", "LEAP_STATE_SECRET": "b2" * 32}
        ready, missing = start.settings(env)
        self.assertEqual(([], []), (missing, ready.engines))
        self.assertIn("LEAP_MODELS", " ".join(start.settings({**env, "LEAP_AGENT_MODELS": "", "LEAP_AGENT_MONTHLY_USD": "", "LEAP_STATE_SECRET": ""})[1]))

    def test_the_start_tells_the_companies_and_what_this_month_has_cost(self):
        with tempfile.TemporaryDirectory() as folder:
            path = str(Path(folder, "limits.db"))
            ledger = Ledger(path)
            ledger.reserve("2026-12", 40_000, 10**9)
            ledger.hold("a", "2026-12-24", 1_500_000, 10**9, 10**9)
            env = {**self.env, "LEAP_DATABASE": path, "LEAP_AGENT_MODELS": "haiku,luna", "LEAP_AGENT_MONTHLY_USD": "20", "LEAP_STATE_SECRET": "b2" * 32}
            with mock.patch.dict("os.environ", env, clear=True), mock.patch.object(start, "GoogleAccess"), mock.patch("uvicorn.run") as run, mock.patch.object(start.time, "time", lambda: NOON), \
                    self.assertLogs("leap.backend") as logs:
                self.assertEqual(0, start.main([]))
            # What was set aside by calls that nobody waits for any more is spent now.
            self.assertEqual(["INFO:leap.backend:start route=OpenAI, Anthropic agent=Anthropic, OpenAI cancel=off month=2026-12 route_usd=0.0400 agent_usd=1.5000"], logs.output)
            self.assertEqual(start.CONNECTIONS, run.call_args.kwargs["limit_concurrency"])
            self.assertIs(False, run.call_args.kwargs["access_log"])
            ledger._db.close()

    def test_the_server_does_not_start_before_release_conditions_are_met(self):
        with mock.patch.dict("os.environ", {}, clear=True), contextlib.redirect_stderr(io.StringIO()) as output:
            self.assertEqual(2, start.main([]))
        self.assertIn("LEAP_LEGAL_REVIEW", output.getvalue())

    def test_an_unreadable_service_account_stops_the_start_without_a_trace(self):
        with tempfile.TemporaryDirectory() as folder:
            file = Path(folder, "google.json")
            file.write_text('{"private_key": "do-not-print"}')
            env = {**self.env, "LEAP_DATABASE": str(Path(folder, "limits.db")), "GOOGLE_APPLICATION_CREDENTIALS": str(file)}
            with mock.patch.dict("os.environ", env, clear=True), contextlib.redirect_stderr(io.StringIO()) as output:
                self.assertEqual(2, start.main([]))
        self.assertIn("서비스 계정", output.getvalue())
        self.assertNotIn("do-not-print", output.getvalue())

    def run_trial(self, *lines, key="sk-" + "a" * 30, ask=None):
        answers = iter(lines)
        with mock.patch.dict("os.environ", {"OPENAI_API_KEY": key}, clear=True), contextlib.redirect_stdout(io.StringIO()) as output:
            code = start.try_model("luna", read=lambda _: next(answers), secret=lambda _: "", ask=ask)
        return code, output.getvalue()

    def test_a_trial_goes_through_the_whole_server_with_the_testers_key(self):
        vendor = Vendor(GOOD, vendors.VendorError("HTTP 500"))
        code, output = self.run_trial(QUESTION, "계좌 1234567890", QUESTION, "", ask=vendor)
        self.assertEqual(0, code)
        self.assertIn("SUBSCRIPTIONS, netflix, last_month", output)
        self.assertIn("invalid (HTTP 422)", output)
        self.assertIn("unavailable (HTTP 503)", output)
        self.assertEqual([("luna", QUESTION)] * 2, vendor.sent)
        self.assertNotIn("a" * 30, output)

    def test_a_trial_stops_before_sending_when_the_key_cannot_be_right(self):
        code, output = self.run_trial(key="sk-ant-" + "b" * 30)
        self.assertEqual(2, code)
        self.assertNotIn("b" * 30, output)

    def test_the_fixed_answer_server_cannot_be_opened_to_a_network(self):
        with self.assertRaises(SystemExit), contextlib.redirect_stderr(io.StringIO()):
            start.main(["--mock", "--host", "0.0.0.0"])


if __name__ == "__main__":
    unittest.main()
