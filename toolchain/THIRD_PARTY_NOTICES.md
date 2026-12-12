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

## CH32-aware LLVM toolchain

CI downloads the upstream `ch32rv-toolchain v23.1.7-1` x86_64 Linux build
only as a reference compiler to test generated MCU firmware. It verifies the
archive SHA-256 before extraction. This Linux/glibc archive is **not** bundled
into the Android APK and must never be executed on Android.

Upstream: https://github.com/ch32-riscv-ug/ch32rv-toolchain
Release archive SHA-256:
`f437946644a1a18ce661f00bfd748f9c1744b3fc86e356401bc1f0c9a7d301b1`

The upstream toolchain distribution contains LLVM under Apache-2.0 WITH LLVM
exceptions, picolibc and compiler-rt, and additional components with separate
licenses. The production Android bundle must ship the complete upstream
license directory and notices with the binaries.
