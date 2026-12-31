"""Simulate the Central boundary without credentials, network access or publication."""
import json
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
    @patch.dict(os.environ, GITHUB_RUN_ATTEMPT="1", GITHUB_RUN_ID="42", GITHUB_REPOSITORY="owner/repo", GITHUB_SHA="abc")
    @patch.object(central.subprocess, "check_output")
    def test_require_proof_of_queue_cancellation_on_every_previous_attempt(self, api):
        self.assertTrue(central.first_runner())
        api.assert_not_called()
        queued = dict(name="Publish to Maven Central", run_id=42, run_attempt=1, head_sha="abc", status="completed",
                      conclusion="cancelled", runner_id=0, runner_name="", steps=[])

        def response(*jobs, count=None):
            return json.dumps(dict(jobs=jobs, total_count=len(jobs) if count is None else count))

        os.environ["GITHUB_RUN_ATTEMPT"] = "2"
        api.return_value = response(queued, {"name": "Publish XCFramework to GitHub Release"})
        self.assertTrue(central.first_runner())
        api.assert_called_with(["gh", "api", "repos/owner/repo/actions/runs/42/attempts/1/jobs"])
        for invalid in [response(), response(queued, queued), response(queued, count=2)]:
            api.return_value = invalid
            self.assertFalse(central.first_runner())
        for field, value in (("runner_id", 1), ("runner_name", "mac"), ("steps", [{"number": 1}]),
                             ("run_attempt", 2), ("run_id", 43), ("head_sha", "def"), ("status", "queued"),
                             ("conclusion", "failure"), ("name", "Another job")):
            with self.subTest(field=field):
                api.return_value = response({**queued, field: value})
                self.assertFalse(central.first_runner())

        os.environ["GITHUB_RUN_ATTEMPT"] = "3"
        second = response({**queued, "run_attempt": 2})
        api.side_effect = [second, response(queued), second, response({**queued, "runner_id": 1})]
        self.assertTrue(central.first_runner())
        self.assertFalse(central.first_runner())

    @patch.object(central, "fetch", return_value=b"<project/>")
    def test_existing_version_is_verified_without_another_upload(self, fetch):
        self.assertFalse(central.needs_upload(VERSION, prepared=False, event="push"))
        self.assertEqual(fetch.call_count, 32)
        self.assertEqual(sum("gradle.plugin" in call.args[0].name for call in fetch.call_args_list), 2)

    @patch.object(central, "fetch", return_value=None)
    def test_missing_poms_require_verified_preparation_on_the_initial_tag_push(self, fetch):
        self.assertTrue(central.needs_upload(VERSION, prepared=True, event="push"))
        with self.assertRaisesRegex(ValueError, "Check the original Central deployments"):
            central.needs_upload(VERSION, prepared=False, event="push")
        with self.assertRaisesRegex(ValueError, "Check the original Central deployments"):
            central.needs_upload(VERSION, prepared=True, event="workflow_dispatch")

    def test_only_one_deployment_visible(self):
        for plugin_first in (True, False):
            with self.subTest(plugin_first=plugin_first):
                def incomplete(path):
                    plugin = "gradle.plugin" in path.name or "featured-gradle-plugin" in path.name
                    return b"<project/>" if plugin == plugin_first else None

                with patch.object(central, "fetch", side_effect=incomplete):
                    with self.assertRaisesRegex(ValueError, "Partial publication"):
                        central.needs_upload(VERSION, prepared=True, event="push")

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

    @patch.object(central.time, "sleep")
    @patch.object(central, "urlopen")
    def test_rate_limit_delays_only_public_reads_and_never_grants_upload(self, urlopen, sleep):
        path = central.pom_paths(VERSION)[0]
        limited = HTTPError("example", 429, "", {"Retry-After": "47"}, None)
        unavailable = HTTPError("example", 503, "", {"Retry-After": "unrecognized"}, None)
        urlopen.side_effect = [limited, unavailable, HTTPError("example", 404, "", {}, None)]
        self.assertIsNone(central.fetch(path))
        self.assertEqual([call.args[0] for call in sleep.call_args_list], [47, 20])
        sleep.reset_mock()
        urlopen.side_effect = HTTPError("example", 429, "", {"Retry-After": "601"}, None)
        with self.assertRaises(HTTPError):
            central.fetch(path)
        sleep.assert_not_called()

    @patch.object(central.time, "time", return_value=0)
    def test_retry_after_accepts_an_http_date(self, now):
        self.assertEqual(central.retry_after("Thu, 01 Jan 1970 00:01:30 GMT"), 90)
        self.assertEqual(central.retry_after(None), 0)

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

    def stage(self, version, ref, flags, prepared="42.1", event="push"):
        args = [str(SCRIPT), "--repo", str(self.repo), *flags]
        with patch.object(sys, "argv", args), patch("candidate_version.read_version", return_value=version), \
                patch.dict(os.environ, GITHUB_REF=ref, GITHUB_RUN_ATTEMPT="1", GITHUB_EVENT_NAME=event,
                           GITHUB_RUN_ID="42", FEATURED_PREPARED_RUN=prepared):
            runpy.run_path(str(SCRIPT), run_name="__main__")

    @patch("builtins.print")
    @patch("publication.verify_graph")
    @patch("subprocess.run")
    def test_snapshot_placeholders_only_reach_the_local_dry_run(self, run, graph, output):
        snapshot = "2.0.0-SNAPSHOT"
        preview = {"-PmavenCentralUsername=dry-run", "-PmavenCentralPassword=dry-run"}
        for version, flags, event in (
            (snapshot, [], "pull_request"),
            (VERSION, [], "pull_request"),
            (snapshot, ["--publish"], "workflow_dispatch"),
        ):
            with self.subTest(version=version, flags=flags):
                run.reset_mock()
                graph.reset_mock()
                self.stage(version, "refs/heads/develop", flags, event=event)
                graph.assert_called_once_with(run.return_value.stdout)
                commands = [call.args[0] for call in run.call_args_list]
                self.assertIn("--dry-run", commands[0])
                expected = preview if version == snapshot and not flags else set()
                self.assertEqual(preview.intersection(commands[0]), expected)
                self.assertEqual(sum(task.endswith(":publishToMavenCentral") for task in commands[0]), 10)
                self.assertEqual("--init-script" in commands[1], not flags)
                self.assertEqual(len(commands), 4 if flags else 3)
                for command in commands[1:]:
                    self.assertTrue(preview.isdisjoint(command))
                if flags:
                    self.assertEqual(commands[0][-10:], commands[-1][-10:])

    @patch("subprocess.run")
    def test_refuse_another_tag_or_missing_safeguards_before_gradle(self, run):
        for version, ref, flags in (
            ("2.0.0-SNAPSHOT", "refs/heads/develop", ["--publish"]),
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
                for command in commands:
                    self.assertFalse(any(arg.startswith(("-PmavenCentralUsername=", "-PmavenCentralPassword="))
                                         for arg in command))
                self.assertNotIn("--init-script", commands[1])
                self.assertIn("--signed", commands[2])
                self.assertEqual(len(commands), 4 if absent else 3)
                if absent:
                    self.assertIn("-PmavenCentralAutomaticPublishing=true", commands[-1])
                    self.assertIn("-PmavenCentralDeploymentValidation=PUBLISHED", commands[-1])
                    self.assertEqual(commands[0][-10:], commands[-1][-10:])
                signatures.assert_called_with(self.repo, self.key)
                upload.assert_called_with(VERSION, prepared=True, event="push")
        for stale in ("", "42.2", "43.1"):
            with self.subTest(stale=stale):
                run.reset_mock()
                self.stage(VERSION, f"refs/tags/v{VERSION}", self.promote, prepared=stale)
                upload.assert_called_with(VERSION, prepared=False, event="push")
                self.assertEqual(run.call_count, 3)
        self.assertEqual(public.call_count, 5)
        self.assertEqual(graph.call_count, 5)
