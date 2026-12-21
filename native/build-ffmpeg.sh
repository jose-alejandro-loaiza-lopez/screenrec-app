#!/usr/bin/env bash
# Builds a minimal ffmpeg executable for the screen recorder.
#
# The binary is only used to remux MKV -> MP4:
#   - video is stream-copied (no video decoder/encoder is needed)
#   - audio is decoded (AAC/Opus/FLAC/PCM) and re-encoded to AAC
#   - AAC in scrcpy's MKV has millisecond-rounded timestamps that cannot be
#     stream-copied into MP4, so re-encoding audio is intentional.
#
# Originally built on-device with Termux clang (Android aarch64, static).
# Usage: native/build-ffmpeg.sh
set -euo pipefail

ROOT="${SRC_ROOT:-$HOME/srbuild}"
SRC="$ROOT/src/ffmpeg"
OUT="$ROOT/out/ffmpeg-aac"
PREFIX="$ROOT/out/ffmpeg-install-aac"
CC="${CC:-clang}"
CXX="${CXX:-clang++}"
AR="${AR:-ar}"
RANLIB="${RANLIB:-ranlib}"
STRIP="${STRIP:-strip}"

mkdir -p "$OUT" "$PREFIX"
cd "$OUT"

if [ ! -f Makefile ]; then
  "$SRC/configure" \
    --prefix="$PREFIX" \
    --pkg-config-flags="--static" \
    --cc="$CC" --cxx="$CXX" --ar="$AR" --ranlib="$RANLIB" --strip="$STRIP" \
    --target-os=android --arch=aarch64 --cpu=armv8-a \
    --extra-cflags="-O2 -fPIC" \
    --disable-autodetect \
    --disable-doc \
    --disable-network \
    --disable-everything \
    --enable-swresample \
    --enable-avformat \
    --enable-avcodec \
    --enable-avutil \
    --enable-avfilter \
    --enable-swscale \
    --disable-zlib \
    --disable-ffplay \
    --disable-ffprobe \
    --enable-ffmpeg \
    --enable-protocol=file \
    --enable-demuxer=matroska \
    --enable-muxer=matroska,mp4,opus,flac,wav \
    --enable-decoder=h264,hevc,aac,opus,flac,pcm_s16le \
    --enable-encoder=aac \
    --enable-parser=h264,hevc,aac,opus,flac \
    --enable-bsf=h264_mp4toannexb,hevc_mp4toannexb,aac_adtstoasc
fi

make -j"${JOBS:-4}"
make install

cp "$OUT/ffmpeg" "$ROOT/libffmpeg_exec.so"
"$STRIP" "$ROOT/libffmpeg_exec.so"
echo "Built $ROOT/libffmpeg_exec.so"
