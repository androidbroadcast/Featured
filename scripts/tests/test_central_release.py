"""Simulate the Central boundary without credentials, network access or publication."""
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch
from urllib.error import HTTPError

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import central_release as central

VERSION = "2.0.0-rc01"


class CentralReleaseTest(unittest.TestCase):
    @patch.object(central, "fetch", return_value=b"<project/>")
    def test_existing_version_is_verified_without_another_upload(self, fetch):
        self.assertFalse(central.needs_upload(VERSION, 2, "push"))
        self.assertEqual(fetch.call_count, 32)
        self.assertEqual(sum("gradle.plugin" in call.args[0].name for call in fetch.call_args_list), 2)

    @patch.object(central, "fetch", return_value=None)
    def test_missing_poms_allow_only_the_first_attempt(self, fetch):
        self.assertTrue(central.needs_upload(VERSION, 1, "push"))
        with self.assertRaisesRegex(ValueError, "Check the original Central deployments"):
            central.needs_upload(VERSION, 2, "push")
        with self.assertRaisesRegex(ValueError, "Check the original Central deployments"):
            central.needs_upload(VERSION, 1, "workflow_dispatch")

    def test_only_one_deployment_visible(self):
        for plugin_first in (True, False):
            with self.subTest(plugin_first=plugin_first):
                def incomplete(path):
                    plugin = "gradle.plugin" in path.name or "featured-gradle-plugin" in path.name
                    return b"<project/>" if plugin == plugin_first else None

                with patch.object(central, "fetch", side_effect=incomplete):
                    with self.assertRaisesRegex(ValueError, "Partial publication"):
                        central.needs_upload(VERSION, 1, "push")

    @patch.object(central.time, "sleep")
    @patch.object(central, "urlopen")
    def test_network_errors_do_not_count_as_missing_coordinates(self, urlopen, sleep):
        path = central.pom_paths(VERSION)[0]
        for code in (401, 403, 429, 500):
            with self.subTest(code=code):
                urlopen.side_effect = HTTPError("example", code, "", {}, None)
                with self.assertRaises(HTTPError):
                    central.fetch(path)
        urlopen.side_effect = HTTPError("example", 404, "", {}, None)
        self.assertIsNone(central.fetch(path))

    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.stage = Path(folder.name) / "stage"
        self.out = Path(folder.name) / "public"
        self.stage.mkdir()
        (self.stage / "marker.pom").write_bytes(b"staged")
        (self.stage / "marker.pom.asc").write_bytes(b"signature")
        (self.stage / "maven-metadata-local.xml").touch()

    @patch.object(central.time, "sleep")
    def test_wait_for_missing_signatures_and_reuse_successful_downloads(self, sleep):
        def slow_signature(path):
            if path.suffix == ".asc" and not sleep.called:
                return None
            return b"public"

        with patch.object(central, "fetch", side_effect=slow_signature) as fetch:
            central.download(self.stage, self.out, timeout=3600)
            self.assertEqual(fetch.call_count, 3)
        self.assertEqual((self.out / "marker.pom").read_bytes(), b"public")
        self.assertEqual((self.out / "marker.pom.asc").read_bytes(), b"public")
        self.assertFalse((self.out / "maven-metadata-local.xml").exists())
        with self.assertRaisesRegex(ValueError, "empty directory"):
            central.download(self.stage, self.out, timeout=0)

    @patch.object(central, "fetch", return_value=None)
    def test_missing_public_files_fail_after_timeout(self, fetch):
        with self.assertRaisesRegex(ValueError, "Timed out waiting"):
            central.download(self.stage, self.out, timeout=0)

    @patch.object(central.subprocess, "run")
    def test_bad_signature_or_no_verified_signer_fails(self, run):
        for code, output in [(1, "[GNUPG:] BADSIG"), (0, "")]:
            run.return_value.returncode = code
            run.return_value.stdout = output
            with self.assertRaisesRegex(ValueError, "Signature verification failed"):
                central.signatures(self.stage, self.stage / "marker.pom")
