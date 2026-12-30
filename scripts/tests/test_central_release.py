"""Simulate the Central boundary without credentials, network access or publication."""
import os
from pathlib import Path
import runpy
import sys
import tempfile
import unittest
from unittest.mock import patch
from urllib.error import HTTPError

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import central_release as central

SCRIPT = Path(__file__).resolve().parents[1] / "stage-publications.py"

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


class ReleaseCommandTest(unittest.TestCase):
    def setUp(self):
        work = tempfile.TemporaryDirectory()
        self.addCleanup(work.cleanup)
        self.repo = Path(work.name) / "stage"
        self.key = Path(work.name) / "keyring"
        self.promote = ["--publish", "--promote-rc", str(self.key)]

    def stage(self, version, ref, flags):
        args = [str(SCRIPT), "--repo", str(self.repo), *flags]
        with patch.object(sys, "argv", args), patch("candidate_version.read_version", return_value=version), \
                patch.dict(os.environ, GITHUB_REF=ref, GITHUB_RUN_ATTEMPT="1", GITHUB_EVENT_NAME="push"):
            runpy.run_path(str(SCRIPT), run_name="__main__")

    @patch("subprocess.run")
    def test_refuse_another_tag_or_missing_safeguards_before_gradle(self, run):
        for version, ref, flags in (
            (VERSION, "refs/heads/main", self.promote),
            (VERSION, "refs/tags/v2.0.0-rc02", self.promote),
            ("2.0.0", "refs/tags/v2.0.0", self.promote),
            (VERSION, f"refs/tags/v{VERSION}", ["--publish"]),
            (VERSION, f"refs/tags/v{VERSION}", self.promote[1:]),
        ):
            with self.subTest(version=version, ref=ref, flags=flags), self.assertRaises(ValueError):
                self.stage(version, ref, flags)
        run.assert_not_called()

    @patch("builtins.print")
    @patch("publication.verify_graph")
    @patch("central_release.verify_public")
    @patch("central_release.signatures")
    @patch("central_release.needs_upload")
    @patch("subprocess.run")
    def test_verify_every_upload_and_skip_existing_deployments(self, run, upload, signatures, public, graph, output):
        for absent in (True, False):
            with self.subTest(absent=absent):
                upload.return_value = absent
                run.reset_mock()
                self.stage(VERSION, f"refs/tags/v{VERSION}", self.promote)
                commands = [call.args[0] for call in run.call_args_list]
                self.assertIn("--dry-run", commands[0])
                self.assertNotIn("--init-script", commands[1])
                self.assertIn("--signed", commands[2])
                self.assertEqual(len(commands), 4 if absent else 3)
                if absent:
                    self.assertIn("-PmavenCentralAutomaticPublishing=true", commands[-1])
                    self.assertIn("-PmavenCentralDeploymentValidation=PUBLISHED", commands[-1])
                    self.assertEqual(commands[0][-10:], commands[-1][-10:])
                signatures.assert_called_with(self.repo, self.key)
                upload.assert_called_with(VERSION, 1, "push")
        self.assertEqual(public.call_count, 2)
        self.assertEqual(graph.call_count, 2)
