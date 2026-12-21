#!/usr/bin/env bash
# Builds the embedded scrcpy client statically against SDL3.
#
# Why SDL3 is built as a non-Android (Linux console) static library:
#   scrcpy is launched as a plain executable from the app's native lib dir.
#   The Android SDL3 backend expects an SDLActivity/Java JNI environment and
#   fails at startup ("Application didn't initialize properly..."). Building
#   SDL3 with -DCMAKE_SYSTEM_NAME=Linux and -U__ANDROID__ while compiling with
#   the Android clang target produces a headless SDL3 suitable for
#   `scrcpy --no-window`. The resulting binary only links system Android libs.
#
# Requirements: Android NDK clang in PATH (or CC/CXX set), cmake, ninja,
# meson, pkg-config. Sources expected under $SRC_ROOT/src/{sdl,ffmpeg,scrcpy}.
#   scrcpy source: https://github.com/Genymobile/scrcpy tag v5.0.1
#   server jar:    scrcpy-server-v5.0.1 (copied to backend/src/main/assets/scrcpy-server)
#
# Usage: native/build-sdl3-scrcpy.sh
set -euo pipefail

ROOT="${SRC_ROOT:-$HOME/srbuild}"
SDL_SRC="$ROOT/src/sdl"
SCRCPY_SRC="$ROOT/src/scrcpy"
SDL_OUT="$ROOT/out/sdl-nonandroid"
SDL_PREFIX="$ROOT/out/sdl-install-nonandroid"
SCRCPY_OUT="$ROOT/out/scrcpy-nonandroid"
ANDROID_TARGET="${ANDROID_TARGET:---target=aarch64-linux-android29}"
JOBS="${JOBS:-4}"

rm -rf "$SDL_OUT" "$SDL_PREFIX" "$SCRCPY_OUT"

cmake -S "$SDL_SRC" -B "$SDL_OUT" -G Ninja \
  -DCMAKE_SYSTEM_NAME=Linux \
  -DCMAKE_SYSTEM_PROCESSOR=aarch64 \
  -DCMAKE_C_FLAGS=-U__ANDROID__ \
  -DCMAKE_CXX_FLAGS=-U__ANDROID__ \
  -DCMAKE_BUILD_TYPE=Release \
  -DCMAKE_INSTALL_PREFIX="$SDL_PREFIX" \
  -DSDL_UNIX_CONSOLE_BUILD=ON \
  -DSDL_SHARED=OFF \
  -DSDL_STATIC=ON \
  -DSDL_TESTS=OFF \
  -DSDL_TEST_LIBRARY=OFF \
  -DSDL_EXAMPLES=OFF \
  -DSDL_VIDEO=OFF \
  -DSDL_AUDIO=OFF \
  -DSDL_JOYSTICK=OFF \
  -DSDL_HAPTIC=OFF \
  -DSDL_HIDAPI=OFF \
  -DSDL_POWER=OFF \
  -DSDL_SENSOR=OFF \
  -DSDL_RENDER=OFF \
  -DSDL_CAMERA=OFF \
  -DSDL_DIALOG=OFF \
  -DSDL_GPU=OFF \
  -DSDL_SYSTEM_ICONV=OFF
cmake --build "$SDL_OUT" -j"$JOBS"
cmake --install "$SDL_OUT"

# scrcpy logs through liblog on Android.
sed -i 's/^Libs:\(.*\)$/Libs:\1 -llog/' "$SDL_PREFIX/lib/pkgconfig/sdl3.pc"

export PKG_CONFIG_PATH="$SDL_PREFIX/lib/pkgconfig${PKG_CONFIG_PATH:+:$PKG_CONFIG_PATH}"
meson setup "$SCRCPY_OUT" "$SCRCPY_SRC" \
  -Dbuildtype=release \
  -Dcompile_server=false \
  -Dv4l2=false \
  -Dusb=false \
  -Dvaapi=false \
  -Dd3d11va=false \
  -Dvideotoolbox=false \
  -Dstatic=true \
  -Dc_args="$ANDROID_TARGET" \
  -Dc_link_args="$ANDROID_TARGET"
ninja -C "$SCRCPY_OUT" -j"$JOBS"

cp "$SCRCPY_OUT/app/scrcpy" "$ROOT/libscrcpy_exec.so"
"${STRIP:-strip}" "$ROOT/libscrcpy_exec.so"
echo "Built $ROOT/libscrcpy_exec.so"
