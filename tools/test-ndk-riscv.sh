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
BIN="$NDK/toolchains/llvm/prebuilt/$HOST_TAG/bin"
CLANG="$BIN/clang"
LLD="$BIN/ld.lld"
OBJCOPY="$BIN/llvm-objcopy"
READELF="$BIN/llvm-readelf"
SIZE="$BIN/llvm-size"
for tool in "$CLANG" "$LLD" "$OBJCOPY" "$READELF" "$SIZE"; do
  [[ -x "$tool" ]] || { echo "Missing NDK tool: $tool" >&2; exit 1; }
done

OUT="$ROOT/build/ch32v003-target-probe"
mkdir -p "$OUT"
SRC="$ROOT/toolchain/probe"
TARGET="--target=riscv32-unknown-elf"
ISA="-march=rv32ec_zicsr -mabi=ilp32e"

echo "Checking NDK Clang RISC-V backend..."
"$CLANG" --print-targets | grep -i riscv

"$CLANG" $TARGET $ISA -Oz -ffreestanding -fno-builtin -fno-common \
  -ffunction-sections -fdata-sections -fno-unwind-tables -fno-asynchronous-unwind-tables \
  -c "$SRC/main.c" -o "$OUT/main.o"
"$CLANG" $TARGET $ISA -ffreestanding -c "$SRC/startup.S" -o "$OUT/startup.o"

"$LLD" -m elf32lriscv -T "$SRC/ch32v003.ld" --gc-sections \
  --Map="$OUT/firmware.map" "$OUT/startup.o" "$OUT/main.o" -o "$OUT/firmware.elf"
"$OBJCOPY" -O ihex "$OUT/firmware.elf" "$OUT/firmware.hex"
"$OBJCOPY" -O binary "$OUT/firmware.elf" "$OUT/firmware.bin"

HEADER="$("$READELF" --file-header "$OUT/firmware.elf")"
grep -q 'ELF32' <<< "$HEADER"
grep -qi 'RISC-V' <<< "$HEADER"
grep -q '_start' "$OUT/firmware.map"
test -s "$OUT/firmware.hex"
test -s "$OUT/firmware.bin"

echo
echo "RV32EC/ILP32E ELF header:"
echo "$HEADER" | grep -E 'Class:|Machine:|Entry point address:'
echo
echo "Firmware size:"
"$SIZE" "$OUT/firmware.elf"
echo
echo "Generated: $OUT/firmware.elf, firmware.hex, firmware.bin and firmware.map"
