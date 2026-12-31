"""Check a fresh consumer's Gradle downloads against the signed release inventory."""
import argparse
from collections import defaultdict
import hashlib
from pathlib import Path
import re

from candidate_version import GROUP, read_version
from publication import BINARIES, BOM, COORDINATES, MARKERS, PLUGIN_IDS, check

ROOT = Path(__file__).resolve().parents[1]


def verify(home, inventory, version, ios):
    # Gradle metadata can map e.g. featured-core-android-<version>.aar to core.aar.
    # Require the content digest within its actual Maven coordinate in either case.
    expected = defaultdict(set)
    for line in inventory.read_text().splitlines():
        digest, relative = line.split("  ")
        parts = Path(relative).parts
        group = ".".join(parts[:-3])
        module, release, name = parts[-3:]
        check(re.fullmatch("[0-9a-f]{64}", digest) and release == version and
              name.startswith((f"{module}-{version}.", f"{module}-{version}-")), f"Bad inventory line: {line}")
        expected[group, module, digest].add(name)
    check({(g, m) for g, m, _ in expected} == COORDINATES, "Unexpected release inventory")

    cache = home / "caches/modules-2/files-2.1"
    verified = set()
    for group in PLUGIN_IDS:
        directory = cache / group
        for path in directory.glob("*/*/*/*"):
            if not path.is_file():
                continue
            module, found, _, _ = path.relative_to(directory).parts
            check(found == version, f"Use a fresh Gradle home. Found {group}:{module}:{found}")
            digest = hashlib.sha256(path.read_bytes()).hexdigest()
            names = expected.get((group, module, digest))
            check(names, f"Unknown SHA-256 for {path}: {digest}")
            verified.update((group, module, name) for name in names)

    required = {(g, m, f"{m}-{version}.pom") for g, m in MARKERS | {(GROUP, BOM)}}
    binaries = {"featured-gradle-plugin", "featured-compiler-plugin", "featured-core-android", "featured-core-jvm"}
    if ios:
        binaries.update({"featured-core-iosarm64", "featured-core-iossimulatorarm64"})
    required.update((GROUP, m, f"{m}-{version}.{BINARIES[m]}") for m in binaries)
    check(required <= verified, f"Missing consumer downloads: {sorted(required - verified)}")
    coordinates = {(g, m) for g, m, _ in verified}
    print(f"PASS {len(verified)} Featured files from {len(coordinates)} coordinates match Central at {version}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--gradle-home", type=Path, required=True, help="empty before the consumer checks")
    parser.add_argument("--ios", action="store_true", help="also require the device and simulator KLIBs")
    args = parser.parse_args()
    version = read_version(ROOT)
    verify(args.gradle_home, ROOT / "docs/releases" / version / "central.sha256", version, args.ios)
