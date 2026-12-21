# Native binaries

The APK bundles four native components under
`backend/src/main/jniLibs/arm64-v8a/` (all packaged as `lib*.so` so that
Android extracts them to `nativeLibraryDir`, where they are executable):

| File | Source | Notes |
| --- | --- | --- |
| `libscrcpy_exec.so` | scrcpy `v5.0.1` client + static headless SDL3 | Links only system libs (`libm`, `libandroid`, `liblog`, `libdl`, `libc`). |
| `libffmpeg_exec.so` | minimal FFmpeg (same source tree used by scrcpy) | `matroska` demuxer, `mp4` muxer, H.264/HEVC/AAC/Opus/FLAC/PCM decoders, native AAC encoder, `aac_adtstoasc`. No video re-encoding, no zlib. |
| `libadb_exec.so` + 58 `lib*.so` | Termux `adb` (37.0.1) and its private shared-library closure | Versioned `libz`/`libzstd` renamed and re-linked with `patchelf`. |
| `backend/src/main/assets/scrcpy-server` | official `scrcpy-server-v5.0.1` release jar | Pushed by scrcpy to `/data/local/tmp/scrcpy-server.jar` on the device. |

## Build environment

Built on-device in Termux with Android NDK clang (aarch64-linux-android29).
Sources live under `$HOME/srbuild/src/{sdl,scrcpy,ffmpeg}`.

- scrcpy source: <https://github.com/Genymobile/scrcpy> tag `v5.0.1`
- scrcpy-server: <https://github.com/Genymobile/scrcpy/releases> `scrcpy-server-v5.0.1`
- SDL3: <https://github.com/libsdl-org/SDL> (built static, non-Android console build; see script comments)
- FFmpeg: <https://ffmpeg.org> (configured in `build-ffmpeg.sh`)
- Termux packages: `adb`, `patchelf`, `clang`, `cmake`, `ninja`, `meson`, `pkg-config`

## Scripts

```bash
native/build-sdl3-scrcpy.sh   # -> libscrcpy_exec.so
native/build-ffmpeg.sh        # -> libffmpeg_exec.so
native/bundle-adb.sh          # -> libadb_exec.so + lib*.so closure
```

Each script accepts overrides via environment variables (`SRC_ROOT`, `CC`,
`CXX`, `JOBS`, `TERMUX_PREFIX`, ...). After building, copy the resulting files
into `backend/src/main/jniLibs/arm64-v8a/` (for adb, copy the whole output
directory) and rebuild the APK with `./gradlew :frontend:assembleDebug`.

## Notes

- scrcpy is stopped with `SIGINT` (via `android.system.Os.kill`) so it can
  finalize the MKV/MP4 container cleanly before the app converts/publishes it.
- `MkvRemuxer` stream-copies video and re-encodes audio to AAC: scrcpy's MKV
  muxer rounds timestamps to milliseconds, which breaks AAC stream-copy into
  MP4 (Opus frames are 20 ms and unaffected, AAC frames are ~21.33 ms).
- The app runs its own adb server on private port `5038`
  (`ANDROID_ADB_SERVER_PORT`) with `HOME=filesDir` and `TMPDIR=cacheDir/tmp`.
  The first time it connects to the device's adbd over `127.0.0.1:5555`,
  Android shows the "Allow USB debugging" dialog; the app key is then stored
  under `filesDir/.android/adbkey`.
- Licenses: scrcpy and adb are Apache-2.0; SDL3 is zlib; FFmpeg is LGPL-2.1+
  with the configuration above (no `--enable-gpl`).
