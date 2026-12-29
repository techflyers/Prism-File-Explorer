#!/usr/bin/env bash
set -euo pipefail

# Cross-compiles LibreOffice core (MPL-2.0, stripped headless LibreOfficeKit build)
# for Android and stages the native runtime + assets + optional backup snapshots.
#
# Output layout:
#   <out_dir>/<abi>/liblo-native-code.so        (stripped, 16 KB aligned, static libc++ & deps)
#   <out_dir>/assets/program/                    (runtime rc/config/types/services files)
#   <out_dir>/assets/share/                      (stripped shared data; no gallery/templates/images)
#   <out_dir>/meta/<abi>/                        (autogen.input, patch, native-code.cxx, ELF report)
#   <out_dir>/SHA256SUMS.txt
#
# Usage:
#   plugins/office/build-native.sh [options] [out_dir]
#   ABIS="arm64-v8a" plugins/office/build-native.sh /path/to/office-jniLibs
#   (defaults to ABIS="arm64-v8a"; CI/all ABIs: "arm64-v8a armeabi-v7a x86_64")
#
# Options:
#   --configure-only   Clone/patch source, write autogen.input, and run ./autogen.sh only
#   --fetch-only       Run --configure-only plus `make fetch` (warms TARBALL_CACHE_DIR)
#   --print-config     Print resolved configuration and autogen.input flags, then exit
#   -h, --help         Show this help text
#
# Environment variables:
#   ABIS                  Space-separated ABI list (default: arm64-v8a)
#   LIBREOFFICE_TAG       Upstream tag/ref (default: libreoffice-26.8.4.1)
#   LIBREOFFICE_SRC_DIR   Existing LibreOffice core checkout (skips git clone)
#   API_LEVEL             Android API level (default: 26)
#   ANDROID_SDK           Android SDK root (falls back to ANDROID_HOME / ANDROID_SDK_ROOT)
#   ANDROID_NDK           Android NDK dir (default: <ANDROID_SDK>/ndk/28.2.13676358)
#   JDK_HOME              Host JDK path (defaults to JAVA_HOME or Ubuntu OpenJDK 21)
#   WORK_DIR              Build workspace (default: <out_dir>/.lo-work)
#   TARBALL_CACHE_DIR     Persistent external tarball cache (default: <WORK_DIR>/tarballs)
#   CCACHE_DIR            Persistent ccache dir (default: <WORK_DIR>/ccache)
#   CCACHE_MAX_SIZE       ccache max size (default: 10G)
#   BACKUP_DIR            If set, writes SHA-256-verified zstd backup snapshots here
#   BACKUP_MODE           none | config | tarballs | ccache | full (default: config when BACKUP_DIR set)
#   JOBS                  Make parallelism (default: min(nproc, 2) on <=14 GiB RAM hosts)
#   LD_THREADS            LLD threads for final link (default: 1 to bound peak RSS)
#   ALLOW_CPPSHARED=1     Allow libc++_shared.so in DT_NEEDED audit (default: 0)
#   ALLOW_NON_LINUX=1     Bypass Linux host check (default: 0)
#
# Then build :plugins:office with -Pprism.officeNativeDir=<out_dir>.

usage() {
  sed -n '3,44p' "$0" | sed 's/^# \{0,1\}//'
}

MODE="build"
OUT_ARG=""
while [ "$#" -gt 0 ]; do
  case "$1" in
    --configure-only) MODE="configure" ;;
    --fetch-only) MODE="fetch" ;;
    --print-config) MODE="print" ;;
    -h|--help)
      usage
      exit 0
      ;;
    --)
      shift
      break
      ;;
    -*)
      echo "ERROR: unknown option '$1' (use --help)." >&2
      exit 2
      ;;
    *)
      if [ -n "$OUT_ARG" ]; then
        echo "ERROR: unexpected extra positional argument '$1'." >&2
        exit 2
      fi
      OUT_ARG="$1"
      ;;
  esac
  shift
done
if [ "$#" -gt 0 ]; then
  if [ -n "$OUT_ARG" ] || [ "$#" -gt 1 ]; then
    echo "ERROR: expected at most one output directory argument." >&2
    exit 2
  fi
  OUT_ARG="$1"
fi

abspath() {
  python3 - "$1" <<'PY'
import os, sys
print(os.path.abspath(sys.argv[1]))
PY
}

OUT_DIR="$(abspath "${OUT_ARG:-$(pwd)/build/office-jniLibs}")"
LIBREOFFICE_TAG="${LIBREOFFICE_TAG:-libreoffice-26.8.4.1}"
API_LEVEL="${API_LEVEL:-26}"
ABIS="${ABIS-arm64-v8a}"
WORK_DIR="$(abspath "${WORK_DIR:-${OUT_DIR}/.lo-work}")"
TARBALL_CACHE_DIR="$(abspath "${TARBALL_CACHE_DIR:-${WORK_DIR}/tarballs}")"
CCACHE_DIR="$(abspath "${CCACHE_DIR:-${WORK_DIR}/ccache}")"
CCACHE_MAX_SIZE="${CCACHE_MAX_SIZE:-10G}"
BACKUP_DIR="${BACKUP_DIR:-}"
if [ -n "$BACKUP_DIR" ]; then
  BACKUP_DIR="$(abspath "$BACKUP_DIR")"
