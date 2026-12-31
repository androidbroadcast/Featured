"""Exercise the hosted runner's SDK retry boundary without invoking Gradle."""
import hashlib
from pathlib import Path
import runpy
import subprocess
import tempfile
import unittest
from unittest.mock import patch

sdk = runpy.run_path(str(Path(__file__).with_name("prepare-robolectric.py")))
prepare = sdk["prepare"]
LIMIT = """FAILURE: Build failed with an exception.

* What went wrong:
Configuration cache state could not be cached for task `:prepareRobolectricSdk`.
> Could not GET 'https://repo.maven.apache.org/maven2/org/robolectric/android-all-instrumented/14/sdk.jar'. Received status code 429 from server
"""
DISABLED = """FAILURE: Build failed with an exception.

* What went wrong:
Could not determine the dependencies of task ':prepareRobolectricSdk'.
> Could not resolve org.robolectric:android-all-instrumented:15-robolectric-13954326-i7.
  > Repository MavenRepo is disabled due to earlier error below:
    > Could not HEAD 'https://repo.maven.apache.org/maven2/org/jetbrains/kotlin/jvm/marker.jar'. Received status code 429 from server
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

    def test_rate_limited_marker_disables_central_before_the_sdk_request(self):
        self.invoke([(1, DISABLED), (0, "OK")], 0, [30])

    def test_stop_on_other_failures(self):
        for log in ("Compilation failed", LIMIT.replace("429", "404"), LIMIT.replace("robolectric", "example"),
                    DISABLED.replace("repo.maven.apache.org", "another.example.org"),
                    DISABLED.replace("org.robolectric", "other.group"), DISABLED.replace("429", "503"),
                    LIMIT.replace("prepareRobolectricSdk", "testDebugUnitTest"),
                    LIMIT.replace("Build failed with an exception.", "Build completed with 2 failures."),
                    LIMIT + "\n" + LIMIT.splitlines()[-1].replace("429", "403"),
                    LIMIT + "\nFAILURE: Another build failed."):
            with self.subTest(log=log):
                self.invoke([(3, log)], 3, [])


class SdkCacheTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        self.cache = self.root / "cache"
        self.source = self.root / "staged"
        self.source.mkdir()
        self.pins = {}
        for name in sdk["expected_sdks"]():
            (self.source / name).write_bytes(name.encode())
            self.pins[name] = hashlib.sha256(name.encode()).hexdigest()
        self.first, self.second = self.pins

    def stage(self, restored, status=0):
        response = subprocess.CompletedProcess([], status, "")
        with patch("builtins.print"), patch("subprocess.run", return_value=response) as run:
            try:
                result = sdk["stage"](self.cache, restored, self.source, self.pins)
            finally:
                self.assertEqual(run.call_count, 0 if restored else 1)
        self.assertEqual(result, status)

    def test_only_cold_runner_invokes_gradle(self):
        self.stage(False)
        self.assertEqual({p.name for p in self.cache.iterdir()}, self.pins.keys())
        (self.source / self.first).unlink()
        self.stage(True)

    def test_failed_or_corrupt_download_is_never_cached(self):
        self.stage(False, 1)
        self.assertFalse(self.cache.exists())
        (self.source / self.first).write_bytes(b"corrupt")
        with self.assertRaisesRegex(ValueError, "SHA-256"):
            self.stage(False)
        self.assertFalse(self.cache.exists())

    def test_reject_partial_extra_corrupt_and_linked_cache_without_fallback(self):
        self.stage(False)
        jar = self.cache / self.second
        jar.unlink()
        with self.assertRaisesRegex(ValueError, "Unexpected"):
            self.stage(True)
        jar.symlink_to(self.source / self.second)
        with self.assertRaisesRegex(ValueError, "regular"):
            self.stage(True)
        jar.unlink()
        jar.write_bytes(b"corrupt")
        with self.assertRaisesRegex(ValueError, "SHA-256"):
            self.stage(True)
        (self.cache / "unrelated").touch()
        with self.assertRaisesRegex(ValueError, "Unexpected"):
            self.stage(True)

    def test_reject_directory_symlink_even_for_valid_files(self):
        self.cache.symlink_to(self.source, target_is_directory=True)
        with self.assertRaisesRegex(ValueError, "Unexpected"):
            self.stage(True)

    def test_catalog_drift_requires_new_checksums(self):
        with patch.object(Path, "read_text", side_effect=[
                '[versions]\nrobolectricSdk34="new"\nrobolectricSdk35="other"',
                'sha1  old.jar\nsha2  other.jar']):
            with self.assertRaisesRegex(ValueError, "version catalog"):
                sdk["expected_sdks"]()


class NativeRepositoryTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.repo = Path(folder.name) / "native"
        self.path = Path("org/robolectric/nativeruntime-dist-compat/1.2.3")
        self.target = self.repo / self.path
        self.jar = self.target / "nativeruntime-dist-compat-1.2.3.jar"
        self.pom = self.jar.with_suffix(".pom")
        self.catalog = '[versions]\nrobolectricNative = "1.2.3"'
        self.pins = "\n".join(f"{hashlib.sha256(p.suffix.encode()).hexdigest()}  {p.name}"
                              for p in (self.pom, self.jar))

    def download(self, command, *, stdout, text, timeout):
        self.assertTrue(text)
        self.assertEqual(stdout, subprocess.PIPE)
        self.assertEqual(timeout, 315)
        self.assertEqual(command[command.index("--retry-max-time") + 1], "120")
        self.assertEqual(command[0], "curl")
        self.assertIn("--fail", command)
        self.assertEqual(command[command.index("--retry") + 1], "2")
        file = command[command.index("--output") + 1]
        self.assertEqual(command[-1], f"https://repo.maven.apache.org/maven2/{self.path}/{file.name}")
        file.write_bytes(file.suffix.encode())
        return subprocess.CompletedProcess(command, 0, "200")

    def stage(self, restored, effect=None):
        with patch.object(Path, "read_text", side_effect=[self.catalog, self.pins]), patch("builtins.print"):
            with patch("subprocess.run", side_effect=effect or self.download) as run:
                try:
                    sdk["stage_native"](self.repo, restored)
                finally:
                    if restored:
                        run.assert_not_called()
        return run.call_count

    def test_keep_both_original_maven_files_and_skip_network_on_cache_hit(self):
        self.assertEqual(self.stage(False), 2)
        self.assertEqual(set(self.target.iterdir()), {self.pom, self.jar})
        self.stage(True)

    def test_only_a_rate_limit_uses_the_mirror_even_if_curl_exits_zero(self):
        def fetch(command, **kwargs):
            if command[-1].endswith(".pom"):
                return self.download(command, **kwargs)
            if command[-1].startswith("https://repo.maven.apache.org/"):
                return subprocess.CompletedProcess(command, 0, "429")
            self.assertEqual(command[-1], f"https://maven-central.storage-download.googleapis.com/maven2/{self.path}/{self.jar.name}")
            self.jar.write_bytes(b".jar")
            return subprocess.CompletedProcess(command, 0, "200")

        self.assertEqual(self.stage(False, fetch), 3)
        self.stage(True)

    def test_repeated_limit_stops_and_non_success_responses_are_rejected(self):
        download = sdk["download_native"]
        with patch("builtins.print"), patch("subprocess.run") as run:
            run.return_value = subprocess.CompletedProcess([], 22, "429")
            with self.assertRaisesRegex(RuntimeError, "All sources"):
                download(self.path, self.jar)
            self.assertEqual(run.call_count, 2)
            for code, status, error in ((0, "302", ValueError), (22, "404", subprocess.CalledProcessError)):
                run.reset_mock()
                run.return_value = subprocess.CompletedProcess([], code, status)
                with self.assertRaises(error):
                    download(self.path, self.jar)
                run.assert_called_once()

    def test_reject_broken_cache_without_contacting_central(self):
        self.stage(False)
        self.pom.write_bytes(b"modified")
        with self.assertRaisesRegex(ValueError, "SHA-256"):
            self.stage(True)
        self.pom.write_bytes(b".pom")
        self.jar.unlink()
        with self.assertRaisesRegex(ValueError, "Unexpected"):
            self.stage(True)
        self.jar.symlink_to(self.pom)
        with self.assertRaisesRegex(ValueError, "regular file"):
            self.stage(True)

    def test_reject_extra_versions_and_links_above_the_payloads(self):
        self.stage(False)
        self.target.with_name("9.0.0").mkdir()
        with self.assertRaisesRegex(ValueError, "Unexpected native"):
            self.stage(True)
        self.target.with_name("9.0.0").rmdir()
        actual = (self.repo / "org").rename(self.repo.parent / "other")
        (self.repo / "org").symlink_to(actual, target_is_directory=True)
        with self.assertRaisesRegex(ValueError, "Unexpected native"):
            self.stage(True)

    def test_catalog_mismatch_or_failed_download_stops_staging(self):
        self.catalog = self.catalog.replace("1.2.3", "1.2.4")
        with self.assertRaisesRegex(ValueError, "version catalog"):
            self.stage(False)
        self.assertFalse(self.repo.exists())
        self.catalog = self.catalog.replace("1.2.4", "1.2.3")
        with self.assertRaises(subprocess.CalledProcessError):
            self.stage(False, subprocess.CalledProcessError(22, "curl"))
