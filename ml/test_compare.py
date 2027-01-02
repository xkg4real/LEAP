"""Check scoring, request shapes and spending limits with fake responses. No network or real key."""
import io
import json
import socket
import tempfile
import threading
import unittest
import urllib.error
from collections import Counter
from contextlib import redirect_stderr, redirect_stdout
from dataclasses import replace
from email.message import Message
from functools import partial
from http.client import BadStatusLine, IncompleteRead, RemoteDisconnected
from pathlib import Path

if __package__:
    from . import compare as c, vendors as v
else:
    import compare as c
    import vendors as v

ROUTE = {"intent": "INQUIRY", "service": "none", "period": "none"}
SECRET = "sk-test-0123456789abcdefghij"


def reply(key, text, tokens=(1000, 20)):
    """A minimal successful body in each vendor's own format, with a reasoning part where one can appear."""
    i, o = tokens
    return {
        "luna": {"status": "completed", "usage": {"input_tokens": i, "output_tokens": o}, "output": [
            {"type": "reasoning", "summary": []},
            {"type": "message", "content": [{"type": "output_text", "text": text}]}]},
        "haiku": {"stop_reason": "end_turn", "usage": {"input_tokens": i, "output_tokens": o}, "content": [
            {"type": "thinking", "thinking": ""}, {"type": "text", "text": text}]},
        "gemini": {"candidates": [{"finishReason": "STOP", "content": {"parts": [
            {"text": "생각", "thought": True}, {"text": text}]}}],
            "usageMetadata": {"promptTokenCount": i, "candidatesTokenCount": o - 5, "thoughtsTokenCount": 5}},
        "small": {"choices": [{"finish_reason": "stop", "message": {"content": text}}],
                  "usage": {"prompt_tokens": i, "completion_tokens": o}},
    }[key]


def http_error(code, retry_after=None, body=SECRET.encode()):
    headers = Message()
    if retry_after:
        headers["Retry-After"] = retry_after
    return urllib.error.HTTPError("https://example.invalid", code, "error", headers, io.BytesIO(body))


def ask(key, send, sleep=lambda s: None):
    return v.ask(v.MODELS[key], SECRET, "system", "질문", c.SCHEMA, send=send, sleep=sleep)


