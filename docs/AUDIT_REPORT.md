# CH32 Studio — Focused source audit and remaining release gates

**Review checkpoint:** 2026-12-15  
**Branch:** `audit/deep-completion`  
**Source checkpoint:** `f1a0deadb3cf41e00dde9dbc1572765d4eb02e3a` (subsequent commits to the current head are documentation-only).  
**Audit status:** P0 is still in progress. This file records inspected code and fixes; it is not a claim that every app path or release gate has been completed.

## Executive status

CH32 Studio currently has one supported end-to-end target: **CH32V003F4P6**. The repository contains compiler/build, WCH-LinkE programming, CDC serial, workspace and library-manager implementations. The user previously confirmed an offline compiler run and one physical WCH-LinkE program/readback/reset/GPIO cycle on a Realme C55.

The latest audit-branch source has not yet been revalidated on the phone. Current CI status must be read from GitHub for the exact commit, not copied from an earlier PR description. Multi-MCU backends, physical CDC loopback, repeated USB recovery and signed release remain unfinished.

## Scope actually inspected

| Area | Review depth | Remaining work |
|---|---|---|
| `MainActivity.kt` editor/build/flash/serial state and major dialogs | Core flows reviewed; USB/editor/library busy-state cleanup hardened; project-import result handling made fail-safe | Finish remaining dialogs/document-picker/lifecycle sweep and device validation |
| `ToolchainRunner.kt` compiler pipeline, cancellation, manifest and toolchain install | Core build/verification paths and format-5 manifest reviewed | Current-head CI, race tests and clean-install test |
| `UsbProbeRepository.kt` | Permission callback, per-device actions and detach handling inspected | Physical multi-device permission and reconnect testing |
| `WchLinkSerialTransport.kt` | Descriptor discovery and synchronized USB session operations inspected | Physical RX/TX loopback and baud-rate testing |
| `WchLinkEProgrammer.kt` | Target/protection/flash/readback/reset path inspected | Repeat hardware safety/recovery suite |
| `ProjectWorkspace.kt` | Path containment, metadata, file operations and bounded ZIP paths reviewed | Adversarial ZIP/concurrency/error-path JVM tests |
| `LibraryManager.kt` | Version resolution, HTTPS/checksum, staging/rollback and dependency flows reviewed; directory-entry limit and pure path validation added | Broader dependency/rollback/corrupt-package/offline regression tests |
| `LibraryManagerScreen.kt` | Reviewed; catalogue-version search corrected | Full interaction/accessibility/state sweep |
| Gradle/manifest/CI/build scripts and release packaging | Main configuration and CI workflows inspected | Gradle wrapper decision, full release/signing/licence audit |

## Source defects found and corrections made

1. **Permission broadcasts could collide across USB devices.** The old permission action was shared. A receiver could consume another device's response before its own callback. Permission actions are now device-specific; unrelated broadcasts are ignored, and permission is rechecked before success is reported.

2. **USB unplug was not separately represented from an idle serial read.** A detach receiver is registered for the active serial device. On detach, the app clears stale target/session state, closes the serial session and refreshes the device list. The receiver is unregistered when the observing session ends.

3. **CDC read/write/close could race on one USB connection.** Serial session operations are synchronized, so polling, command writes, line coding and close do not concurrently use the same connection.

4. **Reset failure was reported as full Flash success.** A successful program/readback followed by failed MCU reset now returns an overall failure with an explicit message. It does not hide the fact that the bytes may already have been programmed.

5. **Firmware manifest omitted compiler resource headers and app revision.** Manifest format 5 includes Clang resource headers and a CH32 Studio package fingerprint. Older manifests require a rebuild.

6. **Inputs could change during compilation.** Project, selected library, SDK, runtime, Clang resource, native tool and app fingerprints are captured before compilation and compared again before manifest creation. A mismatch invalidates the build; no flashable manifest is written.

7. **Toolchain replacement could delete a working install before the new one was committed.** Installation now stages the new data, preserves the previous copy as a backup and attempts rollback on failure. Recovery checks for a complete verified backup if the active toolchain is missing or incomplete.

8. **Editor writes and project switches could race auto-save.** Editor writes are serialized. Workspace mutation controls and source editing are disabled during build/flash; build start is disabled while a library operation is active.

9. **Unreadable/oversized source could be represented as an empty string.** Main source loading now exposes success/failure separately. Failed loads disable editing/build/auto-save for that entry, so an empty fallback cannot silently replace the original file. Source document import is bounded to the editor's 2 MiB limit.

