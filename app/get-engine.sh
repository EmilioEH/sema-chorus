#!/usr/bin/env bash
# Gets llama.cpp, the engine that runs the talking model: its headers, and its libraries for one place.
#   ./get-engine.sh phone      the official Snapdragon build, for the Fold: the same one the speed tests ran, AI chip included
#   ./get-engine.sh computer   the official Linux build, for talking to the real model in a test
#   ./get-engine.sh emulator   built here, because there is no official Android build for an emulator's processor
set -euo pipefail
cd "$(dirname "$0")"
version=b13729 # the version the Fold 8 speed tests ran on
cpp=src/main/cpp/llama; mkdir -p $cpp
tmp=$(mktemp -d)
for h in include/llama.h ggml/include/{ggml,ggml-alloc,ggml-backend,ggml-cpu,ggml-opt,gguf}.h; do
  curl -fsSL --retry 5 --retry-all-errors -o "$cpp/$(basename $h)" "https://raw.githubusercontent.com/ggml-org/llama.cpp/$version/$h"
done
get() { curl -fsSL --retry 5 --retry-all-errors "https://github.com/ggml-org/llama.cpp/releases/download/$version/llama-$version-bin-$1.tar.gz" | tar xz -C "$tmp"; }
need="libllama.so libggml.so libggml-base.so"
case "$1" in
  phone)
    out=src/main/jniLibs/arm64-v8a; rm -rf src/main/jniLibs; mkdir -p $out
    get android-arm64-snapdragon
    # The engine names all of its parts, so the graphics chip's come along, though Sema doesn't use them.
    # The last three are the server, which answers the questions of the night shift (docs/one-change-on-the-fold.md).
    # htp-v81 is the half that runs on the Fold 8's AI chip.
    for f in $need libggml-{cpu,rpc,opencl,hexagon,htp-v81}.so libadreno-opencl-kernels.so libllama-server-impl.so libllama-common.so libmtmd.so; do cp "$(find "$tmp" -name $f)" $out/; done
    mkdir -p src/main/assets; cp "$(find "$tmp" -name LICENSE | head -1)" src/main/assets/LICENSE-llama.cpp.txt ;;
  computer)
    out=$cpp/computer; rm -rf $out; mkdir -p $out
    get ubuntu-x64; find "$tmp" -name 'lib*.so*' \( -name 'libllama.so*' -o -name 'libggml*' \) -exec cp -P {} $out/ \; ;;
  emulator)
    out=src/main/jniLibs/x86_64; rm -rf src/main/jniLibs; mkdir -p $out
    if [ ! -f engine-emulator/libllama.so ]; then
      git clone -q --depth 1 -b $version https://github.com/ggml-org/llama.cpp "$tmp/src"
      cmake -S "$tmp/src" -B "$tmp/build" -DCMAKE_TOOLCHAIN_FILE="${ANDROID_NDK_LATEST_HOME:-$ANDROID_NDK_HOME}/build/cmake/android.toolchain.cmake" \
        -DANDROID_ABI=x86_64 -DANDROID_PLATFORM=android-33 -DANDROID_STL=c++_static -DCMAKE_BUILD_TYPE=Release -DBUILD_SHARED_LIBS=ON \
        -DGGML_NATIVE=OFF -DGGML_BACKEND_DL=ON -DGGML_CPU_ALL_VARIANTS=ON -DGGML_OPENMP=OFF -DGGML_LLAMAFILE=OFF \
        -DLLAMA_BUILD_COMMON=ON -DLLAMA_BUILD_TESTS=OFF -DLLAMA_BUILD_EXAMPLES=OFF -DLLAMA_BUILD_TOOLS=ON -DLLAMA_BUILD_SERVER=ON -DLLAMA_BUILD_APP=OFF -DLLAMA_OPENSSL=OFF -DLLAMA_USE_PREBUILT_UI=OFF
      cmake --build "$tmp/build" -j"$(nproc)" --target llama-server
      mkdir -p engine-emulator; find "$tmp/build" -name 'lib*.so' -exec cp {} engine-emulator/ \;
    fi
    cp engine-emulator/*.so $out/ ;;
  *) echo "phone, computer or emulator?"; exit 1 ;;
esac
ls -la $out
# Nothing may be missing: every library must be here or be part of the phone. What runs on the AI chip is not checked.
if [ "$1" != computer ]; then
  for f in $out/*.so; do case "$f" in *-htp-*) continue ;; esac; for n in $(readelf -d "$f" | sed -n 's/.*(NEEDED).*\[\(.*\)\]/\1/p'); do
    case " libc.so libm.so libdl.so liblog.so libOpenCL.so " in *" $n "*) ;; *) [ -f "$out/$n" ] || { echo "$(basename "$f") needs $n, which is missing"; exit 1; } ;; esac
  done; done
fi
