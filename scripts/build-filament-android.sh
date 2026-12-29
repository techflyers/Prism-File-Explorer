#!/usr/bin/env bash
set -euo pipefail

# Compiles Google Filament 1.82.0 (Apache-2.0) from source into Android AARs for the
# F-Droid flavor:
#   <out_dir>/filament-android-release.aar
#   <out_dir>/gltfio-android-release.aar
#   <out_dir>/filament-utils-android-release.aar
#
# Usage:
#   ABIS="arm64-v8a armeabi-v7a x86_64" scripts/build-filament-android.sh [out_dir]
# Then assemble :app with:
#   -Pprism.filamentAarDir=<out_dir>
#
# Environment overrides:
#   FILAMENT_TAG      Upstream git tag (default: v1.82.0)
#   FILAMENT_SRC_DIR  Pre-fetched Filament checkout (e.g. F-Droid srclib); copied so
#                     patching build/common/versions never dirties the caller's checkout.
#   OFFLINE=1         Refuse to clone from GitHub if FILAMENT_SRC_DIR is not provided.
#   EXCLUDE_VULKAN=1  Pass -v to Filament build.sh (default 0: keep Vulkan enabled).
#   KEEP_WORK=1       Preserve WORK_DIR on exit for debugging.
#   JOBS              Parallel build jobs (default: host CPU count).
#
# Requirements:
#   clang >= 17, cmake >= 3.22.1, ninja >= 1.10, JDK 21, python3, git, unzip,
#   Android SDK + NDK (upstream pins NDK 30; script adapts build/common/versions to
#   the installed NDK such as 28.2.13676358 if NDK 30 is absent).
#   On Linux, also install: libglu1-mesa-dev libc++-dev libc++abi-dev libxi-dev
#   libxcomposite-dev libxxf86vm-dev.

FILAMENT_TAG="${FILAMENT_TAG:-v1.82.0}"
ABIS="${ABIS:-arm64-v8a armeabi-v7a x86_64}"
OFFLINE="${OFFLINE:-0}"
EXCLUDE_VULKAN="${EXCLUDE_VULKAN:-0}"
REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

abspath() {
  python3 - "$1" <<'PY'
import os, sys
print(os.path.abspath(sys.argv[1]))
PY
}

OUT_DIR="$(abspath "${1:-${REPO_ROOT}/build/filament-aars}")"
WORK_DIR="$(abspath "${WORK_DIR:-/tmp/filament-build}")"

if [ -n "${ANDROID_HOME:-}" ]; then
  SDK="$ANDROID_HOME"
elif [ -n "${ANDROID_SDK_ROOT:-}" ]; then
  SDK="$ANDROID_SDK_ROOT"
elif [ -d "$HOME/Library/Android/sdk" ]; then
  SDK="$HOME/Library/Android/sdk"
else
  SDK="/opt/android-sdk"
fi
export ANDROID_HOME="$SDK"
export ANDROID_SDK_ROOT="$SDK"

if [ -z "${NDK_VERSION:-}" ]; then
  if [ -d "$SDK/ndk" ]; then
    NDK_VERSION="$(ls "$SDK/ndk" | sort -V | grep -E '^30\.' | tail -n 1 || true)"
    if [ -z "$NDK_VERSION" ]; then
      NDK_VERSION="$(ls "$SDK/ndk" | sort -V | tail -n 1 || true)"
    fi
  fi
fi
if [ -z "${NDK_VERSION:-}" ] || [ ! -d "$SDK/ndk/$NDK_VERSION/toolchains/llvm/prebuilt" ]; then
  echo "ERROR: Android NDK not found under $SDK/ndk (install NDK 30.x or 28.2.13676358)." >&2
  exit 2
fi
NDK_MAJOR="${NDK_VERSION%%.*}"
NDK_READELF="$(find "$SDK/ndk/$NDK_VERSION" -name llvm-readelf 2>/dev/null | head -n 1 || true)"

for tool in git cmake ninja clang clang++ python3 unzip; do
  if ! command -v "$tool" >/dev/null 2>&1; then
    echo "ERROR: missing required tool '$tool'." >&2
    exit 2
  fi
done

cleanup() {
  if [ "${KEEP_WORK:-0}" != "1" ]; then
    rm -rf "$WORK_DIR"
  fi
}
trap cleanup EXIT

rm -rf "$WORK_DIR"
if [ -n "${FILAMENT_SRC_DIR:-}" ]; then
  FILAMENT_SRC_DIR="$(abspath "$FILAMENT_SRC_DIR")"
  if [ ! -x "$FILAMENT_SRC_DIR/build.sh" ]; then
    echo "ERROR: FILAMENT_SRC_DIR=$FILAMENT_SRC_DIR does not contain executable build.sh" >&2
    exit 2
  fi
  echo "=== Copying Filament source from $FILAMENT_SRC_DIR ==="
  mkdir -p "$WORK_DIR"
  cp -R "${FILAMENT_SRC_DIR}/." "$WORK_DIR/"
