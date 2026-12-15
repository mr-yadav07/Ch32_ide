# CH32 Studio

Native Android IDE for WCH CH32 microcontrollers.

**First target:** CH32V003F4P6 · Android arm64-v8a · WCH-LinkE · Realme C55 test device.

## Current verified capabilities

- [x] Offline Android-native Clang/LLD compiler package for RV32EC / ILP32E.
- [x] WCH startup, SystemInit, RCC source and CH32V003F4P6 linker script.
- [x] Local project/editor with nested project folders/files, project-scoped settings, source save/import/export and Code / Files / Build Output panels. The only selectable/buildable profile is currently CH32V003F4P6.
- [x] Project ZIP import/export with canonical-path validation and bounded extraction.
- [x] App-wide offline/online Library Manager with HTTPS catalogue, SHA-256-verified packages and offline ZIP import. Builds resolve one target-compatible version per library ID and honour exact project pins.
- [x] ELF, Intel HEX and raw BIN generation, plus project-local static `.a` archives and a restricted LLD flag allowlist.
- [x] Live build output and Stop build action with compiler-process cancellation.
- [x] ELF32 / RISC-V / RVE validation and 16 KB Flash / 2 KB SRAM linker assertions.
- [x] Format-4 build-manifest integrity binding project tree, selected libraries, project build settings, SDK/runtime/compiler/native tool binaries, backend recipe and ELF/HEX/BIN outputs.
- [x] Android USB enumeration and permission request.
- [x] WCH-LinkE RV-mode protocol implementation, strict CH32V003F4P6 ID check, flash-protection preflight, flash-loader sequence and byte-for-byte readback verification.
- [x] WCH-LinkE CDC-ACM interface discovery, selectable UART baud rate, 8-N-1 serial RX/TX monitor and command sender with configurable line endings (physical UART wiring/loopback validation pending).

The user has confirmed an offline build on the Realme C55: ELF 9,144 bytes, HEX 1,429 bytes, BIN 500 bytes; memory report 500 bytes text and 256 bytes BSS. This is device-tested compiler evidence.

## Target support boundary

CH32V003F4P6 is the only build-enabled and flash-enabled MCU. Other WCH families are research candidates only; see [multi-MCU research](docs/MULTI_MCU_RESEARCH.md). The current compiler accepts C and assembly sources; C++/libc++ project builds are not enabled. A signed release APK is not yet published.

## Hardware status

**Physical CH32V003F4P6 programming has been confirmed by the user on the Realme C55 with WCH-LinkE.** The app identified Chip ID `0x00300500`, programmed an 804-byte firmware image, verified all 804 bytes by readback, sent the reset command, and the RGB GPIO test ran on the board.

The CDC-ACM serial monitor and command sender are integrated in the Hardware tab. Physical UART RX/TX loopback with the MCU, including verification of selected baud rates, remains pending.

The programmer fails closed for wrong probe modes, unsupported probe variants, wrong chip IDs, protected Flash, modified/stale build outputs and readback mismatches. It does not automatically unprotect a target. Reconnect/recovery and broader hardware regression tests remain release checks.

## Build and validation

Requires JDK 17, Android SDK 35, Android NDK 27.2.12479018 and Gradle 8.9. GitHub Actions builds the Android APK and validates the RISC-V target toolchain. The compiler-enabled APK is published as the `ch32-studio-android-compiler-debug-apk` workflow artifact.

See [Project control and recovery notes](docs/PROJECT_CONTROL.md), [Engineering plan](docs/ENGINEERING_PLAN.md), [Android toolchain](docs/ANDROID_TOOLCHAIN.md), [Hardware notes](docs/HARDWARE.md), [Library and workspace guide](docs/LIBRARY_AND_WORKSPACE.md), [Multi-MCU research](docs/MULTI_MCU_RESEARCH.md), [audit report](docs/AUDIT_REPORT.md) and [Technical decisions](docs/TECHNICAL_DECISIONS.md).
