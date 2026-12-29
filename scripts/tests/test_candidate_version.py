"""Verify the publication version and standalone fixture pins without Gradle."""

import importlib.util
from pathlib import Path
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("candidate_version", ROOT / "scripts/candidate_version.py")
candidate = importlib.util.module_from_spec(spec)
spec.loader.exec_module(candidate)

VERSION = "2.0.0-alpha03"
OLD = "2.0.0-alpha02"
GROUP = candidate.GROUP


class CandidateVersionTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)

    def write(self, name, text):
        path = self.root / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text)

    def test_reads_single_root_version(self):
        for version in (VERSION, "2.1.0", "2.1.0-SNAPSHOT"):
            with self.subTest(version=version):
                self.write("gradle.properties", f"# VERSION_NAME=ignored\nVERSION_NAME = {version}\n")
                self.assertEqual(candidate.read_version(self.root), version)

    def test_rejects_missing_or_duplicate_version(self):
        for properties in ("OTHER_VERSION_NAME=9.0.0\n", f"VERSION_NAME={VERSION}\nVERSION_NAME: {OLD}\n"):
            with self.subTest(properties=properties):
                self.write("gradle.properties", properties)
                with self.assertRaisesRegex(ValueError, "expected one VERSION_NAME"):
                    candidate.read_version(self.root)

    def test_rejects_invalid_version(self):
        for version in ("", "alpha02", "2.0-alpha02", "2.0.0-alpha 02", "2.0.0-", f"{VERSION} "):
            with self.subTest(version=version):
                self.write("gradle.properties", f"VERSION_NAME={version}\n")
                with self.assertRaisesRegex(ValueError, "invalid VERSION_NAME"):
                    candidate.read_version(self.root)

    def test_valid_fixture_pins(self):
        version = candidate.read_version(ROOT)
        for name in ("android-quick-start", "maven-local", "version-fallback", "version-catalog"):
            with self.subTest(fixture=name):
                candidate.check_featured_pins(ROOT / "integration" / name, version)

    def test_rejects_stale_version_catalog(self):
        self.write("gradle/libs.versions.toml", f'[versions]\nfeatured = "{OLD}"\n')
        with self.assertRaisesRegex(ValueError, "expected one featured version"):
            candidate.check_featured_pins(self.root, VERSION)

    def test_rejects_stale_plugin_bom_library_and_buildsrc_pins(self):
        examples = (
            ("settings.gradle.kts", f'id("{GROUP}.application")\n    version "{OLD}"'),
            ("build.gradle.kts", f'id("{GROUP}") version("{OLD}")'),
            ("build.gradle.kts", f'implementation(platform("{GROUP}:featured-bom:{OLD}"))'),
            ("app/build.gradle.kts", f'implementation("{GROUP}:featured-core:{OLD}")'),
            ("buildSrc/build.gradle.kts", f'implementation("{GROUP}:{GROUP}.gradle.plugin:{OLD}")'),
            ("buildSrc/build.gradle.kts",
             f'implementation("{GROUP}.application:{GROUP}.application.gradle.plugin:{OLD}")'),
        )
        for name, text in examples:
            with self.subTest(script=name, text=text), tempfile.TemporaryDirectory() as directory:
                root = Path(directory)
                path = root / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(text)
                with self.assertRaisesRegex(ValueError, rf"{path.name}:1: .* pins .*; expected {VERSION}"):
                    candidate.check_featured_pins(root, VERSION)
