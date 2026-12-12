# Android-native compiler integration

Android security guidance states that apps targeting API 29+ cannot invoke exec() on executable files placed in the writable app-home directory. Do not copy Linux GCC/Clang executables to filesDir and launch them with ProcessBuilder.

Reference: https://developer.android.com/privacy-and-security/security-best-practices

## Proposed design
Build the CH32-aware compiler as an Android arm64 native library packaged inside the APK. Call compiler and linker entry points in-process through JNI. Headers, linker scripts, startup sources and runtime archives are data files and can be unpacked into app-private storage.

## Candidate
https://github.com/ch32-riscv-ug/ch32rv-toolchain

This fork provides CH32 runtime variants for rv32ec/ilp32e and rv32ec_xwchc/ilp32e and documents clang + lld bare-metal output. Its published host artifacts do not include Android. A custom Android arm64 build and on-device proof are required before adopting it.

## Comparison
xPack GNU RISC-V Embedded GCC 15.2.0-1.1 includes rv32ec/ilp32e but its published Linux ARM64 package requires glibc 2.28+. It is not directly an Android app compiler.
https://xpack-dev-tools.github.io/riscv-none-elf-gcc-xpack/blog/2025/10/23/riscv-none-elf-gcc-v15-2-0-1-released/

## Release gate
The JNI library must load on Android 15, compile/link a known source offline, produce a valid RV32EC/ILP32E ELF and checked HEX/BIN, enforce target memory bounds and pass a clean-install network-disabled test.