#!/usr/bin/env bash
set -euo pipefail

# Cross-compiles Tectonic 0.16.9 and ALL non-system C/C++ dependencies statically with Android NDK:
#   zlib, libpng, freetype2, expat, fontconfig, graphite2, icu4c (with static icudata),
#   vendored HarfBuzz (built by Tectonic), and vendored OpenSSL (via native-tls-vendored).
#
# Output layout:
#   <out_dir>/<abi>/libtectonic.so    (ET_DYN PIE, 16 KB aligned, dynamic Bionic libc/libm/libdl only)
#
# Usage:
#   ABIS="arm64-v8a" plugins/latex/build-native.sh /path/to/output/jniLibs
#   (defaults to ABIS="arm64-v8a armeabi-v7a x86_64")
# Then pass -Pprism.latexNativeDir=/path/to/output/jniLibs when assembling :plugins:latex.
#
# Requires: rustup + cargo + cargo-ndk, Android NDK 28.2.13676358, pkg-config, cmake, meson, curl, tar, git, perl.

abspath() {
  python3 - "$1" <<'PY'
import os, sys
print(os.path.abspath(sys.argv[1]))
PY
}

OUT_DIR="$(abspath "${1:-$(pwd)/build/jniLibs}")"
TECTONIC_TAG="${TECTONIC_TAG:-tectonic@0.16.9}"
API_LEVEL="${API_LEVEL:-26}"
ABIS="${ABIS:-arm64-v8a armeabi-v7a x86_64}"
JOBS="${JOBS:-$(sysctl -n hw.ncpu 2>/dev/null || nproc 2>/dev/null || echo 4)}"
export ANDROID_NDK_HOME="${ANDROID_NDK_HOME:-${ANDROID_HOME:-$HOME/Library/Android/sdk}/ndk/28.2.13676358}"
export ANDROID_NDK_ROOT="$ANDROID_NDK_HOME"
CMAKE_BIN="${CMAKE_BIN:-$(command -v cmake || true)}"
NINJA_BIN="${NINJA_BIN:-$(command -v ninja || find "${ANDROID_HOME:-$HOME/Library/Android/sdk}/cmake" -name ninja 2>/dev/null | sort -V | tail -n 1 || true)}"
CACHE_DIR="$(abspath "${DOWNLOAD_CACHE:-$OUT_DIR/.downloads}")"
BUILD_ROOT="$(abspath "${BUILD_ROOT:-$OUT_DIR/.work}")"

# Pinned upstream versions
ZLIB_VER="1.3.1"
LIBPNG_VER="1.6.44"
FREETYPE_VER="2.13.3"
EXPAT_VER="2.6.4"
FONTCONFIG_VER="2.15.0"
GRAPHITE2_VER="1.3.14"
ICU_VER="76.1"
ICU_TAG="release-76-1"
ICU_FILE_VER="76_1"

if [ -z "$CMAKE_BIN" ] || [ ! -x "$CMAKE_BIN" ]; then
  echo "ERROR: cmake not found (install cmake or set CMAKE_BIN)." >&2
  exit 2
fi
for tool in cargo cargo-ndk git pkg-config meson curl tar make perl; do
  if ! command -v "$tool" >/dev/null 2>&1; then
    echo "ERROR: missing required tool '$tool'." >&2
    exit 2
  fi
done
if [ -z "$NINJA_BIN" ] || [ ! -x "$NINJA_BIN" ]; then
  echo "ERROR: ninja not found (install ninja or Android SDK CMake)." >&2
  exit 2
fi

HOST_OS="$(uname -s | tr '[:upper:]' '[:lower:]')"
if [ "$HOST_OS" = "darwin" ]; then
  NDK_TAG="darwin-x86_64"
else
  NDK_TAG="linux-x86_64"
fi
TOOLCHAIN="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$NDK_TAG"
if [ ! -d "$TOOLCHAIN" ]; then
  echo "ERROR: NDK toolchain not found at $TOOLCHAIN" >&2
  exit 2
fi

mkdir -p "$OUT_DIR" "$CACHE_DIR" "$BUILD_ROOT"

