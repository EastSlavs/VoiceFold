#!/bin/bash
set -eu
cd "$(dirname "$0")"
MODE=${1:-arm64}
B=$PWD/build/$MODE
CXX=g++
CMD=(-DHOST_TEST -o "$B/test")
if [ "$MODE" != host ]; then
 NDK=${NDK:-$PWD/../deps/android-ndk-r28c}
 export PATH="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin:$PATH"
 CXX=aarch64-linux-android26-clang++
 if [ "$MODE" = x86_64 ]; then CXX=x86_64-linux-android26-clang++; fi
 CMD=(-shared -fPIC -static-libstdc++ -fvisibility=hidden -Wl,-soname,libvoice.so -Wl,--exclude-libs,ALL -Wl,-z,max-page-size=16384 -Wl,-z,defs -Wl,-z,relro,-z,now -s -o "$B/libvoice.so")
fi
"$CXX" -std=c++17 -O2 -Wall -fstack-protector-strong -I"$B/include" native/engine.cpp -L"$B/lib" -Wl,--gc-sections -Wl,--start-group -lavformat -lavcodec -lswresample -lavutil -lmp3lame -lopus -Wl,--end-group -lm -ldl -pthread "${CMD[@]}"
