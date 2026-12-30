import json
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import export
import vendors


class AgentTest(unittest.TestCase):
    def test_each_request_has_one_place_for_each_part_and_the_messages_come_last(self):
        for key, agents in vendors.AGENTS.items():
            self.assertEqual(2, len(agents))
            for agent in agents:
                body = json.dumps(agent.body)
                for part in ("{{instructions}}", "{{tools}}", "{{messages}}"):
                    self.assertEqual(1, body.count(json.dumps(part)), agent.name)
                self.assertEqual("{{messages}}", list(agent.body.values())[-1], agent.name)

    def test_the_format_is_the_one_that_was_checked_with_each_vendor(self):
        for agent in vendors.AGENTS["haiku"]:
            self.assertEqual({"effort": "medium"}, agent.body["output_config"])
            self.assertGreaterEqual(agent.body["max_tokens"], 8000)
            for refused in ("tool_choice", "thinking", "temperature", "stream"):
                self.assertNotIn(refused, agent.body)
        for agent in vendors.AGENTS["luna"]:
            self.assertIs(agent.body["store"], False)
            self.assertEqual(["reasoning.encrypted_content"], agent.body["include"])
            self.assertEqual({"effort": "medium"}, agent.body["reasoning"])
            self.assertGreaterEqual(agent.body["max_output_tokens"], 8000)
            self.assertNotIn("previous_response_id", agent.body)

    def test_the_default_model_is_the_connected_one_at_the_same_price(self):
        for model in export.requests()["models"]:
            default, careful = model["agent"]
            self.assertEqual((model["name"], model["price_in"], model["price_out"]), (default["name"], default["price_in"], default["price_out"]))
            self.assertEqual(model["body"]["model"], default["body"]["model"])
            self.assertGreater(careful["price_out"], default["price_out"])
            for agent in (default, careful):
                self.assertLess(agent["price_read"], agent["price_in"])
                self.assertAlmostEqual(agent["price_in"] * 1.25, agent["price_write"])


if __name__ == "__main__":
    unittest.main()
