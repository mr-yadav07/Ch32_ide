# Android-native toolchain packaging

CH32 Studio must execute a **native Android arm64-v8a** RISC-V cross-compiler. A Linux
x86_64 or Linux ARM GNU/Linux executable is not an Android executable and must not be
bundled as if it were one.

## Required tools

Place Android-compiled executables in the app's private toolchain directory at runtime:

- `bin/riscv-none-elf-gcc`
- `bin/riscv-none-elf-objcopy`

The application-side runner checks their presence and executable permission before use.
The target compiler itself emits RV32EC firmware; the host executable runs on Android
arm64-v8a. These are two different architectures and must not be confused.

## Target support package

The CH32V003F4P6 package must provide, at minimum:

- a validated CH32V003 startup file and interrupt vector implementation;
- linker script matching the selected chip's flash and SRAM map;
- device headers and any required runtime libraries;
- license texts and pinned upstream source revisions;
- a known-good blink example and expected ELF/HEX output.

Compiler flags in the initial runner use `-march=rv32ec -mabi=ilp32e`. Confirm these
against the exact compiler build and CH32V003 support package before release.

## Packaging gate

Do not ship a placeholder, Linux-host executable, or binary downloaded at app runtime.
A release build is blocked until the Android arm64 binaries, checksums, source revisions,
licenses, and a clean-install offline build test are present.

## USB / WCH-LinkE

Android USB enumeration is implemented independently from programming. Enumeration
does not prove that the programmer is recognized, in RISC-V mode, or compatible.
The next stage must validate descriptors, interfaces, endpoints, permission handling,
transport framing, and actual erase/program/verify operations on hardware.