fetch_and_extract() {
  local name="$1"
  local archive_name="$2"
  local expected_sha256="$3"
  shift 3
  local archive="$CACHE_DIR/$archive_name"
  local src_dir="$BUILD_ROOT/src/$name"
  if [ ! -s "$archive" ]; then
    if [ "${OFFLINE:-0}" = "1" ]; then
      echo "ERROR: OFFLINE=1 and cached archive '$archive' is missing." >&2
      return 2
    fi
    local downloaded=0
    local url
    for url in "$@"; do
      echo "  -> Downloading $archive_name from $url" >&2
      rm -f "$archive.tmp"
      if curl -fSL --retry 3 --retry-delay 2 --connect-timeout 20 --max-time 300 -o "$archive.tmp" "$url"; then
        mv "$archive.tmp" "$archive" || { rm -f "$archive.tmp"; return 1; }
        downloaded=1
        break
      fi
      echo "  -> Download failed from $url; trying next mirror if available" >&2
      rm -f "$archive.tmp"
    done
    if [ "$downloaded" -ne 1 ]; then
      echo "ERROR: failed to download $archive_name from all configured URLs." >&2
      return 1
    fi
  fi
  if [ -n "$expected_sha256" ]; then
    local actual_sha256
    if command -v sha256sum >/dev/null 2>&1; then
      actual_sha256="$(sha256sum "$archive" | awk '{print $1}')" || return 1
    else
      actual_sha256="$(shasum -a 256 "$archive" | awk '{print $1}')" || return 1
    fi
    if [ "$actual_sha256" != "$expected_sha256" ]; then
      echo "ERROR: SHA-256 mismatch for $archive_name (got $actual_sha256, expected $expected_sha256)" >&2
      rm -f "$archive"
      return 1
    fi
  fi
  if [ ! -d "$src_dir" ]; then
    mkdir -p "$src_dir" || return 1
    if ! tar -xf "$archive" -C "$src_dir" --strip-components=1; then
      rm -rf "$src_dir"
      return 1
    fi
  fi
  echo "$src_dir"
}

echo "=== Fetching upstream sources ==="
ZLIB_SRC="$(fetch_and_extract "zlib-$ZLIB_VER" "zlib-${ZLIB_VER}.tar.gz" "9a93b2b7dfdac77ceba5a558a580e74667dd6fede4585b91eefb60f03b72df23" \
  "https://github.com/madler/zlib/releases/download/v${ZLIB_VER}/zlib-${ZLIB_VER}.tar.gz")"
PNG_SRC="$(fetch_and_extract "libpng-$LIBPNG_VER" "libpng-${LIBPNG_VER}.tar.gz" "0ef5b633d0c65f780c4fced27ff832998e71478c13b45dfb6e94f23a82f64f7c" \
  "https://github.com/pnggroup/libpng/archive/refs/tags/v${LIBPNG_VER}.tar.gz")"
FREETYPE_SRC="$(fetch_and_extract "freetype-$FREETYPE_VER" "freetype-${FREETYPE_VER}.tar.xz" "0550350666d427c74daeb85d5ac7bb353acba5f76956395995311a9c6f063289" \
  "https://download.savannah.gnu.org/releases/freetype/freetype-${FREETYPE_VER}.tar.xz" \
  "https://download-mirror.savannah.gnu.org/releases/freetype/freetype-${FREETYPE_VER}.tar.xz" \
  "https://downloads.sourceforge.net/project/freetype/freetype2/${FREETYPE_VER}/freetype-${FREETYPE_VER}.tar.xz")"
EXPAT_SRC="$(fetch_and_extract "expat-$EXPAT_VER" "expat-${EXPAT_VER}.tar.gz" "fd03b7172b3bd7427a3e7a812063f74754f24542429b634e0db6511b53fb2278" \
  "https://github.com/libexpat/libexpat/releases/download/R_${EXPAT_VER//./_}/expat-${EXPAT_VER}.tar.gz")"
FONTCONFIG_SRC="$(fetch_and_extract "fontconfig-$FONTCONFIG_VER" "fontconfig-${FONTCONFIG_VER}.tar.xz" "63a0658d0e06e0fa886106452b58ef04f21f58202ea02a94c39de0d3335d7c0e" \
  "https://www.freedesktop.org/software/fontconfig/release/fontconfig-${FONTCONFIG_VER}.tar.xz")"
GRAPHITE2_SRC="$(fetch_and_extract "graphite2-$GRAPHITE2_VER" "graphite2-${GRAPHITE2_VER}.tgz" "f99d1c13aa5fa296898a181dff9b82fb25f6cc0933dbaa7a475d8109bd54209d" \
  "https://github.com/silnrsi/graphite/releases/download/${GRAPHITE2_VER}/graphite2-${GRAPHITE2_VER}.tgz")"
ICU_SRC="$(fetch_and_extract "icu-$ICU_VER" "icu4c-${ICU_FILE_VER}-src.tgz" "dfacb46bfe4747410472ce3e1144bf28a102feeaa4e3875bac9b4c6cf30f4f3e" \
  "https://github.com/unicode-org/icu/releases/download/${ICU_TAG}/icu4c-${ICU_FILE_VER}-src.tgz")"

TECTONIC_SRC="$BUILD_ROOT/src/tectonic"
if [ -n "${TECTONIC_SRC_DIR:-}" ]; then
  TECTONIC_SRC_DIR="$(abspath "$TECTONIC_SRC_DIR")"
  if [ ! -f "$TECTONIC_SRC_DIR/Cargo.toml" ]; then
    echo "ERROR: TECTONIC_SRC_DIR=$TECTONIC_SRC_DIR does not contain Cargo.toml" >&2
    exit 2
  fi
  if [ "$TECTONIC_SRC_DIR" != "$TECTONIC_SRC" ]; then
    # Copy externally provided srclib so patching never dirties the caller's checkout.
    rm -rf "$TECTONIC_SRC"
    mkdir -p "$TECTONIC_SRC"
    cp -R "${TECTONIC_SRC_DIR}/." "$TECTONIC_SRC/"
  fi
