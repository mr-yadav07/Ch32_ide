# CH32 Studio — Source audit report

**Repository:** mr-yadav07/Ch32_ide  
**Active PR:** [#7](https://github.com/mr-yadav07/Ch32_ide/pull/7)  
**Branch:** feature/universal-mcu-environments  
**Audit status:** P0 remains in progress. Do not treat the project as release-complete.

## Verified implementation boundary

- All 32 registered CH32V003/CH32VM00X ordering codes have build profiles and are included in the target compile/link validation.
- CH32V003F4P6 is the only programmer-enabled target; the other 31 remain build-only.
- Project compiler path supports C and assembly, not C++/libc++.
- Project workspace, library manager, MCU resource installer, build manifests, compiler packaging, USB programmer and CDC serial paths are implemented in source.
- Source implementation, JVM tests, CI, APK production, phone testing and physical hardware evidence remain separate claims.

## New regression coverage in the current work

- Dependency-first library installation order, shared dependency de-duplication, missing dependencies and cycles.
- Credential-free HTTPS library download redirects.
- Library file SHA-256 verification.
- Firmware manifest comparison for missing or modified project/library/build/compiler/toolchain fields.
- Build-input fingerprint comparison for project, library, SDK, runtime, resources, native tools and Studio.
- Build cancellation-token lifecycle and target-specific linker-script generation across every build-only profile.

The latest changes must pass CI on their exact final branch SHA before being labelled CI-verified.

## Remaining P0 software/repository gates

- Complete MainActivity startup, dialog dismissal, document-picker, lifecycle and accessibility sweep.
- Add offline catalogue/cache fallback and corrupt-package integration tests.
- Add isolated firmware build-cancellation and mid-build input-mutation tests.
- Complete latest-head Android and compiler-enabled workflows and inspect both APK artifacts, compiler/linker wrapper, runtime archives, Clang resources and notices.
- Decide/add a checked-in Gradle wrapper and verify clean developer builds.
- Complete source-to-documentation and stacked-PR integration review.
- Complete vendor licence/redistribution review, signed release configuration, clean-install validation and checksum publication.

## Hardware-only gates

- Install the exact final APK and exercise offline compiler, project ZIP, library and cancellation workflows on the Realme C55 (user task).
- Physical WCH-LinkE wrong-target/protection refusal, repeated program/readback/reset, disconnect recovery and CDC UART loopback (hardware task).

## Multi-MCU boundary

The current build matrix is not a programmer support matrix. Keep every target except CH32V003F4P6 programmer-disabled until exact ordering-code identity, flash geometry, protection handling, loader behaviour and physical readback are validated.

See [PROJECT_CONTROL.md](PROJECT_CONTROL.md) for the active checkpoint and evidence labels.
