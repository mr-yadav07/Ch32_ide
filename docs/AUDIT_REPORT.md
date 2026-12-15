# CH32 Studio — Deep audit and completion report

**Audit date:** 2026-12-15  
**Audit branch:** `audit/deep-completion`  
**Baseline:** `71395501eba1072193182a196d49cdf7ec724c9c`  
**Scope:** Android application source, compiler/toolchain, MCU profiles, WCH-LinkE programmer, USB serial transport, project filesystem, library registry/installer, build manifests, CI workflows and engineering documentation.

## Executive result

The current integration is a working CH32V003F4P6 development vertical slice, not yet the multi-MCU IDE originally requested. The Android and compiler-enabled APKs previously passed CI, and the user confirmed one physical CH32V003F4P6 program/readback/reset/GPIO cycle. That evidence does not validate additional MCU families or every WCH-LinkE recovery/protection edge case.

The audit branch addresses the remaining project/build/library workflow gaps found in source. Its new CI runs are the acceptance gate; code is not considered verified until those workflows pass.

## Current capability matrix

| Area | Audited state | Evidence / remaining gate |
|---|---|---|
| Android ARM64 compiler package | Implemented | Existing compiler-enabled CI run passed; new audit branch must pass again. |
| Offline CH32V003 build | Implemented | User confirmed offline compiler operation on Realme C55; CI packages Clang/LLD/runtime. |
| ELF / HEX / BIN / MAP and memory limit checks | Implemented | The only build profile remains RV32EC / ILP32E, 16 KB Flash / 2 KB SRAM. |
| WCH-LinkE CH32V003 flash | Implemented | One 804-byte program/readback/reset/GPIO cycle was user-confirmed. |
| Other MCU build backends | **Not implemented** | No additional complete target SDK/compiler profiles in the application. |
| Other MCU flash profiles | **Not implemented** | The programmer remains fail-closed for CH32V003F4P6 only. |
| USB CDC serial console | Implemented in source | Physical WCH-LinkE UART loopback and USB recovery testing remain pending. |
| Project workspace and ZIP import/export | Implemented in source | New duplicate-path and metadata checks; device regression still needed. |
| Offline/online libraries | Implemented in source | HTTPS, per-file SHA-256 and staged installation exist; device/offline regression still needed. |
| Per-project library pins | Added on audit branch | Exact installed versions are resolved; CI must verify integration. |
| Project-local static archives | Added on audit branch | Project-contained `.a` files only; compiler/linker compatibility is checked by the build. |
| Custom linker options | Intentionally restricted | Only an allowlist of LLD symbol-wrap / undefined-symbol flags is accepted; arbitrary linker commands are rejected. |
| Build cancellation | Added on audit branch | Process termination and cancellation status are integrated; CI and device testing required. |
| Signed release APK | Not completed | Release keystore/signing and final checksum publication remain outstanding. |

## Source findings and corrections

### 1. MCU backend claims were ahead of implementation

The branch name `feature/multi-riscv-backends` did not represent a multi-MCU implementation. The source still contained one `McuTargetProfile`, one WCH SDK tree, one compiler ABI configuration, one linker script and one target-specific flash loader.

The audit keeps CH32V003F4P6 as the only build- and flash-enabled part. A dropdown entry or a compiler march flag alone is not a complete backend. Each future target needs its device headers, startup/vector table, system and peripheral sources, linker memory layout, matching runtime, ELF/ABI checks, device identity and safe flash geometry.

Official WCH material and the CH32 LLVM toolchain document multiple future candidate families, including CH32V006, CH32X035, CH32V103, CH32V203, CH32V307 and CH32L103. These are a research/implementation queue, not current CH32 Studio support.

### 2. Project build settings were missing

The earlier project metadata had only a target name. It could not pin a library version or remember explicit static archive and linker inputs.

Audit-branch changes:
- Project metadata schema 2 stores `libraryVersions`, `staticArchives` and `linkerFlags`.
- ZIP import/export preserves those settings.
- The Build Settings dialog allows one `library-id=version` entry per line, project-local `.a` paths and the approved linker flags.
- Invalid or unavailable pins fail before a build.
- Static archives must be inside the project directory and within a size limit.
- A deliberately narrow linker-flag allowlist prevents arbitrary command-line injection through the project metadata.

### 3. Duplicate library versions and target filtering

Previously every installed version of a compatible library could be passed to the compiler. That could lead to duplicate object symbols or version collisions. The first audit implementation also selected the newest version before checking target compatibility, which could reject a build even when an older compatible version was installed.

Audit-branch changes:
- One version per library ID is selected.
- A project pin selects the exact installed version and fails closed if it is target-incompatible.
- Without a pin, incompatible releases are filtered out first and the highest semantic version compatible with the selected MCU is chosen.
- JVM regression tests cover older-compatible/newer-incompatible versions, exact pins and fail-closed cases.
- Uninstall is blocked while another installed package depends on the package or a project explicitly pins it.

