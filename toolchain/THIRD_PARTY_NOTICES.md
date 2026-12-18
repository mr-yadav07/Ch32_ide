# Third-party source and notices

## WCH CH32V003 EVT files

The files under `toolchain/ch32v003/` are vendored from the official WCH
`openwch/ch32v003` repository at commit
`4e1b7437ada5d3ae8831a6f4b811a6320e4e23c7` (2026-10-19):

- `include/ch32v00x.h`
- `include/core_riscv.h`
- `include/system_ch32v00x.h`
- `include/ch32v00x_rcc.h`
- `system/system_ch32v00x.c`
- `peripheral/ch32v00x_rcc.c`
- `startup/startup_ch32v00x.S`
- `linker/ch32v003f4p6.ld` (WCH EVT linker file with explicit memory-bound assertions added)

WCH copyright headers and usage notices are retained in each source file.
WCH's notice says these software files and binaries are for use with
microcontrollers manufactured by Nanjing Qinheng Microelectronics. Review
WCH's current terms before redistributing a production APK.

Source: https://github.com/openwch/ch32v003/tree/4e1b7437ada5d3ae8831a6f4b811a6320e4e23c7

## WCH CH32V002/004/005/006/007 EVT resources

The initial CH32V004 environment uses WCH source files from the official
`openwch/ch32v002_004_005_006_007` repository, pinned to commit
`a835ede9ff3e2dca2c6aa652809b85c9775475d2` (2026-11-02):

- `toolchain/ch32v004/include/`: WCH device header, RISC-V core header, and the CH32V00X standard peripheral headers.
- `toolchain/ch32v004/peripheral/`: WCH ADC, debug, DMA, EXTI, Flash, GPIO, I2C, IWDG, misc, OPA, PWR, RCC, SPI, TIM, USART and WWDG driver sources.
- `toolchain/ch32v004/startup/startup_ch32v00X.S`

The minimal `system_ch32v00X.c/.h` and the 32-KiB Flash / 6-KiB SRAM
linker script are CH32 Studio integration files, not copied WCH files. The
system layer deliberately leaves the MCU on its reset HSI clock rather than
reusing a V006 board-specific clock routine.

The upstream device header defaults to `CH32V006` if no device macro is set.
The CH32V004 build profile therefore passes `-DCH32V004` explicitly. Keep
that define and the build/programmer gates until the V004 target probe and
device-level tests pass.

WCH copyright headers and MCU-use notices are retained in vendored source
files. Review WCH's current terms before redistributing a production APK.

Source: https://github.com/openwch/ch32v002_004_005_006_007/tree/a835ede9ff3e2dca2c6aa652809b85c9775475d2

## CH32-aware LLVM toolchain

CI downloads the upstream `ch32rv-toolchain v23.1.7-1` x86_64 Linux
distribution and verifies its SHA-256 before extraction. The Android packaging
script takes only the architecture-neutral RISC-V target runtime archives,
multilib metadata, upstream version information and the upstream license
directory from this distribution. The Linux/glibc executables are **not**
bundled into the Android APK and must never be executed on Android.

The Android host compiler and utilities are built separately from the pinned
LLVM source with the Android NDK for Bionic arm64. The Linux executables are
used only by the Linux reference test script to independently compile and
validate a CH32V003 firmware image.

Upstream: https://github.com/ch32-riscv-ug/ch32rv-toolchain
Release archive SHA-256:
`f437946644a1a18ce661f00bfd748f9c1744b3fc86e356401bc1f0c9a7d301b1`

The upstream toolchain distribution contains LLVM under Apache-2.0 WITH LLVM
exceptions, picolibc and compiler-rt, and additional components with separate
licenses. The production Android bundle must ship the complete upstream
license directory and notices with the binaries.

## WCH-LinkE USB protocol and CH32V003 flash loader

The Android WCH-LinkE transport and the CH32V003 flash-loader byte array in
`app/src/main/java/in/ch32studio/WchLinkEProgrammer.kt` are adapted from
`ch32-rs/wlink`, commit
`97575ad4d1550b576774a5198a645124a3d07eda`.

Copyright (c) 2023 Andelf. The upstream work is dual-licensed under MIT or
Apache-2.0. Copies of both upstream licenses are included in the APK assets
as `WLINK-LICENSE-MIT` and `WLINK-LICENSE-APACHE`.

Upstream: https://github.com/ch32-rs/wlink/tree/97575ad4d1550b576774a5198a645124a3d07eda

The Android USB backend is a separate implementation using Android's
`UsbDeviceConnection` bulk-transfer API. It has not yet been physically
validated against all WCH-LinkE firmware revisions.
