"""Host-side coverage for the archive walk and checks on dexdump instruction text."""

import contextlib
import io
import re
import subprocess
import sys
import tempfile
import unittest
import warnings
from pathlib import Path
from unittest.mock import patch
from zipfile import ZipFile, ZipInfo

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from android_dex import DexError, dex_instructions, dump_lines
from android_r8 import CONTROL, GUARDED, verify_artifact
from android_r8_matrix import CLI, check_debug_test

HEADER = b"Opened 'code.dex', DEX version '035'\nDEX file header:\nclass_defs_size     : 1\nClass #0            -\n"
RETURN = b"001004: 0e00 |0002: return-void\n"


def load(marker, opcode="const-string"):
    return f'001000: 1a00 0000 |0000: {opcode} v0, "{marker}" // string@0000\n'.encode()


class AndroidR8Test(unittest.TestCase):
    def setUp(self):
        work = tempfile.TemporaryDirectory()
        self.addCleanup(work.cleanup)
        self.work = Path(work.name)
        self.tool = self.work / "dexdump"
        self.tool.write_text('#!/bin/sh\n[ "$1" = "-d" ] && [ "$2" = "-f" ] || exit 17\ntail -c +9 "$3"\n')
        self.tool.chmod(0o700)
        self.output = io.StringIO()
        self.enterContext(contextlib.redirect_stdout(self.output))

    def archive(self, name, *entries, header=HEADER):
        path = self.work / name
        with warnings.catch_warnings(), ZipFile(path, "w") as archive:
            warnings.filterwarnings("ignore", message="Duplicate name:.*", category=UserWarning)
            for dex, lines in entries:
                archive.writestr(dex, b"dex\n035\0" + header + lines)
        return path

    def cli(self, *args):
        return subprocess.run([sys.executable, "-B", CLI, "--dexdump", self.tool, *args],
                              text=True, capture_output=True)

    def test_exact_load_and_jumbo(self):
        path = self.archive("app.apk", ("classes.dex", load(CONTROL) + load(GUARDED, "const-string/jumbo")))
        verify_artifact(path, self.tool, "on")
        self.assertIn("control=1 guarded=1", self.output.getvalue())

    def test_substring_pool_and_other_opcode_are_not_loads(self):
        lines = (load(CONTROL) + load(f"before{GUARDED}after") + load(GUARDED, "other-op")
                 + f"  string[000001] - '{GUARDED}'\n".encode())
        path = self.archive("app.apk", ("classes.dex", lines))
        verify_artifact(path, self.tool, "off")
        self.assertIn("control=1 guarded=0", self.output.getvalue())

    def test_late_dex_counts_in_apk_and_aab(self):
        cases = (("app.apk", "classes.dex", "classes2.dex"),
                 ("app.aab", "base/dex/classes.dex", "feature/dex/classes.dex"))
        for name, primary, late in cases:
            with self.subTest(name=name):
                path = self.archive(name, (primary, load(CONTROL)), (late, load(GUARDED)))
                with self.assertRaisesRegex(DexError, rf"unexpected guarded load .*!/{re.escape(late)}"):
                    verify_artifact(path, self.tool, "off")
                self.assertIn(f"{path}!/{late}: control=0 guarded=1", self.output.getvalue())

    def test_missing_control_blocks_pass(self):
        path = self.archive("app.apk", ("classes.dex", load(GUARDED)))
        with self.assertRaisesRegex(DexError, "missing control load"):
            verify_artifact(path, self.tool, "on")
        self.assertNotIn("PASS", self.output.getvalue())

    def test_failed_dump_blocks_pass_even_after_a_valid_dex(self):
        self.tool.write_text('#!/bin/sh\ntail -c +9 "$3"\nif grep -aq BROKEN "$3"; then echo broken >&2; exit 23; fi\n')
        path = self.archive("app.apk", ("classes.dex", load(CONTROL)), ("classes2.dex", b"BROKEN\n"))
        with self.assertRaisesRegex(DexError, r"app\.apk!/classes2\.dex: dexdump failed \(exit 23\): broken"):
            verify_artifact(path, self.tool, "off")
        self.assertNotIn("PASS", self.output.getvalue())

    def test_silent_secondary_dex_cannot_prove_off(self):
        self.tool.write_text(f'#!/bin/sh\nif grep -aq {GUARDED} "$3"; then exit 0; fi\ntail -c +9 "$3"\n')
        path = self.archive("app.apk", ("classes.dex", load(CONTROL)), ("classes2.dex", load(GUARDED)))
        result = self.cli("--artifact", path, "--expect", "off")
        self.assertEqual(result.returncode, 1)
        self.assertIn(f"{path}!/classes2.dex: dexdump produced no recognizable complete DEX dump", result.stderr)
        self.assertNotIn("PASS", result.stdout)

    def test_unrecognized_or_truncated_output_cannot_prove_off(self):
        for stub in (b"unrelated output\n", HEADER.replace(b": 1", b": 2")):
            with self.subTest(stub=stub):
                path = self.archive("app.apk", ("classes.dex", stub), header=b"")
                with self.assertRaisesRegex(DexError, r"classes\.dex: dexdump produced no recognizable complete"):
                    verify_artifact(path, self.tool, "off")

    def test_valid_secondary_dex_without_strings_passes(self):
        path = self.archive("app.apk", ("classes.dex", load(CONTROL)), ("classes2.dex", RETURN))
        result = self.cli("--artifact", path, "--expect", "off")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn(f"{path}!/classes2.dex: control=0 guarded=0", result.stdout)
        self.assertIn("PASS", result.stdout)

    def test_cli_rejects_repeated_artifact_and_expect(self):
        leaking = self.archive("leaking.apk", ("classes.dex", load(CONTROL) + load(GUARDED)))
        clean = self.archive("clean.apk", ("classes.dex", load(CONTROL)))
        for option, args in (
            ("--artifact", ["--artifact", leaking, f"--artifact={clean}", "--expect", "off"]),
            ("--expect", ["--artifact", leaking, "--expect", "off", "--expect=on"]),
        ):
            with self.subTest(option=option):
                result = self.cli(*args)
                self.assertEqual(result.returncode, 2)
                self.assertIn(f"{option} may only be specified once", result.stderr)
                self.assertEqual(result.stdout, "")

    def test_duplicate_late_path_is_rejected_before_dump(self):
        path = self.archive("app.aab", ("base/dex/classes.dex", load(CONTROL)),
                            ("other/dex/classes.dex", load(GUARDED)), ("other/dex/classes.dex", load(CONTROL)))
        with patch("android_dex.dump_lines") as dump, self.assertRaisesRegex(
            DexError, "duplicate DEX path other/dex/classes.dex"
        ):
            verify_artifact(path, self.tool, "off")
        dump.assert_not_called()
        self.assertNotIn("PASS", self.output.getvalue())

    def test_reads_by_zip_info_and_not_by_name(self):
        path = self.archive("app.apk", ("classes.dex", load(CONTROL)), ("classes2.dex", load(GUARDED)))
        original = ZipFile.open
        reads = []

        def open_dex(archive, item, *args, **kwargs):
            self.assertIsInstance(item, ZipInfo)
            reads.append(item.filename)
            return original(archive, item, *args, **kwargs)

        with patch.object(ZipFile, "open", open_dex):
            entries = list(dex_instructions(path, self.tool, lambda _: True))
        self.assertEqual(reads, ["classes.dex", "classes2.dex"])
        self.assertEqual(entries[1], ("classes2.dex", [*HEADER.splitlines(keepends=True), load(GUARDED)]))

    def test_warned_dump_cannot_prove_absence(self):
        self.tool.write_text('#!/bin/sh\necho incomplete >&2\n')
        with self.assertRaisesRegex(DexError, "incomplete"):
            dump_lines(self.tool, self.work / "example.dex", lambda _: True)

    def test_debug_test_xml_requires_an_executed_pass(self):
        xml = self.work / "TEST-example.checkout.CheckoutTest.xml"
        testcase = ('<testcase classname="example.checkout.CheckoutTest" '
                    'name="readsDebugRestrictedDefaultWithoutOverride">{}</testcase>')
        xml.write_text(f"<testsuite>{testcase.format('')}</testsuite>")
        check_debug_test(xml)
        for status in ("skipped", "failure", "error"):
            with self.subTest(status=status):
                xml.write_text(f"<testsuite>{testcase.format(f'<{status}/>')}</testsuite>")
                with self.assertRaisesRegex(RuntimeError, "did not pass"):
                    check_debug_test(xml)