fi
BACKUP_MODE="${BACKUP_MODE:-$( [ -n "$BACKUP_DIR" ] && echo config || echo none )}"
LD_THREADS="${LD_THREADS:-1}"
ALLOW_CPPSHARED="${ALLOW_CPPSHARED:-0}"
ALLOW_NON_LINUX="${ALLOW_NON_LINUX:-0}"

if [ -n "${ANDROID_SDK:-}" ]; then
  SDK="$ANDROID_SDK"
elif [ -n "${ANDROID_HOME:-}" ]; then
  SDK="$ANDROID_HOME"
elif [ -n "${ANDROID_SDK_ROOT:-}" ]; then
  SDK="$ANDROID_SDK_ROOT"
elif [ -d "/opt/android-sdk" ]; then
  SDK="/opt/android-sdk"
elif [ -d "$HOME/Library/Android/sdk" ]; then
  SDK="$HOME/Library/Android/sdk"
else
  SDK="/opt/android-sdk"
fi
NDK="${ANDROID_NDK:-${ANDROID_NDK_HOME:-${SDK}/ndk/28.2.13676358}}"

if [ -n "${JDK_HOME:-}" ]; then
  RESOLVED_JDK="$JDK_HOME"
elif [ -n "${JAVA_HOME:-}" ]; then
  RESOLVED_JDK="$JAVA_HOME"
elif [ -d "/usr/lib/jvm/java-21-openjdk-amd64" ]; then
  RESOLVED_JDK="/usr/lib/jvm/java-21-openjdk-amd64"
else
  RESOLVED_JDK=""
fi

detect_jobs() {
  if [ -n "${JOBS:-}" ]; then
    echo "$JOBS"
    return
  fi
  local cpus=2
  if command -v nproc >/dev/null 2>&1; then
    cpus="$(nproc)"
  elif command -v sysctl >/dev/null 2>&1; then
    cpus="$(sysctl -n hw.ncpu 2>/dev/null || echo 2)"
  fi
  # LibreOffice C++ TUs can take 1.5-3 GiB RAM each; cap at 2 on <=14 GiB hosts without swap.
  if [ -r /proc/meminfo ]; then
    local mem_kb
    mem_kb="$(awk '/^MemTotal:/ {print $2}' /proc/meminfo)"
    if [ -n "$mem_kb" ] && [ "$mem_kb" -le 14680064 ] && [ "$cpus" -gt 2 ]; then
      cpus=2
    fi
  fi
  echo "$cpus"
}
RESOLVED_JOBS="$(detect_jobs)"

for num_var in API_LEVEL RESOLVED_JOBS LD_THREADS; do
  num_val="${!num_var}"
  if ! [[ "$num_val" =~ ^[1-9][0-9]*$ ]]; then
    echo "ERROR: $num_var must be a positive integer (got '$num_val')." >&2
    exit 2
  fi
done
if [ -z "$(echo "$ABIS" | tr -d '[:space:]')" ]; then
  echo "ERROR: ABIS must specify at least one ABI (e.g. arm64-v8a)." >&2
  exit 2
fi

distro_for_abi() {
  case "$1" in
    arm64-v8a|arm64) echo "LibreOfficeAndroidAarch64" ;;
    armeabi-v7a|arm|armv7) echo "LibreOfficeAndroid" ;;
    x86_64) echo "LibreOfficeAndroidX86_64" ;;
    *)
      echo "ERROR: unsupported ABI '$1' (expected arm64-v8a, armeabi-v7a, x86_64)" >&2
      exit 2
      ;;
  esac
}

normalize_abi() {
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

emit_autogen_input() {
  local abi="$1"
  local distro
  distro="$(distro_for_abi "$abi")"
  cat <<EOF
--with-distro=${distro}
--with-android-sdk=${SDK}
--with-android-ndk=${NDK}
--with-android-api-level=${API_LEVEL}
--with-external-tar=${TARBALL_CACHE_DIR}
--with-vendor=Prism
--with-parallelism=${RESOLVED_JOBS}
--enable-android-lok
--enable-optimized
--enable-release-build
--disable-nss
--disable-skia
--disable-database-connectivity
--disable-mariadb-sdbc
--disable-postgresql-sdbc
--disable-firebird-sdbc
--disable-report-builder
--disable-scripting
--disable-scripting-beanshell
--disable-scripting-javascript
--disable-librelogo
--disable-avmedia
--disable-extensions
--disable-ext-wiki-publisher
--disable-sdremote
--disable-sdremote-bluetooth
--disable-coinmp
--disable-pdfimport
--disable-pdfium
--disable-lotuswordpro
--disable-zxing
--disable-libcmis
--disable-formula-logger
--disable-online-update
--disable-breakpad
--disable-dconf
--disable-cups
--disable-dbus
--disable-odk
--disable-gio
--disable-ldap
--disable-opencl
--without-gssapi
--without-java
--without-webdav
--without-galleries
--without-help
--without-myspell-dicts
EOF
  if [ -n "$RESOLVED_JDK" ]; then
    echo "--with-jdk-home=${RESOLVED_JDK}"
  fi
  if command -v ccache >/dev/null 2>&1; then
    echo "--enable-ccache"
  fi
}

case "$BACKUP_MODE" in
  none|config|tarballs|ccache|full) ;;
  *)
    echo "ERROR: invalid BACKUP_MODE='$BACKUP_MODE' (expected none, config, tarballs, ccache, full)." >&2
    exit 2
    ;;
