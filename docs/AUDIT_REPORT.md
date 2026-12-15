# CH32 Studio — Source audit report

**Source checkpoint:** `4597197ffc197257a593eb82f19d1c7e21aad66f`  
**PR:** [#6](https://github.com/mr-yadav07/Ch32_ide/pull/6)  
**Audit status:** P0 remains in progress. This report is not a claim that the complete app or release has been finished.

## Verified product boundary

Only **CH32V003F4P6** is currently build-enabled and flash-enabled. The implemented compiler path builds C and assembly sources for RV32EC/ILP32E. No CH32V004 or other WCH MCU backend is enabled. Library compatibility metadata and selector entries must not be confused with a compiler/programmer backend.

## Source areas inspected

| Area | Inspected paths | Remaining evidence/gaps |
|---|---|---|
| Main UI and workflows | `MainActivity.kt`, `LibraryManagerScreen.kt` | Remaining dialogs, picker, accessibility and lifecycle sweep; current-phone regression |
| Compiler/build | `ToolchainRunner.kt`, toolchain scripts, SDK/linker files | Compiler-enabled APK workflow on exact head; race/cancellation and clean-install tests |
| Project filesystem | `ProjectWorkspace.kt` | Adversarial ZIP/path and error-path tests |
| Libraries | `LibraryManager.kt`, registry, offline assets | Dependency rollback/corrupt archive/offline cache regression tests |
| USB and serial | `UsbProbeRepository.kt`, `WchLinkSerialTransport.kt` | Physical CDC RX/TX loopback and detach/reconnect |
| Programmer | `WchLinkEProgrammer.kt` | Repeated physical protection/mismatch/program/readback/reset/recovery tests |
| MCU target gate | `McuTargetProfiles.kt`, linker and SDK | Additional MCU backend research/implementation |
| Android packaging | Manifest, Gradle, CI workflows, native scripts | Wrapper decision, release build/signing and licence review |

## Defects corrected in this audit series

1. USB model mismatch: repository device discovery returns `DeviceInfo`; UI state now uses that type consistently.
2. Editor and operation lifecycle: save/import, USB scan/identify, serial connect and library actions clean up busy state after errors/cancellation.
3. Project import: failures while reading imported metadata, entries or root source no longer escape as an unhandled UI coroutine failure.
4. Library ZIP safety: total archive entries include directories; directory paths are normalized; duplicate, traversal, absolute, backslash and NUL paths are rejected; path tests are present.
5. Library search: catalogue version is included in search matching.
6. Toolchain race: native host-probe/self-check and project build are mutually exclusive, preventing a shared compiler/runtime install or process state from being modified concurrently.
7. CI trigger coverage: compiler-enabled APK workflow validates PRs targeting the integration branch; static guards now verify this trigger contract.

## Current CI evidence for checkpoint SHA

- Static safety guard: passed.
- JVM unit tests: passed.
- Android ARM64 host-probe build: passed.
- Android debug APK build: passed.
- Debug APK artifact [16885749691](https://github.com/mr-yadav07/Ch32_ide/actions/runs/49553811150): 16,187,631 bytes; SHA-256 `0819af8a611a1f3d379ccfdbc052b85552d89b2a6c09742812c42693a32d1058`.
- Compiler-enabled workflow [49553811137](https://github.com/mr-yadav07/Ch32_ide/actions/runs/49553811137): still compiling the Android Bionic CH32-aware compiler at last check. No compiler-enabled APK is counted as passed until packaging, runtime inspection and artifact upload all complete.

CI does not prove installation on a phone, WCH-LinkE communication, UART loopback or physical Flash behaviour.

## Remaining acceptance gates

- [ ] Finish remaining MainActivity dialog/document-picker/lifecycle/accessibility sweep.
- [ ] Add adversarial project ZIP/path and library dependency/rollback/corrupt-package tests.
- [ ] Add build manifest freshness/cancellation/input mutation tests where feasible.
- [ ] Complete compiler-enabled APK workflow on the exact final SHA.
- [ ] Decide/add Gradle wrapper; repository currently has no wrapper and CI installs Gradle 8.9.
- [ ] Build and inspect release variant; complete signing and redistribution/licence review.
- [ ] Install exact APK on Realme C55 and repeat offline compiler, workspace and library workflows.
- [ ] Physical WCH-LinkE safety/recovery suite and CDC serial loopback.
- [ ] Implement additional MCUs only after exact ordering-code SDK, ABI, linker, device ID, flash algorithm and protection gates are satisfied.

See [PROJECT_CONTROL.md](PROJECT_CONTROL.md) for the active plan and session recovery rules. Do not mark P0, P1 or multi-MCU support complete while the relevant gates remain open.
