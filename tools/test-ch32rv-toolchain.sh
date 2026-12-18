#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
VERSION="23.1.7-1"
ARCHIVE="ch32rv-toolchain-${VERSION}-x86_64-unknown-linux-gnu.tar.gz"
URL="https://github.com/ch32-riscv-ug/ch32rv-toolchain/releases/download/v${VERSION}/${ARCHIVE}"
SHA256="f437946644a1a18ce661f00bfd748f9c1744b3fc86e356401bc1f0c9a7d301b1"
WORK="$ROOT/build/ch32v003-target-probe"
mkdir -p "$WORK/toolchain"
if [[ ! -f "$WORK/$ARCHIVE" ]]; then
  curl --fail --location --retry 3 --retry-delay 2 "$URL" -o "$WORK/$ARCHIVE"
fi
echo "$SHA256  $WORK/$ARCHIVE" | sha256sum --check --status || {
  echo "Pinned CH32 toolchain archive checksum mismatch." >&2
  exit 1
}
tar -xzf "$WORK/$ARCHIVE" -C "$WORK/toolchain"
TC="$WORK/toolchain/ch32rv-toolchain"
BIN="$TC/bin"
for name in clang ld.lld llvm-objcopy llvm-readelf llvm-size; do
  [[ -x "$BIN/$name" ]] || { echo "Missing toolchain program: $name" >&2; exit 1; }
done

TARGET="--target=riscv32-unknown-elf"
ISA="-march=rv32ec_zicsr -mabi=ilp32e"
RUNTIME_INCLUDE="$TC/lib/clang-runtimes/common/include"
RUNTIME_LIB="$TC/lib/clang-runtimes/rv32ec/ilp32e/lib"
CLANG_RESOURCE_DIR="$TC/lib/clang/23"
for required in "$RUNTIME_INCLUDE/stdint.h" "$RUNTIME_LIB/libc.a" "$RUNTIME_LIB/libclang_rt.builtins.a" "$CLANG_RESOURCE_DIR/include/stddef.h"; do
  [[ -s "$required" ]] || { echo "Missing runtime input: $required" >&2; exit 1; }
done

COMMON=(
  "$TARGET" $ISA -Oz -g0
  -ffreestanding -fno-builtin -fno-common -fno-stack-protector
  -ffunction-sections -fdata-sections -fno-unwind-tables
  -fno-asynchronous-unwind-tables
  -I"$ROOT/toolchain/ch32v003/include"
  -I"$RUNTIME_INCLUDE"
  -L"$RUNTIME_LIB"
  "-resource-dir=$CLANG_RESOURCE_DIR"
)

echo "Compiler:"
"$BIN/clang" --version | head -n 2
echo "Target: RV32EC + Zicsr, ABI ILP32E (baseline ISA; no optional WCH XW extension)"
"$BIN/clang" "${COMMON[@]}" -c "$ROOT/toolchain/ch32v003/startup/startup_ch32v00x.S" -o "$WORK/startup.o"
"$BIN/clang" "${COMMON[@]}" -c "$ROOT/toolchain/probe/main.c" -o "$WORK/main.o"
"$BIN/clang" "${COMMON[@]}" -c "$ROOT/toolchain/ch32v003/system/system_ch32v00x.c" -o "$WORK/system.o"
"$BIN/clang" "${COMMON[@]}" -c "$ROOT/toolchain/ch32v003/peripheral/ch32v00x_rcc.c" -o "$WORK/rcc.o"

"$BIN/clang" "${COMMON[@]}" -nostdlib -fuse-ld=lld \
  -Wl,-T,"$ROOT/toolchain/ch32v003/linker/ch32v003f4p6.ld" \
  -Wl,--gc-sections -Wl,--build-id=none -Wl,-Map,"$WORK/firmware.map" \
  "$WORK/startup.o" "$WORK/main.o" "$WORK/system.o" "$WORK/rcc.o" \
  -lc -lclang_rt.builtins \
  -o "$WORK/firmware.elf"
"$BIN/llvm-objcopy" -O ihex "$WORK/firmware.elf" "$WORK/firmware.hex"
"$BIN/llvm-objcopy" -O binary "$WORK/firmware.elf" "$WORK/firmware.bin"
"$BIN/llvm-readelf" --file-header "$WORK/firmware.elf" > "$WORK/elf-header.txt"
"$BIN/llvm-readelf" --program-headers "$WORK/firmware.elf" > "$WORK/program-headers.txt"
"$BIN/llvm-readelf" --sections "$WORK/firmware.elf" > "$WORK/sections.txt"
"$BIN/llvm-readelf" --arch-specific "$WORK/firmware.elf" > "$WORK/attributes.txt"
"$BIN/llvm-size" "$WORK/firmware.elf" | tee "$WORK/size.txt"
python3 "$ROOT/tools/validate_ch32v003_elf.py" "$WORK/firmware.elf" "$WORK/firmware.hex" "$WORK/firmware.bin"
grep -q "RISC-V" "$WORK/elf-header.txt"
grep -q "RVE" "$WORK/elf-header.txt"
grep -q "_start" "$WORK/firmware.map"

# The remaining package variants share the V003 device SDK and memory map.
for TARGET_ID in CH32V003A4M6 CH32V003F4U6 CH32V003J4M6; do
  VARIANT_LINKER="$WORK/$TARGET_ID.ld"
  sed "s/CH32V003F4P6/$TARGET_ID/g" \
    "$ROOT/toolchain/ch32v003/linker/ch32v003f4p6.ld" > "$VARIANT_LINKER"
  "$BIN/clang" "${COMMON[@]}" -nostdlib -fuse-ld=lld \
    -Wl,-T,"$VARIANT_LINKER" \
    -Wl,--gc-sections -Wl,--build-id=none -Wl,-Map,"$WORK/$TARGET_ID.map" \
    "$WORK/startup.o" "$WORK/main.o" "$WORK/system.o" "$WORK/rcc.o" \
    -lc -lclang_rt.builtins -o "$WORK/$TARGET_ID.elf"
  "$BIN/llvm-objcopy" -O binary "$WORK/$TARGET_ID.elf" "$WORK/$TARGET_ID.bin"
  "$BIN/llvm-readelf" --file-header "$WORK/$TARGET_ID.elf" > "$WORK/$TARGET_ID.header"
  grep -q "RISC-V" "$WORK/$TARGET_ID.header"
  grep -q "RVE" "$WORK/$TARGET_ID.header"
  test "$(stat -c %s "$WORK/$TARGET_ID.bin")" -le 16384
  echo "PASS: $TARGET_ID — shared V003 SDK, 16 KiB Flash / 2 KiB SRAM."
done

echo "PASS: official WCH startup + SystemInit + RCC implementation linked."
echo "Output directory: $WORK"
