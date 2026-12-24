#!/usr/bin/env bash
set -euo pipefail

# Cross-compiles ImageMagick 7.1.2-38 (MagickWand + MagickCore, Q16 HDRI, no OpenMP, no modules)
# and static delegates from official upstream tarballs into static .a archives per ABI.
#
# Output layout:
#   <out_dir>/<abi>/libMagickWand-7.a
#   <out_dir>/<abi>/libMagickCore-7.a
#   <out_dir>/<abi>/lib*.a            (static delegate archives)
#   <out_dir>/<abi>/include/          (ABI-matched ImageMagick-7 headers)
#
# Usage:
#   ABIS="arm64-v8a" plugins/magick/build-native.sh /path/to/magick-static-out
#   (defaults to ABIS="arm64-v8a armeabi-v7a x86_64")
# Then build :plugins:magick with -Pprism.magickStaticDir=/path/to/magick-static-out.

abspath() {
  python3 - "$1" <<'PY'
import os, sys
print(os.path.abspath(sys.argv[1]))
PY
}

OUT_DIR="$(abspath "${1:-$(pwd)/build/magick-static}")"
IM_VERSION="${IM_VERSION:-7.1.2-38}"
API_LEVEL="${API_LEVEL:-26}"
ABIS="${ABIS:-arm64-v8a armeabi-v7a x86_64}"
JOBS="${JOBS:-$(sysctl -n hw.ncpu 2>/dev/null || nproc 2>/dev/null || echo 4)}"
export ANDROID_NDK_HOME="${ANDROID_NDK_HOME:-${ANDROID_HOME:-$HOME/Library/Android/sdk}/ndk/28.2.13676358}"
CMAKE_BIN="${CMAKE_BIN:-$(command -v cmake || true)}"
NINJA_BIN="${NINJA_BIN:-$(command -v ninja || find "${ANDROID_HOME:-$HOME/Library/Android/sdk}/cmake" -name ninja 2>/dev/null | sort -V | tail -n 1 || true)}"
CACHE_DIR="$(abspath "${DOWNLOAD_CACHE:-$OUT_DIR/.downloads}")"
BUILD_ROOT="$(abspath "${BUILD_ROOT:-$OUT_DIR/.work}")"

# Pinned upstream versions
ZLIB_VER="1.3.1"
BZIP2_VER="1.0.8"
XZ_VER="5.6.3"
JPEG_TURBO_VER="3.0.4"
LIBPNG_VER="1.6.44"
LIBWEBP_VER="1.4.0"
LIBTIFF_VER="4.7.0"
OPENJPEG_VER="2.5.3"
FREETYPE_VER="2.13.3"
LCMS2_VER="2.16"
LIBXML2_VER="2.13.5"

if [ -z "$CMAKE_BIN" ] || [ ! -x "$CMAKE_BIN" ]; then
  echo "ERROR: cmake not found (install cmake or set CMAKE_BIN)." >&2
  exit 2
fi
for tool in autoconf automake pkg-config nasm curl tar make; do
  if ! command -v "$tool" >/dev/null 2>&1; then
    echo "ERROR: missing required tool '$tool'." >&2
    exit 2
  fi
done
if [ ! -d "$ANDROID_NDK_HOME/toolchains/llvm/prebuilt" ]; then
  echo "ERROR: Android NDK not found at $ANDROID_NDK_HOME" >&2
  exit 2
fi

HOST_OS="$(uname -s | tr '[:upper:]' '[:lower:]')"
HOST_ARCH="$(uname -m)"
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
  local url="$2"
  local archive_name="$3"
  local expected_sha256="${4:-}"
  local archive="$CACHE_DIR/$archive_name"
  local src_dir="$BUILD_ROOT/src/$name"
  if [ ! -s "$archive" ]; then
    if [ "${OFFLINE:-0}" = "1" ]; then
      echo "ERROR: OFFLINE=1 and cached archive '$archive' is missing." >&2
      exit 2
    fi
    echo "  -> Downloading $archive_name" >&2
    curl -fSL --retry 3 --retry-delay 2 -o "$archive.tmp" "$url"
    mv "$archive.tmp" "$archive"
  fi
  if [ -n "$expected_sha256" ]; then
    local actual_sha256
    if command -v sha256sum >/dev/null 2>&1; then
      actual_sha256="$(sha256sum "$archive" | awk '{print $1}')"
    else
      actual_sha256="$(shasum -a 256 "$archive" | awk '{print $1}')"
    fi
    if [ "$actual_sha256" != "$expected_sha256" ]; then
      echo "ERROR: SHA-256 mismatch for $archive_name (got $actual_sha256, expected $expected_sha256)" >&2
      rm -f "$archive"
      exit 1
    fi
  fi
  if [ ! -d "$src_dir" ]; then
    mkdir -p "$src_dir"
    tar -xf "$archive" -C "$src_dir" --strip-components=1
  fi
  echo "$src_dir"
}

