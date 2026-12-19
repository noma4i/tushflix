#!/usr/bin/env bash
# Render .github/release-template.md. Usage: render-release.sh VERSION DATE NOTES_FILE SHA256_TEXT
set -euo pipefail

if [ "$#" -ne 4 ]; then
  echo "usage: $0 VERSION DATE NOTES_FILE SHA256_TEXT" >&2
  exit 2
fi

version=$1
date=$2
notes_file=$3
sha=$4
template="$(dirname "$0")/../release-template.md"

[ -f "$notes_file" ] || { echo "missing notes file: $notes_file" >&2; exit 1; }
notes=$(cat "$notes_file")

body=$(cat "$template")
body=${body//\{\{VERSION\}\}/$version}
body=${body//\{\{DATE\}\}/$date}
body=${body//\{\{NOTES\}\}/$notes}
body=${body//\{\{SHA256\}\}/$sha}
printf '%s\n' "$body"
