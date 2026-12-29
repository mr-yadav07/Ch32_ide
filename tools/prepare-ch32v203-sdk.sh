#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SRC="${1:-$ROOT/../upstream-v20x}"
DEST="$ROOT/toolchain/ch32v203"
test -s "$SRC/CH32V_firmware_library/Peripheral/inc/ch32v20x.h"
test -s "$SRC/CH32V_firmware_library/Startup/startup_ch32v20x_D6.S"
test -s "$SRC/User/system_ch32v20x.c"
rm -rf "$DEST"
mkdir -p "$DEST"/{include,core,debug,user,system,peripheral,startup,linker}
cp -a "$SRC/CH32V_firmware_library/Peripheral/inc/." "$DEST/include/"
cp -a "$SRC/CH32V_firmware_library/Core/." "$DEST/core/"\ncp -a "$SRC/CH32V_firmware_library/Debug/." "$DEST/debug/"\ncp -a "$SRC/User/." "$DEST/user/"
cp -a "$SRC/CH32V_firmware_library/Debug/." "$DEST/debug/"
cp -a "$SRC/User/." "$DEST/user/"
cp "$SRC/User/system_ch32v20x.c" "$DEST/system/"
cp "$SRC/CH32V_firmware_library/Core/core_riscv.c" "$DEST/core/"
cp "$SRC/CH32V_firmware_library/Debug/debug.c" "$DEST/debug/"
cp "$SRC/CH32V_firmware_library/Startup/startup_ch32v20x_D6.S" "$DEST/startup/"
for source in "$SRC"/CH32V_firmware_library/Peripheral/src/*.c; do
  cp "$source" "$DEST/peripheral/"
done
sed -e 's/LENGTH = FLASH_SIZE/LENGTH = 64K/' \
    -e 's/LENGTH = RAM_SIZE/LENGTH = 20K/' \
    "$SRC/Link.ld.template.ch32v2" > "$DEST/linker/ch32v203k8t6.ld"
test -s "$DEST/linker/ch32v203k8t6.ld"
echo "Prepared pinned CH32V20x SDK for CH32V203K8T6 (RV32IMAC, 64 KiB Flash, 20 KiB SRAM)."
