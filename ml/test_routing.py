import hashlib
import json
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import export
import routing


class RoutingTest(unittest.TestCase):
    def test_the_deployed_prompt_is_the_one_that_was_scored(self):
        text = routing.PROMPT + json.dumps(routing.SCHEMA, ensure_ascii=False)
        self.assertEqual(
            "3bba590399b0bb595fa949048fd14726004558ece8db7485a1ef3c29da14787b", hashlib.sha256(text.encode()).hexdigest(),
            "지시문을 바꾸면 2026-12-24의 비교 결과를 쓸 수 없습니다. 새 질문으로 다시 비교한 뒤 이 값을 고치세요.")

    def test_the_phone_gets_the_same_codes(self):
        saved = json.loads((Path(__file__).parent / "codes.json").read_text(encoding="utf-8"))
        self.assertEqual({name: list(values) for name, values in routing.FIELDS.items()}, saved)

    def test_the_trial_app_sends_the_same_requests(self):
        self.assertEqual(export.text(), export.PATH.read_text(encoding="utf-8"), "python ml/export.py로 다시 만드세요.")
        for model in export.requests()["models"]:
            body = json.dumps(model["body"], ensure_ascii=False)
            self.assertEqual(1, body.count("{{question}}"))
            self.assertIn(json.dumps(routing.PROMPT, ensure_ascii=False), body)
            self.assertEqual(1, json.dumps(model["headers"]).count("{{key}}"))
            self.assertNotIn("{{key}}", body)

    def test_only_the_three_closed_codes_are_accepted(self):
        good = {"intent": "TOTAL", "service": "none", "period": "none"}
        self.assertEqual(("TOTAL", "none", "none"), routing.parse(json.dumps(good)))
        for bad in ({**good, "amount": 1}, {**good, "intent": "PAY"}, {"intent": "TOTAL"}, [], "TOTAL"):
            with self.assertRaises(ValueError):
                routing.parse(json.dumps(bad))
        with self.assertRaises(ValueError):
            routing.parse('{"intent":"TOTAL","intent":"HELP","service":"none","period":"none"}')


if __name__ == "__main__":
    unittest.main()
