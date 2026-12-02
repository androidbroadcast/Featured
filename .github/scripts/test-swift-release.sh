#!/usr/bin/env bash
set -euo pipefail

root=$(git rev-parse --show-toplevel)
fixture=$(mktemp -d)
trap 'rm -rf "$fixture"' EXIT
cd "$fixture"
git init -q
cp "$root/Package.swift" .
echo fixture > binary
zip -q FeaturedCore.xcframework.zip binary
verify=(python3 "$root/.github/scripts/swift-release.py")
"${verify[@]}" prepare v9.8.7 FeaturedCore.xcframework.zip
git add Package.swift
git -c user.name=test -c user.email=test@example.com commit -qm fixture
git tag v9.8.7
git checkout -q --detach v9.8.7
"${verify[@]}" verify v9.8.7 FeaturedCore.xcframework.zip
if "${verify[@]}" verify v9.8.6 FeaturedCore.xcframework.zip; then exit 1; fi
echo changed >> binary
zip -q -FS FeaturedCore.xcframework.zip binary
if "${verify[@]}" verify v9.8.7 FeaturedCore.xcframework.zip; then exit 1; fi