elif [ ! -d "$TECTONIC_SRC" ]; then
  if [ "${OFFLINE:-0}" = "1" ]; then
    echo "ERROR: OFFLINE=1 and TECTONIC_SRC_DIR / cached checkout '$TECTONIC_SRC' is missing." >&2
    exit 2
  fi
  echo "  -> Cloning $TECTONIC_TAG"
  git clone --depth 1 --recurse-submodules --shallow-submodules --branch "$TECTONIC_TAG" https://github.com/tectonic-typesetting/tectonic.git "$TECTONIC_SRC"
elif [ ! -f "$TECTONIC_SRC/crates/bridge_harfbuzz/harfbuzz/src/harfbuzz.cc" ]; then
  if [ "${OFFLINE:-0}" = "1" ]; then
    echo "ERROR: OFFLINE=1 and Tectonic HarfBuzz submodule is not initialized." >&2
    exit 2
  fi
  echo "  -> Initializing Tectonic submodules"
  git -C "$TECTONIC_SRC" submodule update --init --depth 1
fi

# Apply security & reliability patches to our working Tectonic checkout (idempotent, fail-closed):
#   1. Enforce root containment (reject absolute paths, escaping `..`, and escaping symlinks)
#      in FilesystemIo when absolute_allowed is false, and bind FilesystemIo + write_files to
#      SecuritySettings::allow_extra_search_paths() so --untrusted / TECTONIC_UNTRUSTED_MODE
#      blocks \input{/etc/hosts}, \input{../...}, and \openout escapes.
#   2. Clear retry buffer `v` and verify exact byte length on retries in itar.rs & ttb_net.rs
#      so transient mid-body timeouts or short reads cannot permanently poison tectonic-cache.
#   3. Remove temp cache files on write/rename failure in cache.rs.
echo "=== Applying Tectonic patches ==="
python3 - "$TECTONIC_SRC" <<'PY'
import sys
from pathlib import Path

root = Path(sys.argv[1])

def patch_once(rel_path: str, marker: str, replacements: list[tuple[str, str]]) -> None:
    path = root / rel_path
    text = path.read_text()
    if marker in text:
        print(f"  [ok] already patched: {rel_path}")
        return
    for idx, (old, new) in enumerate(replacements, 1):
        count = text.count(old)
        if count != 1:
            raise SystemExit(
                f"ERROR: patch mismatch in {rel_path} (replacement #{idx}: expected 1 match, found {count})"
            )
        text = text.replace(old, new, 1)
    path.write_text(text)
    print(f"  [patched] {rel_path}")

def upgrade_containment_v1(rel_path: str) -> bool:
    path = root / rel_path
    text = path.read_text()
    if "/* prism-patch-containment-v2 */" in text:
        print(f"  [ok] already patched: {rel_path}")
        return True
    if "/* prism-patch-containment */" not in text:
        return False
    old_block = """                Err(e) if e.kind() == io::ErrorKind::NotFound => {
                    match probe.parent() {
                        Some(parent) if parent != probe && !parent.as_os_str().is_empty() => {
                            probe = parent;
                        }
                        _ => break,
                    }
                }
                Err(e) if e.raw_os_error() == Some(libc::ENOTDIR) => break,"""
    new_block = """                Err(e)
                    if e.kind() == io::ErrorKind::NotFound
                        || e.raw_os_error() == Some(libc::ENOTDIR) =>
                {
                    match probe.parent() {
                        Some(parent) if parent != probe && !parent.as_os_str().is_empty() => {
                            probe = parent;
                        }
                        _ => break,
                    }
                }"""
    if text.count(old_block) != 1 or text.count("/* prism-patch-containment */") != 1:
        raise SystemExit(f"ERROR: failed to upgrade v1 containment patch in {rel_path}")
    text = text.replace("/* prism-patch-containment */", "/* prism-patch-containment-v2 */", 1)
    text = text.replace(old_block, new_block, 1)
    path.write_text(text)
    print(f"  [upgraded] {rel_path} (v1 -> v2 ENOTDIR walk-up)")
    return True

