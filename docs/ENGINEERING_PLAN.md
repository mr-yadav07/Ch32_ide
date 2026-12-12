# CH32 Studio — Evidence-based engineering plan

**Baseline:** 2026-12-12  |  **First device:** Realme C55 / Android arm64  |  **MCU:** CH32V003F4P6  |  **Probe:** WCH-LinkE

## Goal
Ship one reliable vertical slice first: edit C → offline compile → produce ELF/HEX/BIN → detect WCH-LinkE over OTG → identify CH32V003F4P6 → program → read back and verify → reset/run.
No cloud compiler, no required third-party IDE, and no runtime download. Add more chips and advanced IDE features only after this path passes real-device tests.

## Verified hardware facts
- CH32V003 uses QingKe V2A / RV32EC; F4P6 has 16 KB Flash, 2 KB SRAM, up to 48 MHz and 18 GPIO.
- CH32V003 debug/programming is one-wire SDI on PD1/SWDIO; there is no separate SWCLK signal for this target.
- WCH documents WCH-LinkE as a RISC-V probe and lists CH32V003 support.

References: https://ch32-riscv-ug.github.io/CH32V003/ and https://www.olimex.com/Products/RISC-V/WCH/WCH-LinkE/resources/WCH-LinkUserManual.PDF

## Critical architecture correction: compiler must run in-process
Android security guidance says apps targeting API 29+ cannot execute a binary copied into their writable app-home directory. The current ProcessBuilder runner is therefore not a release solution.
Reference: https://developer.android.com/privacy-and-security/security-best-practices

### Compiler options researched
**xPack GNU RISC-V Embedded GCC 15.2.0-1.1** explicitly ships the rv32ec/ilp32e multilib. Its published Linux ARM64 package requires glibc 2.28+, so it is not a drop-in Android/Bionic binary.
Reference: https://xpack-dev-tools.github.io/riscv-none-elf-gcc-xpack/blog/2025/10/23/riscv-none-elf-gcc-v15-2-0-1-released/

**ch32rv-toolchain** is a CH32-aware LLVM/Clang fork. It provides rv32ec/ilp32e and rv32ec_xwchc/ilp32e runtime variants and documents clang + lld bare-metal builds. Published hosts currently include Linux glibc, macOS and Windows, not Android. It also warns it is not a drop-in GCC replacement for ch32fun projects.
Reference: https://github.com/ch32-riscv-ug/ch32rv-toolchain

**Recommended proof-of-concept:** build the CH32-aware LLVM toolchain for Android arm64 and integrate compiler/linker entry points into an APK-packaged JNI shared library. Store headers, startup sources, linker scripts and runtime archives as non-executable data assets. This is a proposal to validate, not an existing Android compiler.

### Compiler go/no-go tests
1. JNI library loads on the Realme C55 running Android 15.
2. Compile and link a simple C program entirely offline.
3. Validate the output ELF as 32-bit RISC-V RV32EC / ILP32E.
4. Confirm WCH XW extension flags against the exact core/toolchain before enabling them.
5. Generate HEX and BIN; check addresses and lengths against ELF and map output.
6. Check the image fits 16 KB Flash and 2 KB SRAM.
7. Repeat after clean install with network disabled.
If this fails, stop editor feature work and evaluate an Android-native GCC build or another in-process route. Do not return to ProcessBuilder on extracted Linux binaries.

## Target SDK package
Pin a complete CH32V003F4P6 package: compiler version and flags, startup/vector code, linker script, device headers, runtime/builtins, GPIO/timer/UART examples, license texts and source revisions. Preserve the existing WCH-header direction where redistribution rights permit; evaluate MIT-licensed ch32fun as an optional framework. Do not claim all WCH EVT examples compile until they pass tests.
References: https://github.com/sw/ch32v003fun and https://github.com/basilhussain/ch32v003-startup

## WCH-LinkE Android path
**Reference code:** minichlink is a compact C/libusb implementation documenting WCH-LinkE and CH32V003. wlink is a newer Rust implementation with documented CH32V003F4P6 and WCH-LinkE flash logs, but its README says it is still under development and not production-ready. Use minichlink as the initial port candidate and wlink as a protocol/reference test oracle; inspect exact revisions and licenses before reusing code.
References: https://github.com/cnlohr/ch32fun/tree/master/minichlink and https://github.com/ch32-rs/wlink

