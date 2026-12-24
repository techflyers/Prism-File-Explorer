#include <jni.h>
#include <android/bitmap.h>
#include <android/log.h>
#include <dlfcn.h>
#include <math.h>
#include <pthread.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
/* Keep webp_guard.h active until a libwebp 1.4.0 VP8L fuzz/regression test confirms upstream fixed the null-deref. */
#include "webp_guard.h"

#define LOG_TAG "PrismMagickJNI"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__)

/*
 * ABI-matched declarations for ImageMagick 7.1.2-38 (Q16 HDRI).
 * When PRISM_MAGICK_STATIC_LINK is defined (companion plugin APK), links directly
 * against static libMagickWand-7.a + libMagickCore-7.a with compile-time header checks.
 */
#ifdef PRISM_MAGICK_STATIC_LINK
#include <MagickWand/MagickWand.h>
#define MAGICK_FALSE MagickFalse
#define MAGICK_TRUE  MagickTrue
typedef ResourceType           im_resource_t;
typedef ColorspaceType         im_colorspace_t;
typedef StorageType            im_storage_t;
typedef FilterType             im_filter_t;
typedef PixelInterpolateMethod im_interp_t;
typedef DitherMethod           im_dither_t;
typedef AlphaChannelOption     im_alpha_t;
#define IM_UNDEFINED_PIXEL            UndefinedPixel
#define IM_CHAR_PIXEL                 CharPixel
#define IM_GRAY_COLORSPACE            GRAYColorspace
#define IM_SRGB_COLORSPACE            sRGBColorspace
#define IM_LANCZOS_FILTER             LanczosFilter
#define IM_BILINEAR_INTERPOLATE_PIXEL BilinearInterpolatePixel
#define IM_FLOYD_STEINBERG_DITHER     FloydSteinbergDitherMethod
#define IM_REMOVE_ALPHA_CHANNEL       RemoveAlphaChannel
#define IM_AREA_RESOURCE              AreaResource
#define IM_DISK_RESOURCE              DiskResource
#define IM_FILE_RESOURCE              FileResource
#define IM_HEIGHT_RESOURCE            HeightResource
#define IM_MAP_RESOURCE               MapResource
#define IM_MEMORY_RESOURCE            MemoryResource
#define IM_THREAD_RESOURCE            ThreadResource
#define IM_THROTTLE_RESOURCE          ThrottleResource
#define IM_TIME_RESOURCE              TimeResource
#define IM_WIDTH_RESOURCE             WidthResource
#define IM_LIST_LENGTH_RESOURCE       ListLengthResource
#define IM_ROUND_CAP                  RoundCap
#define IM_ROUND_JOIN                 RoundJoin
typedef LineCap                       im_linecap_t;
typedef LineJoin                      im_linejoin_t;
#else
typedef void MagickWand;
typedef void PixelWand;
typedef void DrawingWand;

typedef int MagickBooleanType;
#define MAGICK_FALSE 0
#define MAGICK_TRUE  1

typedef int ExceptionType;
typedef uint64_t MagickSizeType;
typedef int im_resource_t;
typedef int im_colorspace_t;
typedef int im_storage_t;
typedef int im_filter_t;
typedef int im_interp_t;
typedef int im_dither_t;
typedef int im_alpha_t;
typedef int im_linecap_t;
typedef int im_linejoin_t;

/* StorageType (MagickCore/pixel.h) */
enum {
    IM_UNDEFINED_PIXEL = 0,
    IM_CHAR_PIXEL      = 1
};

/* ColorspaceType (MagickCore/colorspace.h) */
enum {
    IM_GRAY_COLORSPACE = 3,
    IM_SRGB_COLORSPACE = 23
};

/* FilterType (MagickCore/resample.h) */
enum {
    IM_LANCZOS_FILTER = 22
};

/* PixelInterpolateMethod (MagickCore/pixel.h) */
enum {
    IM_BILINEAR_INTERPOLATE_PIXEL = 5
};

/* DitherMethod (MagickCore/quantize.h) */
enum {
    IM_FLOYD_STEINBERG_DITHER = 3
};

/* AlphaChannelOption (MagickCore/channel.h) */
enum {
    IM_REMOVE_ALPHA_CHANNEL = 12
};

/* ResourceType (MagickCore/resource_.h) */
enum {
    IM_AREA_RESOURCE        = 1,
    IM_DISK_RESOURCE        = 2,
    IM_FILE_RESOURCE        = 3,
    IM_HEIGHT_RESOURCE      = 4,
    IM_MAP_RESOURCE         = 5,
    IM_MEMORY_RESOURCE      = 6,
    IM_THREAD_RESOURCE      = 7,
    IM_THROTTLE_RESOURCE    = 8,
    IM_TIME_RESOURCE        = 9,
    IM_WIDTH_RESOURCE       = 10,
    IM_LIST_LENGTH_RESOURCE = 11
};

/* LineCap / LineJoin (MagickCore/draw.h) */
enum {
    IM_ROUND_CAP  = 2,
    IM_ROUND_JOIN = 2
};
#endif

/* Filter IDs mirrored in MagickNativeBridge.kt */
enum {
    FILTER_ORIGINAL   = 0,
    FILTER_SEPIA      = 1,
    FILTER_GRAYSCALE  = 2,
    FILTER_INVERT     = 3,
    FILTER_WARM       = 4,
    FILTER_COOL       = 5,
    FILTER_VINTAGE    = 6,
    FILTER_AUTO_LEVEL = 7,
    FILTER_AUTO_GAMMA = 8,
    FILTER_NORMALIZE  = 9,
    FILTER_EQUALIZE   = 10,
    FILTER_SHARPEN    = 11,
    FILTER_BLUR       = 12,
    FILTER_OIL_PAINT  = 13,
    FILTER_CHARCOAL   = 14,
    FILTER_SKETCH     = 15,
    FILTER_EMBOSS     = 16,
    FILTER_EDGE       = 17,
    FILTER_VIGNETTE   = 18,
    FILTER_SWIRL      = 19,
    FILTER_SOLARIZE   = 20,
    FILTER_POSTERIZE  = 21
};

/* Edit OpCodes mirrored in MagickNativeBridge.kt */
enum {
    OP_CROP    = 1,
    OP_ROTATE  = 2,
    OP_FLIP_H  = 3,
    OP_FLIP_V  = 4,
    OP_RESIZE  = 5,
    OP_ADJUST  = 6,
    OP_FILTER  = 7,
    OP_DRAW    = 8
};

