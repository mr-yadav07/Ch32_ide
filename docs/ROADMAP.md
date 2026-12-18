# CH32 Studio — Current roadmap

The active evidence checklist lives in [PROJECT_CONTROL.md](PROJECT_CONTROL.md). This roadmap summarizes the current capability boundary.

## M0 — Android project and reproducible build
- [x] Android app project and CI build workflow.
- [x] Static safety guards and JVM unit-test workflow.
- [ ] Add a checked-in Gradle wrapper and verify a clean developer build.
- [ ] Complete source/lifecycle/accessibility audit and remaining regression coverage.
- [ ] Signed release, clean-install validation and checksum publication.

## M1 — Android-hosted compiler
- [x] Android ARM64 Clang/LLD host tools and packaging pipeline.
- [x] CH32V003 RV32EC/ILP32E C/assembly compile path.
- [x] Compiler/runtime/resource packaging checks in CI.
- [ ] Latest-head compiler-enabled workflow and APK artifact verification.
- [ ] Install exact final APK and repeat offline compile on the phone.

## M2 — CH32V003F4P6 target
- [x] WCH startup, SystemInit, RCC, device headers and linker profile.
- [x] 16 KiB Flash / 2 KiB SRAM linker and ELF checks.
- [x] Firmware freshness manifest and pre-flash verification.
- [x] Historical user-confirmed CH32V003F4P6 program/readback/reset/GPIO test.
- [ ] Latest-APK hardware safety and recovery regression.

## M3 — WCH-LinkE and CDC serial
- [x] Android USB permission and WCH-LinkE RV-mode identity path.
- [x] Protection preflight, flash/readback and reset path.
- [x] Separate CDC-ACM serial monitor and command sender.
- [ ] Physical wrong-target/protected-target refusal and repeated flash/readback/reset.
- [ ] Physical disconnect/reconnect and UART loopback at multiple baud rates.

## M4 — IDE workspace and libraries
- [x] Project create/open/edit/save and nested file/folder operations.
- [x] Bounded project ZIP import/export and path-containment checks.
- [x] App-wide offline/online library manager, SHA-256 validation and version pins.
- [x] Target-compatible version selection and dependency-first installation ordering.
- [x] Package staging/rollback safeguards and build-time project/library fingerprints.
- [x] Static archive and restricted linker-flag support.
- [x] JVM tests for archive paths, package transactions, version selection, dependency graphs and download integrity.
- [x] JVM tests for build-input mutation detection, cancellation-token lifecycle and per-target linker-script generation.
- [ ] Offline catalogue/cache fallback and corrupt-package integration regression.
- [ ] Complete MainActivity lifecycle, document-picker, dialog and accessibility audit.
- [ ] Latest APK phone regression (user task).

## M5 — Multi-MCU build environments
- [x] Shared data-driven MCU environment and resource-package registry.
- [x] 32 CH32V003/CH32VM00X ordering-code build profiles.
- [x] CI compile/link matrix for the 28 VM00X targets.
- [x] Separate build/programming gates: only CH32V003F4P6 is programmer-enabled.
- [ ] Cross-check every ordering-code memory profile against the exact datasheet and SDK revision.
- [ ] Physical validation before enabling any additional target's programmer backend.

VM00X compile/link validation authorizes build generation only. It does not prove peripheral behaviour or authorize flashing. CH32F Cortex-M parts require a separate ARM/Thumb backend and are outside this RISC-V target matrix.

## M6 — Release
- [x] Optional signing configuration without committing private key material.
- [ ] Confirm vendor licence/redistribution terms for every bundled component.
- [ ] Signed release APK, certificate verification and SHA-256 checksum.
- [ ] Clean install and complete phone/hardware regression.

**Current state:** substantial IDE, compiler, workspace, library and multi-MCU build functionality is implemented. The project is not release-ready until the remaining software, integration, licence, signing, phone and hardware gates are complete.