if not upgrade_containment_v1("crates/io_base/src/filesystem.rs"):
    patch_once(
        "crates/io_base/src/filesystem.rs",
        "/* prism-patch-containment-v2 */",
        [
            (
                "    path::{Path, PathBuf},",
                "    path::{Component, Path, PathBuf},",
            ),
            (
                """    fn construct_path(&mut self, name: &str) -> Result<PathBuf> {
        let path = Path::new(name);

        if path.is_absolute() && !self.absolute_allowed {
            return Err(TectonicIoError::PathForbidden(path.to_owned()).into());
        }

        let mut combined = PathBuf::from(&self.root);
        combined.push(path);
        Ok(combined)
    }""",
                """    fn construct_path(&mut self, name: &str) -> Result<PathBuf> {
        let path = Path::new(name);

        if !self.absolute_allowed {
            return resolve_contained_path(&self.root, path);
        }

        let mut combined = PathBuf::from(&self.root);
        combined.push(path);
        Ok(combined)
    }""",
            ),
            (
                "fn make_abspath<P: AsRef<Path>>(path: P) -> Result<PathBuf> {",
                """/* prism-patch-containment-v2 */
/// Resolve `path` relative to `root`, rejecting absolute paths, Windows prefixes,
/// `..` segments that escape `root`, and existing symlinks (including ancestor or
/// dangling symlinks) that escape `root`.
pub fn resolve_contained_path(root: &Path, path: &Path) -> Result<PathBuf> {
    let effective_root = if root.as_os_str().is_empty() {
        Path::new(".")
    } else {
        root
    };
    let mut normalized = PathBuf::new();
    for comp in path.components() {
        match comp {
            Component::CurDir => {}
            Component::Normal(seg) => normalized.push(seg),
            Component::ParentDir => {
                if !normalized.pop() {
                    return Err(TectonicIoError::PathForbidden(path.to_owned()).into());
                }
            }
            Component::RootDir | Component::Prefix(_) => {
                return Err(TectonicIoError::PathForbidden(path.to_owned()).into());
            }
        }
    }
    let combined = effective_root.join(&normalized);
    if let Ok(canon_root) = std::fs::canonicalize(effective_root) {
        let mut probe = combined.as_path();
        loop {
            match std::fs::symlink_metadata(probe) {
                Ok(_) => match std::fs::canonicalize(probe) {
                    Ok(canon_probe) if canon_probe.starts_with(&canon_root) => break,
                    _ => return Err(TectonicIoError::PathForbidden(path.to_owned()).into()),
                },
                Err(e)
                    if e.kind() == io::ErrorKind::NotFound
                        || e.raw_os_error() == Some(libc::ENOTDIR) =>
                {
                    match probe.parent() {
                        Some(parent) if parent != probe && !parent.as_os_str().is_empty() => {
                            probe = parent;
                        }
                        _ => break,
                    }
                }
                Err(_) => return Err(TectonicIoError::PathForbidden(path.to_owned()).into()),
            }
        }
    }
    if root.as_os_str().is_empty() {
        Ok(normalized)
    } else {
        Ok(root.join(&normalized))
    }
}

fn make_abspath<P: AsRef<Path>>(path: P) -> Result<PathBuf> {""",
            ),
        ],
    )

patch_once(
    "src/driver.rs",
    "/* prism-patch-untrusted-fs */",
    [
        (
            "        let filesystem = FilesystemIo::new(&filesystem_root, false, true, hidden_input_paths);",
            """        /* prism-patch-untrusted-fs */
        let filesystem = FilesystemIo::new(
            &filesystem_root,
            false,
            self.security.allow_extra_search_paths(),
            hidden_input_paths,
        );""",
        ),
        (
            "            let real_path = root.join(name);",
            """            let real_path = if self.security.allow_extra_search_paths() {
                root.join(name)
            } else {
                tectonic_io_base::filesystem::resolve_contained_path(root, Path::new(name))?
            };""",
        ),
    ],
)

patch_once(
    "crates/bundles/src/itar.rs",
    "/* prism-patch-retry-clear */",
    [
        (
            """        // Get file with retries
        for i in 0..NET_RETRY_ATTEMPTS {
            let mut stream = match self""",
            """        // Get file with retries
        /* prism-patch-retry-clear */
        for i in 0..NET_RETRY_ATTEMPTS {
            v.clear();
            let mut stream = match self""",
        ),
        (
            """            match stream.read_to_end(&mut v) {
                Ok(_) => {}
                Err(e) => {
                    tt_warning!(status,
                        "failure downloading \\"{}\\" from network ({}/{NET_RETRY_ATTEMPTS})",
                        info.name, i+1; e.into()
                    );
                    thread::sleep(Duration::from_millis(NET_RETRY_SLEEP_MS));
                    continue;
                }
            };

            return OpenResult::Ok(InputHandle::new_read_only(""",
            """            match stream.read_to_end(&mut v) {
                Ok(_) => {}
                Err(e) => {
                    tt_warning!(status,
                        "failure downloading \\"{}\\" from network ({}/{NET_RETRY_ATTEMPTS})",
                        info.name, i+1; e.into()
                    );
                    thread::sleep(Duration::from_millis(NET_RETRY_SLEEP_MS));
                    continue;
                }
            };

            if v.len() != info.length {
                tt_warning!(status,
                    "incomplete download of \\"{}\\" from network ({} of {} bytes) ({}/{NET_RETRY_ATTEMPTS})",
                    info.name, v.len(), info.length, i+1
                );
                thread::sleep(Duration::from_millis(NET_RETRY_SLEEP_MS));
                continue;
            }

            return OpenResult::Ok(InputHandle::new_read_only(""",
        ),
    ],
)

