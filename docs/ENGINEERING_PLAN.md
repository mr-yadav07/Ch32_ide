# CH32 Studio — Active engineering plan

The single current plan, evidence hierarchy, self-correction checklist and session recovery instructions live in [PROJECT_CONTROL.md](PROJECT_CONTROL.md). This file intentionally avoids duplicating a second, drifting plan.

## Current technical boundary

- Build/Flash target: **CH32V003F4P6 only** — RV32EC / ILP32E, 16 KiB Flash, 2 KiB SRAM.
- Build languages currently wired: C and assembly (.c/.s).
- Android host: ARM64 native tools packaged in the APK.
- Programmer: WCH-LinkE; CDC serial is a separate USB interface.
- Additional MCU names or library target tags do not enable a backend.

## Historical device evidence — not latest APK validation

The user previously confirmed on a Realme C55:
- Offline compiler execution and CH32V003 compile/link, producing ELF/HEX/BIN.
- One WCH-LinkE identification of CH32V003F4P6 (chip ID `0x00300500`), firmware program, byte-for-byte readback match, reset and observed RGB GPIO execution.

These are historical tests, not validation of the latest audit-branch APK, serial changes or repeated safety/recovery behaviour.

## Current source and CI checkpoint

- Latest application source checkpoint: `f80b5528ca0fa1f9e572e2772148242106e5537f`.
- Compiler workflow configuration checkpoint: `7c4a593314eb6a2c49a9f53c6bb9518f33be2d6f`.
- Static safety guard passed in the compiler workflow preflight.
- Android PR workflow [49558268410](https://github.com/mr-yadav07/Ch32_ide/actions/runs/49558268410) and compiler-enabled APK workflow [49558268292](https://github.com/mr-yadav07/Ch32_ide/actions/runs/49558268292) were in progress at the last check.
- The last completed debug APK is from an earlier source checkpoint and must not be presented as the latest app artifact.

## Remaining gates

1. Complete P0 source audit, adversarial tests, release-variant checks and focused documentation reconciliation.
2. Complete compiler-enabled APK build and inspect packaged compiler/runtime on the exact final code SHA.
3. Install the exact APK on the Realme C55 and repeat offline compiler, workspace and library workflows.
4. Run physical WCH-LinkE/CH32V003 protection, mismatch, program/readback/reset, detach/reconnect and CDC loopback tests.
5. Research and implement additional MCUs one at a time, with independent build and programmer acceptance gates.
6. Complete signing, licence review, clean install and release checksum validation.

A passed Gradle build or APK artifact is not a phone test. A phone compiler test is not a physical flash test. Follow [Project Control](PROJECT_CONTROL.md) for the current active plan and evidence labels.
