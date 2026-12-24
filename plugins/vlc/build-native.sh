#!/usr/bin/env bash
set -euo pipefail

# Builds LibVLC-Android AAR from VideoLAN's official source (vlc-android tag libvlc-3.7.8)
# following F-Droid's org.videolan.vlc buildsystem/compile.sh convention.
#
# Output:
#   <out_aar>   (default: ./build/libvlc/libvlc-all-3.7.8.aar)
#
# Usage (Linux x86_64 recommended, matching F-Droid buildserver / VideoLAN CI):
#   ABIS="arm64-v8a armeabi-v7a x86_64" plugins/vlc/build-native.sh /path/to/libvlc-all-3.7.8.aar
# Then build :plugins:vlc with:
#   -Pprism.vlcLibAar=/path/to/libvlc-all-3.7.8.aar
#
# Note: Pass VLC_ANDROID_SRC_DIR=/path/to/vlc-android when building from an F-Droid srclib
# checkout so no clone is performed inside this script.

abspath() {
  python3 - "$1" <<'PY'
import os, sys
print(os.path.abspath(sys.argv[1]))
PY
}

OUT_AAR="$(abspath "${1:-$(pwd)/build/libvlc/libvlc-all-3.7.8.aar}")"
VLC_ANDROID_TAG="${VLC_ANDROID_TAG:-libvlc-3.7.8}"
ABIS="${ABIS:-arm64-v8a armeabi-v7a x86_64}"
WORK_DIR="$(abspath "${WORK_DIR:-$(dirname "$OUT_AAR")/.vlc-android-work}")"

if [ -n "${ANDROID_SDK:-}" ]; then
  SDK="$ANDROID_SDK"
elif [ -n "${ANDROID_HOME:-}" ]; then
  SDK="$ANDROID_HOME"
elif [ -n "${ANDROID_SDK_ROOT:-}" ]; then
  SDK="$ANDROID_SDK_ROOT"
elif [ -d "$HOME/Library/Android/sdk" ]; then
  SDK="$HOME/Library/Android/sdk"
else
  SDK="/opt/android-sdk"
fi
NDK="${ANDROID_NDK:-${ANDROID_NDK_HOME:-${SDK}/ndk/28.2.13676358}}"

export ANDROID_SDK="$SDK"
export ANDROID_NDK="$NDK"
export ANDROID_HOME="$SDK"
export ANDROID_NDK_HOME="$NDK"

for tool in git make autoconf automake libtool cmake pkg-config patch curl tar; do
  if ! command -v "$tool" >/dev/null 2>&1; then
    echo "ERROR: missing required tool '$tool'." >&2
    exit 2
  fi
done
if [ ! -d "$ANDROID_NDK/toolchains/llvm/prebuilt" ]; then
  echo "ERROR: Android NDK not found at $ANDROID_NDK (set ANDROID_NDK or ANDROID_SDK)." >&2
  exit 2
fi

if [ "$(uname -s)" != "Linux" ] && [ "${ALLOW_NON_LINUX:-0}" != "1" ]; then
  echo "ERROR: VideoLAN buildsystem/compile.sh is supported on Linux x86_64 hosts (set ALLOW_NON_LINUX=1 to override)." >&2
  exit 2
fi

mkdir -p "$(dirname "$OUT_AAR")"

if [ -n "${VLC_ANDROID_SRC_DIR:-}" ]; then
  SRC_DIR="$(abspath "$VLC_ANDROID_SRC_DIR")"
  if [ ! -x "$SRC_DIR/buildsystem/compile.sh" ]; then
    echo "ERROR: VLC_ANDROID_SRC_DIR=$SRC_DIR does not contain executable buildsystem/compile.sh" >&2
    exit 2
  fi
else
  SRC_DIR="$WORK_DIR"
  if [ ! -d "$SRC_DIR/.git" ]; then
    mkdir -p "$(dirname "$SRC_DIR")"
    git clone --depth 1 --branch "$VLC_ANDROID_TAG" https://code.videolan.org/videolan/vlc-android.git "$SRC_DIR"
  fi
fi

# Note: VideoLAN's buildsystem/compile.sh builds ${VLC_LIBJNI_PATH:-$SRC_DIR/libvlcjni}/libvlc
# and accepts arm64-v8a/arm64, armeabi-v7a/arm, and x86_64.
export VLC_LIBJNI_PATH="${VLC_LIBJNI_PATH:-$SRC_DIR/libvlcjni}"
if [ -n "${VLC_SRC_DIR:-}" ]; then
  export VLC_SRC_DIR="$(abspath "$VLC_SRC_DIR")"
fi

normalize_vlc_arch() {
  case "$1" in
    arm64-v8a|arm64) echo "arm64-v8a" ;;
    armeabi-v7a|arm|armv7) echo "armeabi-v7a" ;;
    x86_64) echo "x86_64" ;;
    *)
      echo "ERROR: unsupported ABI '$1' (expected arm64-v8a, armeabi-v7a, x86_64)" >&2
      exit 2
      ;;
  esac
}

cd "$SRC_DIR"
EXPECTED_ABIS=()
for abi in $ABIS; do
  norm_abi="$(normalize_vlc_arch "$abi")"
  EXPECTED_ABIS+=("$norm_abi")
  echo "=== Building LibVLC ($VLC_ANDROID_TAG) for $norm_abi (compile.sh -l -r -a $norm_abi) ==="
  ./buildsystem/compile.sh -l -r -a "$norm_abi"
done

AAR_DIR="$VLC_LIBJNI_PATH/libvlc/build/outputs/aar"
BUILT_AAR=""
if [ -d "$AAR_DIR" ]; then
  BUILT_AAR="$(find "$AAR_DIR" -maxdepth 1 -name '*.aar' -type f -exec ls -t {} + 2>/dev/null | head -n 1 || true)"
fi
if [ -z "$BUILT_AAR" ] || [ ! -f "$BUILT_AAR" ]; then
  echo "ERROR: compile.sh finished but no AAR was found in $AAR_DIR" >&2
  exit 1
fi

cp -f "$BUILT_AAR" "$OUT_AAR"

# Verify every requested ABI's libvlc.so and libvlcjni.so actually landed inside the AAR.
python3 - "$OUT_AAR" "${EXPECTED_ABIS[@]}" <<'PY'
import sys, zipfile
aar_path = sys.argv[1]
expected = sys.argv[2:]
with zipfile.ZipFile(aar_path, 'r') as zf:
    names = set(zf.namelist())
missing = []
for abi in expected:
    for lib in ("libvlc.so", "libvlcjni.so"):
        entry = f"jni/{abi}/{lib}"
        if entry not in names:
            missing.append(entry)
if missing:
    raise SystemExit(
        f"ERROR: {aar_path} is missing expected native libraries: {', '.join(missing)}"
    )
print(f"Verified ABIs in {aar_path}: {', '.join(expected)}")
PY

echo "Built LibVLC AAR -> $OUT_AAR"
ls -lh "$OUT_AAR"
echo "Build :plugins:vlc with -Pprism.vlcLibAar=$OUT_AAR"
