"""Stream instruction lines from every DEX entry in an Android ZIP artifact."""

import os
import re
import shutil
import subprocess
import tempfile
import zipfile
import zlib
from pathlib import Path

OPENED = re.compile(rb"Opened '.*', DEX version '[0-9]{3}'\r?\n")
CLASS_COUNT = re.compile(rb"class_defs_size\s*:\s*([0-9]+)\s*")
CLASS = re.compile(rb"Class #([0-9]+)\s+-\s*")
# In dexdump's plain-text format this line follows the class's fields and methods.
CLASS_END = re.compile(rb"  source_file_idx[ \t]*: -?[0-9]+ \(.*\)\r?\n")
METHOD_SECTIONS = {b"  Direct methods    -", b"  Virtual methods   -"}
DISASSEMBLY_START = re.compile(rb"([0-9a-f]+):[ \t]+\|\[\1\] [^\r\n]+\r?\n")
DISASSEMBLY_END = re.compile(rb"      catches[ \t]+: (?:\(none\)|[0-9]+)\r?\n")
INSTRUCTION_ROW = re.compile(rb"^[0-9a-f]+: [0-9a-f .]+\|[0-9a-f]+: ")


class DexError(RuntimeError):
    pass


def find_dexdump():
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if sdk:
        for tool in sorted((Path(sdk) / "build-tools").glob("*/dexdump"), reverse=True):
            if tool.is_file() and os.access(tool, os.X_OK):
                return tool
    raise DexError("Set ANDROID_HOME or ANDROID_SDK_ROOT and install Android SDK build-tools with dexdump")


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


def dump_lines(tool, dex, select):
    opened = headers = classes = finished_classes = 0
    expected_classes = []
    ordered_classes = True
    in_methods = False
    method_code = None
    complete_methods = True
    lines = []
    with tempfile.TemporaryFile() as errors:
        # -f describes the DEX even if it has no classes or string loads.
        with subprocess.Popen([tool, "-d", "-f", dex], stdout=subprocess.PIPE, stderr=errors) as dump:
            for line in dump.stdout:
                plain = line.rstrip(b"\r\n")
                if OPENED.fullmatch(line):
                    opened += 1
                elif plain == b"DEX file header:":
                    headers += 1
                elif count := CLASS_COUNT.fullmatch(line):
                    expected_classes.append(int(count[1]))
                elif item := CLASS.fullmatch(line):
                    ordered_classes &= int(item[1]) == classes == finished_classes
                    classes += 1
                elif CLASS_END.fullmatch(line):
                    ordered_classes &= classes == finished_classes + 1
                    finished_classes += 1
                    complete_methods &= method_code is None
                    in_methods = False
                elif classes == finished_classes + 1 and plain in METHOD_SECTIONS:
                    complete_methods &= method_code is None
                    in_methods = True
                elif in_methods and plain == b"      code          -":
                    complete_methods &= method_code is None
                    method_code = "header"
                elif method_code == "header" and DISASSEMBLY_START.fullmatch(line):
                    method_code = "instructions"
                elif method_code is not None and DISASSEMBLY_END.fullmatch(line):
                    complete_methods &= method_code == "instructions"
                    method_code = None
                elif method_code == "instructions" and INSTRUCTION_ROW.match(line) and select(line):
                    lines.append(line)
            status = dump.wait()
        errors.seek(0)
        stderr = errors.read().decode(errors="replace").strip()
    if status or stderr:
        raise DexError(f"dexdump failed (exit {status}): {stderr or 'no diagnostic'}")
    if (opened != 1 or headers != 1 or expected_classes != [classes] or classes != finished_classes
            or not ordered_classes or not complete_methods or method_code is not None):
        raise DexError(f"dexdump produced no recognizable complete DEX dump (exit {status}; "
                       f"opened={opened}, headers={headers}, class_defs_size={expected_classes}, "
                       f"classes={classes}, finished_classes={finished_classes}; "
                       f"method disassembly complete={complete_methods and method_code is None})")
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