class VendorTest(unittest.TestCase):
    def test_each_vendor_receives_only_the_prompt_question_and_schema(self):
        for key, model in v.MODELS.items():
            seen = []

            def send(url, headers, body):
                seen.append((url, headers, json.loads(body)))
                return json.dumps(reply(key, json.dumps(ROUTE))).encode()

            answer, seconds = ask(key, send)
            self.assertEqual((answer.tokens_in, answer.tokens_out), (1000, 20), key)
            self.assertEqual(c.parse(answer.text), tuple(ROUTE.values()))
            self.assertGreaterEqual(seconds, 0)
            (url, headers, body), = seen
            self.assertTrue(url.startswith("https://"))
            self.assertNotIn(SECRET, url)
            self.assertEqual(sum(SECRET in h for h in headers.values()), 1)
            text = json.dumps(body, ensure_ascii=False)
            self.assertNotIn(SECRET, text)
            self.assertEqual(text.count("질문"), 1)
            self.assertIn(json.dumps(c.SCHEMA, ensure_ascii=False), text)

    def test_storage_is_off_and_reasoning_is_lowest_where_the_api_allows_it(self):
        bodies = {key: m.body("s", "q", c.SCHEMA) for key, m in v.MODELS.items()}
        self.assertIs(bodies["luna"]["store"], False)
        self.assertIs(bodies["gemini"]["store"], False)
        self.assertEqual(bodies["luna"]["reasoning"], {"effort": "none"})
        self.assertEqual(bodies["haiku"]["thinking"], {"type": "disabled"})
        self.assertEqual(bodies["gemini"]["generationConfig"]["thinkingConfig"], {"thinkingLevel": "MINIMAL"})
        self.assertEqual(bodies["small"]["reasoning_effort"], "none")

    def test_unfinished_or_unexpected_responses_are_errors_not_answers(self):
        unfinished = {"luna": ("status", "incomplete"), "haiku": ("stop_reason", "refusal")}
        for key, (field, value) in unfinished.items():
            with self.assertRaises(v.VendorError) as caught:
                ask(key, lambda *a: json.dumps(reply(key, "{}") | {field: value}).encode())
            self.assertTrue(caught.exception.billed)
        for key in v.MODELS:
            for body in (b"{}", b"[]", b"not json"):
                with self.assertRaises(v.VendorError):
                    ask(key, lambda *a: body)

    def test_errors_never_repeat_the_response_body_or_key(self):
        for code in (400, 401, 403, 404, 418, 422, 500):
            def send(*a):
                raise http_error(code)
            with self.assertRaises(v.VendorError) as caught:
                ask("haiku", send)
            self.assertNotIn(SECRET, str(caught.exception))
            self.assertEqual(caught.exception.fatal, code in (400, 401, 403, 404, 422), code)

    def test_only_a_plain_error_code_is_shown(self):
        def reason(error):
            def send(*a):
                raise http_error(401, body=json.dumps({"error": error}).encode())
            with self.assertRaises(v.VendorError) as caught:
                ask("luna", send)
            return str(caught.exception)

        self.assertIn("[invalid_api_key]", reason({"code": "invalid_api_key", "message": f"Incorrect: {SECRET}"}))
        self.assertIn("[authentication_error]", reason({"type": "authentication_error", "message": SECRET}))
        for odd in ({"code": SECRET}, {"code": f"bad key {SECRET}"}, {"code": 401, "message": SECRET}, SECRET, None, []):
            text = reason(odd)
            self.assertNotIn("[", text)
            self.assertNotIn(SECRET, text)

    def test_only_temporary_errors_are_retried_and_waits_are_bounded(self):
        waits, calls = [], []

        def send(*a):
            calls.append(1)
            if len(calls) < 3:
                raise http_error(429, "900" if len(calls) == 1 else None)
            return json.dumps(reply("small", json.dumps(ROUTE))).encode()

        ask("small", send, waits.append)
        self.assertEqual(waits, [30, 6])
        for error, billed in ((TimeoutError(), True), (urllib.error.URLError(TimeoutError()), True), (urllib.error.URLError("dns"), False),
                              # The vendor had the whole request, so it may have answered and billed it.
                              (ConnectionResetError(), True), (RemoteDisconnected("gone"), True), (IncompleteRead(b"half"), True), (BadStatusLine(SECRET), True)):
            calls.clear()

            def fail(*a):
                calls.append(1)
                raise error
            with self.assertRaises(v.VendorError) as caught:
                ask("small", fail)
            self.assertEqual((len(calls), caught.exception.billed), (1, billed))
            self.assertNotIn(SECRET, str(caught.exception))

    def test_a_reply_that_breaks_off_is_an_error_that_may_have_cost_money(self):
        whole = json.dumps(reply("luna", json.dumps(ROUTE))).encode()
        head = b"HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n"
        for sent in (b"", SECRET.encode() + b"\r\n\r\n", head + b"Transfer-Encoding: chunked\r\n\r\nfff\r\n" + whole[:40], head + b"Content-Length: 5000\r\n\r\n" + whole[:40]):
            with socket.create_server(("127.0.0.1", 0)) as door:
                def answer():
                    guest, _ = door.accept()
                    with guest:
                        got = b""
                        while not got.endswith(b"}"):  # The whole request, as a vendor would have it.
                            got += guest.recv(65_536)
                        guest.sendall(sent)
                worker = threading.Thread(target=answer)
                worker.start()
                model = replace(v.MODELS["luna"], url=f"http://127.0.0.1:{door.getsockname()[1]}/")
                with self.assertRaises(v.VendorError) as caught:
                    v.ask(model, SECRET, "s", "q", c.SCHEMA, send=partial(v.https, timeout=5), attempts=1)
                worker.join(5)
            self.assertTrue(caught.exception.billed, sent)
            self.assertNotIn(SECRET, str(caught.exception))

    def test_a_refusal_is_told_from_a_cut_answer_and_from_a_strange_one(self):
        def why(key, **changes):
            with self.assertRaises(v.VendorError) as caught:
                ask(key, lambda *a: json.dumps(reply(key, "{}") | changes).encode())
            self.assertTrue(caught.exception.billed)
            return caught.exception.declined, str(caught.exception)
        refused = [{"type": "message", "content": [{"type": "refusal", "refusal": SECRET}]}]
        for key, changes in (("haiku", {"stop_reason": "refusal"}), ("luna", {"output": refused}), ("luna", {"status": "incomplete", "incomplete_details": {"reason": "content_filter"}}),
                             ("luna", {"status": "failed", "error": {"code": "invalid_prompt", "message": SECRET}})):
            self.assertEqual((True, "거절"), why(key, **changes))
        for key, changes in (("haiku", {"stop_reason": "max_tokens"}), ("luna", {"status": "incomplete", "incomplete_details": {"reason": "max_output_tokens"}})):
            self.assertEqual((False, "잘린 답"), why(key, **changes))
        self.assertEqual((False, "미완료 응답 (pause_turn)"), why("haiku", stop_reason="pause_turn"))
        # What a vendor writes there is printed only when it could not be anything but a word.
        for odd in (SECRET, "문장", ["x"], None):
            self.assertEqual((False, "미완료 응답"), why("haiku", stop_reason=odd))

    def test_a_vendor_that_will_not_answer_these_words_says_so_with_a_code(self):
        for code, word, declined in ((400, "invalid_prompt", True), (400, "invalid_request_error", False), (403, "permission_error", False)):
            def send(*a):
                raise http_error(code, body=json.dumps({"error": {"code": word}}).encode())
            with self.assertRaises(v.VendorError) as caught:
                ask("luna", send)
            self.assertEqual(declined, caught.exception.declined, word)

    def test_the_number_of_a_user_is_sent_only_where_there_is_one(self):
        for key, field in (("luna", {"safety_identifier": "n"}), ("haiku", {"metadata": {"user_id": "n"}})):
            sent = []

            def send(url, headers, body):
                sent.append(json.loads(body))
                return json.dumps(reply(key, json.dumps(ROUTE))).encode()
            for user in ("", "n"):
                v.ask(v.MODELS[key], SECRET, "s", "q", c.SCHEMA, send=send, user=user)
            self.assertEqual({**sent[0], **field}, sent[1])
            self.assertNotIn(next(iter(field)), sent[0])

    def test_an_exhausted_limit_stops_the_vendor_instead_of_retrying_every_question(self):
        def send(*a):
            raise http_error(429)
        with self.assertRaises(v.VendorError) as caught:
            ask("luna", send)
        self.assertTrue(caught.exception.fatal)

    def test_paste_mistakes_are_named_without_showing_the_key(self):
        luna, haiku, gemini = (v.MODELS[k] for k in ("luna", "haiku", "gemini"))
        claude = "sk-ant-api03-0123456789abcdefghij"
        for model, key in ((luna, SECRET), (haiku, claude), (gemini, "AQ.0123456789abcdefghij")):
            self.assertEqual(v.key_problem(model, key), "", model.name)
        for model, key, reason in (
            (luna, "\x16", "보이지 않는"), (luna, SECRET + " x", "공백"), (luna, "sk-short", "짧음"), (luna, claude, "GPT-6 Luna 키가 아님"),
            (haiku, SECRET, "Claude Haiku 5.5 키가 아님"), (haiku, claude.replace("api03", "admin01"), "관리자용"),
            (gemini, "$env:GEMINI_API_KEY=Read-Host", "명령어"),
            (haiku, claude + "," + claude[:-1] + "x", "쓰지 않는 글자"), (luna, SECRET + ";" + SECRET[:-1] + "x", "쓰지 않는 글자"), (luna, SECRET + "|" + SECRET[:-1] + "x", "쓰지 않는 글자"),
        ):
            problem = v.key_problem(model, key)
            self.assertIn(reason, problem)
            self.assertNotIn("0123456789", problem)

    def test_paste_accidents_are_undone_instead_of_reported(self):
        claude = "sk-ant-api03-0123456789abcdefghij-AA"
        for raw in (claude, claude * 2, claude * 3, f"{claude}\r\n{claude}", f"{claude} {claude}", f'"{claude}"', f"'{claude}'\n",
                    f"\x16{claude}", f"\ufeff{claude}", f'"{claude}""{claude}"'.replace('""', '" "')):
            self.assertEqual(v.clean_key(raw), claude, repr(raw))
            self.assertEqual(v.key_problem(v.MODELS["haiku"], v.clean_key(raw)), "")
        self.assertEqual(v.clean_key("  \x16 "), "")
        # Two different values cannot be told apart, so nothing is guessed or sent.
        self.assertIn("공백", v.key_problem(v.MODELS["haiku"], v.clean_key(claude + " " + SECRET)))

    def test_redirects_are_not_followed(self):
        self.assertIsNone(v._NoRedirect().redirect_request(None, None, 302, "", {}, "https://other.invalid"))


