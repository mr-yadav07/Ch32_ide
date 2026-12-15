# CH32 Studio — Current roadmap

The active plan and evidence checklist are maintained in [PROJECT_CONTROL.md](PROJECT_CONTROL.md). This roadmap summarizes capability boundaries; it is not an independent completion claim.

## M0 — Android project and reproducible build
- [x] Android app project and debug build workflow.
- [x] Static safety guards and JVM unit-test workflow.
- [ ] Add Gradle wrapper (currently CI installs Gradle 8.9 directly).
- [ ] Add broad project/library/build-manifest regression tests.
- [ ] Release-variant build, signing and clean-install validation.

## M1 — Android-hosted compiler
- [x] Android ARM64 host probe and Clang/LLD/objcopy toolchain build pipeline.
- [x] CH32V003 RV32EC/ILP32E C/assembly compile path in source.
- [x] Historical user-confirmed offline compiler run on Realme C55.
- [ ] Latest compiler-enabled APK pipeline must pass on the current final SHA.
- [ ] Repeat exact latest APK install and offline compile on phone.

## M2 — CH32V003F4P6 target
- [x] Target profile, WCH startup/SystemInit/RCC, headers and linker script.
- [x] 16 KiB Flash / 2 KiB SRAM linker and ELF checks.
- [x] Firmware freshness manifest and pre-flash verification.
- [x] Historical user-confirmed target program/readback/reset/GPIO test.
- [ ] Repeat complete hardware safety and recovery suite on latest APK.

## M3 — WCH-LinkE and CDC serial
- [x] USB permission and WCH-LinkE RV-mode target identification source path.
- [x] Protection preflight, flash/readback and reset source path.
- [x] Separate CDC-ACM serial console and command sender source path.
- [ ] Physical wrong-target/protected-target refusal and repeated flash/readback/reset.
- [ ] Physical unplug/reconnect and CDC UART loopback at multiple baud rates.

## M4 — IDE workspace and libraries
- [x] Project create/open/edit/save and nested file/folder operations.
- [x] Bounded project ZIP import/export and path containment.
- [x] App-wide offline/online libraries, checksums and dependency handling.
- [x] Per-project version pins, project-local static archives and restricted linker flags.
- [x] Build cancellation, live output and diagnostics.
- [ ] Broader adversarial ZIP, dependency, rollback and lifecycle tests.
- [ ] Latest APK phone regression.

## M5 — Multi-MCU support
- [x] Initial CH32V004F6P1 research: 32 KB Flash / 6 KB SRAM, QingKe V2C, upstream SDK/header/linker caveats recorded.
- [ ] Shared data-driven target registry and isolated backend profiles.
- [ ] Exact SDK/compiler ABI/runtime/linker and memory validation for each candidate.
- [ ] Dedicated programmer device-ID, flash geometry, protection and loader profile.
- [ ] Physical program/readback/reset validation for each exact ordering code.

**Current status:** CH32V003F4P6 only. CH32V004F6P1 is a researched candidate, not an implemented target. CH32V004 and all other MCU candidates remain unsupported until their individual gates pass.

## M6 — Release
- [ ] Licence/redistribution audit for every bundled third-party component.
- [ ] Signed release APK and recorded checksum.
- [ ] Clean install and complete phone/hardware regression.
