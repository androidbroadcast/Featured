import unittest
from unittest.mock import patch

from pr_checks import ALL, merge_changes, select


class CheckSelection(unittest.TestCase):
    def test_docs_only(self):
        self.assertEqual(select(["README.md", "docs/specs/guide.md", "sample/checkout-lab.png"]), set())

    def test_inputs_under_docs_and_src(self):
        self.assertIn("android", select(["docs/specs/2.0-alpha01/fixtures/A.json"]))
        self.assertEqual(select(["core/src/commonMain/resources/README.md"]), ALL)

    def test_mixed_platforms(self):
        ios = "core/src/iosMain/kotlin/Main.kt"
        android = "sample/android-app/src/main/AndroidManifest.xml"
        self.assertEqual(select([ios]), {"ios", "lint"})
        self.assertEqual(select([android]), {"android", "test"})
        self.assertEqual(select([ios, android, "README.md"]), {"android", "test", "ios", "lint"})

    def test_special_inputs(self):
        self.assertEqual(select(["core/api/android/core.api"]), {"api"})
        self.assertEqual(select(["iosApp/Tests/Smoke.swift"]), {"ios"})
        self.assertEqual(select(["integration/maven-local/app/build.gradle.kts"]), {"android", "ios", "lint"})
        self.assertEqual(select(["scripts/verify-sample-policies.py"]), {"android", "ios"})
        self.assertEqual(select(["providers/firebase/src/androidTest/Test.kt"]), {"android", "lint"})

    def test_platform_consumers(self):
        for path in ["providers/sharedpreferences/src/main/Store.kt", "sample/desktop/src/jvmMain/App.kt"]:
            self.assertNotIn("ios", select([path]))
        self.assertIn("api", select(["providers/appmetrica/src/main/Provider.kt"]))
        self.assertEqual(select(["iosApp/Configuration/Release.xcconfig"]), {"test", "ios"})
        self.assertEqual(select(["scripts/tests/test_firebase_live.py"]), {"android"})

    def test_large_pr_keeps_last_path(self):
        docs = [f"docs/{i}.md" for i in range(500)]
        self.assertEqual(select(docs + ["gradle.properties"]), ALL)

    def test_full_build(self):
        for path in ["build.gradle.kts", "gradle/libs.versions.toml", "core/src/commonMain/F.kt",
                     ".github/workflows/ci.yml", "unknown", "core/src/androidMain/F.kt"]:
            with self.subTest(path=path):
                self.assertEqual(select(["README.md", path]), ALL)

    @patch("pr_checks.subprocess.check_output", side_effect=["abc\n", b"core/src/main/F.kt\0docs/new\nname.md\0"])
    def test_both_sides_of_rename_and_unusual_names(self, run):
        paths = merge_changes("abc")
        self.assertIn("--no-renames", run.call_args.args[0])
        self.assertEqual(paths, ["core/src/main/F.kt", "docs/new\nname.md"])
        self.assertEqual(select(paths), ALL)

    @patch("pr_checks.subprocess.check_output", return_value="different\n")
    def test_wrong_base_does_not_skip(self, _):
        with self.assertRaises(ValueError):
            merge_changes("abc")
