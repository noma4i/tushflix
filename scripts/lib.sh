#!/usr/bin/env bash
# Shared by release.sh and site.sh; the caller sets $root and works from it.

page=remote/public/index.html
site_url=https://tushflix.noma4i.com/

fail() { printf '%s: %s\n' "$(basename "$0" .sh)" "$*" >&2; exit 1; }

# prop FILE KEY: value of KEY=value in a properties file.
prop() { sed -n "s/^$2=//p" "$1" | head -n 1; }

version_span() { printf '<span class="version">%s</span>' "$1"; }
apk_path() { printf 'releases/download/%s/tushflix-%s.apk' "$1" "$1"; }

page_version() { sed -n 's/^.*<span class="version">\([0-9.]*\)<\/span>.*$/\1/p' "$page"; }

page_shows() { grep -Fq "$(version_span "$1")" "$page" && grep -Fq "$(apk_path "$1")" "$page"; }

# True when the GitHub release exists and is not a draft.
release_published() { [ "$(gh release view "$1" --json isDraft --jq .isDraft 2> /dev/null)" = false ]; }

live_shows() {
  local body
  body="$(curl -fsS --max-time 5 "$site_url" 2> /dev/null)" && [[ "$body" == *"$(version_span "$1")"* ]]
}
