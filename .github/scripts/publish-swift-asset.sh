#!/usr/bin/env bash
set -euo pipefail

asset=FeaturedCore.xcframework.zip
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

# The tag's manifest commit binds its parent's prepared source tree to the asset digest.
test "$(git rev-parse HEAD)" = "$(git rev-parse "$TAG^{commit}")"
run_id=$(git log -1 --format='%(trailers:key=Swift-Release-Run,valueonly)')
[[ "$run_id" =~ ^[0-9]+$ ]]
test "$(git diff --name-only HEAD^ HEAD)" = Package.swift

restore=false
if [[ $# -ne 0 ]]; then
  [[ $# == 2 && $1 == --restore ]]
  restore=true
  python3 .github/scripts/swift-release.py verify "$TAG" "$2"
fi

# Pass the prerelease flags on both operations, including retries against an existing draft.
create_flags=(--verify-tag --draft --title "$TAG")
if [[ "$TAG" == v2.0.0-rc01 ]]; then
  create_flags+=(--notes-file docs/releases/2.0.0-rc01/notes.md)
else
  create_flags+=(--generate-notes)
fi
edit_flags=(--draft=false)
if [[ "$TAG" == *-* ]]; then
  create_flags+=(--prerelease --latest=false)
  edit_flags+=(--prerelease --latest=false)
fi
if ! gh release view "$TAG" >/dev/null 2>&1; then
  gh release create "$TAG" "${create_flags[@]}"
fi
assets=$(gh release view "$TAG" --json assets --jq '.assets[].name')
if ! grep -Fxq "$asset" <<< "$assets"; then
  if [[ "$restore" = true ]]; then
    archive=$2
  else
    test "$(gh api "repos/$GITHUB_REPOSITORY/actions/runs/$run_id" --jq '.path')" = '.github/workflows/prepare-swift-release.yml'
    test "$(gh run view "$run_id" --json headSha --jq .headSha)" = "$(git rev-parse HEAD^)"
    gh run download "$run_id" -n swift-release -D "$work/prepared"
    cmp Package.swift "$work/prepared/Package.swift"
    archive="$work/prepared/$asset"
    python3 .github/scripts/swift-release.py verify "$TAG" "$archive"
  fi
  gh release upload "$TAG" "$archive"
fi

gh release download "$TAG" --pattern "$asset" --dir "$work"
python3 .github/scripts/swift-release.py verify "$TAG" "$work/$asset"
if [[ "$restore" = false && "$(gh release view "$TAG" --json isDraft --jq .isDraft)" = true ]]; then
  gh release edit "$TAG" "${edit_flags[@]}"
fi
if [[ "$restore" = false && "$TAG" == *-* ]]; then
  test "$(gh release view "$TAG" --json isPrerelease --jq .isPrerelease)" = true
fi
