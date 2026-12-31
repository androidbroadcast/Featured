"""Keep the executable guide aligned with the release and reject incomplete test runs."""
from pathlib import Path
import re
import runpy
import sys
import tempfile
import unittest
from unittest.mock import patch

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "scripts"))
GUIDE = runpy.run_path(str(ROOT / "scripts/check-getting-started.py"))


class GuideTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name)

    def test_extract_real_snippets_and_isolate_only_the_staged_build(self):
        for stage in (None, self.root):
            project = self.root / ("stage" if stage else "central")
            tasks = GUIDE["prepare"](project, stage)
            self.assertIn("assembleRelease", tasks)
            self.assertEqual(len([task for task in tasks if task.endswith("UnitTest")]), 3)
            settings = (project / "settings.gradle.kts").read_text()
            self.assertNotIn("mavenLocal", settings)
            self.assertNotIn("includeBuild", settings)
            self.assertEqual(settings.count(self.root.as_uri()), 2 if stage else 0)
            self.assertEqual(settings.count("mavenCentral()"), 2)
            self.assertTrue((project / "src/test/kotlin/example/checkout/CheckoutTest.kt").is_file())

    def test_readme_guide_and_notes_use_the_same_public_version(self):
        # The development checkout can already have a different snapshot version.
        readme = (ROOT / "README.md").read_text()
        version, = re.findall(r"\]\(docs/releases/([0-9A-Za-z.-]+)/notes\.md\)", readme)
        self.assertNotIn("SNAPSHOT", version)
        self.assertIn("](docs/getting-started.md)", readme)
        notes = (ROOT / "docs/releases" / version / "notes.md").read_text()
        self.assertIn(f"## Featured {version}\n", notes)
        self.assertIn(f"featured-bom/{version}/featured-bom-{version}.pom", notes)
        self.assertIn("/docs/getting-started.md)", notes)

        GUIDE["prepare"](self.root, None)
        snippets = "\n".join(re.findall(r"^`{3}kotlin\n(.*?)^`{3}$", readme, re.MULTILINE | re.DOTALL))
        (self.root / "readme.gradle.kts").write_text(snippets)
        for plugin in ("dev.androidbroadcast.featured", "dev.androidbroadcast.featured.application"):
            self.assertIn(f'id("{plugin}") version "{version}"', snippets)
        self.assertIn(f'"dev.androidbroadcast.featured:featured-bom:{version}"', snippets)
        GUIDE["check_featured_pins"](self.root, version)

    @patch("builtins.print")
    def test_all_three_variants_need_both_a_passing_test_and_the_expected_policy(self, output):
        for variant, policy in GUIDE["POLICY"].items():
            report = self.root / f"test-results/test{variant.title()}UnitTest/TEST-checkout.xml"
            report.parent.mkdir(parents=True)
            report.write_text('<testsuite><testcase name="selectedProfile"/></testsuite>')
            target = self.root / "featured" / variant / "policy.txt"
            target.parent.mkdir(parents=True)
            target.write_text(f"example.checkout.CheckoutFlags.newCheckout [checkout.enabled] {policy}")
        GUIDE["verify"](self.root)
        self.assertEqual(output.call_count, 3)
        report = self.root / "test-results/testStagingUnitTest/TEST-checkout.xml"
        target = self.root / "featured/release/policy.txt"
        original = target.read_text()
        target.write_text("Wrong checkout policy")
        with self.assertRaises(ValueError):
            GUIDE["verify"](self.root)
        target.write_text(original)
        for child in ("skipped", "failure", "error"):
            report.write_text(f'<testsuite><testcase name="selectedProfile"><{child}/></testcase></testsuite>')
            with self.assertRaises(ValueError):
                GUIDE["verify"](self.root)
        report.unlink()
        with self.assertRaises(ValueError):
            GUIDE["verify"](self.root)