esac

if [ "$MODE" = "print" ]; then
  echo "LIBREOFFICE_TAG=$LIBREOFFICE_TAG"
  echo "ABIS=$ABIS"
  echo "API_LEVEL=$API_LEVEL"
  echo "ANDROID_SDK=$SDK"
  echo "ANDROID_NDK=$NDK"
  echo "JDK_HOME=${RESOLVED_JDK:-<auto>}"
  echo "OUT_DIR=$OUT_DIR"
  echo "WORK_DIR=$WORK_DIR"
  echo "TARBALL_CACHE_DIR=$TARBALL_CACHE_DIR"
  echo "CCACHE_DIR=$CCACHE_DIR"
  echo "BACKUP_DIR=${BACKUP_DIR:-<disabled>}"
  echo "BACKUP_MODE=$BACKUP_MODE"
  echo "JOBS=$RESOLVED_JOBS"
  echo "LD_THREADS=$LD_THREADS"
  for abi in $ABIS; do
    norm_abi="$(normalize_abi "$abi")"
    echo "--- autogen.input ($norm_abi) ---"
    emit_autogen_input "$norm_abi"
  done
  exit 0
fi

if [ "$(uname -s)" != "Linux" ] && [ "$ALLOW_NON_LINUX" != "1" ]; then
  echo "ERROR: LibreOffice Android cross-compile is supported on Linux x86_64 hosts (set ALLOW_NON_LINUX=1 to override)." >&2
  exit 2
fi

for tool in git make autoconf autoreconf automake libtool pkg-config bison flex gperf nasm xsltproc msgfmt perl python3 patch rsync zip unzip tar xz curl; do
  if ! command -v "$tool" >/dev/null 2>&1; then
    echo "ERROR: missing required tool '$tool'." >&2
    exit 2
  fi
done
if [ ! -f "$NDK/meta/abis.json" ] || [ ! -d "$NDK/toolchains/llvm/prebuilt" ]; then
  echo "ERROR: Android NDK not found at $NDK (set ANDROID_NDK or ANDROID_SDK)." >&2
  exit 2
fi
if [ ! -d "$SDK/platforms" ] || [ ! -d "$SDK/build-tools" ]; then
  echo "ERROR: Android SDK platforms/build-tools missing under $SDK (set ANDROID_SDK)." >&2
  exit 2
fi
if [ -n "$RESOLVED_JDK" ] && [ ! -x "$RESOLVED_JDK/bin/javac" ]; then
  echo "ERROR: JDK_HOME=$RESOLVED_JDK does not contain executable bin/javac." >&2
  exit 2
fi

NDK_READELF="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf"
NDK_STRIP="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip"
NDK_NM="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-nm"
if [ ! -x "$NDK_READELF" ] || [ ! -x "$NDK_STRIP" ] || [ ! -x "$NDK_NM" ]; then
  echo "ERROR: expected llvm-readelf/llvm-strip/llvm-nm under $NDK/toolchains/llvm/prebuilt/linux-x86_64/bin." >&2
  exit 2
fi

if [ -n "${LIBREOFFICE_SRC_DIR:-}" ]; then
  ABI_COUNT="$(echo "$ABIS" | wc -w | tr -d ' ')"
  if [ "$ABI_COUNT" -gt 1 ]; then
    echo "ERROR: LIBREOFFICE_SRC_DIR supports only one ABI per invocation (got: $ABIS)." >&2
    exit 2
  fi
fi

if command -v ccache >/dev/null 2>&1; then
  export CCACHE_DIR
  mkdir -p "$CCACHE_DIR"
  ccache -M "$CCACHE_MAX_SIZE" >/dev/null
  # Guard against silently flipping an existing mtime-keyed cache to content mode.
  existing_cache_objs="$(find "$CCACHE_DIR" -mindepth 2 -type f ! -name 'stats*' 2>/dev/null | head -n 1 || true)"
  cur_check="$(ccache -p 2>/dev/null | awk -F' = ' '/compiler_check =/ {print $2}' | head -n 1 || true)"
  if [ -z "$existing_cache_objs" ] || [ "${PRISM_FORCE_CCACHE_CONTENT:-0}" = "1" ]; then
    # Hash compiler content instead of mtime so caches survive fresh NDK installs across VMs.
    ccache --set-config=compiler_check=content >/dev/null
  elif [ "$cur_check" != "content" ]; then
    echo "WARN: keeping existing ccache compiler_check=${cur_check:-mtime} to avoid invalidating cached entries (set PRISM_FORCE_CCACHE_CONTENT=1 to switch)." >&2
  fi
fi

mkdir -p "$OUT_DIR" "$WORK_DIR" "$TARBALL_CACHE_DIR"

