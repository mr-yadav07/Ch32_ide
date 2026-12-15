# CH32 Studio — Project control and recovery

**Purpose:** Resume work correctly across conversations. Source, tests and hardware evidence outrank every document and prior assistant statement.

## Authority order

Before claiming status or editing code, verify:

1. Current GitHub PR, branch head, base head and commit diff.
2. Actual source paths and call graph (UI → state → service → storage/toolchain/USB).
3. Tests and CI for the exact head SHA.
4. APK artifact identity and user-confirmed phone/probe/MCU tests.
5. Documentation only as a checklist of claims to verify.

A README checkbox, PR description, selector item, class, static guard, successful Kotlin compile, or APK artifact does not independently prove end-to-end operation. Never infer physical USB/MCU validation from CI.

## Current repository checkpoint — re-fetch before relying on it

- Repository: `mr-yadav07/Ch32_ide`
- Work PR: [#6](https://github.com/mr-yadav07/Ch32_ide/pull/6), open draft at last check.
- Head branch: `audit/deep-completion`
- Head SHA at last check: `f1a0deadb3cf41e00dde9dbc1572765d4eb02e3a`
- Base: `feature/global-libraries-mcu-ui` at `71395501eba1072193182a196d49cdf7ec724c9c`
- Compare at last check: 103 commits ahead, 0 behind; PR mergeable.
- Current supported target boundary: CH32V003F4P6 only for build and flash. Other MCU profiles must remain disabled until their separate gates pass.

### Evidence checkpoints

- Android build + JVM tests passed on code commit `3f20b4fcac0e08d23aec5545ee135b03bd7e6a97`, workflow [49547092347](https://github.com/mr-yadav07/Ch32_ide/actions/runs/49547092347). It produced a 16,178,901-byte debug APK (SHA-256 `2de0933671861f4c6cf5030f36010728d564d9518a0aeb26a3c31d994321dfff`). **This APK predates later reliability and library-ZIP changes; do not call it the latest build.**
- That Android run exposed a USB model compile mismatch: `UsbProbeRepository.devices()` returned `DeviceInfo`, while two `MainActivity` state declarations still expected `UsbDevice`. The state types were corrected and the above run passed.
- A later run on `2f6e0ce` failed at the static guard because the guard still expected the old library path-validator expression. The validator was extracted as `normalizeLibraryArchiveEntryPath`, the guard was aligned, and regression tests were added. Check the newest CI runs for the current head before claiming validation.
- Compiler-enabled workflow status must always be re-fetched for the current SHA; a compiler build on an earlier commit is not the current APK.

## Evidence labels

- **Implemented:** wired source path exists.
- **Unit-tested:** relevant tests pass on the stated commit.
- **CI-verified:** named workflow passes on the exact commit.
- **APK-produced:** artifact exists for that commit; not a device test.
- **Device-tested:** user confirms the stated workflow on a named device and APK.
- **Hardware-validated:** physical probe/MCU/peripheral behaviour has been tested.
- **Release-ready:** signed release, clean install, regression, lifecycle, licence and checksum gates pass.

Always state commit SHA and evidence level. Keep unverified work pending.

## Mandatory plan lifecycle

For every substantial task:

1. Inspect current source, tests and Git history before planning.
2. Write one concise active plan: objective, scope, dependencies, acceptance criteria, implications and required evidence.
3. Implement in coherent, reviewable changes.
4. Reconsider architecture, data compatibility, path/ZIP safety, Android lifecycle, process cancellation, memory/size, licensing and MCU/flash safety.
5. Rewrite the active plan after those implications are known. Remove completed steps; retain only current decisions and unfinished gates. Do not append obsolete plan snapshots.
6. Run tests/CI for the changed commit and mark only the evidence level actually achieved.
7. Update this file and affected focused guides before ending the work session.

Historical details belong in Git commits/PRs, not in the active plan.

## Current active plan

### P0 — Finish source-level audit and automated validation

**Already inspected in the current audit pass:** core paths in `MainActivity.kt`, `ToolchainRunner.kt`, `ProjectWorkspace.kt`, `LibraryManager.kt`, `LibraryManagerScreen.kt`, `McuTargetProfiles.kt`, `UsbProbeRepository.kt`, `WchLinkEProgrammer.kt`, `WchLinkSerialTransport.kt`, app manifest/Gradle configuration, build workflows, target SDK files and static guards.

**Fixes made during this pass:**
- Aligned USB device state with `DeviceInfo` so HardwareScreen and USB refresh paths use the same model.
- Added try/finally cleanup for editor save/import, USB scan/identification and library operations so error paths do not leave the UI permanently busy.
- Preserved coroutine cancellation while cleaning up those operations.
- Made project import result preparation fail safely instead of letting post-import listing exceptions escape.
- Included catalogue version in Library Manager search.
- Bounded library ZIP total entries including directory entries, normalized directory paths, rejected duplicate file/directory paths and rejected NUL/backslash/traversal paths.
- Added JVM tests for library archive path normalization and updated static source guardrails.

**Still required before P0 is complete:**
- Recheck current CI for the latest head: Android build, JVM tests, safety guards, compiler-enabled APK build and artifact.
- Finish the remaining MainActivity dialog, lifecycle, project switching and document-picker edge-case sweep.
- Add/expand JVM tests for project path/ZIP rules, library version/dependency/rollback behaviour and build-manifest freshness/cancellation where logic can be extracted from Android services.
- Inspect the full Gradle/manifest/native packaging and release workflow configuration; address the missing Gradle wrapper or document why it is intentionally deferred.
- Reconcile every remaining focused guide against current source; remove contradictory claims.

**P0 acceptance:** module-by-module source audit matrix, tests/CI for exact head SHA, current docs consistent with implementation, and all hardware-only checks clearly separated. Do not claim the whole P0 audit is complete until each item is resolved or explicitly justified as a hardware gate.

### P1 — Validate CH32V003 on the actual phone and hardware

- Install the exact latest compiler-enabled APK on the Realme C55.
- Verify offline compile, ELF/HEX/BIN export, project ZIP import/export, offline/online library install, exact pins, static archive linking and build cancellation.
- Verify WCH-LinkE identify, wrong-target refusal, protection refusal, repeated program/readback/reset, disconnect/reconnect recovery and CDC UART loopback at multiple baud rates.
- Complete clean-install and signed release validation.

CI cannot satisfy these physical acceptance checks.

### P2 — Multi-MCU support

- Design shared IDE/workspace/library infrastructure with a data-driven target registry and isolated target-specific compiler/ABI/runtime, SDK/startup, linker/memory, ELF and programmer/flash profiles.
- Research exact ordering codes, official SDKs, device IDs, memory maps and redistribution terms.
- Implement one additional MCU at a time. Keep build and programmer capability independently disabled until their own tests pass.

**Acceptance:** minimal compile/link and memory tests, wrong-target/protection refusal, physical flash/readback/reset, and exact evidence for each ordering code. No selector-only support.

## Documentation drift rules

- Current firmware manifest in source is **format 5**, not format 4. It binds project/library/build config/backend recipe/SDK/runtime/Clang resources/compiler/native tools/app fingerprint and ELF/HEX/BIN hashes.
- `docs/LIBRARY_AND_WORKSPACE.md` was rewritten against current source: active registry URL, actual ZIP/editor limits, app-wide library selection, project pins, static archives and restricted linker flags.
- When source changes, update only the affected focused guide and this control point. Never duplicate a full historical plan into multiple documents.

## Self-correction checklist

At the start of every resumed session:

- [ ] Fetch PR #6 metadata and current branch heads; never reuse a remembered SHA as current.
- [ ] Compare head to base and inspect actual changed files/source.
- [ ] Fetch CI runs, jobs, logs and artifacts for the exact head SHA.
- [ ] Separate automated results from the earlier user-confirmed Realme C55 / WCH-LinkE results.
- [ ] Search for source/document contradictions and stale constants/URLs/format versions.
- [ ] State unknowns plainly; do not fill gaps from memory.
- [ ] Update the active plan after implications and validation.

## Non-negotiable safety constraints

- CH32V003F4P6 remains the only build/flash target until another backend passes independent gates.
- Never auto-unprotect Flash or weaken target/protection/readback checks.
- Never flash stale or modified firmware; revalidate the complete build manifest before programming.
- CDC interface detection does not prove UART wiring or native USB support.
- Do not bundle vendor SDK files without confirming redistribution terms and notices.
- Keep C/C++/assembly support claims aligned with the actual compiler/linker path.
