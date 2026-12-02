#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
sdk_dir=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
ndk_dir=${ANDROID_NDK_HOME:-"$sdk_dir/ndk/27.2.12479018"}
host_bin=$(find "$ndk_dir/toolchains/llvm/prebuilt" -maxdepth 2 -type d -name bin -print -quit)
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
while read -r abi target clang_target; do
    out="app/build/generated/futuremagic/jniLibs/$abi"
    mkdir -p "$out"
    rustc --edition=2021 --crate-type staticlib -C opt-level=3 -C panic=abort --target "$target" native/pcm.rs -o "$tmp/core.a"
    "$host_bin/${clang_target}29-clang" -shared -fPIC -O2 native/bridge.c "$tmp/core.a" -Wl,-z,max-page-size=16384 -Wl,--exclude-libs,ALL -Wl,--no-undefined -ldl -lm -llog -o "$out/libfuturemagic_pcm.so"
done <<'TARGETS'
arm64-v8a aarch64-linux-android aarch64-linux-android
armeabi-v7a armv7-linux-androideabi armv7a-linux-androideabi
x86_64 x86_64-linux-android x86_64-linux-android
x86 i686-linux-android i686-linux-android
TARGETS
