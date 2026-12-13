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
- Build outputs have SHA-256 metadata tied to the exact current `main.c`.
- Raw BIN must be non-empty and no larger than 16 KB.
- Flash address is `0x08000000`; the ELF/HEX linker origin remains the MCU-relative zero address used by the WCH target linker script.
- Read-protection and write-protection status are queried first. Protected or unknown states abort.
- No automatic unprotect, power toggle, DAP-mode switch, or separate mass-erase command is sent.
- The CH32V003 flash-loader sequence uses 1024-byte programming groups and 64-byte endpoint packets.
- Every programmed byte is read back and compared before reset/run is requested.
- User must explicitly confirm the destructive write and keep the OTG/probe/target powered throughout.

## USB CDC-ACM serial monitor

The WCH-Link composite USB descriptor exposes a separate CDC-ACM serial function in addition to the vendor-specific programming interface:

- Interface 0: WCH vendor-specific RV programming interface. The serial transport never claims it.
- Interface 1: CDC communications / ACM control interface.
- Interface 2: CDC data interface.
- Documented data endpoints: bulk IN `0x83` and bulk OUT `0x03`.
- The Android transport discovers the CDC control/data interfaces and bulk endpoints from USB descriptors; it does not hardcode interface numbers or endpoint addresses.
- Serial configuration uses CDC `SET_LINE_CODING` (selected baud, 8 data bits, no parity, one stop bit) and `SET_CONTROL_LINE_STATE` (DTR + RTS).
- Supported baud choices in the current UI: 9600, 19200, 38400, 57600, 115200, 230400, 460800 and 921600.
- The Hardware tab shows USB/permission/target/serial status at the top, followed by the serial monitor and command console.

This CDC stream is a UART bridge, not the WCH-LinkE programming protocol and not the SWIO debug channel. For MCU UART monitoring, wire the probe UART TX to the MCU UART RX, probe UART RX to MCU UART TX, and share ground. The MCU firmware must initialize the matching UART peripheral and baud rate. The exact pin positions depend on the WCH-LinkE hardware revision and target board.

The USB CDC implementation is code-integrated but still requires physical serial validation: check the enumerated interface, confirm RX/TX electrical wiring, send a known UART echo command, and verify both directions at each selected baud rate. A CDC-ACM descriptor alone does not prove the target UART pins are connected.

## Physical validation record

**User-confirmed test — 2026-12-13**
1. Android USB scan detected the WCH-LinkE and permission was granted.
2. Target identification succeeded: CH32V003F4P6, Chip ID `0x00300500`, WCH-LinkE firmware 2.16.
3. Firmware programming completed for an 804-byte BIN.
4. Readback matched all 804 firmware bytes.
5. MCU reset command was sent.
6. The user's RGB LED GPIO test subsequently ran on the physical board.

This confirms the primary CH32V003F4P6 flash/readback workflow on the user's hardware. It does not replace wider regression tests.

**Still pending**
- Repeat disconnect/reconnect and Android permission-recovery tests.
- Test wrong-target and protected-flash rejection paths.
- Validate CDC serial physically: connect the WCH-LinkE UART pins to the MCU UART pins (TX-to-RX, RX-to-TX, common GND), run a known echo firmware, and verify RX/TX at several baud rates.
- Confirm serial behavior across device unplug/replug and screen navigation.

Protocol/flash-loader reference: `ch32-rs/wlink` commit `97575ad4d1550b576774a5198a645124a3d07eda`; attribution and license texts are included in the repository and APK. CI can verify Android compilation, but it cannot prove USB electrical behavior or serial wiring.
