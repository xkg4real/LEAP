import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent / "ask"))
import check


class AskTest(unittest.TestCase):
    def test_the_app_holds_the_weights_these_scripts_made(self):
        self.assertEqual([], check.check())

    def test_a_changed_weight_is_noticed(self):
        data = bytearray(check.embedded("intent.bin"))
        data[4_000:4_400] = bytes(400)
        self.assertTrue(check.golden(check.Intent(bytes(data)), check.Names(check.embedded("names.bin"))))


if __name__ == "__main__":
    unittest.main()
