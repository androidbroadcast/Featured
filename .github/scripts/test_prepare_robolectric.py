"""Exercise the hosted runner's SDK retry boundary without invoking Gradle."""
from pathlib import Path
import runpy
import subprocess
import unittest
from unittest.mock import patch

prepare = runpy.run_path(str(Path(__file__).with_name("prepare-robolectric.py")))["prepare"]
LIMIT = """FAILURE: Build failed with an exception.

* What went wrong:
Configuration cache state could not be cached for task `:prepareRobolectricSdk`.
> Could not GET '/org/robolectric/android-all-instrumented/14/sdk.jar'. Received status code 429 from server
"""


class PrepareSdkTest(unittest.TestCase):
    def invoke(self, outputs, expected, delays):
        calls = [subprocess.CompletedProcess([], code, log) for code, log in outputs]
        with patch("time.sleep") as sleep, patch("subprocess.run", side_effect=calls) as run, patch("builtins.print"):
            self.assertEqual(prepare(), expected)
        self.assertEqual(run.call_count, len(outputs))
        for call in run.call_args_list:
            self.assertEqual(call.args[0], ["./gradlew", "--console=plain", ":prepareRobolectricSdk"])
        self.assertEqual([call.args[0] for call in sleep.call_args_list], delays)

    def test_limit_with_recovery_and_exhaustion(self):
        self.invoke([(1, LIMIT), (0, "OK")], 0, [30])
        self.invoke([(1, LIMIT), (1, LIMIT), (2, LIMIT)], 2, [30, 120])

    def test_stop_on_other_failures(self):
        for log in ("Compilation failed", LIMIT.replace("429", "404"), LIMIT.replace("robolectric", "example"),
                    LIMIT.replace("prepareRobolectricSdk", "testDebugUnitTest"),
                    LIMIT.replace("Build failed with an exception.", "Build completed with 2 failures."),
                    LIMIT + "\n" + LIMIT.splitlines()[-1].replace("429", "403"),
                    LIMIT + "\nFAILURE: Another build failed."):
            with self.subTest(log=log):
                self.invoke([(3, log)], 3, [])
