# CH32 Studio — Technical decisions

## D-001 — Initial production target
CH32V003F4P6 only. Other targets remain gated until their exact-device build and programmer acceptance criteria pass.

## D-002 — Android host execution
Use arm64-v8a Android-Bionic command-line tools built with the NDK and packaged inside APK native libraries. Execute APK-bundled tools from Android's installed native-library location; never execute copied binaries from writable app storage.

## D-003 — Compiler
Use the pinned CH32-aware LLVM/Clang fork and matching RV32EC/ILP32E runtime. The current production profile is C/assembly for CH32V003F4P6. VM00X uses a baseline RV32EC+Zicsr diagnostic profile and remains build/flash gated.

## D-004 — WCH-LinkE
Use the pinned ch32-rs/wlink implementation as protocol reference and Android UsbDeviceConnection for transport. Production programming is restricted to CH32V003F4P6, RV mode, exact device identity, protection preflight and byte-for-byte readback. No automatic unprotect.

## D-005 — Android USB
UsbManager handles enumeration, permission and opening. Validate vendor-specific interface descriptors and bulk endpoints; do not infer supported mode from a USB PID alone.

## D-006 — Offline release
Required compiler executables, runtime archives, Clang resource headers, target SDK/startup/system/linker files and third-party notices must ship in the compiler-enabled APK. No mandatory runtime downloads.

## D-007 — Flash success
Report success only after exact target identity, programming completion and readback verification pass. A failed reset/recovery step must not be represented as a fully successful operation.

## D-008 — SDK download safety
Remote SDK resources require a pinned SHA-256, credential-free HTTPS, manually validated HTTPS redirects with a strict hop limit, bounded streaming extraction and staging/rollback. Unknown Content-Length is permitted only when the streaming byte limit is enforced.

## D-009 — Build tool version
CI currently installs Gradle 8.9 explicitly. A checked-in Gradle wrapper remains an open reproducibility task; do not claim developers can build without installing the pinned Gradle version.
