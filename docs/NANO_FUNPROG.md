# Arduino Nano Funprog programmer

## Scope

CH32 Studio has an additional programmer path for a classic Arduino Nano
(ATmega328P, 16 MHz) running the upstream Funprog-ATmega firmware. The first
supported target is **CH32V003F4P6** only. The existing WCH-LinkE path remains
unchanged.

This is a software integration. Physical Nano-to-CH32V003 programming and
readback verification still require a hardware test before release.

## Nano firmware

Use the prebuilt Intel HEX image from:

- Repository: https://github.com/monte-monte/funprog_atmega
- Firmware: `bin/atmega_funprog.hex`
- Programmer type byte: `6`
- Initial UART: 115200 baud, 8-N-1
- Firmware startup banner: `!6`

The source repository pins CH32FUN at commit
`f312b45027380d411252c86123975c3c4338a8eb`. The project uses the Funprog
common SWIO/debug and flash routines; do not replace the firmware with the
ordinary Arduino sketch.

The Nano firmware is built for the ATmega328P at 16 MHz. The upstream HEX
contains approximately 27.7 kB of program data and is intended for a classic
32 kB Nano.

## Wiring

| Arduino Nano | CH32V003F4P6 | Purpose |
|---|---|---|
| D8 / PB0 | PD1 / SWIO, through a suitable bidirectional level translator | Single-wire debug/programming |
| GND | GND | Common reference |
| D13 / PB5 | — | Nano status LED |
| D7 / PD7 | — | Optional active-high external target-power enable only |

D9 / PB1 is not used for the CH32V003 SWIO connection.

**Voltage:** A classic Nano is a 5 V board and the CH32V003 target I/O is
3.3 V. Use a bidirectional level translator suitable for a half-duplex
single-wire signal between D8 and PD1. A series resistor alone is not a
guaranteed level shifter. Power the target from a regulated supply appropriate
to the target board and connect grounds together.

D7 is a logic control output in the upstream firmware. Do not connect D7
directly to the target VCC pin and do not power the target from a Nano GPIO.
If the optional power-control function is not being used, leave D7 unconnected.
The Nano programmer does not provide a dedicated target reset connection.

## Android connection

1. Connect the Nano to the Android phone through a USB-C OTG adapter.
2. Connect the Nano D8 level-shifted SWIO signal to CH32V003 PD1 and connect
   common ground.
3. Power the CH32V003 target separately.
4. In CH32 Studio Hardware, grant USB permission to the Nano's USB-UART device.
5. Select **Identify via Arduino Nano Funprog**.
6. Build the current CH32V003 project, then use the existing **Flash firmware**
   confirmation flow. The app re-identifies the target before writing.
7. The app writes 64-byte pages and reads the image back for byte-for-byte
   verification. Reset or power-cycle the target after success to run the
   firmware.

The Android USB serial driver dependency supports common CH340/CH341, CP210x,
FTDI and CDC-ACM adapters. The classic Nano clone most commonly uses CH340.
The app uses 115200 baud; the optional 500000-baud Funprog negotiation is not
required for the first implementation.

## Protocol implementation

The app validates the Nano startup banner and Funprog programmer type, switches
to programming mode, initializes SWIO, and checks the Funprog target signature
and read-protection status. It accepts only the CH32V003F4P6 signature.

Programming uses Funprog's 64-byte `0x0B` block command, which calls the common
`WriteBlock(..., 64, 1)` routine (erase then program). Readback uses batched
`0x09` 32-bit memory reads. The app compares every firmware byte before
reporting success.

The target reset line is not connected by the stock Nano programmer firmware;
successful verification therefore does not claim that reset/run was issued.

## Known limits / validation

- Only CH32V003F4P6 is accepted; other CH32 variants are rejected.
- Only the classic ATmega328P Nano firmware build is targeted.
- Target power is external; D7 is not a VCC output.
- Physical programming, level-shifter behavior, USB OTG compatibility and
  full-image verification remain to be tested on the user's hardware.
