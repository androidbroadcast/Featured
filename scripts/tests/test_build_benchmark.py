"""Check the edit workload, cache expectations and order without running Gradle."""
from contextlib import redirect_stdout
import csv
from io import StringIO
from pathlib import Path
import sys
import tempfile
from types import SimpleNamespace
import unittest
import zipfile
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "benchmarks"))
import builds
import diagnose
import fixture
import proof
import summarize_builds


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
        status = dict.fromkeys([builds.ASSEMBLE, builds.SHRINK, builds.INDEX, builds.VERIFY, builds.POLICY,
                                *builds.KOTLIN, *builds.GENERATORS], "UP-TO-DATE")
        builds.validate_tasks(status, "noop", True, True, "unused")
        for case in ("restore", "key", "body", "abi"):
            with self.assertRaises(ValueError):
                builds.validate_tasks(status, case, True, True, "unused")
        for task in (builds.KOTLIN[-1], builds.GENERATORS[-2], builds.POLICY):
            with self.assertRaises(ValueError):
                builds.validate_tasks({**status, task: "ran"}, "noop", True, True, "unused")
        cached = dict.fromkeys(status, "FROM-CACHE")
        builds.validate_tasks(cached, "restore", True, True, "unused")
        with self.assertRaises(ValueError):
            builds.validate_tasks({**cached, builds.KOTLIN[37]: "UP-TO-DATE"}, "restore", True, True, "unused")
        status[builds.INDEX] = status[builds.COMPILE] = status[builds.SHRINK] = "ran"
        builds.validate_tasks(status, "body", True, True, "unused")
        builds.validate_tasks(status, "key", False, True, "unused")
        for case in ("abi", "key"):
            with self.assertRaises(ValueError):
                builds.validate_tasks(status, case, True, True, "unused")
        for i in (10, 19, 20, 29, 30, 39, 40, -1):
            status[builds.KOTLIN[i]] = "ran"
        builds.validate_tasks(status, "abi", True, True, "unused")
        with self.assertRaises(ValueError):
            builds.validate_tasks(status, "key", True, True, "unused")
        status[builds.GENERATORS[0]] = status[builds.POLICY] = status[builds.VERIFY] = "ran"
        builds.validate_tasks(status, "key", True, True, "unused")
        for i, outcome in ((19, "UP-TO-DATE"), (11, "ran")):
            with self.assertRaises(ValueError):
                builds.validate_tasks({**status, builds.KOTLIN[i]: outcome}, "key", True, True, "unused")

    def test_large_scan_requires_both_external_dependencies(self):
        project = self.root / "no-ir"
        paths = project / "app/build/scan-paths.txt"
        paths.parent.mkdir(parents=True)
        jars = [project / f"feature{i}.jar" for i in range(fixture.LIBS)]
        jars += [self.root / (name + "-1.0-api.jar") for name in ("activity", "appcompat", "material")]
        for jar in jars:
            with zipfile.ZipFile(jar, "w") as archive:
                archive.writestr("a.class", b"abcd")
                archive.writestr("ignore.txt", b"abc")
        paths.write_text("\n".join(map(str, jars)))
        self.assertEqual(diagnose.classpath(project, True), (52, 52, 3, 208))
        for missing in ("appcompat", "material"):
            paths.write_text("\n".join(str(path) for path in jars if missing not in path.name))
            with self.assertRaisesRegex(ValueError, "Missing " + missing):
                diagnose.classpath(project, True)

    def test_proof_matches_exact_operands_across_dex_entries(self):
        def instruction(value):
            return f'001000: 1a00 0200  |0000: const-string v0, "{value}" // string@0002\n'.encode()
        entries = [("classes.dex", [instruction(proof.ALWAYS), instruction("decoy " + proof.GUARDED)]),
                   ("classes2.dex", [instruction(proof.DYNAMIC)])]
        evidence = self.root / "proof.txt"
        with patch.object(proof, "dex_instructions", return_value=entries), patch.object(proof, "find_dexdump"):
            self.assertEqual(proof.markers("test.apk", evidence), {proof.ALWAYS, proof.DYNAMIC})
            entries[1][1].append(instruction(proof.GUARDED))
            with self.assertRaisesRegex(ValueError, "still reachable"):
                proof.require_removed(proof.markers("test.apk", evidence))
            entries.pop()
            with self.assertRaisesRegex(ValueError, "Missing positive controls"):
                proof.markers("test.apk", evidence)

    def test_summary_separates_ratio_of_medians_from_paired_changes(self):
        path = self.root / "builds.csv"
        with path.open("w", newline="") as stream:
            writer = csv.writer(stream)
            writer.writerow(("n", "case", "round", "mode", "ms", "daemon_started"))
            for i, times in enumerate(((10, 20, 33), (20, 22, 30), (80, 96, 95)), 1):
                for mode, ms in zip(fixture.MODES, times):
                    writer.writerow((50, "key", i, mode, ms, 0))

        def summary():
            stream = StringIO()
            with patch.object(sys, "argv", ["summary", str(path)]), redirect_stdout(stream):
                summarize_builds.main()
            return {r["mode"]: r for r in csv.DictReader(StringIO(stream.getvalue()))}

        result = summary()
        self.assertEqual(float(result["no-ir"]["median_delta_plain_pct"]), 10)
        self.assertEqual(float(result["no-ir"]["paired_delta_plain_pct"]), 20)
        self.assertEqual(float(result["ir"]["median_delta_no_ir_pct"]), 50)
        self.assertEqual(result["plain"]["paired_delta_no_ir_pct"], "")
        path.write_text("\n".join(path.read_text().splitlines()[:-1]))
        with self.assertRaisesRegex(ValueError, "Incomplete rounds"):
            summary()
