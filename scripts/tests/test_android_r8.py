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
from android_dex import DexError, dex_instructions, dump_lines, find_dexdump
from android_r8 import CONTROL, GUARDED, verify_artifact
from android_r8_matrix import CLI, caller_methods, check_debug_test

HEADER = (b"DEX file header:\nclass_defs_size     : 1\nClass #0 header:\n"
          b"direct_methods_size : 1\nvirtual_methods_size: 0\nClass #0            -\n")
METHODS = b"  Direct methods    -\n"
VIRTUAL = b"  Virtual methods   -\n"
METHOD_DECLARATION = b"    #0              : (in LFixture;)\n"
STATIC_ACCESS = b"      access        : 0x0008 (STATIC)\n"
NO_CODE = b"      code          : (none)\n"
CODE_START = b"      code          -\n"
CODE_HEADER = b"001000:                                        |[001000] Fixture.value:()V\n"
METHOD_END = b"      catches       : (none)\n"
CLASS_END = b"  source_file_idx   : -1\n"
RETURN = b"0e00|return-void"


def load(marker, opcode="const-string", index=0):
    jumbo = opcode == "const-string/jumbo"
    raw_index = index.to_bytes(4 if jumbo else 2, "little")
    words = " ".join(raw_index[i:i + 2].hex() for i in range(0, len(raw_index), 2))
    return f'{"1b00" if jumbo else "1a00"} {words}|{opcode} v0, "{marker}" // string@{index:04x}'.encode()


def code_rows(*instructions):
    rows = []
    pc = 0
    for instruction in instructions:
        words, text = instruction.split(b"|", 1)
        rows.append(f"{0x1010 + 2 * pc:06x}: ".encode() + words + f" |{pc:04x}: ".encode() + text + b"\n")
        pc += len(words.split())
    return pc, b"".join(rows)


def method(*instructions):
    pc, rows = code_rows(*instructions)
    return (METHOD_DECLARATION + STATIC_ACCESS + CODE_START + f"      insns size    : {pc} 16-bit code units\n".encode()
            + CODE_HEADER + rows + METHOD_END)


