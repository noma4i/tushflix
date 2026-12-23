#!/usr/bin/env bash
# Release and site scripts against stubs: no real gradle, GitHub, 1Password, Cloudflare or remote.
set -euo pipefail

source_root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd -P)"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

export GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_NOSYSTEM=1
export GIT_AUTHOR_NAME=test GIT_AUTHOR_EMAIL=test@example.invalid GIT_COMMITTER_NAME=test GIT_COMMITTER_EMAIL=test@example.invalid
export STATE="$tmp/state" BIN="$tmp/bin" ANDROID_HOME="$tmp/sdk" BUILD_SLOT="$tmp/bin/build-slot"
export PATH="$BIN:$PATH"
secret_key=stub-key-0f9a secret_email=user@example.com

passed=0
ok() { passed=$((passed + 1)); printf 'ok %s\n' "$1"; }
die() { printf 'FAIL %s\n' "$1" >&2; [ ! -f "$tmp/out" ] || cat "$tmp/out" >&2; exit 1; }

stub() { cat > "$1"; chmod +x "$1"; }

mkdir -p "$BIN" "$ANDROID_HOME/build-tools/36.0.0"
stub "$BIN/build-slot" <<'EOF'
#!/usr/bin/env bash
shift
exec "$@"
EOF
stub "$BIN/keytool" <<'EOF'
#!/usr/bin/env bash
echo '	 SHA256: AB:CD'
EOF
stub "$ANDROID_HOME/build-tools/36.0.0/apksigner" <<'EOF'
#!/usr/bin/env bash
echo 'Signer #1 certificate SHA-256 digest: abcd'
EOF
stub "$BIN/gh" <<'EOF'
#!/usr/bin/env bash
dir="$STATE/release-$3"
case "$2" in
  view)
    [ -d "$dir" ] || exit 1
    case "$*" in
      *isDraft*) cat "$dir/draft" ;;
      *assets*) cat "$dir/assets" ;;
    esac ;;
  create)
    echo "gh create $3" >> "$STATE/log"
    mkdir "$dir"
    echo false > "$dir/draft"
    for arg in "${@:8}"; do basename "$arg"; done > "$dir/assets" ;;
  upload) echo "gh upload $(basename "$4")" >> "$STATE/log"; basename "$4" >> "$dir/assets" ;;
  edit) echo false > "$dir/draft" ;;
esac
EOF
stub "$BIN/op" <<EOF
#!/usr/bin/env bash
echo '{"fields":[{"id":"credential","value":"$secret_key"},{"id":"notesPlain","value":"'"\${OP_NOTES-login: $secret_email, note}"'"}]}'
EOF
stub "$BIN/npm" <<'EOF'
#!/usr/bin/env bash
echo 'npm ci' >> "$STATE/log"
mkdir -p "$3/node_modules"
EOF
stub "$BIN/npx" <<'EOF'
#!/usr/bin/env bash
echo "wrangler $3 metrics=$WRANGLER_SEND_METRICS account=$CLOUDFLARE_ACCOUNT_ID" >> "$STATE/log"
echo "auth $CLOUDFLARE_EMAIL $CLOUDFLARE_API_KEY" >&2
printf '%s' "$CLOUDFLARE_EMAIL" > "$STATE/email"
printf 'key %s' "$CLOUDFLARE_API_KEY"
[ ! -e "$STATE/deploy-fails" ] || exit 1
cp public/index.html "$STATE/live.html"
EOF
stub "$BIN/curl" <<'EOF'
#!/usr/bin/env bash
case "$*" in
  *api.indexnow.org*)
    echo indexnow >> "$STATE/log"
    while [ "$#" -gt 1 ]; do
      [ "$1" != --data ] || printf '%s' "$2" > "$STATE/indexnow.json"
      shift
    done
    [ ! -e "$STATE/indexnow-refused" ] || exit 22 ;;
  *) cat "$STATE/live.html" 2> /dev/null ;;
