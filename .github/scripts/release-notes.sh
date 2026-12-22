#!/usr/bin/env bash
# Prints what CHANGELOG.md says about a version. A beta has no section of its own and shows what is
# waiting under "Unreleased". Fails when there is nothing to say.
set -euo pipefail

version="${1:?Usage: release-notes.sh <version>}"
section="$version"
case "$version" in *-beta.*) section="Unreleased" ;; esac

notes="$(awk -v heading="## [$section]" '
  index($0, "## [") == 1 { inside = index($0, heading) == 1; next }
  inside { print }
' "$(dirname "$0")/../../CHANGELOG.md")"

if [ -z "${notes//[[:space:]]/}" ]; then
  echo "CHANGELOG.md has nothing under \"$section\"" >&2
  exit 1
fi
printf '%s\n' "$notes" | sed '/./,$!d'
