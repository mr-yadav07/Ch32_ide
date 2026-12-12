# Hardware target

Initial MCU: WCH CH32V003F4P6.
Programmer: WCH-LinkE connected to Android through USB OTG.

Before implementing flashing, verify:
- Exact WCH-LinkE hardware revision and USB descriptors.
- Android phone USB host support and available power.
- Correct target wiring and SWIO connection.
- Programmer firmware compatibility.
- Protocol documentation and licensing.

WCH-LinkE is not a generic USB-UART adapter; flashing requires its supported debug/programming transport.