esac
EOF
stub "$BIN/sleep" <<'EOF'
#!/usr/bin/env bash
EOF

# new_repo: fresh repository at version 1.1.1 (tagged) with one unreleased change and a bare origin.
new_repo() {
  repo="$tmp/$1/repo" origin="$tmp/$1/origin.git"
  rm -rf "$STATE"
  mkdir -p "$repo/scripts" "$repo/remote/public" "$STATE"
  cp "$source_root"/scripts/{lib,release,site}.sh "$repo/scripts/"
  cp "$source_root/.gitignore" "$source_root/Makefile" "$repo/"
  cp "$source_root/remote/.gitignore" "$repo/remote/"
  sed -e 's|releases/download/[0-9.]*/tushflix-[0-9.]*\.apk|releases/download/1.1.1/tushflix-1.1.1.apk|' \
    -e 's|<span class="version">[0-9.]*</span>|<span class="version">1.1.1</span>|' \
    "$source_root/remote/public/index.html" > "$repo/remote/public/index.html"
  cp "$source_root"/remote/public/{sitemap.xml,????????????????????????????????.txt} "$repo/remote/public/"
  printf '        versionCode = 10101\n        versionName = "1.1.1"\n' > "$repo/build.gradle.kts"
  printf '# Changelog\n\n## Unreleased\n\n- New thing.\n\n## 1.1.1 - 2026-01-01\n\n- Old thing.\n' > "$repo/CHANGELOG.md"
  stub "$repo/gradlew" <<'EOF'
#!/usr/bin/env bash
echo gradlew >> "$STATE/log"
[ ! -e "$STATE/build-fails" ] || exit 1
mkdir -p build/outputs/apk/release build/outputs/apk/debug
echo release > build/outputs/apk/release/tushflix-release.apk
echo debug > build/outputs/apk/debug/tushflix-debug.apk
mkdir -p build/outputs/mapping/release
printf 'androidx.work.ArrayCreatingInputMerger:\n    public void <init>()\n' > build/outputs/mapping/release/usage.txt
[ ! -e "$STATE/merger-removed" ] || printf 'androidx.work.OverwritingInputMerger:\n    public void <init>()\n' >> build/outputs/mapping/release/usage.txt
EOF
  git init -q -b master "$repo"
  git -C "$repo" add -A
  git -C "$repo" commit -q -m 'Release 1.1.1'
  git -C "$repo" tag -a 1.1.1 -m 'Tushflix 1.1.1'
  git init -q --bare -b master "$origin"
  git -C "$repo" remote add origin "$origin"
  git -C "$repo" push -q origin master 1.1.1
  stub "$origin/hooks/post-receive" <<'EOF'
#!/usr/bin/env bash
while read -r _ _ ref; do echo "push $ref" >> "$STATE/log"; done
EOF
  printf 'storeFile=test.keystore\nstorePassword=x\nkeyAlias=a\n' > "$repo/keystore.properties"
  : > "$repo/test.keystore"
  printf 'OP_ACCOUNT=acc\nOP_ITEM=item\nCLOUDFLARE_ACCOUNT_ID=cf-id\n' > "$repo/deploy.properties"
  : > "$STATE/log"
}

run() { bash "$repo/scripts/$1.sh" "${@:2}" > "$tmp/out" 2>&1; }
commits() { git -C "$repo" rev-list --count HEAD; }
logged() { grep -Fc "$1" "$STATE/log" || true; }
says() { grep -Fq "$1" "$tmp/out"; }
refused() { # NAME MESSAGE VERSION: prepare fails and writes nothing.
  local before
  before="$(git -C "$repo" rev-parse HEAD) $(git -C "$repo" status --porcelain)"
  ! run release "$3" --prepare || die "$1: accepted"
  says "$2" || die "$1: wrong message"
  [ "$(git -C "$repo" rev-parse HEAD) $(git -C "$repo" status --porcelain)" = "$before" ] || die "$1: wrote"
  [ "$(logged gradlew)" = 0 ] && [ ! -e "$repo/target" ] || die "$1: built"
  ok "$1"
}