apply_prism_patches() {
  local src_dir="$1"
  python3 - "$src_dir" "$LD_THREADS" <<'PY'
import re
import sys
from pathlib import Path

root = Path(sys.argv[1])
ld_threads = int(sys.argv[2])
if ld_threads < 1:
    raise SystemExit(f"ERROR: LD_THREADS must be >= 1 (got {ld_threads})")

# 1. Remove libxmlsec1-nss.a when building with --disable-nss, and filter out
#    unexpanded globs (e.g. disabled curl/coinmp) because Makefile.shared uses
#    $(ALL_STATIC_LIBS) as Make prerequisites.
static_libs = root / "bin/lo-all-static-libs"
st_txt = static_libs.read_text()
if "libxmlsec1-nss.a" in st_txt:
    st_txt = "\n".join(line for line in st_txt.splitlines() if "libxmlsec1-nss.a" not in line) + "\n"
if "# PRISM: filter existing static libs only" not in st_txt:
    old_echo_re = re.compile(r"^echo \$INSTDIR/\$LIBO_LIB_FOLDER/lib\*\.a \\\n.*$", flags=re.MULTILINE | re.DOTALL)
    m = old_echo_re.search(st_txt)
    if not m:
        raise SystemExit(f"ERROR: expected final echo block not found in {static_libs}")
    raw_list = m.group(0)[len("echo "):].rstrip()
    filtered_block = (
        "# PRISM: filter existing static libs only\n"
        "_prism_out=\n"
        f"for _prism_lib in {raw_list}; do\n"
        '    if [ -f "$_prism_lib" ]; then\n'
        '        _prism_out="$_prism_out $_prism_lib"\n'
        "    fi\n"
        "done\n"
        'echo $_prism_out\n'
    )
    st_txt = st_txt[:m.start()] + filtered_block
static_libs.write_text(st_txt)

# 2. Honor --disable-coinmp on Android (upstream configure.ac sets enable_coinmp=yes
#    unconditionally inside linux-android* after option parsing).
cfg_ac = root / "configure.ac"
cfg_txt = cfg_ac.read_text()
android_coinmp_old = "    enable_coinmp=yes\n    enable_lpsolve=no"
android_coinmp_new = '    test -z "$enable_coinmp" && enable_coinmp=yes\n    enable_lpsolve=no'
if android_coinmp_old in cfg_txt:
    if cfg_txt.count(android_coinmp_old) != 1:
        raise SystemExit(f"ERROR: ambiguous enable_coinmp block in {cfg_ac}")
    cfg_ac.write_text(cfg_txt.replace(android_coinmp_old, android_coinmp_new, 1))
elif android_coinmp_new not in cfg_txt:
    raise SystemExit(f"ERROR: expected Android enable_coinmp block not found in {cfg_ac}")

# 3. Empty NSSLIBS, enforce 16 KB LOAD alignment + bounded lld threads, and avoid copying
#    unused NSS/libc++_shared.so into jniLibs (liblo-native-code.so links -lc++_static -lc++abi).
mk = root / "android/Bootstrap/Makefile.shared"
mk_txt = mk.read_text()

if re.search(r"^NSSLIBS = freebl3", mk_txt, flags=re.MULTILINE):
    mk_txt, n = re.subn(
        r"^NSSLIBS = .*?\n\tssl3 \\\n",
        "NSSLIBS =\n",
        mk_txt,
        count=1,
        flags=re.DOTALL | re.MULTILINE,
    )
    if n != 1:
        raise SystemExit(f"ERROR: failed to patch NSSLIBS in {mk} (n={n})")
elif not re.search(r"^NSSLIBS =$", mk_txt, flags=re.MULTILINE):
    raise SystemExit(f"ERROR: unexpected NSSLIBS block in {mk}")

target_flags = "-Wl,--build-id=sha1 -Wl,--gc-sections"
aligned_flags = f"-nostdlib++ {target_flags} -Wl,-z,max-page-size=16384 -Wl,--threads={ld_threads}"
if "max-page-size=16384" in mk_txt:
    if re.search(r"-Wl,--threads=\d+", mk_txt):
        mk_txt, n = re.subn(
            r"-Wl,--threads=\d+",
            f"-Wl,--threads={ld_threads}",
            mk_txt,
            count=1,
        )
        if n != 1:
            raise SystemExit(f"ERROR: failed to update -Wl,--threads=<n> in {mk}")
    else:
        mk_txt = mk_txt.replace(
            "-Wl,-z,max-page-size=16384",
            f"-Wl,-z,max-page-size=16384 -Wl,--threads={ld_threads}",
            1,
        )
    if "-nostdlib++" not in mk_txt:
        mk_txt = mk_txt.replace(target_flags, f"-nostdlib++ {target_flags}", 1)
else:
    if target_flags not in mk_txt:
        raise SystemExit(f"ERROR: expected linker flags '{target_flags}' not found in {mk}")
    mk_txt = mk_txt.replace(target_flags, aligned_flags, 1)

old_link_so = "link-so: $(SODEST)/liblo-native-code.so $(SODEST)/nss-libraries $(SODEST)/libc++_shared.so"
new_link_so = "link-so: $(SODEST)/liblo-native-code.so $(if $(strip $(NSSLIBS)),$(SODEST)/nss-libraries)"
if old_link_so in mk_txt:
    mk_txt = mk_txt.replace(old_link_so, new_link_so, 1)
elif new_link_so not in mk_txt:
    raise SystemExit(f"ERROR: expected link-so target not found in {mk}")

mk.write_text(mk_txt)
PY
}

