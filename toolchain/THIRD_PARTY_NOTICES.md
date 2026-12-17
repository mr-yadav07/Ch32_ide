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


## Arduino Nano Funprog programmer

The Nano programmer firmware is based on
`monte-monte/funprog_atmega`, including its prebuilt
`bin/atmega_funprog.hex` image and ATmega328P port. The repository is licensed
under MIT, copyright (c) 2026 monte-monte.

Upstream: https://github.com/monte-monte/funprog_atmega

That repository pins `cnlohr/ch32fun` at commit
`f312b45027380d411252c86123975c3c4338a8eb`. The shared Funprog SWIO and
programming implementation is copyright Charles Lohr and is offered under
MIT/X11 or NewBSD terms; the upstream repository and selected licensing terms
must be retained with any redistributed firmware build.

Upstream: https://github.com/cnlohr/ch32fun/tree/f312b45027380d411252c86123975c3c4338a8eb

## Android USB serial driver

The Android Nano USB-UART backend depends on
`usb-serial-for-android` v3.12.0 by Kai Morich, distributed under the MIT
License.

Upstream: https://github.com/mik3y/usb-serial-for-android