CMAKE_GEN_ARGS=()
if [ -n "$NINJA_BIN" ] && [ -x "$NINJA_BIN" ]; then
  CMAKE_GEN_ARGS=(-G Ninja "-DCMAKE_MAKE_PROGRAM=$NINJA_BIN")
fi

# Pre-download all upstream tarballs once (SHA-256 pinned for reproducible supply-chain integrity)
echo "=== Fetching upstream source tarballs ==="
ZLIB_SRC="$(fetch_and_extract "zlib-$ZLIB_VER" "https://github.com/madler/zlib/releases/download/v${ZLIB_VER}/zlib-${ZLIB_VER}.tar.gz" "zlib-${ZLIB_VER}.tar.gz" "9a93b2b7dfdac77ceba5a558a580e74667dd6fede4585b91eefb60f03b72df23")"
BZIP2_SRC="$(fetch_and_extract "bzip2-$BZIP2_VER" "https://sourceware.org/pub/bzip2/bzip2-${BZIP2_VER}.tar.gz" "bzip2-${BZIP2_VER}.tar.gz" "ab5a03176ee106d3f0fa90e381da478ddae405918153cca248e682cd0c4a2269")"
XZ_SRC="$(fetch_and_extract "xz-$XZ_VER" "https://github.com/tukaani-project/xz/releases/download/v${XZ_VER}/xz-${XZ_VER}.tar.gz" "xz-${XZ_VER}.tar.gz" "b1d45295d3f71f25a4c9101bd7c8d16cb56348bbef3bbc738da0351e17c73317")"
JPEG_SRC="$(fetch_and_extract "libjpeg-turbo-$JPEG_TURBO_VER" "https://github.com/libjpeg-turbo/libjpeg-turbo/releases/download/${JPEG_TURBO_VER}/libjpeg-turbo-${JPEG_TURBO_VER}.tar.gz" "libjpeg-turbo-${JPEG_TURBO_VER}.tar.gz" "99130559e7d62e8d695f2c0eaeef912c5828d5b84a0537dcb24c9678c9d5b76b")"
PNG_SRC="$(fetch_and_extract "libpng-$LIBPNG_VER" "https://github.com/pnggroup/libpng/archive/refs/tags/v${LIBPNG_VER}.tar.gz" "libpng-${LIBPNG_VER}.tar.gz" "0ef5b633d0c65f780c4fced27ff832998e71478c13b45dfb6e94f23a82f64f7c")"
WEBP_SRC="$(fetch_and_extract "libwebp-$LIBWEBP_VER" "https://github.com/webmproject/libwebp/archive/refs/tags/v${LIBWEBP_VER}.tar.gz" "libwebp-${LIBWEBP_VER}.tar.gz" "12af50c45530f0a292d39a88d952637e43fb2d4ab1883c44ae729840f7273381")"
TIFF_SRC="$(fetch_and_extract "tiff-$LIBTIFF_VER" "https://download.osgeo.org/libtiff/tiff-${LIBTIFF_VER}.tar.gz" "tiff-${LIBTIFF_VER}.tar.gz" "67160e3457365ab96c5b3286a0903aa6e78bdc44c4bc737d2e486bcecb6ba976")"
OPENJPEG_SRC="$(fetch_and_extract "openjpeg-$OPENJPEG_VER" "https://github.com/uclouvain/openjpeg/archive/refs/tags/v${OPENJPEG_VER}.tar.gz" "openjpeg-${OPENJPEG_VER}.tar.gz" "368fe0468228e767433c9ebdea82ad9d801a3ad1e4234421f352c8b06e7aa707")"
FREETYPE_SRC="$(fetch_and_extract "freetype-$FREETYPE_VER" "https://download.savannah.gnu.org/releases/freetype/freetype-${FREETYPE_VER}.tar.xz" "freetype-${FREETYPE_VER}.tar.xz" "0550350666d427c74daeb85d5ac7bb353acba5f76956395995311a9c6f063289")"
LCMS2_SRC="$(fetch_and_extract "lcms2-$LCMS2_VER" "https://github.com/mm2/Little-CMS/archive/refs/tags/lcms${LCMS2_VER}.tar.gz" "lcms2-${LCMS2_VER}.tar.gz" "cb4bf968aa66e3d5d16d1f094a99595966d4330cbd6be46c66129f2747ad2b0d")"
XML2_SRC="$(fetch_and_extract "libxml2-$LIBXML2_VER" "https://download.gnome.org/sources/libxml2/2.13/libxml2-${LIBXML2_VER}.tar.xz" "libxml2-${LIBXML2_VER}.tar.xz" "74fc163217a3964257d3be39af943e08861263c4231f9ef5b496b6f6d4c7b2b6")"
IM_SRC="$(fetch_and_extract "ImageMagick-$IM_VERSION" "https://github.com/ImageMagick/ImageMagick/archive/refs/tags/${IM_VERSION}.tar.gz" "ImageMagick-${IM_VERSION}.tar.gz" "87b7fa4c3190143d77acf1ecf0006f2ac8b492bccbab018f7189ed0cc82e1605")"

