"""Test generator contracts in memory without writing or reading test.jsonl."""
import json
import re
import unittest
from collections import Counter
from dataclasses import replace
from datetime import datetime
from itertools import combinations
from unittest.mock import patch

if __package__:
    from . import generate as g
else:
    import generate as g


def money(text):
    return int(re.search(r"[\d,]+원", text).group()[:-1].replace(",", ""))


class CorpusTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.rows = list(g.generate())

    def test_reproducible_and_unique(self):
        g.validate(self.rows)
        for first, second in zip(self.rows, g.generate(), strict=True):
            self.assertEqual(first, second)
        self.assertEqual(Counter(r["split"] for r in self.rows), {"train": 3400, "val": 544, "test": 1020})
        self.assertEqual(len({g.encode(r["input"]) for r in self.rows}), len(self.rows))
        self.assertEqual(json.loads(g.encode(self.rows[0])), self.rows[0])

    def test_split_separation_covers_templates_and_visible_questions(self):
        groups = {s: [r for r in self.rows if r["split"] == s] for s in g.STYLES}
        for left, right in combinations(groups.values(), 2):
            for field in ("issuer", "merchant", "template"):
                self.assertTrue({r["family"][field] for r in left}.isdisjoint(r["family"][field] for r in right))
            self.assertTrue({r["input"]["question"] for r in left}.isdisjoint(r["input"]["question"] for r in right))
        for rows in groups.values():
            self.assertEqual({r["input"]["space"] for r in rows}, {g.ALL, g.BANK, g.EXPENSE, g.ASSET, g.SAVINGS})
            self.assertEqual({r["target"]["intent"] for r in rows}, set.union(*g.INTENTS.values()))

    def test_numeric_households_and_positive_answers_do_not_repeat_across_splits(self):
        budgets = {split: set() for split in g.STYLES}
        answers = {split: set() for split in g.STYLES}
        for row in self.rows:
            split, target = row["split"], row["target"]
            if target["intent"] == "salary_after_expenses":
                # Ignore order, unit formatting and all fictional names.
                budget = tuple(sorted(money(p) for p in row["input"]["plans"]))
                budgets[split].add(budget)
            if target["amount_krw"]:
                answers[split].add((target["intent"], target["amount_krw"]))
        self.assertEqual({s: len(b) for s, b in budgets.items()}, {"train": 100, "val": 16, "test": 30})
        for left, right in combinations(g.STYLES, 2):
            self.assertFalse(budgets[left] & budgets[right])
            self.assertFalse(answers[left] & answers[right])

    def test_changed_names_cannot_hide_an_answer_collision(self):
        salary = {r["split"]: r for r in self.rows if r["target"]["intent"] == "salary"}
        train, test = salary["train"], salary["test"]
        with self.assertRaisesRegex(ValueError, "positive answer reused"):
            g.validate([train, {**test, "target": train["target"]}])

    def test_leakage_and_malformed_labels_are_rejected(self):
        first = self.rows[0]
        for field in ("issuer", "merchant", "template"):
            wrong = {**first["family"], field: self.rows[-1]["family"][field]}
            with self.assertRaises(ValueError):
                g.validate([{**first, "family": wrong}])
        with self.assertRaises(ValueError):
            g.validate([first, first])
        with patch.dict(g.STYLES, test=replace(g.STYLES["test"], notice=g.STYLES["train"].notice)):
            with self.assertRaises(ValueError):
                g.validate([first])
        blocked = next(r for r in self.rows if r["target"]["decision"] == "refuse")
        for change in ({"amount_krw": 0}, {"count": False}, {"count": -1}, {"decision": "execute"}, {"url": ""}):
            with self.assertRaises(ValueError):
                g.validate([{**blocked, "target": {**blocked["target"], **change}}])

    def test_scheduled_expenses_ignore_transfers_and_actual_salary(self):
        for row in self.rows:
            target = row["target"]
            if target["intent"] == "salary_after_expenses":
                plans = row["input"]["plans"]
                salary = next(money(p) for p in plans if "급여" in p)
                actual = money(row["input"]["notices"][0])
                self.assertNotEqual(salary, actual)
                expenses = sum(money(p) for p in plans if "구독" in p or "통신비" in p)
                self.assertEqual(target["amount_krw"], salary - expenses)

    def test_goal_progress_uses_confirmed_plans_only(self):
        counts = set()
        for row in self.rows:
            target = row["target"]
            if target["intent"].endswith("_goal"):
                plans = row["input"]["plans"]
                confirmed = [money(p) for p in plans if "확인 완료" in p]
                goal = next(money(p) for p in plans if "목표" in p)
                self.assertEqual(target["amount_krw"], max(0, goal - sum(confirmed)))
                self.assertEqual(target["count"], len(confirmed))
                if target["intent"] == "combined_goal":
                    counts.add(len(confirmed))
        self.assertEqual(counts, {0, 1, 2})

    def test_mirrors_pairs_and_duplicate_boundaries(self):
        for row in self.rows:
            target = row["target"]
            intent = target["intent"]
            if intent in ("mirror", "savings_pair", "cma_pair", "duplicate", "unmatched"):
                first, second = row["input"]["notices"]
                self.assertEqual(money(first), money(second))
                expected = 121 if intent in ("duplicate", "unmatched") else 120
                def seconds(text):
                    hour, minute, sec = map(int, re.search(r"\d\d:\d\d:\d\d", text).group().split(":"))
                    return hour * 3600 + minute * 60 + sec
                self.assertEqual(seconds(second) - seconds(first), expected)
                self.assertEqual(target["count"], {"unmatched": 0, "duplicate": 2}.get(intent, 1))
                self.assertEqual(target["amount_krw"], None if intent == "unmatched" else money(first))

    def test_expense_and_subscription_limits(self):
        for row in self.rows:
            plans, target = row["input"]["plans"], row["target"]
            if target["intent"] == "expense_limit":
                excess = sum(money(p) for p in plans[:-1]) - money(plans[-1])
                self.assertEqual(target["amount_krw"], max(0, excess))
            if target["intent"] == "count_limit":
                limit = int(re.search(r"(\d+)건", plans[-1]).group(1))
                self.assertIsNone(target["amount_krw"])
                self.assertEqual(target["count"], max(0, sum("구독" in p for p in plans[:-1]) - limit))

    def test_cycle_delta_and_recharge_boundary(self):
        def days(text):
            return [datetime(2028, int(m), int(d)) for m, d in re.findall(r"(\d+)월 (\d+)일", text)]

        for row in self.rows:
            data, target = row["input"], row["target"]
            intent = target["intent"]
            if intent not in ("increase", "recurring", "single", "recharge"):
                continue
            latest = data["notices"][-1]
            today = days(latest)[0]
            if data["plans"]:
                due = max(days(data["plans"][0]))
                self.assertEqual((today - due).days, 7 if intent == "recharge" else 8)
            else:
                prior = data["notices"][0]
                gap = (today - days(prior)[0]).days
                self.assertIn(gap, [35] if intent == "single" else range(27, 35))
            expected = money(latest) - money(data["notices"][0]) if intent == "increase" else money(latest)
            self.assertEqual(target["amount_krw"], expected)
            self.assertEqual(target["count"], 2 if intent in ("increase", "recurring") else 1)

    def test_bad_notices_and_refusals_never_yield_money(self):
        reasons = Counter()
        for row in self.rows:
            data, target = row["input"], row["target"]
            if target["decision"] in ("refuse", "ignore"):
                reasons[target["intent"]] += 1
                self.assertIsNone(target["amount_krw"])
                self.assertEqual(target["count"], 0)
                if target["intent"] == "invalid":
                    self.assertRegex(data["notices"][0], r"승인 거절|USD|외 1건|예정|,00원")
        self.assertEqual(set(reasons), g.INTENTS["refuse"] | g.INTENTS["ignore"])


if __name__ == "__main__":
    unittest.main()
