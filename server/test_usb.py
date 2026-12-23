import io
import os
import subprocess
import unittest
from contextlib import redirect_stderr, redirect_stdout
from unittest.mock import patch

from server import run_usb


class UsbLauncherTest(unittest.TestCase):
    def invoke(self, *flags, fail_at=None):
        calls = []

        def run(cmd, **kwargs):
            calls.append((list(cmd), kwargs["env"].get("MISTRAL_API_KEY")))
            if fail_at and fail_at in cmd:
                raise subprocess.CalledProcessError(1, cmd)
            return subprocess.CompletedProcess(cmd, 0)

        with patch.object(run_usb.shutil, "which", return_value="adb"), \
                patch.dict(os.environ, MISTRAL_API_KEY="placeholder"), \
                patch("sys.argv", ["run_usb.py", *flags]), patch.object(subprocess, "run", side_effect=run), \
                redirect_stdout(io.StringIO()), redirect_stderr(io.StringIO()):
            if fail_at:
                with self.assertRaises(SystemExit):
                    run_usb.main()
            else:
                self.assertEqual(run_usb.main(), 0)
        return calls

    def test_mock_does_not_pass_keys_and_forwards_usb_only(self):
        calls = self.invoke()
        self.assertTrue(all(key is None for _, key in calls))
        self.assertEqual(calls[-3][0], ["adb", "-d", "reverse", "--no-rebind", "tcp:8787", "tcp:8787"])
        self.assertEqual(calls[-2][0][1:], ["-m", "server"])
        self.assertEqual(calls[-1][0], ["adb", "-d", "reverse", "--remove", "tcp:8787"])

    def test_live_passes_key_only_to_gateway_and_not_via_arguments(self):
        calls = self.invoke("--live")
        self.assertEqual([cmd[1:] for cmd, key in calls if key], [["-m", "server", "--live"]])
        self.assertNotIn("placeholder", str([cmd for cmd, _ in calls]))

    def test_never_replaces_or_removes_an_existing_mapping(self):
        calls = self.invoke(fail_at="--no-rebind")
        self.assertIn("--no-rebind", calls[-1][0])
        self.assertFalse(any("--remove" in cmd or "server" in cmd for cmd, _ in calls))

    def test_usb_forwards_the_selected_profile_only_to_the_server(self):
        calls = self.invoke("--live", "--provider", "small")
        self.assertEqual([cmd[1:] for cmd, key in calls if key],
                         [["-m", "server", "--live", "--provider", "small"]])

    def test_invalid_profiles_fail_before_installation_or_usb_commands(self):
        for flags in [["--provider", "small"], ["--live", "--provider", "unknown"]]:
            with patch("sys.argv", ["run_usb.py", *flags]), patch.object(subprocess, "run") as run, \
                    redirect_stderr(io.StringIO()), self.assertRaises(SystemExit):
                run_usb.main()
            run.assert_not_called()