verify_so_hygiene() {
  local abi="$1"
  local so_path="$2"
  local report_path="$3"

  {
    echo "=== ELF Audit: $abi ($so_path) ==="
    ls -lh "$so_path"
    echo "--- LOAD segments ---"
    "$NDK_READELF" -lW "$so_path" | awk 'NR<=4 || $1=="LOAD"'
    echo "--- DT_NEEDED ---"
    "$NDK_READELF" -d "$so_path" | grep '(NEEDED)' || true
    echo "--- Required JNI/LOK exports ---"
    "$NDK_NM" -D --defined-only "$so_path" | grep -E ' (Java_org_libreoffice_kit_LibreOfficeKit_(initializeNative|getLibreOfficeKitHandle|putenv|redirectStdio)|libreofficekit_hook)(@@.*)?$' || true
  } > "$report_path"

  python3 - "$NDK_READELF" "$NDK_NM" "$abi" "$so_path" "$ALLOW_CPPSHARED" <<'PY'
import re, subprocess, sys

readelf, nm_bin, abi, so_path, allow_cppshared = sys.argv[1:]
allowed = {
    "libc.so", "libm.so", "libdl.so", "liblog.so", "libandroid.so",
    "libjnigraphics.so", "libEGL.so", "libGLESv2.so", "libGLESv3.so",
    "libOpenSLES.so", "libaaudio.so", "libz.so", "libmediandk.so",
    "libvulkan.so", "libcamera2ndk.so", "libOpenMAXAL.so",
    "libnativewindow.so", "libsync.so", "libbinder_ndk.so",
}
if allow_cppshared == "1":
    allowed.add("libc++_shared.so")

if abi in ("arm64-v8a", "x86_64"):
    ph = subprocess.check_output([readelf, "-lW", so_path], text=True)
    bad = []
    for line in ph.splitlines():
        parts = line.split()
        if parts and parts[0] == "LOAD":
            align = int(parts[-1], 16)
            if align < 0x4000:
                bad.append(hex(align))
    if bad:
        raise SystemExit(f"ERROR: {so_path} has LOAD alignment < 0x4000: {' '.join(bad)}")

dyn = subprocess.check_output([readelf, "-d", so_path], text=True)
unexpected = []
for line in dyn.splitlines():
    m = re.search(r"\(NEEDED\).*\[([^\]]+)\]", line)
    if m and m.group(1) not in allowed:
        unexpected.append(m.group(1))
if unexpected:
    raise SystemExit(f"ERROR: {so_path} has disallowed DT_NEEDED entries: {', '.join(unexpected)}")

required_syms = {
    "Java_org_libreoffice_kit_LibreOfficeKit_initializeNative",
    "Java_org_libreoffice_kit_LibreOfficeKit_getLibreOfficeKitHandle",
    "Java_org_libreoffice_kit_LibreOfficeKit_putenv",
    "Java_org_libreoffice_kit_LibreOfficeKit_redirectStdio",
    "libreofficekit_hook",
}
nm_out = subprocess.check_output([nm_bin, "-D", "--defined-only", so_path], text=True)
defined = {line.split()[-1].split("@", 1)[0] for line in nm_out.splitlines() if len(line.split()) >= 3}
missing = sorted(required_syms - defined)
if missing:
    raise SystemExit(f"ERROR: {so_path} missing required JNI/LOK symbols: {', '.join(missing)}")
print(f"ELF hygiene OK for {abi}: 16KB aligned, clean DT_NEEDED, and required LOK JNI symbols exported.")
PY
}

