# CH32 Studio — Evidence-based engineering plan

**Baseline:** 2026-12-12  |  **First device:** Realme C55 / Android arm64  |  **MCU:** CH32V003F4P6  |  **Probe:** WCH-LinkE

## Goal
Ship one reliable vertical slice: edit C → offline compile → produce ELF/HEX/BIN → detect WCH-LinkE over OTG → identify CH32V003F4P6 → program → read back and verify → reset/run.

## Android host execution — verified

An NDK-built Android ARM64 PIE executable is packaged in the APK native-library directory and launched from Android's installed `nativeLibraryDir`. The user installed the test APK on the Realme C55 and confirmed:

```
PASS: APK-bundled ARM64 executable launched from nativeLibraryDir.
CH32_ANDROID_HOST_PROBE_OK
abi=arm64-v8a
android_api=26
compiler=Android_NDK_Clang
```

This proves the app can launch APK-bundled ARM64 native command-line tools on the actual phone. It does not prove that Clang/LLD have been ported yet.

## Compiler candidate and next proof

The selected candidate is [ch32rv-toolchain](https://github.com/ch32-riscv-ug/ch32rv-toolchain), a CH32-aware LLVM/Clang + LLD toolchain. Its published README confirms RV32EC/ILP32E and RV32EC_XWCHC/ILP32E runtimes for CH32V003-class devices, and documents clang + lld + llvm-objcopy use. Published host binaries are Linux/glibc, macOS or Windows; they are not Android binaries.

Build Android-Bionic ARM64 host tools with the Android NDK on CI/build infrastructure, not on the phone. The generated firmware remains RV32EC/ILP32E bare-metal RISC-V. Pin the exact fork commit, LLVM revision, patches, NDK, build flags and dependency checksums.

### Compiler go/no-go tests
1. [x] APK-bundled ARM64 host executable launches on the Realme C55.
2. [ ] Android-native clang launches and prints its version.
3. [ ] Compile and link an offline RV32EC/ILP32E C program.
4. [ ] Validate output ELF as 32-bit RISC-V RV32EC / ILP32E.
5. [ ] Generate HEX/BIN and verify addresses and lengths.
6. [ ] Check image fits 16 KB Flash and 2 KB SRAM.
7. [ ] Repeat after clean install with network disabled.

## Target SDK package
Pin startup/vector code, linker script, headers, runtime/builtins, GPIO/timer/UART examples, license texts and source revisions. Do not claim examples compile until they pass tests.

## WCH-LinkE Android path
The current screenshot showed no USB device. This is expected if the programmer is not connected through a working OTG adapter; it is not yet evidence of a USB integration defect.

Next sequence:
1. Connect WCH-LinkE to the phone using a USB-C OTG adapter/cable.
2. Tap **Scan USB** and record the device name, VID/PID and interface details.
3. Implement Android USB permission and pass the open connection file descriptor to native transport.
4. Identify the target before erase/program.
5. Program and read back verify before reporting success.

Reference implementations to inspect: [minichlink](https://github.com/cnlohr/ch32fun/tree/master/minichlink) and [wlink](https://github.com/ch32-rs/wlink). Validate exact versions and licenses before reuse.

## Milestones
### M1 — Android-native compiler
- [x] Host executable packaging and on-device execution proof.
- [ ] Android-Bionic clang / LLD / objcopy built and launched.
- [ ] Offline RV32EC/ILP32E compile, link and image generation.
- [ ] Flash/RAM boundary validation.

### M2 — CH32V003 support package
- [ ] Pin startup, vector table, linker script, headers and runtime.
- [ ] Compile GPIO blink, timer interrupt and UART examples.
- [ ] Enforce Flash/RAM overflow checks.

### M3 — WCH-LinkE integration
- [ ] Android USB permission and descriptor flow works.
- [ ] Physical F4P6 ID read and matched.
- [ ] Erase/program/readback verify/reset works repeatedly.

### M4 — usable IDE and release
- [ ] Project management, editor, diagnostics and build state machine.
- [ ] Offline clean install and physical flash tests.
- [ ] Third-party notices, checksums and signed APK.