new_repo bump
run release 1.2.0 --prepare || die 'bump: prepare failed'
[ "$(commits)" = 2 ] && [ "$(git -C "$repo" log -1 --format=%s)" = 'Release 1.2.0' ] || die 'bump: not one commit'
[ "$(git -C "$repo" diff --name-only HEAD~1 | tr '\n' ' ')" = 'CHANGELOG.md build.gradle.kts remote/public/index.html ' ] || die 'bump: files'
grep -Fq 'versionName = "1.2.0"' "$repo/build.gradle.kts" && grep -Fq 'versionCode = 10200' "$repo/build.gradle.kts" || die 'bump: gradle'
grep -Fxq "## 1.2.0 - $(date +%F)" "$repo/CHANGELOG.md" && ! grep -Fq Unreleased "$repo/CHANGELOG.md" || die 'bump: changelog'
grep -Fq 'releases/download/1.2.0/tushflix-1.2.0.apk' "$repo/remote/public/index.html" || die 'bump: link'
grep -Fq '<span class="version">1.2.0</span>' "$repo/remote/public/index.html" || die 'bump: text'
! grep -Eq 'tushflix-1\.1\.1|>1\.1\.1<|download/1\.1\.1' "$repo/remote/public/index.html" || die 'bump: old version left on the page'
[ "$(cat "$repo/target/release-1.2.0/COMMIT")" = "$(git -C "$repo" rev-parse HEAD)" ] || die 'bump: stage sha'
grep -Fq 'New thing.' "$repo/target/release-1.2.0/NOTES.md" || die 'bump: notes'
ok 'bump: files and one commit'

new_repo no-unreleased
printf '# Changelog\n\n## 1.1.1 - 2026-01-01\n\n- Old thing.\n' > "$repo/CHANGELOG.md"
git -C "$repo" commit -q -am 'Drop unreleased'
refused 'missing Unreleased' 'no ## Unreleased' 1.2.0

new_repo lower
refused 'lower version' 'not greater than the last tag' 1.1.0

new_repo dirty
echo x >> "$repo/CHANGELOG.md"
refused 'dirty tree' 'not clean' 1.2.0

new_repo merger
: > "$STATE/merger-removed"
! run release 1.2.0 --prepare || die 'removed merger constructor: accepted'
says 'R8 removed the constructor' && [ ! -e "$repo/target/release-1.2.0" ] || die 'removed merger constructor: state'
ok 'removed InputMerger constructor refused'

new_repo rebuild
: > "$STATE/build-fails"
! run release 1.2.0 --prepare || die 'failed build: accepted'
[ ! -e "$repo/target/release-1.2.0" ] && [ "$(commits)" = 2 ] || die 'failed build: state'
unlink "$STATE/build-fails"
run release 1.2.0 --prepare || die 'rerun after failed build'
[ "$(commits)" = 2 ] || die 'rerun made a second commit'
ok 'failed build then rerun uses the commit'

new_repo moved
run release 1.2.0 --prepare || die 'moved: prepare'
git -C "$repo" commit -q --allow-empty -m 'Later work'
: > "$STATE/log"
! run release 1.2.0 --publish || die 'moved HEAD: published'
says 'HEAD is not the commit of the stage' && [ ! -s "$STATE/log" ] || die 'moved HEAD: wrote'
ok 'publish with moved HEAD refused'

