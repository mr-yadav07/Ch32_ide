# CH32 Studio Multi-MCU Expansion Research

**Research date:** 2026-12-13  
**Repository audited:** `mr-yadav07/Ch32_ide`  
**Audited branch:** `audit/target-toolchain`  
**Audited baseline commit:** `eb961b69382b7845020b50157933233d2a2a0a52`  
**Status:** Research and architecture proposal; this document does not itself add multi-MCU support.

---

## 1. Executive summary

CH32 Studio should evolve from a CH32V003F4P6-specific IDE into a **data-driven multi-target RISC-V IDE**.

The existing Android ARM64 Clang/LLD build and CH32V003 path are a strong foundation. A single RISC-V compiler installation can serve multiple WCH QingKe ISA/ABI profiles, provided each target selects a compatible runtime, startup implementation, linker script, device headers, memory map and programmer strategy.

The most valuable upstream discovery is the machine-readable catalogue at [ch32-riscv-ug/ch32-device-data](https://github.com/ch32-riscv-ug/ch32-device-data). It contains part, core, ISA, memory, package, device-ID, debug-interface, flash geometry/programming, register, peripheral and pin-routing data. CH32 Studio should consume a pinned revision of this data, validate it, and generate its own reviewed target manifests.

**Recommended order:** finish the CH32V00x low-cost family first (V003, V002, V004, V005, V006, V007, M007), then add V103, then V20x/V205 and later families. Do not advertise a family as supported merely because Clang can compile its ISA.

## 2. Audit of the current CH32 Studio baseline

The audited implementation has a working vertical build/program path for CH32V003F4P6:

`C source -> native Clang -> LLD/ELF -> HEX/BIN -> WCH-LinkE -> flash -> readback verification`

The Android host toolchain is ARM64. The target profile is RV32EC / ILP32E, and the existing target SDK is under `toolchain/ch32v003/`.

### Current single-target assumptions to remove

The current implementation has target-specific assumptions in the following areas:

- `ToolchainRunner.kt`: target SDK/resource resolution assumes CH32V003.
- Compiler configuration: architecture and ABI are fixed to RV32EC / ILP32E.
- Runtime library selection: fixed to the RV32EC / ILP32E runtime.
- Linker configuration: fixed to the CH32V003F4P6 linker script.
- Memory validation: fixed to 16 KiB Flash and 2 KiB SRAM.
- ELF validation: checks the RVE profile rather than validating against the selected target.
- Build manifest: identifies CH32V003F4P6 as the target.
- `WchLinkEProgrammer.kt`: currently validates the CH32V003F4P6 target rather than resolving a family-specific programming strategy.
- UI target selection: fixed to the CH32V003F4P6.

The first refactor should separate target selection from compiler invocation. Avoid copying the current runner and programmer into one class per MCU.

## 3. Upstream ecosystem findings

### 3.1 Machine-readable device data

Repository: https://github.com/ch32-riscv-ug/ch32-device-data

The inspected index includes:

| Dataset | Useful content |
|---|---|
| `index/series.csv` | Series, family, QingKe core, ISA, memory, packages and confidence |
| `index/parts.csv` | Exact orderable part, package, pin count, memory, clock and peripherals |
| `index/device_ids.csv` | Device ID, ID address, don't-care mask and evidence |
| `index/debug_interfaces.csv` | SWIO or two-wire SDI pads |
| `index/flash_geometry.csv` | Page/fast/block erase and programming geometry |
| `index/flash_program_method.csv` | Buffer width, commit sequence and erase method |
| Register/peripheral indexes | Register layouts, peripheral bases, timers, DMA and capabilities |
| Pinout/routing indexes | Package pin mapping and alternate-function routing |

The catalogue includes confidence and evidence fields. Preserve those fields in the generated source data; do not silently promote inferred/reference values to confirmed values.

**Data ingestion rules:**

1. Pin an exact upstream commit SHA.
2. Verify the upstream SHA-256 manifest before ingestion.
3. Generate a normalized internal manifest.
4. Validate required fields and reject contradictory or unsupported values.
5. Record upstream revision and generation time in the app.
6. Do not fetch a moving `main` branch at build time or runtime.
7. Keep hand-reviewed overrides in a separate file with rationale and source.

### 3.2 Compiler and runtime

Repository: https://github.com/ch32-riscv-ug/ch32rv-toolchain

The inspected README describes a RISC-V-only Clang + LLD toolchain with picolibc, compiler-rt, libc++, GDB and per-ISA multilib runtime directories. Clang selects the runtime from `-march` and `-mabi` via `multilib.yaml`.

The documented runtime matrix is:

| Runtime profile | ABI | Series listed by upstream |
|---|---|---|
| RV32EC | ILP32E | CH32V003, V00x, M007 |
| RV32IMC | ILP32 | CH32V205, M030 |
| RV32IMAC | ILP32 | V103 (without XW), V20x, L103, X035, V407 |
| RV32IMAFC | ILP32F | V30x, X315, H41x |

Each profile has a build with and without WCH's XW extension. Upstream notes that every QingKe core except V3A and V4A has XW. Do not enable XW solely from a series name; derive it from the selected core/device data and validate it against the compiler's supported target profile.

**Important compatibility caveat:** the device catalogue's ISA strings and the compiler's multilib labels are not necessarily identical textual strings. The build profile must be a reviewed mapping between the selected core, ISA extensions, ABI and an actually shipped runtime. Never synthesize `-march` by mechanically lowercasing a catalogue ISA string.

Useful compiler flags and concepts from the upstream README:

- Target triple: `riscv32-unknown-elf`.
- Explicit `-march` and `-mabi` per target.
- `-nostdlib -nostartfiles` when supplying the target's startup code.
- Explicit libraries when using `-nostdlib`: `-lc -lclang_rt.builtins`; C++ adds `-lc++ -lc++abi`.
- Runtime selection comes from multilib metadata, not a hardcoded per-chip archive path.
- C++ runtime is constrained: no exceptions, RTTI or threads; use `-fno-exceptions -fno-rtti`.
- Floating-point printf support is not enabled by default in picolibc.
- WCH fast-interrupt attributes depend on QingKe HPE and startup configuration.

The upstream README explicitly warns that GCC projects are not automatically drop-in compatible with Clang: GCC-only options and certain naked-function constructs may fail. Provide a compatibility diagnostic rather than promising that all Arduino/WCH GCC code will compile unchanged.

### 3.3 WCH Arduino core as a configuration reference

Repository: https://github.com/openwch/arduino_core_ch32

Inspected files: `platform.txt` and `boards.txt`.

The Arduino core confirms that target configuration is more than `-march`:

- It selects the exact part/board and series.
- It selects QingKe core, architecture and ABI.
- It selects a series-specific SDK include tree.
- It selects startup sources and a linker script.
- It supplies target-specific clock definitions.
- It selects WCH-LinkE or WCH-ISP upload tools.
- It supplies size limits and optional peripheral/core definitions.

The core uses WCH GCC and WCH OpenOCD. It is a valuable reference for target settings and device support, but it does not prove that every one of its GCC-based libraries can be compiled by the current Clang build.

### 3.4 CH32FUN as an additional reference

Repository: https://github.com/cnlohr/ch32fun

CH32FUN provides a compact bare-metal development framework and examples for several CH32 parts. It is useful for studying lightweight startup, peripheral access and small-device examples. Its build system uses GCC-specific assumptions in places, so it should be treated as a source/reference ecosystem rather than assumed to be Clang-compatible without tests.

---

## 4. MCU family coverage and priority

The device catalogue currently describes the following RISC-V series/families. Memory figures below are series-level catalogue values where available; exact orderable part and package data must be taken from `parts.csv`.

### Priority 1 — low-cost CH32V00x / M007

| Series | Core | Catalogue ISA | Flash | SRAM | Recommendation |
|---|---|---|---:|---:|---|
| CH32V003 | QingKe V2A | RV32EC | 16 KiB | 2 KiB | Existing baseline |
| CH32V002 | QingKe V2C | RV32EmC | 16 KiB | 4 KiB | Add after profile validation |
| CH32V004 | QingKe V2C | RV32EmC | 32 KiB | 6 KiB | High priority |
| CH32V005 | QingKe V2C | RV32EmC | 32 KiB | 6 KiB | High priority |
| CH32V006 | QingKe V2C | RV32EmC | Part-dependent | Part-dependent | High priority |
| CH32V007 | QingKe V2C | RV32EmC | 62 KiB | 8 KiB | High priority |
| CH32M007 | QingKe V2C | RV32EmC | 62 KiB | 8 KiB | Add after V00x |

The WCH Arduino core groups V003 and V006 under the compact V00x board support and shows the V003/V006 compiler configuration as `rv32ecxw / ilp32e`. The device catalogue labels the V2C ISA as `RV32EmC`, while the CH32 LLVM toolchain README groups V00x in its RV32EC runtime row. This is exactly why CH32 Studio must use an explicit, tested target-profile mapping rather than deriving flags from the ISA label.

### Priority 2 — CH32V103

| Series | Core | ISA | Catalogue memory |
|---|---|---|---|
| CH32V103 | QingKe V3A | RV32IMAC | Part-specific; inspect exact orderable part |

The toolchain README identifies V103 as RV32IMAC without XW. This is an important negative test: a target profile must not enable XW for V3A.

### Priority 3 — V20x and V205

| Series | Core | ISA | Catalogue memory |
|---|---|---|---|
| CH32V203 | QingKe V4B, with an orderable-part exception | RV32IMAC | Part-specific |
| CH32V205 | QingKe V3B | RV32ICBM-X | 256 KiB Flash / 32 KiB SRAM |
| CH32V208 | QingKe V4C | RV32IMAC | 128 KiB Flash / 64 KiB SRAM |

Do not assume V203 and V205 are interchangeable. The catalogue identifies a V203 orderable-part exception using the V205 datasheet/core classification. Exact part-number data must control target selection.

### Priority 4 — larger performance families

| Series | Core | ISA |
|---|---|---|
| CH32V303 / V305 / V307 / V317 | QingKe V4F | RV32IMACF |
| CH32V407 / V467 | QingKe V3V | RV32IMABCV-X |
| CH32X033 / X035 | QingKe V4C | RV32IMAC |
| CH32X305 / X315 | QingKe V3F | RV32IMAFBC-X |
| CH32L103 / M103 | QingKe V4C | RV32IMAC |
| CH32M030 | QingKe V3B | RV32IMCB |

These require additional validation of floating-point ABI, vector/packed extensions, peripheral libraries, larger memory layouts and debug support.

### Priority 5 — multi-core H41x

CH32H415/H416/H417 uses a dual-core architecture (QingKe V5F + V3F). This must be modeled as two build targets/cores within one physical device, not as one ordinary single-core compiler profile. The H417 datasheet and processor manuals are required before implementing image placement, boot sequencing, inter-core communication or debug.

---

## 5. Programming and debugging are family-specific

Do not extend the existing CH32V003 programming algorithm by changing only the device ID.

### 5.1 Debug interface catalogue

The inspected `debug_interfaces.csv` distinguishes at least:

- One-wire SWIO: examples include V003, V002, V004.
- Two-wire RISC-V SDI: examples include V103, V203, V208, V303, X033 and X035.
- Families that list both modes or additional clock pins: examples include V005/V006, V205, V407 and H417.

Examples of catalogue pad names:

| Series | Interface | Data pin | Clock pin |
|---|---|---|---|
| V003 | SWIO | PD1 | — |
| V004 | SWIO | PD1 | — |
| V006 | SDI / dual-mode | PD1 | PB3 |
| V103 | RV-SWD / 2-wire SDI | PA13 | PA14 |
| V203 | RV-SWD / 2-wire SDI | PA13 | PA14 |
| X035 | RV-SWD / 2-wire SDI | PC18 | PC19 |

These are MCU pad names, not package pin numbers. The package-specific pinout must be resolved separately.

### 5.2 Flash programming is not one universal algorithm

The inspected flash indexes show significant differences:

| Family | Page erase | Fast-program size | Buffer width / method |
|---|---:|---:|---|
| V003 | 1 KiB | 64 B | 32-bit buffer |
| V006 | 1 KiB | 256 B | 32-bit buffer |
| V103 | 1 KiB | 128 B | 128-bit buffer |
| V205 | 2 KiB | 256 B | 32-bit buffer |
| V20x | 4 KiB | 256 B | Direct page programming |
| V307 | 4 KiB | 256 B | Direct page programming |
| V407 | 4 KiB | 256 B | Direct page programming |
| X035 | 1 KiB | 256 B | 32-bit buffer |
| X315 | 4 KiB | 256 B | Direct page programming |
| H417 | 4 KiB | 256 B | Direct page programming |

The flash catalogue also records family-specific control bits, erase modes, dual-mode geometry and blank-check patterns. A generic flash writer that assumes a 1 KiB page and 32-bit buffer is unsafe for the other families.

**Recommendation:** separate programmer transport from flash algorithm:

- `WchLinkTransport`: USB endpoints, packet framing, link identification and connection lifecycle.
- `DebugProtocol`: SWIO / SDI attach, halt, reset, memory read/write and status.
- `FlashAlgorithm`: family-specific erase/program/verify operations.
- `TargetProbe`: device-ID reading, mask matching and target validation.
- `ProtectionPolicy`: read-only protection status and explicit user-confirmed destructive operations.

Initially, prefer the vendor-supported WCH OpenOCD / WCH-LinkE workflow where compatible. Native Android implementation should be extended only with verified protocol and flash-algorithm tests.

### 5.3 Safety rules

- Never infer an exact part solely from a partially masked device ID if multiple orderable parts share that ID.
- Never automatically unprotect a device.
- Do not erase until the target ID, memory range, selected algorithm and user intent are validated.
- Check image address ranges against the exact target memory map.
- Read back and compare the programmed image.
- Keep a per-family tested status; compilation support is not programming support.

---

## 6. Proposed CH32 Studio architecture

### 6.1 Target manifest

Introduce a versioned manifest per exact orderable part, for example:

`targets/ch32v003f4p6/target.json`

Proposed schema:

```json
{
  "schemaVersion": 1,
  "partNumber": "CH32V003F4P6",
  "series": "CH32V003",
  "family": "CH32V003",
  "package": "TSSOP20",
  "core": "QingKe V2A",
  "compilerProfile": "rv32ec-ilp32e-xwchc",
  "clockHz": 48000000,
  "memory": {
    "flashBytes": 16384,
    "sramBytes": 2048,
    "flashBase": "0x08000000"
  },
  "sdk": {
    "includeDir": "toolchain/ch32v003/include",
    "startup": "toolchain/ch32v003/startup/startup_ch32v00x.S",
    "linkerScript": "toolchain/ch32v003/linker/ch32v003f4p6.ld"
  },
  "debug": {
    "protocol": "swio",
    "dataPad": "PD1"
  },
  "flash": {
    "algorithm": "ch32v003",
    "pageEraseBytes": 1024,
    "fastProgramBytes": 64,
    "bufferWidthBits": 32
  },
  "support": {
    "compile": "tested",
    "flash": "tested",
    "debug": "not-tested"
  }
}
```

This is a design example, not a validated final schema. Keep uncertain fields nullable and preserve source confidence.

### 6.2 Core Kotlin components

Proposed separation:

- `TargetCatalog`: loads and validates installed manifests.
- `TargetDescriptor`: immutable exact-part description.
- `CompilerProfileResolver`: maps core/ISA/ABI to supported Clang runtime.
- `SdkResolver`: resolves headers, startup and libraries.
- `LinkerConfigResolver`: resolves linker script and memory symbols.
- `BuildPlanner`: produces a deterministic build plan.
- `ToolchainRunner`: executes the plan without knowing a particular MCU.
- `ElfInspector`: checks ELF architecture, ABI, entry point and load segments.
- `TargetMemoryValidator`: validates every load segment against the selected memory map.
- `ProgrammerRegistry`: chooses a supported programmer backend.
- `WchLinkTransport`: shared USB transport.
- `FlashAlgorithmRegistry`: selects exact family flash algorithm.
- `DeviceIdMatcher`: compares ID using family/part masks and reports ambiguity.
- `SupportMatrix`: exposes compile / flash / debug / physical-test status independently.

### 6.3 Build pipeline

```text
User selects exact part
        |
        v
TargetCatalog validates manifest
        |
        v
CompilerProfileResolver selects -march/-mabi/runtime
        |
        v
SdkResolver selects headers/startup/libraries
        |
        v
LinkerConfigResolver selects linker script
        |
        v
BuildPlanner creates reproducible command plan
        |
        v
Clang compiles -> LLD links -> ELF
        |
        v
ElfInspector + TargetMemoryValidator
        |
        v
HEX/BIN export
        |
        v
ProgrammerRegistry -> target-specific flash algorithm
        |
        v
Readback verification
```

### 6.4 Build configuration must be reproducible

Store the selected target ID, manifest version, compiler version, runtime profile, SDK revision, startup file, linker script and build flags in a build report. A project must not silently change target settings after an SDK/database update.

---

## 7. SDK strategy

Use official WCH EVT SDKs as the primary source for:

- CMSIS-like device headers and register definitions.
- Peripheral headers and driver sources.
- Startup assembly and interrupt vector tables.
- System clock initialization.
- Linker scripts and memory definitions.
- Peripheral examples and board-specific configuration.

The Arduino core is useful as a secondary reference for exact board variants, compile flags, linker configuration and upload tool selection.

CH32FUN is useful for small bare-metal examples and lightweight peripheral access.

**Do not mix startup files, linker scripts or peripheral headers across families just because the peripheral names look similar.** Register layouts and interrupt numbering can differ.

For Clang compatibility, create a test suite for each imported SDK:

1. Compile every startup assembly file.
2. Compile a minimal C file including the main device header.
3. Compile one GPIO example.
4. Compile one timer/interrupt example.
5. Link using the family's linker script.
6. Inspect ELF architecture and segments.
7. Check Flash/SRAM size limits.
8. Program only on a verified physical target.

---

## 8. Recommended implementation phases

### Phase 0 — stabilize existing V003 (no regression)

- Preserve current working V003 manifest and build output.
- Convert hardcoded V003 paths into a manifest without changing output.
- Add golden build tests comparing ELF/HEX/BIN and memory validation.
- Ensure no automatic protection changes.

### Phase 1 — target framework

- Add `TargetDescriptor` and `CompilerProfile`.
- Add schema validation and manifest versioning.
- Add explicit compiler runtime resolution.
- Make ELF checks target-aware.
- Keep UI on V003 until the new resolver passes regression tests.

### Phase 2 — CH32V00x expansion

- Add V002, V004, V005, V006 and V007 exact-part manifests.
- Import the correct WCH family SDK and startup/linker files.
- Add compile-only CI for every selected part.
- Validate device IDs and flash geometry from evidence.
- Test each physical chip before marking flash support.

### Phase 3 — V103

- Add RV32IMAC / ILP32 target profile without XW.
- Add V103 SDK and startup/linker support.
- Add two-wire SDI transport/programming validation.
- Verify the V103-specific flash algorithm and buffer width.

### Phase 4 — V20x / V205

- Add V4B/V4C and V3B profiles where applicable.
- Handle part-level core exceptions.
- Add 2 KiB/4 KiB flash page differences and direct programming where required.
- Validate package pin maps and larger memory regions.

### Phase 5 — V30x, V40x, X035, X315, L103, M030

- Add F and vector/packed ISA profiles only where runtimes exist.
- Validate floating-point ABI and extension support.
- Add family-specific SDK, linker and flash implementations.
- Expand debugging and peripheral support incrementally.

### Phase 6 — H41x

- Add multi-core project model.
- Separate core-specific compiler profiles and memory regions.
- Implement boot/application image layout and debug selection.
- Require hardware validation before enabling programming.

---

## 9. Test and release gates

Every exact part should have independent status for:

| Capability | Required evidence |
|---|---|
| Listed | Exact part exists in catalogue |
| Compile | Minimal C and startup build passes |
| Link | Correct ELF and memory map |
| SDK | Device headers and peripheral compile tests pass |
| Flash | Erase/program/readback verified on hardware |
| Debug | Attach, halt, register/memory read tested |
| Physical | Actual package/board tested |
| Release | Regression suite passes on Android ARM64 |

Suggested support labels:

- **Listed** — database entry only.
- **Compile-ready** — compiler, runtime, SDK and linker validated.
- **Flash-tested** — hardware programming and readback passed.
- **Debug-tested** — debug attach and control passed.
- **Fully tested** — compile, flash, debug and peripheral smoke tests passed.

Never show a chip as fully supported based only on a successful compile.

---

## 10. Immediate engineering tasks

1. Add a CH32V003F4P6 target manifest and make the current build use it.
2. Remove fixed memory constants from `ToolchainRunner`.
3. Replace the RVE-only ELF check with target-profile-aware ELF validation.
4. Add a compiler-profile registry backed by the installed multilib metadata.
5. Add V004 as the first new target candidate; confirm its exact compiler profile against WCH's board configuration and the LLVM runtime matrix before compiling.
6. Import V004 SDK/startup/linker assets and make a compile-only CI job.
7. Inspect and refactor WCH-LinkE target validation before implementing any new flash algorithm.
8. Add V004 physical flash/readback testing before enabling its upload button.

**First acceptance milestone:** CH32V003 continues to work unchanged, while CH32V004 can be selected, compiled, linked and memory-validated. Flash support is enabled only after a physical test.

---

## 11. Risks and unresolved questions

- **ISA/runtime naming:** catalogue ISA strings, WCH GCC `-march` strings and LLVM multilib names are not identical. Maintain an explicit compatibility matrix.
- **XW extension:** do not enable it on V3A or V4A. Confirm the exact selected core's extension support.
- **GCC-to-Clang source compatibility:** WCH EVT SDKs and third-party frameworks may use GCC-only attributes/options.
- **Device ID ambiguity:** a device ID may identify a family or package class rather than one exact orderable part.
- **Flash controller differences:** page size, buffer width, commit sequence and erase semantics differ significantly.
- **Debug interfaces:** SWIO and two-wire SDI are not interchangeable.
- **H41x multi-core:** needs a separate project/build/debug model.
- **Licensing:** review each imported SDK, library and upstream tool's license before redistributing it in the APK.

---

## 12. Research sources

### Primary project and data sources

- CH32 Studio: https://github.com/mr-yadav07/Ch32_ide
- CH32 device catalogue: https://github.com/ch32-riscv-ug/ch32-device-data
- Device series index: https://github.com/ch32-riscv-ug/ch32-device-data/blob/main/index/series.csv
- Exact part index: https://github.com/ch32-riscv-ug/ch32-device-data/blob/main/index/parts.csv
- Core index: https://github.com/ch32-riscv-ug/ch32-device-data/blob/main/index/cores.csv
- Device ID index: https://github.com/ch32-riscv-ug/ch32-device-data/blob/main/index/device_ids.csv
- Debug interface index: https://github.com/ch32-riscv-ug/ch32-device-data/blob/main/index/debug_interfaces.csv
- Flash geometry index: https://github.com/ch32-riscv-ug/ch32-device-data/blob/main/index/flash_geometry.csv
- Flash programming index: https://github.com/ch32-riscv-ug/ch32-device-data/blob/main/index/flash_program_method.csv
- CH32 LLVM toolchain: https://github.com/ch32-riscv-ug/ch32rv-toolchain
- WCH Arduino core: https://github.com/openwch/arduino_core_ch32
- CH32FUN: https://github.com/cnlohr/ch32fun

### WCH documentation entry points

- WCH product catalogue: https://www.wch-ic.com/products/
- WCH documentation/download portal: https://www.wch-ic.com/downloads/
- WCH-Link user documentation and supported interfaces: use the current manual from the WCH download portal.
- Exact datasheet/reference manual must be selected by the exact MCU series and part before importing its startup, linker or flash algorithm.

---

## Research conclusion

**Build one IDE, one host compiler installation, a controlled set of compiler/runtime profiles, multiple SDKs, exact-part manifests and pluggable family-specific programmers.**

The strongest first milestone is V003 + V004 + the remaining V00x family. This adds useful chip coverage while keeping the compiler, SDK and programmer changes bounded. Larger families should follow only after the target model and hardware test gates are in place.
