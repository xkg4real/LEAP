import json
import logging
import tempfile
import threading
import unittest
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime
from pathlib import Path

from fastapi.testclient import TestClient

from backend import __main__ as start
from backend.app import KST, ceiling, create_app
from backend.limits import Ledger, micros
from backend.sessions import MAX_AGE, TTL, Refused, Sessions, check_verdict, request_hash
from ml import vendors

INSTALL = "0f8fad5b-d9cb-469f-a165-70867728950e"
OTHER = "7c9e6679-7425-40de-944b-e07fc1f90ae7"
NOON = datetime(2026, 12, 24, 12, tzinfo=KST).timestamp()
QUESTION = "넷플 저번에 얼마 나갔더라"
LUNA, HAIKU = vendors.MODELS["luna"], vendors.MODELS["haiku"]
GOOD = '{"intent": "SUBSCRIPTIONS", "service": "netflix", "period": "last_month"}'


def verify(integrity, install):
    if integrity != "genuine":
        raise Refused("test")


class Vendor:
    """Answers or fails as told, and remembers exactly what it was sent."""

    def __init__(self, *replies):
        self.replies, self.sent, self.lock = list(replies), [], threading.Lock()

    def __call__(self, model, key, system, question, schema):
        with self.lock:
            self.sent.append((model.key, question))
            reply = self.replies.pop(0) if len(self.replies) > 1 else self.replies[0]
        if isinstance(reply, Exception):
            raise reply
        return vendors.Answer(reply, 1100, 22), 0.2


class BackendTest(unittest.TestCase):
    def setUp(self):
        self.folder = tempfile.TemporaryDirectory()
        self.addCleanup(self.folder.cleanup)
        self.path = str(Path(self.folder.name) / "limits.db")
        self.time = NOON

    def open(self, vendor=None, *, usd=1.0, daily=20, engines=None):
        self.vendor = vendor or Vendor(GOOD)
        self.ledger = Ledger(self.path)
        app = create_app(sessions=Sessions(b"s" * 32), ledger=self.ledger, verify=verify, monthly_usd=usd, daily=daily,
                         engines=engines or [(LUNA, "key-one"), (HAIKU, "key-two")], ask=self.vendor, now=lambda: self.time)
        return TestClient(app)

    def token(self, client, install=INSTALL):
        reply = client.post("/v1/session", json={"install": install, "integrity": "genuine"})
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
        expires, install, signature = token.split(".")
        for bad in ("", "a.b.c", token + "x", f"{int(expires) + 999}.{install}.{signature}", f"{expires}.{install}x.{signature}", "가.나.다"):
            reply = client.post("/v1/route", json={"question": QUESTION}, headers={"Authorization": f"Bearer {bad}".encode()})
            self.assertEqual(401, reply.status_code, bad)
        self.assertEqual(401, client.post("/v1/route", json={"question": QUESTION}).status_code)
        self.time += TTL
        self.assertEqual(401, self.ask(client, token).status_code)
        self.assertEqual(403, client.post("/v1/session", json={"install": INSTALL, "integrity": "copied"}).status_code)
        self.assertEqual(422, client.post("/v1/session", json={"install": "x", "integrity": "genuine"}).status_code)
        self.assertEqual([], self.vendor.sent)

    def test_the_daily_limit_is_per_install_survives_a_restart_and_resets_in_korean_time(self):
        client = self.open(daily=2)
        token = self.token(client)
        self.assertEqual([200, 200, 429], [self.ask(client, token).status_code for _ in range(3)])
        # A new session of the same install does not reset the count. Another install has its own.
        self.assertEqual({"code": "daily_limit"}, self.ask(client, self.token(client)).json())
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
        self.assertEqual(5, sum(taken))
        self.assertEqual(one * 5, ledger.spent("2026-12"))
        # A second process on the same file sees the same total.
        self.assertFalse(Ledger(self.path).reserve("2026-12", one, one * 5))
        self.assertTrue(ledger.reserve("2027-01", one, one * 5))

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

    def test_oversized_and_unknown_requests_are_rejected(self):
        client = self.open()
        self.assertEqual(413, client.post("/v1/session", content=b"{" + b" " * 30_000).status_code)
        self.assertEqual(411, client.post("/v1/session", content=iter([b"{}"])).status_code)
        for path in ("/docs", "/openapi.json", "/v1/route/"):
            self.assertEqual(404, client.get(path).status_code)


class IntegrityTest(unittest.TestCase):
    rules = dict(install=INSTALL, package="io.github.xkg4real.leap", certificate="CERT", now=NOON)

    def payload(self):
        return {
            "requestDetails": {"requestPackageName": "io.github.xkg4real.leap", "requestHash": request_hash(INSTALL),
                               "timestampMillis": str(int(NOON * 1000) - 1000)},
            "appIntegrity": {"appRecognitionVerdict": "PLAY_RECOGNIZED", "packageName": "io.github.xkg4real.leap",
                             "certificateSha256Digest": ["CERT"]},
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
            ("appIntegrity", "certificateSha256Digest", []), ("deviceIntegrity", "deviceRecognitionVerdict", ["MEETS_BASIC_INTEGRITY"]),
        ]
        for part, field, value in changes:
            payload = self.payload()
            payload[part][field] = value
            with self.assertRaises(Refused, msg=f"{field}={value}"):
                check_verdict(payload, **self.rules)
        for payload in ({}, {"requestDetails": None}):
            with self.assertRaises(Refused):
                check_verdict(payload, **self.rules)


class StartTest(unittest.TestCase):
    env = {"LEAP_SESSION_SECRET": "x" * 32, "LEAP_DATABASE": "a.db", "LEAP_MONTHLY_USD": "30", "LEAP_MODELS": "luna,haiku",
           "LEAP_ZERO_RETENTION": "luna,haiku", "OPENAI_API_KEY": "sk-" + "a" * 30, "ANTHROPIC_API_KEY": "sk-ant-" + "b" * 30}

    def test_all_conditions_give_settings_in_order(self):
        ready, missing = start.settings(self.env)
        self.assertEqual([], missing)
        self.assertEqual(["luna", "haiku"], [model.key for model, _ in ready.engines])

    def test_each_missing_condition_is_named_without_its_value(self):
        for name, value in (("LEAP_SESSION_SECRET", "short"), ("LEAP_DATABASE", ""), ("LEAP_MONTHLY_USD", "0"), ("LEAP_MONTHLY_USD", "nan"),
                            ("LEAP_MODELS", ""), ("LEAP_MODELS", "gpt"), ("LEAP_ZERO_RETENTION", "luna"), ("OPENAI_API_KEY", "")):
            ready, missing = start.settings({**self.env, name: value})
            self.assertIsNone(ready, name)
            self.assertIn(name, " ".join(missing))
            self.assertNotIn("a" * 30, " ".join(missing))

    def test_the_server_does_not_start_before_release_conditions_are_met(self):
        self.assertEqual(2, start.main([]))


if __name__ == "__main__":
    unittest.main()
