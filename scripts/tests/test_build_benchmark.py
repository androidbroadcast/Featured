"""Check the edit workload, cache expectations and order without running Gradle."""
from contextlib import redirect_stdout
import csv
from io import StringIO
from pathlib import Path
import sys
import tempfile
from types import SimpleNamespace
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "benchmarks"))
import builds
import fixture


class BuildBenchmarkTest(unittest.TestCase):
    def setUp(self):
        path = tempfile.TemporaryDirectory()
        self.addCleanup(path.cleanup)
        self.root = Path(path.name)
        self.args = SimpleNamespace(large=True, repo=self.root, version="2.0.0-rc01", order="session",
                                    cases=builds.CASES, out=self.root, warmups=2, runs=4, ir_pair=False, offline=True)

    def test_matched_projects_and_keys(self):
        for mode in fixture.MODES:
            project = self.root / mode
            fixture.prepare(project, mode, 50, self.args)
            self.assertEqual(len(list(project.glob("feature*"))), 49)
            self.assertIn("libs.androidx.appcompat", (project / "app/build.gradle.kts").read_text())
            self.assertIn("libs.material", (project / "app/build.gradle.kts").read_text())
            settings = (project / "settings.gradle.kts").read_text()
            self.assertEqual(settings.count(self.root.as_uri()), 0 if mode == "plain" else 2)
            self.assertEqual("dev.androidbroadcast.featured" in settings, mode != "plain")
            self.assertEqual("2.0.0-rc01" in settings, mode != "plain")
            for step in (1, 10):
                for case in ("body", "abi", "key"):
                    builds.edit(project, case, step)
            source = (project / "feature0/src/main/kotlin/Feature.kt").read_text()
            self.assertIn("base(): Int = 11", source)
            self.assertEqual(source.count("public fun change"), 1)
            key = source if mode == "plain" else (project / "feature0/build.gradle.kts").read_text()
            self.assertIn('"rule.0.edit10"', key)
            self.assertNotIn('"rule.0.edit1"', key)

    def test_each_session_has_fresh_outputs_and_balanced_positions(self):
        modes = fixture.MODES
        pairs = list(builds.sessions(modes))
        for position in range(len(modes)):
            self.assertCountEqual([mode for _, mode in pairs[position::len(modes)]], modes)
        stream = StringIO()
        with patch.object(builds, "prepare") as prepare, patch.object(builds, "build"), \
                patch.object(builds, "keys"), patch.object(builds, "sample", return_value=[100, 0]) as sample:
            with redirect_stdout(StringIO()):
                builds.series(self.args, 50, csv.writer(stream), stream)
        projects = [c.args[0] for c in prepare.call_args_list]
        self.assertEqual(len(set(projects)), 9)
        self.assertEqual(sample.call_count, 9 * len(builds.CASES) * 6)
        for project in projects:
            for case in builds.CASES:
                rounds = [c.args[3:] for c in sample.call_args_list if c.args[0] == project and c.args[2] == case]
                self.assertEqual(rounds, [(i, i > 2) for i in range(1, 7)])
        rows = list(csv.reader(StringIO(stream.getvalue())))
        for case in builds.CASES:
            for mode in modes:
                self.assertEqual([int(r[3]) for r in rows if r[1:3] == [case, mode]], list(range(1, 13)))

    def test_restore_cannot_pass_as_noop_and_edits_require_new_outputs(self):
        status = {task: "UP-TO-DATE" for task in (builds.ASSEMBLE, builds.SHRINK, builds.COMPILE, builds.INDEX,
                                                builds.VERIFY, ":feature0:generateConfigParam")}
        builds.validate_tasks(status, "noop", True, True, "unused")
        for case in ("restore", "key", "body", "abi"):
            with self.assertRaises(ValueError):
                builds.validate_tasks(status, case, True, True, "unused")
        status[builds.INDEX] = status[builds.COMPILE] = "ran"
        builds.validate_tasks(status, "body", True, True, "unused")
        builds.validate_tasks(status, "abi", True, True, "unused")
        with self.assertRaises(ValueError):
            builds.validate_tasks(status, "key", True, True, "unused")
