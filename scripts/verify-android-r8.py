#!/usr/bin/env python3
"""Verify guarded and control string loads in final APK/AAB files, or build the quick-start matrix."""

import argparse
import os
import sys
from pathlib import Path

from android_dex import BUILD_TOOLS, DexError, find_dexdump
from android_r8 import CONTROL, GUARDED, verify_artifact


class StoreOnce(argparse.Action):
    def __call__(self, parser, namespace, values, option_string=None):
        if getattr(namespace, self.dest) is not None:
            parser.error(f"{option_string} may only be specified once")
        setattr(namespace, self.dest, values)


def marker(value):
    if not value.strip() or any(not 32 <= ord(c) <= 126 or c in '\\"' for c in value):
        raise argparse.ArgumentTypeError('use a non-empty printable ASCII marker without quote or backslash')
    return value


def main():
    parser = argparse.ArgumentParser(description=__doc__, allow_abbrev=False)
    parser.register("action", "once", StoreOnce)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--artifact", action="once", type=Path, help="APK or AAB to check (run separately for each file)")
    mode.add_argument("--repo", action="once", type=Path, help="isolated Maven Local for the quick-start matrix")
    parser.add_argument("--expect", action="once", choices=("on", "off"), help="expected guarded load in --artifact")
    parser.add_argument("--guarded", action="once", type=marker, help=f"guarded literal (default {GUARDED})")
    parser.add_argument("--control", action="once", type=marker, help=f"always-present literal (default {CONTROL})")
    parser.add_argument("--out", action="once", type=Path, help="new or empty evidence directory for --repo")
    parser.add_argument("--dexdump", action="once", type=Path,
                        help=f"path to dexdump (compatible with SDK Build Tools {BUILD_TOOLS}); default: find it in SDK")
    args = parser.parse_args()
    if args.artifact is not None:
        if args.expect is None or args.out is not None:
            parser.error("--artifact requires --expect and does not take --out")
        guarded = args.guarded or GUARDED
        control = args.control or CONTROL
        if guarded == control:
            parser.error("guarded and control markers must be distinct")
    else:
        if args.out is None or any(value is not None for value in (args.expect, args.guarded, args.control)):
            parser.error("--repo requires --out and uses the quick-start's fixed markers and matrix")
    try:
        tool = args.dexdump.resolve() if args.dexdump else find_dexdump()
        if not tool.is_file() or not os.access(tool, os.X_OK):
            raise DexError(f"not an executable dexdump: {tool}")
        if args.artifact is not None:
            verify_artifact(args.artifact, tool, args.expect, guarded, control)
        else:
            from android_r8_matrix import run_matrix

            run_matrix(args.repo.resolve(), args.out.resolve(), tool)
    except (OSError, RuntimeError) as error:
        print(f"ERROR: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