typedef struct {
    void *wand_handle;
    void *core_handle;
    int initialized;
    double quantum_range;

    void (*MagickWandGenesis)(void);
    void (*MagickWandTerminus)(void);
    MagickWand *(*NewMagickWand)(void);
    MagickWand *(*DestroyMagickWand)(MagickWand *);
    PixelWand *(*NewPixelWand)(void);
    PixelWand *(*DestroyPixelWand)(PixelWand *);
    MagickBooleanType (*PixelSetColor)(PixelWand *, const char *);

    DrawingWand *(*NewDrawingWand)(void);
    DrawingWand *(*DestroyDrawingWand)(DrawingWand *);
    void (*DrawSetStrokeColor)(DrawingWand *, const PixelWand *);
    void (*DrawSetFillColor)(DrawingWand *, const PixelWand *);
    void (*DrawSetStrokeWidth)(DrawingWand *, const double);
    void (*DrawSetStrokeLineCap)(DrawingWand *, const im_linecap_t);
    void (*DrawSetStrokeLineJoin)(DrawingWand *, const im_linejoin_t);
    void (*DrawPathStart)(DrawingWand *);
    void (*DrawPathMoveToAbsolute)(DrawingWand *, const double, const double);
    void (*DrawPathLineToAbsolute)(DrawingWand *, const double, const double);
    void (*DrawPathFinish)(DrawingWand *);
    MagickBooleanType (*MagickDrawImage)(MagickWand *, const DrawingWand *);

    char *(*MagickGetException)(const MagickWand *, ExceptionType *);
    MagickBooleanType (*MagickClearException)(MagickWand *);
    void *(*MagickRelinquishMemory)(void *);
    const char *(*MagickGetQuantumRange)(size_t *);
    MagickBooleanType (*MagickSetResourceLimit)(const im_resource_t, const MagickSizeType);

    MagickBooleanType (*MagickSetBackgroundColor)(MagickWand *, const PixelWand *);
    MagickBooleanType (*MagickSetOption)(MagickWand *, const char *, const char *);
    MagickBooleanType (*MagickPingImage)(MagickWand *, const char *);
    MagickBooleanType (*MagickPingImageBlob)(MagickWand *, const void *, const size_t);
    MagickBooleanType (*MagickReadImage)(MagickWand *, const char *);
    MagickBooleanType (*MagickReadImageBlob)(MagickWand *, const void *, const size_t);
    MagickBooleanType (*MagickWriteImage)(MagickWand *, const char *);
    MagickBooleanType (*MagickWriteImages)(MagickWand *, const char *, const MagickBooleanType);

    size_t (*MagickGetNumberImages)(MagickWand *);
    MagickBooleanType (*MagickSetIteratorIndex)(MagickWand *, const ssize_t);
    size_t (*MagickGetImageWidth)(MagickWand *);
    size_t (*MagickGetImageHeight)(MagickWand *);
    size_t (*MagickGetImageDepth)(MagickWand *);
    char *(*MagickGetImageFormat)(MagickWand *);
    MagickBooleanType (*MagickSetImageFormat)(MagickWand *, const char *);
    im_colorspace_t (*MagickGetImageColorspace)(MagickWand *);
    MagickBooleanType (*MagickTransformImageColorspace)(MagickWand *, const im_colorspace_t);
    MagickBooleanType (*MagickGetImageAlphaChannel)(MagickWand *);
    MagickBooleanType (*MagickSetImageAlphaChannel)(MagickWand *, const im_alpha_t);
    MagickBooleanType (*MagickSetImageBackgroundColor)(MagickWand *, const PixelWand *);
    MagickBooleanType (*MagickSetImageCompressionQuality)(MagickWand *, const size_t);
    MagickBooleanType (*MagickSetImageDepth)(MagickWand *, const size_t);
    MagickBooleanType (*MagickResetImagePage)(MagickWand *, const char *);
    MagickBooleanType (*MagickStripImage)(MagickWand *);
    MagickBooleanType (*MagickAutoOrientImage)(MagickWand *);

    MagickBooleanType (*MagickConstituteImage)(MagickWand *, const size_t, const size_t, const char *, const im_storage_t, const void *);
    MagickBooleanType (*MagickImportImagePixels)(MagickWand *, const ssize_t, const ssize_t, const size_t, const size_t, const char *, const im_storage_t, const void *);
    MagickBooleanType (*MagickExportImagePixels)(MagickWand *, const ssize_t, const ssize_t, const size_t, const size_t, const char *, const im_storage_t, void *);

    MagickBooleanType (*MagickCropImage)(MagickWand *, const size_t, const size_t, const ssize_t, const ssize_t);
    MagickBooleanType (*MagickRotateImage)(MagickWand *, const PixelWand *, const double);
    MagickBooleanType (*MagickFlipImage)(MagickWand *);
    MagickBooleanType (*MagickFlopImage)(MagickWand *);
    MagickBooleanType (*MagickResizeImage)(MagickWand *, const size_t, const size_t, const im_filter_t);
    MagickBooleanType (*MagickBrightnessContrastImage)(MagickWand *, const double, const double);
    MagickBooleanType (*MagickModulateImage)(MagickWand *, const double, const double, const double);
    MagickBooleanType (*MagickSepiaToneImage)(MagickWand *, const double);
    MagickBooleanType (*MagickNegateImage)(MagickWand *, const MagickBooleanType);
    MagickBooleanType (*MagickAutoLevelImage)(MagickWand *);
    MagickBooleanType (*MagickAutoGammaImage)(MagickWand *);
    MagickBooleanType (*MagickNormalizeImage)(MagickWand *);
    MagickBooleanType (*MagickEqualizeImage)(MagickWand *);
    MagickBooleanType (*MagickSharpenImage)(MagickWand *, const double, const double);
    MagickBooleanType (*MagickGaussianBlurImage)(MagickWand *, const double, const double);
    MagickBooleanType (*MagickOilPaintImage)(MagickWand *, const double, const double);
    MagickBooleanType (*MagickCharcoalImage)(MagickWand *, const double, const double);
    MagickBooleanType (*MagickSketchImage)(MagickWand *, const double, const double, const double);
    MagickBooleanType (*MagickEmbossImage)(MagickWand *, const double, const double);
    MagickBooleanType (*MagickEdgeImage)(MagickWand *, const double);
    MagickBooleanType (*MagickVignetteImage)(MagickWand *, const double, const double, const ssize_t, const ssize_t);
    MagickBooleanType (*MagickSwirlImage)(MagickWand *, const double, const im_interp_t);
    MagickBooleanType (*MagickSolarizeImage)(MagickWand *, const double);
    MagickBooleanType (*MagickPosterizeImage)(MagickWand *, const size_t, const im_dither_t);
    char **(*MagickQueryFormats)(const char *, size_t *);
} MagickApi;

static MagickApi g_api = {0};
static pthread_mutex_t g_init_mutex = PTHREAD_MUTEX_INITIALIZER;
static pthread_mutex_t g_op_mutex = PTHREAD_MUTEX_INITIALIZER;
static __thread char g_last_error[512] = {0};
static jclass g_bridge_cls = NULL;
static jmethodID g_create_bitmap_mid = NULL;

static void set_last_error(const char *msg) {
    if (msg && msg[0] != '\0') {
        snprintf(g_last_error, sizeof(g_last_error), "%s", msg);
    } else {
        g_last_error[0] = '\0';
    }
}

#ifndef PRISM_MAGICK_STATIC_LINK
static int resolve_sym(void *handle, const char *name, void **out) {
    *out = dlsym(handle, name);
    if (*out == NULL) {
        LOGE("Missing symbol in MagickWand: %s (%s)", name, dlerror());
        return 0;
    }
    return 1;
}
#endif

static jstring make_jstring(JNIEnv *env, const char *s) {
    return (*env)->NewStringUTF(env, s ? s : "");
}

static void capture_wand_error(MagickWand *wand, char *out_buf, size_t out_size) {
    if (!out_buf || out_size == 0) return;
    out_buf[0] = '\0';
    if (!wand || !g_api.MagickGetException) {
        snprintf(out_buf, out_size, "Unknown ImageMagick error");
        return;
    }
    ExceptionType sev = 0;
    char *desc = g_api.MagickGetException(wand, &sev);
    if (desc != NULL && desc[0] != '\0') {
        snprintf(out_buf, out_size, "%s", desc);
        set_last_error(out_buf);
    } else {
        snprintf(out_buf, out_size, "ImageMagick operation failed");
    }
    if (desc != NULL && g_api.MagickRelinquishMemory) {
        g_api.MagickRelinquishMemory(desc);
    }
    if (g_api.MagickClearException) {
        g_api.MagickClearException(wand);
    }
}

#define MAX_BLOB_FALLBACK_BYTES (32ULL * 1024ULL * 1024ULL)

/*
 * Reads/pings an image file, retrying via MagickReadImageBlob/MagickPingImageBlob when
 * filename-based detection fails (so mismatched/unknown/extensionless files still resolve
 * via pure binary magic bytes without filename suffix bias).
 * Paths containing ImageMagick geometry/coder syntax (':', '[', ']') bypass raw path parsing
 * and read via bounded memory blob instead.
 */
static MagickBooleanType read_wand_any_format(
    MagickWand *wand,
    const char *path,
    int ping_only,
    int allow_blob_fallback
) {
    static const char *const kUnsafeWebpErr =
        "Lossless WebP (VP8L) is not supported by bundled ImageMagick 7.1.2-38";
    set_last_error(NULL);
    if (!ping_only && prism_is_unsafe_libwebp_file(path)) {
        set_last_error(kUnsafeWebpErr);
        return MAGICK_FALSE;
    }
    int has_magick_syntax = (strchr(path, ':') != NULL || strchr(path, '[') != NULL || strchr(path, ']') != NULL);
    char first_err[512] = {0};

    if (!has_magick_syntax) {
        MagickBooleanType ok = ping_only
            ? g_api.MagickPingImage(wand, path)
            : g_api.MagickReadImage(wand, path);
        if (ok == MAGICK_TRUE) {
            return MAGICK_TRUE;
        }
        capture_wand_error(wand, first_err, sizeof(first_err));
        if (!allow_blob_fallback) {
            return MAGICK_FALSE;
        }
        if (first_err[0] != '\0' &&
            (strstr(first_err, "SecurityPolicy") != NULL || strstr(first_err, "NotAuthorized") != NULL)) {
            return MAGICK_FALSE;
        }
    }

    MagickBooleanType (*blob_fn)(MagickWand *, const void *, const size_t) =
        ping_only ? g_api.MagickPingImageBlob : g_api.MagickReadImageBlob;
    if (!blob_fn) {
        return MAGICK_FALSE;
    }

    FILE *fp = fopen(path, "rb");
    if (!fp) {
        return MAGICK_FALSE;
    }
    if (fseeko(fp, 0, SEEK_END) != 0) {
        fclose(fp);
        return MAGICK_FALSE;
    }
    off_t sz = ftello(fp);
    if (sz <= 0 || (uint64_t) sz > MAX_BLOB_FALLBACK_BYTES) {
        fclose(fp);
        return MAGICK_FALSE;
    }
    rewind(fp);

    size_t len = (size_t) sz;
    void *buf = malloc(len);
    if (!buf) {
        fclose(fp);
        return MAGICK_FALSE;
    }
    size_t nread = fread(buf, 1, len, fp);
    fclose(fp);
    if (nread != len) {
        free(buf);
        return MAGICK_FALSE;
    }
    if (!ping_only && prism_is_unsafe_libwebp_bytes((const uint8_t *) buf, len)) {
        free(buf);
        set_last_error(kUnsafeWebpErr);
        return MAGICK_FALSE;
    }

    MagickBooleanType blob_ok = blob_fn(wand, buf, len);
    int is_tga_footer = (len >= 18 && memcmp((const char *) buf + len - 18, "TRUEVISION-XFILE.\0", 18) == 0);
    int is_ico_magic = (len >= 22 &&
        ((const uint8_t *) buf)[0] == 0x00 && ((const uint8_t *) buf)[1] == 0x00 &&
        (((const uint8_t *) buf)[2] == 0x01 || ((const uint8_t *) buf)[2] == 0x02) &&
        ((const uint8_t *) buf)[3] == 0x00 &&
        (((const uint8_t *) buf)[4] != 0x00 || ((const uint8_t *) buf)[5] != 0x00));
    int ico_type = is_ico_magic ? ((const uint8_t *) buf)[2] : 0;
    free(buf);
    if (blob_ok == MAGICK_TRUE) {
        set_last_error(NULL);
        if (g_api.MagickClearException) g_api.MagickClearException(wand);
        return MAGICK_TRUE;
    }

    char blob_err[512] = {0};
    capture_wand_error(wand, blob_err, sizeof(blob_err));

    /*
     * ImageMagick's magic table omits formats whose signature lives at EOF (TGA v2 footer) or
     * overlaps generic integers (ICO/CUR). Retry with explicit format:path prefix when detected.
     */
    const char *fallback_fmt = is_tga_footer ? "tga" : (ico_type == 1 ? "ico" : (ico_type == 2 ? "cur" : NULL));
    if (fallback_fmt != NULL && !has_magick_syntax) {
        size_t plen = strlen(fallback_fmt) + 1 + strlen(path) + 1;
        char *prefixed = (char *) malloc(plen);
        if (prefixed) {
            snprintf(prefixed, plen, "%s:%s", fallback_fmt, path);
            MagickBooleanType fmt_ok = ping_only
                ? g_api.MagickPingImage(wand, prefixed)
                : g_api.MagickReadImage(wand, prefixed);
            free(prefixed);
            if (fmt_ok == MAGICK_TRUE) {
                set_last_error(NULL);
                if (g_api.MagickClearException) g_api.MagickClearException(wand);
                return MAGICK_TRUE;
            }
            if (g_api.MagickClearException) g_api.MagickClearException(wand);
        }
    }

    /* Preserve the clearer native error (first error if NoDecodeDelegateForThisImageFormat, else blob error). */
    if (first_err[0] != '\0' && strstr(first_err, "NoDecodeDelegateForThisImageFormat") != NULL) {
        set_last_error(first_err);
    } else if (blob_err[0] != '\0') {
        set_last_error(blob_err);
    } else if (first_err[0] != '\0') {
        set_last_error(first_err);
    }
    return MAGICK_FALSE;
}