patch_once(
    "crates/bundles/src/ttb_net.rs",
    "/* prism-patch-retry-clear */",
    [
        (
            """        // Get file with retries
        for i in 0..NET_RETRY_ATTEMPTS {
            let mut reader = match read_fileinfo(info, self.reader.as_mut().unwrap()) {""",
            """        // Get file with retries
        /* prism-patch-retry-clear */
        for i in 0..NET_RETRY_ATTEMPTS {
            v.clear();
            let mut reader = match read_fileinfo(info, self.reader.as_mut().unwrap()) {""",
        ),
        (
            """            match reader.read_to_end(&mut v) {
                Ok(_) => {}
                Err(e) => {
                    tt_warning!(status,
                        "failure downloading \\"{}\\" from network ({}/{NET_RETRY_ATTEMPTS})",
                        info.name, i+1; e.into()
                    );
                    thread::sleep(Duration::from_millis(NET_RETRY_SLEEP_MS));
                    continue;
                }
            };

            return OpenResult::Ok(InputHandle::new_read_only(""",
            """            match reader.read_to_end(&mut v) {
                Ok(_) => {}
                Err(e) => {
                    tt_warning!(status,
                        "failure downloading \\"{}\\" from network ({}/{NET_RETRY_ATTEMPTS})",
                        info.name, i+1; e.into()
                    );
                    thread::sleep(Duration::from_millis(NET_RETRY_SLEEP_MS));
                    continue;
                }
            };

            if v.len() != info.real_len as usize {
                tt_warning!(status,
                    "incomplete download of \\"{}\\" from network ({} of {} bytes) ({}/{NET_RETRY_ATTEMPTS})",
                    info.name, v.len(), info.real_len, i+1
                );
                thread::sleep(Duration::from_millis(NET_RETRY_SLEEP_MS));
                continue;
            }

            return OpenResult::Ok(InputHandle::new_read_only(""",
        ),
    ],
)

patch_once(
    "crates/bundles/src/cache.rs",
    "/* prism-patch-tmp-cleanup */",
    [
        (
            """            io::copy(&mut reader, &mut file)
                .with_context(|| format!("while writing index {tmp_target:?} in cache"))?;
            drop(file);

            fs::rename(&tmp_target, &target).with_context(|| {
                format!("while renaming index {tmp_target:?} to {target:?} in cache")
            })?;""",
            """            /* prism-patch-tmp-cleanup */
            if let Err(e) = io::copy(&mut reader, &mut file) {
                drop(file);
                let _ = fs::remove_file(&tmp_target);
                return Err(e).with_context(|| format!("while writing index {tmp_target:?} in cache"));
            }
            drop(file);

            if let Err(e) = fs::rename(&tmp_target, &target) {
                let _ = fs::remove_file(&tmp_target);
                return Err(e).with_context(|| {
                    format!("while renaming index {tmp_target:?} to {target:?} in cache")
                });
            }""",
        ),
        (
            """        let tmp_path = self.get_file_path_tmp(&info);
        if let Err(e) = file_create_write(&tmp_path, |f| io::copy(&mut handle, f).map(|_| ())) {
            return OpenResult::Err(e);
        }
        if let Err(e) = fs::rename(&tmp_path, &target) {
            return OpenResult::Err(e.into());
        };""",
            """        let tmp_path = self.get_file_path_tmp(&info);
        if let Err(e) = file_create_write(&tmp_path, |f| io::copy(&mut handle, f).map(|_| ())) {
            let _ = fs::remove_file(&tmp_path);
            return OpenResult::Err(e);
        }
        if let Err(e) = fs::rename(&tmp_path, &target) {
            let _ = fs::remove_file(&tmp_path);
            return OpenResult::Err(e.into());
        };""",
        ),
    ],
)
PY

# Host ICU build (needed once for cross-compiling ICU data)
ICU_HOST_BUILD="$BUILD_ROOT/build/icu-host"
if [ ! -f "$ICU_HOST_BUILD/config/icucross.mk" ]; then
  echo "=== Building host ICU tools (for cross data generation) ==="
  mkdir -p "$ICU_HOST_BUILD"
  (
    cd "$ICU_HOST_BUILD"
    "$ICU_SRC/source/configure" --enable-static --disable-shared \
      --disable-samples --disable-tests --disable-extras --disable-icuio --disable-layoutex
    make -j "$JOBS"
  )
fi