stage_android_assets() {
  local src_dir="$1"
  local out_dir="$2"
  local instdir="$src_dir/instdir"
  local assets="$out_dir/assets"

  if [ ! -d "$instdir/program" ] || [ ! -d "$instdir/share" ]; then
    echo "ERROR: expected instdir/program and instdir/share under $instdir" >&2
    exit 1
  fi

  local ver_major ver_minor git_commit
  ver_major="$(sed -n 's/^export LIBO_VERSION_MAJOR=\(.*\)$/\1/p' "$src_dir/config_host.mk" | head -n 1)"
  ver_minor="$(sed -n 's/^export LIBO_VERSION_MINOR=\(.*\)$/\1/p' "$src_dir/config_host.mk" | head -n 1)"
  ver_major="${ver_major:-26}"
  ver_minor="${ver_minor:-8}"
  git_commit="$(git -C "$src_dir" rev-parse HEAD 2>/dev/null || echo unknown)"

  rm -rf "$assets"
  mkdir -p \
    "$assets/unpack/program" \
    "$assets/unpack/user/fonts" \
    "$assets/unpack/etc/fonts" \
    "$assets/program/services" \
    "$assets/program/resource" \
    "$assets/share/config/soffice.cfg" \
    "$assets/share/registry/res"

  # 1. Assets unpacked at runtime into $APP_DATA_DIR (mirrors android/source/build.gradle.kts)
  for rdb in offapi.rdb oovbaapi.rdb; do
    if [ -f "$instdir/program/types/$rdb" ]; then
      cp -f "$instdir/program/types/$rdb" "$assets/unpack/program/$rdb"
    fi
  done
  if [ -f "$instdir/program/types.rdb" ]; then
    cp -f "$instdir/program/types.rdb" "$assets/unpack/program/udkapi.rdb"
  fi
  if [ -d "$instdir/share/fonts/truetype" ]; then
    find "$instdir/share/fonts/truetype" -maxdepth 1 -type f \
      \( -name 'Liberation*.ttf' -o -name 'Caladea-*.ttf' -o -name 'Carlito-*.ttf' -o -name 'Gen*.ttf' -o -name 'opens___.ttf' \) \
      -exec cp -f {} "$assets/unpack/user/fonts/" \;
  fi
  if [ -f "$src_dir/android/source/fonts.conf" ]; then
    cp -f "$src_dir/android/source/fonts.conf" "$assets/unpack/etc/fonts/fonts.conf"
  fi

  cat > "$assets/unpack/program/sofficerc" <<'EOF'
[Bootstrap]
Logo=1
NativeProgress=1
URE_BOOTSTRAP=file:///assets/program/fundamentalrc
HOME=$APP_DATA_DIR/cache
OSL_SOCKET_PATH=$APP_DATA_DIR/cache
EOF

  # 2. Direct /assets runtime files + Android rc configs
  [ -f "$instdir/program/services.rdb" ] && cp -f "$instdir/program/services.rdb" "$assets/program/services.rdb"
  [ -f "$instdir/program/services/services.rdb" ] && cp -f "$instdir/program/services/services.rdb" "$assets/program/services/services.rdb"
  if [ -d "$instdir/program/resource" ]; then
    find "$instdir/program/resource" -maxdepth 1 -type f -name '*en-US.res' -exec cp -f {} "$assets/program/resource/" \;
  fi

  cat > "$assets/program/fundamentalrc" <<'EOF'
[Bootstrap]
LO_LIB_DIR=file://$APP_DATA_DIR/lib/
BRAND_BASE_DIR=file:///assets
BRAND_SHARE_SUBDIR=share
CONFIGURATION_LAYERS=xcsxcu:${BRAND_BASE_DIR}/share/registry res:${BRAND_BASE_DIR}/share/registry
URE_BIN_DIR=file:///assets/ure/bin/dir/nothing-here/we-can/exec-anyway
UNO_SHARED_PACKAGES_CACHE=file://$APP_DATA_DIR/cache/uno_packages/shared
UNO_USER_PACKAGES_CACHE=file://$APP_DATA_DIR/cache/uno_packages/user
BUNDLED_EXTENSIONS=file://$APP_DATA_DIR/cache/uno_packages/bundled
BUNDLED_EXTENSIONS_USER=file://$APP_DATA_DIR/cache/uno_packages/bundled_user
SHARED_EXTENSIONS_USER=file://$APP_DATA_DIR/cache/uno_packages/shared_user
TMP_EXTENSIONS=file://$APP_DATA_DIR/cache/uno_packages/tmp
EOF

  cat > "$assets/program/bootstraprc" <<EOF
[Bootstrap]
InstallMode=<installmode>
ProductKey=LibreOffice ${ver_major}.${ver_minor}
UserInstallation=file://\$APP_DATA_DIR
EOF

  cat > "$assets/program/unorc" <<'EOF'
[Bootstrap]
URE_INTERNAL_LIB_DIR=file://$APP_DATA_DIR/lib/
UNO_TYPES=file://$APP_DATA_DIR/program/udkapi.rdb file://$APP_DATA_DIR/program/offapi.rdb file://$APP_DATA_DIR/program/oovbaapi.rdb
UNO_SERVICES=file:///assets/program/services.rdb file:///assets/program/services/services.rdb
EOF

  cat > "$assets/program/versionrc" <<EOF
[Version]
AllLanguages=en-US
buildid=${git_commit}
ReferenceOOoMajorMinor=4.1
EOF

  # 3. Registry/filter data (stripped via mobile-config.py) + minimal config + breakiterator data
  [ -d "$instdir/share/filter" ] && cp -a "$instdir/share/filter" "$assets/share/filter"
  if [ -d "$instdir/share/registry" ]; then
    rsync -a \
      --exclude='main.xcd' \
      --exclude='res/registry_en-US.xcd' \
      "$instdir/share/registry/" "$assets/share/registry/"
  fi
  if [ -f "$src_dir/android/mobile-config.py" ]; then
    if [ -f "$instdir/share/registry/main.xcd" ]; then
      python3 "$src_dir/android/mobile-config.py" \
        "$instdir/share/registry/main.xcd" \
        "$assets/share/registry/main.xcd"
    fi
    if [ -f "$instdir/share/registry/res/registry_en-US.xcd" ]; then
      python3 "$src_dir/android/mobile-config.py" \
        "$instdir/share/registry/res/registry_en-US.xcd" \
        "$assets/share/registry/res/registry_en-US.xcd"
    fi
  else
    [ -f "$instdir/share/registry/main.xcd" ] && cp -f "$instdir/share/registry/main.xcd" "$assets/share/registry/main.xcd"
    [ -f "$instdir/share/registry/res/registry_en-US.xcd" ] && cp -f "$instdir/share/registry/res/registry_en-US.xcd" "$assets/share/registry/res/registry_en-US.xcd"
  fi

  : > "$assets/share/config/soffice.cfg/empty"
  if [ -d "$instdir/share/config" ]; then
    (
      cd "$instdir/share/config"
      find . -type f \( \
        -name 'images_colibre.zip' \
        -o -path '*/simpress/*.xml' \
        -o -path './soffice.cfg/sfx/ui/*.ui' \
        -o -path './soffice.cfg/svt/ui/*.ui' \
        -o -path './soffice.cfg/modules/scalc/ui/*.ui' \
        -o -path './soffice.cfg/modules/swriter/ui/*.ui' \
        -o -path './soffice.cfg/modules/simpress/ui/*.ui' \
        -o -name 'annotation.ui' \
        -o -name 'hfmenubutton.ui' \
        -o -name 'infobar.ui' \
        -o -name 'inforeadonlydialog.ui' \
        -o -name 'inputbar.ui' \
        -o -name 'pbmenubutton.ui' \
        -o -name 'posbox.ui' \
        -o -name 'scrollbars.ui' \
        -o -name 'tabbuttons.ui' \
        -o -name 'tabbuttonsmirrored.ui' \
        -o -name 'tabviewbar.ui' \
      \) -print0 | while IFS= read -r -d '' rel; do
        mkdir -p "$assets/share/config/$(dirname "$rel")"
        cp -f "$rel" "$assets/share/config/$rel"
      done
    )
  fi
  if [ -d "$src_dir/workdir/CustomTarget/i18npool/breakiterator" ]; then
    find "$src_dir/workdir/CustomTarget/i18npool/breakiterator" -maxdepth 1 -type f -name '*.data' \
      -exec cp -f {} "$assets/share/" \;
  fi

  for req in \
    "$assets/program/fundamentalrc" \
    "$assets/program/unorc" \
    "$assets/program/services.rdb" \
    "$assets/unpack/program/sofficerc" \
    "$assets/unpack/program/udkapi.rdb" \
    "$assets/unpack/program/offapi.rdb" \
    "$assets/share/registry/main.xcd" \
    "$assets/share/config/images_colibre.zip" \
    "$assets/share/config/soffice.cfg/sfx/ui/infobar.ui" \
    "$assets/share/config/soffice.cfg/modules/scalc/ui/posbox.ui" \
    "$assets/share/config/soffice.cfg/modules/scalc/ui/inputbar.ui"; do
    if [ ! -s "$req" ]; then
      echo "ERROR: required Android runtime asset missing or empty: $req" >&2
      exit 1
    fi
  done
}