static jobject create_argb8888_bitmap(JNIEnv *env, int width, int height) {
    if (!g_bridge_cls || !g_create_bitmap_mid || width <= 0 || height <= 0) {
        return NULL;
    }
    jobject bmp = (*env)->CallStaticObjectMethod(env, g_bridge_cls, g_create_bitmap_mid, (jint) width, (jint) height);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        return NULL;
    }
    return bmp;
}

static void premultiply_rgba_inplace(uint8_t *rgba, size_t pixel_count) {
    for (size_t i = 0; i < pixel_count; i++) {
        uint8_t *p = rgba + (i * 4);
        uint32_t a = p[3];
        if (a == 0) {
            p[0] = 0;
            p[1] = 0;
            p[2] = 0;
        } else if (a < 255) {
            p[0] = (uint8_t) ((p[0] * a + 127) / 255);
            p[1] = (uint8_t) ((p[1] * a + 127) / 255);
            p[2] = (uint8_t) ((p[2] * a + 127) / 255);
        }
    }
}

static void unpremultiply_rgba_copy(const uint8_t *src, uint8_t *dst, size_t pixel_count) {
    for (size_t i = 0; i < pixel_count; i++) {
        const uint8_t *s = src + (i * 4);
        uint8_t *d = dst + (i * 4);
        uint32_t a = s[3];
        if (a == 0) {
            d[0] = 0;
            d[1] = 0;
            d[2] = 0;
            d[3] = 0;
        } else if (a == 255) {
            d[0] = s[0];
            d[1] = s[1];
            d[2] = s[2];
            d[3] = 255;
        } else {
            uint32_t r = ((uint32_t) s[0] * 255u + (a / 2u)) / a;
            uint32_t g = ((uint32_t) s[1] * 255u + (a / 2u)) / a;
            uint32_t b = ((uint32_t) s[2] * 255u + (a / 2u)) / a;
            d[0] = (uint8_t) (r > 255u ? 255u : r);
            d[1] = (uint8_t) (g > 255u ? 255u : g);
            d[2] = (uint8_t) (b > 255u ? 255u : b);
            d[3] = (uint8_t) a;
        }
    }
}

static uint8_t clamp_u8(double v) {
    if (v <= 0.0) return 0;
    if (v >= 255.0) return 255;
    return (uint8_t) (v + 0.5);
}

static void apply_rgb_tint_matrix_inplace(uint8_t *rgba, size_t pixel_count, double rm, double gm, double bm, double ra, double ga, double ba) {
    for (size_t i = 0; i < pixel_count; i++) {
        uint8_t *p = rgba + (i * 4);
        p[0] = clamp_u8((double) p[0] * rm + ra);
        p[1] = clamp_u8((double) p[1] * gm + ga);
        p[2] = clamp_u8((double) p[2] * bm + ba);
    }
}

static int format_lacks_alpha(const char *fmt_or_path) {
    if (!fmt_or_path) return 0;
    const char *dot = strrchr(fmt_or_path, '.');
    const char *ext = dot ? (dot + 1) : fmt_or_path;
    return strcasecmp(ext, "jpg") == 0 ||
           strcasecmp(ext, "jpeg") == 0 ||
           strcasecmp(ext, "jpe") == 0 ||
           strcasecmp(ext, "jfif") == 0 ||
           strcasecmp(ext, "bmp") == 0 ||
           strcasecmp(ext, "dib") == 0 ||
           strcasecmp(ext, "pcx") == 0 ||
           strcasecmp(ext, "ppm") == 0 ||
           strcasecmp(ext, "pgm") == 0 ||
           strcasecmp(ext, "pbm") == 0 ||
           strcasecmp(ext, "pnm") == 0 ||
           strcasecmp(ext, "wbmp") == 0 ||
           strcasecmp(ext, "pdf") == 0;
}

static int flatten_if_opaque_format(MagickWand *wand, const char *fmt_or_path) {
    if (!format_lacks_alpha(fmt_or_path)) return 1;
    if (!g_api.MagickGetImageAlphaChannel(wand)) return 1;
    PixelWand *white = g_api.NewPixelWand();
    if (!white) return 0;
    g_api.PixelSetColor(white, "#FFFFFF");
    g_api.MagickSetImageBackgroundColor(wand, white);
    g_api.MagickSetImageAlphaChannel(wand, IM_REMOVE_ALPHA_CHANNEL);
    g_api.DestroyPixelWand(white);
    return 1;
}

static int wand_import_bitmap(JNIEnv *env, MagickWand *wand, jobject bitmap) {
    AndroidBitmapInfo info;
    if (AndroidBitmap_getInfo(env, bitmap, &info) < 0) return 0;
    if (info.format != ANDROID_BITMAP_FORMAT_RGBA_8888 || info.width == 0 || info.height == 0) return 0;

    void *locked = NULL;
    if (AndroidBitmap_lockPixels(env, bitmap, &locked) < 0 || !locked) return 0;

    size_t w = info.width;
    size_t h = info.height;
    size_t pixel_count = w * h;
    size_t buf_bytes = pixel_count * 4;

    uint8_t *straight = (uint8_t *) malloc(buf_bytes);
    if (!straight) {
        AndroidBitmap_unlockPixels(env, bitmap);
        return 0;
    }

    if (info.stride == w * 4) {
        unpremultiply_rgba_copy((const uint8_t *) locked, straight, pixel_count);
    } else {
        const uint8_t *src_bytes = (const uint8_t *) locked;
        for (size_t row = 0; row < h; row++) {
            unpremultiply_rgba_copy(src_bytes + row * info.stride, straight + row * (w * 4), w);
        }
    }
    AndroidBitmap_unlockPixels(env, bitmap);

    MagickBooleanType ok = g_api.MagickConstituteImage(wand, w, h, "RGBA", IM_CHAR_PIXEL, straight);
    free(straight);
    return ok == MAGICK_TRUE;
}

static jobject wand_export_bitmap(JNIEnv *env, MagickWand *wand) {
    if (g_api.MagickGetImageColorspace(wand) != IM_SRGB_COLORSPACE) {
        g_api.MagickTransformImageColorspace(wand, IM_SRGB_COLORSPACE);
    }
    size_t w = g_api.MagickGetImageWidth(wand);
    size_t h = g_api.MagickGetImageHeight(wand);
    if (w == 0 || h == 0 || w > 32768 || h > 32768) {
        return NULL;
    }
    /* Guard against overflow/OOM for giant images (> 64 MP on Android heap) */
    if ((uint64_t) w * (uint64_t) h > 64ULL * 1024ULL * 1024ULL) {
        double scale = sqrt((double) (64ULL * 1024ULL * 1024ULL) / ((double) w * (double) h));
        size_t nw = (size_t) (w * scale);
        size_t nh = (size_t) (h * scale);
        if (nw < 1) nw = 1;
        if (nh < 1) nh = 1;
        g_api.MagickResizeImage(wand, nw, nh, IM_LANCZOS_FILTER);
        w = g_api.MagickGetImageWidth(wand);
        h = g_api.MagickGetImageHeight(wand);
        if (w == 0 || h == 0 || w > 32768 || h > 32768) {
            return NULL;
        }
    }

    jobject bmp = create_argb8888_bitmap(env, (int) w, (int) h);
    if (!bmp) return NULL;

    AndroidBitmapInfo info;
    if (AndroidBitmap_getInfo(env, bmp, &info) < 0 || info.format != ANDROID_BITMAP_FORMAT_RGBA_8888) {
        return NULL;
    }

    void *locked = NULL;
    if (AndroidBitmap_lockPixels(env, bmp, &locked) < 0 || !locked) return NULL;

    MagickBooleanType ok = MAGICK_FALSE;
    if (info.stride == w * 4) {
        ok = g_api.MagickExportImagePixels(wand, 0, 0, w, h, "RGBA", IM_CHAR_PIXEL, locked);
        if (ok == MAGICK_TRUE && g_api.MagickGetImageAlphaChannel(wand)) {
            premultiply_rgba_inplace((uint8_t *) locked, w * h);
        }
    } else {
        uint8_t *tmp = (uint8_t *) malloc(w * h * 4);
        if (tmp) {
            ok = g_api.MagickExportImagePixels(wand, 0, 0, w, h, "RGBA", IM_CHAR_PIXEL, tmp);
            if (ok == MAGICK_TRUE) {
                if (g_api.MagickGetImageAlphaChannel(wand)) {
                    premultiply_rgba_inplace(tmp, w * h);
                }
                uint8_t *dst_bytes = (uint8_t *) locked;
                for (size_t row = 0; row < h; row++) {
                    memcpy(dst_bytes + row * info.stride, tmp + row * (w * 4), w * 4);
                }
            }
            free(tmp);
        }
    }

    AndroidBitmap_unlockPixels(env, bmp);
    return (ok == MAGICK_TRUE) ? bmp : NULL;
}

