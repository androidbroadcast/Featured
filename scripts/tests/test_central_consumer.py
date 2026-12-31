"""A local test producer must never supply a release runtime, BOM or plugin marker."""
import hashlib
from pathlib import Path
import runpy
import shutil
import sys
import tempfile
import unittest
from unittest.mock import patch

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "scripts"))
from central_consumer import GROUP, use_central, verify_consumer_tests


class CentralConsumerTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name)
        self.settings = self.root / "settings.gradle.kts"
        shutil.copy2(ROOT / "integration/policies/settings.gradle.kts", self.settings)

    def test_android_diagnostic_requires_an_invoke_instruction(self):
        pattern = runpy.run_path(str(ROOT / "scripts/verify-application-policies.py"))["RUNTIME_STAT"]
        address = b"005846: 7110 6100 0000  |0007: "
        call = b"invoke-static {v0}, Landroid/os/Debug;.getRuntimeStat:(Ljava/lang/String;)Ljava/lang/String;"
        self.assertRegex(address + call, pattern)
        self.assertRegex(address + call.replace(b"invoke-static", b"invoke-static/range"), pattern)
        self.assertNotRegex(address + b'const-string v0, "' + address + call + b'"', pattern)
        self.assertNotRegex(address + call.replace(b"getRuntimeStat:", b"getRuntimeStats:"), pattern)

    def test_only_the_test_feature_can_resolve_from_the_scratch_repo(self):
        use_central(self.root, GROUP + ".fixture")
        text = self.settings.read_text()
        self.assertNotIn("mavenLocal", text)
        self.assertEqual(text.count("forRepository { mavenCentral() }"), 2)
        for group in (GROUP, GROUP + ".application"):
            self.assertEqual(text.count(f'includeGroup("{group}")'), 2)
        self.assertEqual(text.count('uri("../repo")'), 1)
        self.assertEqual(text.count(f'includeGroup("{GROUP}.fixture")'), 1)

    def test_producer_has_no_local_repository(self):
        use_central(self.root)
        text = self.settings.read_text()
        self.assertNotIn("mavenLocal", text)
        self.assertNotIn("uri(", text)

    def test_unexpected_or_substituted_repositories_are_rejected(self):
        with self.assertRaises(ValueError):
            use_central(self.root, GROUP)
        original = self.settings.read_text()
        for unexpected in ('includeBuild("../Featured")', 'mavenLocal()', 'dependencySubstitution {}'):
            self.settings.write_text(original + "\n" + unexpected)
            with self.assertRaises(ValueError):
                use_central(self.root)

    def test_clean_consumers_remove_all_local_lookups_and_use_only_a_test_aar(self):
        from central_consumer import prepare_consumer
        for name in ("android-quick-start", "version-fallback", "maven-local", "version-catalog"):
            project = self.root / name
            shutil.copytree(ROOT / "integration" / name, project,
                            ignore=shutil.ignore_patterns("build", ".gradle", ".kotlin", "local.properties"))
            prepare_consumer(project, name)
            scripts = "\n".join(f.read_text() for f in project.rglob("*.kts"))
            self.assertNotIn("mavenLocal", scripts)
            self.assertNotIn("maven.repo.local", scripts)
            self.assertEqual(scripts.count("includeBuild"), int(name == "version-catalog"))
            self.assertEqual('includeBuild("build-logic")' in scripts, name == "version-catalog")
            self.assertEqual('includeGroup("local.featured.qa")' in scripts, name == "maven-local")
            self.assertGreaterEqual(scripts.count("mavenCentral()"), 2)

    def test_swift_caller_must_exercise_both_remote_values_on_the_selected_simulator(self):
        launch = runpy.run_path(str(ROOT / "scripts/verify-application-policies.py"))["launch_simulator"]
        framework = self.root / "Removal.framework"
        off = "FT_STANDARD_6321/FT_REGULAR_2076"
        on = "FT_EXPRESS_8392/FT_GIFT_1945"
        outputs = {
            "false": (off, "FT_STANDARD_6321/FT_GIFT_1945"),
            "true": ("FT_EXPRESS_8392/FT_REGULAR_2076", on),
            "dynamic": (off, on),
        }
        with patch("subprocess.run"), patch("subprocess.check_output") as run, patch("builtins.print"):
            for tool in ("xcrun", "simlock"):
                simulator = [tool, "simctl", "spawn", "test-device"]
                for decision, lines in outputs.items():
                    run.return_value = "\n".join(lines) + "\n"
                    launch(framework, decision, simulator)
                    run.assert_called_with([*simulator, self.root / "smoke"], text=True)
                    self.assertEqual((self.root / "runtime.txt").read_text(), run.return_value)
                for wrong in ("", off, on + "\n" + off, "\n".join(outputs["false"])):
                    run.return_value = wrong
                    with self.assertRaisesRegex(RuntimeError, "Unexpected simulator output"):
                        launch(framework, "dynamic", simulator)

    def test_require_executed_android_and_jvm_suites_instead_of_task_success(self):
        def report(module, task, name):
            path = self.root / module / "build/test-results" / task / f"TEST-{name}.xml"
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text('<testsuite tests="1" failures="0" errors="0" skipped="0">'
                            f'<testcase classname="{name}"/></testsuite>')
            return path

        for variant in ("ProdDebug", "ProdStaging", "ProdRelease", "QaDebug", "QaStaging", "QaRelease"):
            for name in ("ContractTest", "ResolverMatrixTest"):
                report("app", f"test{variant}UnitTest", f"qa.app.{name}")
        for name in ("InspectorTest", "OverridesTest"):
            report("app", "testQaDebugUnitTest", f"qa.app.{name}")
        report("client", "test", "qa.client.ClientTest")
        shared = report("shared", "jvmTest", "qa.shared.SharedProfileTest")
        with self.assertRaises(FileNotFoundError):
            verify_consumer_tests(self.root)
        minimum = report("app", "testQaDebugUnitTest", "qa.app.MinSdkTest")
        with patch("builtins.print") as message:
            verify_consumer_tests(self.root)
        message.assert_called_once_with("PASS 15 Android tests across 6 variants and 2 JVM tests", flush=True)
        original = minimum.read_text()
        for invalid in ("<testsuite/>", original.replace('tests="1"', 'tests="2"'),
                        original.replace('skipped="0"', 'skipped="1"'),
                        original.replace("/>", "><failure/></testcase>")):
            minimum.write_text(invalid)
            with self.assertRaises(ValueError):
                verify_consumer_tests(self.root)
        minimum.write_text(original)
        shared.unlink()
        with self.assertRaises(FileNotFoundError):
            verify_consumer_tests(self.root)

    def test_inventory_requires_raw_binary_digests_in_the_correct_public_coordinates(self):
        from publication import BINARIES, COORDINATES, MARKERS

        verify = runpy.run_path(str(ROOT / "scripts/check-central-cache.py"))["verify"]
        version = "2.0.0-rc01"
        cache = self.root / "caches/modules-2/files-2.1"
        manifest = self.root / "central.sha256"
        records = []
        downloads = {}
        for group, module in COORDINATES:
            filename = f"{module}-{version}." + BINARIES.get(module, "pom")
            raw = filename.encode()
            digest = hashlib.sha256(raw).hexdigest()
            records.append(f"{digest}  {group.replace('.', '/')}/{module}/{version}/{filename}\n")
            alias = "core.aar" if module == "featured-core-android" else filename
            path = cache / group / module / version / "key" / alias
            path.parent.mkdir(parents=True)
            path.write_bytes(raw)
            downloads[module] = path

        manifest.write_text("".join(records))
        with patch("builtins.print"):
            verify(self.root, manifest, version, True)
            device = downloads["featured-core-iosarm64"]
            device.unlink()
            verify(self.root, manifest, version, False)
            with self.assertRaisesRegex(ValueError, "Missing consumer downloads"):
                verify(self.root, manifest, version, True)
            device.write_bytes(downloads["featured-core-iossimulatorarm64"].read_bytes())
            with self.assertRaisesRegex(ValueError, "Unknown SHA-256"):
                verify(self.root, manifest, version, True)
            device.write_bytes(device.name.encode())
            for _, marker in MARKERS:
                downloads[marker].unlink()
                with self.assertRaisesRegex(ValueError, "Missing consumer downloads"):
                    verify(self.root, manifest, version, False)
                downloads[marker].write_bytes(downloads[marker].name.encode())
            aar = downloads["featured-core-android"]
            aar.write_bytes(b"changed")
            with self.assertRaisesRegex(ValueError, "Unknown SHA-256"):
                verify(self.root, manifest, version, False)
            aar.write_bytes(b"featured-core-android-2.0.0-rc01.aar")
            aar.parent.parent.rename(aar.parent.parent.with_name("another-version"))
            with self.assertRaisesRegex(ValueError, "fresh Gradle home"):
                verify(self.root, manifest, version, False)
