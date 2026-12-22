#!/usr/bin/env bash
# Signs an APK and makes sure that it carries the expected certificate. The key comes in environment
# variables: KEYSTORE_BASE64, KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD. CERTIFICATE is the SHA-256
# of the certificate. CI runs this script with a throwaway key, so that a release is not its first try.
set -euo pipefail
umask 077

unsigned="${1:?Usage: sign.sh <unsigned apk> <signed apk>}"
signed="${2:?Usage: sign.sh <unsigned apk> <signed apk>}"

# One fixed version: newer ones print the certificate in another form.
tools="$ANDROID_HOME/build-tools/36.0.0"
key="$(mktemp)"
trap 'rm -f "$key"' EXIT
printf '%s' "$KEYSTORE_BASE64" | base64 --decode > "$key"

"$tools/apksigner" sign --ks "$key" --ks-key-alias "$KEY_ALIAS" \
  --ks-pass env:KEYSTORE_PASSWORD --key-pass env:KEY_PASSWORD \
  --alignment-preserved true --v4-signing-enabled false --out "$signed" "$unsigned"
"$tools/zipalign" -c -P 16 4 "$signed"

report="$("$tools/apksigner" verify --print-certs "$signed" | tr -d '\r')"
found="$(sed -nE 's/.*certificate SHA-256 digest: ([0-9a-f]{64})$/\1/p' <<< "$report" | sort -u)"
if [ "$found" != "$CERTIFICATE" ]; then
  rm -f "$signed"
  echo "Expected the certificate $CERTIFICATE, but the APK says:" >&2
  echo "$report" >&2
  exit 1
fi
echo "Signed with the certificate $found"