static const char *colorspace_name(int cs) {
    switch (cs) {
        case 1: return "CMY";
        case 2: return "CMYK";
        case 3: return "Grayscale";
        case 11: return "Lab";
        case 21: return "RGB";
        case 22: return "scRGB";
        case 23: return "sRGB";
        case 26: return "XYZ";
        case 27: return "YCbCr";
        case 32: return "YUV";
        case 33: return "LinearGray";
        case 35: return "DisplayP3";
        default: return "Unknown";
    }
}

JNIEXPORT jboolean JNICALL
Java_com_techflyers_prism_plugin_magick_MagickNativeBridge_nativeIsStaticLinked(
    JNIEnv *env,
    jclass clazz
) {
#ifdef PRISM_MAGICK_STATIC_LINK
    return JNI_TRUE;
#else
    return JNI_FALSE;
#endif
}

JNIEXPORT jstring JNICALL
Java_com_techflyers_prism_plugin_magick_MagickNativeBridge_nativeInit(
    JNIEnv *env,
    jclass clazz,
    jstring jWandPath,
    jstring jCorePath,
    jstring jTmpDir,
    jstring jConfigDir
) {
    pthread_mutex_lock(&g_init_mutex);
    if (g_api.initialized) {
        pthread_mutex_unlock(&g_init_mutex);
        return NULL;
    }

    const char *wand_path = (*env)->GetStringUTFChars(env, jWandPath, NULL);
    const char *core_path = (*env)->GetStringUTFChars(env, jCorePath, NULL);
    const char *tmp_dir   = (*env)->GetStringUTFChars(env, jTmpDir, NULL);
    const char *cfg_dir   = (*env)->GetStringUTFChars(env, jConfigDir, NULL);

    if (!wand_path || !core_path || !tmp_dir || !cfg_dir) {
        if (wand_path) (*env)->ReleaseStringUTFChars(env, jWandPath, wand_path);
        if (core_path) (*env)->ReleaseStringUTFChars(env, jCorePath, core_path);
        if (tmp_dir) (*env)->ReleaseStringUTFChars(env, jTmpDir, tmp_dir);
        if (cfg_dir) (*env)->ReleaseStringUTFChars(env, jConfigDir, cfg_dir);
        pthread_mutex_unlock(&g_init_mutex);
        return make_jstring(env, "Invalid initialization arguments");
    }

    setenv("MAGICK_TEMPORARY_PATH", tmp_dir, 1);
    setenv("TMPDIR", tmp_dir, 1);
    setenv("MAGICK_CONFIGURE_PATH", cfg_dir, 1);
#ifndef PRISM_MAGICK_STATIC_LINK
    setenv("OMP_NUM_THREADS", "2", 1);
#endif

#ifndef PRISM_MAGICK_STATIC_LINK
    void *core = dlopen(core_path, RTLD_NOW);
    void *wand = dlopen(wand_path, RTLD_NOW);
#endif

    (*env)->ReleaseStringUTFChars(env, jWandPath, wand_path);
    (*env)->ReleaseStringUTFChars(env, jCorePath, core_path);
    (*env)->ReleaseStringUTFChars(env, jTmpDir, tmp_dir);
    (*env)->ReleaseStringUTFChars(env, jConfigDir, cfg_dir);

#ifdef PRISM_MAGICK_STATIC_LINK
    g_api.core_handle = NULL;
    g_api.wand_handle = NULL;
    g_api.MagickWandGenesis = MagickWandGenesis;
    g_api.MagickWandTerminus = MagickWandTerminus;
    g_api.NewMagickWand = NewMagickWand;
    g_api.DestroyMagickWand = DestroyMagickWand;
    g_api.NewPixelWand = NewPixelWand;
    g_api.DestroyPixelWand = DestroyPixelWand;
    g_api.PixelSetColor = PixelSetColor;
    g_api.NewDrawingWand = NewDrawingWand;
    g_api.DestroyDrawingWand = DestroyDrawingWand;
    g_api.DrawSetStrokeColor = DrawSetStrokeColor;
    g_api.DrawSetFillColor = DrawSetFillColor;
    g_api.DrawSetStrokeWidth = DrawSetStrokeWidth;
    g_api.DrawSetStrokeLineCap = DrawSetStrokeLineCap;
    g_api.DrawSetStrokeLineJoin = DrawSetStrokeLineJoin;
    g_api.DrawPathStart = DrawPathStart;
    g_api.DrawPathMoveToAbsolute = DrawPathMoveToAbsolute;
    g_api.DrawPathLineToAbsolute = DrawPathLineToAbsolute;
    g_api.DrawPathFinish = DrawPathFinish;
    g_api.MagickDrawImage = MagickDrawImage;
    g_api.MagickGetException = MagickGetException;
    g_api.MagickClearException = MagickClearException;
    g_api.MagickRelinquishMemory = MagickRelinquishMemory;
    g_api.MagickGetQuantumRange = MagickGetQuantumRange;
    g_api.MagickSetResourceLimit = MagickSetResourceLimit;
    g_api.MagickSetBackgroundColor = MagickSetBackgroundColor;
    g_api.MagickSetOption = MagickSetOption;
    g_api.MagickPingImage = MagickPingImage;
    g_api.MagickPingImageBlob = MagickPingImageBlob;
    g_api.MagickReadImage = MagickReadImage;
    g_api.MagickReadImageBlob = MagickReadImageBlob;
    g_api.MagickWriteImage = MagickWriteImage;
    g_api.MagickWriteImages = MagickWriteImages;
    g_api.MagickGetNumberImages = MagickGetNumberImages;
    g_api.MagickSetIteratorIndex = MagickSetIteratorIndex;
    g_api.MagickGetImageWidth = MagickGetImageWidth;
    g_api.MagickGetImageHeight = MagickGetImageHeight;
    g_api.MagickGetImageDepth = MagickGetImageDepth;
    g_api.MagickGetImageFormat = MagickGetImageFormat;
    g_api.MagickSetImageFormat = MagickSetImageFormat;
    g_api.MagickGetImageColorspace = MagickGetImageColorspace;
    g_api.MagickTransformImageColorspace = MagickTransformImageColorspace;
    g_api.MagickGetImageAlphaChannel = MagickGetImageAlphaChannel;
    g_api.MagickSetImageAlphaChannel = MagickSetImageAlphaChannel;
    g_api.MagickSetImageBackgroundColor = MagickSetImageBackgroundColor;
    g_api.MagickSetImageCompressionQuality = MagickSetImageCompressionQuality;
    g_api.MagickSetImageDepth = MagickSetImageDepth;
    g_api.MagickResetImagePage = MagickResetImagePage;
    g_api.MagickStripImage = MagickStripImage;
    g_api.MagickAutoOrientImage = MagickAutoOrientImage;
    g_api.MagickConstituteImage = MagickConstituteImage;
    g_api.MagickImportImagePixels = MagickImportImagePixels;
    g_api.MagickExportImagePixels = MagickExportImagePixels;
    g_api.MagickCropImage = MagickCropImage;
    g_api.MagickRotateImage = MagickRotateImage;
    g_api.MagickFlipImage = MagickFlipImage;
    g_api.MagickFlopImage = MagickFlopImage;
    g_api.MagickResizeImage = MagickResizeImage;
    g_api.MagickBrightnessContrastImage = MagickBrightnessContrastImage;
    g_api.MagickModulateImage = MagickModulateImage;
    g_api.MagickSepiaToneImage = MagickSepiaToneImage;
    g_api.MagickNegateImage = MagickNegateImage;
    g_api.MagickAutoLevelImage = MagickAutoLevelImage;
    g_api.MagickAutoGammaImage = MagickAutoGammaImage;
    g_api.MagickNormalizeImage = MagickNormalizeImage;
    g_api.MagickEqualizeImage = MagickEqualizeImage;
    g_api.MagickSharpenImage = MagickSharpenImage;
    g_api.MagickGaussianBlurImage = MagickGaussianBlurImage;
    g_api.MagickOilPaintImage = MagickOilPaintImage;
    g_api.MagickCharcoalImage = MagickCharcoalImage;
    g_api.MagickSketchImage = MagickSketchImage;
    g_api.MagickEmbossImage = MagickEmbossImage;
    g_api.MagickEdgeImage = MagickEdgeImage;
    g_api.MagickVignetteImage = MagickVignetteImage;
    g_api.MagickSwirlImage = MagickSwirlImage;
    g_api.MagickSolarizeImage = MagickSolarizeImage;
    g_api.MagickPosterizeImage = MagickPosterizeImage;
    g_api.MagickQueryFormats = MagickQueryFormats;
    int ok = 1;
#else
    if (!core || !wand) {
        char err[512];
        snprintf(err, sizeof(err), "dlopen failed: %s", dlerror());
        pthread_mutex_unlock(&g_init_mutex);
        return make_jstring(env, err);
    }

    g_api.core_handle = core;
    g_api.wand_handle = wand;

    int ok = 1;
    ok &= resolve_sym(wand, "MagickWandGenesis", (void **) &g_api.MagickWandGenesis);
    ok &= resolve_sym(wand, "MagickWandTerminus", (void **) &g_api.MagickWandTerminus);
    ok &= resolve_sym(wand, "NewMagickWand", (void **) &g_api.NewMagickWand);
    ok &= resolve_sym(wand, "DestroyMagickWand", (void **) &g_api.DestroyMagickWand);
    ok &= resolve_sym(wand, "NewPixelWand", (void **) &g_api.NewPixelWand);
    ok &= resolve_sym(wand, "DestroyPixelWand", (void **) &g_api.DestroyPixelWand);
    ok &= resolve_sym(wand, "PixelSetColor", (void **) &g_api.PixelSetColor);
    ok &= resolve_sym(wand, "NewDrawingWand", (void **) &g_api.NewDrawingWand);
    ok &= resolve_sym(wand, "DestroyDrawingWand", (void **) &g_api.DestroyDrawingWand);
    ok &= resolve_sym(wand, "DrawSetStrokeColor", (void **) &g_api.DrawSetStrokeColor);
    ok &= resolve_sym(wand, "DrawSetFillColor", (void **) &g_api.DrawSetFillColor);
    ok &= resolve_sym(wand, "DrawSetStrokeWidth", (void **) &g_api.DrawSetStrokeWidth);
    ok &= resolve_sym(wand, "DrawSetStrokeLineCap", (void **) &g_api.DrawSetStrokeLineCap);
    ok &= resolve_sym(wand, "DrawSetStrokeLineJoin", (void **) &g_api.DrawSetStrokeLineJoin);
    ok &= resolve_sym(wand, "DrawPathStart", (void **) &g_api.DrawPathStart);
    ok &= resolve_sym(wand, "DrawPathMoveToAbsolute", (void **) &g_api.DrawPathMoveToAbsolute);
    ok &= resolve_sym(wand, "DrawPathLineToAbsolute", (void **) &g_api.DrawPathLineToAbsolute);
    ok &= resolve_sym(wand, "DrawPathFinish", (void **) &g_api.DrawPathFinish);
    ok &= resolve_sym(wand, "MagickDrawImage", (void **) &g_api.MagickDrawImage);
    ok &= resolve_sym(wand, "MagickGetException", (void **) &g_api.MagickGetException);
    ok &= resolve_sym(wand, "MagickClearException", (void **) &g_api.MagickClearException);
    ok &= resolve_sym(wand, "MagickRelinquishMemory", (void **) &g_api.MagickRelinquishMemory);
    ok &= resolve_sym(wand, "MagickGetQuantumRange", (void **) &g_api.MagickGetQuantumRange);
    ok &= resolve_sym(wand, "MagickSetResourceLimit", (void **) &g_api.MagickSetResourceLimit);
    ok &= resolve_sym(wand, "MagickSetBackgroundColor", (void **) &g_api.MagickSetBackgroundColor);
    ok &= resolve_sym(wand, "MagickSetOption", (void **) &g_api.MagickSetOption);
    ok &= resolve_sym(wand, "MagickPingImage", (void **) &g_api.MagickPingImage);
    ok &= resolve_sym(wand, "MagickPingImageBlob", (void **) &g_api.MagickPingImageBlob);
    ok &= resolve_sym(wand, "MagickReadImage", (void **) &g_api.MagickReadImage);
    ok &= resolve_sym(wand, "MagickReadImageBlob", (void **) &g_api.MagickReadImageBlob);
    ok &= resolve_sym(wand, "MagickWriteImage", (void **) &g_api.MagickWriteImage);
    ok &= resolve_sym(wand, "MagickWriteImages", (void **) &g_api.MagickWriteImages);
    ok &= resolve_sym(wand, "MagickGetNumberImages", (void **) &g_api.MagickGetNumberImages);
    ok &= resolve_sym(wand, "MagickSetIteratorIndex", (void **) &g_api.MagickSetIteratorIndex);
    ok &= resolve_sym(wand, "MagickGetImageWidth", (void **) &g_api.MagickGetImageWidth);
    ok &= resolve_sym(wand, "MagickGetImageHeight", (void **) &g_api.MagickGetImageHeight);
    ok &= resolve_sym(wand, "MagickGetImageDepth", (void **) &g_api.MagickGetImageDepth);
    ok &= resolve_sym(wand, "MagickGetImageFormat", (void **) &g_api.MagickGetImageFormat);
    ok &= resolve_sym(wand, "MagickSetImageFormat", (void **) &g_api.MagickSetImageFormat);
    ok &= resolve_sym(wand, "MagickGetImageColorspace", (void **) &g_api.MagickGetImageColorspace);
    ok &= resolve_sym(wand, "MagickTransformImageColorspace", (void **) &g_api.MagickTransformImageColorspace);
    ok &= resolve_sym(wand, "MagickGetImageAlphaChannel", (void **) &g_api.MagickGetImageAlphaChannel);
    ok &= resolve_sym(wand, "MagickSetImageAlphaChannel", (void **) &g_api.MagickSetImageAlphaChannel);
    ok &= resolve_sym(wand, "MagickSetImageBackgroundColor", (void **) &g_api.MagickSetImageBackgroundColor);
    ok &= resolve_sym(wand, "MagickSetImageCompressionQuality", (void **) &g_api.MagickSetImageCompressionQuality);
    ok &= resolve_sym(wand, "MagickSetImageDepth", (void **) &g_api.MagickSetImageDepth);
    ok &= resolve_sym(wand, "MagickResetImagePage", (void **) &g_api.MagickResetImagePage);
    ok &= resolve_sym(wand, "MagickStripImage", (void **) &g_api.MagickStripImage);
    ok &= resolve_sym(wand, "MagickAutoOrientImage", (void **) &g_api.MagickAutoOrientImage);
    ok &= resolve_sym(wand, "MagickConstituteImage", (void **) &g_api.MagickConstituteImage);
    ok &= resolve_sym(wand, "MagickImportImagePixels", (void **) &g_api.MagickImportImagePixels);
    ok &= resolve_sym(wand, "MagickExportImagePixels", (void **) &g_api.MagickExportImagePixels);
    ok &= resolve_sym(wand, "MagickCropImage", (void **) &g_api.MagickCropImage);
    ok &= resolve_sym(wand, "MagickRotateImage", (void **) &g_api.MagickRotateImage);
    ok &= resolve_sym(wand, "MagickFlipImage", (void **) &g_api.MagickFlipImage);
    ok &= resolve_sym(wand, "MagickFlopImage", (void **) &g_api.MagickFlopImage);
    ok &= resolve_sym(wand, "MagickResizeImage", (void **) &g_api.MagickResizeImage);
    ok &= resolve_sym(wand, "MagickBrightnessContrastImage", (void **) &g_api.MagickBrightnessContrastImage);
    ok &= resolve_sym(wand, "MagickModulateImage", (void **) &g_api.MagickModulateImage);
    ok &= resolve_sym(wand, "MagickSepiaToneImage", (void **) &g_api.MagickSepiaToneImage);
    ok &= resolve_sym(wand, "MagickNegateImage", (void **) &g_api.MagickNegateImage);
    ok &= resolve_sym(wand, "MagickAutoLevelImage", (void **) &g_api.MagickAutoLevelImage);
    ok &= resolve_sym(wand, "MagickAutoGammaImage", (void **) &g_api.MagickAutoGammaImage);
    ok &= resolve_sym(wand, "MagickNormalizeImage", (void **) &g_api.MagickNormalizeImage);
    ok &= resolve_sym(wand, "MagickEqualizeImage", (void **) &g_api.MagickEqualizeImage);
    ok &= resolve_sym(wand, "MagickSharpenImage", (void **) &g_api.MagickSharpenImage);
    ok &= resolve_sym(wand, "MagickGaussianBlurImage", (void **) &g_api.MagickGaussianBlurImage);
    ok &= resolve_sym(wand, "MagickOilPaintImage", (void **) &g_api.MagickOilPaintImage);
    ok &= resolve_sym(wand, "MagickCharcoalImage", (void **) &g_api.MagickCharcoalImage);
    ok &= resolve_sym(wand, "MagickSketchImage", (void **) &g_api.MagickSketchImage);
    ok &= resolve_sym(wand, "MagickEmbossImage", (void **) &g_api.MagickEmbossImage);
    ok &= resolve_sym(wand, "MagickEdgeImage", (void **) &g_api.MagickEdgeImage);
    ok &= resolve_sym(wand, "MagickVignetteImage", (void **) &g_api.MagickVignetteImage);
    ok &= resolve_sym(wand, "MagickSwirlImage", (void **) &g_api.MagickSwirlImage);
    ok &= resolve_sym(wand, "MagickSolarizeImage", (void **) &g_api.MagickSolarizeImage);
    ok &= resolve_sym(wand, "MagickPosterizeImage", (void **) &g_api.MagickPosterizeImage);
    ok &= resolve_sym(wand, "MagickQueryFormats", (void **) &g_api.MagickQueryFormats);
#endif

    if (!ok) {
        pthread_mutex_unlock(&g_init_mutex);
        return make_jstring(env, "Failed to resolve required MagickWand symbols");
    }

    if (g_bridge_cls == NULL) {
        jclass global_cls = (*env)->NewGlobalRef(env, clazz);
        jmethodID mid = (*env)->GetStaticMethodID(env, clazz, "createArgbBitmap", "(II)Landroid/graphics/Bitmap;");
        if (!global_cls || !mid) {
            pthread_mutex_unlock(&g_init_mutex);
            return make_jstring(env, "Failed to resolve Bitmap factory method");
        }
        g_bridge_cls = global_cls;
        g_create_bitmap_mid = mid;
    }

    g_api.MagickWandGenesis();

    /* Enforce safe mobile resource boundaries */
    g_api.MagickSetResourceLimit(IM_WIDTH_RESOURCE, 32768ULL);
    g_api.MagickSetResourceLimit(IM_HEIGHT_RESOURCE, 32768ULL);
    g_api.MagickSetResourceLimit(IM_AREA_RESOURCE, 256ULL * 1024ULL * 1024ULL);
    g_api.MagickSetResourceLimit(IM_MEMORY_RESOURCE, 256ULL * 1024ULL * 1024ULL);
    g_api.MagickSetResourceLimit(IM_MAP_RESOURCE, 256ULL * 1024ULL * 1024ULL);
    g_api.MagickSetResourceLimit(IM_DISK_RESOURCE, 1024ULL * 1024ULL * 1024ULL);
    g_api.MagickSetResourceLimit(IM_LIST_LENGTH_RESOURCE, 256ULL);
    g_api.MagickSetResourceLimit(IM_THREAD_RESOURCE, 2ULL);
    g_api.MagickSetResourceLimit(IM_TIME_RESOURCE, 60ULL);

    size_t qr = 65535;
    (void) g_api.MagickGetQuantumRange(&qr);
    /* MagickGetQuantumRange returns a static const string in .rodata; do not relinquish it. */
    g_api.quantum_range = (qr > 0) ? (double) qr : 65535.0;

    g_api.initialized = 1;
    LOGD("MagickWand initialized (quantum_range=%.0f)", g_api.quantum_range);
    pthread_mutex_unlock(&g_init_mutex);
    return NULL;
}

