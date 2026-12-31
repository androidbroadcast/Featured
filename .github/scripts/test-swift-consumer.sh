#!/usr/bin/env bash
# Resolve a local release rehearsal or the exact public SwiftPM product in a fresh consumer.
set -euo pipefail

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir -p "$work/Sources/Consumer"
echo 'import FeaturedCore' > "$work/Sources/Consumer/Consumer.swift"

if [[ $# -eq 1 ]]; then
  # The public asset does not exist yet. Use a throwaway Git repository with
  # the same product and version, changing only how SwiftPM finds the zip.
  upstream="$work/upstream/Featured"
  git init -q -b main "$upstream"
  cp "$1" "$upstream/FeaturedCore.xcframework.zip"
  python3 -B - "$upstream" <<'PY'
from pathlib import Path
import re
import sys
manifest, count = re.subn(
    r'url: "[^"]+/FeaturedCore\.xcframework\.zip",\s*checksum: "[a-f0-9]{64}"',
    'path: "FeaturedCore.xcframework.zip"', Path("Package.swift").read_text())
if count != 1:
    raise SystemExit("Expected one prepared binary target")
(Path(sys.argv[1]) / "Package.swift").write_text(manifest)
PY
  git -C "$upstream" add -f Package.swift FeaturedCore.xcframework.zip
  git -C "$upstream" -c user.name=Fixture -c user.email=fixture@example.invalid commit -qm "Test binary package"
  git -C "$upstream" tag "$TAG"
  revision=$(git -C "$upstream" rev-parse HEAD)
  url="file://$upstream"
  echo "Rehearsing a local SwiftPM pin to $TAG"
else
  [[ $# -eq 0 ]]
  revision=$(git rev-parse "$TAG^{commit}")
  url="https://github.com/$GITHUB_REPOSITORY.git"
fi

cd "$work"
cat > Package.swift <<MANIFEST
// swift-tools-version: 5.9
import PackageDescription
let package = Package(name: "Consumer", platforms: [.iOS(.v16)],
    products: [.library(name: "Consumer", targets: ["Consumer"])],
    dependencies: [.package(url: "$url", exact: "${TAG#v}")],
    targets: [.target(name: "Consumer", dependencies: [.product(name: "FeaturedCore", package: "Featured")])])
MANIFEST
swift package --cache-path "$work/cache" resolve
swift package --cache-path "$work/cache" --force-resolved-versions show-dependencies
python3 -B - "${TAG#v}" "$revision" <<'PY'
import json
from pathlib import Path
import sys
pins = json.loads(Path("Package.resolved").read_text())["pins"]
matches = [p["state"] for p in pins if p["identity"].lower() == "featured"]
if len(matches) != 1 or (matches[0]["version"], matches[0]["revision"]) != tuple(sys.argv[1:]):
    raise SystemExit(f"Wrong Featured pin: {matches}")
print("PASS SwiftPM pin", *sys.argv[1:])
PY

# Use the simulator slice that SwiftPM extracted after resolving the package.
framework=$(find "$work/.build/artifacts" -path '*/FeaturedCore.xcframework/*-simulator/FeaturedCore.framework' -type d -print)
test -d "$framework"
xcrun --sdk iphonesimulator swiftc -typecheck -target arm64-apple-ios16.0-simulator \
    -sdk "$(xcrun --sdk iphonesimulator --show-sdk-path)" -F "$(dirname "$framework")" \
    "$work/Sources/Consumer/Consumer.swift"
echo "PASS import FeaturedCore from $framework"