class ScoreTest(unittest.TestCase):
    def test_question_file_is_complete_and_balanced(self):
        cases = c.load()
        counts = Counter(x.split for x in cases)
        self.assertEqual((counts["dev"], counts["seen"]), (54, 120))
        self.assertGreaterEqual(counts["test"], 160)
        for split in ("dev", "test"):
            part = [x for x in cases if x.split == split]
            self.assertTrue(set(c.INTENTS) - {"HELP"} <= {x.route[0] for x in part})
            self.assertGreaterEqual(sum(c.declines(x.route) for x in part), len(part) // 4)
        self.assertFalse(any(sum(ch.isdigit() for ch in x.question) > 3 for x in cases), "번호처럼 보이는 값")

    def test_verdicts_follow_what_the_user_sees(self):
        total, none = ("TOTAL", "none", "none"), ("UNSUPPORTED", "none", "none")
        unknown_shop = ("CANCEL", "other", "none")
        self.assertEqual(c.judge(total, total), c.CORRECT)
        self.assertEqual(c.judge(total, none), c.SILENT)
        self.assertEqual(c.judge(total, None), c.SILENT)
        self.assertEqual(c.judge(total, ("PAID", "none", "none")), c.WRONG)
        self.assertEqual(c.judge(total, ("TOTAL", "none", "today")), c.WRONG)
        self.assertEqual(c.judge(unknown_shop, none), c.CORRECT)
        self.assertEqual(c.judge(none, ("PAID", "none", "other")), c.CORRECT)
        self.assertEqual(c.judge(unknown_shop, ("CANCEL", "none", "none")), c.WRONG)
        self.assertEqual(c.judge(none, None), c.SILENT, "오류를 올바른 거절로 세지 않는다")
        self.assertEqual(c.judge(("FIXED", "power", "none"), ("TOTAL", "power", "none")), c.CORRECT)
        self.assertEqual(c.judge(("FIXED", "none", "none"), total), c.WRONG)
        month = ("TOTAL", "none", "this_month")
        self.assertEqual(c.judge(month, total), c.CORRECT, "일정은 항상 이번 달 기준이다")
        self.assertEqual(c.judge(("INQUIRY", "none", "this_month"), ("INQUIRY", "none", "none")), c.WRONG)
        self.assertEqual(c.judge(("REVIEW", "none", "today"), ("REVIEW", "none", "none")), c.WRONG)

    def test_comparisons_follow_what_the_app_can_show(self):
        months = ("COMPARE_TOTAL", "none", "none")
        for period in ("this_month", "last_month"):
            self.assertEqual(c.judge(months, ("COMPARE_TOTAL", "none", period)), c.CORRECT, "두 달은 질문에 이미 들어 있다")
        self.assertEqual(c.judge(months, ("COMPARE_TOTAL", "none", "other")), c.SILENT)
        self.assertEqual(c.judge(months, ("COMPARE_SUBSCRIPTIONS", "none", "none")), c.WRONG)
        phone = ("COMPARE_TOTAL", "mobile", "none")
        self.assertEqual(c.judge(phone, ("COMPARE_FIXED", "mobile", "none")), c.CORRECT)
        self.assertEqual(c.judge(phone, months), c.WRONG, "통신비를 전체 지출로 바꿔 답하면 틀린 답이다")
        delivery = ("COMPARE_TOTAL", "other", "none")
        self.assertEqual(c.judge(delivery, months), c.WRONG)
        self.assertEqual(c.judge(delivery, ("UNSUPPORTED", "none", "none")), c.CORRECT)
        self.assertEqual(c.judge(("TOP_PLACES", "none", "last_month"), ("UNSUPPORTED", "none", "none")), c.CORRECT)
        self.assertEqual(c.judge(("TOP_PLACES", "none", "last_month"), ("TOP_PLACES", "none", "none")), c.WRONG)
        self.assertEqual(c.judge(("BREAKDOWN", "none", "this_month"), ("BREAKDOWN", "none", "none")), c.CORRECT)

    def test_paired_difference_uses_only_questions_where_the_models_disagree(self):
        case, bad = c.load()[0], ("PAID", "none", "none")
        rows = lambda pattern: [c.Row(case, case.route if x == "o" else bad) for x in pattern]
        self.assertEqual(c.paired(rows("oooo"), rows("oooo")), (0, 0, 1.0))
        first, second, chance = c.paired(rows("oooooo" + "o"), rows("xxxxxx" + "o"))
        self.assertEqual((first, second), (6, 0))
        self.assertAlmostEqual(chance, 2 / 64)
        self.assertEqual(c.paired(rows("ox"), rows("xo")), (1, 1, 1.0))

    def test_only_the_exact_schema_is_accepted(self):
        good = json.dumps(ROUTE)
        self.assertEqual(c.parse(good), ("INQUIRY", "none", "none"))
        for bad in ("", "null", "[]", good + "x", json.dumps(ROUTE | {"amount": 1}), json.dumps({"intent": "TOTAL"}),
                    json.dumps(ROUTE | {"service": "hulu"}), json.dumps(ROUTE | {"period": None}),
                    '{"intent":"TOTAL","intent":"PAID","service":"none","period":"none"}'):
            with self.assertRaises((ValueError, TypeError), msg=bad):
                c.parse(bad)

    def test_combined_result_keeps_device_answers_and_asks_for_the_rest(self):
        one, two = c.load()[:2]
        device = [c.Row(one, one.route), c.Row(two, ("UNSUPPORTED", "none", "none"))]
        model = [c.Row(one, ("PAID", "none", "none")), c.Row(two, two.route)]
        self.assertEqual([r.verdict for r in c.combine(device, model)], [c.CORRECT, c.CORRECT])

    def test_always_declining_is_not_helpful(self):
        cases = [x for x in c.load() if x.split == "seen"]
        score = c.Score.of("거절만", [c.Row(x, ("UNSUPPORTED", "none", "none")) for x in cases])
        self.assertEqual((score.counts[c.CORRECT], score.helped, score.helpable), (36, 0, 84))
        self.assertEqual(score.counts[c.WRONG], 0)

    def test_intervals_and_percentiles(self):
        low, high = c.interval(120, 120)
        self.assertTrue(.96 < low < .98 and high == 1)
        self.assertEqual(c.interval(0, 0), (0.0, 1.0))
        self.assertEqual(c.percentile([3, 1, 2], .95), 3)
        self.assertEqual(c.percentile(list(range(1, 101)), .95), 95)


class RunTest(unittest.TestCase):
    model = v.MODELS["luna"]

    def answer(self, *a):
        return v.Answer(json.dumps(ROUTE), 1000, 20), .1

    def test_cached_input_is_counted_once_in_the_budget_and_report(self):
        case = c.load()[0]
        for key, usage in (
            ("luna", {"input_tokens": 1000, "output_tokens": 20, "input_tokens_details": {"cached_tokens": 800, "cache_write_tokens": 100}}),
            ("haiku", {"input_tokens": 100, "output_tokens": 20, "cache_creation_input_tokens": 100, "cache_read_input_tokens": 800}),
        ):
            with self.subTest(key=key):
                model, budget = v.MODELS[key], c.Budget(1.)
                data = reply(key, json.dumps(ROUTE))
                data["usage"] = usage
                answer = model.read(data)
                self.assertEqual((100, 800, 100, 20), answer.tokens)
                self.assertEqual(1000, answer.tokens_in)
                rows = c.run(model, "k", [case], budget, lambda *args: (answer, .1))
                cost = v.AGENTS[key][0].cost(*answer.tokens)
                self.assertAlmostEqual(budget.used, cost)
                self.assertAlmostEqual(c.Score.of(key, rows, model).each, cost)
                self.assertAlmostEqual(model.ceiling(1000), v.AGENTS[key][0].cost(0, 0, 1000, v.MAX_OUTPUT))

    def test_missing_or_malformed_usage_keeps_the_full_reservation(self):
        case = c.load()[0]
        for key, extra in (
            ("haiku", {"cache_read_input_tokens": True}), ("haiku", {"cache_creation_input_tokens": -1}),
            ("luna", {"input_tokens_details": {"cached_tokens": 999, "cache_write_tokens": 2}}),
            ("luna", {"input_tokens_details": {"cached_tokens": None}}), ("luna", {"input_tokens_details": []}),
            ("luna", {"total_tokens": 1020.0}), ("luna", {"total_tokens": 1021}),
        ):
            with self.subTest(key=key, extra=extra):
                model, budget = v.MODELS[key], c.Budget(1.)
                data = reply(key, json.dumps(ROUTE))
                data["usage"].update(extra)
                answer = model.read(data)
                self.assertIsNone(answer.tokens)
                rows = c.run(model, "k", [case], budget, lambda *args: (answer, .1))
                self.assertAlmostEqual(budget.used, c.ceiling(model, case.question))
                self.assertIsNone(c.Score.of(key, rows, model).each)

    def test_spending_cannot_pass_the_cap(self):
        cases = c.load()[:20]
        cap = c.ceiling(self.model, cases[0].question) * 2.5
        budget, calls = c.Budget(cap), []

        def costly(*a):
            calls.append(1)
            raise v.VendorError("시간 초과", billed=True)

        rows = c.run(self.model, "k", cases, budget, costly)
        self.assertEqual(len(calls), 2)
        self.assertLessEqual(budget.used, cap)
        self.assertEqual(rows[-1].error, "비용 상한 도달")
        free = c.Budget(1)
        c.run(self.model, "k", cases, free, self.answer)
        self.assertAlmostEqual(free.used, 20 * self.model.cost(1000, 20))

    def test_ceiling_exceeds_the_largest_possible_answer(self):
        question = max((x.question for x in c.load()), key=len)
        letters = len(c.PROMPT + question) + len(json.dumps(c.SCHEMA))
        self.assertGreater(c.ceiling(self.model, question), self.model.cost(letters, v.MAX_OUTPUT))

    def test_a_bad_key_stops_after_one_request(self):
        calls = []

        def denied(*a):
            calls.append(1)
            raise v.VendorError("HTTP 401: API 키 확인", fatal=True)

        budget = c.Budget(1)
        rows = c.run(self.model, "k", c.load()[:5], budget, denied)
        self.assertEqual((len(calls), budget.used, len(rows)), (1, 0, 5))

    def command(self, *argv, environ=None, ask=None, baseline=Path("missing")):
        def forbidden(*a):
            raise AssertionError("네트워크 호출 금지")
        out = io.StringIO()
        with tempfile.TemporaryDirectory() as folder, redirect_stdout(out), redirect_stderr(out):
            code = c.main(argv, ask=ask or forbidden, environ=environ or {}, results_dir=Path(folder), baseline=baseline)
            files = {p.name: p.read_text(encoding="utf-8") for p in Path(folder).rglob("*") if p.is_file()}
        return code, out.getvalue(), files

    def test_default_run_and_missing_keys_send_nothing(self):
        code, out, files = self.command(environ={"OPENAI_API_KEY": SECRET})
        self.assertEqual((code, files), (0, {}))
        self.assertIn("아직 호출하지 않았습니다", out)
        self.assertNotIn(SECRET, out)
        self.assertEqual(self.command("--live", environ={"OPENAI_API_KEY": " "})[0], 2)

    def test_invalid_options_are_rejected(self):
        for argv in (["--models", "nope"], ["--max-usd", "0"], ["--max-usd", "nan"], ["--limit", "0"], ["--live", "--mock"]):
            with self.assertRaises(SystemExit, msg=argv):
                self.command(*argv)

    def test_live_run_uses_only_configured_vendors_and_saves_no_key(self):
        used = set()

        def fake(model, key, system, question, schema):
            used.add(model.key)
            self.assertEqual(key, SECRET)
            return self.answer()

        cases = [x for x in c.load() if x.split == "dev"]
        with tempfile.TemporaryDirectory() as folder:
            baseline = Path(folder) / "baseline.tsv"
            baseline.write_text("".join(f"{x.id}\t{x.question}\tUNSUPPORTED\tnone\tnone\n" for x in cases), encoding="utf-8")
            code, out, files = self.command("--live", environ={"OPENAI_API_KEY": SECRET, "GEMINI_API_KEY": SECRET},
                                            ask=fake, baseline=baseline)
        self.assertEqual((code, used), (0, {"luna", "gemini"}))
        self.assertEqual(set(files), {"report.md", "responses.jsonl", "alone.svg", "together.svg"})
        self.assertNotIn(SECRET, out + "".join(files.values()))
        self.assertNotIn("모의 결과", files["report.md"])
        self.assertIn("제품에 넣었을 때", files["report.md"])
        self.assertEqual(len(files["responses.jsonl"].splitlines()), 2 * len(cases))
        self.assertIn("1위와의 차이", files["report.md"])

    def test_a_run_without_answers_is_not_reported_as_a_score(self):
        def denied(*a):
            raise v.VendorError("HTTP 401: 키가 잘못됐거나 폐기됨", fatal=True)
        code, out, files = self.command("--live", environ={"OPENAI_API_KEY": SECRET}, ask=denied)
        self.assertEqual((code, files), (1, {}))
        self.assertIn("GPT-6 Luna: 응답 없음 · HTTP 401", out)
        self.assertIn("보고서를 만들지 않았습니다", out)

    def test_a_vendor_without_answers_is_left_out_of_the_ranking(self):
        def mixed(model, *a):
            if model.key == "gemini":
                raise v.VendorError("HTTP 402: API 크레딧이 없음", fatal=True)
            return self.answer()
        code, _, files = self.command("--live", environ={"OPENAI_API_KEY": SECRET, "GEMINI_API_KEY": SECRET}, ask=mixed)
        report = files["report.md"]
        self.assertEqual(code, 0)
        self.assertNotIn("| Gemini", report)
        self.assertNotIn("Gemini", files["alone.svg"])
        self.assertIn("비교에서 뺀 모델: Gemini 3.5 Flash-Lite", report)

    def test_a_malformed_key_is_never_sent(self):
        code, out, _ = self.command("--live", environ={"ANTHROPIC_API_KEY": SECRET})
        self.assertEqual(code, 2)
        self.assertIn("확인 필요", out)
        self.assertNotIn(SECRET, out)

    def test_a_key_pasted_twice_is_used_once(self):
        claude, seen = "sk-ant-api03-0123456789abcdefghij-AA", set()

        def fake(model, key, *a):
            seen.add(key)
            return self.answer()
        code, out, _ = self.command("--live", "--limit", "2", environ={"ANTHROPIC_API_KEY": claude * 2}, ask=fake)
        self.assertEqual((code, seen), (0, {claude}))
        self.assertIn("정리함", out)
        self.assertNotIn(claude, out)

    def test_mock_report_is_labelled(self):
        code, _, files = self.command("--mock", "--limit", "5")
        self.assertEqual(code, 0)
        self.assertIn("모의 결과입니다", files["report.md"])
        shown = files["report.md"] + files["alone.svg"]
        self.assertFalse([m.name for m in v.MODELS.values() if m.name in shown], "가짜 수치에 실제 제품명을 쓰지 않는다")
        self.assertIn("함께 쓴 결과는 계산하지 않았습니다", files["report.md"])

    def test_a_stale_baseline_is_ignored(self):
        cases = c.load()[:1]
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "baseline.tsv"
            path.write_text(f"{cases[0].id}\t예전 질문\tTOTAL\tnone\tnone\n", encoding="utf-8")
            self.assertIsNone(c.read_baseline(cases, path))


if __name__ == "__main__":
    unittest.main()