build_abi() {
  local abi="$1"
  local rust_target clang_triple host_triplet cpu_family cpu_name
  case "$abi" in
    arm64-v8a)
      rust_target="aarch64-linux-android"
      clang_triple="aarch64-linux-android${API_LEVEL}"
      host_triplet="aarch64-linux-android"
      cpu_family="aarch64"
      cpu_name="aarch64"
      ;;
    armeabi-v7a)
      rust_target="armv7-linux-androideabi"
      clang_triple="armv7a-linux-androideabi${API_LEVEL}"
      host_triplet="arm-linux-androideabi"
      cpu_family="arm"
      cpu_name="armv7a"
      ;;
    x86_64)
      rust_target="x86_64-linux-android"
      clang_triple="x86_64-linux-android${API_LEVEL}"
      host_triplet="x86_64-linux-android"
      cpu_family="x86_64"
      cpu_name="x86_64"
      ;;
    *)
      echo "ERROR: unsupported ABI '$abi'" >&2
      exit 2
      ;;
  esac

  echo "=========================================="
  echo "  Building Tectonic $TECTONIC_TAG ($abi)"
  echo "=========================================="

  local PREFIX="$BUILD_ROOT/prefix/$abi"
  local BDIR="$BUILD_ROOT/build/$abi"
  mkdir -p "$PREFIX/lib/pkgconfig" "$PREFIX/include" "$BDIR" "$OUT_DIR/$abi"

  local CC="$TOOLCHAIN/bin/${clang_triple}-clang"
  local CXX="$TOOLCHAIN/bin/${clang_triple}-clang++"
  local AR="$TOOLCHAIN/bin/llvm-ar"
  local RANLIB="$TOOLCHAIN/bin/llvm-ranlib"
  local STRIP="$TOOLCHAIN/bin/llvm-strip"
  local NM="$TOOLCHAIN/bin/llvm-nm"
  local SYSROOT="$TOOLCHAIN/sysroot"
  local COMMON_CFLAGS="-O2 -fPIC -ffunction-sections -fdata-sections -DANDROID -D__ANDROID_API__=${API_LEVEL}"
  local COMMON_CXXFLAGS="$COMMON_CFLAGS -std=c++17"
  local COMMON_LDFLAGS="-Wl,-z,max-page-size=16384 -Wl,-z,noexecstack"
  local CMAKE_COMMON=(
    -G Ninja "-DCMAKE_MAKE_PROGRAM=$NINJA_BIN"
    "-DCMAKE_TOOLCHAIN_FILE=$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake"
    "-DANDROID_ABI=$abi"
    "-DANDROID_PLATFORM=android-${API_LEVEL}"
    "-DANDROID_STL=c++_static"
    "-DCMAKE_BUILD_TYPE=Release"
    "-DCMAKE_INSTALL_PREFIX=$PREFIX"
    "-DCMAKE_PREFIX_PATH=$PREFIX"
    "-DCMAKE_POSITION_INDEPENDENT_CODE=ON"
    "-DBUILD_SHARED_LIBS=OFF"
    "-DCMAKE_C_FLAGS=$COMMON_CFLAGS"
    "-DCMAKE_CXX_FLAGS=$COMMON_CXXFLAGS"
  )

  export PKG_CONFIG_LIBDIR="$PREFIX/lib/pkgconfig"
  export PKG_CONFIG_PATH="$PREFIX/lib/pkgconfig"
  export PKG_CONFIG_ALLOW_CROSS=1

  # 1. zlib
  if [ ! -f "$PREFIX/lib/libz.a" ]; then
    echo "=== [$abi] 1/7 zlib ==="
    "$CMAKE_BIN" -S "$ZLIB_SRC" -B "$BDIR/zlib" "${CMAKE_COMMON[@]}" -DZLIB_BUILD_EXAMPLES=OFF
    "$CMAKE_BIN" --build "$BDIR/zlib" -j "$JOBS"
    "$CMAKE_BIN" --install "$BDIR/zlib"
    rm -f "$PREFIX/lib/libz.so"*
  fi
  if [ ! -f "$PREFIX/lib/pkgconfig/zlib.pc" ]; then
    cat > "$PREFIX/lib/pkgconfig/zlib.pc" <<EOF
