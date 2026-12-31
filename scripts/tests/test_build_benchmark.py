"""Check the edit workload, cache expectations and order without running Gradle."""
from contextlib import contextmanager, redirect_stderr, redirect_stdout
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
        self.args = SimpleNamespace(large=True, large_code_cache=False, repo=self.root, version="2.0.0-rc01", order="session",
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

    def test_code_cache_experiment_preserves_the_heap_and_applies_to_the_control(self):
        for mode in fixture.MODES:
            project = self.root / mode
            self.args.large_code_cache = False
            fixture.prepare(project, mode, 50, self.args)
            reference = (project / "gradle.properties").read_text()
            self.assertNotIn("ReservedCodeCacheSize", reference)
            self.args.large_code_cache = True
            fixture.prepare(project / "repeat", mode, 50, self.args)
            control = (project / "repeat/gradle.properties").read_text()
            flag = "-XX:ReservedCodeCacheSize=512m "
            self.assertIn("org.gradle.jvmargs=" + flag + "-Xmx4g ", control)
            self.assertEqual(control.replace(flag, "", 1), reference)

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

    def test_rotating_compiler_probe_runs_after_the_last_observation_per_case(self):
        self.args.order = "rotating"
        self.args.warmups = 3
        self.args.cases = ("clean", "noop")
        stream = StringIO()
        snapshots = []

        def capture(work, case, logs):
            self.assertEqual(work, self.root / "50")
            snapshots.append((case, len(stream.getvalue().splitlines())))

        with patch.object(builds, "prepare"), patch.object(builds, "build"), \
                patch.object(builds, "keys"), patch.object(builds, "sample", return_value=[100, 0]), \
                patch.object(builds, "record_compiler", side_effect=capture), redirect_stdout(StringIO()):
            builds.series(self.args, 50, csv.writer(stream), stream)
        self.assertEqual(snapshots, [("clean", 12), ("noop", 24)])
        rows = list(csv.reader(StringIO(stream.getvalue())))
        for case in self.args.cases:
            for i in range(4):
                position = i % len(fixture.MODES)
                order = fixture.MODES[position:] + fixture.MODES[:position]
                self.assertEqual([r[2] for r in rows if r[1] == case and r[3] == str(i + 1)], list(order))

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

    def test_only_a_dsl_key_edit_invalidates_configuration(self):
        reused, stored = "Reusing configuration cache", "Configuration cache entry stored"
        self.assertEqual("reused", builds.configuration(reused, "key", False, True, "plain"))
        self.assertEqual("stored", builds.configuration(stored, "key", True, True, "ir"))
        self.assertEqual("stored", builds.configuration(stored, "noop", True, False, "warmup"))
        self.assertEqual("off", builds.configuration("", "no-cc", True, True, "no-cc"))
        for case, featured, message in (("noop", True, stored), ("no-cc", False, reused), ("no-cc", True, stored),
                                        ("key", False, stored), ("key", True, reused), ("body", True, ""),
                                        ("abi", False, reused + stored)):
            with self.subTest(case=case, featured=featured), self.assertRaises(ValueError):
                builds.configuration(message, case, featured, True, "unused")

    def test_body_check_rejects_a_constant_in_an_unrelated_method(self):
        constant = "  0: iconst_4\n  1: ireturn"
        with patch.object(builds.subprocess, "check_output", return_value="public static final int score();" + constant):
            with self.assertRaises(ValueError):
                builds.check_output(self.root, "body", 3)
        with patch.object(builds.subprocess, "check_output", return_value="private static final int base();" + constant):
            builds.check_output(self.root, "body", 3)

    def test_steal_counter_is_optional_and_excludes_duplicate_guest_ticks(self):
        path = self.root / "stat"
        self.assertIsNone(builds.host_cpu(path))
        path.write_text("cpu  50 0 20 20 0 0 0 10 5 0\ncpu0 123\n")
        start = builds.host_cpu(path)
        self.assertEqual(start, (100, 10))
        self.assertEqual(builds.steal_percent(start, (200, 30)), 20)
        self.assertEqual(builds.steal_percent(start, (200, 10)), 0)
        for end in (None, start, (90, 8), (120, 45)):
            self.assertEqual(builds.steal_percent(start, end), "")

    def test_daemon_cpu_requires_the_same_live_process(self):
        registry = self.root / ".daemons/9.4.1"
        registry.mkdir(parents=True)
        self.assertIsNone(builds.daemon_cpu(self.root, self.root))
        (registry / "daemon-42.out.log").touch()
        path = self.root / "42/stat"
        path.parent.mkdir()
        self.assertIsNone(builds.daemon_cpu(self.root, self.root))

        def read(user, system, start, state="S"):
            fields = [state, *([0] * 10), user, system, *([0] * 6), start]
            path.write_text("42 (java ) worker) " + " ".join(map(str, fields)))
            return builds.daemon_cpu(self.root, self.root)

        before = read(100, 25, 80)
        with patch.object(builds.os, "sysconf", return_value=100, create=True):
            self.assertEqual(builds.daemon_cpu_ms(before, read(147, 30, 80)), 520)
            self.assertEqual(builds.daemon_cpu_ms(before, read(150, 30, 81)), "")
            self.assertEqual(builds.daemon_cpu_ms(before, read(60, 25, 80)), "")
            self.assertEqual(builds.daemon_cpu_ms(before, read(130, 25, 80, "Z")), "")
        path.write_text("bad stat")
        self.assertIsNone(builds.daemon_cpu(self.root, self.root))

    def test_unchanged_profiles_require_cache_reuse_and_skip_two_warmups(self):
        titles = ["Total Build Time", "Startup", "Task Execution"]
        common = [builds.ASSEMBLE, builds.SHRINK, *builds.KOTLIN]
        extra = [*builds.GENERATORS, builds.INDEX, builds.VERIFY, builds.POLICY]
        lint = ":app:lintVitalRelease"

        def build(project, log, args):
            self.assertIn("--no-build-cache", args)
            self.assertIn("--configuration-cache", args)
            self.assertIn("--profile", args)
            tasks = common if project.name == "plain" else common + extra
            return 500, "Reusing configuration cache\n" + "".join(
                f"> Task {name} UP-TO-DATE\n" for name in tasks) + f"> Task {lint}\n"

        def durations(project):
            return dict.fromkeys(titles + common + [lint] + ([] if project.name == "plain" else extra), 2)

        with patch.object(diagnose, "build", side_effect=build) as run, patch.object(diagnose, "keys"), \
                patch.object(diagnose, "durations", durations), redirect_stdout(StringIO()):
            self.assertEqual(list(diagnose.unchanged(self.root, 50, 0)), [])
            rows = list(diagnose.unchanged(self.root, 50, 2))
            self.assertEqual(run.call_count, 12)
            self.assertEqual([r[2] for r in rows], [1, 2] * 3)
            self.assertEqual([r[7] for r in rows], [100] * 6)
            self.assertEqual([r[10] for r in rows], ["", "", 100, 100, 100, 100])
            for problem in ("Configuration cache entry stored", "Starting a Gradle Daemon",
                            build(self.root / "plain", None, ["--profile", "--no-build-cache", "--configuration-cache"])[1]
                            + "> Task :app:unexpected\n"):
                run.side_effect = None
                run.return_value = (500, problem)
                with self.assertRaises(ValueError):
                    list(diagnose.unchanged(self.root, 50, 1))

    def test_each_edit_profile_uses_a_separate_warmed_daemon(self):
        invocations = []

        @contextmanager
        def isolated(work, mode):
            self.assertEqual(mode, fixture.MODES[len(invocations)])
            self.assertEqual(work, self.root)
            invocations.append([])
            yield
            invocations[-1].append("stopped")

        def edit(project, n, run):
            invocations[-1].append((project.name, run))
            return [n]

        with patch.object(diagnose, "isolated", isolated), patch.object(diagnose, "key_edit", edit):
            with redirect_stdout(StringIO()):
                self.assertEqual(list(diagnose.renames(self.root, 50, 0)), [])
                rows = list(diagnose.renames(self.root, 50, 3))
        self.assertEqual(invocations, [[(m, r) for r in range(1, 6)] + ["stopped"] for m in fixture.MODES])
        self.assertEqual(rows, [[50, m, r, 50] for m in fixture.MODES for r in range(1, 4)])

    def test_compiler_status_excludes_old_daemons_and_addresses(self):
        log = self.root / "daemon-123.out.log"
        with patch.object(builds.shutil, "which", return_value="/jdk/bin/jcmd"), \
                patch.object(builds.subprocess, "run") as run:
            run.return_value = SimpleNamespace(returncode=0, stdout=(
                "123:\n bounds [0xab, 0xcd]\n compilation: enabled\n stopped_count=0, restarted_count=0\n full_count=0\n"))
            builds.record_compiler(self.root, "ir", {log, self.root / "daemon-321.out.log"})
            builds.record_compiler(self.root, "ir", set())
            run.assert_not_called()
            builds.record_compiler(self.root, "ir", {log})
            self.assertEqual(run.call_args.args[0], ["/jdk/bin/jcmd", "123", "Compiler.codecache"])
            self.assertEqual((self.root / "compiler-ir.txt").read_text(),
                             "compilation: enabled\nstopped_count=0, restarted_count=0\nfull_count=0\n")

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

    def test_budget_compares_all_modes_at_full_precision_and_rejects_missing_runs(self):
        path = self.root / "builds.csv"
        header = "n,case,round,mode,ms,daemon_started"
        rows = [f"50,{case},{block * 4 + r},{m},{100 if m == 'plain' else 100 + limit},0"
                for block, m in builds.sessions(fixture.MODES)
                for case, limit in summarize_builds.BUDGET.items() for r in range(1, 5)]

        def check(data):
            path.write_text("\n".join([header, *data]))
            log = StringIO()
            with patch.object(sys, "argv", ["summary", str(path), "--check-budget"]), \
                    redirect_stderr(log), redirect_stdout(StringIO()):
                summarize_builds.main()
            return log.getvalue()

        self.assertEqual(check(rows).count("PASS"), 14)
        round_robin = sorted(rows, key=lambda row: row.split(",")[1:3])
        with self.assertRaisesRegex(ValueError, "order session"):
            check(round_robin)
        for mode in ("no-ir", "ir"):
            over = [s.replace(f",{mode},120,", f",{mode},120.001,") for s in rows]
            with self.assertRaisesRegex(SystemExit, f"clean/{mode}"):
                check(over)
        for invalid in (rows[36:], rows[:-3], rows[:-1], [rows[0][:-1] + "1", *rows[1:]]):
            with self.assertRaises(ValueError):
                check(invalid)