JNIEXPORT jstring JNICALL
Java_com_techflyers_prism_plugin_magick_MagickNativeBridge_nativeGetLastError(
    JNIEnv *env,
    jclass clazz
) {
    return g_last_error[0] != '\0' ? make_jstring(env, g_last_error) : NULL;
}

JNIEXPORT jstring JNICALL
Java_com_techflyers_prism_plugin_magick_MagickNativeBridge_nativePing(
    JNIEnv *env,
    jclass clazz,
    jstring jFilePath
) {
    if (!g_api.initialized) return make_jstring(env, "err|ImageMagick is not initialized");
    const char *path = (*env)->GetStringUTFChars(env, jFilePath, NULL);
    if (!path) return make_jstring(env, "err|Invalid path");

    pthread_mutex_lock(&g_op_mutex);
    MagickWand *wand = g_api.NewMagickWand();
    if (!wand) {
        pthread_mutex_unlock(&g_op_mutex);
        (*env)->ReleaseStringUTFChars(env, jFilePath, path);
        return make_jstring(env, "err|Out of memory");
    }

    MagickBooleanType ok = read_wand_any_format(wand, path, 1, 1);
    (*env)->ReleaseStringUTFChars(env, jFilePath, path);

    if (ok != MAGICK_TRUE) {
        char err[512] = {0};
        snprintf(err, sizeof(err), "%s", g_last_error);
        g_api.DestroyMagickWand(wand);
        pthread_mutex_unlock(&g_op_mutex);
        char resp[560];
        snprintf(resp, sizeof(resp), "err|%s", err[0] ? err : "Unsupported or unreadable image");
        return make_jstring(env, resp);
    }

    size_t frames = g_api.MagickGetNumberImages(wand);
    if (frames == 0) {
        g_api.DestroyMagickWand(wand);
        pthread_mutex_unlock(&g_op_mutex);
        return make_jstring(env, "err|No image frames found");
    }
    g_api.MagickSetIteratorIndex(wand, 0);
    size_t w = g_api.MagickGetImageWidth(wand);
    size_t h = g_api.MagickGetImageHeight(wand);
    size_t depth = g_api.MagickGetImageDepth(wand);
    int cs = g_api.MagickGetImageColorspace(wand);
    char *fmt = g_api.MagickGetImageFormat(wand);

    char resp[256];
    snprintf(
        resp,
        sizeof(resp),
        "ok|%zu|%zu|%zu|%zu|%s|%s",
        w, h, frames, depth,
        fmt ? fmt : "",
        colorspace_name(cs)
    );
    if (fmt) g_api.MagickRelinquishMemory(fmt);
    g_api.DestroyMagickWand(wand);
    pthread_mutex_unlock(&g_op_mutex);
    return make_jstring(env, resp);
}