**Android USB sequence:**
1. Android UsbManager enumerates the device and asks the user for permission.
2. Open the selected UsbDeviceConnection and keep it alive during the session.
3. Pass its native file descriptor to JNI.
4. Use libusb 1.0.24+ and the documented Android file-descriptor integration path (libusb_wrap_sys_device where appropriate).
5. Verify interface/endpoints and RISC-V mode using the actual physical WCH-LinkE descriptors.
6. Identify the chip before any destructive command.
7. Program, read back and verify the flashed image before reporting success.

References: https://developer.android.com/reference/android/hardware/usb/UsbDeviceConnection and https://github.com/libusb/libusb/wiki/Android

Do not rely on one hard-coded VID/PID as the only detector. Record actual descriptors, interface numbers, endpoint directions/types and firmware revision from the user’s device. Mode switching should be explicit and visible.

## App layers
- Kotlin/Compose: projects, editor, target selection, diagnostics, build output, USB selection and flash progress.
- Storage Access Framework: import/export projects; local private workspace for project data and build intermediates.
- Compiler JNI: APK-packaged Android ARM64 native library, invoked in-process.
- Target package: headers, startup, linker script, runtimes and examples.
- Programmer JNI: Android USB permission/file-descriptor bridge and libusb transport.
- Build state machine: queued, compiling, linking, image generation, ready to flash, connecting, programming, verifying, complete/failed/cancelled.

## Milestones and exit criteria
### M0 — Stable baseline
- [ ] All package and namespace declarations align.
- [ ] Clean Gradle debug build passes from a clean checkout.
- [ ] Gradle wrapper and CI versions are pinned.
- [ ] UI clearly labels compiler and flash as unavailable until implemented.

### M1 — Android-native compiler feasibility (critical path)
- [ ] Build the Android arm64 JNI compiler from pinned source.
- [ ] Compile/link RV32EC / ILP32E on the Realme C55.
- [ ] Generate ELF, HEX, BIN, map and size reports offline.
- [ ] Validate memory bounds and output addresses.
**Gate:** do not build out the editor or programmer UI around an unproven compiler.

### M2 — CH32V003 support package
- [ ] Pin startup, vector table, linker script, headers and runtime.
- [ ] Compile GPIO blink, timer interrupt and UART examples.
- [ ] Enforce flash/RAM overflow checks.

### M3 — WCH-LinkE integration
- [ ] Android USB permission and descriptor flow works on Android 15.
- [ ] Actual WCH-LinkE RISC-V mode is recognized.
- [ ] Physical F4P6 ID is read and matched.
- [ ] Erase/program/readback verify/reset works repeatedly.
**Gate:** never issue erase/program before correct MCU identity and explicit user action.

### M4 — usable IDE
- [ ] Create/open/save projects; editor with line numbers, syntax and diagnostics.
- [ ] Build/cancel/output/HEX export.
- [ ] Select probe, flash, verify and recover from disconnects.
- [ ] Operate offline after installation.

### M5 — release
- [ ] Offline clean install on Realme C55.
- [ ] Physical flash tests and USB disconnect/recovery tests.
- [ ] Third-party notices, checksums and pinned source manifest.
- [ ] Signed APK.

## Test strategy
Every commit: clean Gradle build, Kotlin compilation, native library build and static checks. Compiler tests: known-good and known-bad sources, ELF architecture/ABI, map/image boundaries, memory overflow and repeatable output. USB tests: permission grant/deny, wrong mode, wrong MCU, unplug/replug and multiple probes. Hardware acceptance: at least 20 consecutive program + readback verify + reset cycles on the actual WCH-LinkE and CH32V003F4P6.

## Scope control
Defer multi-chip support, C++, Rust, graphical debugging, code completion, Wi-Fi/cloud and plugin marketplaces. Finish one reliable CH32V003F4P6 vertical slice before generalizing.