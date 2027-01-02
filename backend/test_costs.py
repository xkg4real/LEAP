"""Exercise the real endpoints against fixture replies. No key, external request or client-facing cost data."""
import contextlib
import io
import json
import unittest
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from unittest import mock

from backend import __main__ as start
from backend import test_assistant as agent
from backend import test_backend as route
from backend.limits import COST_DAYS, Ledger, Usage, cost_report
from ml import vendors


class CostReportTest(unittest.TestCase):
    def scenario(self, case):
        fixture = case()
        fixture.setUp()
        self.addCleanup(fixture.doCleanups)
        return fixture

    def test_chat_tool_and_correction_are_three_calls_but_one_candidate(self):
        f = self.scenario(agent.AssistantTest)
        answer = agent.reply("haiku", says=agent.ANSWER)
        client = f.open(agent.calls(("a", "overview")), answer, answer, engines=[agent.HAIKU])
        first = f.ask(client).json()
        args = {"state": first["state"], "results": f.results("a")}
        second = f.post(client, args).json()
        self.assertEqual(409, f.post(client, args).status_code)
        self.assertEqual(200, f.post(client, {"state": second["state"], "say": "다시 확인해 주세요"}).status_code)
        row, = cost_report(f.path, f.time)
        self.assertEqual(("chat", "haiku", 3, 1, 1), (row["task"], row["model"], row["calls"], row["started"], row["answered"]))
        self.assertEqual((3000, 12000, 6000, 900), tuple(row[key] for key in ("fresh", "cache_read", "cache_write", "output")))
        self.assertAlmostEqual(vendors.AGENTS["haiku"][0].cost(1000, 4000, 2000, 300) * 3, row["known_usd"], places=9)
        self.assertEqual(0, row["unknown"] + row["unbilled"])
        for secret in (agent.QUESTION, agent.ANSWER, agent.INSTALL, f.pseudonym(agent.INSTALL), first["state"], "overview", "key-of-haiku"):
            self.assertNotIn(secret, json.dumps(row, ensure_ascii=False))

    def test_cancel_and_daily_count_final_tools_separately_from_chat(self):
        f = self.scenario(agent.AssistantTest)
        client = f.open(agent.calls(("a", "finish")), agent.calls(("b", "report_today")),
                        agent.calls(("c", "draft_budget")), engines=[agent.LUNA])
        self.assertEqual(200, f.cancel(client).status_code)
        self.assertEqual(200, f.ask(client, kind="daily").status_code)
        self.assertEqual(200, f.ask(client).status_code)
        self.assertEqual(429, f.ask(client, kind="daily").status_code)
        rows = cost_report(f.path, f.time)
        self.assertEqual([("cancel", "sol"), ("chat", "luna"), ("daily", "luna")], [(r["task"], r["model"]) for r in rows])
        self.assertTrue(all(r["calls"] == r["started"] == r["answered"] == 1 for r in rows))

    def test_timeout_and_fallback_share_a_start_without_pricing_the_timeout(self):
        f = self.scenario(agent.AssistantTest)
        client = f.open(TimeoutError(), agent.reply("luna", says=agent.ANSWER))
        self.assertEqual(200, f.ask(client).status_code)
        bad, good = cost_report(f.path, f.time)
        self.assertEqual((1, 0, 1, 0), tuple(bad[k] for k in ("unknown", "known_nanos", "started", "answered")))
        self.assertGreater(bad["unknown_ceiling_usd"], 0)
        self.assertEqual((1, 0, 1, 1), tuple(good[k] for k in ("metered", "started", "answered", "calls")))
        self.assertGreater(good["known_usd"], 0)
        self.assertEqual(0, f.ledger.held("2026-12 agent"))

    def test_invalid_counts_do_not_reduce_the_reservation_or_claim_zero_cost(self):
        f = self.scenario(agent.AssistantTest)
        base = agent.reply("luna", says=agent.ANSWER)
        bad = [None, {}, {"input_tokens": True, "output_tokens": 1}, {"input_tokens": 0, "output_tokens": 0},
               {"input_tokens": 10**30, "output_tokens": 5}, {"input_tokens": 3, "output_tokens": 1, "input_tokens_details": {"cached_tokens": 4}},
               {"input_tokens": 3, "output_tokens": 1, "total_tokens": 3},
               {"input_tokens": 3, "output_tokens": 1, "input_tokens_details": {"cache_write_tokens": False}}]
        client = f.open(*({**base, "usage": usage} for usage in bad), engines=[agent.LUNA], usd=3, daily_usd=3)
        for _ in bad:
            self.assertEqual(200, f.ask(client).status_code)
        row, = cost_report(f.path, f.time)
        self.assertEqual(len(bad), row["unknown"])
        self.assertEqual(0, row["metered"])
        self.assertEqual(f.month(), row["unknown_ceiling_micros"])
        self.assertGreater(f.month(), 0)

    def test_route_uses_same_cache_split_as_chat_and_preserves_unknown_reservation(self):
        split = (3, 3706, 53, 105)
        for model, data in (
            (route.LUNA, {"status": "completed", "output": [{"type": "message", "content": [{"type": "output_text", "text": route.GOOD}]}],
                          "usage": {"input_tokens": 3762, "input_tokens_details": {"cached_tokens": 3706, "cache_write_tokens": 53},
                                    "output_tokens": 105, "total_tokens": 3867}}),
            (route.HAIKU, {"stop_reason": "end_turn", "content": [{"type": "text", "text": route.GOOD}],
                           "usage": {"input_tokens": 3, "cache_read_input_tokens": 3706, "cache_creation_input_tokens": 53, "output_tokens": 105}}),
        ):
            with self.subTest(model=model.key):
                f = self.scenario(route.BackendTest)
                def ask(model, *args, user):
                    return model.read(data), .1
                client = f.open(ask, engines=[(model, "k")])
                token = f.token(client)
                self.assertEqual(200, f.ask(client, token).status_code)
                data["usage"]["total_tokens"] = 1
                self.assertEqual(200, f.ask(client, token).status_code)
                del data["usage"]
                self.assertEqual(200, f.ask(client, token).status_code)
                row, = cost_report(f.path, f.time)
                self.assertEqual((3, 3, 1, 2), tuple(row[k] for k in ("calls", "answered", "metered", "unknown")))
                self.assertEqual(split, tuple(row[k] for k in ("fresh", "cache_read", "cache_write", "output")))
                cost = vendors.AGENTS[model.key][0].cost(*split)
                self.assertEqual(round(cost * 1e9), row["known_nanos"])
                self.assertEqual(2 * route.ceiling(model, route.QUESTION), row["unknown_ceiling_micros"])
                self.assertEqual(route.micros(cost) + row["unknown_ceiling_micros"], f.ledger.spent("2026-12"))

    def test_route_unbilled_error_and_malformed_billed_reply_are_distinguished(self):
        f = self.scenario(route.BackendTest)
        client = f.open(route.Vendor(vendors.VendorError("busy"), route.GOOD, "bad", route.GOOD))
        token = f.token(client)
        for _ in range(2):
            self.assertEqual(200, f.ask(client, token).status_code)
        good, first = cost_report(f.path, f.time)
        self.assertEqual(("route", "haiku", 2, 0, 2), tuple(good[k] for k in ("task", "model", "calls", "started", "answered")))
        self.assertEqual(("route", "luna", 2, 2, 0, 1, 1), tuple(first[k] for k in ("task", "model", "calls", "started", "answered", "unbilled", "metered")))
        self.assertEqual(0, first["unknown"])
        self.assertEqual(1100, first["fresh"])
        self.assertAlmostEqual(route.LUNA.cost(1100, 22), first["known_usd"], places=9)

    def test_parallel_settlement_is_atomic_across_ledger_connections_and_retention_runs_at_midnight(self):
        f = self.scenario(route.BackendTest)
        ledgers = [Ledger(f.path), Ledger(f.path)]
        def settle(i):
            book = ledgers[i % 2]
            self.assertEqual("", book.reserve("2026-12", 50, 10000))
            book.settle("2026-12", 50, 10, Usage("2026-12-24", "route", "luna", True, True, (100, 0, 0, 0), usd=0.00001))
        with ThreadPoolExecutor(8) as pool:
            list(pool.map(settle, range(50)))
        row, = cost_report(f.path, f.time)
        self.assertEqual((50, 5000, 500000), tuple(row[k] for k in ("calls", "fresh", "known_nanos")))
        self.assertEqual(500, Ledger(f.path).total())
        expires = f.time + COST_DAYS * 86400 - 12 * 3600
        ledgers[0].sweep(expires - 1)
        self.assertEqual([row], cost_report(f.path, expires - 1))
        self.assertEqual([], cost_report(f.path, expires))
        ledgers[0].sweep(expires)
        self.assertEqual([], ledgers[0]._db.execute("SELECT * FROM task_usage").fetchall())
        self.assertEqual(500, ledgers[0].total())

    def test_read_only_cli_never_creates_a_database_and_reports_only_aggregates(self):
        f = self.scenario(route.BackendTest)
        stream = io.StringIO()
        with mock.patch.dict("os.environ", {"LEAP_DATABASE": f.path}, clear=True), mock.patch("time.time", return_value=f.time):
            with contextlib.redirect_stderr(io.StringIO()):
                self.assertEqual(2, start.main(["--costs"]))
            self.assertFalse(Path(f.path).exists())
            client = f.open()
            token = f.token(client)
            self.assertEqual(200, f.ask(client, token).status_code)
            before = Path(f.path).read_bytes()
            with contextlib.redirect_stdout(stream):
                self.assertEqual(0, start.main(["--costs"]))
            self.assertEqual(before, Path(f.path).read_bytes())
        result = json.loads(stream.getvalue())
        self.assertEqual("Asia/Seoul", result["timezone"])
        self.assertEqual(1, result["rows"][0]["calls"])
        self.assertNotIn(token, stream.getvalue())
        self.assertEqual(404, client.get("/v1/costs").status_code)
