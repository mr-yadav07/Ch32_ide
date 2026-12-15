# CH32 Studio — Active engineering plan

**Current phase:** finish source audit and validate the CH32V003 workstation on the current audit branch.  
**Only supported target:** CH32V003F4P6 / RV32EC / ILP32E / 16 KiB Flash / 2 KiB SRAM.  
**Target device used for prior validation:** Realme C55 / Android 15 / WCH-LinkE.

## Evidence baseline

### Previously confirmed by the user on the phone
- Android ARM64 compiler launched from the installed APK's `nativeLibraryDir` with internet disabled.
- Clang compiled/linked CH32V003 startup, SystemInit, RCC and project C source.
- ELF32/RISC-V/RVE, HEX and BIN were produced; one supplied build reported ELF 9,144 bytes, HEX 1,429 bytes and BIN 500 bytes.
- One earlier WCH-LinkE flash run identified CH32V003F4P6 (ID `0x00300500`), programmed 804 bytes, matched readback byte-for-byte, reset the target and ran an RGB GPIO test.

These are historical device results. They do not validate the latest audit-branch APK or the USB/serial changes made after that test.

### Current source implementation — automated verification pending
- Project editor/filesystem, bounded ZIP import/export, build settings, app-wide offline/online libraries and per-project pins.
- CH32V003 C/assembly build producing ELF/HEX/BIN/MAP, with target memory and ELF checks.
- WCH-LinkE target/protection preflight, program/readback flow and fail-closed output freshness checks.
- CDC-ACM serial console/command sender, device permission handling and USB detach cleanup.
- Format-5 firmware manifest with app/toolchain/resource fingerprints and pre/post input snapshot verification.
- Source auto-save and safeguards against overwriting an unreadable project entry.

No additional MCU is build-enabled or flash-enabled.

## P0 — Complete the source audit

Inspect and trace the actual current source for each area. Documentation is not proof.

| Area | Status |
|---|---|
| MainActivity editor/build/flash/serial UI flows | Core call paths reviewed; save/USB/library busy-state cleanup hardened; remaining dialogs, picker and lifecycle sweep pending |
| ToolchainRunner, build cancellation and manifest verification | Core build/manifest/cancellation paths reviewed; current-head CI and race testing pending |
| USB permission, detach and CDC session | Permission/detach/session code reviewed; physical reconnect/loopback pending |
| WCH-LinkE programmer | Target-ID/protection/program/readback/reset paths reviewed; hardware regression pending |
| ProjectWorkspace filesystem and ZIP workflows | Core path containment, metadata, import/export limits and duplicate-path handling reviewed; adversarial JVM tests pending |
| LibraryManager registry/download/install/dependency paths | HTTPS/checksum/staging/rollback/version resolution reviewed; library ZIP directory-entry cap and path tests added; broader install/dependency tests pending |
| LibraryManagerScreen and all remaining UI controls | Library screen reviewed and catalogue-version search corrected; full dialog/accessibility/state sweep pending |
| Android manifest, Gradle variants, packaging scripts and all CI workflows | Main manifest/build configuration and CI workflows inspected; wrapper, release signing and full release audit pending |
| Instrumentation/device tests and signed release | Not complete |

**Acceptance:** every module has source-path evidence, automated test results, defects fixed or explicitly deferred, and separate device-only acceptance gates.

## P1 — Release-quality CH32V003 workstation

1. Fix P0 defects without weakening wrong-target, Flash-protection or readback checks.
2. Pass Android debug build, JVM tests, static source invariants and compiler-enabled APK packaging on the exact current commit.
3. Install the exact APK on the Realme C55 and repeat normal offline compile/build, project import/export, library offline/online install, settings/pins/static archive linking and build cancellation.
4. With WCH-LinkE and the MCU, repeat identify, protected/wrong-target refusal, flash/readback/reset, unplug/reconnect recovery and CDC UART loopback at multiple baud rates.
5. Complete clean-install, permissions/lifecycle, signing, licence review and release checksum publication.

**Acceptance:** only features with their relevant evidence are marked complete. A passed Gradle build is not a device test; one successful flash is not a complete hardware regression suite.

## P2 — Multi-MCU capability

Create a shared, data-driven target registry while keeping hardware-specific backend data isolated. Each additional ordering code requires:

- Exact official SDK, startup/vector code, headers, peripheral source and redistribution terms.
- Correct compiler `-march` / `-mabi`, runtime and ELF attribute validation.
- Target-specific linker script, Flash/RAM/reserved memory and boundary tests.
- Dedicated device-ID, flash geometry/loader, protection and reset profile.
- Minimal compile/link tests, wrong-target/protection refusal tests and physical program/readback/reset validation.

Implement and release one additional MCU at a time. Keep `buildSupported` and `programmerSupported` independently false until each respective gate passes.

## Session rule

Before starting a substantial change: inspect current source, write the shortest active plan with acceptance criteria and implications, implement, reconsider implications, then rewrite this plan so it contains only the current state and unfinished gates. See [Project control and recovery notes](PROJECT_CONTROL.md).
