# CH32 Studio — Evidence-based engineering plan

**Baseline:** 2026-12-15  |  **Phone:** Realme C55 / Android 15 / arm64  |  **MCU:** CH32V003F4P6  |  **Probe:** WCH-LinkE

## Goal
Deliver a safe vertical slice: edit C → offline compile → ELF/HEX/BIN → WCH-LinkE RV-mode detection → exact MCU identification → explicitly confirmed programming → byte-for-byte readback → reset/run.

## M1 — Android-native compiler — device-tested

The Android APK bundles Bionic/AArch64 compiler tools under `nativeLibraryDir`; target-side runtime and WCH SDK data are installed into app-private storage and SHA-256 verified.

The user ran the compiler with internet disabled on the Realme C55 and supplied this output:
- Android ARM64 executable launched.
- Clang accepted RV32EC / ILP32E and emitted an object file.
- WCH startup, SystemInit, RCC and project `main.c` compiled and linked.
- ELF32 RISC-V with RVE/RVC flags generated.
- ELF: 9,144 bytes; HEX: 1,429 bytes; BIN: 500 bytes.
- Memory report: 500 bytes text, 0 data, 256 bytes BSS.
- Linker assertions for 16 KB Flash and 2 KB SRAM passed.

Compiler `-L` warning cleanup moved the runtime library search path to the link step only. Each successful build now records SHA-256 digests for source, ELF, HEX and BIN. The app only enables export/flash when the current editor source and all build outputs match that manifest.

## M2 — CH32V003 target package — CI-tested

- [x] RV32EC / Zicsr / ILP32E compiler target.
- [x] Pinned WCH startup, SystemInit, RCC source, headers and linker script.
- [x] Flash/RAM linker assertions and ELF architecture checks.
- [x] ELF, Intel HEX and BIN generation on the phone.
- [ ] GPIO blink / timer / UART application examples and on-target runtime proof.

## M3 — WCH-LinkE programmer — implemented; one physical CH32V003 cycle confirmed

Observed from the user's WCH-LinkE screenshot:
- RV-mode VID:PID `1A86:8010`.
- Interface 0: class 255, subclass 128, protocol 85.
- Programming endpoints: command OUT `0x01`, command IN `0x81`, data OUT `0x02`, data IN `0x82`, all bulk with 64-byte max packets.
- The device also exposes separate serial and additional interfaces; the flash transport claims interface 0 only.

Android transport is implemented with `UsbDeviceConnection.bulkTransfer`. Protocol and CH32V003 flash-loader data are pinned to `ch32-rs/wlink` commit `97575ad4d1550b576774a5198a645124a3d07eda`, and the upstream MIT/Apache license texts are bundled.

The app:
1. Accepts only WCH RV mode `1A86:8010`, WCH-LinkE firmware variant 2 / 0x12, and the expected vendor-specific interface/endpoints.
2. Sets CH32V003 debug speed and identifies the target.
3. Requires family `0x09` and CH32V003F4P6 chip-ID mask `0x00300500`.
4. Rechecks the same USB device and target before flashing.
5. Requires read protection and write protection to both report unprotected. It never invokes auto-unprotect.
6. Writes the verified raw BIN to code Flash base `0x08000000), runs the CH32V003 1024-byte write-pack / 64-byte USB packet loader flow, reads back and compares every firmware byte, then sends soft reset.
7. Reports failure on command, block acknowledgement, target, protection or readback mismatch.

The user has physically confirmed one CH32V003F4P6 cycle on 2026-12-13: chip ID `0x00300500`, 804-byte firmware programmed, byte-for-byte readback matched, reset sent and RGB GPIO behaviour executed.

Still pending on hardware:
- [ ] Re-run protection-query and protected-target abort tests.
- [ ] Re-run wrong-target / wrong-ID refusal tests.
- [ ] Repeat disconnect/reconnect and failure recovery tests.
- [ ] Verify CDC serial loopback and UART command flow.

CI validates Android compilation and packaging. It does not validate the USB protocol against every probe firmware revision or MCU.

## M4 — IDE and release readiness

- [x] Project/editor, import/export, output console and build action.
- [x] Source-bound firmware manifest and stale-output protection.
- [x] Flash action requires a target identity and explicit destructive-operation confirmation.
- [x] CI builds Android APK and validates target toolchain.
- [x] User tested the programmer-enabled APK and confirmed CH32V003F4P6 flash/readback plus GPIO execution.
- [ ] Physical CDC serial monitor / UART command loopback test.
- [ ] Repeated runtime/device tests, signed release build and size optimization (deferred until functionality is stable).

## M5 — Project workspace and library manager

- [x] App-private project workspace with nested directories and files.
- [x] Create, open, save, rename and delete project entries with canonical-path checks; protect `main.c` and project metadata.
- [x] Project ZIP import/export with file-count, per-file and total expanded-size limits.
- [x] Bundled offline library catalogue and package install.
- [x] User-provided offline library ZIP import with manifest and computed SHA-256 digests.
- [x] HTTPS online library catalogue, package downloads and per-file SHA-256 verification.
- [x] Dependency and target-compatibility checks, staging install and uninstall.
- [x] Build project C/assembly sources plus compatible installed-library C sources and include directories.
- [x] Fingerprint all project/library inputs and firmware outputs before flashing.
- [x] Per-project library version pins persisted in project metadata and ZIP export/import.
- [x] One installed version per package ID selected at build time; pinned versions are enforced.
- [x] Project-local static `.a` archives and restricted LLD symbol-wrap/undefined flags linked into the build.
- [x] Build manifests now include project configuration, SDK, runtime and bundled native tool hashes.
- [x] Library uninstall is blocked when installed dependents or project version pins refer to the package.
- [x] Project/library ZIP import rejects duplicate file paths.
- [ ] Multi-target compiler, SDK and programmer profiles remain a separate milestone.
