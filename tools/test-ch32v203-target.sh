#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SDK="$ROOT/toolchain/ch32v203"
WORK="$ROOT/build/ch32v203-target-probe"
TC="$ROOT/build/android-ch32-toolchain/linux-reference/ch32rv-toolchain"
CLANG="$TC/bin/clang"
LLD="$TC/bin/ld.lld"
RUNTIME="$ROOT/app/src/main/assets/toolchain/lib/clang-runtimes/rv32imac/ilp32"
RUNTIME_INCLUDE="$RUNTIME/include"
RUNTIME_LIB="$RUNTIME/lib"
RESOURCE="$TC/lib/clang/23"
mkdir -p "$WORK"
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
  char marker[12];
  strcpy(marker, "CH32V203");
  volatile size_t markerLength = strlen(marker);
  (void)markerLength;
  GPIO_InitTypeDef gpio = {0};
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
  "$SDK/core/core_riscv.c" "$SDK/debug/debug.c" "$WORK/probe.c")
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
echo "CH32V203 ELF header:"
cat "$WORK/elf-header.txt"
grep -q "RISC-V" "$WORK/elf-header.txt" || { echo "FAIL: ELF is not identified as RISC-V."; exit 1; }
grep -q "RVC" "$WORK/elf-header.txt" || { echo "FAIL: ELF header does not advertise compressed RVC instructions."; exit 1; }
test -s "$WORK/probe.hex" || { echo "FAIL: Intel HEX output is missing."; exit 1; }
test -s "$WORK/probe.bin" || { echo "FAIL: binary output is missing."; exit 1; }
# A raw binary spans address gaps between Flash and SRAM load regions. Measure
# linked sections instead of the objcopy file length to enforce physical limits.
read -r TEXT DATA BSS < <("$TC/bin/llvm-size" "$WORK/probe.elf" | awk 'NR==2 {print $1, $2, $3}')
FLASH_USED=$((TEXT + DATA))
RAM_USED=$((DATA + BSS))
echo "CH32V203 Flash usage: $FLASH_USED bytes (text=$TEXT, data=$DATA)"
echo "CH32V203 RAM usage: $RAM_USED bytes (data=$DATA, bss=$BSS)"
(( FLASH_USED <= 64 * 1024 )) || { echo "FAIL: linked Flash sections exceed 64 KiB."; exit 1; }
(( RAM_USED <= 20 * 1024 )) || { echo "FAIL: linked RAM sections exceed 20 KiB."; exit 1; }
echo "PASS: CH32V203K8T6 SDK and newlib runtime compiled/linked as RV32IMAC/ILP32."
