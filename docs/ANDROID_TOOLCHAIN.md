# Android-native host tools

## Verified execution model

The app packages native Android code inside the APK under `lib/arm64-v8a/`. Android extracts it into `ApplicationInfo.nativeLibraryDir`. CH32 Studio launches only APK-bundled executables from that installed app-code directory; it does not copy executables into writable app storage.

The first NDK-built ARM64 PIE probe has now been installed and run successfully on the user's Realme C55. The app output confirmed:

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
2. [ ] Android-Bionic clang launches on the same phone and prints its version.
3. [ ] Compile and link an offline RV32EC/ILP32E C sample.
4. [ ] Generate ELF, HEX and BIN; validate ELF class, machine, ABI and output addresses.
5. [ ] Check the image against CH32V003F4P6 limits: 16 KB Flash / 2 KB SRAM.
6. [ ] Repeat after clean install with network disabled.

If the packaged executable route fails for a later compiler binary, investigate dependencies and linker behavior first. APK-packaged JNI compiler entry points remain the fallback. Never execute binaries copied into writable app storage.
