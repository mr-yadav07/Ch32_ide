# CH32 Studio

Native Android IDE project for WCH CH32 microcontrollers.

**First release target:** CH32V003F4P6 on Android arm64-v8a (Realme C55), programmed through WCH-LinkE.

## Product requirements
- Local/offline C compilation; no cloud compiler.
- Android-native ARM64 host tools bundled with the APK.
- Local projects, ELF/HEX/BIN output and device-side flash verification.
- No success status without verified compiler/programmer results.

## Current implementation
- [x] Kotlin + Jetpack Compose Android shell.
- [x] CH32V003F4P6 target label.
- [x] USB device enumeration through Android USB Host API.
- [x] NDK-built Android ARM64 host executable probe and in-app execution test.
- [x] CI checks ELF architecture and APK packaging.
- [ ] Verify native probe execution on Realme C55.
- [ ] Build and bundle Android-Bionic CH32-aware RISC-V compiler/linker/objcopy.
- [ ] Complete CH32V003 startup/linker/header/runtime package.
- [ ] WCH-LinkE Android USB transport and flash/verify flow.
- [ ] Project manager, full editor and release APK.

## Read before implementation
- [Engineering plan](docs/ENGINEERING_PLAN.md)
- [Technical decisions](docs/TECHNICAL_DECISIONS.md)
- [Android toolchain architecture](docs/ANDROID_TOOLCHAIN.md)
- [Hardware notes](docs/HARDWARE.md)

## Build
Requires JDK 17, Android SDK 35, Android NDK 27.2.12479018 and Gradle 8.9:

```bash
bash tools/build-android-host-probe.sh
gradle :app:assembleDebug
```

GitHub Actions builds and uploads the debug APK artifact.

**Status:** native executable packaging feasibility probe added. The RISC-V compiler and WCH-LinkE flash engine are not yet implemented or hardware-validated.