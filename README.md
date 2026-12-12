# CH32 Studio

Native Android IDE project for WCH CH32 microcontrollers.

**First release target:** CH32V003F4P6 on Android arm64-v8a (Realme C55), programmed through WCH-LinkE.

## Product requirements
- Local/offline C compilation; no cloud compiler.
- Android-native compiler and programmer backends packaged with the app.
- Local projects, ELF/HEX/BIN output and device-side flash verification.
- No success status without verified compiler/programmer results.

## Current implementation
- [x] Kotlin + Jetpack Compose Android shell.
- [x] CH32V003F4P6 target label.
- [x] USB device enumeration through Android USB Host API.
- [x] Build status accurately reports the compiler backend as unavailable.
- [x] Engineering plan and technical decisions documented.
- [ ] Android arm64 in-process compiler JNI backend.
- [ ] Complete CH32V003 startup/linker/header/runtime package.
- [ ] WCH-LinkE Android USB transport and flash/verify flow.
- [ ] Project manager, full editor and release APK.

## Read before implementation
- [Engineering plan](docs/ENGINEERING_PLAN.md)
- [Technical decisions](docs/TECHNICAL_DECISIONS.md)
- [Android toolchain architecture](docs/ANDROID_TOOLCHAIN.md)
- [Hardware notes](docs/HARDWARE.md)

## Build
Requires JDK 17, Android SDK 35 and Gradle 8.9:

```bash
gradle :app:assembleDebug
```

GitHub Actions builds and uploads a debug APK artifact when the workflow passes.

**Status:** early scaffold. This is not yet a working compiler or hardware-validated programmer.