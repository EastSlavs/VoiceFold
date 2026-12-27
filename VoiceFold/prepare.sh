#!/bin/bash
# Use the unmodified source distributions provided in the bundle.
set -eu
cd "$(dirname "$0")"
D=$PWD/../deps
mkdir -p "$D"
cd "$D"
sha256sum -c CHECKSUMS.sha256
tar -xf ffmpeg-8.1.4.tar.xz
tar -xf lame.tar.gz
tar -xf opus-1.6.1.tar.gz
