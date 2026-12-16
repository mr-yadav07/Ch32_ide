#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
VERSION="23.1.7-1"
ARCHIVE="ch32rv-toolchain-${VERSION}-x86_64-unknown-linux-gnu.tar.gz"
URL="https://github.com/ch32-riscv-ug/ch32rv-toolchain/releases/download/v${VERSION}/${ARCHIVE}"
SHA256="f437946644a1a18ce661f00bfd748f9c1744b3fc86e356401bc1f0c9a7d301b1"
WORK="$ROOT/build/ch32v004-target-probe"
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

cat > "$WORK/main.c" <<'EOF'
#include <ch32v00X.h>

int main(void)
{
    GPIOA->CFGLR = GPIOA->CFGLR;
    for (;;) {
    }
}
EOF

COMMON=(
  --target=riscv32-unknown-elf
  -march=rv32ec_zicsr -mabi=ilp32e
  -DCH32V004
  -Oz -g0 -ffreestanding -fno-builtin -fno-common
  -fno-stack-protector -ffunction-sections -fdata-sections
  -fno-unwind-tables -fno-asynchronous-unwind-tables
  -I"$ROOT/toolchain/ch32v004/include"
  -I"$RUNTIME_INCLUDE"
  "-resource-dir=$CLANG_RESOURCE_DIR"
)

"$BIN/clang" "${COMMON[@]}" -c "$ROOT/toolchain/ch32v004/startup/startup_ch32v00X.S" -o "$WORK/startup.o"
"$BIN/clang" "${COMMON[@]}" -c "$WORK/main.c" -o "$WORK/main.o"
"$BIN/clang" "${COMMON[@]}" -c "$ROOT/toolchain/ch32v004/system/system_ch32v00X.c" -o "$WORK/system.o"
OBJECTS=("$WORK/startup.o" "$WORK/main.o" "$WORK/system.o")
for source in "$ROOT"/toolchain/ch32v004/peripheral/*.c; do
  [[ -f "$source" ]] || continue
  object="$WORK/$(basename "${source%.c}").o"
  "$BIN/clang" "${COMMON[@]}" -c "$source" -o "$object"
  OBJECTS+=("$object")
done
"$BIN/clang" "${COMMON[@]}" -nostdlib -fuse-ld=lld \
  -L"$RUNTIME_LIB" \
  -Wl,-T,"$ROOT/toolchain/ch32v004/linker/ch32v004f6p1.ld" \
  -Wl,--gc-sections -Wl,--build-id=none -Wl,-Map,"$WORK/firmware.map" \
  "${OBJECTS[@]}" -lc -lclang_rt.builtins -o "$WORK/firmware.elf"
"$BIN/llvm-objcopy" -O ihex "$WORK/firmware.elf" "$WORK/firmware.hex"
"$BIN/llvm-objcopy" -O binary "$WORK/firmware.elf" "$WORK/firmware.bin"
"$BIN/llvm-readelf" --file-header "$WORK/firmware.elf" > "$WORK/elf-header.txt"
"$BIN/llvm-size" "$WORK/firmware.elf" | tee "$WORK/size.txt"
grep -q "RISC-V" "$WORK/elf-header.txt"
grep -q "RVE" "$WORK/elf-header.txt"
grep -q "_start" "$WORK/firmware.map"
test -s "$WORK/firmware.hex"
test -s "$WORK/firmware.bin"
test "$(stat -c %s "$WORK/firmware.bin")" -le 32768

echo "PASS: CH32V004 header selection, startup, system init and 32K/6K linker build."
echo "Output directory: $WORK"
