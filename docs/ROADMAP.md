# Engineering roadmap

## Milestone 0 — Android shell
- [x] Kotlin/Compose application structure
- [x] CH32V003 target identity in UI
- [x] Explicit non-functional Build/Flash states
- [ ] Verify Gradle build on CI and physical device

## Milestone 1 — Local compiler
- Select a reproducible RISC-V GCC release and record version, checksum and license notices.
- Package Android-compatible compiler binaries for supported ABIs (initially arm64-v8a).
- Run compiler locally and capture stdout, stderr and exit code.
- Add CH32V003 linker script, startup code, headers and libraries.
- Produce ELF and convert to Intel HEX/BIN.
- Validate flash/RAM usage against the selected MCU.

## Milestone 2 — Projects and editor
- Create/open/save projects using Android Storage Access Framework.
- C source editor, tabs, diagnostics and project tree.
- GPIO, timer, UART and ADC examples.

## Milestone 3 — WCH-LinkE
- Enumerate USB devices using Android USB Host API.
- Request USB permission and claim correct interfaces/endpoints.
- Verify WCH-LinkE protocol against device documentation and hardware.
- Detect target, erase/program/verify.
- Never claim success without device-side verification.

## Milestone 4 — Reliability
- Offline clean-install test.
- Disconnect/reconnect and interrupted-flash recovery.
- Physical tests with WCH-LinkE and CH32V003F4P6.
- Signed APK and reproducible release instructions.

## Constraints
- No remote build service.
- No mandatory third-party IDE.
- No runtime download requirement for compiler or target packages.
- Preserve upstream license notices and publish source modifications.
