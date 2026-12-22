"""Host-side guards for the opt-in Android probe. No device, Gradle or Firebase needed."""
import contextlib
import importlib.util
import io
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import Mock, call, patch

spec = importlib.util.spec_from_file_location("probe", Path(__file__).resolve().parents[1] / "check-firebase-live.py")
probe = importlib.util.module_from_spec(spec)
spec.loader.exec_module(probe)


class ConfigurationTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.path = Path(directory.name) / "google-services.json"
        self.key = "A" + "0" * 38
        self.client = {
            "client_info": {"mobilesdk_app_id": "1:123:android:abc",
                            "android_client_info": {"package_name": probe.PACKAGE}},
            "api_key": [{"current_key": self.key}],
        }
        self.config = {"project_info": {"project_id": "test", "project_number": "123"},
                       "client": [{"client_info": {}}, self.client]}

    def parse(self, project="test"):
        self.path.write_text(json.dumps(self.config))
        return probe.configuration(self.path, project)

    def test_selects_only_the_designated_android_client(self):
        self.assertEqual(self.parse(), dict(project="test", sender="123", appId="1:123:android:abc", apiKey=self.key))

    def test_rejects_mismatched_project_package_or_sender(self):
        with self.assertRaises(ValueError):
            self.parse("other")
        self.client["client_info"]["android_client_info"]["package_name"] = "other.app"
        with self.assertRaises(ValueError):
            self.parse()
        self.client["client_info"]["android_client_info"]["package_name"] = probe.PACKAGE
        self.config["project_info"]["project_number"] = "999"
        with self.assertRaises(ValueError):
            self.parse()

    def test_rejects_ambiguous_clients_and_keys(self):
        self.config["client"].append(self.client)
        with self.assertRaises(ValueError):
            self.parse()
        self.config["client"].pop()
        self.client["api_key"].append({"current_key": self.key})
        with self.assertRaises(ValueError):
            self.parse()

    def test_rejects_private_keys_and_paths_in_checkout(self):
        self.config["private_key"] = "never print me"
        with self.assertRaises(ValueError) as error:
            self.parse()
        self.assertNotIn("never print me", str(error.exception))
        self.assertNotIn(self.key, str(error.exception))
        with self.assertRaisesRegex(ValueError, "outside"):
            probe.configuration(probe.ROOT / "google-services.json", "test")
        link = self.path.parent / "symlink"
        link.symlink_to(probe.ROOT / "google-services.json")
        with self.assertRaisesRegex(ValueError, "outside"):
            probe.configuration(link, "test")

    def test_requires_explicit_live_opt_in_device_and_configuration(self):
        for args in ([], ["--live"], ["--live", "--device", "phone"], ["--rehearse"],
                     ["--build-only", "--project", "x"], ["--rehearse", "--live"],
                     ["--rehearse", "--device", "phone", "--config", "x"],
                     ["--li", "--device", "phone", "--config", "x", "--project", "test"]):
            with self.subTest(args=args), self.assertRaises(SystemExit), contextlib.redirect_stderr(io.StringIO()):
                probe.arguments(args)


class RunnerTest(unittest.TestCase):
    def setUp(self):
        self.device = probe.Device("phone", True)
        self.device.command = Mock(return_value="Success")
        self.report = ["INSTRUMENTATION_STATUS_CODE: 1", "INSTRUMENTATION_STATUS: stack=private",
                       probe.STATUS + "PASS live scenario run", "INSTRUMENTATION_STATUS_CODE: 2",
                       "INSTRUMENTATION_STATUS_CODE: 0", "OK (1 test)", "INSTRUMENTATION_CODE: -1"]

    def test_config_uses_stdin_only_and_raw_output_is_not_echoed(self):
        with patch.object(probe.subprocess, "Popen") as popen, contextlib.redirect_stdout(io.StringIO()) as output:
            process = popen.return_value.__enter__.return_value
            process.stdout = self.report
            process.wait.return_value = 0
            self.device.instrument("live", "scenario", "LiveTest", dict(token="run", apiKey="secret"))
            self.assertNotIn("secret", repr(popen.call_args))
        args, kwargs = self.device.command.call_args
        self.assertNotIn("secret", repr(args))
        self.assertEqual(json.loads(kwargs["data"])["apiKey"], "secret")
        self.assertNotIn("private", output.getvalue())

    def test_skipped_crashed_stale_and_wrong_mode_are_never_passes(self):
        for lines in (self.report[:-1], self.report[:2] + self.report[3:],
                      self.report[:4] + ["INSTRUMENTATION_STATUS_CODE: -4"] + self.report[5:]):
            with self.assertRaises(RuntimeError):
                probe.read_report(lines, "live", "scenario", "run")
        for args in (("live", "scenario", "stale"), ("live", "restart", "run"), ("rehearse", "scenario", "run")):
            with self.assertRaises(RuntimeError):
                probe.read_report(self.report, *args)

    def test_preexisting_installations_are_untouched(self):
        self.device.command.return_value = "package:" + probe.PACKAGE + ".test"
        with self.assertRaises(RuntimeError):
            self.device.run(Path("apk"), "rehearse", {})
        self.device.command.assert_called_once_with("shell", "pm", "list", "packages", "-u", probe.PACKAGE)

    def test_stops_on_failure_and_cleans_up_only_owned_packages(self):
        self.device.instrument = Mock(side_effect=RuntimeError("test failed"))
        with self.assertRaisesRegex(RuntimeError, "test failed"):
            self.device.run(Path("apk"), "live", {})
        self.device.instrument.assert_called_once()
        self.assertEqual(self.device.command.call_args_list[-2:],
                         [call("uninstall", probe.PACKAGE + ".test"), call("uninstall", probe.PACKAGE)])

    def test_live_uses_the_same_run_for_the_network_disabled_restart(self):
        self.device.instrument = Mock()
        with contextlib.redirect_stdout(io.StringIO()):
            self.device.run(Path("apk"), "live", {})
        first, second = self.device.instrument.call_args_list
        self.assertEqual(first.args[:3], ("live", "scenario", "LiveTest"))
        self.assertEqual(second.args[:3], ("live", "restart", "RestartTest"))
        self.assertEqual(first.args[3]["token"], second.args[3]["token"])
        self.assertIn(call("shell", "am", "force-stop", probe.PACKAGE), self.device.command.call_args_list)
        self.assertIn("offline", self.device.command.call_args_list[-4].args[-1])


if __name__ == "__main__":
    unittest.main()
