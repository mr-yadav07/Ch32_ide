# CH32 Studio — Multi-MCU research and support gate

## Current support matrix

**CH32V003F4P6 remains the only production build-enabled and flash-enabled target.**

The catalog registers these additional targets for selection/resource diagnostics, but their production build and programming gates remain disabled:

- CH32V003 variants: CH32V003A4M6, CH32V003F4U6, CH32V003J4M6.
- CH32VM00X: 28 CH32V002, CH32V004, CH32V005, CH32V006, CH32V007 and CH32M007 ordering codes.

The VM00X resource installer uses a pinned WCH SDK bundle and refuses an unverified online substitute when the required offline bundle is absent. The compile/link probe is diagnostic only. It does not establish that each part's clock tree, peripheral configuration, interrupt behaviour, memory reservations or flash programming path is production-ready.

## Compiler profile and caveats

The current VM00X diagnostic uses the baseline rv32ec_zicsr / ilp32e Clang profile and matching runtime. WCH family metadata may describe additional XW/M-subset capabilities; this Studio profile intentionally does not emit optional instructions. ELF flags and successful linking are necessary but not sufficient proof of exact silicon compatibility.

Memory capacities are represented per ordering code in McuEnvironmentCatalog.kt. Treat those values as profile inputs pending datasheet/source cross-checks for each exact part.

## Required gates before enabling a target

1. Pin the exact ordering-code datasheet, SDK revision and applicable redistribution terms.
2. Verify device macro selection, startup/vector table and SystemInit for that exact part.
3. Verify compiler march/mabi, ELF attributes and matching runtime archive.
4. Verify Flash/RAM bases, capacities, reserved regions, stack/heap and linker assertions.
5. Compile/link representative GPIO and peripheral projects; inspect ELF, map, HEX and BIN outputs.
6. Confirm exact chip ID, flash geometry, protection semantics and loader behaviour.
7. Test wrong-target/protected-target refusal, erase/program, full readback, reset and disconnect recovery on physical hardware.
8. Keep build and programmer gates independently disabled until their own acceptance criteria pass.

CH32F Cortex-M parts require a separate ARM/Thumb toolchain and are outside this RISC-V backend.

## Licensing

WCH source notices are retained. Public repository availability is not a redistribution grant. Confirm the applicable WCH EVT/SDK terms before shipping vendor sources in a public APK. See [THIRD_PARTY_NOTICES.md](../toolchain/THIRD_PARTY_NOTICES.md).
