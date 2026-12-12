# Android-native host tools

## Supported execution model

Android security guidance says an app targeting API 29 or later cannot invoke exec() on executables in its writable app home directory. It also explicitly allows binary code embedded in the APK. This distinction is important: do not copy a compiler to filesDir, cacheDir or external storage and try to execute it.

Reference: https://developer.android.com/privacy-and-security/security-best-practices (Executing files from the writable app home directory).

## Preferred implementation

Build command-line host tools as Android arm64-v8a ELF PIE executables against Android Bionic using the Android NDK. Package each executable as an APK native-library entry under:

`app/src/main/jniLibs/arm64-v8a/lib<tool-name>.so`

Set `android:extractNativeLibs="true"` and `jniLibs.useLegacyPackaging = true`. After install, Android exposes the extracted APK-bundled code under `ApplicationInfo.nativeLibraryDir`. Launch only from that read-only installed app-code directory. Never copy those executable files into writable app storage.

This is different from using a Linux ARM64/glibc binary. The host executable must be linked for Android/Bionic and its minimum API level must match the app. The CH32 compiler target is still RV32EC/ILP32E; the Android host ABI is arm64-v8a.

Official references:
- Android security execution restriction: https://developer.android.com/privacy-and-security/security-best-practices
- Android ABI / nativeLibraryDir packaging: https://developer.android.com/ndk/guides/abis
- Android NDK cross toolchains: https://developer.android.com/ndk/guides/other_build_systems
- LLVM cross-compiling LLVM: https://llvm.org/docs/HowToCrossCompileLLVM.html

## Current feasibility probe

The repository now builds a small Android arm64 PIE executable named `libch32-host-probe.so`, packages it in the APK native library directory and exposes a **Run native test** action. The test must be performed on the actual Realme C55. CI verifies its ELF architecture/interpreter and checks the APK contains the expected entry; CI cannot prove execution on the phone.

## RISC-V toolchain build

The preferred compiler candidate is the CH32-aware `ch32rv-toolchain` LLVM/Clang fork:
https://github.com/ch32-riscv-ug/ch32rv-toolchain

It includes RV32EC/ILP32E and RV32EC_XWCHC/ILP32E target runtimes. Its currently published host archives do not include Android; the Linux ARM64 archive is glibc-based and is not suitable for direct execution on Android.

Build a dedicated Android arm64 host-toolchain with the NDK. LLVM documents cross-compiling its host tools and providing native tablegen tools via `LLVM_NATIVE_TOOL_DIR` / `LLVM_TABLEGEN`. Keep the CH32 patches from the selected fork and pin one LLVM revision across clang, lld, objcopy and target runtimes.

Initial command set to package:
- clang (C frontend/compiler driver)
- ld.lld (linker, or a validated bundled driver arrangement)
- llvm-objcopy (Intel HEX and raw BIN output)
- llvm-size / llvm-readelf (memory and ELF validation)

All dynamic dependencies (including any required libc++ shared runtime) must be included in the APK native-library directory and resolved there. Use `$ORIGIN` RUNPATH only after validating Android linker behavior on the minimum supported API. Avoid depending on host glibc or external applications.

## Acceptance gates

1. The host probe launches on Android 15 / arm64-v8a from `nativeLibraryDir`.
2. A pinned Android-native clang executable launches from the same installed directory.
3. Compile and link an offline RV32EC/ILP32E sample and validate ELF class, machine, ABI and target flags.
4. Generate HEX/BIN and compare address/size boundaries against ELF/map output.
5. Verify flash and RAM usage against the CH32V003F4P6 memory map (16 KB Flash / 2 KB SRAM).
6. Repeat after clean install with network disabled.

If the nativeLibraryDir process route is blocked by an OEM build or proves unreliable, use an APK-packaged JNI compiler library as the fallback. Do not revert to binaries extracted into writable storage.