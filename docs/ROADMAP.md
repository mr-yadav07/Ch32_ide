# Engineering roadmap

See [ENGINEERING_PLAN.md](ENGINEERING_PLAN.md) for evidence and exit criteria and [TECHNICAL_DECISIONS.md](TECHNICAL_DECISIONS.md) for architecture decisions.

## M0 — Stable Android baseline
- [x] Align Kotlin package and Android namespace.
- [x] Pass clean Gradle debug build (run #16).
- [ ] Pin Gradle wrapper and CI dependencies.

## M1 — Android-native host compiler feasibility (critical path)
- [x] Add NDK-built Android arm64 executable packaging probe.
- [ ] Verify the packaged probe actually runs on the Realme C55.
- [ ] Build and package Android-Bionic CH32-aware Clang/LLD/objcopy host tools.
- [ ] Prove offline RV32EC/ILP32E compile/link on the phone.
- [ ] Produce and validate ELF, HEX, BIN, map and memory report.

## M2 — CH32V003F4P6 target package
- [ ] Pin startup, vector table, linker script, headers and runtime.
- [ ] Compile GPIO, timer and UART examples.
- [ ] Enforce Flash/RAM limits.

## M3 — WCH-LinkE integration
- [ ] Android USB permission and file-descriptor bridge.
- [ ] Validate physical WCH-LinkE descriptors and RISC-V mode.
- [ ] Identify target, flash, readback-verify and reset/run.

## M4 — Usable IDE workflow
- [ ] Project create/open/save, editor and diagnostics.
- [ ] Build/cancel/output/HEX export.
- [ ] USB selection and flash progress/recovery.

## M5 — Release
- [ ] Offline clean install and physical hardware test.
- [ ] Disconnect/recovery tests and license notices.
- [ ] Signed APK and checksums.

A milestone is not complete until its exit criteria pass.