JNIEXPORT jobject JNICALL
Java_com_techflyers_prism_plugin_magick_MagickNativeBridge_nativeDecodeToBitmap(
    JNIEnv *env,
    jclass clazz,
    jstring jFilePath,
    jint maxDimension,
    jint frameIndex,
    jintArray jOutMeta,
    jboolean allowBlobFallback
) {
    if (!g_api.initialized) return NULL;
    const char *path = (*env)->GetStringUTFChars(env, jFilePath, NULL);
    if (!path) return NULL;

    pthread_mutex_lock(&g_op_mutex);
    MagickWand *wand = g_api.NewMagickWand();
    if (!wand) {
        pthread_mutex_unlock(&g_op_mutex);
        (*env)->ReleaseStringUTFChars(env, jFilePath, path);
        return NULL;
    }

    PixelWand *bg = g_api.NewPixelWand();
    if (bg) {
        g_api.PixelSetColor(bg, "none");
        g_api.MagickSetBackgroundColor(wand, bg);
    }

    MagickBooleanType ok = read_wand_any_format(wand, path, 0, allowBlobFallback ? 1 : 0);
    (*env)->ReleaseStringUTFChars(env, jFilePath, path);

    if (ok != MAGICK_TRUE) {
        char err[512] = {0};
        snprintf(err, sizeof(err), "%s", g_last_error);
        LOGE("MagickReadImage failed: %s", err[0] ? err : "Unknown error");
        if (bg) g_api.DestroyPixelWand(bg);
        g_api.DestroyMagickWand(wand);
        pthread_mutex_unlock(&g_op_mutex);
        return NULL;
    }

    size_t count = g_api.MagickGetNumberImages(wand);
    if (count == 0) {
        set_last_error("No image frames found");
        if (bg) g_api.DestroyPixelWand(bg);
        g_api.DestroyMagickWand(wand);
        pthread_mutex_unlock(&g_op_mutex);
        return NULL;
    }
    ssize_t target_idx = 0;
    if (count > 1 && frameIndex >= 0 && (size_t) frameIndex < count) {
        target_idx = (ssize_t) frameIndex;
    }
    g_api.MagickSetIteratorIndex(wand, target_idx);

    g_api.MagickAutoOrientImage(wand);

    size_t orig_w = g_api.MagickGetImageWidth(wand);
    size_t orig_h = g_api.MagickGetImageHeight(wand);
    if (orig_w == 0 || orig_h == 0 || orig_w > 32768 || orig_h > 32768 ||
        (uint64_t) orig_w * (uint64_t) orig_h > 128ULL * 1024ULL * 1024ULL) {
        set_last_error("Image dimensions exceed safety limit");
        if (bg) g_api.DestroyPixelWand(bg);
        g_api.DestroyMagickWand(wand);
        pthread_mutex_unlock(&g_op_mutex);
        return NULL;
    }
    if (jOutMeta != NULL && (*env)->GetArrayLength(env, jOutMeta) >= 3) {
        jint meta[3] = {(jint) orig_w, (jint) orig_h, (jint) count};
        (*env)->SetIntArrayRegion(env, jOutMeta, 0, 3, meta);
    }

    if (maxDimension > 0 && (orig_w > (size_t) maxDimension || orig_h > (size_t) maxDimension)) {
        double scale = (double) maxDimension / (double) (orig_w > orig_h ? orig_w : orig_h);
        size_t nw = (size_t) (orig_w * scale);
        size_t nh = (size_t) (orig_h * scale);
        if (nw < 1) nw = 1;
        if (nh < 1) nh = 1;
        g_api.MagickResizeImage(wand, nw, nh, IM_LANCZOS_FILTER);
    }

    jobject bmp = wand_export_bitmap(env, wand);
    if (bg) g_api.DestroyPixelWand(bg);
    g_api.DestroyMagickWand(wand);
    pthread_mutex_unlock(&g_op_mutex);
    return bmp;
}

