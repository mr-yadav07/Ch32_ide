# Multi-MCU research and support gate

**Status:** research only. CH32 Studio currently builds and flashes CH32V003F4P6 only.

The purpose of this document is to prevent a chip name in a dropdown from being mistaken for a working backend. A target becomes build-enabled only after the correct ABI/runtime, WCH device SDK, startup code, linker memory map and a complete ELF/link test are integrated. Flashing has a separate gate: exact device identity, flash layout, protection handling, loader protocol, readback and physical validation.

## Candidate matrix

| Candidate | WCH board/SDK evidence | Compiler ABI family | Approx. memory reported by WCH board profile | Studio status |
|---|---|---|---|---|
| CH32V003F4P6 | WCH V003 board package | RV32EC / ILP32E | 16 KB Flash / 2 KB SRAM | **Implemented and user-tested** |
| CH32V006K8U6 | WCH V006 board package | RV32EC + WCH XW / ILP32E | 62 KB Flash / 8 KB SRAM | Not implemented |
| CH32X035G8U6 | WCH X035 board package | RV32IMAC + WCH XW / ILP32 | 62 KB Flash / 20 KB SRAM | Not implemented |
| CH32V103R8T6 | WCH V103 board package | RV32IMAC / ILP32 | 64 KB Flash / 20 KB SRAM | Not implemented |
| CH32V203C8T6 | WCH V203 board package | RV32IMAC + WCH XW / ILP32 | 64 KB Flash / 20 KB SRAM for this part | Not implemented |
| CH32V307VCT6 | WCH V307 board package | RV32IMAFC + WCH XW / ILP32F | 256 KB Flash / 64 KB SRAM | Not implemented |
| CH32L103C8T6 | WCH L103 board package | RV32IMAC + WCH XW / ILP32 | 64 KB Flash / 20 KB SRAM | Not implemented |

The compiler family labels above describe upstream toolchain multilib support, not tested CH32 Studio compiler invocations. The documented multilibs are `rv32ec/ilp32e` and `rv32ec_xwchc/ilp32e` for V00x, `rv32imac/ilp32` and `rv32imac_xwchc/ilp32` for V103/V20x/L103/X035, and `rv32imafc/ilp32f` plus its XW variant for V30x. V103 is the important exception: its QingKe V3A core does not use XW; V006 and other listed V00x parts use the XW variant. These multilibs exist in the upstream toolchain, but no additional CH32 Studio target is yet enabled.

## Why V002/V004/V005/V007 are not in the initial matrix

The inspected WCH Arduino core README presents several other V00x / M00x packages as forthcoming rather than as individually complete board profiles. Do not infer their exact flash/RAM map, package headers, linker files or device IDs from a sibling part. Add each ordering code only when its matching official SDK and memory map are available.

CH32F Cortex-M parts are a separate ARM/Thumb backend and are outside this RISC-V matrix.

## Required work for every candidate

1. Pin the exact WCH SDK repository commit and the exact ordering code/board variant.
2. Locate the device header, startup/vector table, SystemInit, peripheral/system source set and linker script for that exact part.
3. Confirm the SDK redistribution licence and required notices before copying vendor files into the app or repository.
4. Confirm the compiler `-march` / `-mabi`, ELF attributes and matching Clang runtime archive. A compiler accepting a flag does not prove the selected runtime is correct.
5. Add target-specific flash base, Flash size, SRAM size, reserved areas, stack/heap assumptions and linker assertions.
6. Build a minimal GPIO project and at least one peripheral project; check ELF attributes, map file, memory usage and BIN layout.
7. Add a dedicated WCH-LinkE device-ID mask, flash loader/algorithm, page/sector geometry and protection preflight for the part.
8. Test wrong-target refusal, protected-target refusal, erase/program, full readback comparison, reset and disconnect recovery on physical hardware.
9. Keep `buildSupported` and `programmerSupported` false until the respective gates pass.

## Source references

- OpenWCH Arduino CH32 core and board definitions: https://github.com/openwch/arduino_core_ch32
- CH32-aware LLVM/Clang toolchain and documented RISC-V multilibs: https://github.com/ch32-riscv-ug/ch32rv-toolchain
- WCH-Link software/user manual: https://www.wch-ic.com/downloads/WCH-LinkUserManual_PDF.html

The inspected OpenWCH SDK trees did not expose a clear top-level redistribution licence. That observation is not a legal conclusion; obtain the applicable vendor terms/permission before bundling SDK files. No additional vendor SDK source is copied by this research document.