class AndroidR8Test(unittest.TestCase):
    def setUp(self):
        work = tempfile.TemporaryDirectory()
        self.addCleanup(work.cleanup)
        self.work = Path(work.name)
        self.tool = self.work / "dexdump"
        self.tool.write_text('#!/bin/sh\n[ "$*" = "-d -f -h -n $5" ] || exit 17\ntail -c +9 "$5"\n')
        self.tool.chmod(0o700)
        self.output = io.StringIO()
        self.enterContext(contextlib.redirect_stdout(self.output))

    def archive(self, name, *entries, raw=False):
        path = self.work / name
        with warnings.catch_warnings(), ZipFile(path, "w") as archive:
            warnings.filterwarnings("ignore", message="Duplicate name:.*", category=UserWarning)
            for dex, body in entries:
                dump = body[0] if raw else HEADER + METHODS + method(*body) + VIRTUAL + CLASS_END
                archive.writestr(dex, b"dex\n035\0" + dump)
        return path

    def cli(self, *args):
        return subprocess.run([sys.executable, "-B", CLI, "--dexdump", self.tool, *args],
                              text=True, capture_output=True)

    def test_exact_load_and_jumbo(self):
        loads = (load(CONTROL, index=2), load(GUARDED, "const-string/jumbo", index=0x10001))
        path = self.archive("app.apk", ("classes.dex", loads))
        verify_artifact(path, self.tool, "on")
        self.assertIn("control=1 guarded=1", self.output.getvalue())

    def test_cli_custom_markers_in_on_and_off_artifacts(self):
        guarded, control = "Custom guarded", "Custom control"
        markers = ("--guarded", guarded, "--control", control)
        for expected, instructions in (
            ("on", (load(control), load(guarded, index=1))),
            ("off", (load(control),)),
        ):
            with self.subTest(expected=expected):
                path = self.archive(f"{expected}.apk", ("classes.dex", instructions))
                result = self.cli("--artifact", path, "--expect", expected, *markers)
                self.assertEqual(result.returncode, 0, result.stderr)
                self.assertIn(f"control=1 guarded={int(expected == 'on')}", result.stdout)
                self.assertIn(f"PASS {path} expected={expected.upper()}", result.stdout)
                if expected == "on":
                    rejected = self.cli("--artifact", path, "--expect", "off", *markers)
                    self.assertEqual(rejected.returncode, 1)
                    self.assertIn(f"unexpected guarded load {guarded!r} in {path}!/classes.dex", rejected.stderr)
                    self.assertNotIn("PASS", rejected.stdout)

    def test_cli_rejects_equal_custom_markers(self):
        result = self.cli("--artifact", "unused.apk", "--expect", "off",
                          "--guarded", "Same marker", "--control", "Same marker")
        self.assertEqual(result.returncode, 2)
        self.assertIn("guarded and control markers must be distinct", result.stderr)
        self.assertNotIn("PASS", result.stdout)

    def test_substring_pool_and_other_opcode_are_not_loads(self):
        lines = (load(CONTROL), load(f"before{GUARDED}after"),
                 b"1c00 0000|const-class v0, L" + GUARDED.encode() + b"; // type@0000")
        pool = f"  string[000001] - '{GUARDED}'\n".encode()
        path = self.archive("app.apk", ("classes.dex", (HEADER + pool + METHODS + method(*lines) + VIRTUAL + CLASS_END,)),
                            raw=True)
        verify_artifact(path, self.tool, "off")
        self.assertIn("control=1 guarded=0", self.output.getvalue())

    def test_late_dex_counts_in_apk_and_aab(self):
        cases = (("app.apk", "classes.dex", "classes2.dex"),
                 ("app.aab", "base/dex/classes.dex", "feature/dex/classes.dex"))
        for name, primary, late in cases:
            with self.subTest(name=name):
                path = self.archive(name, (primary, (load(CONTROL),)), (late, (load(GUARDED),)))
                with self.assertRaisesRegex(DexError, rf"unexpected guarded load .*!/{re.escape(late)}"):
                    verify_artifact(path, self.tool, "off")
                self.assertIn(f"{path}!/{late}: control=0 guarded=1", self.output.getvalue())

    def test_missing_control_blocks_pass(self):
        path = self.archive("app.apk", ("classes.dex", (load(GUARDED),)))
        with self.assertRaisesRegex(DexError, "missing control load"):
            verify_artifact(path, self.tool, "on")
        self.assertNotIn("PASS", self.output.getvalue())

    def test_failed_dump_blocks_pass_even_after_a_valid_dex(self):
        self.tool.write_text('#!/bin/sh\ntail -c +9 "$5"\nif grep -aq BROKEN "$5"; then echo broken >&2; exit 23; fi\n')
        path = self.archive("app.apk", ("classes.dex", (load(CONTROL),)), ("classes2.dex", (load("BROKEN"),)))
        with self.assertRaisesRegex(DexError, r"app\.apk!/classes2\.dex: dexdump failed \(exit 23\): broken"):
            verify_artifact(path, self.tool, "off")
        self.assertNotIn("PASS", self.output.getvalue())

    def test_silent_secondary_dex_cannot_prove_off(self):
        self.tool.write_text(f'#!/bin/sh\nif grep -aq {GUARDED} "$5"; then exit 0; fi\ntail -c +9 "$5"\n')
        path = self.archive("app.apk", ("classes.dex", (load(CONTROL),)), ("classes2.dex", (load(GUARDED),)))
        result = self.cli("--artifact", path, "--expect", "off")
        self.assertEqual(result.returncode, 1)
        self.assertIn(f"{path}!/classes2.dex: dexdump produced no recognizable complete DEX dump", result.stderr)
        self.assertNotIn("PASS", result.stdout)

    def test_unrecognized_or_truncated_output_cannot_prove_off(self):
        for stub in (b"unrelated output\n", HEADER.replace(b": 1", b": 2")):
            with self.subTest(stub=stub):
                path = self.archive("app.apk", ("classes.dex", (stub,)), raw=True)
                with self.assertRaisesRegex(DexError, r"classes\.dex: dexdump produced no recognizable complete"):
                    verify_artifact(path, self.tool, "off")

    def test_truncated_last_class_in_secondary_dex_cannot_prove_off(self):
        path = self.archive("app.apk", ("classes.dex", (load(CONTROL),)), ("classes2.dex", (load(GUARDED),)))
        args = ("--artifact", path, "--expect", "off")
        full = self.cli(*args)
        self.assertEqual(full.returncode, 1)
        self.assertIn(f"{path}!/classes2.dex (expected OFF)", full.stderr)

        self.tool.write_text(f'''#!/bin/sh
if grep -aq {GUARDED} "$5"; then
    tail -c +9 "$5" | sed '/^Class #0 .*-/q'
else
    tail -c +9 "$5"
fi
''')
        truncated = self.cli(*args)
        self.assertEqual(truncated.returncode, 1)
        self.assertIn(f"{path}!/classes2.dex: dexdump produced no recognizable complete DEX dump", truncated.stderr)
        self.assertIn("classes=1, finished_classes=0", truncated.stderr)
        self.assertNotIn("PASS", truncated.stdout)

    def test_later_class_end_does_not_cover_missing_earlier_end(self):
        body = HEADER.replace(b": 1\n", b": 2\n") + b"Class #1            -\n" + CLASS_END * 2
        path = self.archive("app.apk", ("classes.dex", (body,)), raw=True)
        with self.assertRaisesRegex(DexError, r"classes\.dex: dexdump produced no recognizable complete"):
            verify_artifact(path, self.tool, "off")

    def test_valid_secondary_dex_without_strings_passes(self):
        primary = HEADER + METHODS + method(load(CONTROL)) + VIRTUAL + CLASS_END
        secondary = HEADER.replace(b"virtual_methods_size: 0", b"virtual_methods_size: 2")
        secondary += METHODS + method(RETURN) + VIRTUAL + METHOD_DECLARATION
        secondary += b"      access        : 0x0401 (PUBLIC ABSTRACT)\n" + NO_CODE
        secondary += METHOD_DECLARATION.replace(b"#0", b"#1") + b"      access        : 0x0100 (NATIVE)\n"
        secondary += NO_CODE + CLASS_END
        path = self.archive("app.apk", ("classes.dex", (primary,)), ("classes2.dex", (secondary,)), raw=True)
        result = self.cli("--artifact", path, "--expect", "off")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn(f"{path}!/classes2.dex: control=0 guarded=0", result.stdout)
        self.assertIn("PASS", result.stdout)

    def test_concrete_method_without_code_in_late_dex_cannot_prove_off(self):
        primary = HEADER + METHODS + method(load(CONTROL)) + VIRTUAL + CLASS_END
        header = HEADER.replace(b"direct_methods_size : 1", b"direct_methods_size : 2")
        native = METHOD_DECLARATION + b"      access        : 0x0108 (STATIC NATIVE)\n" + NO_CODE
        guarded = method(load(GUARDED)).replace(b"#0", b"#1", 1)
        path = self.archive("app.apk", ("classes.dex", (primary,)),
                            ("classes2.dex", (header + METHODS + native + guarded + VIRTUAL + CLASS_END,)),
                            raw=True)
        args = ("--artifact", path, "--expect", "off")
        full = self.cli(*args)
        self.assertEqual(full.returncode, 1)
        self.assertIn(f"{path}!/classes2.dex (expected OFF)", full.stderr)

        # Retain counts, declaration and access line, but replace this method's code with (none).
        for flags, error in ((STATIC_ACCESS, "concrete method has no code (access=0x0008)"),
                             (b"", "missing access flags for a declared method")):
            declaration = METHOD_DECLARATION.replace(b"#0", b"#1")
            secondary = header + METHODS + native + declaration + flags + NO_CODE + VIRTUAL + CLASS_END
            with self.subTest(flags=flags):
                path = self.archive("app.apk", ("classes.dex", (primary,)), ("classes2.dex", (secondary,)),
                                    raw=True)
                result = self.cli(*args)
                self.assertEqual(result.returncode, 1)
                self.assertIn(f"{path}!/classes2.dex", result.stderr)
                self.assertIn(error, result.stderr)
                self.assertNotIn("PASS", result.stdout)

    def test_empty_concrete_code_in_late_dex_cannot_prove_off(self):
        path = self.archive("app.apk", ("classes.dex", (load(CONTROL),)), ("classes2.dex", ()))
        result = self.cli("--artifact", path, "--expect", "off")
        self.assertEqual(result.returncode, 1)
        self.assertIn(f"{path}!/classes2.dex", result.stderr)
        self.assertIn("concrete method has an empty code body (insns size 0)", result.stderr)
        self.assertNotIn("PASS", result.stdout)

    def test_instruction_shaped_source_file_continuation_is_not_a_control_load(self):
        body = HEADER + METHODS + method(RETURN) + VIRTUAL + CLASS_END + code_rows(load(CONTROL))[1]
        path = self.archive("metadata.apk", ("classes.dex", (body,)), raw=True)
        result = self.cli("--artifact", path, "--expect", "off")
        self.assertEqual(result.returncode, 1)
        self.assertIn(f"missing control load {CONTROL!r} in {path}!/classes.dex", result.stderr)
        self.assertIn(f"DEX {path}!/classes.dex: control=0 guarded=0", result.stdout)
        self.assertNotIn("PASS", result.stdout)

    def test_metadata_cannot_open_an_entire_disassembly_block(self):
        body = HEADER + METHODS + method(RETURN)
        fake = method(load(CONTROL), RETURN)
        for metadata, error in (
            (b"  source_file_idx   : 4 (Fixture.java\n" + fake + b"  source_file_idx   : -1 (unknown)\n",
             "unexpected SourceFile text"),
            (b"      locals        :\n        0x0000 - 0x0001 reg=0 name\n" + fake + CLASS_END,
             "unexpected debug metadata"),
            (fake.removeprefix(METHOD_DECLARATION) + CLASS_END, "without a preceding method declaration"),
        ):
            with self.subTest(error=error):
                path = self.archive("metadata.apk", ("classes.dex", (body + metadata,)), raw=True)
                result = self.cli("--artifact", path, "--expect", "off")
                self.assertEqual(result.returncode, 1)
                self.assertIn(f"{path}!/classes.dex", result.stderr)
                self.assertIn(error, result.stderr)
                self.assertNotIn("PASS", result.stdout)

    def test_missing_late_dex_instruction_rows_cannot_prove_off(self):
        path = self.archive("app.apk", ("classes.dex", (load(CONTROL),)), ("classes2.dex", (load(GUARDED), RETURN)))
        args = ("--artifact", path, "--expect", "off")
        self.assertIn(f"{path}!/classes2.dex (expected OFF)", self.cli(*args).stderr)
        for instruction_rows, error in (
            ("/^[0-9a-f]*: [0-9a-f]/d", "covered 0 of 3 code units"),
            ("/const-string/d", "inconsistent instruction at DEX PC 0x0"),
            ("/return-void/d", "covered 2 of 3 code units"),
        ):
            with self.subTest(instruction_rows=instruction_rows):
                self.tool.write_text(f'''#!/bin/sh
if grep -aq {GUARDED} "$5"; then
    tail -c +9 "$5" | sed '{instruction_rows}'
else
    tail -c +9 "$5"
fi
''')
                result = self.cli(*args)
                self.assertEqual(result.returncode, 1)
                self.assertIn(f"{path}!/classes2.dex", result.stderr)
                self.assertIn(error, result.stderr)
                self.assertNotIn("PASS", result.stdout)

    def test_conflicting_or_truncated_string_opcodes_in_late_dex_cannot_prove_off(self):
        guarded = load(GUARDED)
        jumbo = load(GUARDED, "const-string/jumbo")
        for damaged in (
            guarded.replace(b"const-string", b"const-str"),
            jumbo.replace(b"const-string/jumbo", b"const-string"),
            guarded.replace(b"1a00", b"1c00"),
            guarded.replace(b"string@0000", b"string@0001"),
        ):
            with self.subTest(damaged=damaged):
                path = self.archive("app.apk", ("classes.dex", (load(CONTROL),)), ("classes2.dex", (damaged,)))
                result = self.cli("--artifact", path, "--expect", "off")
                self.assertEqual(result.returncode, 1)
                self.assertIn(f"{path}!/classes2.dex", result.stderr)
                self.assertIn("malformed const-string opcode/operand", result.stderr)
                self.assertNotIn("PASS", result.stdout)

    def test_missing_entire_method_in_late_dex_cannot_prove_off(self):
        primary = HEADER + METHODS + method(load(CONTROL)) + VIRTUAL + CLASS_END
        cases = (
            ("direct", HEADER.replace(b"direct_methods_size : 1", b"direct_methods_size : 2")),
            ("virtual", HEADER.replace(b"virtual_methods_size: 0", b"virtual_methods_size: 1")),
        )
        for kind, header in cases:
            with self.subTest(kind=kind):
                secondary = header + METHODS + method(RETURN) + VIRTUAL + CLASS_END
                path = self.archive("app.apk", ("classes.dex", (primary,)), ("classes2.dex", (secondary,)), raw=True)
                result = self.cli("--artifact", path, "--expect", "off")
                self.assertEqual(result.returncode, 1)
                self.assertIn(f"{path}!/classes2.dex", result.stderr)
                self.assertIn("method count mismatch", result.stderr)
                self.assertNotIn("PASS", result.stdout)

    def test_sdk_auto_discovery_does_not_fall_back_to_36(self):
        sdk = self.work / "sdk"
        old = sdk / "build-tools/36.0.0/dexdump"
        old.parent.mkdir(parents=True)
        old.write_text("not a supported dexdump")
        old.chmod(0o700)
        with patch.dict("os.environ", {"ANDROID_HOME": str(sdk)}):
            with self.assertRaisesRegex(DexError, r'Missing executable .*37\.0\.0/dexdump.*sdkmanager "build-tools;37\.0\.0"'):
                find_dexdump()
            result = subprocess.run([sys.executable, "-B", CLI, "--artifact", "app.apk", "--expect", "off"],
                                    text=True, capture_output=True)
            self.assertEqual(result.returncode, 1)
            self.assertIn('sdkmanager "build-tools;37.0.0"', result.stderr)
            self.assertNotIn("PASS", result.stdout)
            supported = sdk / "build-tools/37.0.0/dexdump"
            supported.parent.mkdir()
            supported.symlink_to(self.tool)
            self.assertEqual(find_dexdump(), supported)

    def test_cli_rejects_repeated_artifact_and_expect(self):
        leaking = self.archive("leaking.apk", ("classes.dex", (load(CONTROL), load(GUARDED))))
        clean = self.archive("clean.apk", ("classes.dex", (load(CONTROL),)))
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
        path = self.archive("app.aab", ("base/dex/classes.dex", (load(CONTROL),)),
                            ("other/dex/classes.dex", (load(GUARDED),)), ("other/dex/classes.dex", (load(CONTROL),)))
        with patch("android_dex.dump_lines") as dump, self.assertRaisesRegex(
            DexError, "duplicate DEX path other/dex/classes.dex"
        ):
            verify_artifact(path, self.tool, "off")
        dump.assert_not_called()
        self.assertNotIn("PASS", self.output.getvalue())

    def test_reads_by_zip_info_and_not_by_name(self):
        path = self.archive("app.apk", ("classes.dex", (load(CONTROL),)), ("classes2.dex", (load(GUARDED),)))
        original = ZipFile.open
        reads = []

        def open_dex(archive, item, *args, **kwargs):
            self.assertIsInstance(item, ZipInfo)
            reads.append(item.filename)
            return original(archive, item, *args, **kwargs)

        with patch.object(ZipFile, "open", open_dex):
            entries = list(dex_instructions(path, self.tool, lambda _: True))
        self.assertEqual(reads, ["classes.dex", "classes2.dex"])
        self.assertEqual(entries[1], ("classes2.dex", [code_rows(load(GUARDED))[1]]))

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
