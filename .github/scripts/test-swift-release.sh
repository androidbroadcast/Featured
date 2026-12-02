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

# Exercise draft publication and retries without contacting GitHub or creating a release.
export TAG=v9.8.7
mkdir -p .github/scripts prepared
cp "$root/.github/scripts/swift-release.py" .github/scripts/
cp FeaturedCore.xcframework.zip prepared/
"${verify[@]}" prepare "$TAG" prepared/FeaturedCore.xcframework.zip
export mock_release="$fixture/mock-release"
gh() {
  [[ $1 == release ]] || return 1
  case "$2" in
    view)
      [[ -d "$mock_release" ]] || return 1
      case "${5:-}" in
        assets) if [[ -f "$mock_release/FeaturedCore.xcframework.zip" ]]; then echo FeaturedCore.xcframework.zip; fi ;;
        isDraft) cat "$mock_release/draft" ;;
      esac ;;
    create) [[ "$4 $5" == '--verify-tag --draft' ]] && mkdir "$mock_release" && echo true > "$mock_release/draft" ;;
    upload) [[ ! -e "$mock_release/${4##*/}" ]] && cp "$4" "$mock_release/" ;;
    download) cp "$mock_release/$5" "$7/" ;;
    edit) [[ "$4" == '--draft=false' ]] && echo false > "$mock_release/draft" ;;
    *) return 1 ;;
  esac
}
export -f gh
publish=(bash "$root/.github/scripts/publish-swift-asset.sh")
"${publish[@]}"
test "$(cat "$mock_release/draft")" = false
"${publish[@]}"
echo true > "$mock_release/draft"
echo corrupted >> "$mock_release/FeaturedCore.xcframework.zip"
if "${publish[@]}"; then exit 1; fi
test "$(cat "$mock_release/draft")" = true
