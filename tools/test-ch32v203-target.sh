#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SDK="$ROOT/toolchain/ch32v203"
WORK="$ROOT/build/ch32v203-target-probe"
VERSION="23.1.7-1"
ARCHIVE="$ROOT/build/ch32rv-toolchain-${VERSION}-x86_64-unknown-linux-gnu.tar.gz"
URL="https://github.com/ch32-riscv-ug/ch32rv-toolchain/releases/download/v${VERSION}/$(basename "$ARCHIVE")"
SHA256="f437946644a1a18ce661f00bfd748f9c1744b3fc86e356401bc1f0c9a7d301b1"
mkdir -p "$WORK"
if [[ ! -f "$ARCHIVE" ]]; then
  curl --fail --location --retry 3 "$URL" -o "$ARCHIVE"
fi
echo "$SHA256  $ARCHIVE" | sha256sum --check --status
REF="$WORK/reference"
mkdir -p "$REF"
if [[ ! -x "$REF/ch32rv-toolchain/bin/clang" ]]; then
  tar -xzf "$ARCHIVE" -C "$REF"
fi
TC="$REF/ch32rv-toolchain"
CLANG="$TC/bin/clang"
LLD="$TC/bin/ld.lld"
RUNTIME="$ROOT/app/src/main/assets/toolchain/lib/clang-runtimes/rv32imac/ilp32"
RUNTIME_INCLUDE="$RUNTIME/include"
RUNTIME_LIB="$RUNTIME/lib"
RESOURCE="$TC/lib/clang/23"
test -s "$SDK/include/ch32v20x.h"
test -s "$SDK/core/core_riscv.h"
test -s "$SDK/linker/ch32v203k8t6.ld"
for library in libc.a libm.a libnosys.a libgcc.a; do test -s "$RUNTIME_LIB/$library"; done
test -s "$RUNTIME_INCLUDE/stdio.h"
COMMON=(--target=riscv32-unknown-elf -march=rv32imac_zicsr -mabi=ilp32 -mcmodel=medany -Oz -g0
  -ffreestanding -fno-builtin -fno-common -fno-stack-protector
  -ffunction-sections -fdata-sections -fno-unwind-tables
  -fno-asynchronous-unwind-tables -DCH32V20x_D6
  -I"$SDK/include" -I"$SDK/core" -I"$SDK/debug" -I"$SDK/user"
  -I"$RUNTIME_INCLUDE" "-resource-dir=$RESOURCE")
cat > "$WORK/probe.c" <<'EOF'
#include "ch32v20x.h"
#include "ch32v20x_gpio.h"
#include "ch32v20x_rcc.h"
#include <string.h>
int main(void) {
  char marker[12];\n  strcpy(marker, "CH32V203");\n  volatile size_t markerLength = strlen(marker);\n  (void)markerLength;\n  GPIO_InitTypeDef gpio = {0};
  RCC_APB2PeriphClockCmd(RCC_APB2Periph_GPIOA, ENABLE);
  gpio.GPIO_Pin = GPIO_Pin_8;
  gpio.GPIO_Speed = GPIO_Speed_50MHz;
  gpio.GPIO_Mode = GPIO_Mode_Out_PP;
  GPIO_Init(GPIOA, &gpio);
  for (;;) GPIO_WriteBit(GPIOA, GPIO_Pin_8, Bit_SET);
}
EOF
declare -a OBJECTS=()
SOURCES=("$SDK/startup/startup_ch32v20x_D6.S" "$SDK/system/system_ch32v20x.c"
  "$SDK/core/core_riscv.c" "$WORK/probe.c")
for src in "${SOURCES[@]}" "$SDK"/peripheral/*.c; do
  obj="$WORK/$(basename "${src%.*}").o"
  "$CLANG" "${COMMON[@]}" -c "$src" -o "$obj"
  OBJECTS+=("$obj")
done
"$CLANG" "${COMMON[@]}" -nostdlib -fuse-ld=lld "--ld-path=$LLD" \
  -Wl,-T,"$SDK/linker/ch32v203k8t6.ld" -Wl,--gc-sections -Wl,--build-id=none \
  -L"$RUNTIME_LIB" -Wl,--start-group -lc -lm -lnosys -lgcc -Wl,--end-group \
  "${OBJECTS[@]}" -o "$WORK/probe.elf"
"$TC/bin/llvm-readelf" --file-header "$WORK/probe.elf" > "$WORK/elf-header.txt"
"$TC/bin/llvm-objcopy" -O ihex "$WORK/probe.elf" "$WORK/probe.hex"
"$TC/bin/llvm-objcopy" -O binary "$WORK/probe.elf" "$WORK/probe.bin"
grep -q "RISC-V" "$WORK/elf-header.txt"
grep -q "RVC" "$WORK/elf-header.txt"
test -s "$WORK/probe.hex"
test -s "$WORK/probe.bin"
SIZE="$(stat -c %s "$WORK/probe.bin")"
(( SIZE <= 64 * 1024 ))
echo "PASS: CH32V203K8T6 SDK and newlib runtime compiled/linked as RV32IMAC/ILP32."
