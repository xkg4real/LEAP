"""Run from the project root with python3 -m unittest discover -s server -v."""
from contextlib import redirect_stdout, redirect_stderr
import io
import json
import os
import unittest
from unittest.mock import patch

import httpx

from server.__main__ import main
from server.gateway import create_app
from server.mistral import MODEL, URL

CODE = "01234567"
HEADERS = {"Authorization": f"Bearer {CODE}", "Content-Type": "application/json"}
BODY = {"topic": "budget", "history": []}
KEY = "not-a-real-provider-key"


def tool_response(name="read_demo_summary", arguments="{}"):
    call = {"id": "callAbc12", "type": "function", "function": {"name": name, "arguments": arguments}}
    message = {"content": "hidden scratch", "tool_calls": [call]}
    return httpx.Response(200, json={"choices": [{"message": message, "finish_reason": "tool_calls"}]})


def delta(content=None, reason=None, **kw):
    chunk = {"choices": [{"delta": {"content": content, **kw}, "finish_reason": reason}]}
    return ("data: " + json.dumps(chunk, ensure_ascii=False) + "\r\n\r\n").encode()


class Fragments(httpx.AsyncByteStream):
    async def __aiter__(self):
        text = (
            b": keepalive\n\n" + delta(reasoning_content="hidden scratch")
            + delta([{"type": "thinking", "thinking": ["hidden scratch"]}, {"type": "text", "text": "C" }])
            + delta("MA 이체를 확인하세요. ") + delta("함께 살펴봐요.") + delta(reason="stop") + b"data: [DONE]\n\n"
        )
        for i in range(0, len(text), 7):
            yield text[i:i+7]


def events(response):
    assert response.status_code == 200
    assert response.headers["content-type"] == "application/x-ndjson"
    assert response.headers["cache-control"] == "no-store"
    assert response.content.endswith(b"\n")
    return [json.loads(line) for line in response.iter_lines()]