write_backup_snapshot() {
  local abi="$1"
  local src_dir="$2"
  local label="$3"
  local include_artifacts="${4:-0}"
  if [ -z "$BACKUP_DIR" ] || [ "$BACKUP_MODE" = "none" ]; then
    return
  fi
  local bdir
  bdir="$(abspath "$BACKUP_DIR")"
  local ts
  ts="$(date -u +%Y%m%dT%H%M%SZ)"
  local snap="${bdir}/${abi}-${label}-${ts}"
  mkdir -p "$snap"

  if command -v zstd >/dev/null 2>&1; then
    COMP_EXT="tar.zst"
    COMP_FLAG=(--use-compress-program="zstd -T0 -3")
  else
    COMP_EXT="tar.gz"
    COMP_FLAG=(-z)
  fi

  # Tier 1: config + patches + logs + git/NDK manifest (always included when BACKUP_MODE != none)
  {
    echo "timestamp=$ts"
    echo "abi=$abi"
    echo "label=$label"
    echo "libreoffice_tag=$LIBREOFFICE_TAG"
    echo "libreoffice_commit=$(git -C "$src_dir" rev-parse HEAD 2>/dev/null || echo unknown)"
    echo "api_level=$API_LEVEL"
    echo "ndk_path=$NDK"
    [ -f "$NDK/source.properties" ] && cat "$NDK/source.properties"
  } > "$snap/BUILD_META.txt"
  cp -f "$src_dir/autogen.input" "$snap/" 2>/dev/null || true
  cp -f "$src_dir/config_host.mk" "$snap/" 2>/dev/null || true
  cp -f "$src_dir/config_build.mk" "$snap/" 2>/dev/null || true
  cp -f "$src_dir/config.log" "$snap/" 2>/dev/null || true
  git -C "$src_dir" diff > "$snap/prism-lo-android.patch" 2>/dev/null || true
  if [ "$include_artifacts" = "1" ] && [ -d "$OUT_DIR/$abi" ]; then
    local tar_items=("$abi")
    [ -d "$OUT_DIR/assets" ] && tar_items+=("assets")
    [ -d "$OUT_DIR/meta/$abi" ] && tar_items+=("meta/$abi")
    tar "${COMP_FLAG[@]}" -cf "$snap/artifacts-${abi}.${COMP_EXT}" -C "$OUT_DIR" "${tar_items[@]}"
  fi

  # Tier 2: external tarball cache manifest (excluding mutable fetch.log and *.tmp)
  if [ -d "$TARBALL_CACHE_DIR" ]; then
    (cd "$TARBALL_CACHE_DIR" && find . -type f ! -name fetch.log ! -name '*.tmp' | LC_ALL=C sort | xargs -r sha256sum) > "$snap/tarballs.sha256"
    if [ "$BACKUP_MODE" = "tarballs" ] || [ "$BACKUP_MODE" = "full" ]; then
      tar --exclude='./fetch.log' --exclude='*.tmp' -cf "$snap/tarballs.tar" -C "$TARBALL_CACHE_DIR" .
    fi
  fi

  # Tier 3: ccache snapshot (when BACKUP_MODE in ccache|full; plain tar avoids wasting CPU re-compressing zstd entries)
  if [ -d "$CCACHE_DIR" ] && { [ "$BACKUP_MODE" = "ccache" ] || [ "$BACKUP_MODE" = "full" ]; }; then
    CCACHE_DIR="$CCACHE_DIR" ccache -p > "$snap/ccache-config.txt" 2>&1 || true
    tar --exclude='./tmp' --exclude='./tmp/*' --exclude='./lock' --exclude='./lock/*' -cf "$snap/ccache.tar" -C "$CCACHE_DIR" .
  fi

  (cd "$snap" && find -L . -maxdepth 1 -type f ! -name SHA256SUMS.txt | LC_ALL=C sort | xargs -r sha256sum > SHA256SUMS.txt)
  (cd "$snap" && sha256sum -c SHA256SUMS.txt >/dev/null)
  echo "Backup snapshot written and verified -> $snap"
}

