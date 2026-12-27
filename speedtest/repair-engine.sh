#!/usr/bin/env bash
# Builds one library of the engine again, with a small repair that can be switched on.
#   ./repair-engine.sh b13729 /tmp/work app/src/main/jniLibs/arm64-v8a
#
# llama.cpp issue 32994: before a piece of work starts on the AI chip, the engine already fetches the
# inputs of the next piece. With Qwen3.5 it can put them where the AI chip is still reading, so the
# answer goes wrong. GGML_SEMA_NO_PREFETCH=1 skips that early fetch.
# Without the switch, the library works like the official one.
set -euo pipefail
version=$1
work=$2
libs=$3
ndk=${ANDROID_NDK_LATEST_HOME:-$ANDROID_NDK_HOME}

git clone -q --depth 1 -b "$version" https://github.com/ggml-org/llama.cpp "$work/src"
python3 repair-engine.py "$work/src/ggml/src/ggml-backend.cpp"

cmake -S "$work/src" -B "$work/build" \
  -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-31 -DANDROID_STL=c++_static \
  -DCMAKE_BUILD_TYPE=Release -DBUILD_SHARED_LIBS=ON -DGGML_OPENMP=OFF -DGGML_LLAMAFILE=OFF \
  -DLLAMA_BUILD_TESTS=OFF -DLLAMA_BUILD_EXAMPLES=OFF -DLLAMA_BUILD_TOOLS=OFF -DLLAMA_BUILD_SERVER=OFF
cmake --build "$work/build" --target ggml-base -j4

mine=$(find "$work/build" -name libggml-base.so)
echo "official:"
readelf -d "$libs/libggml-base.so" | grep -E "NEEDED|SONAME"
echo "mine:"
readelf -d "$mine" | grep -E "NEEDED|SONAME"

# Everything the other libraries can ask for must still be there.
python3 repair-engine.py --compare "$libs/libggml-base.so" "$mine"
cp "$mine" "$libs/libggml-base.so"
