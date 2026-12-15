# CH32 Studio

Native Android IDE for WCH CH32 microcontrollers.

**First target:** CH32V003F4P6 · Android arm64-v8a · WCH-LinkE · Realme C55.

## Implemented in the current source

- Android-native Clang/LLD host tools for the RV32EC / ILP32E firmware target.
- CH32V003 startup, SystemInit, RCC source, device headers and linker script.
- Project workspace with nested files/folders, project settings, source import/export, ZIP import/export and Code / Files / Build Output panels.
- Debounced source autosave, serialized file writes and protection against auto-overwriting a source file that failed to load.
- App-wide offline/online Library Manager with package SHA-256 verification, offline ZIP import, dependency handling and project-level exact version pins.
- Project-local static `.a` archives and a restricted LLD flag allowlist.
- ELF, Intel HEX and raw BIN generation; ELF architecture checks and 16 KB Flash / 2 KB SRAM linker assertions.
- Live build output, cancellation and firmware freshness checks.
- Format-5 firmware manifest bound to project/library inputs, build settings, target SDK, compiler runtime, Clang resource headers, packaged native tools, app identity/revision and ELF/HEX/BIN outputs.
- Pre/post build input snapshots: project, library or toolchain changes during compilation invalidate the build and prevent a flashable manifest.
- Android USB enumeration/permission flow, WCH-LinkE RV-mode detection and CH32V003F4P6 identity/protection checks.
- WCH-LinkE CDC-ACM serial monitor and command sender with selectable baud rates and configurable line endings. USB detach is observed separately from an idle serial timeout.

**Important:** These are implementation statements from the current source tree. They are not all physical-device validation claims. See the validation sections below and the linked Project Control file.

## Target support boundary

**CH32V003F4P6 is the only build-enabled and flash-enabled MCU.** Other WCH families are research candidates only; see [multi-MCU research](docs/MULTI_MCU_RESEARCH.md). The current compiler path accepts C and assembly sources. C++/libc++ project builds are not enabled. A signed release APK has not yet been published.

## Validation evidence

### User-confirmed on an earlier Realme C55 build

- Offline compiler operation: Clang accepted RV32EC / ILP32E and generated ELF, HEX and BIN.
- One WCH-LinkE CH32V003F4P6 program/readback/reset cycle: chip ID `0x00300500`, an 804-byte firmware image, exact readback match and RGB GPIO behaviour on the board.

These are prior hardware results. The current audit-branch APK has not yet been re-installed and re-tested after the new source changes.

### Still pending on physical hardware

- CDC UART RX/TX loopback at multiple baud rates.
- Repeated flash/readback, protected-target refusal, wrong-target refusal, disconnect/reconnect and recovery regression.
- Full editor/library/project ZIP workflows on the latest APK.
- Clean-install and signed release validation.

The programmer must refuse wrong probe modes, unsupported variants, wrong chip IDs, protected Flash, stale/modified build outputs and readback mismatches. It never auto-unprotects Flash. A reset failure is reported as a failed overall flash/run operation even when write/readback succeeded.

## Build and validation

Requires JDK 17, Android SDK 35, Android NDK 27.2.12479018 and Gradle 8.9. GitHub Actions builds the debug APK, runs JVM tests and builds the Android compiler-enabled toolchain. Only workflow runs on the current commit count as current CI evidence.

See [Project control and recovery notes](docs/PROJECT_CONTROL.md), [Engineering plan](docs/ENGINEERING_PLAN.md), [Android toolchain](docs/ANDROID_TOOLCHAIN.md), [Hardware notes](docs/HARDWARE.md), [Library and workspace guide](docs/LIBRARY_AND_WORKSPACE.md), [Multi-MCU research](docs/MULTI_MCU_RESEARCH.md), [audit report](docs/AUDIT_REPORT.md) and [Technical decisions](docs/TECHNICAL_DECISIONS.md).