JNIEXPORT jstring JNICALL
Java_com_techflyers_prism_plugin_magick_MagickNativeBridge_nativeEncodeFromBitmap(
    JNIEnv *env,
    jclass clazz,
    jobject bitmap,
    jstring jDestPath,
    jstring jFormatHint,
    jint quality,
    jboolean stripMetadata
) {
    if (!g_api.initialized) return make_jstring(env, "ImageMagick is not initialized");
    const char *dest_path = (*env)->GetStringUTFChars(env, jDestPath, NULL);
    const char *fmt_hint  = jFormatHint ? (*env)->GetStringUTFChars(env, jFormatHint, NULL) : NULL;
    if (!dest_path) {
        if (fmt_hint) (*env)->ReleaseStringUTFChars(env, jFormatHint, fmt_hint);
        return make_jstring(env, "Invalid destination path");
    }

    pthread_mutex_lock(&g_op_mutex);
    MagickWand *wand = g_api.NewMagickWand();
    if (!wand) {
        pthread_mutex_unlock(&g_op_mutex);
        (*env)->ReleaseStringUTFChars(env, jDestPath, dest_path);
        if (fmt_hint) (*env)->ReleaseStringUTFChars(env, jFormatHint, fmt_hint);
        return make_jstring(env, "Out of memory");
    }

    if (!wand_import_bitmap(env, wand, bitmap)) {
        g_api.DestroyMagickWand(wand);
        pthread_mutex_unlock(&g_op_mutex);
        (*env)->ReleaseStringUTFChars(env, jDestPath, dest_path);
        if (fmt_hint) (*env)->ReleaseStringUTFChars(env, jFormatHint, fmt_hint);
        return make_jstring(env, "Failed to import Android bitmap pixels");
    }

    const char *fmt_check = (fmt_hint && fmt_hint[0] != '\0') ? fmt_hint : dest_path;
    if (fmt_hint && fmt_hint[0] != '\0') {
        g_api.MagickSetImageFormat(wand, fmt_hint);
    }
    flatten_if_opaque_format(wand, fmt_check);
    g_api.MagickSetImageDepth(wand, 8);
    if (quality > 0) {
        size_t q = (size_t) (quality > 100 ? 100 : quality);
        g_api.MagickSetImageCompressionQuality(wand, q);
    }
    if (stripMetadata) {
        g_api.MagickStripImage(wand);
    }

    MagickBooleanType ok = g_api.MagickWriteImage(wand, dest_path);
    char err[256] = {0};
    if (ok != MAGICK_TRUE) {
        capture_wand_error(wand, err, sizeof(err));
    }

    g_api.DestroyMagickWand(wand);
    pthread_mutex_unlock(&g_op_mutex);
    (*env)->ReleaseStringUTFChars(env, jDestPath, dest_path);
    if (fmt_hint) (*env)->ReleaseStringUTFChars(env, jFormatHint, fmt_hint);

    return (ok == MAGICK_TRUE) ? NULL : make_jstring(env, err);
}

JNIEXPORT jstring JNICALL
Java_com_techflyers_prism_plugin_magick_MagickNativeBridge_nativeConvertFile(
    JNIEnv *env,
    jclass clazz,
    jstring jSrcPath,
    jstring jDestPath,
    jstring jTargetFormat,
    jint quality,
    jint maxDimension,
    jboolean stripMetadata
) {
    if (!g_api.initialized) return make_jstring(env, "ImageMagick is not initialized");
    const char *src_path = (*env)->GetStringUTFChars(env, jSrcPath, NULL);
    const char *dst_path = (*env)->GetStringUTFChars(env, jDestPath, NULL);
    const char *fmt      = jTargetFormat ? (*env)->GetStringUTFChars(env, jTargetFormat, NULL) : NULL;

    if (!src_path || !dst_path) {
        if (src_path) (*env)->ReleaseStringUTFChars(env, jSrcPath, src_path);
        if (dst_path) (*env)->ReleaseStringUTFChars(env, jDestPath, dst_path);
        if (fmt) (*env)->ReleaseStringUTFChars(env, jTargetFormat, fmt);
        return make_jstring(env, "Invalid file paths");
    }

    pthread_mutex_lock(&g_op_mutex);
    MagickWand *wand = g_api.NewMagickWand();
    if (!wand) {
        pthread_mutex_unlock(&g_op_mutex);
        (*env)->ReleaseStringUTFChars(env, jSrcPath, src_path);
        (*env)->ReleaseStringUTFChars(env, jDestPath, dst_path);
        if (fmt) (*env)->ReleaseStringUTFChars(env, jTargetFormat, fmt);
        return make_jstring(env, "Out of memory");
    }

    PixelWand *bg = g_api.NewPixelWand();
    if (bg) {
        g_api.PixelSetColor(bg, "none");
        g_api.MagickSetBackgroundColor(wand, bg);
    }

    MagickBooleanType read_ok = read_wand_any_format(wand, src_path, 0, 1);
    (*env)->ReleaseStringUTFChars(env, jSrcPath, src_path);

    if (read_ok != MAGICK_TRUE) {
        char err[512] = {0};
        snprintf(err, sizeof(err), "%s", g_last_error);
        if (bg) g_api.DestroyPixelWand(bg);
        g_api.DestroyMagickWand(wand);
        pthread_mutex_unlock(&g_op_mutex);
        (*env)->ReleaseStringUTFChars(env, jDestPath, dst_path);
        if (fmt) (*env)->ReleaseStringUTFChars(env, jTargetFormat, fmt);
        return make_jstring(env, err[0] ? err : "ImageMagick could not decode source file");
    }

    size_t count = g_api.MagickGetNumberImages(wand);
    if (count > 0) g_api.MagickSetIteratorIndex(wand, 0);
    g_api.MagickAutoOrientImage(wand);

    if (maxDimension > 0) {
        size_t w = g_api.MagickGetImageWidth(wand);
        size_t h = g_api.MagickGetImageHeight(wand);
        if (w > (size_t) maxDimension || h > (size_t) maxDimension) {
            double scale = (double) maxDimension / (double) (w > h ? w : h);
            size_t nw = (size_t) (w * scale);
            size_t nh = (size_t) (h * scale);
            if (nw < 1) nw = 1;
            if (nh < 1) nh = 1;
            g_api.MagickResizeImage(wand, nw, nh, IM_LANCZOS_FILTER);
        }
    }

    const char *fmt_check = (fmt && fmt[0] != '\0') ? fmt : dst_path;
    if (fmt && fmt[0] != '\0') {
        g_api.MagickSetImageFormat(wand, fmt);
    }
    if (g_api.MagickGetImageColorspace(wand) != IM_SRGB_COLORSPACE &&
        strcasecmp(fmt_check, "psd") != 0 && strcasecmp(fmt_check, "tiff") != 0 && strcasecmp(fmt_check, "tif") != 0) {
        g_api.MagickTransformImageColorspace(wand, IM_SRGB_COLORSPACE);
    }
    flatten_if_opaque_format(wand, fmt_check);
    g_api.MagickSetImageDepth(wand, 8);
    if (quality > 0) {
        size_t q = (size_t) (quality > 100 ? 100 : quality);
        g_api.MagickSetImageCompressionQuality(wand, q);
    }
    if (stripMetadata) {
        g_api.MagickStripImage(wand);
    }

    MagickBooleanType write_ok = g_api.MagickWriteImage(wand, dst_path);
    char err[256] = {0};
    if (write_ok != MAGICK_TRUE) {
        capture_wand_error(wand, err, sizeof(err));
    }

    if (bg) g_api.DestroyPixelWand(bg);
    g_api.DestroyMagickWand(wand);
    pthread_mutex_unlock(&g_op_mutex);
    (*env)->ReleaseStringUTFChars(env, jDestPath, dst_path);
    if (fmt) (*env)->ReleaseStringUTFChars(env, jTargetFormat, fmt);

    return (write_ok == MAGICK_TRUE) ? NULL : make_jstring(env, err);
}

