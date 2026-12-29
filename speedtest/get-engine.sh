#!/usr/bin/env bash
# Puts llama.cpp's own Snapdragon build into the app, and checks that nothing it needs is missing.
#   LLAMA=b13729 ./get-engine.sh
set -euo pipefail
cd "$(dirname "$0")"
libs=app/src/main/jniLibs/arm64-v8a
tmp=$(mktemp -d)
gh release download "$LLAMA" -R ggml-org/llama.cpp -p "llama-$LLAMA-bin-android-arm64-snapdragon.tar.gz" -D "$tmp"
tar xzf "$tmp"/*.tar.gz -C "$tmp"
rm -rf "$libs"; mkdir -p "$libs" app/src/main/assets
find "$tmp" -name '*.so' -type f -exec cp {} "$libs/" \;
# Tools this app doesn't use.
rm -f "$libs"/libllama-{cli,perplexity,quantize,imatrix,tts,cvector-generator,export-lora,fit-params,gguf-split,results}-impl.so
cp "$(find "$tmp" -name LICENSE | head -1)" app/src/main/assets/LICENSE-llama.cpp.txt
mkdir "$tmp/repair"
bash repair-engine.sh "$LLAMA" "$tmp/repair" "$libs"
ls -la "$libs"

for want in libllama-bench-impl.so libllama-batched-bench-impl.so libllama-completion-impl.so libllama-server-impl.so libggml-hexagon.so libggml-htp-v81.so; do
  test -f "$libs/$want" || { echo "missing $want"; exit 1; }
done
for pair in "libllama-bench-impl.so _Z11llama_benchiPPc" "libllama-batched-bench-impl.so _Z19llama_batched_benchiPPc" "libllama-completion-impl.so _Z16llama_completioniPPc" "libllama-server-impl.so _Z12llama_serveriPPc"; do
  set -- $pair
  readelf --dyn-syms -W "$libs/$1" | grep -q " $2$" || { echo "$2 is not in $1"; exit 1; }
done
# Every library must be in the app or part of Android. The chip's own files (htp) run on the chip.
system=" libc.so libm.so libdl.so liblog.so libandroid.so libz.so libOpenCL.so libcdsprpc.so "
bad=0
for f in "$libs"/*.so; do
  case "$f" in *-htp-*) continue;; esac
  for need in $(readelf -d "$f" | sed -n 's/.*(NEEDED).*\[\(.*\)\]/\1/p'); do
    if [[ "$system" != *" $need "* && ! -f "$libs/$need" ]]; then echo "$(basename "$f") needs $need, which is missing"; bad=1; fi
  done
done
exit $bad
