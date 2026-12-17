#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
VERSION="23.1.7-1"
ARCHIVE="ch32rv-toolchain-${VERSION}-x86_64-unknown-linux-gnu.tar.gz"
URL="https://github.com/ch32-riscv-ug/ch32rv-toolchain/releases/download/v${VERSION}/${ARCHIVE}"
SHA256="f437946644a1a18ce661f00bfd748f9c1744b3fc86e356401bc1f0c9a7d301b1"
WORK="$ROOT/build/ch32vm00x-target-probe"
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
RUNTIME_INCLUDE="$TC/lib/clang-runtimes/common/include"
RUNTIME_LIB="$TC/lib/clang-runtimes/rv32ec/ilp32e/lib"
CLANG_RESOURCE_DIR="$TC/lib/clang/23"
TEMPLATE="$ROOT/toolchain/ch32v004/linker/ch32v004f6p1.ld"
DEVICE_INCLUDE="$ROOT/toolchain/ch32v004/include"
SYSTEM_INCLUDE="$ROOT/toolchain/ch32v004/system"

test -s "$DEVICE_INCLUDE/ch32v00X.h"
test -s "$SYSTEM_INCLUDE/system_ch32v00X.h"

cat > "$WORK/main.c" <<'EOF'
#include <ch32v00X.h>

int main(void)
{
    GPIOA->CFGLR = GPIOA->CFGLR;
    for (;;) {
    }
}
EOF