prefix=$PREFIX
libdir=\${prefix}/lib
includedir=\${prefix}/include
Name: zlib
Description: zlib compression library
Version: $ZLIB_VER
Libs: -L\${libdir} -lz
Cflags: -I\${includedir}
EOF
  fi

  # 2. libpng
  if [ ! -f "$PREFIX/lib/libpng16.a" ]; then
    echo "=== [$abi] 2/7 libpng ==="
    "$CMAKE_BIN" -S "$PNG_SRC" -B "$BDIR/png" "${CMAKE_COMMON[@]}" \
      -DPNG_SHARED=OFF -DPNG_STATIC=ON -DPNG_TESTS=OFF -DPNG_TOOLS=OFF \
      -DZLIB_ROOT="$PREFIX" -DZLIB_LIBRARY="$PREFIX/lib/libz.a" -DZLIB_INCLUDE_DIR="$PREFIX/include"
    "$CMAKE_BIN" --build "$BDIR/png" -j "$JOBS"
    "$CMAKE_BIN" --install "$BDIR/png"
  fi

  # 3. freetype2
  if [ ! -f "$PREFIX/lib/libfreetype.a" ]; then
    echo "=== [$abi] 3/7 freetype2 ==="
    "$CMAKE_BIN" -S "$FREETYPE_SRC" -B "$BDIR/freetype" "${CMAKE_COMMON[@]}" \
      -DFT_DISABLE_HARFBUZZ=ON -DFT_DISABLE_BROTLI=ON -DFT_DISABLE_BZIP2=ON -DFT_DISABLE_PNG=OFF -DFT_DISABLE_ZLIB=OFF \
      -DZLIB_LIBRARY="$PREFIX/lib/libz.a" -DZLIB_INCLUDE_DIR="$PREFIX/include" \
      -DPNG_LIBRARY="$PREFIX/lib/libpng16.a" -DPNG_PNG_INCLUDE_DIR="$PREFIX/include"
    "$CMAKE_BIN" --build "$BDIR/freetype" -j "$JOBS"
    "$CMAKE_BIN" --install "$BDIR/freetype"
  fi

  # 4. expat
  if [ ! -f "$PREFIX/lib/libexpat.a" ]; then
    echo "=== [$abi] 4/7 expat ==="
    "$CMAKE_BIN" -S "$EXPAT_SRC" -B "$BDIR/expat" "${CMAKE_COMMON[@]}" \
      -DEXPAT_SHARED_LIBS=OFF -DEXPAT_BUILD_DOCS=OFF -DEXPAT_BUILD_EXAMPLES=OFF \
      -DEXPAT_BUILD_TESTS=OFF -DEXPAT_BUILD_TOOLS=OFF
    "$CMAKE_BIN" --build "$BDIR/expat" -j "$JOBS"
    "$CMAKE_BIN" --install "$BDIR/expat"
  fi

  # 5. fontconfig (via meson cross file)
  if [ ! -f "$PREFIX/lib/libfontconfig.a" ]; then
    echo "=== [$abi] 5/7 fontconfig ==="
    local CROSS_FILE="$BDIR/meson-cross.ini"
    cat > "$CROSS_FILE" <<EOF
[binaries]
c = '$CC'
cpp = '$CXX'
ar = '$AR'
strip = '$STRIP'
pkg-config = 'pkg-config'

[host_machine]
system = 'android'
cpu_family = '$cpu_family'
cpu = '$cpu_name'
endian = 'little'

[built-in options]
default_library = 'static'
c_args = ['-O2', '-fPIC', '-DANDROID', '-D__ANDROID_API__=${API_LEVEL}']
cpp_args = ['-O2', '-fPIC', '-DANDROID', '-D__ANDROID_API__=${API_LEVEL}']
c_link_args = ['-Wl,-z,max-page-size=16384', '-Wl,-z,noexecstack']
EOF
    PKG_CONFIG_LIBDIR="$PREFIX/lib/pkgconfig" \
      meson setup "$BDIR/fontconfig" "$FONTCONFIG_SRC" \
        --cross-file "$CROSS_FILE" \
        --prefix="$PREFIX" \
        --buildtype=release \
        --default-library=static \
        -Ddoc=disabled -Dtests=disabled -Dtools=disabled -Dcache-build=disabled -Dnls=disabled \
        -Ddefault-fonts-dirs='["/system/fonts"]'
    "$NINJA_BIN" -C "$BDIR/fontconfig" -j "$JOBS"
    "$NINJA_BIN" -C "$BDIR/fontconfig" install
  fi

  # 6. graphite2 (static)
  if [ ! -f "$PREFIX/lib/libgraphite2.a" ]; then
    echo "=== [$abi] 6/7 graphite2 ==="
    "$CMAKE_BIN" -S "$GRAPHITE2_SRC" -B "$BDIR/graphite2" "${CMAKE_COMMON[@]}" \
      -DCMAKE_POLICY_VERSION_MINIMUM=3.5 \
      -DGRAPHITE2_NFILEFACE=OFF -DGRAPHITE2_NTRACING=ON -DGRAPHITE2_COMPARE_RENDERER=OFF
    "$CMAKE_BIN" --build "$BDIR/graphite2" -j "$JOBS"
    "$CMAKE_BIN" --install "$BDIR/graphite2"
    cat > "$PREFIX/lib/pkgconfig/graphite2.pc" <<EOF
