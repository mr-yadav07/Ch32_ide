# CH32 Studio

Native Android IDE for WCH CH32 microcontrollers.

**First production target:** CH32V003F4P6 · Android arm64-v8a · WCH-LinkE.

## Implemented in source

- Android-native Clang/LLD host tools for RV32EC / ILP32E firmware builds.
- CH32V003 startup, SystemInit, RCC source, device headers and linker script.
- Project workspace with nested files/folders, project settings, source import/export, ZIP import/export and Code / Files / Build Output panels.
- Debounced source autosave and protection against overwriting source after failed reads/saves.
- App-wide offline/online Library Manager with SHA-256 verification, dependency handling and project-level version pins.
- Project-local static .a archives and restricted linker flags.
- ELF, Intel HEX and BIN generation, memory-bound checks and firmware freshness manifests.
- Build output, cancellation and input-mutation checks.
- Android USB enumeration/permission flow, WCH-LinkE RV-mode detection and CH32V003 identity/protection checks.
- WCH-LinkE CDC-ACM serial monitor and command sender.

## MCU support boundary

**CH32V003F4P6 is the only programmer-enabled target.**

All 32 registered CH32V003 package and CH32VM00X ordering codes are build-enabled after target-matrix compile/link validation. CH32V203K8T6 (QingKe V4B, RV32IMAC, LQFP32) is listed as an experimental selectable target; its separate SDK compile/link validation and WCH-LinkE flash backend must pass before build/programming are enabled. Programming remains enabled only for CH32V003F4P6; the other 31 targets are build-only. A successful compile/link probe does not establish exact-device peripheral behaviour or authorize flashing.

The current production compiler path supports C and assembly. C++/libc++ project builds are not enabled. A signed release APK has not been published.

## Validation evidence

Earlier user-confirmed device evidence includes offline CH32V003 compilation and one WCH-LinkE program/readback/reset cycle. Those results predate the current branch head and are not proof of the latest APK.

Current automated evidence must be read from GitHub Actions for the exact branch head. Android CI and compiler-enabled APK generation are separate from installation on a phone and physical MCU validation.

## Still pending

- Complete source/lifecycle/accessibility audit and remaining regression coverage.
- Latest-head Android and compiler-enabled workflows, plus APK content inspection.
- Gradle wrapper decision and repeatable developer build instructions.
- Release signing, clean-install checks, licence review and checksum publication.
- Latest APK installation and full phone workflow regression (user task).
- Physical USB/serial/programmer safety and recovery tests (hardware task).
- Additional MCU programmer support only after exact-device validation.

See [Release signing](docs/RELEASING.md), [Project control](docs/PROJECT_CONTROL.md), [engineering plan](docs/ENGINEERING_PLAN.md), [Android toolchain](docs/ANDROID_TOOLCHAIN.md), [hardware notes](docs/HARDWARE.md), [library/workspace guide](docs/LIBRARY_AND_WORKSPACE.md), [multi-MCU research](docs/MULTI_MCU_RESEARCH.md), [audit report](docs/AUDIT_REPORT.md) and [technical decisions](docs/TECHNICAL_DECISIONS.md).
