import hashlib
import json
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import export
import recording

RECORDS = Path(__file__).with_name("records.tsv")


class RecordingTest(unittest.TestCase):
    def test_the_prompt_is_the_one_that_was_scored(self):
        text = recording.PROMPT + json.dumps(recording.SCHEMA, ensure_ascii=False)
        self.assertEqual("aa2cc995724d74cacf6e16c199a9aebe2a07355f944c770f92c768fc9e2dbd48", hashlib.sha256(text.encode()).hexdigest(),
                         "지시문을 바꾸면 2026-12-26의 채점 결과를 쓸 수 없습니다. 새 문장으로 다시 채점한 뒤 이 값을 고치세요.")

    def test_the_trial_app_sends_the_same_requests(self):
        requests = export.requests()
        for model in requests["models"]:
            body = json.dumps(model["record_body"], ensure_ascii=False)
            self.assertEqual(1, body.count("{{question}}"))
            self.assertIn(json.dumps(recording.PROMPT, ensure_ascii=False), body)
        # 시험 문제는 앱에 넣지 않는다.
        self.assertEqual({"codes", "models"}, set(requests))

    def test_every_sentence_has_a_recorded_answer(self):
        rows = [line.split("\t") for line in RECORDS.read_text(encoding="utf-8").splitlines()]
        self.assertEqual({6}, {len(row) for row in rows})
        answers = RECORDS.with_name("record_answers.tsv").read_text(encoding="utf-8").splitlines()
        self.assertEqual([row[1] for row in rows[1:]], [line.split("\t")[0] for line in answers])

    def test_values_and_unknown_words_are_rejected(self):
        good = {"act": "add", "kind": "bill", "name": "월세", "amount": "금액1", "change": "set", "date": "날짜1", "every": "month", "trial": False}
        self.assertEqual([good], recording.parse(json.dumps({"records": [good]})))
        self.assertEqual([], recording.parse('{"records": []}'))
        for bad in ({**good, "amount": "480000"}, {**good, "amount": "금액7"}, {**good, "act": "pay"}, {**good, "memo": ""}, {**good, "trial": "false"}):
            with self.assertRaises(ValueError):
                recording.parse(json.dumps({"records": [bad]}))
        for bad in ("[]", '{"records": {}}', json.dumps({"records": [good] * 7}), "월세 48만원"):
            with self.assertRaises(ValueError):
                recording.parse(bad)


if __name__ == "__main__":
    unittest.main()
