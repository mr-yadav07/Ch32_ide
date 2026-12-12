#!/usr/bin/env bash
set -euo pipefail
# Backward-compatible entry point. The NDK's default RISC-V ABI set does not
# implement ILP32E; use the CH32-aware compiler instead.
exec bash "$(dirname "$0")/test-ch32rv-toolchain.sh" "$@"
