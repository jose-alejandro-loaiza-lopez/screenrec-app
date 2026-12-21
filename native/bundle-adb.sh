#!/usr/bin/env bash
# Packages an adb binary plus all its non-system shared libraries into a
# self-contained directory that Android can execute from the app's native lib
# directory (libadb_exec.so + lib*.so siblings, resolved via LD_LIBRARY_PATH).
#
# There is no /data/local/tmp execution (noexec) and system linker namespace
# rules prevent running binaries with private libs directly, so:
#   - the binary and its private libs are renamed/copied into jniLibs/arm64-v8a
#   - versioned libz / libzstd are renamed to libz.so / libzstd.so with patchelf
#     and their SONAMEs / NEEDED entries updated accordingly.
#
# Requirements: a shell with `adb` and `patchelf` installed, able to read the
# adb binary and its private libraries (ADB_PREFIX points to the install prefix
# whose bin/adb and lib/ are used; defaults to $HOME/../usr).
# Usage: native/bundle-adb.sh [output-dir]
set -euo pipefail

PRE="${ADB_PREFIX:-$HOME/../usr}"
OUT="${1:-$HOME/adb-final}"
WORK="$HOME/adb-work"
mkdir -p "$WORK"
rm -rf "$OUT" "$WORK"
mkdir -p "$OUT" "$WORK"

# 1. Compute the full non-system library closure of adb.
export LD_LIBRARY_PATH="$PRE/lib"
declare -A seen=()
queue=("$PRE/bin/adb")
files=("$PRE/bin/adb")
while [ ${#queue[@]} -gt 0 ]; do
  cur="${queue[0]}"
  queue=("${queue[@]:1}")
  while IFS= read -r line; do
    lib=""
    if [[ "$line" =~ =\>\ (/[^ ]+) ]]; then lib="${BASH_REMATCH[1]}"
    elif [[ "$line" =~ ^[[:space:]]*(/[^ ]+) ]]; then lib="${BASH_REMATCH[1]}"; fi
    [ -z "$lib" ] && continue
    [ -f "$lib" ] || continue
    if [ -z "${seen[$lib]:-}" ]; then
      seen[$lib]=1
      files+=("$lib")
      case "$lib" in
        /system/*|/apex/*|/vendor/*) ;;
        *) queue+=("$lib") ;;
      esac
    fi
  done < <(ldd "$cur" 2>/dev/null)
done

# 2. Copy the binary and private libs, normalizing versioned libz/libzstd names.
cp "$PRE/bin/adb" "$OUT/libadb_exec.so"
for src in "${files[@]}"; do
  [ "$src" = "$PRE/bin/adb" ] && continue
  name="$(basename "$src")"
  case "$name" in
    libz.so.*) cp "$src" "$OUT/libz.so" ;;
    libzstd.so.*) cp "$src" "$OUT/libzstd.so" ;;
    lib*.so) cp "$src" "$OUT/$name" ;;
  esac
done

# 3. Fix SONAMEs / NEEDED references.
patchelf --set-soname libz.so "$OUT/libz.so"
patchelf --set-soname libzstd.so "$OUT/libzstd.so"
for f in "$OUT"/*; do
  for old in libz.so.1 libzstd.so.1; do
    if patchelf --print-needed "$f" | grep -qx "$old"; then
      new=libz.so
      [ "$old" = "libzstd.so.1" ] && new=libzstd.so
      patchelf --replace-needed "$old" "$new" "$f"
    fi
  done
done
"${STRIP:-strip}" "$OUT/libadb_exec.so" 2>/dev/null || true

echo "Packaged $(find "$OUT" -maxdepth 1 -type f | wc -l) files into $OUT"
echo "Copy them to backend/src/main/jniLibs/arm64-v8a/ (libadb_exec.so + lib*.so)."
echo "Needed libs of adb:"
patchelf --print-needed "$OUT/libadb_exec.so"
