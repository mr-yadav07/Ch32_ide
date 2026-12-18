# CH32 Studio — Project control and recovery

**Purpose:** Keep the project resumable and evidence-driven. Source, tests, CI and physical evidence outrank documentation or prior assistant statements.

## Authority and evidence rules

1. Fetch the current PR, branch head, base head and compare diff before status claims.
2. Inspect actual call paths: UI → state → service → storage/toolchain/USB.
3. Check workflow jobs, logs and artifacts for the code SHA being discussed.
4. Separate source implementation, unit tests, CI, APK production, phone testing and physical hardware testing.
5. A selector entry or generic compile probe never enables production build or programming.
6. Phone installation and phone workflow testing are reserved for the user. Software/repository work remains the assistant's responsibility.

Evidence labels:
- **Implemented:** wired source path exists.
- **Unit-tested:** relevant tests pass.
- **CI-verified:** named workflow passes on the code checkpoint.
- **APK-produced:** artifact exists; not a phone test.
- **Device-tested:** user confirms the named APK and workflow.
- **Hardware-validated:** physical probe/MCU/peripheral behaviour is tested.
- **Release-ready:** signed release, clean install, lifecycle, regression, licence and checksum gates pass.

## Current repository checkpoint

- Repository: mr-yadav07/Ch32_ide
- Active PR: [#7](https://github.com/mr-yadav07/Ch32_ide/pull/7), open draft.
- Branch: feature/universal-mcu-environments
- PR base: audit/deep-completion
- Latest code checkpoint: 713be0296684f0dc5fe24462d2c0e01b7fab2d32
- Latest branch HEAD: c25018f78762a4f323d1335ee45f1419015868d3
- Application changes after 9c367a1 add activity-recreation restoration for the active project/file and recovery of orphaned library-install backups. The duplicate path test was removed in favour of the existing comprehensive ProjectArchivePathTest. Documentation-only commits followed code checkpoint 713be02.

## Current target boundary

- **Build-enabled:** all 32 registered CH32V003/CH32VM00X ordering codes.
- **Programmer-enabled:** CH32V003F4P6 only; the other 31 targets are build-only.
- Project compiler languages: C and assembly. C++/libc++ is not enabled.
- No signed release APK has been published.

## Current CI evidence

For code checkpoint 9c367a18efa5bbbc3efb34733121a8646bbb5765:
- CH32V003 target compiler validation run [#92](https://github.com/mr-yadav07/Ch32_ide/actions/runs/50225286283): **success** (code checkpoint 713be02).
- Android build run [#516](https://github.com/mr-yadav07/Ch32_ide/actions/runs/50225281139): **success**. JVM tests, debug APK, host-probe verification and unsigned release APK passed. Debug APK artifact: 16,247,672 bytes.
- Android compiler/toolchain run [#352](https://github.com/mr-yadav07/Ch32_ide/actions/runs/50225281186): in progress at last check.
- Earlier checkpoint c9d1158 had Android build, compiler/toolchain and CH32V003 target validation all pass. Do not substitute that earlier evidence for the newer code changes.

Re-fetch these runs before changing their status. Inspect artifacts after successful compiler packaging; an unsigned release variant is not a signed release.

## Active plan

### P0 — Finish software/repository completion

- [x] Add secure manual HTTPS redirect validation, redirect cap and bounded streaming download handling for SDK resources.
- [x] Add unit tests for SDK redirect and content-length validation.
- [x] Add JVM tests for project ZIP path normalization, traversal and reserved-path rejection.
- [x] Reconcile README, engineering plan, audit report, multi-MCU notes and technical decisions with the current target boundary.
- [ ] Complete MainActivity startup, dialog dismissal, document-picker, lifecycle and accessibility sweep.
- [x] Add adversarial end-to-end project ZIP import/export tests for round-trip, traversal and unknown-target metadata.
- [ ] Add library dependency resolution, rollback, offline cache and corrupt-package regression tests.
- [ ] Add firmware manifest freshness, cancellation and input-mutation tests where logic can be isolated from Android services.
- [ ] Complete Android and compiler-enabled workflows for the latest code checkpoint; inspect the packaged compiler, linker wrapper, runtimes, Clang resources and notices.
- [ ] Decide/add a checked-in Gradle wrapper and make clean developer builds reproducible.
- [x] Add optional release signing configuration; signed output still requires the owner's private keystore.
- [ ] Complete clean-install verification, vendor licence review and checksum publication.
- [ ] Finish a final source-to-documentation audit and mark each remaining item passed or explicitly deferred.

### P1 — User phone testing (reserved for the user)

Install the exact final APK on the Realme C55. Test offline compilation, ELF/HEX/BIN output, project creation/edit/import/export, offline/online libraries, version pins, static archives, cancellation and USB/serial workflows. Do not ask the user to do this until P0 software work is complete.

### P2 — Physical hardware validation

WCH-LinkE wrong-target/protection refusal, repeated program/readback/reset, disconnect/reconnect recovery and CDC UART loopback at multiple baud rates. These require the physical probe, MCU and test setup; CI cannot satisfy them.

### P3 — Additional MCU production support

Keep all non-V003F4P6 production build and programming gates disabled until exact-ordering-code SDK/SystemInit, ISA/runtime, linker/memory, peripheral, device-ID, flash geometry, protection and physical readback gates pass.

## Session handoff

At every continuation, fetch the latest PR/branch head and exact-head workflow runs. Make the smallest coherent changes, add regression tests, avoid unrelated refactors, and update this plan after each substantial task. Never claim phone or hardware success from CI.
