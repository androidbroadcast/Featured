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
from android_r8_matrix import CLI, caller_methods, check_debug_test

HEADER = b"Opened 'code.dex', DEX version '035'\nDEX file header:\nclass_defs_size     : 1\nClass #0            -\n"
METHOD_START = (b"  Direct methods    -\n"
                b"      code          -\n"
                b"001000:                                        |[001000] Fixture.value:()V\n")
METHOD_END = b"      catches       : (none)\n"
CLASS_END = b"  source_file_idx   : -1 (unknown)\n"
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

    def archive(self, name, *entries, header=HEADER + METHOD_START, end=METHOD_END + CLASS_END):
        path = self.work / name
        with warnings.catch_warnings(), ZipFile(path, "w") as archive:
            warnings.filterwarnings("ignore", message="Duplicate name:.*", category=UserWarning)
            for dex, lines in entries:
                archive.writestr(dex, b"dex\n035\0" + header + lines + end)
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
                path = self.archive("app.apk", ("classes.dex", stub), header=b"", end=b"")
                with self.assertRaisesRegex(DexError, r"classes\.dex: dexdump produced no recognizable complete"):
                    verify_artifact(path, self.tool, "off")

    def test_truncated_last_class_in_secondary_dex_cannot_prove_off(self):
        path = self.archive("app.apk", ("classes.dex", load(CONTROL)), ("classes2.dex", load(GUARDED)))
        args = ("--artifact", path, "--expect", "off")
        full = self.cli(*args)
        self.assertEqual(full.returncode, 1)
        self.assertIn(f"{path}!/classes2.dex (expected OFF)", full.stderr)

        self.tool.write_text(f'''#!/bin/sh
if grep -aq {GUARDED} "$3"; then
    tail -c +9 "$3" | sed '/^Class #0/q'
else
    tail -c +9 "$3"
fi
''')
        truncated = self.cli(*args)
        self.assertEqual(truncated.returncode, 1)
        self.assertIn(f"{path}!/classes2.dex: dexdump produced no recognizable complete DEX dump", truncated.stderr)
        self.assertIn("classes=1, finished_classes=0", truncated.stderr)
        self.assertNotIn("PASS", truncated.stdout)

    def test_later_class_end_does_not_cover_missing_earlier_end(self):
        body = HEADER.replace(b": 1\n", b": 2\n") + b"Class #1            -\n" + CLASS_END * 2
        path = self.archive("app.apk", ("classes.dex", body), header=b"", end=b"")
        with self.assertRaisesRegex(DexError, r"classes\.dex: dexdump produced no recognizable complete"):
            verify_artifact(path, self.tool, "off")

    def test_valid_secondary_dex_without_strings_passes(self):
        path = self.archive("app.apk", ("classes.dex", load(CONTROL)), ("classes2.dex", RETURN))
        result = self.cli("--artifact", path, "--expect", "off")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn(f"{path}!/classes2.dex: control=0 guarded=0", result.stdout)
        self.assertIn("PASS", result.stdout)

    def test_instruction_shaped_source_file_continuation_is_not_a_control_load(self):
        body = RETURN + METHOD_END + b"  source_file_idx   : 4 (Fixture.java)\n" + load(CONTROL) + b")\n"
        path = self.archive("metadata.apk", ("classes.dex", body), end=b"")
        result = self.cli("--artifact", path, "--expect", "off")
        self.assertEqual(result.returncode, 1)
        self.assertIn(f"missing control load {CONTROL!r} in {path}!/classes.dex", result.stderr)
        self.assertIn(f"DEX {path}!/classes.dex: control=0 guarded=0", result.stdout)
        self.assertNotIn("PASS", result.stdout)

    def test_instruction_shaped_debug_info_is_not_a_guarded_load(self):
        body = load(CONTROL) + METHOD_END + b"      locals        :\n" + load(GUARDED) + CLASS_END
        path = self.archive("metadata.apk", ("classes.dex", body), end=b"")
        result = self.cli("--artifact", path, "--expect", "off")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("control=1 guarded=0", result.stdout)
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
        self.assertEqual(entries[1], ("classes2.dex", [load(GUARDED)]))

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


class CallerMethodsTest(unittest.TestCase):
    def test_no_ir_requires_getter_and_guarded_in_actual_dynamic_caller(self):
        checkout = "       0: invokestatic #1  // Method example/checkout/CheckoutFlagsKt.isNewCheckoutEnabled:()Z\n"
        restricted = "       3: invokestatic #2  // Method example/checkout/CheckoutFlagsKt.isRestrictedEnabled:()Z\n"
        guarded = "       6: invokestatic #3  // Method example/checkout/MainActivity.access$showRestrictedCheckout:()V\n"
        caller = "  public final java.lang.Object invokeSuspend(java.lang.Object);\n    Code:\n"
        other = "\n  private void otherMethod();\n    Code:\n"
        file = Path("MainActivity$onCreate$1.class")

        for body, outside, error in (
            (checkout, restricted + guarded, "wrong restricted getter call"),
            (checkout + restricted, guarded, "missing pre-R8 invoke"),
        ):
            with self.subTest(error=error), self.assertRaisesRegex(RuntimeError, rf"invokeSuspend.*{error}"):
                list(caller_methods(file, caller + body + other + outside, ir=False))

        full = caller + checkout + restricted + guarded + other + "       0: return\n"
        self.assertEqual(len(result := list(caller_methods(file, full, ir=False))), 1)
        self.assertIn("invokeSuspend(", result[0])
