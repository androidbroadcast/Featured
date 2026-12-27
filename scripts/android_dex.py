"""Stream instruction lines from every DEX entry in an Android ZIP artifact."""

import os
import re
import shutil
import subprocess
import tempfile
import zipfile
import zlib
from pathlib import Path

BUILD_TOOLS = "37.0.0"
CLASS_COUNT = re.compile(rb"class_defs_size\s*:\s*([0-9]+)\s*")
CLASS_HEADER = re.compile(rb"Class #([0-9]+) header:\r?\n")
CLASS = re.compile(rb"Class #([0-9]+)\s+-\s*")
# In dexdump -n this terminator contains only the index, not free-form SourceFile text.
SOURCE_FILE_PREFIX = b"  source_file_idx"
CLASS_END = re.compile(rb"  source_file_idx[ \t]*: -?[0-9]+\r?\n")
METHOD_SECTIONS = {b"  Direct methods    -": "direct", b"  Virtual methods   -": "virtual"}
METHOD_COUNT = re.compile(rb"(direct|virtual)_methods_size[ \t]*: ([0-9]+)\r?\n")
METHOD_DECLARATION = re.compile(rb"    #([0-9]+)[ \t]+: \(in [^\r\n]+\)\r?\n")
METHOD_ACCESS = re.compile(rb"      access[ \t]+: 0x([0-9a-f]+) \([^\r\n]*\)\r?\n")
# DEX encoded_method has no code item only for ACC_NATIVE or ACC_ABSTRACT.
NO_CODE_ACCESS = 0x0100 | 0x0400
CODE_START = b"      code          -"
NO_CODE = b"      code          : (none)"
CODE_SIZE = re.compile(rb"      insns size[ \t]+: ([0-9]+) 16-bit code units\r?\n")
DISASSEMBLY_START = re.compile(rb"([0-9a-f]+):[ \t]+\|\[\1\] [^\r\n]+\r?\n")
DISASSEMBLY_END = re.compile(rb"      catches[ \t]+: (?:\(none\)|[0-9]+)\r?\n")
INSTRUCTION_ROW = re.compile(rb"([0-9a-f]+):((?: [0-9a-f]{4}){1,7})( \.\.\.)? *\|([0-9a-f]+): ([^\r\n]+)\r?\n")
PAYLOAD = re.compile(rb"(?:packed-switch|sparse-switch|array)-data \(([0-9]+) units\)")
DEBUG_SECTION = re.compile(rb"      (?:positions|locals)[ \t]+:\r?\n")
STRING_OPCODES = {b"1a": b"const-string", b"1b": b"const-string/jumbo"}
STRING_OPERAND = re.compile(rb'v([0-9]+), "((?:[^"\\\r\n]|\\[^\r\n])*)" // string@([0-9a-f]+)')


class DexError(RuntimeError):
    pass


def find_dexdump():
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    install = f'Install Android SDK Build Tools {BUILD_TOOLS} (sdkmanager "build-tools;{BUILD_TOOLS}").'
    if sdk:
        tool = Path(sdk) / "build-tools" / BUILD_TOOLS / "dexdump"
        if tool.is_file() and os.access(tool, os.X_OK):
            return tool
        raise DexError(f"Missing executable {tool}. {install}")
    raise DexError(f"Set ANDROID_HOME or ANDROID_SDK_ROOT. {install}")


def dex_entries(archive, primary):
    seen = set()
    entries = []
    for entry in archive.infolist():
        if not (entry.filename.endswith(".dex") or entry.orig_filename.endswith(".dex")):
            continue
        if entry.orig_filename != entry.filename:
            raise DexError(f"ambiguous DEX path {entry.orig_filename!r}")
        if entry.filename in seen:
            raise DexError(f"duplicate DEX path {entry.filename}")
        seen.add(entry.filename)
        entries.append(entry)
    if primary not in seen:
        raise DexError(f"missing primary DEX {primary}")
    return entries


