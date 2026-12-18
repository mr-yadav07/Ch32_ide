# CH32 Studio — Active engineering plan

The single active checklist and evidence hierarchy live in [PROJECT_CONTROL.md](PROJECT_CONTROL.md). This file avoids maintaining a second, drifting task list.

## Current technical boundary

- Production build/flash: **CH32V003F4P6 only**.
- Registered but gated: three additional CH32V003 package variants and 28 CH32VM00X ordering codes.
- Project languages: C and assembly; C++/libc++ is not enabled.
- Android host: ARM64 native tools packaged in the APK.
- Programmer: WCH-LinkE; CDC serial is a separate USB interface.

## Evidence rules

A passing CI workflow proves only the steps it runs. A successful compiler probe does not enable production build or flashing. An APK artifact is not a phone installation test. Phone testing is reserved for the user; physical MCU and USB validation must be explicitly evidenced.

See [Project Control](PROJECT_CONTROL.md) for current branch SHA, workflow status, remaining source tasks and hardware gates.
