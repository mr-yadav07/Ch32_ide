# CH32 Studio — Technical decisions

## D-001 — Initial target
CH32V003F4P6 only for the first release. Other chips follow after the first physical flash/verify path is stable.

## D-002 — Android execution model
Use arm64-v8a initially. Compiler and programmer engines must be packaged as APK native libraries and called through JNI. Do not execute binaries copied to writable app storage.

## D-003 — Compiler
Provisional choice: prototype ch32rv-toolchain (CH32-aware LLVM/Clang fork) as an in-process JNI compiler. Compare against xPack GCC 15.2, which has the correct RV32EC/ILP32E multilib but only publishes Linux ARM64 host binaries requiring glibc. Final choice is gated on a Realme C55 proof-of-concept.

## D-004 — WCH-LinkE
Prototype minichlink/libusb for compact C code and use wlink as a protocol/reference implementation. wlink documents CH32V003F4P6 flashing but currently labels itself not production-ready. Android transport still requires implementation and hardware testing.

## D-005 — Android USB
UsbManager handles enumeration, permission and opening. Pass the open UsbDeviceConnection file descriptor to native code; validate the actual WCH-LinkE descriptors and endpoints.

## D-006 — Offline release
All required native libraries, target headers, startup, linker script, runtime, examples and licenses must ship with the offline installation. No mandatory runtime downloads.

## D-007 — Flash success
Report success only after target identity, programming completion and readback verification have all passed.