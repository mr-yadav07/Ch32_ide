# Android-native host tools

## Verified execution model

The app packages native Android code inside the APK under `lib/arm64-v8a/`. Android extracts it into `ApplicationInfo.nativeLibraryDir`. CH32 Studio launches only APK-bundled executables from that installed app-code directory; it does not copy executables into writable app storage.

The NDK-built ARM64 PIE probe and Android-native CH32 Clang compiler have been installed and run on the user's Realme C55. The user confirmed a complete offline RV32EC/ILP32E compile/link and ELF/HEX/BIN generation. Their compiler diagnostic confirmed:

```
PASS: APK-bundled ARM64 executable launched from nativeLibraryDir.
CH32_ANDROID_HOST_PROBE_OK
abi=arm64-v8a
android_api=26
compiler=Android_NDK_Clang
```

This verifies the packaging and execution route on the target phone. `android_api=26` is the executable's compile-time minimum API, not the phone's OS version.

References:
- https://developer.android.com/privacy-and-security/security-best-practices
- https://developer.android.com/ndk/guides/abis
- https://developer.android.com/ndk/guides/other_build_systems

## Current MCU boundary

CH32V003F4P6 remains the only production build/flash target. The catalog includes additional CH32V003 variants and 28 CH32VM00X ordering codes, but they remain build/flash gated. VM00X SDK resource installation and compile/link probes are diagnostic validation only; they do not prove exact-device peripheral, clock, or flash-loader behaviour.

## CH32 compiler candidate

The leading candidate is [ch32rv-toolchain](https://github.com/ch32-riscv-ug/ch32rv-toolchain), a CH32-aware LLVM/Clang + LLD bare-metal toolchain. Its README explicitly includes `rv32ec/ilp32e` and `rv32ec_xwchc/ilp32e` runtimes for CH32V003-class devices, and documents direct clang + lld + llvm-objcopy use.

Its published host archives currently target Linux/glibc, macOS and Windows; none is an Android/Bionic host build. Do not use its Linux ARM64 archive on Android.

The Android host port must build the host executables against Android Bionic with the NDK, while keeping the firmware target as `riscv32-unknown-elf` / RV32EC / ILP32E. These are separate architectures: Android host = arm64-v8a; generated MCU firmware = 32-bit RISC-V.

## Initial tool set

- clang driver and RISC-V backend
- ld.lld
- llvm-objcopy (ELF to Intel HEX / raw BIN)
- llvm-size and llvm-readelf
- required shared runtime libraries, if any
- CH32V003 startup, headers, linker script and compiler runtime archives

The upstream toolchain also includes picolibc, compiler-rt and optional libc++; the first app milestone should stay C-only and omit GDB/C++ until the C path is proven.

## Build strategy and constraints

LLVM is large. Cross-building its host tools for Android requires a native build host, CMake/Ninja, NDK cross toolchain configuration, host-native TableGen utilities, and enough RAM/disk. Do not attempt to build LLVM on the phone. Use reproducible CI or a dedicated build runner to create the Android ARM64 binaries, then package the verified outputs into the APK.

Pin the exact upstream ch32rv-toolchain commit, LLVM source revision, patch set, NDK version, build flags and checksums. Build and test clang, lld and objcopy as a consistent set. Audit dependencies with ELF inspection; no glibc dependency is acceptable. Any shared dependencies must be packaged and resolved from the APK native-library directory.

Upstream build instructions and license details: https://github.com/ch32-riscv-ug/ch32rv-toolchain

## Acceptance gates

1. [x] NDK-built Android ARM64 PIE probe launches on the Realme C55 from `nativeLibraryDir`.
2. [x] Android-Bionic Clang accepts RV32EC/ILP32E and produces a target object file.
3. [x] User confirmed full offline compile and link of CH32V003 WCH startup/SystemInit/RCC plus project C source.
4. [x] Generate ELF, HEX and BIN; user-provided ELF header shows ELF32, RISC-V, RVC/RVE.
5. [x] Linker assertions and size report checked against 16 KB Flash / 2 KB SRAM limits.
6. [x] User ran the compiler with internet disabled. A separate clean-install repeat remains optional.

If the packaged executable route fails for a later compiler binary, investigate dependencies and linker behavior first. APK-packaged JNI compiler entry points remain the fallback. Never execute binaries copied into writable app storage.


## Firmware freshness and programmer handoff

Each successful build writes `.ch32-build-manifest` **format 5**. SHA-256 fingerprints cover the full project tree, selected installed libraries, project build settings, backend recipe, target SDK, compiler runtime, Clang resource headers, packaged compiler/native tools and ELF/HEX/BIN outputs. The manifest also contains a fingerprint of the installed CH32 Studio package identity/revision.

The build records input fingerprints before compilation and checks them again before writing the manifest. If the project, selected libraries, SDK, runtime, Clang resources, native tools or app identity changes while compilation is running, the build is invalidated and no flashable manifest is created. The app checks these fingerprints and output hashes again immediately before programming. Manifest formats older than 5 require a fresh build.

The target must separately be identified through WCH-LinkE before the Flash button is enabled. One physical CH32V003F4P6 program/readback/reset/GPIO cycle is user-confirmed on an earlier APK; repeated safety/recovery checks and current-audit-APK regression remain pending. See [hardware notes](HARDWARE.md).