sha256_tree() {
  local excludes=(-type f ! -name SHA256SUMS.txt)
  local p rel
  for p in "$WORK_DIR" "$TARBALL_CACHE_DIR" "$CCACHE_DIR" "$BACKUP_DIR"; do
    [ -z "$p" ] && continue
    case "$p" in
      "$OUT_DIR"/*)
        rel="${p#"$OUT_DIR"/}"
        excludes+=(! -path "./${rel}" ! -path "./${rel}/*")
        ;;
    esac
  done
  (cd "$OUT_DIR" && find . "${excludes[@]}" | LC_ALL=C sort | xargs -r sha256sum > SHA256SUMS.txt)
}

for raw_abi in $ABIS; do
  norm_abi="$(normalize_abi "$raw_abi")"
  if [ -n "${LIBREOFFICE_SRC_DIR:-}" ]; then
    SRC_DIR="$(abspath "$LIBREOFFICE_SRC_DIR")"
    if [ ! -x "$SRC_DIR/autogen.sh" ]; then
      echo "ERROR: LIBREOFFICE_SRC_DIR=$SRC_DIR does not contain executable autogen.sh" >&2
      exit 2
    fi
  else
    SRC_DIR="$WORK_DIR/src-${norm_abi}"
    if [ ! -d "$SRC_DIR/.git" ]; then
      echo "=== Cloning LibreOffice core ($LIBREOFFICE_TAG) into $SRC_DIR ==="
      git clone --depth 1 --branch "$LIBREOFFICE_TAG" https://github.com/LibreOffice/core.git "$SRC_DIR"
    fi
  fi

  apply_prism_patches "$SRC_DIR"
  emit_autogen_input "$norm_abi" > "$SRC_DIR/autogen.input"

  echo "=== [$norm_abi] Running ./autogen.sh ==="
  (cd "$SRC_DIR" && ./autogen.sh)
  write_backup_snapshot "$norm_abi" "$SRC_DIR" "configured"

  if [ "$MODE" = "configure" ]; then
    echo "[$norm_abi] Configure complete (--configure-only)."
    continue
  fi

  echo "=== [$norm_abi] Running make fetch (host + cross-toolset build side) ==="
  (cd "$SRC_DIR" && make fetch && make gb_Side=build fetch)
  write_backup_snapshot "$norm_abi" "$SRC_DIR" "fetched"

  if [ "$MODE" = "fetch" ]; then
    echo "[$norm_abi] Fetch complete (--fetch-only)."
    continue
  fi

  echo "=== [$norm_abi] Running make build (JOBS=$RESOLVED_JOBS, LD_THREADS=$LD_THREADS) ==="
  (cd "$SRC_DIR" && make build)

  BUILT_SO="$SRC_DIR/android/obj/local/${norm_abi}/liblo-native-code.so"
  if [ ! -f "$BUILT_SO" ]; then
    BUILT_SO="$SRC_DIR/android/jniLibs/${norm_abi}/liblo-native-code.so"
  fi
  if [ ! -f "$BUILT_SO" ]; then
    echo "ERROR: liblo-native-code.so not found after make build for $norm_abi" >&2
    exit 1
  fi

  ABI_OUT="$OUT_DIR/$norm_abi"
  META_OUT="$OUT_DIR/meta/$norm_abi"
  mkdir -p "$ABI_OUT" "$META_OUT"
  "$NDK_STRIP" --strip-unneeded -o "$ABI_OUT/liblo-native-code.so" "$BUILT_SO"
  verify_so_hygiene "$norm_abi" "$ABI_OUT/liblo-native-code.so" "$META_OUT/elf-audit.txt"

  cp -f "$SRC_DIR/autogen.input" "$META_OUT/"
  cp -f "$SRC_DIR/android/source/native-code.cxx" "$META_OUT/" 2>/dev/null || true
  cp -f "$SRC_DIR/android/source/liboSettings.gradle.kts" "$META_OUT/" 2>/dev/null || true
  git -C "$SRC_DIR" diff > "$META_OUT/prism-lo-android.patch" 2>/dev/null || true
  if [ -d "$SRC_DIR/android/Bootstrap/src/org/libreoffice" ]; then
    rm -rf "$OUT_DIR/meta/java/org/libreoffice"
    mkdir -p "$OUT_DIR/meta/java/org"
    cp -a "$SRC_DIR/android/Bootstrap/src/org/libreoffice" "$OUT_DIR/meta/java/org/"
  fi

  stage_android_assets "$SRC_DIR" "$OUT_DIR"

  sha256_tree
  write_backup_snapshot "$norm_abi" "$SRC_DIR" "built" 1
  echo "=== [$norm_abi] Staged -> $ABI_OUT/liblo-native-code.so ==="
  ls -lh "$ABI_OUT/liblo-native-code.so"
done

if [ "$MODE" = "build" ]; then
  echo "Done. Build :plugins:office with -Pprism.officeNativeDir=$OUT_DIR"
fi
