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
- One WCH-LinkE identification of CH32V003F4P6 (chip ID `0x00300500`), 804-byte firmware program, byte-for-byte readback match, reset and observed RGB GPIO execution.

These are real historical tests, but they do not validate the latest audit-branch APK, latest serial changes or repeated recovery/safety behaviour.

## Current automation evidence checkpoint

At SHA `4597197ffc197257a593eb82f19d1c7e21aad66f`:
- Static source guard: passed.
- JVM unit tests: passed.
- Android debug APK: passed; artifact [16885749691](https://github.com/mr-yadav07/Ch32_ide/actions/runs/49553811150), 16,187,631 bytes, SHA-256 `0819af8a611a1f3d379ccfdbc052b85552d89b2a6c09742812c42693a32d1058`.
- Compiler-enabled APK workflow [49553811137](https://github.com/mr-yadav07/Ch32_ide/actions/runs/49553811137) was still compiling the Android Bionic compiler at the last check. Re-fetch before making a completion claim.

## Remaining gates

1. Complete P0 source audit, edge-case tests, release-variant checks and focused documentation reconciliation.
2. Install the exact compiler-enabled APK on the phone and repeat app workflows.
3. Run physical WCH-LinkE/CH32V003 protection, mismatch, program/readback/reset, detach/reconnect and CDC loopback tests.
4. Research and implement additional MCUs one at a time, with independent build and programmer acceptance gates.
5. Complete signing, licence review, clean install and release checksum validation.

A passed Gradle build or APK artifact is not a phone test. A phone compiler test is not a physical flash test. Follow [Project Control](PROJECT_CONTROL.md) for the current active plan and evidence labels.
