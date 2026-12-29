#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
LLVM_VERSION="23.1.7"
NDK="${ANDROID_NDK_HOME:-}"
if [[ -z "$NDK" && -n "${ANDROID_HOME:-}" ]]; then
  NDK="$ANDROID_HOME/ndk/27.2.12479018"
fi
[[ -d "$NDK/toolchains/llvm/prebuilt/linux-x86_64" ]] || {
  echo "Pinned Android NDK 27.2.12479018 is required." >&2; exit 1;
}
UPSTREAM="$ROOT/upstream"
[[ -f "$UPSTREAM/patches/0001-wch-interrupt-fast.patch" ]] || {
  echo "Pinned ch32rv-toolchain source must be checked out at ./upstream." >&2; exit 1;
}

WORK="$ROOT/build/android-ch32-toolchain"
SRC="$WORK/llvm-project-$LLVM_VERSION.src"
NATIVE="$WORK/native-tablegen"
CROSS="$WORK/android-build"
PREFIX="$WORK/android-prefix"
DIST="$WORK/dist"
ASSETS="$ROOT/app/src/main/assets/toolchain"
JNI="$ROOT/app/src/main/jniLibs/arm64-v8a"
PROFILE="${CH32_STUDIO_PROFILE:-universal}"
if [[ "$PROFILE" != "universal" && "$PROFILE" != "v003f4p6" ]]; then
  echo "CH32_STUDIO_PROFILE must be universal or v003f4p6." >&2
  exit 1
fi
mkdir -p "$WORK" "$DIST" "$JNI" "$ASSETS"

# Use all available hosted-runner cores (GitHub Ubuntu runners normally expose
# four vCPUs). Keep LLVM's link concurrency capped separately below to avoid
# memory spikes during large compiler links.
BUILD_JOBS="${CH32_BUILD_JOBS:-$(nproc)}"
if ! [[ "$BUILD_JOBS" =~ ^[1-9][0-9]*$ ]]; then
  echo "CH32_BUILD_JOBS must be a positive integer." >&2
  exit 1
fi
if (( BUILD_JOBS > 4 )); then BUILD_JOBS=4; fi
echo "Building LLVM with $BUILD_JOBS parallel Ninja jobs."

# The LLVM 23.1.7 source archive is pinned by the upstream GitHub release digest.
SRC_ARCHIVE="$WORK/llvm-project-$LLVM_VERSION.src.tar.xz"
if [[ ! -f "$SRC_ARCHIVE" ]]; then
  curl --fail --location --retry 3 \
    "https://github.com/llvm/llvm-project/releases/download/llvmorg-$LLVM_VERSION/llvm-project-$LLVM_VERSION.src.tar.xz" \
    -o "$SRC_ARCHIVE"
fi
echo "dad1251bcc0b96000c6dc68097b571b7de9794cb77c30c0adbd35d297de6923c  $SRC_ARCHIVE" | sha256sum --check
if [[ ! -d "$SRC" ]]; then
  tar -xJf "$SRC_ARCHIVE" -C "$WORK" \
    --exclude="llvm-project-$LLVM_VERSION.src/llvm/test" \
    --exclude="llvm-project-$LLVM_VERSION.src/clang/test" \
    --exclude="llvm-project-$LLVM_VERSION.src/lld/test" \
    --exclude="llvm-project-$LLVM_VERSION.src/lldb"
