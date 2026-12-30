"""A local test producer must never supply a release runtime, BOM or plugin marker."""
from pathlib import Path
import runpy
import shutil
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "scripts"))
from central_consumer import GROUP, use_central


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
