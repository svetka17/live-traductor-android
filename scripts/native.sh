#!/usr/bin/env bash
# Linux x86_64. Download code and CPU runtime only, never model weights.
set -euo pipefail
cd "$(dirname "$0")/.."
root=$PWD
deps=$root/native-deps
mkdir -p "$deps"
cd "$deps"
rev=39021c5372df3d311c9968583c60331e03ab097b
if [[ ! -d tiny/.git ]]; then
    git clone --no-checkout --filter=blob:none --depth=1 https://github.com/dkaraush/tinyasr.git tiny
fi
git -C tiny sparse-checkout set src include
git -C tiny fetch --depth=1 origin "$rev"
git -C tiny checkout --detach "$rev"
git -C tiny diff --quiet HEAD -- Cargo.toml src include
[[ $(rustc --version) == 'rustc 1.91.1 '* ]] || { echo 'Use Rust 1.91.1'; exit 1; }
cargo build --manifest-path tiny/Cargo.toml --release --features c-api --target aarch64-linux-android --offline
pkg=voxnexus-mt-v0.1.3-android-arm64-v8a
if [[ ! -f "$pkg.tar.gz" ]]; then
    curl -fsSL --retry 3 "https://github.com/VoxNexusAI/voxnexus-mt.cpp/releases/download/v0.1.3/$pkg.tar.gz" -o mt.tmp
    mv mt.tmp "$pkg.tar.gz"
fi
echo "730957ec677ef5cd924a8b6421c73b41aec3ee2fa955d5111608aff4533a3029  $pkg.tar.gz" | sha256sum -c -
tar xzf "$pkg.tar.gz"
out=$deps/jniLibs/arm64-v8a
mkdir -p "$out"
cp "$pkg"/bin/libggml-cpu-*.so "$pkg"/lib/{libc++_shared,libggml,libggml-base,libllama,libvoxnexus-mt}.so "$out/"
cp "$pkg/LICENSE" "$deps/VoxNexus.txt"
ndk=$ANDROID_HOME/ndk/27.2.12479018
bin=$ANDROID_HOME/cmake/3.22.1/bin
"$bin/cmake" -S "$root/app/src/main/cpp" -B build -G Ninja -DCMAKE_MAKE_PROGRAM="$bin/ninja" \
    -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" -DANDROID_ABI=arm64-v8a \
    -DANDROID_PLATFORM=android-28 -DANDROID_STL=none -DCMAKE_BUILD_TYPE=Release \
    -DDEPS="$deps" -DMT="$deps/$pkg" -DCMAKE_LIBRARY_OUTPUT_DIRECTORY="$out"
"$bin/cmake" --build build
