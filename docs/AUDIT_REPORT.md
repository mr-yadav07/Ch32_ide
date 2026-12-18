# CH32 Studio — Source audit report

**Repository:** mr-yadav07/Ch32_ide  
**Active PR:** [#7](https://github.com/mr-yadav07/Ch32_ide/pull/7)  
**Branch:** feature/universal-mcu-environments  
**Audit status:** P0 remains in progress. Do not treat the project as release-complete.

## Verified implementation boundary

- CH32V003F4P6 is the only production build-enabled and flash-enabled target.
- Three additional CH32V003 variants and 28 CH32VM00X ordering codes are catalogued, with resources/probe paths. Their production build and flash gates remain disabled.
- Compiler path supports C and assembly, not C++/libc++.
- Project workspace, app-wide library manager, build manifests, compiler packaging, USB programmer and CDC serial paths are implemented in source. Their physical/device coverage is not inferred from source presence.

## Current automated work

Recent changes on this branch:
- SDK downloads now follow redirects manually, enforce credential-free HTTPS at every hop, cap redirects, accept unknown content length while enforcing a streaming size limit, and clean up partial downloads.
- Added JVM tests for HTTPS redirect validation and download size boundaries.
- Added JVM tests for project archive path normalization, traversal and reserved-path rejection.

These changes require successful CI on the exact final branch SHA before they are labelled CI-verified.

## Remaining P0 source/release gates

- Finish MainActivity startup, dialog dismissal, document-picker, lifecycle and accessibility sweep.
- Add adversarial end-to-end project ZIP import/export coverage.
- Add library dependency resolution, rollback, offline cache and corrupt-package regression tests.
- Add firmware manifest freshness, cancellation and input-mutation tests where logic can be isolated from Android services.
- Verify latest compiler-enabled APK contains the intended ARM64 compiler, linker wrapper, runtime archives, Clang resources and notices.
- Decide/add Gradle wrapper and make clean developer builds reproducible.
- Complete release signing configuration, clean-install verification, vendor licence review and checksum publication.
- Reconcile all guides with current implementation and evidence.

## Hardware-only gates

- Install the exact final APK and exercise offline compiler, project ZIP, library and cancellation workflows on the Realme C55 (user task).
- Physical WCH-LinkE mismatch/protection refusal, repeated program/readback/reset, disconnect recovery and CDC UART loopback (hardware task).

## Multi-MCU boundary

VM00X compile/link diagnostics are not equivalent to production firmware support. Do not enable any additional build target until its exact ordering code, SDK/SystemInit, ISA/runtime, linker memory layout and peripheral behaviour are independently validated. Do not enable programming without exact device identification, flash geometry, protection handling, loader and physical readback tests.

See [PROJECT_CONTROL.md](PROJECT_CONTROL.md) for the active checkpoint and evidence labels.
