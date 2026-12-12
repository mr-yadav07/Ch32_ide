# CH32 Studio

Native Android IDE project for WCH CH32 microcontrollers. Initial target: **CH32V003F4P6**.
Primary development device target: Android **arm64-v8a** (Realme C55).

## Goals

- Local/offline C firmware compilation; no cloud compiler or remote build service.
- Project files stored on-device.
- ELF and Intel HEX output.
- USB host integration for WCH-LinkE.
- Accurate build, flash, and verification status.

## Current status

- [x] Kotlin + Jetpack Compose Android application shell.
- [x] Local compiler runner interface and missing-tool detection.
- [x] Android USB device enumeration.
- [x] Android build workflow.
- [ ] Bundle validated Android arm64-v8a RISC-V GCC and objcopy executables.
- [ ] Add validated CH32V003 startup code, linker script, headers and runtime.
- [ ] Complete source editor and project open/save workflow.
- [ ] Implement WCH-LinkE USB permission, transport and programming protocol.
- [ ] Test erase/program/verify on physical CH32V003F4P6 hardware.
- [ ] Produce signed, offline-installable release APK.

**This repository is not yet a complete or hardware-validated IDE.**
See [roadmap](docs/ROADMAP.md), [toolchain packaging notes](docs/ANDROID_TOOLCHAIN.md), and [hardware notes](docs/HARDWARE.md).

## Build

Requires JDK 17 and Android SDK 35. From a machine with Gradle 8.9 installed:

```bash
gradle :app:assembleDebug
```

The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.
