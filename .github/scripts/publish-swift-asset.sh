#!/usr/bin/env bash
set -euo pipefail
if ! gh release view "$TAG" >/dev/null 2>&1; then
  gh release create "$TAG" --verify-tag --draft --title "$TAG" --generate-notes
fi
asset=FeaturedCore.xcframework.zip
if ! gh release view "$TAG" --json assets --jq '.assets[].name' | grep -Fx "$asset"; then
  gh release upload "$TAG" "prepared/$asset"
fi
download=$(mktemp -d)
trap 'rm -rf "$download"' EXIT
gh release download "$TAG" --pattern "$asset" --dir "$download"
python3 .github/scripts/swift-release.py verify "$TAG" "$download/$asset"
if [[ "$(gh release view "$TAG" --json isDraft --jq .isDraft)" = true ]]; then
  gh release edit "$TAG" --draft=false
fi
