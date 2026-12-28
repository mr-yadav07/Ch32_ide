#!/usr/bin/env bash
set -euo pipefail

APK="${1:-app/build/outputs/apk/v003f4p6/app-v003f4p6.apk}"
test -s "$APK"

python3 - "$APK" <<'PY'
import hashlib
import sys
import zipfile

apk = sys.argv[1]
required_native = {
    "lib/arm64-v8a/libch32-host-probe.so",
    "lib/arm64-v8a/libch32clang.so",
    "lib/arm64-v8a/libch32ldlld.so",
    "lib/arm64-v8a/libch32ldwrapper.so",
    "lib/arm64-v8a/libch32objcopy.so",
    "lib/arm64-v8a/libch32size.so",
    "lib/arm64-v8a/libch32readelf.so",
}
required_assets = {
    "assets/toolchain/CH32_STUDIO_TOOLCHAIN.txt",
    "assets/toolchain/SHA256SUMS",
    "assets/toolchain/lib/clang-runtimes/multilib.yaml",
    "assets/toolchain/lib/clang-runtimes/rv32ec/ilp32e/lib/libc.a",
    "assets/toolchain/lib/clang-runtimes/rv32ec/ilp32e/lib/libclang_rt.builtins.a",
    "assets/toolchain/lib/clang-runtimes/common/include/stdint.h",
    "assets/toolchain/lib/clang/23/include/stddef.h",
    "assets/toolchain/sdk/ch32v003/include/ch32v00x.h",
    "assets/toolchain/sdk/ch32v003/startup/startup_ch32v00x.S",
    "assets/toolchain/sdk/ch32v003/linker/ch32v003f4p6.ld",
}
with zipfile.ZipFile(apk) as z:
    names = set(z.namelist())
    missing = sorted((required_native | required_assets) - names)
    if missing:
        raise SystemExit("Missing required CH32V003F4P6 APK files: " + ", ".join(missing))
    forbidden = sorted(
        name for name in names
        if name in {
            "lib/arm64-v8a/libch32ar.so",
            "lib/arm64-v8a/libch32ranlib.so",
        }
        or name.startswith("assets/toolchain/sdk/ch32v004/")
        or (
            name.startswith("assets/toolchain/lib/clang-runtimes/")
            and "/rv32ec/ilp32e/lib/" in name
            and not name.endswith(("/libc.a", "/libclang_rt.builtins.a"))
        )
        or (
            name.startswith("assets/toolchain/lib/clang-runtimes/")
            and "/rv32ec/ilp32e/lib/" not in name
            and name not in {
                "assets/toolchain/lib/clang-runtimes/multilib.yaml",
                "assets/toolchain/lib/clang-runtimes/common/include/stdint.h",
            }
            and not name.startswith("assets/toolchain/lib/clang-runtimes/common/include/")
        )
    )
    if forbidden:
        raise SystemExit("Unexpected universal toolchain payload in dedicated APK: " + ", ".join(forbidden[:20]))

    manifest = z.read("assets/toolchain/SHA256SUMS").decode()
    checked = 0
    for line in manifest.splitlines():
        digest, rel = line.split(None, 1)
        rel = rel.lstrip("*").removeprefix("./")
        path = "assets/toolchain/" + rel
        data = z.read(path)
        actual = hashlib.sha256(data).hexdigest()
        if actual != digest.lower():
            raise SystemExit(f"SHA-256 mismatch: {path}")
        checked += 1
    print(f"PASS: {checked} dedicated toolchain asset checksums verified.")
    print(f"PASS: {len(required_native)} required Android ARM64 executables and target assets are present.")
    print("PASS: no CH32VM00X SDK, alternate ABI runtime libraries, llvm-ar or llvm-ranlib are packaged.")
    print(f"APK size: {len(z.read('assets/toolchain/CH32_STUDIO_TOOLCHAIN.txt'))} byte profile marker; file size {__import__('os').path.getsize(apk):,} bytes.")
PY
