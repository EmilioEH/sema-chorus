#!/usr/bin/env bash
# Downloads one model of models.json or models-other-files.json, and checks it against the size and checksum that Hugging Face lists.
set -euo pipefail
here="$(dirname "$0")"
read -r repo file bytes < <(python3 -c 'import json,sys; m={**json.load(open(sys.argv[1]+"/models.json")), **json.load(open(sys.argv[1]+"/models-other-files.json"))}[sys.argv[2]]; print(m["repo"],m["file"],m["bytes"])' "$here" "$1")
url="https://huggingface.co/$repo/resolve/main/$file"
sum="$(curl -fsSI "$url" | tr -d '\r' | grep -i '^x-linked-etag:' | cut -d'"' -f2)"
curl -fsSL --retry 5 --retry-all-errors -o "$2" "$url"
test "$(stat -c %s "$2")" = "$bytes"
echo "$sum  $2" | sha256sum -c
echo "SHA256 $1 $sum"