else
  if [ "$OFFLINE" = "1" ]; then
    echo "ERROR: OFFLINE=1 set and FILAMENT_SRC_DIR not provided; refusing to clone from GitHub." >&2
    exit 2
  fi
  echo "=== Cloning google/filament@$FILAMENT_TAG ==="
  git clone --depth 1 --branch "$FILAMENT_TAG" https://github.com/google/filament.git "$WORK_DIR"
fi

# Align Filament's build.sh & toolchain-*.cmake NDK selector with the installed NDK version.
if [ -f "$WORK_DIR/build/common/versions" ]; then
  echo "=== Configuring Filament NDK version -> $NDK_VERSION (major $NDK_MAJOR) ==="
  python3 - "$WORK_DIR/build/common/versions" "$NDK_VERSION" <<'PY'
import re, sys
path, ndk_ver = sys.argv[1], sys.argv[2]
text = open(path).read()
new_text, count = re.subn(r'^GITHUB_NDK_VERSION=.*$', f'GITHUB_NDK_VERSION={ndk_ver}', text, flags=re.M)
if count == 0:
    raise SystemExit(f"GITHUB_NDK_VERSION not found in {path}")
open(path, "w").write(new_text)
PY
fi

# Normalize ABI list to comma-separated format expected by Filament's build.sh -q.
ABI_LIST=()
for abi in $ABIS; do
  case "$abi" in
    arm64-v8a|armeabi-v7a|x86_64|x86) ABI_LIST+=("$abi") ;;
    *)
      echo "ERROR: unsupported ABI '$abi'" >&2
      exit 2
      ;;
  esac
done
FILAMENT_ABIS="$(IFS=,; echo "${ABI_LIST[*]}")"

BUILD_FLAGS=(-p android -i -q "$FILAMENT_ABIS")
if [ "$EXCLUDE_VULKAN" = "1" ]; then
  BUILD_FLAGS+=(-v)
fi

echo "=== Building Filament $FILAMENT_TAG for Android ABIs: $FILAMENT_ABIS (NDK $NDK_VERSION) ==="
(
  cd "$WORK_DIR"
  export ANDROID_HOME="$SDK"
  export ANDROID_NDK_HOME="$SDK/ndk/$NDK_VERSION"
  ./build.sh "${BUILD_FLAGS[@]}" release
)

mkdir -p "$OUT_DIR"
REQUIRED_AARS=(
  "filament-android-release.aar"
  "gltfio-android-release.aar"
  "filament-utils-android-release.aar"
)
for aar in "${REQUIRED_AARS[@]}"; do
  src="$WORK_DIR/out/$aar"
  if [ ! -f "$src" ]; then
    echo "ERROR: expected Filament output AAR missing: $src" >&2
    exit 1
  fi
  cp -f "$src" "$OUT_DIR/$aar"
done

# Verify every requested ABI's .so exists inside its AAR and is 16 KB aligned on 64-bit ABIs.
python3 - "$OUT_DIR" "$NDK_READELF" "${ABI_LIST[@]}" <<'PY'
import os, subprocess, sys, tempfile, zipfile

out_dir = sys.argv[1]
readelf = sys.argv[2]
abis = sys.argv[3:]
mapping = {
    "filament-android-release.aar": "libfilament-jni.so",
    "gltfio-android-release.aar": "libgltfio-jni.so",
    "filament-utils-android-release.aar": "libfilament-utils-jni.so",
}

with tempfile.TemporaryDirectory() as tmp:
    for aar_name, so_name in mapping.items():
        aar_path = os.path.join(out_dir, aar_name)
        with zipfile.ZipFile(aar_path, "r") as zf:
            names = set(zf.namelist())
            for abi in abis:
                entry = f"jni/{abi}/{so_name}"
                if entry not in names:
                    raise SystemExit(f"ERROR: {aar_name} missing {entry}")
                if readelf and abi in ("arm64-v8a", "x86_64"):
                    dest = zf.extract(entry, tmp)
                    out = subprocess.check_output([readelf, "-lW", dest], text=True, stderr=subprocess.DEVNULL)
                    for line in out.splitlines():
                        parts = line.split()
                        if parts and parts[0] == "LOAD":
                            align = int(parts[-1], 16)
                            if align < 0x4000:
                                raise SystemExit(f"ERROR: {aar_name}:{entry} LOAD align 0x{align:x} < 0x4000")
        print(f"Verified {aar_name}: {', '.join(abis)}")
PY

echo "=== Filament source AARs ready in $OUT_DIR ==="
ls -lh "$OUT_DIR"/*.aar
echo "Assemble :app (fdroid) with -Pprism.filamentAarDir=$OUT_DIR"