### 4. Online registry URL was stale

The application and registry metadata referred to the retired audit/target-toolchain path. The catalogue request returned HTTP 404, so the online library refresh could not work from this integration.

Audit-branch corrections:
- The app now fetches library-registry/index.json from audit/deep-completion.
- Package file URLs in the index point to files on that same active branch.
- The library-maintainer guide has been updated to match the live endpoint.

### 5. Flash verification did not bind all build inputs

The earlier manifest did not bind all relevant toolchain/runtime and build configuration inputs.

Audit-branch changes:
- Manifest format 4 records project, selected libraries, build settings, SDK, compiler runtime, compiler/tool binaries and a backend-recipe digest (MCU profile, architecture/ABI, compiler arguments and link/objcopy policy), as well as ELF/HEX/BIN hashes. It is written atomically and rechecked before flashing.
- Flash verification rechecks those fingerprints before programming.
- Older format-2 and format-3 firmware manifests require a fresh build after this update.

### 5. ZIP and build lifecycle robustness

Audit-branch changes:
- Project and library ZIP import reject duplicate file paths.
- Project ZIP import limit per file is aligned to the 16 MiB static-archive limit; static archive paths reject backslash ambiguity.
- Cancellation is checked before manifest creation and again before build finalization; the manifest is removed if the build is cancelled at that stage.
- Build cancellation terminates the active compiler/linker process and stops subsequent stages.
- Cancellation has a separate status rather than being misreported as an ordinary compile error.
- Source guardrails run in both Android build workflows to ensure an unvalidated MCU cannot be enabled accidentally.

## Programmer safety boundary

The WCH-LinkE implementation checks the RV-mode probe identity and the CH32V003F4P6 chip-ID mask, queries read/write protection, refuses protected or unknown states, does not auto-unprotect, requires explicit confirmation, and compares programmed bytes on readback.

This safety behavior must not be generalized to another MCU until that MCU's ID mapping, flash geometry/page rules, protection semantics, loader sequence, readback and reset behavior have been independently verified. The audit does not enable additional target flash paths.

## Additional MCU implementation queue

Candidate parts for separate SDK/compiler/programmer work:

1. CH32V006K8U6
2. CH32X035G8U6 / the exact WCH board-package part variant
3. CH32V103R8T6
4. CH32V203C8T6
5. CH32V307VCT6
6. CH32L103C8T6

Before adding any part to `buildSupported` or `programmerSupported`:
- Confirm exact MCU ordering code and official memory map.
- Pin the matching WCH SDK source, startup, peripheral files and linker script.
- Confirm redistribution licence/permission for all bundled vendor files.
- Confirm Clang march/mabi and available runtime archive.
- Build a minimal object and complete link smoke test.
- Validate linker Flash/RAM boundaries and ELF architecture attributes.
- Add exact device-ID and flash-loader/protection profiles.
- Run physical flash/readback/reset and mismatch/protection tests.

The inspected OpenWCH SDK repositories did not expose a clear top-level redistribution licence in the inspected tree. No additional vendor SDK code is bundled by this audit. Redistribution rights must be confirmed before those sources are copied into the APK/repository.

## Verification and known release gaps

Existing CI runs on the prior integration branch:
- Android APK: run [49354033879](https://github.com/mr-yadav07/Ch32_ide/actions/runs/49354033879) — passed.
- Compiler-enabled Android APK: run [49354405237](https://github.com/mr-yadav07/Ch32_ide/actions/runs/49354405237) — passed, including compiler/runtime packaging checks.

These runs predate the audit-branch changes. The audit branch must produce its own passing Android and compiler-enabled runs before this work is considered CI-verified.

Repository-level gaps confirmed during inspection:
- No Gradle wrapper is committed.
- JVM regression coverage now includes the validated MCU profile and target-compatible library version selection. There are still no Android instrumentation tests for USB transport, workspace ZIP flows or physical device lifecycle.
- C++ project compilation is not enabled; current project/library source build handles C and assembly.
- Physical CDC serial loopback, repeated USB recovery and a signed release APK remain unverified.

## Acceptance criteria

This audit's source work is complete only after:
- [ ] Android build workflow passes on `audit/deep-completion`.
- [ ] Compiler-enabled APK workflow passes on `audit/deep-completion`.
- [ ] The resulting debug APK is available as a workflow artifact.
- [ ] The user installs the APK and checks project settings, library pins, archive linking, build cancellation and normal CH32V003 build.
- [ ] Physical WCH-LinkE regression checks pass.
- [ ] Multi-MCU backends are implemented separately; they are not part of the current completed target set.
- [ ] Release signing, licence review and final checksum publication pass.

**Do not describe CH32 Studio as supporting all CH32 MCUs until each target has its own completed build and programmer validation.**
