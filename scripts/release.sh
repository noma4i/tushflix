#!/usr/bin/env bash
set -euo pipefail

root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd -P)"
cd "$root"
# shellcheck source=scripts/lib.sh
. "$root/scripts/lib.sh"
usage='usage: release.sh <x.y.z> [--prepare|--publish]'
[ "$#" -ge 1 ] || fail "$usage"
version="$1"
[[ "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || fail 'version must be x.y.z'
mode=""
if [ "$#" -ge 2 ]; then
  case "$2" in
    --prepare | --publish) mode="$2" ;;
    *) fail "$usage" ;;
  esac
fi
[ "$#" -le 2 ] || fail "$usage"

[ -z "$(git status --porcelain)" ] || fail 'working tree is not clean'
[ "$(git branch --show-current)" = master ] || fail 'branch must be master'

stage="$root/target/release-$version"
release_apk="$stage/tushflix-$version.apk"
debug_apk="$stage/tushflix-$version-debug.apk"
attachments=("$release_apk" "$debug_apk" "$stage/SHA256SUMS")

if [ "$mode" != --publish ]; then
  [ ! -e "$stage" ] || fail "release stage already exists: $stage"
  [ -f keystore.properties ] || fail 'keystore.properties is missing'
  store_file="$(prop keystore.properties storeFile)"
  store_password="$(prop keystore.properties storePassword)"
  key_alias="$(prop keystore.properties keyAlias)"
  [ -n "$store_file" ] && [ -n "$store_password" ] && [ -n "$key_alias" ] || fail 'keystore.properties is incomplete'
  case "$store_file" in /*) ;; *) store_file="$root/$store_file" ;; esac
  [ -f "$store_file" ] || fail 'keystore file not found'
  expected_cert="$(STORE_PASSWORD="$store_password" keytool -list -v -keystore "$store_file" -alias "$key_alias" -storepass:env STORE_PASSWORD 2> /dev/null \
    | sed -n 's/^[[:space:]]*SHA256:[[:space:]]*//p' | head -n 1 | tr -d ':' | tr 'A-F' 'a-f')" || true
  [ -n "$expected_cert" ] || fail 'cannot read keystore certificate'
fi

if previous_tag="$(git describe --tags --abbrev=0 --exclude "$version" 2>/dev/null)"; then
  range="$previous_tag..HEAD"
else
  previous_tag="root"
  range="HEAD"
fi
release_commits() {
  local subjects
  subjects="$(git log --format=%s "$range")" || fail 'cannot read commits since previous tag'
  printf '%s\n' "$subjects" | grep -Fxc "Release $version" || true
}

# Body of the CHANGELOG section whose heading starts with $1.
notes() { awk -v heading="$1" 'index($0, heading)==1 {found=1; next} found && /^## / {exit} found {print}' CHANGELOG.md; }

# rewrite FILE SED_ARGS...: sed result back into the same file.
rewrite() {
  local file="$1" out
  shift
  out="$(sed "$@" "$file")"
  printf '%s\n' "$out" > "$file"
}

version_name="$(sed -n 's/^ *versionName = "\([^"]*\)"$/\1/p' build.gradle.kts)"
IFS=. read -r major minor patch <<< "$version"
code="$((major * 10000 + minor * 100 + patch))"

# Every refusal comes before the first write.
bump() {
  local last_tag highest unreleased=0 ready=0 heading
  last_tag="$(git tag --list | { grep -Ex '[0-9]+\.[0-9]+\.[0-9]+' || true; } | sort -t. -k1,1n -k2,2n -k3,3n | tail -n 1)"
  if [ -n "$last_tag" ]; then
    highest="$(printf '%s\n%s\n' "$last_tag" "$version" | sort -t. -k1,1n -k2,2n -k3,3n | tail -n 1)"
    [ "$version" != "$last_tag" ] && [ "$highest" = "$version" ] || fail "$version is not greater than the last tag $last_tag"
  fi
  [ "$(release_commits)" = 0 ] || fail "a Release $version commit exists but versionName is $version_name"
  grep -Eq '^ *versionName = "[^"]*"$' build.gradle.kts && grep -Eq '^ *versionCode = [0-9]*$' build.gradle.kts || fail 'version fields missing in build.gradle.kts'
  page_shows "$(page_version)" || fail "$page has no version and APK link"
  grep -Fxq '## Unreleased' CHANGELOG.md && unreleased=1
  grep -Fq "## $version - " CHANGELOG.md && ready=1
  case "$unreleased$ready" in
    10) heading='## Unreleased' ;;
    01) heading="## $version - " ;;
    11) fail "CHANGELOG.md has both ## Unreleased and ## $version" ;;
    *) fail "CHANGELOG.md has no ## Unreleased and no ## $version section" ;;
  esac
  [ -n "$(notes "$heading")" ] || fail 'release notes are empty'

  rewrite build.gradle.kts -e "s/^\( *versionName = \)\"[^\"]*\"$/\1\"$version\"/" -e "s/^\( *versionCode = \)[0-9]*$/\1$code/"
  rewrite CHANGELOG.md "s/^## Unreleased$/## $version - $(date +%F)/"
  rewrite "$page" -e "s|releases/download/[0-9.]*/tushflix-[0-9.]*\.apk|$(apk_path "$version")|" -e "s|$(version_span '[0-9.]*')|$(version_span "$version")|"
  git add build.gradle.kts CHANGELOG.md "$page"
  git commit -q -m "Release $version"
  version_name="$version"
}