build_abi() {
  local abi="$1"
  local triple clang_triple host_triplet
  case "$abi" in
    arm64-v8a)
      triple="aarch64-linux-android"
      clang_triple="aarch64-linux-android${API_LEVEL}"
      host_triplet="aarch64-linux-android"
      ;;
    armeabi-v7a)
      triple="arm-linux-androideabi"
      clang_triple="armv7a-linux-androideabi${API_LEVEL}"
      host_triplet="arm-linux-androideabi"
      ;;
    x86_64)
      triple="x86_64-linux-android"
      clang_triple="x86_64-linux-android${API_LEVEL}"
      host_triplet="x86_64-linux-android"
      ;;
    *)
      echo "ERROR: unsupported ABI '$abi'" >&2
      exit 2
      ;;
  esac

  echo "=========================================="
  echo "  Building ImageMagick $IM_VERSION ($abi)"
  echo "=========================================="

  local PREFIX="$BUILD_ROOT/prefix/$abi"
  local BDIR="$BUILD_ROOT/build/$abi"
  local ABI_OUT="$OUT_DIR/$abi"
  mkdir -p "$PREFIX/lib/pkgconfig" "$PREFIX/include" "$BDIR" "$ABI_OUT"

  local CC="$TOOLCHAIN/bin/${clang_triple}-clang"
  local CXX="$TOOLCHAIN/bin/${clang_triple}-clang++"
  local AR="$TOOLCHAIN/bin/llvm-ar"
  local RANLIB="$TOOLCHAIN/bin/llvm-ranlib"
  local STRIP="$TOOLCHAIN/bin/llvm-strip"
  local NM="$TOOLCHAIN/bin/llvm-nm"

  local COMMON_CFLAGS="-O2 -fPIC -ffunction-sections -fdata-sections -DANDROID -D__ANDROID_API__=${API_LEVEL}"
  local COMMON_LDFLAGS="-Wl,-z,max-page-size=16384 -Wl,-z,noexecstack"
  local CMAKE_COMMON=(
    "${CMAKE_GEN_ARGS[@]}"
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
    "-DCMAKE_SHARED_LINKER_FLAGS=$COMMON_LDFLAGS"
  )

  export PKG_CONFIG_LIBDIR="$PREFIX/lib/pkgconfig"
  export PKG_CONFIG_PATH="$PREFIX/lib/pkgconfig"

  # 1. zlib (static so libprism_magick.so doesn't even depend on dynamic libz unless desired)
  if [ ! -f "$PREFIX/lib/libz.a" ]; then
    echo "=== [$abi] 1/12 zlib ==="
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

  # 2. bzip2
  if [ ! -f "$PREFIX/lib/libbz2.a" ]; then
    echo "=== [$abi] 2/12 bzip2 ==="
    mkdir -p "$BDIR/bzip2"
    cp -R "$BZIP2_SRC/." "$BDIR/bzip2/"
    make -C "$BDIR/bzip2" -j "$JOBS" libbz2.a CC="$CC" AR="$AR" RANLIB="$RANLIB" CFLAGS="$COMMON_CFLAGS"
    cp "$BDIR/bzip2/libbz2.a" "$PREFIX/lib/libbz2.a"
    cp "$BDIR/bzip2/bzlib.h" "$PREFIX/include/bzlib.h"
    cat > "$PREFIX/lib/pkgconfig/bzip2.pc" <<EOF
