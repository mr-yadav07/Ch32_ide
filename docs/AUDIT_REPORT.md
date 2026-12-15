# CH32 Studio — Source audit report

**Application source checkpoint:** `f80b5528ca0fa1f9e572e2772148242106e5537f`  
**Compiler workflow checkpoint:** `7c4a593314eb6a2c49a9f53c6bb9518f33be2d6f`  
**PR:** [#6](https://github.com/mr-yadav07/Ch32_ide/pull/6)  
**Audit status:** P0 remains in progress. This report is not a claim that the complete app or release has been finished.

## Verified product boundary

Only **CH32V003F4P6** is currently build-enabled and flash-enabled. The implemented compiler path builds C and assembly sources for RV32EC/ILP32E. No CH32V004 or other WCH MCU backend is enabled. Library compatibility metadata and selector entries must not be confused with a compiler/programmer backend.

## Source areas inspected

| Area | Inspected paths | Remaining evidence/gaps |
|---|---|---|
| Main UI and workflows | `MainActivity.kt`, `LibraryManagerScreen.kt` | Remaining startup/dialog/picker/accessibility sweep; latest-phone regression |
| Compiler/build | `ToolchainRunner.kt`, native wrapper, compiler scripts, SDK/linker files | Latest compiler-enabled APK and runtime inspection; release build/signing |
| Project filesystem | `ProjectWorkspace.kt`, archive helpers | Adversarial end-to-end ZIP import/export and filesystem lifecycle tests |
| Libraries | `LibraryManager.kt`, registry, offline assets | Dependency rollback/corrupt archive/offline cache regression tests |
| USB and serial | `UsbProbeRepository.kt`, `WchLinkSerialTransport.kt` | Physical CDC RX/TX loopback and detach/reconnect |
| Programmer | `WchLinkEProgrammer.kt` | Physical mismatch/protection/repeated program/readback/reset/recovery |
| MCU target gate | `McuTargetProfiles.kt`, linker and SDK | Additional MCU backend research/implementation |
| Android packaging | Manifest, Gradle, CI workflows, native scripts | Wrapper decision, release build/signing and licence review |

## Defects corrected in this audit series

1. USB model mismatch: repository device discovery returns `DeviceInfo`; UI state uses that type consistently.
2. Editor/workspace lifecycle: project/file switch, create, rename, delete, project create/import/export and library pin scans run on IO where touched; explicit operations pause autosave.
3. Data-loss prevention: creating a new file saves the current editor buffer first; failed save cancels the switch.
4. Native lifecycle: native compiler processes are terminated when the owning workspace is disposed; host-probe and project build are mutually exclusive.
5. Firmware freshness race: a delayed old freshness check cannot overwrite the result of a newer successful build.
6. USB/serial/library operation busy states are cleaned up on errors/cancellation.
7. Project import fails safely on metadata/tree/source read errors.
8. Project and library ZIP imports cap raw compressed input separately from expanded entry sizes; directories count toward entry limits; duplicate and unsafe paths are rejected.
9. JVM tests cover project archive paths, library archive paths and bounded raw archive input streams.
10. Compiler workflow checks only the latest commit for compiler-affecting changes, so documentation-only PR updates do not cancel or repeat the expensive native compiler build.
11. Third-party notice now distinguishes the Linux archive's target runtime/license assets from the separately built Android Bionic host tools.

## Current CI status

At the last check:
- Compiler workflow preflight passed and the native compiler build was running.
- Android PR build was running.
- No latest compiler-enabled APK artifact had yet been confirmed.

Fetch current PR #6 head, workflow jobs, logs and artifacts before reporting any new status. CI does not prove installation on a phone, WCH-LinkE communication, UART loopback or physical Flash behaviour.

## Remaining acceptance gates

- [ ] Finish remaining MainActivity startup/dialog/document-picker/accessibility sweep.
- [ ] Add adversarial end-to-end project ZIP import/export tests and library dependency/rollback/corrupt-package tests.
- [ ] Add build-manifest freshness/cancellation/input-mutation tests where logic can be extracted from Android services.
- [ ] Complete compiler-enabled APK workflow and inspect compiler/runtime packaging on the latest code SHA.
- [ ] Decide/add Gradle wrapper; repository currently has no wrapper and CI installs Gradle 8.9.
- [ ] Build and inspect release variant; complete signing and redistribution/licence review.
- [ ] Install exact APK on Realme C55 and repeat offline compiler, workspace and library workflows.
- [ ] Physical WCH-LinkE safety/recovery suite and CDC serial loopback.
- [ ] Implement additional MCUs only after exact ordering-code SDK, ABI, linker, device ID, flash algorithm and protection gates are satisfied.

See [PROJECT_CONTROL.md](PROJECT_CONTROL.md) for the active plan and session recovery rules. Do not mark P0, P1 or multi-MCU support complete while the relevant gates remain open.
