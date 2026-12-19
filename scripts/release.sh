#!/usr/bin/env bash
set -euo pipefail

root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd -P)"
cd "$root"
fail() { printf 'release: %s\n' "$*" >&2; exit 1; }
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
version_name="$(sed -n 's/^ *versionName = "\([^"]*\)"$/\1/p' build.gradle.kts)"
[ "$version_name" = "$version" ] || fail "versionName $version_name does not match $version"
IFS=. read -r major minor patch <<< "$version"
version_code="$(sed -n 's/^ *versionCode = \([0-9]*\)$/\1/p' build.gradle.kts)"
[ "$version_code" = "$((major * 10000 + minor * 100 + patch))" ] || fail "versionCode $version_code does not match $version"
grep -Fq "## $version - " CHANGELOG.md || fail 'changelog heading missing'
if previous_tag="$(git describe --tags --abbrev=0 --exclude "$version" 2>/dev/null)"; then
  range="$previous_tag..HEAD"
else
  previous_tag="root"
  range="HEAD"
fi
subjects="$(git log --format=%s "$range")" || fail 'cannot read commits since previous tag'
[ "$(printf '%s\n' "$subjects" | grep -Fxc "Release $version" || true)" = 1 ] || fail "expected exactly one Release $version commit since $previous_tag"

stage="$root/target/release-$version"
release_apk="$stage/tushflix-$version.apk"
debug_apk="$stage/tushflix-$version-debug.apk"
attachments=("$release_apk" "$debug_apk" "$stage/SHA256SUMS")

if [ "$mode" != --publish ]; then
  [ ! -e "$stage" ] || fail "release stage already exists: $stage"
  [ -f keystore.properties ] || fail 'keystore.properties is missing'
  keystore_prop() { sed -n "s/^$1=//p" keystore.properties | head -n 1; }
  store_file="$(keystore_prop storeFile)"
  store_password="$(keystore_prop storePassword)"
  key_alias="$(keystore_prop keyAlias)"
  [ -n "$store_file" ] && [ -n "$store_password" ] && [ -n "$key_alias" ] || fail 'keystore.properties is incomplete'
  case "$store_file" in /*) ;; *) store_file="$root/$store_file" ;; esac
  [ -f "$store_file" ] || fail 'keystore file not found'
  expected_cert="$(STORE_PASSWORD="$store_password" keytool -list -v -keystore "$store_file" -alias "$key_alias" -storepass:env STORE_PASSWORD 2> /dev/null \
    | sed -n 's/^[[:space:]]*SHA256:[[:space:]]*//p' | head -n 1 | tr -d ':' | tr 'A-F' 'a-f')" || true
  [ -n "$expected_cert" ] || fail 'cannot read keystore certificate'
fi

if [ "$mode" = --publish ]; then
  [ -d "$stage" ] || fail 'release stage is missing: run --prepare first'
  for file in "${attachments[@]}" "$stage/NOTES.md"; do [ -s "$file" ] || fail "incomplete release stage: $file"; done
  (cd "$stage" && shasum -a 256 -c SHA256SUMS)
  git tag -a "$version" -m "Tushflix $version" 2>/dev/null || {
    [ "$(git rev-parse "$version^{commit}")" = "$(git rev-parse HEAD)" ] || fail "tag $version already points elsewhere"
  }
  git push origin "$version"
  if ! gh release view "$version" > /dev/null 2>&1; then
    gh release create "$version" --title "$version" --notes-file "$stage/NOTES.md" "${attachments[@]}"
  fi
  printf 'published release %s\n' "$version"
  exit 0
fi

mkdir -p "$stage"
done_ok=""
trap '[ -n "$done_ok" ] || rm -rf "$stage"' EXIT
/Users/noma4i/.claude/bin/build-slot -- ./gradlew clean testDebugUnitTest assembleRelease assembleDebug
cp build/outputs/apk/release/tushflix-release.apk "$release_apk"
cp build/outputs/apk/debug/tushflix-debug.apk "$debug_apk"

apksigner="$(ls -d "${ANDROID_HOME:-$HOME/Library/Android/sdk}"/build-tools/*/apksigner 2> /dev/null | LC_ALL=C sort -V | tail -n 1)"
[ -x "$apksigner" ] || fail 'apksigner not found'
actual_cert="$("$apksigner" verify --print-certs "$release_apk" | sed -n 's/^.*[Ss]igner[^:]* certificate SHA-256 digest: //p' | head -n 1)"
[ "$actual_cert" = "$expected_cert" ] || fail 'release APK is not signed with the keystore certificate'
printf 'release APK signature checked\n'

(cd "$stage" && shasum -a 256 "tushflix-$version.apk" "tushflix-$version-debug.apk" > SHA256SUMS)
awk -v heading="## $version - " 'index($0, heading)==1 {found=1; next} found && /^## / {exit} found {print}' CHANGELOG.md > "$stage/NOTES.md"
[ -s "$stage/NOTES.md" ] || fail 'release notes are empty'
done_ok=1
printf 'Prepared release artifacts: %s\n' "$stage"