class GatewayTest(unittest.IsolatedAsyncioTestCase):
    def client(self, handler=None, *, app=None):
        if app is None:
            app = create_app(CODE, api_key=KEY if handler else None,
                             transport=httpx.MockTransport(handler) if handler else None)
        return httpx.AsyncClient(transport=httpx.ASGITransport(app), base_url="http://127.0.0.1:8787")

    async def test_default_cli_uses_only_loopback_mock_even_with_a_key(self):
        output = io.StringIO()
        with patch.dict(os.environ, MISTRAL_API_KEY=KEY), patch("sys.argv", ["server"]), \
                patch("server.__main__.uvicorn.run") as run, redirect_stdout(output):
            main()
        self.assertNotIn(KEY, output.getvalue())
        self.assertRegex(output.getvalue(), r"모의 응답 · 연결 코드 [0-9]{8}")
        opts = run.call_args.kwargs
        self.assertEqual((opts["host"], opts["port"], opts["access_log"]), ("127.0.0.1", 8787, False))
        headers = {**HEADERS, "Authorization": "Bearer " + output.getvalue().split()[-1]}
        async with self.client(app=run.call_args.args[0]) as client:
            response = await client.post("/v1/demo", headers=headers, json=BODY)
            self.assertEqual(events(response)[0], {"type": "start", "source": "mock"})

    async def test_cli_requires_key_and_rejects_insecure_input(self):
        with patch.dict(os.environ, clear=True), patch("sys.argv", ["server", "--live"]), \
                patch("sys.stdin.isatty", return_value=False), redirect_stderr(io.StringIO()), \
                self.assertRaises(SystemExit):
            main()

    async def test_fixed_facts_and_context(self):
        async with self.client() as client:
            self.assertEqual((await client.get("/health")).json(), {"status": "ok"})
            for topic, expected in [("budget", ["2,957,500원", "42,500원", "200,000원", "300,000원"]),
                                    ("cancel", ["13,500원", "162,000원"]),
                                    ("priority", ["통신비", "29,000원", "앞서"])]:
                body = {"topic": topic, "history": ["cancel"]}
                response = await client.post("/v1/demo", headers=HEADERS, json=body)
                parts = events(response)
                self.assertEqual(parts[-1], {"type": "done"})
                for value in expected:
                    self.assertIn(value, "".join(p["text"] for p in parts[1:-1]))

    async def test_rejects_free_text_duplicate_keys_and_oversized_input_without_echo(self):
        async with self.client() as client:
            for bad in [{**BODY, "extra": "private"}, {"topic": "private", "history": []},
                        {"topic": "budget", "history": ["private"]}, {"topic": "budget", "history": "budget"},
                        {"topic": "budget", "history": ["cancel"] * 4}, {}, None]:
                response = await client.post("/v1/demo", headers=HEADERS, content=json.dumps(bad))
                self.assertEqual(response.status_code, 400)
                self.assertEqual(response.content, b"")
            for body, code in [(b'{"topic":"private","topic":"budget","history":[]}', 400),
                               (b"\xff", 400), (b"X" * 513, 413)]:
                response = await client.post("/v1/demo", headers=HEADERS, content=body)
                self.assertEqual(response.status_code, code)
            self.assertEqual((await client.post("/v1/demo", json=BODY)).status_code, 401)
            self.assertEqual((await client.post("/v1/demo", headers={**HEADERS, "Content-Type": "text/plain"},
                                                json=BODY)).status_code, 415)

    async def test_no_cross_origin_host_or_query(self):
        async with self.client() as client:
            for header in [{"Origin": "null"}, {"Origin": "https://test.invalid"}, {"Host": "test.invalid"}]:
                response = await client.post("/v1/demo", headers={**HEADERS, **header}, json=BODY)
                self.assertEqual(response.status_code, 403)
            response = await client.post("/v1/demo?private", headers=HEADERS, json=BODY)
            self.assertEqual(response.status_code, 400)
            self.assertNotIn(b"private", response.content)
            self.assertEqual((await client.get("/docs")).status_code, 404)

    async def test_pairing_and_successful_call_limits(self):
        async with self.client() as client:
            for _ in range(6):
                self.assertEqual((await client.post("/v1/demo", json=BODY)).status_code, 401)
            self.assertEqual((await client.post("/v1/demo", json=BODY, headers=HEADERS)).status_code, 429)
        async with self.client() as client:
            for _ in range(12):
                self.assertEqual((await client.post("/v1/demo", json={}, headers=HEADERS)).status_code, 400)
            self.assertEqual((await client.post("/v1/demo", json=BODY, headers=HEADERS)).status_code, 429)

    async def test_exact_tool_then_stream_with_no_reasoning_or_secrets(self):
        calls = []

        def upstream(request):
            calls.append(request)
            return tool_response() if len(calls) == 1 else httpx.Response(200, stream=Fragments())

        async with self.client(upstream) as client:
            response = await client.post("/v1/demo", headers=HEADERS, json={**BODY, "history": ["cancel"]})
        self.assertEqual(len(calls), 2)
        for req in calls:
            self.assertEqual(str(req.url), URL)
            self.assertEqual(req.headers["authorization"], f"Bearer {KEY}")
            self.assertNotIn(CODE.encode(), req.content)
            self.assertNotIn(b"hidden scratch", req.content)
            self.assertEqual(json.loads(req.content)["model"], MODEL)
        start, end = [json.loads(req.content) for req in calls]
        self.assertEqual(start["messages"][1]["content"], "넷플릭스를 해지하면 얼마나 아껴?")
        self.assertEqual(start["tool_choice"], "any")
        self.assertEqual(end["messages"][-1]["role"], "tool")
        self.assertIn("2,957,500원", end["messages"][-1]["content"])
        self.assertTrue(end["stream"])
        parts = events(response)
        self.assertEqual(parts[0], {"type": "start", "source": "mistral"})
        self.assertEqual(parts[-1], {"type": "done"})
        self.assertEqual(parts[2]["text"], "CMA 이체를 확인하세요.")
        self.assertEqual(parts[3]["text"], " 함께 살펴봐요.")
        for secret in ["hidden scratch", "read_demo_summary", KEY, CODE]:
            self.assertNotIn(secret, response.text)

    async def test_unapproved_tools_errors_or_incomplete_stream_fail_closed(self):
        for replies in [
            [tool_response(name="transfer")],
            [tool_response(arguments='{"query":"private"}')], [httpx.Response(200, content=b"x" * 65537)],
            [tool_response(), httpx.Response(200, content=delta("취소"))],
            [tool_response(), httpx.Response(200, content=delta("9원") + b"data: [DONE]\n\n")],
            [tool_response(), httpx.Response(200, content=delta(tool_calls=[{}]) + b"data: [DONE]\n\n")],
        ]:
            async with self.client(lambda req: replies.pop(0)) as client:
                response = await client.post("/v1/demo", headers=HEADERS, json=BODY)
            parts = events(response)
            self.assertEqual(parts[-1], {"type": "error", "code": "upstream"})
            self.assertNotIn({"type": "done"}, parts)
            for secret in [KEY, "9원", "private", "transfer"]:
                self.assertNotIn(secret, response.text)

    async def test_provider_error_logs_only_numeric_status(self):
        output = io.StringIO()
        async with self.client(lambda req: httpx.Response(401, text=KEY)) as client:
            with redirect_stderr(output):
                response = await client.post("/v1/demo", headers=HEADERS, json=BODY)
        self.assertEqual(output.getvalue().strip(), "Mistral HTTP 401")
        self.assertEqual(events(response)[-1], {"type": "error", "code": "upstream"})
        self.assertNotIn(KEY, response.text)

    async def test_requires_a_clean_stop_then_done_and_filters_transaction_claims(self):
        stop = delta(reason="stop")
        for bad in [
            delta("정상 문장."), b"data: {broken}\n\n", delta("미완성", reason="length"),
            delta("해지") + delta("를 완료했습니다.") + stop,
            delta("송금") + delta("했어요.") + stop,
            delta("안내합니다.") + stop + delta("추가 출력."),
            delta("거래 확인.") + stop + stop,
        ]:
            replies = [tool_response(), httpx.Response(200, content=bad + b"data: [DONE]\n\n")]
            async with self.client(lambda req: replies.pop(0)) as client:
                response = await client.post("/v1/demo", headers=HEADERS, json=BODY)
            self.assertEqual(events(response)[-1], {"type": "error", "code": "upstream"})
            for unsafe in ["완료했습니다", "송금", "추가 출력", "미완성"]:
                self.assertNotIn(unsafe, response.text)
