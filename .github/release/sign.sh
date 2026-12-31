#!/usr/bin/env bash
# Signs a checked build with Emilio's permanent key. Only .github/workflows/release.yml runs this.
#   SEMA_SIGNING_KEY=… sign.sh <unsigned.apk> <signed.apk>
# The secret is one line: the key's password, a colon, and the key file in base64. Nothing here prints it.
set -euo pipefail
in=$1; out=$2; here=$(cd "$(dirname "$0")" && pwd)
[ -n "${SEMA_SIGNING_KEY:-}" ] || { echo "The secret SEMA_SIGNING_KEY is missing. Nothing was signed."; exit 3; }
secret=$(printf %s "$SEMA_SIGNING_KEY" | tr -d '[:space:]'); unset SEMA_SIGNING_KEY
case $secret in *:*) ;; *) echo "The secret SEMA_SIGNING_KEY is not whole: it has to be copied from its first to its last letter."; exit 3 ;; esac
[ -z "${GITHUB_ACTIONS:-}" ] || { echo "::add-mask::${secret%%:*}"; echo "::add-mask::${secret#*:}"; }
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT; umask 077
printf %s "${secret%%:*}" > "$tmp/p"; printf %s "${secret#*:}" | base64 -d > "$tmp/k.p12" 2>/dev/null || { echo "The secret SEMA_SIGNING_KEY is not whole: it has to be copied from its first to its last letter."; exit 3; }
tools=$(ls -d "${ANDROID_HOME:-/none}"/build-tools/* 2>/dev/null | sort -V | tail -1 || true); PATH="${tools:+$tools:}$PATH"
zipalign -f -p 4 "$in" "$tmp/a.apk"
apksigner sign --ks "$tmp/k.p12" --ks-type PKCS12 --ks-key-alias sema-chorus --ks-pass "file:$tmp/p" --min-sdk-version 33 \
  --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true --v4-signing-enabled false --out "$tmp/b.apk" "$tmp/a.apk" > /dev/null 2>&1 || { echo "The key could not be opened. The secret SEMA_SIGNING_KEY is probably not whole."; exit 3; }
got=$(apksigner verify --min-sdk-version 33 --print-certs "$tmp/b.apk" 2>/dev/null | sed -n 's/^Signer #1 certificate SHA-256 digest: //p')
[ "$got" = "$(tr -d '[:space:]' < "$here/certificate-sha256.txt")" ] || { echo "Signed with another key ($got). This file would not install over Emilio's app, so it stops here."; exit 4; }
cp "$tmp/b.apk" "$out"; echo "signed: $(basename "$out"), $(stat -c %s "$out") bytes, certificate $got"
