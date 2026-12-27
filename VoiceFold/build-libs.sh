#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
BASE=$PWD
DEP=${DEP:-$BASE/../deps}
DEP=$(cd "$DEP" && pwd)
MODE=${1:-arm64}
JOBS=${JOBS:-6}
P=$BASE/build/$MODE
mkdir -p "$P"/{lame,opus,ff}
pushd "$P" >/dev/null
COMMON=(-O2 -fPIC -ffunction-sections -fdata-sections)
LAME=()
FFA=(--disable-x86asm)
if [ "$MODE" != host ]; then
 NDK=${NDK:-$DEP/android-ndk-r28c}
 export PATH="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin:$PATH"
 export CC=aarch64-linux-android26-clang CXX=aarch64-linux-android26-clang++ AR=llvm-ar AS=llvm-as LD=ld.lld RANLIB=llvm-ranlib STRIP=llvm-strip NM=llvm-nm
 export LDFLAGS="-Wl,-z,max-page-size=16384"
 LAME=(--host=aarch64-linux-android)
 FFA=(--enable-cross-compile --target-os=android --arch=aarch64 --cpu=armv8-a --cc="$CC" --cxx="$CXX" --ar=llvm-ar --strip=llvm-strip --ranlib=llvm-ranlib --nm=llvm-nm --as="$CC" --ld="$CC")
fi
if [ "$MODE" = x86_64 ]; then
 export CC=x86_64-linux-android26-clang CXX=x86_64-linux-android26-clang++
 LAME=(--host=x86_64-linux-android)
 FFA=(--enable-cross-compile --target-os=android --arch=x86_64 --disable-x86asm --cc="$CC" --cxx="$CXX" --ar=llvm-ar --strip=llvm-strip --ranlib=llvm-ranlib --nm=llvm-nm --as="$CC" --ld="$CC")
fi
export CFLAGS="${COMMON[*]}"
if [ ! -f "$P/lib/libmp3lame.a" ]; then
 cd "$P/lame"
 # Supply an up-to-date config.sub for LAME's 2017 build helpers.
 cp "$DEP/opus-1.6.1/config.sub" "$DEP/lame-3.100/config.sub" 2>/dev/null || :
 "$DEP/lame-3.100/configure" --prefix="$P" "${LAME[@]}" --disable-shared --enable-static --with-pic --disable-frontend --disable-decoder --disable-gtktest --disable-analyzer --disable-nasm --disable-rpath CFLAGS="$CFLAGS -Wno-error=implicit-function-declaration -Wno-error=incompatible-pointer-types" >config.out 2>&1 || { tail -50 config.out; exit 1; }
 make -j"$JOBS" >build.log 2>&1 && make install >>build.log 2>&1 || { tail -50 build.log; exit 1; }
fi
echo LAME-$MODE
if [ ! -f "$P/lib/libopus.a" ]; then
 cd "$P/opus"
 "$DEP/opus-1.6.1/configure" --prefix="$P" "${LAME[@]}" --disable-shared --enable-static --with-pic --disable-extra-programs --disable-doc >config.out 2>&1 || { tail -50 config.out; exit 1; }
 make -j"$JOBS" >build.log 2>&1 && make install >>build.log 2>&1 || { tail -50 build.log; exit 1; }
fi
echo Opus-$MODE
cd "$P/ff"
export PKG_CONFIG_LIBDIR="$P/lib/pkgconfig"
export PKG_CONFIG_PATH="$P/lib/pkgconfig"
"$DEP/ffmpeg-8.1.4/configure" --prefix="$P" "${FFA[@]}" --disable-shared --enable-static --enable-pic --disable-programs --disable-doc --disable-debug --disable-network --disable-autodetect --disable-avdevice --disable-avfilter --disable-swscale --disable-everything --enable-small --enable-libmp3lame --enable-libopus --enable-protocol=file --enable-avformat --enable-avcodec --enable-swresample --enable-demuxer=wav,w64,aiff,flac,mp3,aac,mov,ogg,matroska,amr,asf,ape,dsf,ac3,eac3,tta,au,caf,wv,mpc,mpegts,mpc8,tak,loas --enable-muxer=ipod,mp4,mp3,opus,ogg,flac,wav --enable-decoder='pcm_*,adpcm_*,mp3,mp3float,mp2,mp2float,mp1,mp1float,aac,aac_latm,alac,flac,amrnb,amrwb,libopus,opus,vorbis,wmav1,wmav2,wmapro,wmalossless,ape,ac3,eac3,tta,wavpack,speex,mpc7,mpc8,tak,gsm,gsm_ms,dsd_*' --enable-encoder=aac,libmp3lame,libopus,flac,pcm_s16le --enable-parser=aac,aac_latm,ac3,flac,mpegaudio,opus,vorbis,tak --enable-bsf=aac_adtstoasc --extra-cflags="$CFLAGS -I$P/include" --extra-ldflags="-L$P/lib" --pkg-config-flags=--static >config.out 2>&1 || { tail -50 config.out; exit 1; }
make -j"$JOBS" >build.log 2>&1 && make install >>build.log 2>&1 || { tail -50 build.log; exit 1; }
echo FFmpeg-$MODE
popd >/dev/null
