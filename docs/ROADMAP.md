# Engineering roadmap

See [ENGINEERING_PLAN.md](ENGINEERING_PLAN.md) for evidence and exit criteria, [TECHNICAL_DECISIONS.md](TECHNICAL_DECISIONS.md) for architecture decisions, [ANDROID_TOOLCHAIN.md](ANDROID_TOOLCHAIN.md) for the compiler port, and [AUDIT_REPORT.md](AUDIT_REPORT.md) for the latest audit.

## M0 — Reproducible Android baseline
- [x] Align Kotlin package and Android namespace.
- [x] Build the Android debug APK in CI.
- [ ] Add and pin the Gradle wrapper so local builds do not depend on a globally installed Gradle.
- [ ] Add automated Kotlin unit tests for project, library and build-manifest behaviour.

## M1 — Android-native compiler
- [x] Build and package Android ARM64 compiler, linker, objcopy, size and readelf tools.
- [x] Package and verify the RV32EC / ILP32E Clang runtime in the compiler-enabled APK.
- [x] Launch the compiler on the Realme C55 and perform an offline RV32EC / ILP32E compile/link.
- [x] Generate and verify ELF, Intel HEX, BIN, map and memory report on the phone.
- [x] Verify compiler/runtime packaging with GitHub Actions.
- [ ] Run an automated on-device compiler smoke test from a clean APK install after each release.

## M2 — CH32V003F4P6 target
- [x] Pin startup, vector table, SystemInit, RCC driver, device headers, linker script and runtime.
- [x] Enforce 16 KB Flash and 2 KB SRAM linker limits.
- [x] Compile and link project C/assembly source plus compatible C library sources.
- [x] User-confirmed CH32V003 firmware execution on physical hardware.
- [ ] Add maintained GPIO, timer and UART example projects and regression tests.

## M3 — WCH-LinkE programmer
- [x] USB permission and WCH-LinkE RV-mode descriptor validation.
- [x] Identify CH32V003F4P6 and enforce exact chip-ID matching.
- [x] Require protection queries to report unprotected; never auto-unprotect.
- [x] Explicit flash confirmation, byte-for-byte readback and reset/run.
- [x] One physical CH32V003F4P6 flash/readback/GPIO cycle confirmed by the user.
- [ ] Repeat protection-abort, mismatch, disconnect/reconnect and recovery tests on hardware.
- [ ] Physically verify CDC serial loopback and UART command flow.

## M4 — IDE, project workspace and libraries
- [x] Project create/open/save, nested files and folders, rename/delete and ZIP import/export.
- [x] Offline library bundle, online HTTPS catalogue, ZIP import and SHA-256 verification.
- [x] Dependency-aware install/uninstall and target compatibility checks.
- [x] App-wide library storage with one selected version per package ID at build time.
- [x] Per-project library version pins, static archive inputs and allowlisted linker flags.
- [x] Build cancellation, live console, diagnostics and source/output integrity checks.
- [ ] Pass the new audit-branch Android and compiler-enabled CI workflows.
- [ ] Complete on-device regression tests for projects, ZIPs, online/offline installs, build settings and cancellation.

## M5 — Additional MCU families
- [ ] Add independently verified compiler/ABI/runtime profiles.
- [ ] Package each target's headers, startup, system sources, linker script and memory map after confirming redistribution rights.
- [ ] Add device-ID, flash geometry, protection and loader profiles for each MCU.
- [ ] Keep flashing disabled until each target passes physical program/readback/reset tests.
- [ ] First candidate matrix: CH32V006K8, CH32X035G8U, CH32V103R8T6, CH32V203C8T6, CH32V307VCT6 and CH32L103C8T6.

## M6 — Release
- [ ] Verify offline clean install and phone regression.
- [ ] Complete license/attribution and redistribution review for every bundled third-party component.
- [ ] Produce a signed release APK, record SHA-256 and verify installation.
- [ ] Final USB disconnect/recovery and physical target matrix test.

A milestone is complete only when its exit criteria pass. CI packaging success is not evidence of physical programmer validation.