new_repo publish
run release 1.2.0 --prepare || die 'publish: prepare'
: > "$STATE/log"
: > "$STATE/deploy-fails"
! run release 1.2.0 --publish || die 'failed deploy: accepted'
says 'deploy failed' || die 'failed deploy: message'
! says "$secret_key" && ! says "$secret_email" || die 'secrets in the output of a failed deploy'
[ "$(cat "$STATE/log")" = "push refs/heads/master
push refs/tags/1.2.0
gh create 1.2.0
npm ci
wrangler deploy metrics=false account=cf-id" ] || die "publish order: $(cat "$STATE/log")"
ok 'publish order'
unlink "$STATE/deploy-fails"
run release 1.2.0 --publish || die 'publish rerun'
[ "$(logged 'push refs/tags')" = 1 ] && [ "$(logged 'push refs/heads')" = 1 ] && [ "$(logged 'gh create')" = 1 ] || die 'rerun repeated a step'
[ "$(logged 'wrangler deploy')" = 2 ] && says 'published release 1.2.0' || die 'rerun did not deploy'
ok 'publish rerun after a failed deploy does not tag twice'
[ "$(cat "$STATE/email")" = "$secret_email" ] || die "wrangler got CLOUDFLARE_EMAIL: $(cat "$STATE/email")"
ok 'wrangler gets only the address from the notes field'
! says "$secret_key" && ! says "$secret_email" && says 'auth *** ***' || die 'secrets not masked'
! grep -rFq -e "$secret_key" -e "$secret_email" "$repo" || die 'secrets written to a file'
ok 'key and e-mail absent from the output'

sed -i.bak '/SHA256SUMS/d' "$STATE/release-1.2.0/assets"
: > "$STATE/log"
run release 1.2.0 --publish || die 'finish assets'
[ "$(cat "$STATE/log")" = 'gh upload SHA256SUMS' ] || die "finish assets: $(cat "$STATE/log")"
ok 'publish rerun uploads only a missing file and skips the live site'

: > "$STATE/log"
! OP_NOTES='no address here' run site || die 'site: notes without e-mail accepted'
says 'no credential or e-mail' && [ ! -s "$STATE/log" ] || die 'site: notes without e-mail'
ok 'site refuses notes without an e-mail'

echo x >> "$repo/remote/public/index.html"
! run site || die 'site: dirty remote accepted'
says 'remote/ is not clean' && [ ! -s "$STATE/log" ] || die 'site: dirty remote'
git -C "$repo" checkout -q remote
echo true > "$STATE/release-1.2.0/draft"
! run site || die 'site: draft release accepted'
says 'no published GitHub release' && [ ! -s "$STATE/log" ] || die 'site: draft release'
ok 'site refuses a dirty remote/ and an unpublished version'

echo false > "$STATE/release-1.2.0/draft"
: > "$STATE/log"
run site || die 'site: deploy'
[ "$(logged indexnow)" = 1 ] || die 'indexnow: not posted once'
jq -e --rawfile sitemap "$repo/remote/public/sitemap.xml" '
  .host == "tushflix.noma4i.com" and (.key | test("^[0-9a-f]{32}$"))
  and (.urlList | length) == 6 and all(.urlList[]; . as $url | $sitemap | contains("<loc>" + $url + "</loc>"))' \
  "$STATE/indexnow.json" > /dev/null || die "indexnow body: $(cat "$STATE/indexnow.json")"
[ "$(cat "$repo/remote/public/$(jq -r .key "$STATE/indexnow.json").txt")" = "$(jq -r .key "$STATE/indexnow.json")" ] || die 'indexnow: key file'
ok 'a good deploy posts the addresses once'

: > "$STATE/log"
: > "$STATE/deploy-fails"
! run site || die 'site: failed deploy accepted'
[ "$(logged indexnow)" = 0 ] || die 'indexnow: posted after a failed deploy'
unlink "$STATE/deploy-fails"
ok 'a failed deploy posts nothing'

: > "$STATE/log"
: > "$STATE/indexnow-refused"
run site || die 'indexnow: a refused post failed the deploy'
[ "$(logged indexnow)" = 1 ] && says 'IndexNow did not accept' || die 'indexnow: refusal not reported'
ok 'a refused post leaves exit code 0'

printf 'passed %s\n' "$passed"
