#!/usr/bin/env bash
set -euo pipefail

# Reproduces app/libs/mupdf-fitz-slim.aar from ArtifexSoftware/mupdf-android-fitz 1.28.5
# with PDF + image codecs enabled, Noto/CJK/SIL fonts and non-PDF engines stripped,
# and 16 KB ELF page alignment enabled for Android 15+/16.

MUPDF_TAG="${MUPDF_TAG:-1.28.5}"
if [ -n "${ANDROID_HOME:-}" ]; then
  ANDROID_SDK="$ANDROID_HOME"
elif [ -n "${ANDROID_SDK_ROOT:-}" ]; then
  ANDROID_SDK="$ANDROID_SDK_ROOT"
elif [ -d "$HOME/Library/Android/sdk" ]; then
  ANDROID_SDK="$HOME/Library/Android/sdk"
else
  ANDROID_SDK="/opt/android-sdk"
fi
NDK_DIR="${NDK_DIR:-${ANDROID_NDK_HOME:-${ANDROID_SDK}/ndk/28.2.13676358}}"
ANDROID_JAR="${ANDROID_JAR:-}"
if [ -z "$ANDROID_JAR" ]; then
  for candidate in \
    "${ANDROID_SDK}/platforms/android-36/android.jar" \
    "${ANDROID_SDK}/platforms/android-37.1/android.jar" \
    "${ANDROID_SDK}/platforms/android-37/android.jar"; do
    if [ -f "$candidate" ]; then
      ANDROID_JAR="$candidate"
      break
    fi
  done
fi
if [ -z "$ANDROID_JAR" ] || [ ! -f "$ANDROID_JAR" ]; then
  echo "ERROR: android.jar not found under ${ANDROID_SDK}/platforms (set ANDROID_JAR)." >&2
  exit 2
fi
if [ ! -x "${NDK_DIR}/ndk-build" ]; then
  echo "ERROR: ndk-build not found at ${NDK_DIR}/ndk-build (set NDK_DIR or ANDROID_HOME)." >&2
  exit 2
fi

JOBS="${JOBS:-$(nproc 2>/dev/null || sysctl -n hw.ncpu 2>/dev/null || echo 4)}"
ABIS="${ABIS:-arm64-v8a armeabi-v7a x86_64}"
REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

abspath() {
  python3 - "$1" <<'PY'
import os, sys
print(os.path.abspath(sys.argv[1]))
PY
}

WORK_DIR="$(abspath "${WORK_DIR:-/tmp/mupdf-build}")"
NDK_OUT="$(abspath "${NDK_OUT:-/tmp/mupdf-ndk-out}")"
AAR_STAGE="$(abspath "${AAR_STAGE:-/tmp/mupdf-aar}")"
OUT_AAR="$(abspath "${OUT_AAR:-${REPO_ROOT}/app/libs/mupdf-fitz-slim.aar}")"

cleanup() {
  if [ "${KEEP_WORK:-0}" != "1" ]; then
    rm -rf "$WORK_DIR" "$NDK_OUT" "$AAR_STAGE"
  fi
}
trap cleanup EXIT

rm -rf "$NDK_OUT" "$AAR_STAGE"
if [ -n "${MUPDF_SRC_DIR:-}" ]; then
  MUPDF_SRC_DIR="$(abspath "$MUPDF_SRC_DIR")"
  # Copy externally provided srclib so patching never dirties the caller's checkout.
  rm -rf "$WORK_DIR"
  mkdir -p "$WORK_DIR"
  cp -R "${MUPDF_SRC_DIR}/." "$WORK_DIR/"
  if [ ! -f "$WORK_DIR/libmupdf/Makefile" ]; then
    echo "ERROR: MUPDF_SRC_DIR=$MUPDF_SRC_DIR does not contain libmupdf/Makefile" >&2
    exit 2
  fi
else
  rm -rf "$WORK_DIR"
  git clone --depth 1 --branch "$MUPDF_TAG" --recurse-submodules --shallow-submodules \
    https://github.com/ArtifexSoftware/mupdf-android-fitz.git "$WORK_DIR"
fi

make -C "$WORK_DIR/libmupdf" -j"$JOBS" generate

python3 - "$WORK_DIR" <<'PY'
import re
import sys
from pathlib import Path

root = Path(sys.argv[1])

story_path = root / "libmupdf/platform/java/jni/story.c"
story_text = story_path.read_text()
story_path.write_text("""/* slim-patch-story */
#if FZ_ENABLE_HTML_ENGINE
""" + story_text + """
#else
JNIEXPORT void JNICALL FUN(Story_finalize)(JNIEnv *env, jobject self) { (void)env; (void)self; }
JNIEXPORT jlong JNICALL FUN(Story_newStory)(JNIEnv *env, jclass cls, jbyteArray content, jbyteArray css, float em, jobject jarch) {
    (void)cls; (void)content; (void)css; (void)em; (void)jarch;
    jni_throw_arg(env, "Story disabled in PDF-only build");
    return 0;
}
JNIEXPORT jint JNICALL FUN(Story_place)(JNIEnv *env, jobject self, jobject jrect, jobject jfilled, jint flags) {
    (void)env; (void)self; (void)jrect; (void)jfilled; (void)flags;
    return 0;
}
JNIEXPORT void JNICALL FUN(Story_draw)(JNIEnv *env, jobject self, jobject jdev, jobject jctm) {
    (void)env; (void)self; (void)jdev; (void)jctm;
}
JNIEXPORT jobject JNICALL FUN(Story_document)(JNIEnv *env, jobject self) {
    (void)env; (void)self;
    return NULL;
}
#endif
""")