fi
for patch_file in "$UPSTREAM"/patches/*.patch; do
  [[ -f "$patch_file" ]] || continue
  if ! patch -d "$SRC" -p1 --forward --dry-run < "$patch_file" >/dev/null 2>&1; then
    if patch -d "$SRC" -p1 --reverse --dry-run < "$patch_file" >/dev/null 2>&1; then
      echo "Already applied: $(basename "$patch_file")"
    else
      patch -d "$SRC" -p1 --forward < "$patch_file"
    fi
  else
    patch -d "$SRC" -p1 --forward < "$patch_file"
  fi
done

# TableGen generators must run on the Linux build host. Build them natively,
# then cross-compile the compiler/linker executables for Android Bionic.
cmake -G Ninja -S "$SRC/llvm" -B "$NATIVE" \
  -DCMAKE_BUILD_TYPE=Release \
  -DCMAKE_INSTALL_PREFIX="$WORK/native-prefix" \
  -DLLVM_ENABLE_PROJECTS=clang \
  -DLLVM_TARGETS_TO_BUILD=RISCV \
  -DLLVM_INCLUDE_TESTS=OFF -DLLVM_INCLUDE_EXAMPLES=OFF \
  -DLLVM_INCLUDE_BENCHMARKS=OFF -DLLVM_INCLUDE_DOCS=OFF \
  -DLLVM_ENABLE_BINDINGS=OFF -DLLVM_ENABLE_TERMINFO=OFF \
  -DLLVM_ENABLE_ZLIB=OFF -DLLVM_ENABLE_ZSTD=OFF \
  -DLLVM_ENABLE_LIBXML2=OFF -DLLVM_ENABLE_LIBEDIT=OFF \
  -DCLANG_PLUGIN_SUPPORT=OFF -DCLANG_ENABLE_STATIC_ANALYZER=OFF
ninja -C "$NATIVE" -j "$BUILD_JOBS" llvm-tblgen clang-tblgen

NDK_BIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake"
[[ -f "$TOOLCHAIN_FILE" ]] || { echo "NDK CMake toolchain file missing." >&2; exit 1; }
COMPONENTS="clang;clang-resource-headers;lld;llvm-ar;llvm-ranlib;llvm-objcopy;llvm-size;llvm-readelf;llvm-strip"
cmake -G Ninja -S "$SRC/llvm" -B "$CROSS" \
  -DCMAKE_TOOLCHAIN_FILE="$TOOLCHAIN_FILE" \
  -DCMAKE_SYSTEM_VERSION=26 \
  -DCMAKE_ANDROID_ARCH_ABI=arm64-v8a \
  -DCMAKE_ANDROID_STL_TYPE=c++_static \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-26 \
  -DCMAKE_BUILD_TYPE=Release \
  -DCMAKE_INSTALL_PREFIX="$PREFIX" \
  -DLLVM_HOST_TRIPLE=aarch64-linux-android \
  -DLLVM_DEFAULT_TARGET_TRIPLE=riscv32-unknown-elf \
  -DLLVM_NATIVE_TOOL_DIR="$NATIVE/bin" \
  -DLLVM_TABLEGEN="$NATIVE/bin/llvm-tblgen" \
  -DCLANG_TABLEGEN="$NATIVE/bin/clang-tblgen" \
  -DLLVM_ENABLE_PROJECTS="clang;lld" \
  -DLLVM_TARGETS_TO_BUILD=RISCV \
  -DCLANG_DEFAULT_LINKER=lld \
  -DLLVM_DISTRIBUTION_COMPONENTS="$COMPONENTS" \
  -DLLVM_TOOL_LLVM_DRIVER_BUILD=OFF \
  -DLLVM_PARALLEL_LINK_JOBS=1 \
  -DLLVM_INCLUDE_TESTS=OFF -DLLVM_INCLUDE_EXAMPLES=OFF \
  -DLLVM_INCLUDE_BENCHMARKS=OFF -DLLVM_INCLUDE_DOCS=OFF \
  -DLLVM_ENABLE_BINDINGS=OFF -DLLVM_ENABLE_TERMINFO=OFF \
  -DLLVM_ENABLE_ZLIB=OFF -DLLVM_ENABLE_ZSTD=OFF \
  -DLLVM_ENABLE_LIBXML2=OFF -DLLVM_ENABLE_LIBEDIT=OFF \
  -DLLVM_ENABLE_LIBPFM=OFF -DLLVM_BUILD_LLVM_DYLIB=OFF \
  -DLLVM_LINK_LLVM_DYLIB=OFF -DLLVM_ENABLE_PIC=ON \
  -DLLVM_STATIC_LINK_CXX_STDLIB=ON \
  -DCLANG_PLUGIN_SUPPORT=OFF -DCLANG_ENABLE_STATIC_ANALYZER=OFF

ninja -C "$CROSS" -j "$BUILD_JOBS" install-distribution-stripped

# Audit the actual host executables: they must be AArch64 Android ELF files,
# not Linux/glibc archives accidentally copied into the application.
for tool in clang ld.lld llvm-objcopy llvm-size llvm-readelf llvm-ar llvm-ranlib; do
  [[ -x "$PREFIX/bin/$tool" ]] || { echo "Missing host tool: $tool" >&2; exit 1; }
  readelf -h "$PREFIX/bin/$tool" | grep -q 'AArch64'
  if readelf -d "$PREFIX/bin/$tool" 2>/dev/null | grep -E 'libc\.so\.6|libstdc\+\+\.so|libc\+\+_shared\.so|GLIBC_[0-9]'; then
    echo "$tool contains a non-Android runtime dependency." >&2
    exit 1
  fi
done

# The MCU runtime libraries are target-side RISC-V archives and are identical
# across upstream host distributions. Reuse the official, checksum-pinned
# Linux release solely to obtain these architecture-neutral toolchain assets.
LINUX_ARCHIVE="$WORK/ch32rv-toolchain-23.1.7-1-x86_64-unknown-linux-gnu.tar.gz"
if [[ ! -f "$LINUX_ARCHIVE" ]]; then
  curl --fail --location --retry 3 \
    "https://github.com/ch32-riscv-ug/ch32rv-toolchain/releases/download/v23.1.7-1/$(basename "$LINUX_ARCHIVE")" \
    -o "$LINUX_ARCHIVE"
fi
echo "f437946644a1a18ce661f00bfd748f9c1744b3fc86e356401bc1f0c9a7d301b1  $LINUX_ARCHIVE" | sha256sum --check
LINUX_TC="$WORK/linux-reference"
mkdir -p "$LINUX_TC"
tar -xzf "$LINUX_ARCHIVE" -C "$LINUX_TC"
LINUX_TC="$LINUX_TC/ch32rv-toolchain"
test -s "$LINUX_TC/lib/clang-runtimes/multilib.yaml"
test -d "$LINUX_TC/lib/clang-runtimes/rv32ec/ilp32e/lib"
RUNTIME_LIB="$LINUX_TC/lib/clang-runtimes/rv32ec/ilp32e/lib"
for library in libc.a libclang_rt.builtins.a; do
  if [[ ! -s "$RUNTIME_LIB/$library" ]]; then
    echo "Missing CH32V003 RV32EC runtime library: $RUNTIME_LIB/$library" >&2
    find "$LINUX_TC/lib/clang-runtimes" -maxdepth 5 -type f -name '*.a' -print | sort >&2
    exit 1
  fi
done

# LLVM installs Clang builtin headers under the LLVM MAJOR version (23), not
# the full package version (23.1.7). Use headers produced by this same Android
# LLVM build rather than guessing a directory in the Linux runtime archive.
CLANG_RESOURCE_DIR="$PREFIX/lib/clang/23"
if [[ ! -s "$CLANG_RESOURCE_DIR/include/stddef.h" ]]; then
  echo "Android Clang resource headers missing: $CLANG_RESOURCE_DIR/include" >&2
  find "$PREFIX/lib/clang" -maxdepth 3 -type f -name stddef.h -print >&2 || true
  exit 1
fi

# Package executables as APK-extracted native files. They are launched from
# nativeLibraryDir, never copied to writable app data. Clang's headers and
# CH32 RISC-V runtimes are non-executable data extracted from assets.
cp -L "$PREFIX/bin/clang" "$JNI/libch32clang.so"
cp -L "$PREFIX/bin/ld.lld" "$JNI/libch32ldlld.so"
cp -L "$PREFIX/bin/llvm-objcopy" "$JNI/libch32objcopy.so"
cp -L "$PREFIX/bin/llvm-size" "$JNI/libch32size.so"
cp -L "$PREFIX/bin/llvm-readelf" "$JNI/libch32readelf.so"
if [[ "$PROFILE" == "universal" ]]; then
  cp -L "$PREFIX/bin/llvm-ar" "$JNI/libch32ar.so"
  cp -L "$PREFIX/bin/llvm-ranlib" "$JNI/libch32ranlib.so"
else
  rm -f "$JNI/libch32ar.so" "$JNI/libch32ranlib.so"
fi

WRAPPER_CC="$NDK_BIN/aarch64-linux-android26-clang"
"$WRAPPER_CC" -O2 -fPIE -pie "$ROOT/app/src/main/cpp/ld_lld_wrapper.c" \
  -o "$JNI/libch32ldwrapper.so"

rm -rf "$ASSETS/lib"
mkdir -p "$ASSETS/lib/clang-runtimes"
if [[ "$PROFILE" == "universal" ]]; then
  cp -a "$LINUX_TC/lib/clang-runtimes/." "$ASSETS/lib/clang-runtimes/"
else
  # CH32V003F4P6 is RV32EC / ILP32E and the IDE currently builds C firmware.
  # Package only the selected ABI and the two C runtime archives actually linked.
  cp "$LINUX_TC/lib/clang-runtimes/multilib.yaml" "$ASSETS/lib/clang-runtimes/"
  mkdir -p "$ASSETS/lib/clang-runtimes/common"
  cp -a "$LINUX_TC/lib/clang-runtimes/common/include" "$ASSETS/lib/clang-runtimes/common/"
  RUNTIME_DEST="$ASSETS/lib/clang-runtimes/rv32ec/ilp32e/lib"
  mkdir -p "$RUNTIME_DEST"
  cp "$RUNTIME_LIB/libc.a" "$RUNTIME_DEST/"
  cp "$RUNTIME_LIB/libclang_rt.builtins.a" "$RUNTIME_DEST/"
fi
mkdir -p "$ASSETS/lib/clang"
cp -a "$CLANG_RESOURCE_DIR" "$ASSETS/lib/clang/"
# AAPT2 omits the reserved-looking __utility asset directory on Android.
# Stage it under a neutral name; ToolchainRunner restores the compiler's
# expected __utility path after extraction and before checksum verification.
if [[ -d "$ASSETS/lib/clang/23/include/cuda_wrappers/__utility" ]]; then
  mv "$ASSETS/lib/clang/23/include/cuda_wrappers/__utility" \
     "$ASSETS/lib/clang/23/include/cuda_wrappers/utility"
fi
cp -a "$LINUX_TC/licenses" "$ASSETS/"
cp "$LINUX_TC/LICENSE.TXT" "$ASSETS/LICENSE.TXT"
cp "$LINUX_TC/VERSION.txt" "$ASSETS/UPSTREAM_VERSION.txt"

# Package every MCU SDK directory present in the source tree. The runtime
# catalog selects the required target at project selection/build time; this
# loop ensures newly validated target SDKs are included without editing the
# Android compiler build script again.
mkdir -p "$ASSETS/sdk"
for TARGET_SDK in "$ROOT"/toolchain/ch32v*; do
  [[ -d "$TARGET_SDK" ]] || continue
  if [[ "$PROFILE" == "v003f4p6" && "$(basename "$TARGET_SDK")" != "ch32v003" ]]; then continue; fi
  TARGET_ID="$(basename "$TARGET_SDK")"
  DEST="$ASSETS/sdk/$TARGET_ID"
  rm -rf "$DEST"
  mkdir -p "$DEST"
  for resource in include system peripheral startup linker core debug user; do
    [[ -d "$TARGET_SDK/$resource" ]] || continue
    cp -a "$TARGET_SDK/$resource" "$DEST/"
  done
done
test -s "$ASSETS/sdk/ch32v003/include/ch32v00x.h"
test -s "$ASSETS/sdk/ch32v203/include/ch32v20x.h"
test -s "$ASSETS/sdk/ch32v203/startup/startup_ch32v20x_D6.S"
test -s "$ASSETS/sdk/ch32v203/linker/ch32v203k8t6.ld"
echo "CH32V203K8T6 RV32IMAC SDK staged; runtime package follows in the workflow."
cp "$ROOT/toolchain/THIRD_PARTY_NOTICES.md" "$ASSETS/THIRD_PARTY_NOTICES.md"
cp "$ROOT/toolchain/WLINK-LICENSE-MIT" "$ASSETS/WLINK-LICENSE-MIT"
cp "$ROOT/toolchain/WLINK-LICENSE-APACHE" "$ASSETS/WLINK-LICENSE-APACHE"
if [[ "$PROFILE" == "v003f4p6" ]]; then
  cat > "$ASSETS/CH32_STUDIO_TOOLCHAIN.txt" <<EOF
Profile: CH32V003F4P6 dedicated
Host: Android Bionic arm64-v8a (NDK 27.2.12479018, minimum API 26)
Compiler source: LLVM $LLVM_VERSION, CH32 patches from ch32rv-toolchain commit 0b38e4e2dcf37fdb55bbb87fe9d5e68966c5966d
Firmware target: CH32V003F4P6 only; RV32EC+Zicsr / ILP32E; 16 KiB Flash / 2 KiB SRAM
Programmer: WCH-Link E, CH32V003F4P6 validated target profile
Target libraries: libc.a and libclang_rt.builtins.a for RV32EC/ILP32E only
C firmware profile; C++ runtime libraries and other MCU SDKs are intentionally omitted.
EOF
else
  cat > "$ASSETS/CH32_STUDIO_TOOLCHAIN.txt" <<EOF
Host: Android Bionic arm64-v8a (NDK 27.2.12479018, minimum API 26)
Compiler source: LLVM $LLVM_VERSION, CH32 patches from ch32rv-toolchain commit 0b38e4e2dcf37fdb55bbb87fe9d5e68966c5966d
Build-enabled firmware targets: 32 registered CH32V003/CH32VM00X ordering codes, baseline RV32EC+Zicsr / ILP32E
Programmer-enabled target: CH32V003F4P6 only; all other targets are build-only
Additional staged SDKs: CH32VM00X family (28 ordering codes) and CH32V203K8T6 RV32IMAC SDK (selection/probe only; build and programming remain gated)
Target libraries: official ch32rv-toolchain v23.1.7-1 RV32EC/ILP32E runtime archives
Linux archive is used only as the source of target-side libraries; no Linux executable is packaged.
EOF
fi
(
  cd "$ASSETS"
  find . -type f ! -name SHA256SUMS -print0 | sort -z | xargs -0 sha256sum > SHA256SUMS
)
(
  cd "$JNI"
  for f in libch32clang.so libch32ldlld.so libch32objcopy.so libch32size.so libch32readelf.so libch32ldwrapper.so; do
    [[ -f "$f" ]] || continue
    sha256sum "$f"
  done
) > "$DIST/native-tools.sha256"

file "$JNI/libch32clang.so" "$JNI/libch32ldlld.so" "$JNI/libch32ldwrapper.so"
echo "Android toolchain staged in app/src/main/{jniLibs,assets}. Build the APK next."
