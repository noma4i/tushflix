#!/usr/bin/env bash
# Deploys remote/ (promo page, phone remote, Worker) to Cloudflare.
set +x
set -euo pipefail

root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd -P)"
cd "$root"
# shellcheck source=scripts/lib.sh
. "$root/scripts/lib.sh"
[ "$#" -eq 0 ] || fail 'usage: site.sh'

[ -z "$(git status --porcelain -- remote)" ] || fail 'remote/ is not clean'
version="$(page_version)"
[[ "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] && page_shows "$version" || fail "$page has no version and APK link"
release_published "$version" || fail "no published GitHub release $version"

[ -f deploy.properties ] || fail 'deploy.properties is missing (see deploy.properties.example)'
op_account="$(prop deploy.properties OP_ACCOUNT)"
op_item="$(prop deploy.properties OP_ITEM)"
account_id="$(prop deploy.properties CLOUDFLARE_ACCOUNT_ID)"
[ -n "$op_account" ] && [ -n "$op_item" ] && [ -n "$account_id" ] || fail 'deploy.properties is incomplete'

[ -d remote/node_modules ] || npm ci --prefix remote

item="$(op item get "$op_item" --account "$op_account" --format json)" || fail 'cannot read the 1Password item'
# printf is a builtin and the pipe is in memory: the values never reach a file or an argument list.
field() { printf '%s' "$item" | jq -r --arg id "$1" '.fields[] | select(.id == $id) | .value // empty'; }
api_key="$(field credential)"
notes="$(field notesPlain)"
# The field holds other text around the e-mail: take the first address.
email_pattern='[A-Za-z0-9._+-]+@[A-Za-z0-9.-]+[A-Za-z0-9]'
email=""
[[ "$notes" =~ $email_pattern ]] && email="${BASH_REMATCH[0]}"
[ -n "$api_key" ] && [ -n "$email" ] || fail '1Password item has no credential or e-mail'

mask() {
  local line
  while IFS= read -r line || [ -n "$line" ]; do
    line="${line//"$api_key"/***}"
    printf '%s\n' "${line//"$email"/***}"
  done
}

(
  cd remote
  CLOUDFLARE_API_KEY="$api_key" CLOUDFLARE_EMAIL="$email" CLOUDFLARE_ACCOUNT_ID="$account_id" \
    WRANGLER_SEND_METRICS=false npx --no-install wrangler deploy 2>&1
) | mask || fail 'deploy failed'
printf 'site deployed with version %s\n' "$version"

# IndexNow tells the search engines which pages to read again. The key file is named by the key.
indexnow() {
  local key body
  key="$(basename remote/public/????????????????????????????????.txt .txt)"
  body="$(sed -n 's|.*<loc>\(.*\)</loc>.*|\1|p' remote/public/sitemap.xml |
    jq -cRn --arg key "$key" '[inputs] as $urls | {host: ($urls[0] | split("/")[2]), key: $key, urlList: $urls}')" &&
    curl -fsS --max-time 10 -H 'Content-Type: application/json; charset=utf-8' \
      --data "$body" https://api.indexnow.org/indexnow > /dev/null 2>&1
}
indexnow || printf 'site: IndexNow did not accept the addresses\n'
