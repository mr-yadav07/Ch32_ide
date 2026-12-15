# Multi-MCU research and support gate

**Status:** CH32V003F4P6 is the only build- and flash-enabled Studio target. CH32V004 is now a researched build-only candidate; it is not implemented or selectable.

A chip name in a dropdown is not a working backend. Build support requires the correct ABI/runtime, device SDK, startup/vector table, SystemInit, linker memory map and complete ELF/link validation. Flashing has a separate gate: exact device identity, flash layout, protection handling, loader protocol, readback and physical validation.

## Candidate matrix

| Candidate | Core / upstream compiler profile | Memory | Studio status |
|---|---|---:|---|
| CH32V003F4P6 | QingKe V2A; RV32EC / ILP32E | 16 KB Flash / 2 KB SRAM | **Implemented; historical user phone + hardware test** |
| CH32V004F6P1 / F6U1 | QingKe V2C; upstream board profile RV32ECXW / ILP32E | 32 KB Flash / 6 KB SRAM | Researched; build-only candidate, not implemented |
| CH32V006K8U6 | QingKe V2C; RV32ECXW / ILP32E | 62 KB Flash / 8 KB SRAM | Not implemented |
| CH32X035G8U6 | RV32IMAC + WCH XW / ILP32 | 62 KB Flash / 20 KB SRAM | Not implemented |
| CH32V103R8T6 | QingKe V3A; RV32IMAC / ILP32 | 64 KB Flash / 20 KB SRAM | Not implemented |
| CH32V203C8T6 | RV32IMAC + WCH XW / ILP32 | 64 KB Flash / 20 KB SRAM for this part | Not implemented |
| CH32V307VCT6 | RV32IMAFC + WCH XW / ILP32F | 256 KB Flash / 64 KB SRAM | Not implemented |
| CH32L103C8T6 | RV32IMAC + WCH XW / ILP32 | 64 KB Flash / 20 KB SRAM | Not implemented |

The upstream board metadata lists `rv32ecxw/ilp32e` for both QingKe V2A and V2C. The current Studio V003 build intentionally uses the baseline Clang target `rv32ec_zicsr/ilp32e`; do not assume that the upstream GCC `rv32ecxw` spelling maps directly to the correct Clang feature string or runtime archive. Validate the exact Clang march and multilib before enabling V004.

## CH32V004 evidence and caveats

Official WCH datasheet page: https://www.wch.cn/downloads/CH32V004DS0_PDF.html

- The datasheet applies to **CH32V004F6P1** and **CH32V004F6U1** and describes a 32 KB Flash general-purpose RISC-V MCU with peripherals including ADC, DMA, timers, USART, I2C and SPI.
- The CH32VM00X source family in OpenWCH's public core includes the generic `startup_ch32v00X.S`, `system_ch32v00X.c`, `core_riscv.h`, peripheral source/header tree and `Link.ld`.
- The family linker script contains a CH32V004/CH32V005 memory option of 32 KB Flash and 6 KB RAM, but that option is commented out; the active default is 62 KB / 8 KB for V006/V007. A V004-specific linker script must explicitly select the 32K/6K map.
- The WCH `ch32v00X_flash.c` source has a dedicated `CH32V004 || CH32V005` branch. The device-ID source lists F6P1 as `0x004006x0` and F6U1 as `0x00410600`.
- **Upstream header issue to resolve:** `system/CH32VM00X/SRC/Peripheral/inc/ch32v00X.h` currently has a default-selection condition that excludes V002/V005/V006/V007 but omits V004. If `CH32V004` is defined, that condition can still select the default CH32V006 macro. The V004 backend must patch or otherwise safely resolve this, and tests must prove V004 does not accidentally compile as V006. The header's later peripheral guards also distinguish V005/V006/V007 from V004.
- WCH-LinkUtility's official support list includes the CH32V00X family. The open-source `wlink` project also has CH32V00X family/device-ID references. Neither fact proves that Studio's current custom WCH-LinkE flash implementation safely programs V004.

Source references:
- OpenWCH core and CH32VM00X family SDK: https://github.com/openwch/arduino_core_ch32/tree/7f90a12469c28158c173ff3be0ddea63a49d97fc/system/CH32VM00X
- Upstream board/compiler metadata: https://github.com/openwch/arduino_core_ch32/blob/7f90a12469c28158c173ff3be0ddea63a49d97fc/tools/makeboards.py
- CH32 RISC-V family/core catalogue: https://github.com/ch32-riscv-ug
- WCH-LinkUtility official support list: https://www.wch.cn/downloads/WCH-LinkUtility_ZIP.html
- WCH-LinkE community implementation: https://github.com/ch32-rs/wlink

## V004 implementation plan

1. Pin the exact OpenWCH SDK commit and confirm redistribution terms/notices before vendoring any source.
2. Vendor only the required CH32VM00X core/header/startup/SystemInit/peripheral sources into an isolated `toolchain/ch32v004/` directory, retaining original WCH copyright and licence files.
3. Patch the V004 device macro selection explicitly; add tests that reject accidental V006 selection and validate the V004 device-ID constants.
4. Create a V004-specific linker script with 32 KB Flash, 6 KB SRAM, verified stack/heap reservations and explicit linker assertions.
5. Extend target profiles with target-specific `march`, `mabi`, SDK root, startup/system sources and linker script. Keep shared editor/workspace/library UI unchanged.
6. Build a minimal GPIO project and a peripheral project; validate ELF RVE attributes, program headers, map file, memory boundaries, HEX and BIN output with a pinned reference compiler and the Android compiler.
7. Initially set `buildSupported=true` only after those gates pass and keep `programmerSupported=false`.
8. Add V004 chip identification only after validating the ID mask. Enable Flash only after exact loader/geometry/protection implementation, wrong-target refusal and physical WCH-LinkE program/readback/reset/recovery tests pass.

## Required work for every candidate

1. Pin exact ordering code, WCH SDK commit and board variant.
2. Confirm compiler `-march` / `-mabi`, ELF attributes and matching runtime archive.
3. Add target-specific Flash/RAM sizes, bases, reserved areas and linker assertions.
4. Compile/link minimal GPIO and peripheral projects; inspect map, memory and BIN layout.
5. Add target-specific device-ID mask, flash loader, page/sector geometry and protection preflight.
6. Test wrong-target/protected-target refusal, erase/program, full readback, reset and disconnect recovery on physical hardware.
7. Keep `buildSupported` and `programmerSupported` independently false until their gates pass.

CH32F Cortex-M parts require a separate ARM/Thumb backend and are outside this RISC-V plan.

## Licensing boundary

The inspected public OpenWCH source tree contains WCH copyright notices but did not expose an unambiguous top-level licence file at the pinned revision. This is not a legal conclusion. Confirm the applicable WCH EVT/SDK terms before copying or redistributing vendor source in the app. No additional vendor SDK source is copied by this research document.