# Device capacities are per exact part profile, not inferred from the family
# name. All listed VM00X parts share the WCH SDK and RV32E/ILP32E runtime.
while read -r TARGET FLASH_KIB RAM_KIB DEFINE; do
  [[ -n "$TARGET" ]] || continue
  OUT="$WORK/$TARGET"
  mkdir -p "$OUT"
  LINKER_SCRIPT="$OUT/$TARGET.ld"
  sed \
    -e "s/LENGTH = 32K/LENGTH = ${FLASH_KIB}K/g" \
    -e "s/LENGTH = 6K/LENGTH = ${RAM_KIB}K/g" \
    -e "s/CH32V004F6P1/${TARGET}/g" \
    -e "s/CH32V004/${DEFINE}/g" \
    "$TEMPLATE" > "$LINKER_SCRIPT"

  COMMON=(
    --target=riscv32-unknown-elf
    -march=rv32ec_zicsr -mabi=ilp32e
    "-D${DEFINE}"
    -Oz -g0 -ffreestanding -fno-builtin -fno-common
    -fno-stack-protector -ffunction-sections -fdata-sections
    -fno-unwind-tables -fno-asynchronous-unwind-tables
    -I"$DEVICE_INCLUDE"
    -I"$SYSTEM_INCLUDE"
    -I"$RUNTIME_INCLUDE"
    "-resource-dir=$CLANG_RESOURCE_DIR"
  )

  "$BIN/clang" "${COMMON[@]}" -c "$ROOT/toolchain/ch32v004/startup/startup_ch32v00X.S" -o "$OUT/startup.o"
  "$BIN/clang" "${COMMON[@]}" -c "$WORK/main.c" -o "$OUT/main.o"
  "$BIN/clang" "${COMMON[@]}" -c "$ROOT/toolchain/ch32v004/system/system_ch32v00X.c" -o "$OUT/system.o"
  OBJECTS=("$OUT/startup.o" "$OUT/main.o" "$OUT/system.o")
  for source in "$ROOT"/toolchain/ch32v004/peripheral/*.c; do
    [[ -f "$source" ]] || continue
    object="$OUT/$(basename "${source%.c}").o"
    "$BIN/clang" "${COMMON[@]}" -c "$source" -o "$object"
    OBJECTS+=("$object")
  done

  "$BIN/clang" "${COMMON[@]}" -nostdlib -fuse-ld=lld \
    -L"$RUNTIME_LIB" \
    -Wl,-T,"$LINKER_SCRIPT" \
    -Wl,--gc-sections -Wl,--build-id=none -Wl,-Map,"$OUT/firmware.map" \
    "${OBJECTS[@]}" -lc -lclang_rt.builtins -o "$OUT/firmware.elf"
  "$BIN/llvm-objcopy" -O ihex "$OUT/firmware.elf" "$OUT/firmware.hex"
  "$BIN/llvm-objcopy" -O binary "$OUT/firmware.elf" "$OUT/firmware.bin"
  "$BIN/llvm-readelf" --file-header "$OUT/firmware.elf" > "$OUT/elf-header.txt"
  "$BIN/llvm-size" "$OUT/firmware.elf" | tee "$OUT/size.txt"
  if ! grep -q "RISC-V" "$OUT/elf-header.txt"; then
    echo "FAIL: $TARGET ELF machine is not RISC-V." >&2
    cat "$OUT/elf-header.txt" >&2
    exit 1
  fi
  if ! grep -q "RVE" "$OUT/elf-header.txt"; then
    echo "FAIL: $TARGET ELF does not advertise the RVE ABI flag." >&2
    cat "$OUT/elf-header.txt" >&2
    exit 1
  fi
  # Validate the actual linked symbol table, not linker-map formatting.
  if ! "$BIN/llvm-readelf" --symbols "$OUT/firmware.elf" | grep -Eq '[[:space:]]_start
done <<'TARGETS'
CH32V002A4M6 16 4 CH32V002
CH32V002D4U6 16 4 CH32V002
CH32V002F4P6 16 4 CH32V002
CH32V002F4U6 16 4 CH32V002
CH32V002J4M6 16 4 CH32V002
CH32V004F6P1 32 6 CH32V004
CH32V004F6U1 32 6 CH32V004
CH32V005D6U6 32 6 CH32V005
CH32V005E6R6 32 6 CH32V005
CH32V005F6P6 32 6 CH32V005
CH32V005F6U6 32 6 CH32V005
CH32V006D8U7 62 8 CH32V006
CH32V006E8R6 62 8 CH32V006
CH32V006E8R7 62 8 CH32V006
CH32V006F4U6 16 4 CH32V006
CH32V006F8P7 62 8 CH32V006
CH32V006F8U6 62 8 CH32V006
CH32V006F8U7 62 8 CH32V006
CH32V006K8U6 62 8 CH32V006
CH32V006K8U7 62 8 CH32V006
CH32V007E8R6 62 8 CH32V007_M007
CH32V007E8R7 62 8 CH32V007_M007
CH32V007K8U6 62 8 CH32V007_M007
CH32V007K8U7 62 8 CH32V007_M007
CH32M007E8R6 62 8 CH32V007_M007
CH32M007E8U7 62 8 CH32V007_M007
CH32M007G8R6 62 8 CH32V007_M007
CH32M007K8U7 62 8 CH32V007_M007
TARGETS

echo "PASS: all registered CH32VM00X SDK profiles compiled and linked."
echo "Output directory: $WORK"
; then
    echo "FAIL: $TARGET ELF is missing the _start entry symbol." >&2
    "$BIN/llvm-readelf" --symbols "$OUT/firmware.elf" >&2
    exit 1
  fi
  test -s "$OUT/firmware.hex" || { echo "FAIL: $TARGET HEX output is empty." >&2; exit 1; }
  test -s "$OUT/firmware.bin" || { echo "FAIL: $TARGET BIN output is empty." >&2; exit 1; }
  BIN_SIZE="$(stat -c %s "$OUT/firmware.bin")"
  if (( BIN_SIZE > FLASH_KIB * 1024 )); then
    echo "FAIL: $TARGET binary is ${BIN_SIZE} bytes, exceeding ${FLASH_KIB} KiB Flash." >&2
    exit 1
  fi
  echo "PASS: $TARGET — $FLASH_KIB KiB Flash / $RAM_KIB KiB SRAM."
done <<'TARGETS'
CH32V002A4M6 16 4 CH32V002
CH32V002D4U6 16 4 CH32V002
CH32V002F4P6 16 4 CH32V002
CH32V002F4U6 16 4 CH32V002
CH32V002J4M6 16 4 CH32V002
CH32V004F6P1 32 6 CH32V004
CH32V004F6U1 32 6 CH32V004
CH32V005D6U6 32 6 CH32V005
CH32V005E6R6 32 6 CH32V005
CH32V005F6P6 32 6 CH32V005
CH32V005F6U6 32 6 CH32V005
CH32V006D8U7 62 8 CH32V006
CH32V006E8R6 62 8 CH32V006
CH32V006E8R7 62 8 CH32V006
CH32V006F4U6 16 4 CH32V006
CH32V006F8P7 62 8 CH32V006
CH32V006F8U6 62 8 CH32V006
CH32V006F8U7 62 8 CH32V006
CH32V006K8U6 62 8 CH32V006
CH32V006K8U7 62 8 CH32V006
CH32V007E8R6 62 8 CH32V007_M007
CH32V007E8R7 62 8 CH32V007_M007
CH32V007K8U6 62 8 CH32V007_M007
CH32V007K8U7 62 8 CH32V007_M007
CH32M007E8R6 62 8 CH32V007_M007
CH32M007E8U7 62 8 CH32V007_M007
CH32M007G8R6 62 8 CH32V007_M007
CH32M007K8U7 62 8 CH32V007_M007
TARGETS

echo "PASS: all registered CH32VM00X SDK profiles compiled and linked."
echo "Output directory: $WORK"