def consistent_string_instruction(words, instruction):
    raw_opcode = words[1:3]
    decoded, _, operand = instruction.partition(b" ")
    if raw_opcode not in STRING_OPCODES:
        return decoded not in STRING_OPCODES.values()
    if decoded != STRING_OPCODES[raw_opcode] or words.count(b" ") != (2 if raw_opcode == b"1a" else 3):
        return False
    fields = STRING_OPERAND.fullmatch(operand)
    if not fields:
        return False
    raw = bytes.fromhex(words.decode("ascii"))
    return int(fields[1]) == raw[1] and int(fields[3], 16) == int.from_bytes(raw[2:], "little")


def scan_dump(stream, select):
    headers = classes = finished_classes = 0
    expected_classes = []
    ordered_classes = True
    class_header = False
    method_counts = {}
    seen_methods = {}
    section = None
    phase = None
    access = None
    size = pc = code_offset = 0
    lines = []
    error = None
    for line in stream:
        if error:
            continue  # Drain the child so its exit status and stderr are still available.
        plain = line.rstrip(b"\r\n")
        if phase == "instructions":
            if DISASSEMBLY_END.fullmatch(line):
                if pc != size:
                    error = f"incomplete method disassembly: covered {pc} of {size} code units"
                phase = None
            elif row := INSTRUCTION_ROW.fullmatch(line):
                address, words, truncated, printed_pc, mnemonic = row.groups()
                visible_width = words.count(b" ")
                payload = PAYLOAD.fullmatch(mnemonic)
                width = int(payload[1]) if payload else visible_width
                if (int(printed_pc, 16) != pc or int(address, 16) != code_offset + 16 + 2 * pc
                        or width <= 0 or pc + width > size or visible_width != min(width, 7)
                        or bool(truncated) != (width > 7)):
                    error = f"inconsistent instruction at DEX PC {pc:#x}: {plain[:120]!r}"
                elif not consistent_string_instruction(words, mnemonic):
                    error = f"conflicting or malformed const-string opcode/operand at DEX PC {pc:#x}: {plain[:120]!r}"
                else:
                    pc += width
                    if select(line):
                        lines.append(line)
            else:
                # Metadata cannot interrupt a method and subsequently reopen disassembly.
                error = f"incomplete method disassembly at DEX PC {pc:#x}: {plain[:120]!r}"
        elif phase == "header":
            if header := DISASSEMBLY_START.fullmatch(line):
                code_offset = int(header[1], 16)
                pc = 0
                phase = "instructions"
            else:
                error = "missing disassembly header after insns size"
        elif phase == "size":
            if declaration := CODE_SIZE.fullmatch(line):
                size = int(declaration[1])
                if size == 0:
                    error = "concrete method has an empty code body (insns size 0)"
                else:
                    phase = "header"
            elif not re.fullmatch(rb"      (?:registers|ins|outs)[ \t]+: [0-9]+", plain):
                error = "missing insns size in method disassembly"
        elif plain == b"DEX file header:":
            headers += 1
        elif count := CLASS_COUNT.fullmatch(line):
            expected_classes.append(int(count[1]))
        elif header := CLASS_HEADER.fullmatch(line):
            if class_header or int(header[1]) != classes or classes != finished_classes or phase is not None:
                error = "unexpected DEX class header"
            class_header = True
            method_counts = {}
        elif count := METHOD_COUNT.fullmatch(line):
            name = count[1].decode("ascii")
            if not class_header or name in method_counts:
                error = "unexpected or repeated DEX method count"
            method_counts[name] = int(count[2])
        elif item := CLASS.fullmatch(line):
            if not class_header or method_counts.keys() != {"direct", "virtual"}:
                error = f"Class #{classes} has no complete -h method counts"
            ordered_classes &= int(item[1]) == classes == finished_classes and phase is None
            class_header = False
            seen_methods = {}
            section = None
            classes += 1
        elif line.startswith(SOURCE_FILE_PREFIX):
            # SourceFile is emitted unescaped. Do not treat any continuation as syntax.
            if not CLASS_END.fullmatch(line):
                error = "unexpected SourceFile text in dexdump -n output"
            else:
                ordered_classes &= classes == finished_classes + 1 and phase is None
                if seen_methods != method_counts:
                    error = f"Class #{classes - 1} method count mismatch: expected {method_counts}, saw {seen_methods}"
                finished_classes += 1
                section = None
        elif DEBUG_SECTION.fullmatch(line):
            error = "unexpected debug metadata in dexdump -n output"
        elif classes == finished_classes + 1 and plain in METHOD_SECTIONS:
            ordered_classes &= phase is None
            section = METHOD_SECTIONS[plain]
            if section in seen_methods or (section == "virtual" and "direct" not in seen_methods):
                error = f"unexpected {section} method section in Class #{classes - 1}"
            seen_methods[section] = 0
        elif section and (item := METHOD_DECLARATION.fullmatch(line)):
            ordered_classes &= phase is None
            # With -e dexdump can hide an entry while preserving its original ordinal.
            if int(item[1]) != seen_methods[section]:
                error = f"Class #{classes - 1} method count mismatch: missing {section} method #{seen_methods[section]}"
            seen_methods[section] += 1
            phase = "declaration"
            access = None
        elif phase == "declaration" and (flags := METHOD_ACCESS.fullmatch(line)):
            if access is not None:
                error = "repeated access flags for a declared method"
            access = int(flags[1], 16)
        elif plain in (CODE_START, NO_CODE):
            if phase != "declaration":
                error = "method code without a preceding method declaration"
            elif access is None:
                error = "missing access flags for a declared method"
            elif plain == NO_CODE and not access & NO_CODE_ACCESS:
                error = f"concrete method has no code (access=0x{access:04x})"
            elif plain == CODE_START and access & NO_CODE_ACCESS:
                error = f"native or abstract method has code (access=0x{access:04x})"
            else:
                phase = "size" if plain == CODE_START else None
        elif DISASSEMBLY_START.fullmatch(line) or DISASSEMBLY_END.fullmatch(line) or CODE_SIZE.fullmatch(line):
            error = "disassembly outside a declared method"
    if not error and (headers != 1 or expected_classes != [classes] or class_header
                      or classes != finished_classes or not ordered_classes or phase is not None):
        error = (f"headers={headers}, class_defs_size={expected_classes}, "
                 f"classes={classes}, finished_classes={finished_classes}, method phase={phase}")
    return lines, error


