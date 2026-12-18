# CH32 Studio — Project control and recovery

**Purpose:** Keep work resumable and evidence-driven. Source, tests, CI and physical evidence outrank documentation or previous status messages.

## Authority and evidence rules

1. Fetch the current PR, branch head, base head and compare diff before status claims.
2. Inspect actual UI → state → service → storage/toolchain/USB call paths.
3. Check workflow jobs, logs and artifacts for the exact code SHA being discussed.
4. Separate source implementation, unit tests, CI, APK production, phone testing and physical hardware testing.
5. A selector entry or generic compile probe never enables production programming.
6. Phone installation and phone workflow testing are reserved for the user. Repository/software completion remains the assistant's responsibility.

Evidence labels:
- **Implemented:** wired source path exists.
- **Unit-tested:** relevant JVM tests pass.
- **CI-verified:** named workflow passes on the exact code checkpoint.
- **APK-produced:** artifact exists; not a phone test.
- **Device-tested:** user confirms the named APK and workflow.
- **Hardware-validated:** physical probe/MCU/peripheral behaviour is tested.
- **Release-ready:** signed release, clean install, lifecycle, regression, licence and checksum gates pass.

## Current repository checkpoint

- Repository: mr-yadav07/Ch32_ide
- Active PR: [#7](https://github.com/mr-yadav07/Ch32_ide/pull/7), open draft.
- Branch: feature/universal-mcu-environments
- PR base: audit/deep-completion
- Latest code checkpoint: 5a51731e25b07cb2187379b26710897ff9451d2d
- PR #7 includes the preceding compiler, workspace, library-manager and audit branches in its ancestry. The stacked PR chain has not been merged into main.

## Target support boundary

- **Build-enabled:** 32 registered CH32V003/CH32VM00X ordering codes, subject to the target matrix compiler/linker checks.
- **Programmer-enabled:** CH32V003F4P6 only; the other 31 targets remain build-only.
- Project compiler languages: C and assembly. C++/libc++ is not enabled.
- No signed release APK has been published.

A passing target compile/link probe is evidence for build generation only. It does not validate exact-silicon peripheral behaviour or authorize programming.

## Latest CI checkpoint

The latest code commit is 57e523d9e431715d770071c615ae6eb478bf99ca.

- Android push build [#50244287542](https://github.com/mr-yadav07/Ch32_ide/actions/runs/50244287542): in progress; safety guards passed, JVM tests running.
- Android PR build [#50244293301](https://github.com/mr-yadav07/Ch32_ide/actions/runs/50244293301): in progress; safety guards passed, JVM tests running.
- Compiler/toolchain push build [#50244287555](https://github.com/mr-yadav07/Ch32_ide/actions/runs/50244287555): pending.
- Compiler/toolchain PR build [#50244293233](https://github.com/mr-yadav07/Ch32_ide/actions/runs/50244293233): pending.
- CH32V003 target compiler validation [#50244293253](https://github.com/mr-yadav07/Ch32_ide/actions/runs/50244293253): success.

Earlier fully passing baseline: commit 2905c5efe19f1ebd3dfd1761aeab08a34108fd33. Android debug build and compiler-enabled debug/unsigned-release APK workflows passed there. Do not treat that older evidence as validation of the latest test/code additions.

## P0 — Remaining software/repository completion

Completed in source or covered by existing/new JVM tests:
- [x] Secure SDK download redirect validation, redirect cap and bounded streaming download.
- [x] Project ZIP path normalization, traversal, duplicate and reserved-path tests.
- [x] Project ZIP import/export round-trip, traversal and unknown-target metadata tests.
- [x] Library package replacement/rollback tests.
- [x] Library version selection, project pins and target compatibility tests.
- [x] Dependency-first library install ordering with shared-dependency de-duplication and missing/cyclic dependency rejection tests.
- [x] Credential-free HTTPS library redirects and package file SHA-256 validation tests.
- [x] Pure firmware manifest comparison tests for missing/changed target, project, library, compiler and toolchain fingerprints.
- [x] Build-input fingerprint tests cover project, library, SDK, runtime, resources, native tools and Studio changes.
- [x] Compiler cancellation token lifecycle tests and target-specific linker-template generation tests for all build-only profiles.
- [x] Optional release signing configuration; signed output still requires the owner's private keystore.

Still to complete:
- [ ] Complete MainActivity startup, dialog dismissal, document-picker, lifecycle and accessibility audit.
- [ ] Add offline catalogue/cache fallback and corrupt-package integration regression tests.
- [ ] Add isolated firmware build cancellation and mid-build input-mutation regression tests.
- [ ] Complete the exact latest-head Android and compiler-enabled workflows; inspect both APK artifacts and packaged compiler/runtime/notices.
- [ ] Decide/add a checked-in Gradle wrapper and make clean developer builds reproducible.
- [ ] Complete source-to-documentation and PR-stack integration review; resolve or explicitly supersede obsolete stacked PRs.
- [ ] Complete vendor licence/redistribution review, signed release, clean-install checks and checksum publication.

## P1 — User phone testing (reserved for the user)

Only after P0 software work is complete, install the exact final APK on the Realme C55 and test:
- Offline compilation and ELF/HEX/BIN output.
- Project create/open/edit/save, file/folder operations and ZIP import/export.
- Offline/online libraries, dependency resolution, version pins and static archives.
- Build cancellation and recovery.
- USB permission, WCH-LinkE identification and serial UI.

Do not ask the user to test an interim APK while P0 work remains.

## P2 — Physical hardware validation

Requires the physical WCH-LinkE, MCU and UART wiring:
- Wrong-target and protected-target refusal.
- Repeated program/readback/reset.
- USB unplug/reconnect recovery.
- CDC UART loopback at multiple baud rates.

CI cannot satisfy these checks.

## P3 — Additional MCU programming support

Keep programming disabled for every target except CH32V003F4P6 until exact-ordering-code datasheet/SDK, ISA/runtime, memory/linker, peripheral, chip-ID, flash geometry, protection, loader and physical readback gates pass.

## Session handoff

At every continuation, fetch the latest PR/branch head and exact-head workflow runs. Make small coherent changes, add regression tests, update this file after substantial work, and never claim phone or hardware success from CI.
