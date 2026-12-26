"""Exact const-string assertions shared by the R8 CLI and its tests."""

import re

from android_dex import DexError, dex_instructions

CONTROL = "FEATURED_R8_CONTROL_368"
GUARDED = "FEATURED_R8_GUARDED_368"

# dexdump -d: byte address, raw code units, DEX PC, opcode, register, quoted operand, string index.
# The shared reader supplies only rows inside method disassembly. Match the exact opcode here.
OPCODE = re.compile(rb"^\s*[0-9a-f]+: [0-9a-f .]+\|[0-9a-f]+: const-string(?:/jumbo)?\s+")
OPERAND = re.compile(rb'v[0-9]+, "((?:[^"\\\r\n]|\\[^\r\n])*)" // string@[0-9a-f]+\s*$')


def verify_artifact(artifact, tool, expect, guarded=GUARDED, control=CONTROL):
    guarded_bytes, control_bytes = guarded.encode("ascii"), control.encode("ascii")
    guarded_paths = []
    scanned = []
    has_control = False
    for entry, lines in dex_instructions(artifact, tool, OPCODE.match):
        guarded_count = control_count = 0
        for line in lines:
            operand = OPERAND.fullmatch(line, OPCODE.match(line).end())
            if not operand:
                raise DexError(f"{artifact}!/{entry}: unrecognized const-string instruction: {line[:160]!r}")
            guarded_count += operand[1] == guarded_bytes
            control_count += operand[1] == control_bytes
        path = f"{artifact}!/{entry}"
        scanned.append(path)
        print(f"DEX {path}: control={control_count} guarded={guarded_count}")
        if guarded_count:
            guarded_paths.append(path)
        has_control |= bool(control_count)

    if not has_control:
        raise DexError(f"{artifact}: missing control load {control!r} in {', '.join(scanned)}")
    if expect == "off" and guarded_paths:
        raise DexError(f"unexpected guarded load {guarded!r} in {', '.join(guarded_paths)} (expected OFF)")
    if expect == "on" and not guarded_paths:
        raise DexError(f"{artifact}: missing guarded load {guarded!r} in {', '.join(scanned)} (expected ON)")
    print(f"PASS {artifact} expected={expect.upper()}")
