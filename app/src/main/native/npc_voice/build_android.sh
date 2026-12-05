#!/usr/bin/env bash
set -euo pipefail

if [[ $# != 2 ]]; then
    echo "Usage: $0 <Android NDK r28c directory> <jniLibs output directory>" >&2
    exit 2
fi

source_dir=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
ndk_dir=$(cd -- "$1" && pwd)
output_dir=$2
toolchain="$ndk_dir/toolchains/llvm/prebuilt/linux-x86_64"
rt="$source_dir/ru_tts/src"

sources=(
    "$source_dir/pearl_russian.c"
    "$rt"/{synth,sink,transcription,text2speech,utterance,time_planner,speechrate_control,intonator,soundproducer,numerics,male,female}.c
)

build_voice() {
    local abi=$1
    local target=$2
    mkdir -p "$output_dir/$abi"
    "$toolchain/bin/${target}23-clang" -std=gnu11 -O2 -fPIC -fvisibility=hidden \
        -Wall -Werror -I "$rt" -shared "${sources[@]}" -lm \
        -Wl,--no-undefined,-soname,libpearlrussian.so,--strip-all \
        -Wl,-z,max-page-size=16384,-z,common-page-size=16384 \
        -o "$output_dir/$abi/libpearlrussian.so"
}
build_voice armeabi-v7a armv7a-linux-androideabi
build_voice arm64-v8a aarch64-linux-android
build_voice x86 i686-linux-android
build_voice x86_64 x86_64-linux-android
