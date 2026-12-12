# CH32 Studio — Technical decisions

## D-001 — Initial target
CH32V003F4P6 only for the first release. Other chips follow after the first physical flash/verify path is stable.

## D-002 — Android host execution model
Use arm64-v8a initially. Prefer Android-Bionic command-line tools built with the NDK and packaged inside APK native libraries under jniLibs. Use Android nativeLibraryDir for executing the installed APK-bundled code. Never execute compiler binaries copied into filesDir, cacheDir or external storage. Fall back to a JNI in-process tool API only if the packaged executable route fails on the target device.

Reason: Android security guidance permits execution of binary code embedded in the APK but prohibits exec() from writable app-home directories for apps targeting API 29+. Native-library packaging maps the embedded code into the installed app native library directory.

## D-003 — Compiler candidate
Prototype the CH32-aware ch32rv-toolchain LLVM/Clang fork as Android arm64 host executables built against Bionic. The published Linux ARM64 release is glibc-based and cannot be treated as an Android binary. Use its CH32 RV32EC/ILP32E and XW runtime support, pin the upstream revision, and prove it on the Realme C55. xPack GCC 15.2 remains a comparison candidate because it offers RV32EC/ILP32E multilib but does not publish a ready Android host build.

## D-004 — WCH-LinkE
Prototype minichlink/libusb for compact C code and use wlink as a protocol/reference implementation. wlink documents CH32V003F4P6 flashing but currently labels itself not production-ready. Android transport still requires implementation and hardware testing.

## D-005 — Android USB
UsbManager handles enumeration, permission and opening. Pass the open UsbDeviceConnection file descriptor to native code; validate the actual WCH-LinkE descriptors and endpoints.

## D-006 — Offline release
All required native libraries/executables, target headers, startup, linker script, runtime, examples and licenses must ship with the offline installation. No mandatory runtime downloads.

## D-007 — Flash success
Report success only after target identity, programming completion and readback verification have all passed.