dom_path = root / "libmupdf/platform/java/jni/dom.c"
dom_text = dom_path.read_text()
sigs = re.findall(r"(JNIEXPORT\s+\S+\s+JNICALL\s*\n\s*FUN\([^)]+\)\([^)]*\))", dom_text)
stubs = []
for sig in sigs:
    ret = sig.split()[1]
    body = "{}" if ret == "void" else ("{ return 0; }" if ret == "jlong" else "{ return NULL; }")
    stubs.append(sig.replace("\n", " ") + " " + body)
dom_path.write_text("/* slim-patch-dom */\n#if FZ_ENABLE_HTML_ENGINE\n" + dom_text + "\n#else\n" + "\n".join(stubs) + "\n#endif\n")

mk_path = root / "libmupdf/platform/java/Android.mk"
mk_text = mk_path.read_text()
for line in [
    "LOCAL_SRC_FILES += $(wildcard $(MUPDF_PATH)/source/xps/*.c)",
    "LOCAL_SRC_FILES += $(wildcard $(MUPDF_PATH)/source/svg/*.c)",
    "LOCAL_SRC_FILES += $(wildcard $(MUPDF_PATH)/source/html/*.c)",
    "LOCAL_SRC_FILES += $(wildcard $(MUPDF_PATH)/generated/resources/hyphen/*.c)",
    "LOCAL_STATIC_LIBRARIES += mupdf_thirdparty_gumbo",
    "LOCAL_STATIC_LIBRARIES += mupdf_thirdparty_harfbuzz",
    "LOCAL_STATIC_LIBRARIES += mupdf_thirdparty_mujs",
    "LOCAL_STATIC_LIBRARIES += mupdf_thirdparty_brotli",
    "LOCAL_STATIC_LIBRARIES += mupdf_thirdparty_cmarkgfm",
    "LOCAL_STATIC_LIBRARIES += mupdf_thirdparty_extract",
]:
    mk_text = mk_text.replace(line, f"# stripped: {line}")
mk_text = mk_text.replace(
    "LOCAL_SRC_FILES += $(wildcard $(MUPDF_PATH)/source/cbz/*.c)",
    "LOCAL_SRC_FILES += $(MUPDF_PATH)/source/cbz/muimg.c",
)
mk_path.write_text(mk_text)
PY

mkdir -p "$NDK_OUT"
"${NDK_DIR}/ndk-build" -j"$JOBS" \
  NDK_PROJECT_PATH="$NDK_OUT" \
  NDK_APPLICATION_MK="${WORK_DIR}/libmupdf/platform/java/Application.mk" \
  APP_BUILD_SCRIPT="${WORK_DIR}/libmupdf/platform/java/Android.mk" \
  APP_PLATFORM=android-24 \
  APP_OPTIM=release \
  APP_ABI="$ABIS" \
  APP_SUPPORT_FLEXIBLE_PAGE_SIZES=true \
  MUPDF_EXTRA_CFLAGS="-Os -DTOFU -DTOFU_NOTO -DTOFU_CJK -DTOFU_SIL -DFZ_ENABLE_SPOT_RENDERING=0 -DFZ_ENABLE_XPS=0 -DFZ_ENABLE_SVG=0 -DFZ_ENABLE_CBZ=0 -DFZ_ENABLE_HTML=0 -DFZ_ENABLE_FB2=0 -DFZ_ENABLE_MOBI=0 -DFZ_ENABLE_EPUB=0 -DFZ_ENABLE_OFFICE=0 -DFZ_ENABLE_TXT=0 -DFZ_ENABLE_MD=0 -DFZ_ENABLE_HTML_ENGINE=0 -DFZ_ENABLE_OCR_OUTPUT=0 -DFZ_ENABLE_DOCX_OUTPUT=0 -DFZ_ENABLE_ODT_OUTPUT=0 -DFZ_ENABLE_JS=0 -DFZ_ENABLE_BROTLI=0 -DFZ_ENABLE_HYPHEN=0 -DFZ_ENABLE_HYPHEN_ALL=0" \
  MUPDF_EXTRA_LDFLAGS="-Wl,-z,max-page-size=16384"

mkdir -p "$AAR_STAGE/classes" "$AAR_STAGE/pkg/jni"
find "$WORK_DIR/libmupdf/platform/java/src" -name "*.java" | LC_ALL=C sort > "$AAR_STAGE/sources.txt"
javac --release 11 -cp "$ANDROID_JAR" -d "$AAR_STAGE/classes" "@$AAR_STAGE/sources.txt"
jar cf "$AAR_STAGE/pkg/classes.jar" -C "$AAR_STAGE/classes" .
cat > "$AAR_STAGE/pkg/AndroidManifest.xml" <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    package="com.artifex.mupdf.fitz">
    <uses-sdk android:minSdkVersion="24" />
</manifest>
EOF
mkdir -p "$AAR_STAGE/pkg/META-INF/com/android/build/gradle"
cat > "$AAR_STAGE/pkg/META-INF/com/android/build/gradle/aar-metadata.properties" <<'EOF'
aarFormatVersion=1.0
aarMetadataVersion=1.0
minCompileSdk=1
minCompileSdkExtension=0
minAndroidGradlePluginVersion=1.0.0
EOF
: > "$AAR_STAGE/pkg/R.txt"
cp -r "$NDK_OUT/libs/"* "$AAR_STAGE/pkg/jni/"
mkdir -p "$(dirname "$OUT_AAR")"
rm -f "$OUT_AAR"
(cd "$AAR_STAGE/pkg" && zip -q -r -X "$OUT_AAR" .)

ls -lh "$OUT_AAR"
