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
from server.fixture import TIPS, summary, tip_menu
from server.mistral import Mistral, URL
from server.providers import Profile

CODE = "01234567"
HEADERS = {"Authorization": f"Bearer {CODE}", "Content-Type": "application/json"}
BODY = {"topic": "budget", "history": []}
KEY = "not-a-real-provider-key"


def tool_result(tip="account_balance", model="mistral-5-0-flash"):
    function = {"name": "select_demo_tip", "arguments": json.dumps({"tip": tip})}
    call = {"id": "callAbc12", "type": "function", "function": function}
    message = {"role": "assistant", "content": "private answer", "tool_calls": [call]}
    return {"model": model, "choices": [{"message": message, "finish_reason": "tool_calls"}]}


class FakeProvider:
    profile = Profile.SMALL

    def __init__(self, choice):
        self.choice = choice
        self.menus = []

    async def choose(self, menu):
        self.menus.append(menu)
        return self.choice


def events(response):
    assert response.status_code == 200
    assert response.headers["content-type"] == "application/x-ndjson"
    assert response.headers["cache-control"] == "no-store"
    assert response.content.endswith(b"\n")
    return [json.loads(line) for line in response.iter_lines()]


class GatewayTest(unittest.IsolatedAsyncioTestCase):
    def client(self, provider=None, *, app=None):
        if app is None:
            app = create_app(CODE, provider=provider)
        return httpx.AsyncClient(transport=httpx.ASGITransport(app), base_url="http://127.0.0.1:8787")

    async def request(self, provider, body=BODY):
        async with self.client(provider) as client:
            return await client.post("/v1/demo", headers=HEADERS, json=body)

    def assert_closed(self, response, source="mistral"):
        self.assertEqual(events(response), [
            {"type": "start", "source": source},
            {"type": "error", "code": "upstream"},
        ])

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

    async def test_only_explicit_live_starts_an_approved_provider(self):
        for flags, profile in [([], Profile.FLASH), (["--provider", "flash"], Profile.FLASH),
                               (["--provider", "small"], Profile.SMALL)]:
            output = io.StringIO()
            with patch.dict(os.environ, MISTRAL_API_KEY=KEY), patch("sys.argv", ["server", "--live", *flags]), \
                    patch("server.__main__.create_app") as app, patch("server.__main__.uvicorn.run"), \
                    redirect_stdout(output):
                main()
            self.assertIs(app.call_args.kwargs["provider"].profile, profile)
            self.assertIn(profile.label, output.getvalue())
            self.assertNotIn(KEY, output.getvalue())

        for flags in [["--provider", "small"], ["--live", "--provider", "anything"],
                      ["--live", "--provider", "https://test.invalid"], ["--liv"]]:
            with patch("sys.argv", ["server", *flags]), patch("server.__main__.uvicorn.run") as run, \
                    redirect_stderr(io.StringIO()), self.assertRaises(SystemExit):
                main()
            run.assert_not_called()
        with self.assertRaises(ValueError):
            create_app(CODE, provider=type("Unknown", (), {"profile": "wrong"})())

    async def test_menu_only_boundary_and_trusted_rendering_apply_to_every_provider(self):
        provider = FakeProvider("variable_expenses")
        for history in [[], ["cancel", "budget", "priority"]]:
            response = await self.request(provider, {"topic": "budget", "history": history})
            self.assertEqual(events(response), [
                {"type": "start", "source": "mistral-small"},
                {"type": "delta", "text": summary("budget")},
                {"type": "delta", "text": "\n\n" + TIPS["budget"]["variable_expenses"]},
                {"type": "done"},
            ])
        self.assertEqual(provider.menus, [tip_menu("budget")] * 2)
        for bad in ["end_date", "국민은행 123456", ["account_balance"], None]:
            self.assert_closed(await self.request(FakeProvider(bad)), "mistral-small")

    async def test_unknown_inputs_never_reach_the_provider_or_logs(self):
        provider = FakeProvider("account_balance")
        log = io.StringIO()
        async with self.client(provider) as client:
            with redirect_stderr(log), redirect_stdout(log):
                for field in ["provider", "key", "messages", "endpoint", "account", "topic", "history"]:
                    response = await client.post("/v1/demo", headers=HEADERS, json={**BODY, field: "private"})
                    self.assertEqual(response.status_code, 400)
                    self.assertEqual(response.content, b"")
        self.assertNotIn("private", log.getvalue())
        self.assertEqual(provider.menus, [])

    async def test_pinned_models_and_identical_public_requests_regardless_of_history(self):
        for profile, source, model, effort in [
            (Profile.FLASH, "mistral", "mistral-5-0-flash", "low"),
            (Profile.SMALL, "mistral-small", "mistral-small-2603", "none"),
        ]:
            for topic in ("budget", "cancel", "priority"):
                menu = tip_menu(topic)
                calls = []

                def upstream(request):
                    calls.append(request)
                    return httpx.Response(200, json=tool_result(menu.options[0], model))

                adapter = Mistral(profile, KEY, transport=httpx.MockTransport(upstream))
                for history in [[], ["cancel", "priority", "budget"]]:
                    response = await self.request(adapter, {"topic": topic, "history": history})
                    parts = events(response)
                    self.assertEqual(parts[0], {"type": "start", "source": source})
                    self.assertEqual(parts[-1], {"type": "done"})
                    self.assertEqual(parts[1]["text"], summary(topic))
                    for secret in ["private answer", "select_demo_tip", KEY, CODE]:
                        self.assertNotIn(secret, response.text)

                self.assertEqual(len(calls), 2)
                self.assertEqual(calls[0].content, calls[1].content)
                for request in calls:
                    self.assertEqual(str(request.url), URL)
                    self.assertEqual(request.headers["authorization"], f"Bearer {KEY}")
                    payload = json.loads(request.content)
                    self.assertEqual(payload["model"], model)
                    self.assertEqual(payload["reasoning_effort"], effort)
                    self.assertEqual(payload["tool_choice"], "any")
                    self.assertFalse(payload["stream"])
                    self.assertEqual(payload["messages"], [{"role": "user", "content": menu.instruction}])
                    tool, = payload["tools"]
                    self.assertEqual(tool["function"]["name"], "select_demo_tip")
                    self.assertEqual(tool["function"]["parameters"]["properties"]["tip"]["enum"], list(menu.options))
                    public_input = json.dumps([payload["messages"], tool], ensure_ascii=False)
                    self.assertNotRegex(public_input, r"[0-9]|넷플릭스|CMA|월급|통신비|budget|priority|cancel|history")
                    for secret in [KEY, CODE]:
                        self.assertNotIn(secret.encode(), request.content)

    async def test_untrusted_tool_results_never_yield_even_partial_answers(self):
        def altered(**changes):
            result = tool_result()
            result["choices"][0]["message"]["tool_calls"][0]["function"].update(changes)
            return result

        duplicate = tool_result()
        duplicate["choices"][0]["message"]["tool_calls"] *= 2
        wrong_finish = tool_result()
        wrong_finish["choices"][0]["finish_reason"] = "stop"
        for malformed in [
            altered(name="transfer"), altered(arguments={"tip":"account_balance", "text":KEY}),
            altered(arguments='{"tip":"x","tip":"account_balance"}'), altered(arguments="{}"),
            duplicate, wrong_finish, tool_result("end_date"), tool_result("private"), tool_result(42),
            tool_result(model="mistral-small-2603"), {"choices": []}, {"error": KEY},
        ]:
            provider = Mistral(Profile.FLASH, KEY, transport=httpx.MockTransport(
                lambda _: httpx.Response(200, json=malformed)))
            self.assert_closed(await self.request(provider))

    async def test_timeout_redirect_corrupt_or_oversize_upstream_never_retry_or_fallback(self):
        for failure in [
            httpx.ReadTimeout(KEY), httpx.Response(307, headers={"location": "https://example.invalid"}),
            httpx.Response(200, content=b"{broken", headers={"Content-Type": "application/json"}),
            httpx.Response(200, content=b" " * 65537 + json.dumps(tool_result()).encode(),
                           headers={"Content-Type": "application/json"}),
        ]:
            calls = []

            def upstream(request):
                calls.append(request)
                if isinstance(failure, Exception):
                    raise failure
                return failure

            provider = Mistral(Profile.FLASH, KEY, transport=httpx.MockTransport(upstream))
            self.assert_closed(await self.request(provider))
            self.assertEqual(len(calls), 1)

    async def test_provider_error_logs_only_numeric_status(self):
        output = io.StringIO()
        provider = Mistral(Profile.FLASH, KEY, transport=httpx.MockTransport(
            lambda request: httpx.Response(401, text=KEY)))
        with redirect_stderr(output):
            response = await self.request(provider)
        self.assertEqual(output.getvalue().strip(), "Mistral HTTP 401")
        self.assert_closed(response)
        self.assertNotIn(KEY, response.text)
