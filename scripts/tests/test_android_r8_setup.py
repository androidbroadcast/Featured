"""Exercise SDK preparation with isolated executables and no real SDK installation."""

import os
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path


ROOT = Path(__file__).resolve().parents[2]


class AndroidR8SetupTest(unittest.TestCase):
    def setUp(self):
        work = tempfile.TemporaryDirectory()
        self.addCleanup(work.cleanup)
        self.work = Path(work.name).resolve()
        self.sdk = self.work / "sdk"
        self.sdk.mkdir()
        self.bin = self.work / "bin"
        self.bin.mkdir()
        # Allow only the shell tools used by the setup script, never the host's sdkmanager or Gradle.
        for name in ("chmod", "dirname", "git", "mkdir", "tail"):
            (self.bin / name).symlink_to(shutil.which(name))
        self.bash = shutil.which("bash")
        self.env = dict(os.environ, PATH=str(self.bin), ANDROID_HOME=str(self.sdk), ANDROID_SDK_ROOT=str(self.sdk))
        self.out = self.work / "evidence"

    def executable(self, path, text):
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text("#!/bin/sh\nset -eu\n" + text)
        path.chmod(0o700)

    def prepare(self):
        return subprocess.run(
            [self.bash, "scripts/prepare-android-r8.sh", "--out", self.out, "--install-missing"],
            cwd=ROOT, env=self.env, text=True, capture_output=True,
        )

    def assert_stages(self, *stages):
        self.assertEqual((self.out / "stages.txt").read_text().splitlines(), list(stages))

    def test_sdk_local_manager_is_found_and_rechecked(self):
        manager = self.sdk / "cmdline-tools/latest/bin/sdkmanager"
        self.executable(manager, """
[ "$#" -eq 5 ]
[ "$1" = "--sdk_root=$ANDROID_HOME" ]
[ "$2" = "--install" ]
[ "$3" = "platforms;android-36" ]
[ "$4" = "platforms;android-37.0" ]
[ "$5" = "build-tools;37.0.0" ]
mkdir -p "$ANDROID_HOME/platforms/android-36" "$ANDROID_HOME/platforms/android-37.0" \
    "$ANDROID_HOME/build-tools/37.0.0"
: > "$ANDROID_HOME/platforms/android-36/android.jar"
: > "$ANDROID_HOME/platforms/android-37.0/android.jar"
: > "$ANDROID_HOME/build-tools/37.0.0/dexdump"
chmod +x "$ANDROID_HOME/build-tools/37.0.0/dexdump"
""")
        # Stop just after a successful recheck; executing real Gradle is out of this unit test's scope.
        self.executable(self.bin / "python3", "echo SDK_RECHECK_PROBE >&2\nexit 74\n")
        result = self.prepare()
        self.assertEqual(result.returncode, 74, result.stderr)
        self.assertEqual((self.out / "sdkmanager-path.txt").read_text().strip(), str(manager))
        self.assert_stages("sdk-check", "sdk-install", "sdk-recheck", "unittest")
        self.assertIn("SDK_RECHECK_PROBE", (self.out / "stderr.log").read_text())

    def test_path_manager_takes_precedence_and_preserves_rc(self):
        self.executable(self.sdk / "cmdline-tools/latest/bin/sdkmanager", "exit 99\n")
        manager = self.bin / "sdkmanager"
        self.executable(manager, "exit 73\n")
        result = self.prepare()
        self.assertEqual(result.returncode, 73, result.stderr)
        self.assertEqual((self.out / "exit-code.txt").read_text().strip(), "73")
        self.assertEqual((self.out / "sdkmanager-path.txt").read_text().strip(), str(manager))
        self.assert_stages("sdk-check", "sdk-install")

    def test_missing_manager_has_an_explicit_diagnostic(self):
        result = self.prepare()
        self.assertEqual(result.returncode, 1, result.stderr)
        self.assert_stages("sdk-check", "sdk-install")
        self.assertIn("sdkmanager not found in PATH", (self.out / "stderr.log").read_text())
        self.assertIn("cmdline-tools/latest/bin", (self.out / "stderr.log").read_text())
        self.assertIn("platforms;android-36", (self.out / "sdk-missing.txt").read_text())
