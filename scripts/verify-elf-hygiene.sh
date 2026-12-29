#!/usr/bin/env bash
set -euo pipefail

# Verifies ELF hygiene for all *.so files inside an APK or AAB:
#   1. 16 KB (0x4000) LOAD segment alignment on 64-bit ABIs (arm64-v8a, x86_64)
#   2. DT_NEEDED allowlist (Android NDK system stubs only; flags unexpected third-party .so deps)
#
# Usage:
#   scripts/verify-elf-hygiene.sh path/to/app.apk [path/to/other.aab ...]
# Set ALLOW_CPPSHARED=1 if checking a build that intentionally ships libc++_shared.so.
# Set ALLOW_LIBVLC=1 temporarily for plugins/vlc until Phase 7A builds LibVLC from source for F-Droid
# (permits libvlc.so solely in DT_NEEDED of libvlcjni.so).

if [ "$#" -lt 1 ]; then
  echo "Usage: $0 <apk-or-aab> [...]" >&2
  exit 2
fi

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
NDK_READELF="$(find "$SDK/ndk" -name llvm-readelf 2>/dev/null | sort -V | tail -n 1 || true)"
if [ -z "$NDK_READELF" ]; then
  NDK_READELF="$(command -v llvm-readelf || command -v readelf || true)"
fi
if [ -z "$NDK_READELF" ]; then
  echo "ERROR: llvm-readelf not found (install Android NDK or LLVM)." >&2
  exit 2
fi

# Android platform NDK public system libraries (plus optional libc++_shared.so when explicitly allowed).
ALLOWED_NEEDED='^(libc\.so|libm\.so|libdl\.so|liblog\.so|libandroid\.so|libjnigraphics\.so|libEGL\.so|libGLESv2\.so|libGLESv3\.so|libOpenSLES\.so|libaaudio\.so|libz\.so|libmediandk\.so|libvulkan\.so|libcamera2ndk\.so|libOpenMAXAL\.so|libnativewindow\.so|libsync\.so|libbinder_ndk\.so)$'
ALLOW_CPPSHARED="${ALLOW_CPPSHARED:-0}"
ALLOW_LIBVLC="${ALLOW_LIBVLC:-0}"
STRICT_NEEDED="${STRICT_NEEDED:-0}"

TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

overall_fail=0

for artifact in "$@"; do
  echo "=== Checking: $artifact ==="
  if [ ! -f "$artifact" ]; then
    echo "  [FAIL MISSING] Artifact not found: $artifact" >&2
    overall_fail=1
    continue
  fi
  extract_dir="$TMP_DIR/$(basename "$artifact").d"
  mkdir -p "$extract_dir"
  unzip -q -o "$artifact" 'lib/*.so' 'base/lib/*.so' -d "$extract_dir" 2>/dev/null || true

  so_count=0
  while IFS= read -r -d '' so; do
    so_count=$((so_count + 1))
    rel="${so#"$extract_dir"/}"
    abi="$(echo "$rel" | sed -E 's#^(base/)?lib/([^/]+)/.*#\2#')"

    # 1. Check 16 KB LOAD alignment on 64-bit ABIs
    if [ "$abi" = "arm64-v8a" ] || [ "$abi" = "x86_64" ]; then
      bad_align="$(python3 - "$NDK_READELF" "$so" <<'PY'
import subprocess, sys
out = subprocess.check_output([sys.argv[1], '-lW', sys.argv[2]], text=True, stderr=subprocess.DEVNULL)
bad = []
for line in out.splitlines():
    parts = line.split()
    if parts and parts[0] == 'LOAD':
        align = int(parts[-1], 16)
        if align < 0x4000:
            bad.append(f"0x{align:x}")
print(" ".join(bad))
PY
)"
      if [ -n "$bad_align" ]; then
        echo "  [FAIL ALIGN] $rel (LOAD align < 0x4000: $bad_align)"
        overall_fail=1
      fi
    fi

    # 2. Check DT_NEEDED entries
    needed="$(python3 - "$NDK_READELF" "$so" <<'PY'
import re, subprocess, sys
out = subprocess.check_output([sys.argv[1], '-d', sys.argv[2]], text=True, stderr=subprocess.DEVNULL)
for line in out.splitlines():
    m = re.search(r'\(NEEDED\).*\[([^\]]+)\]', line)
    if m:
        print(m.group(1))
PY
)"
    while IFS= read -r lib; do
      [ -z "$lib" ] && continue
      if [ "$ALLOW_CPPSHARED" = "1" ] && [ "$lib" = "libc++_shared.so" ]; then
        continue
      fi
      if [ "$ALLOW_LIBVLC" = "1" ] && [ "$(basename "$so")" = "libvlcjni.so" ] && [ "$lib" = "libvlc.so" ]; then
        continue
      fi
      if ! echo "$lib" | grep -qE "$ALLOWED_NEEDED"; then
        if [ "$STRICT_NEEDED" = "1" ]; then
          echo "  [FAIL NEEDED] $rel -> $lib"
          overall_fail=1
        else
          echo "  [WARN NEEDED] $rel -> $lib"
        fi
      fi
    done <<< "$needed"
  done < <(find "$extract_dir" -type f -name '*.so' -print0 | sort -z)

  echo "  Checked $so_count native libraries."
done

if [ "$overall_fail" -ne 0 ]; then
  echo "ELF hygiene check FAILED." >&2
  exit 1
fi
echo "ELF hygiene check PASSED."
