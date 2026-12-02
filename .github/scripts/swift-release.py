"""Prepare and verify the exact binary target used by a tagged Swift package."""
import argparse
import json
from pathlib import Path
import re
import subprocess


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", choices=["prepare", "verify"])
    parser.add_argument("tag")
    parser.add_argument("archive", type=Path)
    args = parser.parse_args()
    if not re.fullmatch(r"v\d+\.\d+\.\d+(?:-[0-9A-Za-z.-]+)?", args.tag):
        parser.error("Expected a release tag, such as v1.2.1")
    if args.archive.name != "FeaturedCore.xcframework.zip":
        parser.error("Unexpected asset name")

    url = f"https://github.com/AndroidBroadcast/Featured/releases/download/{args.tag}/{args.archive.name}"
    checksum = subprocess.check_output(
        ["swift", "package", "compute-checksum", str(args.archive)], text=True
    ).strip()
    if args.command == "prepare":
        manifest = Path("Package.swift")
        content = manifest.read_text()
        for field, value in [("url", url), ("checksum", checksum)]:
            content, count = re.subn(rf'{field}: "[^"]*"', f'{field}: "{value}"', content)
            if count != 1:
                parser.error(f"Expected one binary target {field}")
        manifest.write_text(content)

    package = json.loads(subprocess.check_output(["swift", "package", "dump-package"]))
    targets = [target for target in package["targets"] if target["name"] == "FeaturedCore"]
    if len(targets) != 1 or targets[0].get("url") != url or targets[0].get("checksum") != checksum:
        parser.exit(1, "Tagged manifest and binary archive disagree\n")


if __name__ == "__main__":
    main()