def dump_lines(tool, dex, select):
    with tempfile.TemporaryFile() as errors:
        # -f describes even classless DEX; -h adds class method counts; -n excludes free-form debug text.
        with subprocess.Popen([tool, "-d", "-f", "-h", "-n", dex], stdout=subprocess.PIPE, stderr=errors) as dump:
            lines, error = scan_dump(dump.stdout, select)
            status = dump.wait()
        errors.seek(0)
        stderr = errors.read().decode(errors="replace").strip()
    if status or stderr:
        raise DexError(f"dexdump failed (exit {status}): {stderr or 'no diagnostic'}")
    if error:
        raise DexError(f"dexdump produced no recognizable complete DEX dump (exit {status}): {error}")
    return lines


def dex_instructions(artifact, tool, select):
    primary = {".apk": "classes.dex", ".aab": "base/dex/classes.dex"}.get(artifact.suffix)
    if not primary:
        raise DexError(f"{artifact}: expected an .apk or .aab path")
    entry_path = ""
    try:
        with zipfile.ZipFile(artifact) as archive, tempfile.TemporaryDirectory() as work:
            entries = dex_entries(archive, primary)  # Reject duplicates before reading or dumping any DEX.
            dex = Path(work) / "code.dex"
            for entry in entries:
                entry_path = f"!/{entry.filename}"
                if not entry.file_size:
                    raise DexError("empty DEX")
                with archive.open(entry) as source, dex.open("wb") as target:
                    magic = source.read(8)
                    # dexdump can also open ZIP files; don't let one masquerade as a DEX entry.
                    if not re.fullmatch(rb"dex\n[0-9]{3}\x00", magic):
                        raise DexError("invalid DEX magic")
                    target.write(magic)
                    shutil.copyfileobj(source, target)
                yield entry.filename, dump_lines(tool, dex, select)
    except (OSError, EOFError, RuntimeError, NotImplementedError, zipfile.BadZipFile, zlib.error) as error:
        raise DexError(f"{artifact}{entry_path}: {error}") from error
