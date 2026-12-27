#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
B=$PWD/build/arm64
NDK=${NDK:-$PWD/../deps/android-ndk-r28c}
export PATH="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin:$PATH"
aarch64-linux-android26-clang++ -static -std=c++17 -O2 -DHOST_TEST -I"$B/include" native/engine.cpp -L"$B/lib" -Wl,--gc-sections -Wl,--start-group -lavformat -lavcodec -lswresample -lavutil -lmp3lame -lopus -Wl,--end-group -lm -ldl -pthread -o "$B/test"
QEMU=${QEMU:-$PWD/../deps/usr/bin/qemu-aarch64}
mkdir -p "$B/sample"
ffmpeg -v error -y -f lavfi -i 'sine=frequency=440:duration=9' -af "volume=enable='between(t,2,6)':volume=0" -ar 44100 -ac 2 "$B/meeting.wav"
for i in 0 1 2 3; do
 "$QEMU" "$B/test" "$B/meeting.wav" "$B/sample" $i 95 0 0 0 3000 500 -45 0
done
for f in "$B"/sample/1.*; do ffprobe -v error -show_entries stream=duration,codec_name "$f"; done
