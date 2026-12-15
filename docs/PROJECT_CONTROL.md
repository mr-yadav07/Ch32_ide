# CH32 Studio — Project control and recovery

**Purpose:** Make the project resumable and self-correcting across sessions. Source, tests, CI and hardware evidence outrank documentation and prior assistant statements.

## Authority order

At the start of every session and before status claims:

1. Fetch the current PR, branch head, base head and compare diff.
2. Inspect actual source and call paths (UI → state → service → storage/toolchain/USB).
3. Fetch CI jobs/logs/artifacts for the exact source SHA.
4. Separate APK generation from installation, phone tests and physical MCU tests.
5. Use documentation only as a checklist of claims to verify.

A class, selector item, static guard, successful Kotlin compile or APK artifact is not end-to-end proof. Never infer physical USB/MCU validation from CI.

## Current checkpoint — always re-fetch

The branch head is intentionally not treated as a durable fact; fetch the current PR and ref before every continuation.

- Repository: `mr-yadav07/Ch32_ide`
- PR: [#6](https://github.com/mr-yadav07/Ch32_ide/pull/6), open draft.
- Branch: `audit/deep-completion`
- Latest application source checkpoint: `f80b5528ca0fa1f9e572e2772148242106e5537f`.
- Latest compiler workflow source/config checkpoint: `7c4a593314eb6a2c49a9f53c6bb9518f33be2d6f`.
- Base: `feature/global-libraries-mcu-ui` @ `71395501eba1072193182a196d49cdf7ec724c9c`.
- Only build- and flash-enabled target: **CH32V003F4P6**.
- Project languages currently wired into build: C and assembly (.c/.s); do not claim C++ support.

## Current CI evidence

At the latest code/workflow checkpoint:
- Compiler preflight job passed; it detected compiler-affecting changes and started the native build.
- Android PR workflow [49558268410](https://github.com/mr-yadav07/Ch32_ide/actions/runs/49558268410) was in progress at last check.
- Compiler-enabled APK workflow [49558268292](https://github.com/mr-yadav07/Ch32_ide/actions/runs/49558268292) was in progress at last check.
- Earlier code checkpoint `32b37856ad8a2ef891f480720a358dbf61aa2a57`: static guard, JVM tests, Android ARM64 host-probe build and debug APK passed. Artifact [16887576706](https://github.com/mr-yadav07/Ch32_ide/actions/runs/49555783395), 16,203,362 bytes, SHA-256 `175b2de6d319f48071a8cda962bfbd49d22a4fca95483950d1519a2df2771b35`. It predates later raw ZIP-input, editor lifecycle and compiler workflow changes; do not call it the latest APK.
- Re-fetch current workflow jobs and artifacts. Do not count a compiler-enabled APK as passed until compiler/runtime inspection and artifact upload succeed.

## Evidence labels

- **Implemented:** wired source path exists.
- **Unit-tested:** relevant tests pass on the stated SHA.
- **CI-verified:** named workflow passes on the exact SHA.
- **APK-produced:** artifact exists; not a phone test.
- **Device-tested:** user confirms the named APK was installed and workflows exercised on a named phone.
- **Hardware-validated:** physical probe/MCU/peripheral behaviour was tested.
- **Release-ready:** signed release, clean install, lifecycle, regression, licence and checksum gates pass.

Always attach the SHA and evidence level. Keep unknowns pending.

## Mandatory plan lifecycle

For each substantial task:

1. Inspect current source, tests and Git history before planning.
2. Write one concise active plan with objective, scope, dependencies, acceptance criteria, implications and evidence needed.
3. Implement coherent, reviewable changes.
4. Re-evaluate architecture, backwards compatibility, storage/path safety, Android lifecycle, cancellation/races, memory/size, licensing and MCU/flash safety.
5. Rewrite the active plan after implications are known. Remove completed steps; retain only decisions and unfinished gates. Do not append obsolete plans.
6. Run relevant tests/CI for the exact changed SHA.
7. Update this file and affected focused guides before ending the session.

Historical details belong in Git history/PRs, not in the active plan.

## Current active plan

### P0 — Finish source audit and automated validation

**Reviewed:** `MainActivity.kt`, `ToolchainRunner.kt`, `ProjectWorkspace.kt`, `LibraryManager.kt`, `LibraryManagerScreen.kt`, `McuTargetProfiles.kt`, `UsbProbeRepository.kt`, `WchLinkEProgrammer.kt`, `WchLinkSerialTransport.kt`, app manifest/Gradle configuration, build workflows, compiler packaging scripts, target SDK files and static guards.

**Implemented fixes in this audit series:**
- USB UI state uses the repository's `DeviceInfo` model.
- Editor save/import, USB scan/identify, serial connect and library actions clean up busy state after errors/cancellation.
- Project switch, file open/create/rename/delete, project create/import/export and library pin scans run on IO where touched.
- Autosave pauses during explicit workspace operations; creating a new file saves the previous editor file first.
- Stale firmware-freshness checks cannot overwrite a completed build result.
- Native compiler processes are terminated when the owning app workspace is disposed.
- Project import fails safely on metadata/tree/source read errors.
- Project and library ZIP imports cap raw compressed input separately from expanded entries; directory entries count toward total limits; duplicate and unsafe paths are rejected.
- JVM tests cover project archive paths, library archive paths and bounded raw input streams.
- Compiler self-check and project build are mutually exclusive to prevent shared compiler/runtime installation/process races.
- Compiler workflow uses a latest-commit preflight so docs-only PR commits do not cancel/rebuild the expensive native toolchain.
- Workspace/library guide and third-party notices were reconciled with actual source packaging behaviour.

**Still required for P0:**
- Finish remaining MainActivity startup, dialog dismissal, document-picker, lifecycle and accessibility sweep.
- Add adversarial end-to-end project ZIP import/export tests and library dependency/rollback/corrupt-package tests.
- Add build-manifest freshness, cancellation and input-mutation tests where logic can be extracted from Android services.
- Finish compiler-enabled APK workflow on the latest code SHA and inspect compiler/runtime packaging.
- Decide/add Gradle wrapper; CI currently installs Gradle 8.9 globally, and repository tree has no wrapper.
- Run an unsigned release-variant build and complete release/signing/licence review.
- Reconcile any remaining focused guide against current source and remove stale claims.

**P0 acceptance:** source audit matrix, automated checks on the exact final SHA, docs consistent with implementation, and hardware-only checks separated. Do not mark P0 complete until every item is fixed, tested or explicitly deferred with reason.

### P1 — Validate CH32V003 on phone and hardware

Install the exact latest compiler-enabled APK on the Realme C55. Test offline compile, ELF/HEX/BIN export, project ZIP import/export, offline/online library install, pins, static archives and build cancellation. With WCH-LinkE/MCU, test target identification, wrong-target/protection refusal, repeated program/readback/reset, detach/reconnect recovery and CDC UART loopback at multiple baud rates. CI cannot satisfy these gates.

### P2 — Multi-MCU support

First candidate: **CH32V004F6P1** (32 KB Flash / 6 KB SRAM, QingKe V2C). Research is recorded in [MULTI_MCU_RESEARCH.md](MULTI_MCU_RESEARCH.md). It remains unsupported: the upstream family header has a V004 macro-selection issue, the linker map must be selected explicitly, the Clang march/runtime must be verified, and SDK redistribution terms need confirmation.

Design a data-driven target registry with shared IDE/workspace/library infrastructure and isolated per-target compiler/ABI/runtime, SDK/startup, linker/memory, ELF and programmer/flash profiles. Implement one target at a time; initially allow build-only support if the compiler/SDK/linker gates pass, while keeping programmer capability disabled until its independent gates pass.

**Acceptance:** minimal compile/link and memory-boundary tests, wrong-target/protection refusal, and physical flash/readback/reset for each exact ordering code. No selector-only support.

## Self-correction checklist

- [ ] Re-fetch PR #6 and branch head; never trust a remembered SHA.
- [ ] Compare head to base and inspect actual changed source.
- [ ] Fetch exact-SHA workflow runs, jobs, logs and artifacts.
- [ ] Separate automated evidence from user-confirmed Realme C55/WCH-LinkE evidence.
- [ ] Check documentation against source and tests; note contradictions.
- [ ] State unknowns plainly; do not fill gaps from memory.
- [ ] Rewrite this active plan after implications and validation.

## Non-negotiable safety

- CH32V003F4P6 remains the only build/flash target until another backend passes independent gates.
- Never auto-unprotect Flash or weaken target/protection/readback checks.
- Never flash stale firmware; verify the full build manifest immediately before programming.
- CDC interface discovery does not prove UART wiring or native USB support.
- Do not bundle vendor SDK files without confirmed redistribution terms/notices.
- Keep C/C++/assembly claims aligned with actual compiler/linker implementation.