JNIEXPORT jobject JNICALL
Java_com_techflyers_prism_plugin_magick_MagickNativeBridge_nativeApplyOperation(
    JNIEnv *env,
    jclass clazz,
    jobject srcBitmap,
    jint opCode,
    jdouble arg1,
    jdouble arg2,
    jdouble arg3,
    jdouble arg4
) {
    if (!g_api.initialized) return NULL;

    pthread_mutex_lock(&g_op_mutex);
    MagickWand *wand = g_api.NewMagickWand();
    if (!wand) {
        pthread_mutex_unlock(&g_op_mutex);
        return NULL;
    }

    if (!wand_import_bitmap(env, wand, srcBitmap)) {
        g_api.DestroyMagickWand(wand);
        pthread_mutex_unlock(&g_op_mutex);
        return NULL;
    }

    MagickBooleanType ok = MAGICK_TRUE;
    switch (opCode) {
        case OP_CROP: {
            size_t cw = (size_t) (arg3 >= 1.0 ? arg3 : 1.0);
            size_t ch = (size_t) (arg4 >= 1.0 ? arg4 : 1.0);
            ssize_t cx = (ssize_t) arg1;
            ssize_t cy = (ssize_t) arg2;
            ok = g_api.MagickCropImage(wand, cw, ch, cx, cy);
            if (ok == MAGICK_TRUE) g_api.MagickResetImagePage(wand, NULL);
            break;
        }
        case OP_ROTATE: {
            PixelWand *bg = g_api.NewPixelWand();
            if (bg) g_api.PixelSetColor(bg, "none");
            ok = g_api.MagickRotateImage(wand, bg, arg1);
            if (ok == MAGICK_TRUE) g_api.MagickResetImagePage(wand, NULL);
            if (bg) g_api.DestroyPixelWand(bg);
            break;
        }
        case OP_FLIP_H:
            ok = g_api.MagickFlopImage(wand);
            break;
        case OP_FLIP_V:
            ok = g_api.MagickFlipImage(wand);
            break;
        case OP_RESIZE: {
            size_t nw = (size_t) (arg1 >= 1.0 ? arg1 : 1.0);
            size_t nh = (size_t) (arg2 >= 1.0 ? arg2 : 1.0);
            ok = g_api.MagickResizeImage(wand, nw, nh, IM_LANCZOS_FILTER);
            break;
        }
        case OP_ADJUST: {
            /* arg1 = brightness (-1..1), arg2 = contrast (0.5..2), arg3 = saturation (0..2) */
            double br = arg1 * 50.0;
            double ct = (arg2 - 1.0) * 50.0;
            if (fabs(br) > 0.01 || fabs(ct) > 0.01) {
                ok = g_api.MagickBrightnessContrastImage(wand, br, ct);
            }
            if (ok == MAGICK_TRUE && fabs(arg3 - 1.0) > 0.01) {
                double sat = arg3 * 100.0;
                if (sat < 0.0) sat = 0.0;
                ok = g_api.MagickModulateImage(wand, 100.0, sat, 100.0);
            }
            break;
        }
        case OP_FILTER: {
            int filter_id = (int) arg1;
            switch (filter_id) {
                case FILTER_ORIGINAL:
                    ok = MAGICK_TRUE;
                    break;
                case FILTER_SEPIA:
                    ok = g_api.MagickSepiaToneImage(wand, g_api.quantum_range * 0.8);
                    break;
                case FILTER_GRAYSCALE:
                    ok = g_api.MagickTransformImageColorspace(wand, IM_GRAY_COLORSPACE);
                    if (ok == MAGICK_TRUE) {
                        ok = g_api.MagickTransformImageColorspace(wand, IM_SRGB_COLORSPACE);
                    }
                    break;
                case FILTER_INVERT:
                    ok = g_api.MagickNegateImage(wand, MAGICK_FALSE);
                    break;
                case FILTER_WARM:
                case FILTER_COOL:
                case FILTER_VINTAGE: {
                    size_t w = g_api.MagickGetImageWidth(wand);
                    size_t h = g_api.MagickGetImageHeight(wand);
                    size_t count = w * h;
                    uint8_t *buf = (uint8_t *) malloc(count * 4);
                    if (!buf) {
                        ok = MAGICK_FALSE;
                        break;
                    }
                    ok = g_api.MagickExportImagePixels(wand, 0, 0, w, h, "RGBA", IM_CHAR_PIXEL, buf);
                    if (ok == MAGICK_TRUE) {
                        if (filter_id == FILTER_WARM) {
                            apply_rgb_tint_matrix_inplace(buf, count, 1.2, 1.0, 0.8, 30.0, 0.0, -20.0);
                        } else if (filter_id == FILTER_COOL) {
                            apply_rgb_tint_matrix_inplace(buf, count, 0.8, 1.0, 1.2, -20.0, 0.0, 30.0);
                        } else {
                            apply_rgb_tint_matrix_inplace(buf, count, 0.9, 0.8, 0.5, 0.0, 0.0, 0.0);
                        }
                        ok = g_api.MagickImportImagePixels(wand, 0, 0, w, h, "RGBA", IM_CHAR_PIXEL, buf);
                    }
                    free(buf);
                    break;
                }
                case FILTER_AUTO_LEVEL:
                    ok = g_api.MagickAutoLevelImage(wand);
                    break;
                case FILTER_AUTO_GAMMA:
                    ok = g_api.MagickAutoGammaImage(wand);
                    break;
                case FILTER_NORMALIZE:
                    ok = g_api.MagickNormalizeImage(wand);
                    break;
                case FILTER_EQUALIZE:
                    ok = g_api.MagickEqualizeImage(wand);
                    break;
                case FILTER_SHARPEN:
                    ok = g_api.MagickSharpenImage(wand, 0.0, 1.5);
                    break;
                case FILTER_BLUR:
                    ok = g_api.MagickGaussianBlurImage(wand, 0.0, 3.0);
                    break;
                case FILTER_OIL_PAINT:
                    ok = g_api.MagickOilPaintImage(wand, 3.0, 1.0);
                    break;
                case FILTER_CHARCOAL:
                    ok = g_api.MagickCharcoalImage(wand, 1.0, 0.5);
                    break;
                case FILTER_SKETCH:
                    ok = g_api.MagickSketchImage(wand, 0.0, 2.0, 135.0);
                    break;
                case FILTER_EMBOSS:
                    ok = g_api.MagickEmbossImage(wand, 1.0, 0.5);
                    break;
                case FILTER_EDGE:
                    ok = g_api.MagickEdgeImage(wand, 2.0);
                    break;
                case FILTER_VIGNETTE: {
                    PixelWand *blk = g_api.NewPixelWand();
                    if (blk) {
                        g_api.PixelSetColor(blk, "#000000");
                        g_api.MagickSetImageBackgroundColor(wand, blk);
                    }
                    size_t w = g_api.MagickGetImageWidth(wand);
                    size_t h = g_api.MagickGetImageHeight(wand);
                    ok = g_api.MagickVignetteImage(wand, 0.0, 25.0, (ssize_t) (w / 20), (ssize_t) (h / 20));
                    if (blk) g_api.DestroyPixelWand(blk);
                    break;
                }
                case FILTER_SWIRL:
                    ok = g_api.MagickSwirlImage(wand, 90.0, IM_BILINEAR_INTERPOLATE_PIXEL);
                    break;
                case FILTER_SOLARIZE:
                    ok = g_api.MagickSolarizeImage(wand, g_api.quantum_range * 0.5);
                    break;
                case FILTER_POSTERIZE:
                    ok = g_api.MagickPosterizeImage(wand, 6, IM_FLOYD_STEINBERG_DITHER);
                    break;
                default:
                    break;
            }
            break;
        }
        default:
            ok = MAGICK_FALSE;
            break;
    }

    jobject result = (ok == MAGICK_TRUE) ? wand_export_bitmap(env, wand) : NULL;
    g_api.DestroyMagickWand(wand);
    pthread_mutex_unlock(&g_op_mutex);
    return result;
}

JNIEXPORT jobject JNICALL
Java_com_techflyers_prism_plugin_magick_MagickNativeBridge_nativeDrawStrokes(
    JNIEnv *env,
    jclass clazz,
    jobject srcBitmap,
    jintArray jPathCounts,
    jfloatArray jPointsXY,
    jintArray jColorsArgb,
    jfloatArray jStrokeWidths
) {
    if (!g_api.initialized) return NULL;
    pthread_mutex_lock(&g_op_mutex);
    MagickWand *wand = g_api.NewMagickWand();
    if (!wand) {
        pthread_mutex_unlock(&g_op_mutex);
        return NULL;
    }

    if (!wand_import_bitmap(env, wand, srcBitmap)) {
        g_api.DestroyMagickWand(wand);
        pthread_mutex_unlock(&g_op_mutex);
        return NULL;
    }

    jsize num_paths = (*env)->GetArrayLength(env, jPathCounts);
    jsize total_pts_coords = (*env)->GetArrayLength(env, jPointsXY);
    size_t total_pts = (size_t) (total_pts_coords / 2);
    jint *counts = (*env)->GetIntArrayElements(env, jPathCounts, NULL);
    jfloat *pts = (*env)->GetFloatArrayElements(env, jPointsXY, NULL);
    jint *colors = (*env)->GetIntArrayElements(env, jColorsArgb, NULL);
    jfloat *widths = (*env)->GetFloatArrayElements(env, jStrokeWidths, NULL);

    DrawingWand *dw = g_api.NewDrawingWand();
    PixelWand *stroke_pw = g_api.NewPixelWand();
    PixelWand *fill_pw = g_api.NewPixelWand();
    if (fill_pw) g_api.PixelSetColor(fill_pw, "none");

    MagickBooleanType ok = MAGICK_TRUE;
    if (dw && stroke_pw && fill_pw && counts && pts && colors && widths) {
        g_api.DrawSetFillColor(dw, fill_pw);
        g_api.DrawSetStrokeLineCap(dw, IM_ROUND_CAP);
        g_api.DrawSetStrokeLineJoin(dw, IM_ROUND_JOIN);

        size_t pt_offset = 0;
        for (jsize i = 0; i < num_paths; i++) {
            int n = counts[i];
            if (n <= 0 || pt_offset + (size_t) n > total_pts) {
                if (n > 0) pt_offset += (size_t) n;
                continue;
            }
            if (n < 2) {
                pt_offset += (size_t) n;
                continue;
            }
            uint32_t argb = (uint32_t) colors[i];
            uint32_t a = (argb >> 24) & 0xFFu;
            uint32_t r = (argb >> 16) & 0xFFu;
            uint32_t g = (argb >> 8) & 0xFFu;
            uint32_t b = argb & 0xFFu;
            char color_buf[64];
            snprintf(color_buf, sizeof(color_buf), "rgba(%u,%u,%u,%.4f)", r, g, b, (double) a / 255.0);
            g_api.PixelSetColor(stroke_pw, color_buf);
            g_api.DrawSetStrokeColor(dw, stroke_pw);
            g_api.DrawSetStrokeWidth(dw, (double) widths[i]);

            g_api.DrawPathStart(dw);
            g_api.DrawPathMoveToAbsolute(dw, (double) pts[pt_offset * 2], (double) pts[pt_offset * 2 + 1]);
            for (int k = 1; k < n; k++) {
                size_t idx = (pt_offset + (size_t) k) * 2;
                g_api.DrawPathLineToAbsolute(dw, (double) pts[idx], (double) pts[idx + 1]);
            }
            g_api.DrawPathFinish(dw);
            pt_offset += (size_t) n;
        }
        ok = g_api.MagickDrawImage(wand, dw);
    } else {
        ok = MAGICK_FALSE;
    }

    if (dw) g_api.DestroyDrawingWand(dw);
    if (stroke_pw) g_api.DestroyPixelWand(stroke_pw);
    if (fill_pw) g_api.DestroyPixelWand(fill_pw);
    if (counts) (*env)->ReleaseIntArrayElements(env, jPathCounts, counts, JNI_ABORT);
    if (pts) (*env)->ReleaseFloatArrayElements(env, jPointsXY, pts, JNI_ABORT);
    if (colors) (*env)->ReleaseIntArrayElements(env, jColorsArgb, colors, JNI_ABORT);
    if (widths) (*env)->ReleaseFloatArrayElements(env, jStrokeWidths, widths, JNI_ABORT);

    jobject result = (ok == MAGICK_TRUE) ? wand_export_bitmap(env, wand) : NULL;
    g_api.DestroyMagickWand(wand);
    pthread_mutex_unlock(&g_op_mutex);
    return result;
}