prefix=$PREFIX
libdir=\${prefix}/lib
includedir=\${prefix}/include
Name: bzip2
Description: bzip2 compression library
Version: $BZIP2_VER
Libs: -L\${libdir} -lbz2
Cflags: -I\${includedir}
EOF
  fi

  # 3. xz / liblzma
  if [ ! -f "$PREFIX/lib/liblzma.a" ]; then
    echo "=== [$abi] 3/12 xz/liblzma ==="
    "$CMAKE_BIN" -S "$XZ_SRC" -B "$BDIR/xz" "${CMAKE_COMMON[@]}" \
      -DBUILD_TESTING=OFF -DXZ_TOOL_XZ=OFF -DXZ_TOOL_XZDEC=OFF -DXZ_TOOL_LZMADEC=OFF -DXZ_TOOL_LZMAINFO=OFF
    "$CMAKE_BIN" --build "$BDIR/xz" -j "$JOBS"
    "$CMAKE_BIN" --install "$BDIR/xz"
  fi

  # 4. libjpeg-turbo
  if [ ! -f "$PREFIX/lib/libjpeg.a" ]; then
    echo "=== [$abi] 4/12 libjpeg-turbo ==="
    "$CMAKE_BIN" -S "$JPEG_SRC" -B "$BDIR/jpeg" "${CMAKE_COMMON[@]}" \
      -DENABLE_SHARED=OFF -DENABLE_STATIC=ON -DWITH_TURBOJPEG=OFF -DWITH_SIMD=ON -DREQUIRE_SIMD=OFF \
      -DWITH_JAVA=OFF -DWITH_JPEG8=ON
    "$CMAKE_BIN" --build "$BDIR/jpeg" -j "$JOBS"
    "$CMAKE_BIN" --install "$BDIR/jpeg"
  fi

  # 5. libpng
  if [ ! -f "$PREFIX/lib/libpng.a" ] && [ ! -f "$PREFIX/lib/libpng16.a" ]; then
    echo "=== [$abi] 5/12 libpng ==="
    "$CMAKE_BIN" -S "$PNG_SRC" -B "$BDIR/png" "${CMAKE_COMMON[@]}" \
      -DPNG_SHARED=OFF -DPNG_STATIC=ON -DPNG_TESTS=OFF -DPNG_TOOLS=OFF \
      -DZLIB_ROOT="$PREFIX" -DZLIB_LIBRARY="$PREFIX/lib/libz.a" -DZLIB_INCLUDE_DIR="$PREFIX/include"
    "$CMAKE_BIN" --build "$BDIR/png" -j "$JOBS"
    "$CMAKE_BIN" --install "$BDIR/png"
    [ -f "$PREFIX/lib/libpng16.a" ] && [ ! -f "$PREFIX/lib/libpng.a" ] && cp "$PREFIX/lib/libpng16.a" "$PREFIX/lib/libpng.a"
  fi

  # 6. libwebp (+ demux, mux, sharpyuv)
  if [ ! -f "$PREFIX/lib/libwebp.a" ]; then
    echo "=== [$abi] 6/12 libwebp ==="
    "$CMAKE_BIN" -S "$WEBP_SRC" -B "$BDIR/webp" "${CMAKE_COMMON[@]}" \
      -DWEBP_BUILD_ANIM_UTILS=OFF -DWEBP_BUILD_CWEBP=OFF -DWEBP_BUILD_DWEBP=OFF \
      -DWEBP_BUILD_GIF2WEBP=OFF -DWEBP_BUILD_IMG2WEBP=OFF -DWEBP_BUILD_VWEBP=OFF \
      -DWEBP_BUILD_WEBPINFO=OFF -DWEBP_BUILD_WEBPMUX=OFF -DWEBP_BUILD_EXTRAS=OFF \
      -DWEBP_BUILD_LIBWEBPMUX=ON -DWEBP_ENABLE_SIMD=ON
    "$CMAKE_BIN" --build "$BDIR/webp" -j "$JOBS"
    "$CMAKE_BIN" --install "$BDIR/webp"
  fi

  # 7. libtiff
  if [ ! -f "$PREFIX/lib/libtiff.a" ]; then
    echo "=== [$abi] 7/12 libtiff ==="
    "$CMAKE_BIN" -S "$TIFF_SRC" -B "$BDIR/tiff" "${CMAKE_COMMON[@]}" \
      -Dtiff-tools=OFF -Dtiff-tests=OFF -Dtiff-contrib=OFF -Dtiff-docs=OFF \
      -Dtiff-cxx=OFF -Dtiff-opengl=OFF -Dlerc=OFF -Dzstd=OFF -Djbig=OFF \
      -Dzlib=ON -Djpeg=ON -Dlzma=ON -Dwebp=ON \
      -DZLIB_LIBRARY="$PREFIX/lib/libz.a" -DZLIB_INCLUDE_DIR="$PREFIX/include" \
      -DJPEG_LIBRARY="$PREFIX/lib/libjpeg.a" -DJPEG_INCLUDE_DIR="$PREFIX/include" \
      -DLIBLZMA_LIBRARY="$PREFIX/lib/liblzma.a" -DLIBLZMA_INCLUDE_DIR="$PREFIX/include" \
      -DWebP_LIBRARY="$PREFIX/lib/libwebp.a" -DWebP_INCLUDE_DIR="$PREFIX/include"
    "$CMAKE_BIN" --build "$BDIR/tiff" -j "$JOBS"
    "$CMAKE_BIN" --install "$BDIR/tiff"
  fi

  # 8. OpenJPEG (JP2)
  if [ ! -f "$PREFIX/lib/libopenjp2.a" ]; then
    echo "=== [$abi] 8/12 openjpeg ==="
    "$CMAKE_BIN" -S "$OPENJPEG_SRC" -B "$BDIR/openjpeg" "${CMAKE_COMMON[@]}" \
      -DBUILD_CODEC=OFF -DBUILD_PKGCONFIG_FILES=ON -DBUILD_TESTING=OFF -DBUILD_DOC=OFF
    "$CMAKE_BIN" --build "$BDIR/openjpeg" -j "$JOBS"
    "$CMAKE_BIN" --install "$BDIR/openjpeg"
  fi

  # 9. FreeType2
  if [ ! -f "$PREFIX/lib/libfreetype.a" ]; then
    echo "=== [$abi] 9/12 freetype2 ==="
    "$CMAKE_BIN" -S "$FREETYPE_SRC" -B "$BDIR/freetype" "${CMAKE_COMMON[@]}" \
      -DFT_DISABLE_HARFBUZZ=ON -DFT_DISABLE_BROTLI=ON -DFT_DISABLE_BZIP2=OFF -DFT_DISABLE_PNG=OFF -DFT_DISABLE_ZLIB=OFF \
      -DZLIB_LIBRARY="$PREFIX/lib/libz.a" -DZLIB_INCLUDE_DIR="$PREFIX/include" \
      -DPNG_LIBRARY="$PREFIX/lib/libpng16.a" -DPNG_PNG_INCLUDE_DIR="$PREFIX/include" \
      -DBZIP2_LIBRARIES="$PREFIX/lib/libbz2.a" -DBZIP2_INCLUDE_DIR="$PREFIX/include"
    "$CMAKE_BIN" --build "$BDIR/freetype" -j "$JOBS"
    "$CMAKE_BIN" --install "$BDIR/freetype"
  fi

  # 10. Little-CMS 2 (lcms2)
  if [ ! -f "$PREFIX/lib/liblcms2.a" ]; then
    echo "=== [$abi] 10/12 lcms2 ==="
    mkdir -p "$BDIR/lcms2"
    (
      cd "$BDIR/lcms2"
      CC="$CC" CXX="$CXX" AR="$AR" RANLIB="$RANLIB" NM="$NM" STRIP="$STRIP" \
      CFLAGS="$COMMON_CFLAGS" LDFLAGS="$COMMON_LDFLAGS" \
      "$LCMS2_SRC/configure" --host="$host_triplet" --prefix="$PREFIX" \
        --enable-static --disable-shared --without-jpeg --without-tiff --without-zlib
      make -j "$JOBS"
      make install
    )
  fi

  # 11. libxml2
  if [ ! -f "$PREFIX/lib/libxml2.a" ]; then
    echo "=== [$abi] 11/12 libxml2 ==="
    "$CMAKE_BIN" -S "$XML2_SRC" -B "$BDIR/xml2" "${CMAKE_COMMON[@]}" \
      -DLIBXML2_WITH_PYTHON=OFF -DLIBXML2_WITH_LZMA=ON -DLIBXML2_WITH_ZLIB=ON \
      -DLIBXML2_WITH_ICONV=OFF -DLIBXML2_WITH_ICU=OFF -DLIBXML2_WITH_TESTS=OFF \
      -DLIBXML2_WITH_PROGRAMS=OFF -DLIBXML2_WITH_HTTP=OFF -DLIBXML2_WITH_FTP=OFF \
      -DLIBXML2_WITH_THREADS=ON \
      -DZLIB_LIBRARY="$PREFIX/lib/libz.a" -DZLIB_INCLUDE_DIR="$PREFIX/include" \
      -DLIBLZMA_LIBRARY="$PREFIX/lib/liblzma.a" -DLIBLZMA_INCLUDE_DIR="$PREFIX/include"
    "$CMAKE_BIN" --build "$BDIR/xml2" -j "$JOBS"
    "$CMAKE_BIN" --install "$BDIR/xml2"
  fi

  # 12. ImageMagick 7.1.2-38 (Q16 HDRI, static, no OpenMP, no dynamic modules)
  if [ ! -f "$ABI_OUT/libMagickWand-7.a" ]; then
    echo "=== [$abi] 12/12 ImageMagick $IM_VERSION ==="
    mkdir -p "$BDIR/imagemagick"
    (
      cd "$BDIR/imagemagick"
      # Intentionally disabled delegates (scope reduction):
      #   heic, jxl, raw, rsvg, gslib, pango, fontconfig, djvu, openexr, fftw, zstd, etc.
      #   JXL/AVIF/SVG already have built-in host decoders; pure vector EPS/PS requires Ghostscript.
      #   Note: app/src/main/cpp/magick_wand_jni.c has drifted from the plugin copy and retires at cutover.
      CC="$CC" CXX="$CXX" AR="$AR" RANLIB="$RANLIB" NM="$NM" STRIP="$STRIP" \
      CPPFLAGS="-I$PREFIX/include -I$PREFIX/include/libxml2 -I$PREFIX/include/freetype2" \
      CFLAGS="$COMMON_CFLAGS" \
      CXXFLAGS="$COMMON_CFLAGS" \
      LDFLAGS="$COMMON_LDFLAGS -L$PREFIX/lib" \
      LIBS="-lsharpyuv -lz -lm" \
      PKG_CONFIG_LIBDIR="$PREFIX/lib/pkgconfig" \
      ac_cv_func_getentropy=no \
      "$IM_SRC/configure" \
        --host="$host_triplet" \
        --prefix="$PREFIX" \
        --disable-shared \
        --enable-static \
        --disable-openmp \
        --disable-docs \
        --disable-deprecated \
        --without-modules \
        --without-magick-plus-plus \
        --without-perl \
        --without-utilities \
        --without-x \
        --without-fontconfig \
        --without-pango \
        --without-rsvg \
        --without-heic \
        --without-jxl \
        --without-raw \
        --without-gslib \
        --without-gvc \
        --without-lqr \
        --without-djvu \
        --without-openexr \
        --without-fftw \
        --without-zstd \
        --with-quantum-depth=16 \
        --enable-hdri \
        --with-zlib=yes \
        --with-bzlib=yes \
        --with-lzma=yes \
        --with-jpeg=yes \
        --with-png=yes \
        --with-tiff=yes \
        --with-webp=yes \
        --with-openjp2=yes \
        --with-freetype=yes \
        --with-lcms=yes \
        --with-xml=yes
      make -j "$JOBS"
      make install
    )
  fi

  # Stage flat .a archives + ABI-matched headers for CMake
  rm -rf "$ABI_OUT/include"
  mkdir -p "$ABI_OUT/include"
  cp -f "$PREFIX"/lib/*.a "$ABI_OUT/"
  [ -f "$ABI_OUT/libMagickWand-7.Q16HDRI.a" ] && cp -f "$ABI_OUT/libMagickWand-7.Q16HDRI.a" "$ABI_OUT/libMagickWand-7.a"
  [ -f "$ABI_OUT/libMagickCore-7.Q16HDRI.a" ] && cp -f "$ABI_OUT/libMagickCore-7.Q16HDRI.a" "$ABI_OUT/libMagickCore-7.a"
  cp -R "$PREFIX/include/ImageMagick-7/." "$ABI_OUT/include/"
  echo "=== [$abi] Done -> $ABI_OUT ==="
  ls -lh "$ABI_OUT"/*.a
}

for abi in $ABIS; do
  build_abi "$abi"
done

echo "All requested ABIs built into $OUT_DIR."
echo "Build :plugins:magick with -Pprism.magickStaticDir=$OUT_DIR"
