#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
WORK="$ROOT/build/xpack-riscv-none-elf-gcc-14.2.0-3"
ARCHIVE="$ROOT/build/xpack-riscv-none-elf-gcc-14.2.0-3-linux-x64.tar.gz"
URL="https://github.com/xpack-dev-tools/riscv-none-elf-gcc-xpack/releases/download/v14.2.0-3/$(basename "$ARCHIVE")"
SHA256="f574415b63f12b09bdd3475223ab492a465d23810646c90c13a4c3b676c83503"
mkdir -p "$WORK"
if [[ ! -s "$ARCHIVE" ]]; then
  curl --fail --location --retry 3 "$URL" -o "$ARCHIVE"
fi
echo "$SHA256  $ARCHIVE" | sha256sum --check --status
if ! find "$WORK" -type f -path '*/bin/riscv-none-elf-gcc' -print -quit | grep -q .; then
  tar -xzf "$ARCHIVE" -C "$WORK"
fi
GCC="$(find "$WORK" -type f -path '*/bin/riscv-none-elf-gcc' -print -quit)"
test -x "$GCC"
TARGET_FLAGS=(-march=rv32imac_zicsr -mabi=ilp32 -mcmodel=medany)
resolve_library() {
  local name="$1" path
  path="$("$GCC" "${TARGET_FLAGS[@]}" "-print-file-name=$name")"
  if [[ ! -s "$path" ]]; then
    echo "xPack GCC did not resolve $name for RV32IMAC/ILP32: $path" >&2
    exit 1
  fi
  printf '%s' "$path"
}
LIBC="$(resolve_library libc.a)"
LIBM="$(resolve_library libm.a)"
LIBNOSYS="$(resolve_library libnosys.a)"
LIBGCC="$(resolve_library libgcc.a)"
SYSROOT="$("$GCC" -print-sysroot)"
if [[ -z "$SYSROOT" || ! -d "$SYSROOT/include" ]]; then
  PREFIX="$(dirname "$(dirname "$GCC")")"
  SYSROOT="$PREFIX/riscv-none-elf"
fi
for header in stdio.h stdint.h stdlib.h string.h math.h; do
  test -s "$SYSROOT/include/$header" || {
    echo "xPack newlib header is missing: $SYSROOT/include/$header" >&2
    exit 1
  }
done
DEST="$ROOT/app/src/main/assets/toolchain/lib/clang-runtimes/rv32imac/ilp32"
rm -rf "$DEST"
mkdir -p "$DEST/lib" "$DEST/include"
cp "$LIBC" "$LIBM" "$LIBNOSYS" "$LIBGCC" "$DEST/lib/"
cp -a "$SYSROOT/include/." "$DEST/include/"
for library in libc.a libm.a libnosys.a libgcc.a; do
  test -s "$DEST/lib/$library"
done
for header in stdio.h stdint.h stdlib.h string.h math.h; do
  test -s "$DEST/include/$header"
done
(
  cd "$ROOT/app/src/main/assets/toolchain"
  find . -type f ! -name SHA256SUMS -print0 | sort -z | xargs -0 sha256sum > SHA256SUMS
)
echo "Staged xPack 14.2.0-3 RV32IMAC/ILP32 newlib runtime and regenerated toolchain SHA256SUMS."