10. **A project file could be deleted before recent editor text was persisted.** Delete now attempts to save the active file first and cancels deletion if saving fails. New C/header templates now contain actual line breaks.

11. **Online library redirects were delegated to automatic redirect handling.** Downloads now follow redirects manually, accept HTTPS destinations only and enforce a five-redirect limit. Catalogue cache replacement uses atomic file move.

12. **USB model refactor left stale UI state types.** USB enumeration returned `DeviceInfo` wrappers while Compose state still expected raw `UsbDevice`. The declarations were aligned so the Hardware screen and refresh callbacks use the same model.

13. **Unexpected IO failures could leave operation indicators stuck.** Source import/save, USB scan/target identification and library operations now use cleanup paths that reset busy state in `finally`; cancellation is rethrown rather than treated as an ordinary operation error. Project import's post-validation state preparation is contained in the failure result.

14. **Library ZIP directory entries were unbounded and not included in duplicate-path checks.** Imports now cap total ZIP entries (files plus folders) at 1,024, normalize directory trailing slashes, reject duplicate file/directory paths and reject NUL, backslash, absolute and traversal paths. A pure path validator has JVM regression tests.

15. **Library catalogue version was omitted from the search predicate.** Library search now matches installed and catalogue versions.

These are source changes. They are not automatically equivalent to unit-test, CI, APK or physical-device proof.

## Current implementation boundary

- Only CH32V003F4P6 is build-enabled and flash-enabled.
- Project build handles C and assembly source files; C++ runtime/project builds are not enabled.
- Workspace text editing is limited to 2 MiB per file. Project ZIP import/export is limited to 512 files, 16 MiB per file and 64 MiB aggregate.
- User library ZIP import is limited to 256 payload files plus manifest, 1,024 total ZIP entries including folders, 8 MiB per file and 32 MiB aggregate.
- Static archives must be project-local `.a` files; linker flags are restricted to the approved symbol wrap/undefined allowlist.
- CDC interface discovery is implemented; physical UART RX/TX loopback is not established.
- One earlier physical WCH-LinkE flash cycle was user-confirmed. Repeated protection, wrong-target, mismatch and disconnect/recovery validation remains pending.
- No signed release APK is published.

## Multi-MCU status

**Not implemented.** A target selector entry, CPU architecture string or compiler flag is not enough. Each exact ordering code needs its SDK/startup/peripheral sources, compiler ABI/runtime, linker memory map, ELF validation and separate programmer/device-ID/flash/protection profile. The current single-target guard in CI must remain active until each target passes its own gates.

## Validation status

Earlier baseline evidence:
- Android build, JVM tests and a debug APK passed on code commit `3f20b4fcac0e08d23aec5545ee135b03bd7e6a97` (workflow [49547092347](https://github.com/mr-yadav07/Ch32_ide/actions/runs/49547092347)).
- That artifact is 16,178,901 bytes with SHA-256 `2de0933671861f4c6cf5030f36010728d564d9518a0aeb26a3c31d994321dfff`; it predates subsequent UI lifecycle and library ZIP hardening and is not the latest APK.
- The user confirmed offline compiler use and one physical CH32V003F4P6 flash/readback/reset/GPIO cycle on earlier APKs.

The latest source checkpoint is `f1a0deadb3cf41e00dde9dbc1572765d4eb02e3`; its Android workflow was still running and compiler-enabled workflow pending at the last check. Re-fetch both for the latest branch head before claiming current CI verification. The documentation-only commits after this source checkpoint do not change the tested source tree.

Current verification must include:
- Android debug build, static invariants and JVM tests.
- Compiler-enabled Android APK/toolchain build and package inspection.
- RISC-V target compile/link probe.
- Exact artifact SHA and commit association.

No CI pass should be inferred from a run that was cancelled, is still running, or targets another commit.

## Remaining acceptance gates

- [ ] Complete P0 source audit of remaining UI, project/library edge paths, build scripts and all release workflows.
- [ ] Latest-head Android debug build and JVM tests pass.
- [ ] Latest-head compiler-enabled APK workflow passes and artifact is present.
- [ ] Install the exact APK on Realme C55; repeat offline compile and editor/workspace/library workflows.
- [ ] Physical CDC serial loopback at multiple baud rates.
- [ ] Repeat WCH-LinkE wrong-target, protected-target, flash/readback/reset and disconnect/recovery tests.
- [ ] Validate clean install, Android permissions/lifecycle and signed release package.
- [ ] Complete licence/redistribution review for bundled and future vendor code.
- [ ] Add additional MCU backends separately; none are part of current support.

**Do not call the project complete or multi-MCU capable until the relevant gates have passed.**
