# CH32 Studio — Project control and recovery notes

**Purpose:** Keep the project state recoverable across conversations and prevent plans, documentation or assistant memory from being mistaken for implementation evidence.

## 1. Authority: verify reality first

Documentation is a navigation aid, not proof that a feature works. Before making a status claim or continuing work, inspect in this order:

1. Current repository, branch, commit and open PR metadata.
2. Actual implementation and call paths in source (UI → state → service → toolchain/programmer/storage).
3. Tests and CI runs for the exact commit being discussed.
4. User-confirmed device/hardware results, with the tested APK/commit identified.
5. Documentation, only as a clue to what should be checked.

If these disagree, report the discrepancy and trust the strongest direct evidence. A checkbox, README statement, PR description, branch name, passing compile, or generated APK alone does not prove end-to-end functionality.

Never claim physical validation from CI. Never claim a feature is complete merely because a class, screen, selector entry, or API exists.

## 2. Current control point (recheck every session)

- Repository: `mr-yadav07/Ch32_ide`
- Active integration PR: [#6](https://github.com/mr-yadav07/Ch32_ide/pull/6)
- PR #6 head at last check: `audit/deep-completion` @ `334ba88f7baf6456d6b5e12f2efbec98de108188`
- PR #6 base: `feature/global-libraries-mcu-ui` @ `71395501eba1072193182a196d49cdf7ec724c9c`
- PR #6 was open and draft at last check. Re-fetch metadata; do not assume these refs are still current.
- PR #6 description reports project build settings/library-resolution/manifest/cancellation/workspace fixes. Verify each claim in source and CI before treating it as achieved.
- Known target boundary: CH32V003F4P6 is the only target claimed build-enabled and flash-enabled. No other MCU may be enabled by adding a selector entry or compiler flags alone.

## 3. Evidence labels required in status reports

Use these labels precisely:

- **Implemented:** code path exists and is wired into the app.
- **Unit-tested:** relevant tests pass on the stated commit.
- **CI-verified:** named workflow passed on the exact commit.
- **APK-produced:** exact artifact exists; does not imply device testing.
- **Device-tested:** user/device test confirms the stated flow on a named device/APK.
- **Hardware-validated:** physical peripheral/probe/MCU behaviour was tested, with results recorded.
- **Release-ready:** signing, clean install, permissions, lifecycle, regression and release checks have passed.

Keep unverified items explicitly pending. Attach commit SHA and workflow/artifact link to validation claims where available.

## 4. Mandatory plan lifecycle

For every substantial work item:

1. **Inspect before planning.** Re-read current source and tests; do not start from old docs or memory.
2. **Write a short active plan** with: objective, scope, dependencies, acceptance criteria, risks/implications and evidence needed.
3. **Implement in small coherent changes.** Do not silently expand scope.
4. **Re-evaluate implications.** Check architecture impact, backwards compatibility, data migration, MCU safety, memory/size, Android permissions/lifecycle, licensing, tests and hardware needs as applicable.
5. **Rewrite the plan after evaluation.** Remove completed steps from the active plan. Retain only current decisions, unresolved work and acceptance gates. Move useful permanent decisions to Technical Decisions; do not preserve obsolete task history as active documentation.
6. **Validate and update status.** Mark a task achieved only at the evidence level actually reached. Record exact commit, test command/workflow and result.
7. **Before ending a work session**, update this control file and any affected focused guide so the next session can resume without relying on chat history.

Do not append endless dated plan snapshots. Keep one concise current plan and a short decision record. Historical details belong in Git history/PRs, not in the active plan.

## 5. Active plan — next work

### P0 — Establish a trustworthy complete baseline
- Inspect the full current tree and all app modules, not only files named in prior audit notes.
- Trace every user-facing workflow through UI, persistence, services and error handling.
- Audit build/compiler packaging, target profiles, programmer, USB permissions/reconnect, serial monitor, project filesystem, library manager, cancellation, manifests, CI and release configuration.
- Run available tests/workflows on the current head and separate source findings from device-only unknowns.
- Reconcile stale/conflicting docs only after source inspection.

**Acceptance:** a concise module-by-module matrix with source references, exact validation evidence, known defects and hardware-only gates. No unsupported completion claims.

### P1 — Close the CH32V003 workstation gaps
- Fix issues found by P0.
- Validate serial monitor/command transport, project and library flows, build cancellation, USB disconnect/reconnect, wrong-target/protection refusal and repeated flash/readback on the Realme C55 + WCH-LinkE.
- Validate clean install and release build/signing.

**Acceptance:** all advertised CH32V003 workflows pass their relevant automated and physical tests; remaining limitations are explicit.

### P2 — Multi-MCU architecture and backends
- Design a data-driven target/backend registry with shared UI/workspace/library infrastructure and target-specific compiler, ABI/runtime, SDK/startup, linker/memory map, ELF checks and programmer/flash/protection profile.
- Research each exact WCH ordering code against official SDK, toolchain support, memory map, device ID and redistribution terms.
- Implement one additional target at a time. Keep build/programmer capability disabled independently until its own gates pass.

**Acceptance:** each added MCU has a minimal compile/link test, memory-boundary tests, wrong-target/protection refusal tests and physical flash/readback/reset evidence. No selector-only support.

## 6. Known documentation drift to resolve

At last inspection, focused docs were not mutually consistent. For example, the current README and PR #6 describe project-pinned library versions, project-local static archives, restricted linker flags and manifest format 4, while `docs/LIBRARY_AND_WORKSPACE.md` still describes the older URL/limits and says static archives are not automatically linked; the engineering plan and audit report also contain older milestones/validation statements.

Treat these guides as stale until checked against source at the current head. During P0, update or remove outdated claims; do not copy them forward unquestioningly.

## 7. Self-correction checklist for a resumed session

Before answering “what is done?” or changing code:

- [ ] Fetch current PR #6 metadata and current branch heads; identify exact commit.
- [ ] Compare the current integration branch with its base; inspect changed files and relevant source, not just PR text.
- [ ] Check workflow runs/artifacts for that exact SHA.
- [ ] Inspect tests and execute the narrow relevant suite where possible.
- [ ] Separate automated evidence from user-confirmed phone/probe/MCU evidence.
- [ ] Check whether the docs being cited contradict source or each other.
- [ ] State unknowns plainly; do not fill gaps with memory or assumptions.
- [ ] Update this file and the focused plan after implications are understood.

## 8. Non-negotiable safety constraints

- CH32V003F4P6 remains the only supported build/flash target until another backend independently passes its gates.
- Never auto-unprotect Flash or weaken wrong-target/protection/readback checks to make a demo pass.
- Never flash stale or modified artifacts; verify source/build/toolchain/target fingerprints.
- Never infer UART wiring or native USB support from CDC interface discovery.
- Do not bundle vendor SDK code until redistribution terms and notices are confirmed.
- Keep C/C++/assembly support claims aligned with actual compiler and linker implementation.
