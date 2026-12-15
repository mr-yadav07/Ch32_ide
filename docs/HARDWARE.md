# Hardware target and programmer protocol

## Target
- MCU: WCH CH32V003F4P6.
- Core/ABI: QingKe V2A, RV32EC / ILP32E.
- Code Flash: 16 KB at physical address `0x08000000`.
- SRAM: 2 KB at `0x20000000`.
- SWIO programming/debug pin: PD1.
- Programmer: WCH-LinkE through USB-C OTG.

## User-observed WCH-LinkE USB descriptors
The user's device enumerated as:
- VID:PID `1A86:8010` (WCH-Link RISC-V programming mode).
- Manufacturer: `wch.cn`; product: `WCH-Link`.
- Interface 0: class `255`, subclass `128`, protocol `85`.
  - `0x01 OUT`: command endpoint.
  - `0x81 IN`: command response endpoint.
  - `0x02 OUT`: programming data endpoint.
  - `0x82 IN`: programming/readback data endpoint.
  - Bulk transfer, 64-byte max packet size.
- Interface 1 reports CDC serial metadata; it is not used for programming.
- Interface 2 is not claimed by the programmer implementation.

The Android application requests USB permission, claims interface 0 and validates the descriptor/endpoints before issuing protocol commands. Only `VID:PID 1A86:8010` in RV mode is accepted. DAP mode `1A86:8012` and IAP mode are not used for this flash path.

## Target identification
The WCH-LinkE protocol identifies the probe firmware variant and then attaches to the MCU. The supported first-release target must report:
- family byte `0x09` (CH32V003).
- chip ID matching `0x00300500` under the CH32V003F4P6 mask.

Any other family/ID or unknown probe variant is rejected. The USB device ID, serial (when exposed) and probe variant are rechecked before a flash operation.

## Flash safety
- Firmware manifest format 5 binds the full project tree, selected libraries, project build settings, target SDK, compiler runtime, Clang resource headers, packaged native tools, backend recipe and installed app identity/revision. ELF/HEX/BIN outputs are individually SHA-256 checked before flashing.
- Raw BIN must be non-empty and no larger than 16 KB.
- Flash address is `0x08000000`; the ELF/HEX linker origin remains the MCU-relative zero address used by the WCH target linker script.
- Read-protection and write-protection status are queried first. Protected or unknown states abort.
- No automatic unprotect, power toggle, DAP-mode switch, or separate mass-erase command is sent.
- The CH32V003 flash-loader sequence uses 1024-byte programming groups and 64-byte endpoint packets.
- Every programmed byte is read back and compared before reset/run is requested.
- User must explicitly confirm the destructive write and keep the OTG/probe/target powered throughout.

## Physical test checklist
1. Connect WCH-LinkE to the phone and CH32V003F4P6 target with correct SWIO/GND wiring.
2. Scan USB, grant permission, press **Identify target**.
3. Confirm reported part name and chip ID.
4. Build a small known-good test image and confirm source manifest.
5. Press **Flash firmware**, review target identity/address/confirmation, then confirm.
6. Check complete flash/readback success and reset/run.
7. Verify intended GPIO output on the board.
8. Repeat replug, permission and mismatch/protection failure tests.

Protocol/flash-loader reference: `ch32-rs/wlink` commit `97575ad4d1550b576774a5198a645124a3d07eda`; attribution and license texts are included in the repository and APK. One physical CH32V003F4P6 cycle was user-confirmed on 2026-12-13 using a Realme C55 and WCH-LinkE: chip ID `0x00300500`, 804-byte BIN programmed, exact readback match, reset sent, and RGB GPIO execution observed. CI validates APK build and packaging only; repeated protection-abort, wrong-target, disconnect/reconnect recovery and CDC serial loopback tests remain pending.