if [ "$mode" != --publish ] && [ "$version_name" != "$version" ]; then bump; fi

[ "$version_name" = "$version" ] || fail "versionName $version_name does not match $version"
version_code="$(sed -n 's/^ *versionCode = \([0-9]*\)$/\1/p' build.gradle.kts)"
[ "$version_code" = "$code" ] || fail "versionCode $version_code does not match $version"
grep -Fq "## $version - " CHANGELOG.md || fail 'changelog heading missing'
page_shows "$version" || fail "$page does not show $version"
[ "$(release_commits)" = 1 ] || fail "expected exactly one Release $version commit since $previous_tag"
head_sha="$(git rev-parse HEAD)"

missing_assets() {
  local names file
  names="$(gh release view "$version" --json assets --jq '.assets[].name')" || fail "cannot read release $version"
  for file in "${attachments[@]}"; do
    grep -Fxq "${file##*/}" <<< "$names" || printf '%s\n' "$file"
  done
}

# Every step skips itself when done, so a rerun finishes an interrupted publish.
publish() {
  local file local_tag remote_tag remote_head missing attempt deadline
  [ -d "$stage" ] || fail 'release stage is missing: run --prepare first'
  for file in "${attachments[@]}" "$stage/NOTES.md" "$stage/COMMIT"; do [ -s "$file" ] || fail "incomplete release stage: $file"; done
  [ "$(cat "$stage/COMMIT")" = "$head_sha" ] || fail "HEAD is not the commit of the stage: remove $stage and prepare again"
  (cd "$stage" && shasum -a 256 -c SHA256SUMS)

  local_tag="$(git rev-parse -q --verify "refs/tags/$version^{commit}" || true)"
  [ -z "$local_tag" ] || [ "$local_tag" = "$head_sha" ] || fail "tag $version already points elsewhere"
  remote_tag="$(git ls-remote origin "refs/tags/$version" "refs/tags/$version^{}" | tail -n 1 | cut -f1)" || fail 'cannot read origin'
  if [ -n "$remote_tag" ]; then
    [ -n "$local_tag" ] && { [ "$remote_tag" = "$head_sha" ] || [ "$remote_tag" = "$(git rev-parse "refs/tags/$version")" ]; } ||
      fail "tag $version on origin is not the local tag"
  fi

  remote_head="$(git ls-remote origin refs/heads/master | cut -f1)" || fail 'cannot read origin'
  [ "$remote_head" = "$head_sha" ] || git push origin master
  [ -n "$local_tag" ] || git tag -a "$version" -m "Tushflix $version"
  [ -n "$remote_tag" ] || git push origin "$version"

  if ! gh release view "$version" > /dev/null 2>&1; then
    gh release create "$version" --title "$version" --notes-file "$stage/NOTES.md" "${attachments[@]}"
  fi
  missing="$(missing_assets)"
  if [ -n "$missing" ]; then
    while IFS= read -r file; do gh release upload "$version" "$file"; done <<< "$missing"
  fi
  release_published "$version" || gh release edit "$version" --draft=false

  live_shows "$version" || bash "$root/scripts/site.sh"

  deadline=$((SECONDS + 60))
  attempt=1
  until live_shows "$version"; do
    [ "$attempt" -lt 13 ] && [ "$SECONDS" -lt "$deadline" ] || fail "$site_url does not show $version"
    attempt=$((attempt + 1))
    sleep 5
  done
  missing="$(missing_assets)"
  [ -z "$missing" ] || fail "release $version does not have the 3 files"
  printf 'published release %s\n' "$version"
}

if [ "$mode" = --publish ]; then
  publish
  exit 0
fi

mkdir -p "$stage"
done_ok=""
trap '[ -n "$done_ok" ] || rm -rf "$stage"' EXIT
"${BUILD_SLOT:-/Users/noma4i/.claude/bin/build-slot}" -- ./gradlew clean testDebugUnitTest assembleRelease assembleDebug

# R8 must keep the constructor that WorkManager calls by reflection (proguard-rules.pro).
usage_report=build/outputs/mapping/release/usage.txt
[ -f "$usage_report" ] || fail "$usage_report is missing"
awk '/^[^ ]/ {inside = $0 == "androidx.work.OverwritingInputMerger:"} inside && /public void <init>\(\)/ {found = 1} END {exit found}' "$usage_report" \
  || fail 'R8 removed the constructor of androidx.work.OverwritingInputMerger'
cp build/outputs/apk/release/tushflix-release.apk "$release_apk"
cp build/outputs/apk/debug/tushflix-debug.apk "$debug_apk"

apksigner="$(ls -d "${ANDROID_HOME:-$HOME/Library/Android/sdk}"/build-tools/*/apksigner 2> /dev/null | LC_ALL=C sort -V | tail -n 1)"
[ -x "$apksigner" ] || fail 'apksigner not found'
actual_cert="$("$apksigner" verify --print-certs "$release_apk" | sed -n 's/^.*[Ss]igner.*certificate SHA-256 digest: //p' | head -n 1)"
[ "$actual_cert" = "$expected_cert" ] || fail 'release APK is not signed with the keystore certificate'
printf 'release APK signature checked\n'

(cd "$stage" && shasum -a 256 "tushflix-$version.apk" "tushflix-$version-debug.apk" > SHA256SUMS)
notes "## $version - " > "$stage/NOTES.md"
[ -s "$stage/NOTES.md" ] || fail 'release notes are empty'
printf '%s\n' "$head_sha" > "$stage/COMMIT"
done_ok=1
printf 'Prepared release artifacts: %s\n' "$stage"
