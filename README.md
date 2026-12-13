# CH32 Studio

Native Android IDE for WCH CH32 microcontrollers.

**First target:** CH32V003F4P6 · Android arm64-v8a · WCH-LinkE · Realme C55 test device.

## Current verified capabilities

- [x] Offline Android-native Clang/LLD compiler package for RV32EC / ILP32E.
- [x] WCH startup, SystemInit, RCC source and CH32V003F4P6 linker script.
- [x] Local project/editor with nested project folders and files, save/import/export and build diagnostics.
- [x] Project ZIP import/export with path validation and extraction limits.
- [x] Offline and online Library Manager, SHA-256 verified package installation and offline ZIP import.
- [x] ELF, Intel HEX and raw BIN generation.
- [x] ELF32 / RISC-V / RVE validation and 16 KB Flash / 2 KB SRAM linker assertions.
- [x] SHA-256 manifest binding the successful firmware outputs to the exact source file.
- [x] Android USB enumeration and permission request.
- [x] WCH-LinkE RV-mode protocol implementation, strict CH32V003F4P6 ID check, flash-protection preflight, flash-loader sequence and byte-for-byte readback verification.

The user has confirmed an offline build on the Realme C55: ELF 9,144 bytes, HEX 1,429 bytes, BIN 500 bytes; memory report 500 bytes text and 256 bytes BSS. This is device-tested compiler evidence.

## Hardware status

**The WCH-LinkE transport and flash workflow are implemented but not yet physically validated.** The next test is to connect the probe to the intended CH32V003F4P6 board, grant USB access, identify the target, then perform a deliberately confirmed flash/readback test. CI cannot prove USB electrical/protocol behaviour.

The app fails closed for wrong probe modes, unsupported probe variants, wrong chip IDs, protected Flash, modified/stale build outputs and readback mismatches. It does not automatically unprotect a target.

## Project workspace and libraries

CH32 Studio stores projects in an app-private workspace with nested folders and files. Projects can be imported or exported as ZIP archives. The Library Manager supports:
- bundled offline packages;
- HTTPS online catalogue refresh and package installation;
- SHA-256 verification before a package is committed;
- user-provided offline library ZIP import.

Installed compatible library headers and C sources are made available to the current CH32V003 build. Static archive/linker metadata and per-project version pinning are not yet implemented. See [Library and workspace guide](docs/LIBRARY_AND_WORKSPACE.md).

## Build and validation

Requires JDK 17, Android SDK 35, Android NDK 27.2.12479018 and Gradle 8.9. GitHub Actions builds the Android APK and validates the RISC-V target toolchain. The compiler-enabled APK is published as the `ch32-studio-android-compiler-debug-apk` workflow artifact.

See [Engineering plan](docs/ENGINEERING_PLAN.md), [Android toolchain](docs/ANDROID_TOOLCHAIN.md), [Hardware notes](docs/HARDWARE.md), [Library and workspace guide](docs/LIBRARY_AND_WORKSPACE.md) and [Technical decisions](docs/TECHNICAL_DECISIONS.md).
