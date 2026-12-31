#!/usr/bin/env bash
set -euo pipefail

if [[ $# == 0 ]]; then
  bash "$0" v9.8.7
  bash "$0" v2.0.0-rc01
  exit 0
fi
root=$(git rev-parse --show-toplevel)
fixture=$(mktemp -d)
trap 'rm -rf "$fixture"' EXIT
cd "$fixture"
git init -q -b main
git config user.name test
git config user.email test@example.com
cp "$root/Package.swift" .
mkdir -p .github/scripts
cp "$root/.github/scripts/swift-release.py" .github/scripts/
git add .
git commit -qm 'Previous release'
git checkout -qb develop
echo 'new library version' > library
git add library
git commit -qm 'Prepare version on develop'
git checkout -q main
git merge -q --no-ff develop -m 'Merge develop for release'
source_sha=$(git rev-parse HEAD)
export source_sha
export TAG=$1 GITHUB_REPOSITORY=example/Featured
asset=FeaturedCore.xcframework.zip
echo fixture > binary
zip -q "$asset" binary
verify=(python3 .github/scripts/swift-release.py)
"${verify[@]}" prepare "$TAG" "$asset"
git add Package.swift
git commit -qm 'Prepare package' -m 'Swift-Release-Run: 42'
git tag "$TAG"
git checkout -q --detach "$TAG"
"${verify[@]}" verify "$TAG" "$asset"
if "${verify[@]}" verify v9.8.6 "$asset"; then exit 1; fi

export mock_release="$fixture/mock-release" mock_artifact="$fixture/artifact"
mkdir -p "$mock_artifact" backup
cp "$asset" Package.swift "$mock_artifact/"
cp "$asset" backup/
check_release_flags() {
  if [[ $2 == create && "$TAG" == v2.0.0-rc01 ]]; then
    [[ " $* " == *' --notes-file docs/releases/2.0.0-rc01/notes.md '* ]] || return 1
  fi
  if [[ "$TAG" == *-* ]]; then
    [[ " $* " == *' --prerelease '* && " $* " == *' --latest=false '* ]]
  else
    [[ " $* " != *' --prerelease '* && " $* " != *' --latest='* ]]
  fi
}
gh() {
  if [[ $1 == api || $1 == run ]]; then
    echo "$*" >> "$fixture/actions-calls"
    [[ -d "$mock_artifact" ]] || return 1
    case "$1 $2" in
      "api repos/example/Featured/actions/runs/42")
        printf '%s\t%s\t%s\t%s\t%s\n' '.github/workflows/prepare-swift-release.yml' \
          "${run_branch:-main}" "$source_sha" "${run_event:-workflow_dispatch}" "${run_result:-success}" ;;
      'run download') [[ $3 == 42 && $5 == swift-release ]] && mkdir -p "$7" && cp "$mock_artifact/"* "$7/" ;;
      *) return 1 ;;
    esac
    return
  fi
  [[ $1 == release ]] || return 1
  case "$2" in
    view)
      [[ -d "$mock_release" ]] || return 1
      case "${5:-}" in
        assets) if [[ -f "$mock_release/FeaturedCore.xcframework.zip" ]]; then echo FeaturedCore.xcframework.zip; fi ;;
        isDraft) cat "$mock_release/draft" ;;
        isPrerelease) cat "$mock_release/prerelease" ;;
      esac ;;
    create)
      [[ "$4 $5" == '--verify-tag --draft' ]] || return 1
      check_release_flags "$@" || return 1
      mkdir "$mock_release" && echo true > "$mock_release/draft"
      ;;
    upload) [[ ! -e "$mock_release/${4##*/}" ]] && cp "$4" "$mock_release/" ;;
    download) cp "$mock_release/$5" "$7/" ;;
    edit)
      [[ "$4" == '--draft=false' ]] || return 1
      check_release_flags "$@" || return 1
      echo false > "$mock_release/draft"
      [[ "$TAG" == *-* ]] && echo true > "$mock_release/prerelease" || echo false > "$mock_release/prerelease"
      ;;
    *) return 1 ;;
  esac
}
export fixture
export -f gh check_release_flags
publish=(bash "$root/.github/scripts/publish-swift-asset.sh")
# A bad preparation must never create a draft or reach the Central upload.
if source_sha=wrong "${publish[@]}"; then exit 1; fi
test ! -e "$mock_release"
if source_sha=wrong "${publish[@]}" --verify-prepared; then exit 1; fi
if run_result=failure "${publish[@]}" --verify-prepared; then exit 1; fi
if run_event=pull_request "${publish[@]}" --verify-prepared; then exit 1; fi
if run_branch=other "${publish[@]}" --verify-prepared; then exit 1; fi
echo wrong >> "$mock_artifact/Package.swift"
if "${publish[@]}" --verify-prepared; then exit 1; fi
cp Package.swift "$mock_artifact/"
echo corrupt >> "$mock_artifact/$asset"
if "${publish[@]}" --verify-prepared; then exit 1; fi
cp "$asset" "$mock_artifact/"
"${publish[@]}" --verify-prepared
test ! -e "$mock_release"
"${publish[@]}"
test "$(cat "$mock_release/draft")" = false

# The Actions run and artifact disappear. Both public and draft retries use the release asset.
mv "$mock_artifact" "$fixture/expired"
: > "$fixture/actions-calls"
"${publish[@]}"
echo true > "$mock_release/draft"
"${publish[@]}"
test "$(cat "$mock_release/draft")" = false
echo true > "$mock_release/draft"
echo corrupted >> "$mock_release/$asset"
if "${publish[@]}"; then exit 1; fi
test "$(cat "$mock_release/draft")" = true
test ! -s "$fixture/actions-calls"

# If expiration precedes the first upload, restore the exact original bytes.
mv "$mock_release" "$fixture/old-release"
if "${publish[@]}"; then exit 1; fi
test ! -f "$mock_release/$asset"
if "${publish[@]}" --restore "$fixture/old-release/$asset"; then exit 1; fi
test ! -f "$mock_release/$asset"
"${publish[@]}" --restore "$fixture/backup/$asset"
test "$(cat "$mock_release/draft")" = true
"${publish[@]}"
test "$(cat "$mock_release/draft")" = false
