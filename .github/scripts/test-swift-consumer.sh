#!/usr/bin/env bash
# Check the prepared XCFramework before tagging, then the exact public SwiftPM product after upload.
set -euo pipefail

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir -p "$work/Sources/Consumer"
echo 'import FeaturedCore' > "$work/Sources/Consumer/Consumer.swift"

if [[ $# -eq 1 ]]; then
  unzip -q "$1" -d "$work"/prepared
  artifacts="$work/prepared"
else
  [[ $# -eq 0 ]]
  revision=$(git rev-parse "$TAG^{commit}")
  cd "$work"
  cat > Package.swift <<MANIFEST
// swift-tools-version: 5.9
import PackageDescription
let package = Package(name: "Consumer", platforms: [.iOS(.v16)],
    products: [.library(name: "Consumer", targets: ["Consumer"])],
    dependencies: [.package(url: "https://github.com/$GITHUB_REPOSITORY.git", exact: "${TAG#v}")],
    targets: [.target(name: "Consumer", dependencies: [.product(name: "FeaturedCore", package: "Featured")])])
MANIFEST
  swift package --cache-path "$work/cache" resolve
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
  artifacts="$work/.build/artifacts"
fi

# Typecheck against the simulator slice that SwiftPM downloaded and verified using the tagged checksum.
framework=$(find "$artifacts" -path '*/FeaturedCore.xcframework/*-simulator/FeaturedCore.framework' -type d -print -quit)
test -d "$framework"
xcrun --sdk iphonesimulator swiftc -typecheck -target arm64-apple-ios16.0-simulator \
    -sdk "$(xcrun --sdk iphonesimulator --show-sdk-path)" -F "$(dirname "$framework")" \
    "$work/Sources/Consumer/Consumer.swift"
echo "PASS import FeaturedCore from $framework"
