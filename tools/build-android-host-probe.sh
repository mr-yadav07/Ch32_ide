#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
NDK="${ANDROID_NDK_HOME:-}"
if [[ -z "$NDK" && -n "${ANDROID_HOME:-}" ]]; then
  NDK="$ANDROID_HOME/ndk/27.2.12479018"
fi
if [[ -z "$NDK" || ! -d "$NDK/toolchains/llvm/prebuilt" ]]; then
  echo "Android NDK not found. Set ANDROID_NDK_HOME or ANDROID_HOME." >&2
  exit 1
fi

HOST_TAG="${ANDROID_NDK_HOST_TAG:-linux-x86_64}"
TOOLCHAIN="$NDK/toolchains/llvm/prebuilt/$HOST_TAG/bin"
CLANG="$TOOLCHAIN/clang"
READELF="$TOOLCHAIN/llvm-readelf"
if [[ ! -x "$CLANG" || ! -x "$READELF" ]]; then
  echo "NDK toolchain binaries missing under: $TOOLCHAIN" >&2
  exit 1
fi

SOURCE="$ROOT/app/src/main/cpp/host_probe.c"
OUTPUT_DIR="$ROOT/app/src/main/jniLibs/arm64-v8a"
OUTPUT="$OUTPUT_DIR/libch32-host-probe.so"
mkdir -p "$OUTPUT_DIR"

"$CLANG" --target=aarch64-linux-android26 -O2 -fPIE -pie \
  -Wl,-z,relro -Wl,-z,now -Wl,--build-id=none \
  "$SOURCE" -o "$OUTPUT"

HEADER="$("$READELF" --file-header "$OUTPUT")"
PROGRAM_HEADERS="$("$READELF" --program-headers "$OUTPUT")"
grep -q "AArch64" <<< "$HEADER"
grep -q "/system/bin/linker64" <<< "$PROGRAM_HEADERS"
test -s "$OUTPUT"

echo "Built Android arm64 PIE probe: $OUTPUT"
echo "$HEADER" | grep -E "Class:|Type:|Machine:"
echo "$PROGRAM_HEADERS" | grep -F "/system/bin/linker64"