prefix=$PREFIX
libdir=\${prefix}/lib
includedir=\${prefix}/include
Name: graphite2
Description: Font rendering engine for Graphite
Version: $GRAPHITE2_VER
Libs: -L\${libdir} -lgraphite2
Cflags: -I\${includedir} -DGRAPHITE2_STATIC
EOF
  fi

  # 7. icu4c (static, with static icudata)
  if [ ! -f "$PREFIX/lib/libicuuc.a" ]; then
    echo "=== [$abi] 7/7 icu4c ==="
    mkdir -p "$BDIR/icu"
    (
      cd "$BDIR/icu"
      CC="$CC" CXX="$CXX" AR="$AR" RANLIB="$RANLIB" NM="$NM" STRIP="$STRIP" \
      CFLAGS="$COMMON_CFLAGS -DU_USING_ICU_NAMESPACE=0" \
      CXXFLAGS="$COMMON_CXXFLAGS -DU_USING_ICU_NAMESPACE=0" \
      LDFLAGS="$COMMON_LDFLAGS -static-libstdc++" \
      "$ICU_SRC/source/configure" \
        --host="$host_triplet" \
        --with-cross-build="$ICU_HOST_BUILD" \
        --prefix="$PREFIX" \
        --enable-static --disable-shared \
        --with-data-packaging=static \
        --disable-samples --disable-tests --disable-extras --disable-icuio --disable-layoutex
      make -j "$JOBS"
      make install
    )
  fi

  # Normalize .pc files so Android doesn't attempt to link nonexistent libpthread/librt/libstdc++
  for pc in "$PREFIX/lib/pkgconfig/"*.pc; do
    [ -f "$pc" ] || continue
    python3 - "$pc" <<'PY'
import re, sys
p = sys.argv[1]
txt = open(p).read()
txt = re.sub(r'(?<!\w)-l(?:pthread|rt|stdc\+\+)(?!\w)', '', txt)
open(p, 'w').write(txt)
PY
  done
  # Ensure icu-uc.pc explicitly pulls static icudata after icuuc for single-pass linking
  if [ -f "$PREFIX/lib/pkgconfig/icu-uc.pc" ] && ! grep -q "licudata" "$PREFIX/lib/pkgconfig/icu-uc.pc"; then
    python3 - "$PREFIX/lib/pkgconfig/icu-uc.pc" <<'PY'
import sys
p = sys.argv[1]
txt = open(p).read()
txt = txt.replace('-licuuc', '-licuuc -licudata')
open(p, 'w').write(txt)
PY
  fi

  # Build Tectonic via cargo-ndk (dynamic Bionic libc/libm/libdl only; all non-system deps + c++_static static)
  echo "=== [$abi] Building tectonic binary ==="
  local CPP_STATIC_DIR="$SYSROOT/usr/lib/$rust_target"
  [ "$abi" = "armeabi-v7a" ] && CPP_STATIC_DIR="$SYSROOT/usr/lib/arm-linux-androideabi"

  (
    cd "$TECTONIC_SRC"
    export TECTONIC_DEP_BACKEND="pkg-config"
    export TECTONIC_PKGCONFIG_FORCE_SEMI_STATIC="1"
    export PKG_CONFIG_LIBDIR="$PREFIX/lib/pkgconfig"
    export PKG_CONFIG_ALLOW_CROSS="1"
    export PATH="$NINJA_BIN_DIR:$PATH"
    export CFLAGS="${COMMON_CFLAGS} -I$PREFIX/include -DGRAPHITE2_STATIC"
    export CXXFLAGS="${COMMON_CXXFLAGS} -I$PREFIX/include -DGRAPHITE2_STATIC"
    export RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384 -C link-arg=-Wl,-z,noexecstack -C link-arg=-Wl,--gc-sections -C link-arg=${CPP_STATIC_DIR}/libc++_static.a -C link-arg=${CPP_STATIC_DIR}/libc++abi.a -L native=$PREFIX/lib"
    # Use static C++ runtime for cc-rs crates too
    export CXXSTDLIB="c++_static"
    CARGO_EXTRA_ARGS=()
    if [ "${OFFLINE:-0}" = "1" ]; then
      CARGO_EXTRA_ARGS+=(--offline)
      export CARGO_NET_OFFLINE=true
    fi
    cargo ndk -t "$abi" --platform "$API_LEVEL" build --release --locked ${CARGO_EXTRA_ARGS[@]+"${CARGO_EXTRA_ARGS[@]}"} \
      --features native-tls-vendored \
      --bin tectonic
  )

  cp "$TECTONIC_SRC/target/$rust_target/release/tectonic" "$OUT_DIR/$abi/libtectonic.so"
  "$STRIP" --strip-unneeded "$OUT_DIR/$abi/libtectonic.so" || true
  chmod 0755 "$OUT_DIR/$abi/libtectonic.so"
  echo "=== [$abi] Done -> $OUT_DIR/$abi/libtectonic.so ==="
  ls -lh "$OUT_DIR/$abi/libtectonic.so"
}

NINJA_BIN_DIR="$(dirname "$NINJA_BIN")"
for abi in $ABIS; do
  build_abi "$abi"
done

echo "All requested ABIs built into $OUT_DIR."
echo "Build :plugins:latex with -Pprism.latexNativeDir=$OUT_DIR"
