# CH32 Studio — Technical decisions

## D-001 — Initial target
CH32V003F4P6 only for the first release. Other chips follow after the first physical flash/verify path is stable.

## D-002 — Android host execution model
Use arm64-v8a initially. Prefer Android-Bionic command-line tools built with the NDK and packaged inside APK native libraries under jniLibs. Use Android nativeLibraryDir for executing the installed APK-bundled code. Never execute compiler binaries copied into filesDir, cacheDir or external storage. Fall back to a JNI in-process tool API only if the packaged executable route fails on the target device.

Reason: Android security guidance permits execution of binary code embedded in the APK but prohibits exec() from writable app-home directories for apps targeting API 29+. Native-library packaging maps the embedded code into the installed app native library directory.

## D-003 — Compiler candidate
Use the pinned CH32-aware ch32rv-toolchain LLVM/Clang fork as Android arm64 host executables built against Bionic. The published Linux ARM64 release is glibc-based and cannot be treated as an Android binary. Use the CH32 RV32EC/ILP32E runtime, pin upstream source/toolchain revisions and checksums, and validate the complete offline build on the Realme C55. The current app enables only the CH32V003F4P6 backend.

## D-004 — WCH-LinkE
Use the pinned ch32-rs/wlink protocol and CH32V003 flash-loader data as the reference; implement the Android USB transport with UsbDeviceConnection. The app restricts use to WCH-LinkE RV mode and CH32V003F4P6, refuses protected/unknown target states, and verifies programmed data by readback. The upstream wlink project describes itself as not production-ready. The Android adaptation has one user-confirmed physical CH32V003F4P6 cycle (probe identification, protection preflight, 804-byte program, exact readback, reset and RGB GPIO execution). Repeated protection-abort, mismatch and disconnect/recovery tests remain pending; no other MCU is enabled.

## D-005 — Android USB
UsbManager handles enumeration, permission and opening. Use Android UsbDeviceConnection bulkTransfer directly for WCH-LinkE endpoints 0x01/0x81 (commands) and 0x02/0x82 (data), claim interface 0 only, and validate the observed vendor-specific interface class/subclass/protocol plus all bulk endpoint descriptors. Do not assume a single PID implies a supported mode.

## D-006 — Offline release
All required Android-native compiler executables/dependencies, target headers, startup/system sources, linker script, target runtime and third-party notices must ship in the compiler-enabled APK. No mandatory runtime downloads. Examples are optional and do not substitute for a complete target backend.

## D-007 — Flash success
Report success only after target identity, programming completion and readback verification have all passed.