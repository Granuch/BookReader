#!/usr/bin/env bash
# Prints what CHANGELOG.md says about a version. A beta has no section of its own and shows what is
# waiting under "Unreleased". Below it comes how to install the APK. Fails when there is nothing to say.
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

cat <<EOF

---

### Install or update
Download \`tomesmith-$version.apk\` below on the phone and open it. Android 13 or later is needed. An update keeps your books, statistics and settings.

<details><summary>Make sure that the file is genuine</summary>

It was built on GitHub from the code of this version:

\`\`\`sh
gh attestation verify tomesmith-$version.apk --repo Granuch/Tomesmith
\`\`\`

The \`.sha256\` file has its checksum. The SHA-256 of the signing certificate begins with \`032b8c29\`.

</details>
EOF
