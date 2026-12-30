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

download_preparation() {
  local run workflow branch revision event result
  run=$(gh api "repos/$GITHUB_REPOSITORY/actions/runs/$run_id" \
    --jq '[.path, .head_branch, .head_sha, .event, .conclusion] | @tsv')
  IFS=$'\t' read -r workflow branch revision event result <<< "$run"
  if [[ "$workflow" != '.github/workflows/prepare-swift-release.yml' || "$branch" != main ||
        "$revision" != "$(git rev-parse HEAD^)" || "$event" != workflow_dispatch || "$result" != success ]]; then
    echo "Expected a successful preparation on the parent commit of $TAG on main, got $run" >&2
    exit 1
  fi
  gh run download "$run_id" -n swift-release -D "$work/prepared"
  cmp Package.swift "$work/prepared/Package.swift"
  archive="$work/prepared/$asset"
  python3 .github/scripts/swift-release.py verify "$TAG" "$archive"
  echo "Verified $asset from preparation $run_id on $revision"
}

restore=false
if [[ $# == 1 && $1 == --verify-prepared ]]; then
  download_preparation
  exit 0
elif [[ $# -ne 0 ]]; then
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
exists=true
if ! assets=$(gh release view "$TAG" --json assets --jq '.assets[].name'); then
  exists=false
  assets=''
fi
if ! grep -Fxq "$asset" <<< "$assets"; then
  if [[ "$restore" = true ]]; then
    archive=$2
  else
    download_preparation
  fi
  if [[ "$exists" = false ]]; then
    gh release create "$TAG" "${create_flags[@]}"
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
