"""The assistant's file and its talk with the two vendors. AgentFileTest.kt and AgentTalkTest.kt look at the same files."""
import hashlib
import io
import json
import sys
import unittest
import urllib.error
from datetime import date
from http.client import RemoteDisconnected
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent))
import agent
import export
import vendors
import wire

SAMPLES = json.loads((agent.FOLDER / "agent_samples.json").read_text(encoding="utf-8"))
EDITION, = (one for one in agent.editions().values() if one.key == SAMPLES["edition"])
LUNA, HAIKU = vendors.MODELS["luna"], vendors.MODELS["haiku"]


class EditionTest(unittest.TestCase):
    def test_the_filled_instructions_are_the_ones_of_the_app(self):
        kinds = set()
        for case in SAMPLES["instructions"]:
            blanks = {name: case[name] for name in ("demo", "shops", "site") if name in case}
            text = EDITION.instructions(case["kind"], date.fromisoformat(case["today"]), **blanks)
            self.assertEqual(case["sha256"], hashlib.sha256(text.encode()).hexdigest(), f"{case}\n{text}")
            self.assertNotIn("{{", text)
            kinds.add(case["kind"])
        self.assertEqual({"chat", "daily", "cancel"}, kinds)
        self.assertGreater(len(SAMPLES["instructions"]), 30)

    def test_the_request_to_cancel_is_the_one_of_the_app(self):
        for _, service, request in SAMPLES["services"]:
            self.assertEqual(request, EDITION.cancel(service))

    def test_the_edition_follows_the_content(self):
        text = (agent.FOLDER / "agent.json").read_text(encoding="utf-8")
        self.assertRegex(agent.Edition(text).key, "^[0-9a-f]{8}$")
        self.assertNotEqual(agent.Edition(text).key, agent.Edition(text.replace("비서야", "비서다")).key)


class WireTest(unittest.TestCase):
    def test_the_phone_and_the_server_share_one_talk(self):
        self.assertEqual(export.talk(), export.TALK.read_text(encoding="utf-8"), "python ml/export.py로 다시 만드세요.")
        talk = json.loads(export.TALK.read_text(encoding="utf-8"))
        for name, company in talk["companies"].items():
            self.assertEqual(4, len(company["sizes"]), name)
            self.assertEqual({"refused", "cut", "strange"}, {why for _, why in company["stops"]}, name)

    def failure(self, reply, model=LUNA):
        def send(*_):
            if isinstance(reply, Exception):
                raise reply
            return reply
        with self.assertRaises(vendors.VendorError) as caught:
            wire.ask(model, "secret-key", b"{}", seconds=1, send=send)
        self.assertNotIn("secret-key", str(caught.exception))
        return caught.exception.busy, caught.exception.billed

    def test_a_failure_tells_whether_it_may_pass_and_whether_it_may_cost(self):
        def http(code, body=b"{}"):
            return urllib.error.HTTPError("https://example.invalid", code, "secret-key", {}, io.BytesIO(body))
        for reply, expected in (
                (http(429, b'{"error": {"type": "rate_limit_error"}}'), (True, False)), (http(500), (True, False)), (http(529), (True, False)),
                (http(429, b'{"error": {"code": "insufficient_quota"}}'), (False, False)), (http(400), (False, False)), (http(401), (False, False)),
                (urllib.error.URLError(OSError("refused")), (True, False)), (urllib.error.URLError(TimeoutError()), (False, True)),
                (TimeoutError(), (False, True)), (ConnectionResetError(), (False, True)), (RemoteDisconnected(), (False, True)),
                (b"not json", (False, True)), (b"[]", (False, True)), (b"\xff", (False, True)), (vendors.VendorError("응답이 너무 큼", billed=True), (False, True))):
            self.assertEqual(expected, self.failure(reply), repr(reply))

    def test_only_a_request_that_the_vendor_would_never_take_is_refused(self):
        for code, refused in ((400, True), (403, True), (413, True), (422, True), (401, False), (404, False), (429, False), (500, False), (529, False)):
            with self.assertRaises(vendors.VendorError) as caught:
                wire.ask(LUNA, "k", b"{}", seconds=1, send=mock.Mock(side_effect=urllib.error.HTTPError("https://example.invalid", code, "", {}, io.BytesIO(b"{}"))))
            self.assertEqual(refused, caught.exception.refused, code)

    def test_words_that_a_vendor_will_not_answer_are_told_from_a_request_it_does_not_take(self):
        def declined(code, body):
            error = urllib.error.HTTPError("https://example.invalid", code, "", {}, io.BytesIO(json.dumps({"error": body}).encode()))
            with self.assertRaises(vendors.VendorError) as caught:
                wire.ask(LUNA, "k", b"{}", seconds=1, send=mock.Mock(side_effect=error))
            return caught.exception.declined
        self.assertTrue(declined(400, {"code": "invalid_prompt", "type": "invalid_request_error"}))
        self.assertTrue(declined(400, {"code": "content_policy_violation"}))
        for code, body in ((400, {"type": "invalid_request_error"}), (400, {}), (403, {"code": "invalid_prompt"}), (429, {"code": "invalid_prompt"})):
            self.assertFalse(declined(code, body), body)
        # The same can come as a reply that failed.
        failed = {"status": "failed", "error": {"code": "invalid_prompt", "message": "x"}, "incomplete_details": None, "output": []}
        self.assertEqual("refused", wire.read(LUNA, failed)[0].stopped)
        with self.assertRaises(vendors.VendorError):
            wire.read(LUNA, {**failed, "error": {"code": "server_error"}})

    def test_the_number_of_a_user_goes_where_each_vendor_looks_for_it(self):
        for model, field in ((LUNA, {"safety_identifier": "n"}), (HAIKU, {"metadata": {"user_id": "n"}})):
            one = vendors.AGENTS[model.key][0]
            plain = wire.body(one, "지침", [], [])
            self.assertEqual({**plain, **field}, wire.body(one, "지침", [], [], model.user("n")))
            self.assertNotIn(next(iter(field)), plain)

    def test_a_reply_nested_without_end_is_only_a_strange_one(self):
        self.assertEqual((False, True), self.failure(b"[" * 200_000))

    def test_half_of_a_character_is_not_passed_on(self):
        reply = {"status": "completed", "output": [{"type": "message", "content": [{"type": "output_text", "text": "\ud83d"}]}]}
        with self.assertRaises(vendors.VendorError):
            wire.read(LUNA, reply)

    def test_the_cost_of_every_model_grows_with_the_cache_price(self):
        for agents in vendors.AGENTS.values():
            for one in agents:
                self.assertLess(one.cost(0, 1000, 0, 0), one.cost(1000, 0, 0, 0))
                self.assertAlmostEqual(one.cost(1000, 0, 0, 0) * vendors.CACHE_WRITE, one.cost(0, 0, 1000, 0))


if __name__ == "__main__":
    unittest.main()
