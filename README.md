# CH32 Studio

Native Android IDE for WCH CH32 microcontrollers.

**First target:** CH32V003F4P6 · Android arm64-v8a · WCH-LinkE · Realme C55 test device.

## Current verified capabilities

- [x] Offline Android-native Clang/LLD compiler package for RV32EC / ILP32E.
- [x] WCH startup, SystemInit, RCC source and CH32V003F4P6 linker script.
- [x] Local project/editor, source save/import/export and build diagnostics.
- [x] ELF, Intel HEX and raw BIN generation.
- [x] ELF32 / RISC-V / RVE validation and 16 KB Flash / 2 KB SRAM linker assertions.
- [x] SHA-256 manifest binding the successful firmware outputs to the exact source file.
- [x] Android USB enumeration and permission request.
- [x] WCH-LinkE RV-mode protocol implementation, strict CH32V003F4P6 ID check, flash-protection preflight, flash-loader sequence and byte-for-byte readback verification.
- [x] WCH-LinkE CDC-ACM interface discovery, selectable UART baud rate, 8-N-1 serial RX/TX monitor and command sender with configurable line endings (physical UART wiring/loopback validation pending).

The user has confirmed an offline build on the Realme C55: ELF 9,144 bytes, HEX 1,429 bytes, BIN 500 bytes; memory report 500 bytes text and 256 bytes BSS. This is device-tested compiler evidence.

## Hardware status

**Physical CH32V003F4P6 programming has been confirmed by the user on the Realme C55 with WCH-LinkE.** The app identified Chip ID `0x00300500`, programmed an 804-byte firmware image, verified all 804 bytes by readback, sent the reset command, and the RGB GPIO test ran on the board.

The CDC-ACM serial monitor and command sender are integrated in the Hardware tab. Physical UART RX/TX loopback with the MCU, including verification of selected baud rates, remains pending.

The programmer fails closed for wrong probe modes, unsupported probe variants, wrong chip IDs, protected Flash, modified/stale build outputs and readback mismatches. It does not automatically unprotect a target. Reconnect/recovery and broader hardware regression tests remain release checks.

## Workspace and library system

The current multi-feature implementation adds:

- Nested project folders and files stored offline in app-private project storage.
- File explorer operations: create folders/files, navigate, open, edit, save and delete.
- Multi-source C builds: all project `.c` files are compiled and linked.
- Offline library installation from packages bundled in the APK.
- Online registry refresh and package installation over HTTPS.
- SHA-256 verification, safe package paths, bounded downloads and staged installation.
- Installed library `include/` and `src/` paths are automatically used by the build.
- Build manifests track project C/header files and installed libraries; changing either requires a rebuild before flashing.

The bundled demonstration package is **CH32 Studio Utility Helpers**. The online registry is published at `packages/registry.json`. The online registry URL points to the default `main` branch, so it becomes available to installed builds after this feature is merged into `main`.

See [Library manager and workspace design](docs/LIBRARY_AND_WORKSPACE.md).

**Validation boundary:** the Android CI build must pass, then offline installation, online refresh/install, nested file operations and multi-source compilation must be exercised on an Android device. The current compiler and programmer target remains CH32V003F4P6 only.

## Build and validation

Requires JDK 17, Android SDK 35, Android NDK 27.2.12479018 and Gradle 8.9. GitHub Actions builds the Android APK and validates the RISC-V target toolchain. The compiler-enabled APK is published as the `ch32-studio-android-compiler-debug-apk` workflow artifact.

See [Engineering plan](docs/ENGINEERING_PLAN.md), [Android toolchain](docs/ANDROID_TOOLCHAIN.md), [Hardware notes](docs/HARDWARE.md) and [Technical decisions](docs/TECHNICAL_DECISIONS.md).
