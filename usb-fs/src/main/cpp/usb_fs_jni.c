#include "config.h"
#include <jni.h>
#include <stdlib.h>
#include <string.h>
#include <stdio.h>
#include <errno.h>
#include <pthread.h>
#include <time.h>
#include <sys/stat.h>
#include <android/log.h>

#include "usb_block_cache.h"
#include "usb_ntfs_io.h"
#include "usb_fat_diskio.h"

#include "types.h"
#include "volume.h"
#include "inode.h"
#include "attrib.h"
#include "dir.h"
#include "unistr.h"
#include "ntfstime.h"
#include "cache.h"
#include "misc.h"

#include "fatfs/ff.h"

#define LOG_TAG "UsbFsJni"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

#define FS_TYPE_NTFS 1
#define FS_TYPE_FAT 2

typedef struct {
    int fs_type;
    int read_only;
    pthread_mutex_t lock;
    UsbBlockCache *cache;
    /* NTFS */
    ntfs_volume *ntfs_vol;
    /* FatFs */
    BYTE fat_pdrv;
    FATFS *fat_fs;
    char fat_prefix[4];
} UsbFsVolume;

static pthread_mutex_t g_slot_lock = PTHREAD_MUTEX_INITIALIZER;
static int g_fat_slot_used[FF_VOLUMES];

static int alloc_fat_slot(void) {
    pthread_mutex_lock(&g_slot_lock);
    int found = -1;
    for (int i = 0; i < FF_VOLUMES; i++) {
        if (!g_fat_slot_used[i]) {
            g_fat_slot_used[i] = 1;
            found = i;
            break;
        }
    }
    pthread_mutex_unlock(&g_slot_lock);
    return found;
}

static void free_fat_slot(int slot) {
    if (slot < 0 || slot >= FF_VOLUMES) return;
    pthread_mutex_lock(&g_slot_lock);
    g_fat_slot_used[slot] = 0;
    pthread_mutex_unlock(&g_slot_lock);
}

static int64_t timespec_to_millis(struct timespec ts) {
    if (ts.tv_sec < 0) return 0;
    return (int64_t)ts.tv_sec * 1000LL + (int64_t)(ts.tv_nsec / 1000000LL);
}

static int64_t fat_datetime_to_millis(WORD fdate, WORD ftime) {
    if (fdate == 0 && ftime == 0) return 0;
    struct tm t;
    memset(&t, 0, sizeof(t));
    t.tm_year = ((fdate >> 9) & 0x7F) + 80;
    t.tm_mon = ((fdate >> 5) & 0x0F) - 1;
    t.tm_mday = fdate & 0x1F;
    t.tm_hour = (ftime >> 11) & 0x1F;
    t.tm_min = (ftime >> 5) & 0x3F;
    t.tm_sec = (ftime & 0x1F) * 2;
    t.tm_isdst = -1;
    time_t epoch = mktime(&t);
    if (epoch <= 0) return 0;
    return (int64_t)epoch * 1000LL;
}

static void make_fat_path(const UsbFsVolume *vol, const char *rel, char *out, size_t out_sz) {
    if (!rel || rel[0] == '\0' || strcmp(rel, "/") == 0) {
        snprintf(out, out_sz, "%s/", vol->fat_prefix);
    } else if (rel[0] == '/') {
        snprintf(out, out_sz, "%s%s", vol->fat_prefix, rel);
    } else {
        snprintf(out, out_sz, "%s/%s", vol->fat_prefix, rel);
    }
}

static int neg_errno(void) {
    return errno != 0 ? -errno : -EIO;
}

static int fat_error_to_errno(FRESULT fr) {
    switch (fr) {
        case FR_OK: return 0;
        case FR_NO_FILE:
        case FR_NO_PATH: return -ENOENT;
        case FR_INVALID_NAME: return -EINVAL;
        case FR_DENIED: return -EACCES;
        case FR_EXIST: return -EEXIST;
        case FR_WRITE_PROTECTED: return -EROFS;
        case FR_NOT_ENOUGH_CORE: return -ENOMEM;
        case FR_TOO_MANY_OPEN_FILES: return -EMFILE;
        default: return -EIO;
    }
}

/* Convert standard UTF-8 (including 4-byte supplementary characters / emoji)
 * to a Java String via UTF-16, avoiding JNI NewStringUTF's Modified UTF-8 crash. */
static jstring utf8_to_jstring(JNIEnv *env, const char *utf8) {
    if (!utf8) return NULL;
    size_t byte_len = strlen(utf8);
    if (byte_len == 0) {
        return (*env)->NewString(env, NULL, 0);
    }
    jchar *buf = (jchar *)malloc((byte_len + 1) * sizeof(jchar));
    if (!buf) return NULL;

    size_t out_len = 0;
    const unsigned char *p = (const unsigned char *)utf8;
    const unsigned char *end = p + byte_len;

    while (p < end) {
        uint32_t cp = 0;
        unsigned char c = *p++;
        if (c < 0x80) {
            cp = c;
        } else if ((c & 0xE0) == 0xC0 && p < end && (p[0] & 0xC0) == 0x80) {
            cp = ((uint32_t)(c & 0x1F) << 6) | (uint32_t)(p[0] & 0x3F);
            p += 1;
            if (cp < 0x80) cp = 0xFFFD;
        } else if ((c & 0xF0) == 0xE0 && p + 1 < end &&
                   (p[0] & 0xC0) == 0x80 && (p[1] & 0xC0) == 0x80) {
            cp = ((uint32_t)(c & 0x0F) << 12) |
                 ((uint32_t)(p[0] & 0x3F) << 6) |
                 (uint32_t)(p[1] & 0x3F);
            p += 2;
            if (cp < 0x800 || (cp >= 0xD800 && cp <= 0xDFFF)) cp = 0xFFFD;
        } else if ((c & 0xF8) == 0xF0 && p + 2 < end &&
                   (p[0] & 0xC0) == 0x80 && (p[1] & 0xC0) == 0x80 && (p[2] & 0xC0) == 0x80) {
            cp = ((uint32_t)(c & 0x07) << 18) |
                 ((uint32_t)(p[0] & 0x3F) << 12) |
                 ((uint32_t)(p[1] & 0x3F) << 6) |
                 (uint32_t)(p[2] & 0x3F);
            p += 3;
            if (cp < 0x10000 || cp > 0x10FFFF) cp = 0xFFFD;
        } else {
            cp = 0xFFFD;
        }

        if (cp <= 0xFFFF) {
            buf[out_len++] = (jchar)cp;
        } else {
            cp -= 0x10000;
            buf[out_len++] = (jchar)(0xD800 + (cp >> 10));
            buf[out_len++] = (jchar)(0xDC00 + (cp & 0x3FF));
        }
    }

    jstring res = (*env)->NewString(env, buf, (jsize)out_len);
    free(buf);
    return res;
}

/* ─── Mount / Unmount / Volume Info ───────────────────────────────────────── */

JNIEXPORT jlong JNICALL
Java_com_techflyers_usbfs_UsbFsNative_nativeMountNtfs(
    JNIEnv *env,
    jclass clazz,
    jobject blockDevice,
    jint sectorSize,
    jlong totalSectors,
    jboolean readOnly
) {
    if (!blockDevice || sectorSize <= 0 || totalSectors <= 0) return 0;

    UsbBlockCache *cache = usb_block_cache_create(
        env, blockDevice, (uint32_t)sectorSize, (uint64_t)totalSectors
    );
    if (!cache) return 0;

    struct ntfs_device *dev = ntfs_device_alloc("usb_ntfs", 0, &usb_ntfs_device_ops, cache);
    if (!dev) {
        usb_block_cache_destroy(env, cache);
        return 0;
    }

    ntfs_mount_flags flags = readOnly
        ? NTFS_MNT_RDONLY
        : (NTFS_MNT_MAY_RDONLY | NTFS_MNT_RECOVER);

    ntfs_volume *vol = ntfs_device_mount(dev, flags);
    if (!vol && !readOnly) {
        // Retry strictly read-only if recovery/rw failed (e.g. dirty journal)
        ntfs_device_free(dev);
        dev = ntfs_device_alloc("usb_ntfs", 0, &usb_ntfs_device_ops, cache);
        if (dev) {
            vol = ntfs_device_mount(dev, NTFS_MNT_RDONLY);
        }
    }

    if (!vol) {
        LOGE("ntfs_device_mount failed: errno=%d (%s)", errno, strerror(errno));
        if (dev) ntfs_device_free(dev);
        usb_block_cache_destroy(env, cache);
        return 0;
    }

    ntfs_create_lru_caches(vol);

    UsbFsVolume *handle = (UsbFsVolume *)calloc(1, sizeof(UsbFsVolume));
    if (!handle) {
        ntfs_umount(vol, TRUE);
        usb_block_cache_destroy(env, cache);
        return 0;
    }
    handle->fs_type = FS_TYPE_NTFS;
    handle->read_only = NVolReadOnly(vol) ? 1 : 0;
    handle->cache = cache;
    handle->ntfs_vol = vol;
    pthread_mutex_init(&handle->lock, NULL);

    LOGI("Mounted NTFS volume: label='%s' readOnly=%d clusters=%lld",
         vol->vol_name ? vol->vol_name : "", handle->read_only, (long long)vol->nr_clusters);

    return (jlong)(intptr_t)handle;
}

JNIEXPORT jlong JNICALL
Java_com_techflyers_usbfs_UsbFsNative_nativeMountFat(
    JNIEnv *env,
    jclass clazz,
    jobject blockDevice,
    jint sectorSize,
    jlong totalSectors,
    jboolean readOnly
) {
    if (!blockDevice || sectorSize <= 0 || totalSectors <= 0) return 0;

    int slot = alloc_fat_slot();
    if (slot < 0) {
        LOGE("No free FatFs volume slots");
        return 0;
    }

    UsbBlockCache *cache = usb_block_cache_create(
        env, blockDevice, (uint32_t)sectorSize, (uint64_t)totalSectors
    );
    if (!cache) {
        free_fat_slot(slot);
        return 0;
    }

    FATFS *fs = (FATFS *)calloc(1, sizeof(FATFS));
    if (!fs) {
        usb_block_cache_destroy(env, cache);
        free_fat_slot(slot);
        return 0;
    }

    UsbFsVolume *handle = (UsbFsVolume *)calloc(1, sizeof(UsbFsVolume));
    if (!handle) {
        free(fs);
        usb_block_cache_destroy(env, cache);
        free_fat_slot(slot);
        return 0;
    }

    handle->fs_type = FS_TYPE_FAT;
    handle->read_only = readOnly ? 1 : 0;
    handle->cache = cache;
    handle->fat_pdrv = (BYTE)slot;
    handle->fat_fs = fs;
    snprintf(handle->fat_prefix, sizeof(handle->fat_prefix), "%d:", slot);
    pthread_mutex_init(&handle->lock, NULL);

    usb_fat_bind_slot((BYTE)slot, cache, handle->read_only);
    FRESULT fr = f_mount(fs, handle->fat_prefix, 1);
    if (fr != FR_OK) {
        LOGE("f_mount(%s) failed: fr=%d", handle->fat_prefix, (int)fr);
        usb_fat_unbind_slot((BYTE)slot);
        pthread_mutex_destroy(&handle->lock);
        free(handle);
        free(fs);
        usb_block_cache_destroy(env, cache);
        free_fat_slot(slot);
        return 0;
    }

    LOGI("Mounted FatFs volume on slot %d (fs_type=%d)", slot, (int)fs->fs_type);
    return (jlong)(intptr_t)handle;
}

JNIEXPORT void JNICALL
Java_com_techflyers_usbfs_UsbFsNative_nativeUnmount(
    JNIEnv *env,
    jclass clazz,
    jlong handlePtr
) {
    UsbFsVolume *vol = (UsbFsVolume *)(intptr_t)handlePtr;
    if (!vol) return;

    pthread_mutex_lock(&vol->lock);
    vol->cache->env = env;

    if (vol->fs_type == FS_TYPE_NTFS && vol->ntfs_vol) {
        ntfs_umount(vol->ntfs_vol, TRUE);
        vol->ntfs_vol = NULL;
    } else if (vol->fs_type == FS_TYPE_FAT && vol->fat_fs) {
        f_mount(NULL, vol->fat_prefix, 0);
        usb_fat_unbind_slot(vol->fat_pdrv);
        free_fat_slot((int)vol->fat_pdrv);
        free(vol->fat_fs);
        vol->fat_fs = NULL;
    }

    usb_block_cache_destroy(env, vol->cache);
    vol->cache = NULL;
    pthread_mutex_unlock(&vol->lock);
    pthread_mutex_destroy(&vol->lock);
    free(vol);
}

JNIEXPORT jobject JNICALL
Java_com_techflyers_usbfs_UsbFsNative_nativeGetVolumeInfo(
    JNIEnv *env,
    jclass clazz,
    jlong handlePtr
) {
    UsbFsVolume *vol = (UsbFsVolume *)(intptr_t)handlePtr;
    if (!vol) return NULL;

    pthread_mutex_lock(&vol->lock);
    vol->cache->env = env;

    char label[256] = {0};
    char fs_name[32] = {0};
    int64_t total_bytes = 0;
    int64_t free_bytes = 0;
    jboolean read_only = vol->read_only ? JNI_TRUE : JNI_FALSE;

    if (vol->fs_type == FS_TYPE_NTFS && vol->ntfs_vol) {
        ntfs_volume *nv = vol->ntfs_vol;
        snprintf(fs_name, sizeof(fs_name), "NTFS");
        if (nv->vol_name && nv->vol_name[0]) {
            snprintf(label, sizeof(label), "%s", nv->vol_name);
        }
        total_bytes = (int64_t)nv->nr_clusters * (int64_t)nv->cluster_size;
        if (ntfs_volume_get_free_space(nv) == 0) {
            free_bytes = (int64_t)nv->free_clusters * (int64_t)nv->cluster_size;
        }
    } else if (vol->fs_type == FS_TYPE_FAT && vol->fat_fs) {
        FATFS *fs = vol->fat_fs;
        switch (fs->fs_type) {
            case FS_FAT12: snprintf(fs_name, sizeof(fs_name), "FAT12"); break;
            case FS_FAT16: snprintf(fs_name, sizeof(fs_name), "FAT16"); break;
            case FS_FAT32: snprintf(fs_name, sizeof(fs_name), "FAT32"); break;
            case FS_EXFAT: snprintf(fs_name, sizeof(fs_name), "exFAT"); break;
            default: snprintf(fs_name, sizeof(fs_name), "FAT"); break;
        }
        DWORD vsn = 0;
        f_getlabel(vol->fat_prefix, label, &vsn);
        DWORD fre_clust = 0;
        FATFS *out_fs = NULL;
        if (f_getfree(vol->fat_prefix, &fre_clust, &out_fs) == FR_OK && out_fs) {
            uint64_t sector_bytes = vol->cache->sector_size;
            uint64_t tot_sec = (uint64_t)(out_fs->n_fatent - 2) * (uint64_t)out_fs->csize;
            uint64_t fre_sec = (uint64_t)fre_clust * (uint64_t)out_fs->csize;
            total_bytes = (int64_t)(tot_sec * sector_bytes);
            free_bytes = (int64_t)(fre_sec * sector_bytes);
        }
    }

    pthread_mutex_unlock(&vol->lock);

    jclass infoCls = (*env)->FindClass(env, "com/techflyers/usbfs/UsbVolumeInfo");
    if (!infoCls) return NULL;
    jmethodID ctor = (*env)->GetMethodID(
        env, infoCls, "<init>", "(Ljava/lang/String;Ljava/lang/String;JJZ)V"
    );
    if (!ctor) {
        (*env)->DeleteLocalRef(env, infoCls);
        return NULL;
    }
    jstring jLabel = utf8_to_jstring(env, label);
    jstring jFs = utf8_to_jstring(env, fs_name);
    jobject result = (*env)->NewObject(
        env, infoCls, ctor, jLabel, jFs, (jlong)total_bytes, (jlong)free_bytes, read_only
    );
    (*env)->DeleteLocalRef(env, jLabel);
    (*env)->DeleteLocalRef(env, jFs);
    (*env)->DeleteLocalRef(env, infoCls);
    return result;
}

/* ─── Directory Listing ───────────────────────────────────────────────────── */

typedef struct {
    ntfs_volume *vol;
    JNIEnv *env;
    jobject listObj;
    jmethodID addMid;
    jclass entryCls;
    jmethodID entryCtor;
} NtfsListCtx;

static int ntfs_list_filler(
    void *dirent,
    const ntfschar *name,
    const int name_len,
    const int name_type,
    const s64 pos,
    const MFT_REF mref,
    const unsigned dt_type
) {
    NtfsListCtx *lctx = (NtfsListCtx *)dirent;
    if (name_type == FILE_NAME_DOS) return 0;

    u64 mft_num = MREF(mref);
    if (mft_num < FILE_first_user && mft_num != FILE_root) {
        return 0; // Skip NTFS system metafiles ($MFT, $LogFile, $Bitmap, etc.)
    }

    char *utf8_name = NULL;
    int len = ntfs_ucstombs(name, name_len, &utf8_name, 0);
    if (len < 0 || !utf8_name) {
        if (utf8_name) free(utf8_name);
        return 0;
    }

    if (strcmp(utf8_name, ".") == 0 || strcmp(utf8_name, "..") == 0) {
        free(utf8_name);
        return 0;
    }

    jboolean is_dir = (dt_type == NTFS_DT_DIR) ? JNI_TRUE : JNI_FALSE;
    jlong size = 0;
    jlong mtime_ms = 0;
    jboolean is_hidden = (utf8_name[0] == '.') ? JNI_TRUE : JNI_FALSE;

    ntfs_inode *ni = ntfs_inode_open(lctx->vol, mref);
    if (ni) {
        if (ni->mrec && (ni->mrec->flags & MFT_RECORD_IS_DIRECTORY)) {
            is_dir = JNI_TRUE;
        }
        if (ni->flags & FILE_ATTR_HIDDEN) {
            is_hidden = JNI_TRUE;
        }
        if (!is_dir) {
            size = (jlong)ni->data_size;
            // Fallback for compressed/attribute-list files where ni->data_size may need attr lookup
            if (size == 0) {
                ntfs_attr *na = ntfs_attr_open(ni, AT_DATA, AT_UNNAMED, 0);
                if (na) {
                    size = (jlong)na->data_size;
                    ntfs_attr_close(na);
                }
            }
        }
        mtime_ms = (jlong)timespec_to_millis(ntfs2timespec(ni->last_data_change_time));
        ntfs_inode_close(ni);
    }

    jstring jName = utf8_to_jstring(lctx->env, utf8_name);
    if (jName) {
        jobject entry = (*lctx->env)->NewObject(
            lctx->env, lctx->entryCls, lctx->entryCtor, jName, is_dir, size, mtime_ms, is_hidden
        );
        if (entry) {
            (*lctx->env)->CallBooleanMethod(lctx->env, lctx->listObj, lctx->addMid, entry);
            (*lctx->env)->DeleteLocalRef(lctx->env, entry);
        }
        (*lctx->env)->DeleteLocalRef(lctx->env, jName);
    }
    free(utf8_name);
    return 0;
}

JNIEXPORT jobject JNICALL
Java_com_techflyers_usbfs_UsbFsNative_nativeListDir(
    JNIEnv *env,
    jclass clazz,
    jlong handlePtr,
    jstring jPath
) {
    UsbFsVolume *vol = (UsbFsVolume *)(intptr_t)handlePtr;
    if (!vol || !jPath) return NULL;

    const char *path = (*env)->GetStringUTFChars(env, jPath, NULL);
    if (!path) return NULL;

    jclass listCls = (*env)->FindClass(env, "java/util/ArrayList");
    jclass entryCls = listCls ? (*env)->FindClass(env, "com/techflyers/usbfs/UsbDirEntry") : NULL;
    jmethodID listCtor = listCls ? (*env)->GetMethodID(env, listCls, "<init>", "()V") : NULL;
    jmethodID listAdd = listCls ? (*env)->GetMethodID(env, listCls, "add", "(Ljava/lang/Object;)Z") : NULL;
    jmethodID entryCtor = entryCls ? (*env)->GetMethodID(
        env, entryCls, "<init>", "(Ljava/lang/String;ZJJZ)V"
    ) : NULL;
    if (!listCls || !entryCls || !listCtor || !listAdd || !entryCtor) {
        (*env)->ReleaseStringUTFChars(env, jPath, path);
        if (listCls) (*env)->DeleteLocalRef(env, listCls);
        if (entryCls) (*env)->DeleteLocalRef(env, entryCls);
        return NULL;
    }

    jobject result = (*env)->NewObject(env, listCls, listCtor);
    if (!result) {
        (*env)->ReleaseStringUTFChars(env, jPath, path);
        (*env)->DeleteLocalRef(env, listCls);
        (*env)->DeleteLocalRef(env, entryCls);
        return NULL;
    }

    pthread_mutex_lock(&vol->lock);
    vol->cache->env = env;

    if (vol->fs_type == FS_TYPE_NTFS && vol->ntfs_vol) {
        ntfs_inode *dir_ni = ntfs_pathname_to_inode(vol->ntfs_vol, NULL, path);
        if (dir_ni) {
            NtfsListCtx lctx = {
                .vol = vol->ntfs_vol,
                .env = env,
                .listObj = result,
                .addMid = listAdd,
                .entryCls = entryCls,
                .entryCtor = entryCtor
            };
            s64 pos = 0;
            ntfs_readdir(dir_ni, &pos, &lctx, ntfs_list_filler);
            ntfs_inode_close(dir_ni);
        }
    } else if (vol->fs_type == FS_TYPE_FAT && vol->fat_fs) {
        char fpath[1024];
        make_fat_path(vol, path, fpath, sizeof(fpath));
        DIR dir;
        if (f_opendir(&dir, fpath) == FR_OK) {
            FILINFO fno;
            while (f_readdir(&dir, &fno) == FR_OK && fno.fname[0] != 0) {
                if (strcmp(fno.fname, ".") == 0 || strcmp(fno.fname, "..") == 0) continue;
                jboolean is_dir = (fno.fattrib & AM_DIR) ? JNI_TRUE : JNI_FALSE;
                jboolean is_hidden = ((fno.fattrib & AM_HID) || fno.fname[0] == '.')
                    ? JNI_TRUE : JNI_FALSE;
                jlong size = is_dir ? 0L : (jlong)fno.fsize;
                jlong mtime = (jlong)fat_datetime_to_millis(fno.fdate, fno.ftime);
                jstring jName = utf8_to_jstring(env, fno.fname);
                if (jName) {
                    jobject entry = (*env)->NewObject(
                        env, entryCls, entryCtor, jName, is_dir, size, mtime, is_hidden
                    );
                    if (entry) {
                        (*env)->CallBooleanMethod(env, result, listAdd, entry);
                        (*env)->DeleteLocalRef(env, entry);
                    }
                    (*env)->DeleteLocalRef(env, jName);
                }
            }
            f_closedir(&dir);
        }
    }

    pthread_mutex_unlock(&vol->lock);
    (*env)->ReleaseStringUTFChars(env, jPath, path);
    (*env)->DeleteLocalRef(env, listCls);
    (*env)->DeleteLocalRef(env, entryCls);
    return result;
}

/* ─── Stat ────────────────────────────────────────────────────────────────── */

JNIEXPORT jobject JNICALL
Java_com_techflyers_usbfs_UsbFsNative_nativeStat(
    JNIEnv *env,
    jclass clazz,
    jlong handlePtr,
    jstring jPath
) {
    UsbFsVolume *vol = (UsbFsVolume *)(intptr_t)handlePtr;
    if (!vol || !jPath) return NULL;

    const char *path = (*env)->GetStringUTFChars(env, jPath, NULL);
    if (!path) return NULL;

    jboolean exists = JNI_FALSE;
    jboolean is_dir = JNI_FALSE;
    jlong size = 0;
    jlong mtime = 0;
    jboolean is_hidden = JNI_FALSE;

    pthread_mutex_lock(&vol->lock);
    vol->cache->env = env;

    if (vol->fs_type == FS_TYPE_NTFS && vol->ntfs_vol) {
        ntfs_inode *ni = ntfs_pathname_to_inode(vol->ntfs_vol, NULL, path);
        if (ni) {
            exists = JNI_TRUE;
            is_dir = (ni->mrec && (ni->mrec->flags & MFT_RECORD_IS_DIRECTORY)) ? JNI_TRUE : JNI_FALSE;
            is_hidden = (ni->flags & FILE_ATTR_HIDDEN) ? JNI_TRUE : JNI_FALSE;
            if (!is_dir) {
                size = (jlong)ni->data_size;
                if (size == 0) {
                    ntfs_attr *na = ntfs_attr_open(ni, AT_DATA, AT_UNNAMED, 0);
                    if (na) {
                        size = (jlong)na->data_size;
                        ntfs_attr_close(na);
                    }
                }
            }
            mtime = (jlong)timespec_to_millis(ntfs2timespec(ni->last_data_change_time));
            ntfs_inode_close(ni);
        }
    } else if (vol->fs_type == FS_TYPE_FAT && vol->fat_fs) {
        if (strcmp(path, "/") == 0 || path[0] == '\0') {
            exists = JNI_TRUE;
            is_dir = JNI_TRUE;
        } else {
            char fpath[1024];
            make_fat_path(vol, path, fpath, sizeof(fpath));
            FILINFO fno;
            if (f_stat(fpath, &fno) == FR_OK) {
                exists = JNI_TRUE;
                is_dir = (fno.fattrib & AM_DIR) ? JNI_TRUE : JNI_FALSE;
                is_hidden = (fno.fattrib & AM_HID) ? JNI_TRUE : JNI_FALSE;
                size = is_dir ? 0L : (jlong)fno.fsize;
                mtime = (jlong)fat_datetime_to_millis(fno.fdate, fno.ftime);
            }
        }
    }

    pthread_mutex_unlock(&vol->lock);
    (*env)->ReleaseStringUTFChars(env, jPath, path);

    jclass statCls = (*env)->FindClass(env, "com/techflyers/usbfs/UsbStatResult");
    if (!statCls) return NULL;
    jmethodID ctor = (*env)->GetMethodID(env, statCls, "<init>", "(ZZJJZ)V");
    if (!ctor) {
        (*env)->DeleteLocalRef(env, statCls);
        return NULL;
    }
    jobject res = (*env)->NewObject(env, statCls, ctor, exists, is_dir, size, mtime, is_hidden);
    (*env)->DeleteLocalRef(env, statCls);
    return res;
}

/* ─── File Read / Write / Truncate ────────────────────────────────────────── */

JNIEXPORT jint JNICALL
Java_com_techflyers_usbfs_UsbFsNative_nativeReadFile(
    JNIEnv *env,
    jclass clazz,
    jlong handlePtr,
    jstring jPath,
    jlong offset,
    jbyteArray jBuf,
    jint bufOffset,
    jint length
) {
    UsbFsVolume *vol = (UsbFsVolume *)(intptr_t)handlePtr;
    if (!vol || !jPath || !jBuf || offset < 0 || bufOffset < 0 || length < 0) return -EINVAL;
    jsize arrLen = (*env)->GetArrayLength(env, jBuf);
    if (bufOffset > arrLen || length > arrLen - bufOffset) return -EINVAL;
    if (length == 0) return 0;

    const char *path = (*env)->GetStringUTFChars(env, jPath, NULL);
    if (!path) return -ENOMEM;

    uint8_t *tmp = (uint8_t *)malloc((size_t)length);
    if (!tmp) {
        (*env)->ReleaseStringUTFChars(env, jPath, path);
        return -ENOMEM;
    }

    int64_t bytes_read = -EIO;
    pthread_mutex_lock(&vol->lock);
    vol->cache->env = env;

    if (vol->fs_type == FS_TYPE_NTFS && vol->ntfs_vol) {
        ntfs_inode *ni = ntfs_pathname_to_inode(vol->ntfs_vol, NULL, path);
        if (!ni) {
            bytes_read = neg_errno();
        } else {
            ntfs_attr *na = ntfs_attr_open(ni, AT_DATA, AT_UNNAMED, 0);
            if (!na) {
                bytes_read = neg_errno();
            } else {
                s64 total = 0;
                while (total < length) {
                    s64 r = ntfs_attr_pread(na, (s64)offset + total, (s64)length - total, tmp + total);
                    if (r < 0) {
                        if (total == 0) bytes_read = neg_errno();
                        else bytes_read = total;
                        break;
                    }
                    if (r == 0) {
                        bytes_read = total;
                        break;
                    }
                    total += r;
                    bytes_read = total;
                }
                ntfs_attr_close(na);
            }
            ntfs_inode_close(ni);
        }
    } else if (vol->fs_type == FS_TYPE_FAT && vol->fat_fs) {
        char fpath[1024];
        make_fat_path(vol, path, fpath, sizeof(fpath));
        FIL fil;
        FRESULT fr = f_open(&fil, fpath, FA_READ);
        if (fr != FR_OK) {
            bytes_read = fat_error_to_errno(fr);
        } else {
            if (offset > 0) {
                fr = f_lseek(&fil, (FSIZE_t)offset);
            }
            if (fr != FR_OK) {
                bytes_read = fat_error_to_errno(fr);
            } else {
                UINT rd = 0;
                fr = f_read(&fil, tmp, (UINT)length, &rd);
                bytes_read = (fr == FR_OK) ? (int64_t)rd : fat_error_to_errno(fr);
            }
            f_close(&fil);
        }
    }

    pthread_mutex_unlock(&vol->lock);
    (*env)->ReleaseStringUTFChars(env, jPath, path);

    if (bytes_read > 0) {
        (*env)->SetByteArrayRegion(env, jBuf, bufOffset, (jsize)bytes_read, (const jbyte *)tmp);
        if ((*env)->ExceptionCheck(env)) {
            (*env)->ExceptionClear(env);
            bytes_read = -EINVAL;
        }
    }
    free(tmp);
    return (jint)bytes_read;
}

JNIEXPORT jint JNICALL
Java_com_techflyers_usbfs_UsbFsNative_nativeWriteFile(
    JNIEnv *env,
    jclass clazz,
    jlong handlePtr,
    jstring jPath,
    jlong offset,
    jbyteArray jBuf,
    jint bufOffset,
    jint length
) {
    UsbFsVolume *vol = (UsbFsVolume *)(intptr_t)handlePtr;
    if (!vol || !jPath || !jBuf || offset < 0 || bufOffset < 0 || length < 0) return -EINVAL;
    jsize arrLen = (*env)->GetArrayLength(env, jBuf);
    if (bufOffset > arrLen || length > arrLen - bufOffset) return -EINVAL;
    if (vol->read_only) return -EROFS;
    if (length == 0) return 0;

    const char *path = (*env)->GetStringUTFChars(env, jPath, NULL);
    if (!path) return -ENOMEM;

    uint8_t *tmp = (uint8_t *)malloc((size_t)length);
    if (!tmp) {
        (*env)->ReleaseStringUTFChars(env, jPath, path);
        return -ENOMEM;
    }
    (*env)->GetByteArrayRegion(env, jBuf, bufOffset, length, (jbyte *)tmp);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        (*env)->ReleaseStringUTFChars(env, jPath, path);
        free(tmp);
        return -EINVAL;
    }

    int64_t bytes_written = -EIO;
    pthread_mutex_lock(&vol->lock);
    vol->cache->env = env;

    if (vol->fs_type == FS_TYPE_NTFS && vol->ntfs_vol) {
        ntfs_inode *ni = ntfs_pathname_to_inode(vol->ntfs_vol, NULL, path);
        if (!ni) {
            bytes_written = neg_errno();
        } else {
            ntfs_attr *na = ntfs_attr_open(ni, AT_DATA, AT_UNNAMED, 0);
            if (!na) {
                bytes_written = neg_errno();
            } else {
                s64 total = 0;
                while (total < length) {
                    s64 w = ntfs_attr_pwrite(na, (s64)offset + total, (s64)length - total, tmp + total);
                    if (w <= 0) {
                        bytes_written = (total > 0) ? total : neg_errno();
                        break;
                    }
                    total += w;
                    bytes_written = total;
                }
                if ((na->data_flags & ATTR_COMPRESSION_MASK) == ATTR_IS_COMPRESSED) {
                    ntfs_attr_pclose(na);
                }
                if (bytes_written > 0) {
                    ntfs_inode_update_times(ni, NTFS_UPDATE_MCTIME);
                }
                ntfs_attr_close(na);
            }
            ntfs_inode_close(ni);
        }
    } else if (vol->fs_type == FS_TYPE_FAT && vol->fat_fs) {
        char fpath[1024];
        make_fat_path(vol, path, fpath, sizeof(fpath));
        FIL fil;
        FRESULT fr = f_open(&fil, fpath, FA_WRITE | FA_OPEN_EXISTING);
        if (fr != FR_OK) {
            bytes_written = fat_error_to_errno(fr);
        } else {
            fr = f_lseek(&fil, (FSIZE_t)offset);
            if (fr != FR_OK) {
                bytes_written = fat_error_to_errno(fr);
            } else {
                UINT wr = 0;
                fr = f_write(&fil, tmp, (UINT)length, &wr);
                bytes_written = (fr == FR_OK) ? (int64_t)wr : fat_error_to_errno(fr);
            }
            f_close(&fil);
        }
    }

    pthread_mutex_unlock(&vol->lock);
    (*env)->ReleaseStringUTFChars(env, jPath, path);
    free(tmp);
    return (jint)bytes_written;
}

JNIEXPORT jint JNICALL
Java_com_techflyers_usbfs_UsbFsNative_nativeTruncateFile(
    JNIEnv *env,
    jclass clazz,
    jlong handlePtr,
    jstring jPath,
    jlong newSize
) {
    UsbFsVolume *vol = (UsbFsVolume *)(intptr_t)handlePtr;
    if (!vol || !jPath || newSize < 0) return -EINVAL;
    if (vol->read_only) return -EROFS;

    const char *path = (*env)->GetStringUTFChars(env, jPath, NULL);
    if (!path) return -ENOMEM;

    int rc = 0;
    pthread_mutex_lock(&vol->lock);
    vol->cache->env = env;

    if (vol->fs_type == FS_TYPE_NTFS && vol->ntfs_vol) {
        ntfs_inode *ni = ntfs_pathname_to_inode(vol->ntfs_vol, NULL, path);
        if (!ni) {
            rc = neg_errno();
        } else {
            ntfs_attr *na = ntfs_attr_open(ni, AT_DATA, AT_UNNAMED, 0);
            if (!na) {
                rc = neg_errno();
            } else {
                if (ntfs_attr_truncate(na, (s64)newSize) < 0) {
                    rc = neg_errno();
                } else {
                    ntfs_inode_update_times(ni, NTFS_UPDATE_MCTIME);
                }
                ntfs_attr_close(na);
            }
            ntfs_inode_close(ni);
        }
    } else if (vol->fs_type == FS_TYPE_FAT && vol->fat_fs) {
        char fpath[1024];
        make_fat_path(vol, path, fpath, sizeof(fpath));
        FIL fil;
        FRESULT fr = f_open(&fil, fpath, FA_WRITE | FA_OPEN_EXISTING);
        if (fr != FR_OK) {
            rc = fat_error_to_errno(fr);
        } else {
            fr = f_lseek(&fil, (FSIZE_t)newSize);
            if (fr == FR_OK) fr = f_truncate(&fil);
            rc = fat_error_to_errno(fr);
            f_close(&fil);
        }
    }

    pthread_mutex_unlock(&vol->lock);
    (*env)->ReleaseStringUTFChars(env, jPath, path);
    return (jint)rc;
}

/* ─── Create File / Mkdir / Delete / Rename / Sync ────────────────────────── */

static int split_parent_and_name(const char *path, char *parent_out, size_t parent_sz, const char **name_out) {
    if (!path || path[0] != '/') return -EINVAL;
    const char *slash = strrchr(path, '/');
    if (!slash || slash[1] == '\0') return -EINVAL;
    *name_out = slash + 1;
    if (slash == path) {
        snprintf(parent_out, parent_sz, "/");
    } else {
        size_t plen = (size_t)(slash - path);
        if (plen >= parent_sz) return -ENAMETOOLONG;
        memcpy(parent_out, path, plen);
        parent_out[plen] = '\0';
    }
    return 0;
}

static int ntfs_create_object(ntfs_volume *vol, const char *path, mode_t type) {
    char parent[1024];
    const char *name = NULL;
    int rc = split_parent_and_name(path, parent, sizeof(parent), &name);
    if (rc != 0) return rc;

    ntfschar *uname = NULL;
    int ulen = ntfs_mbstoucs(name, &uname);
    if (ulen <= 0 || !uname) {
        free(uname);
        return neg_errno();
    }
    if (ulen > 255) {
        free(uname);
        return -ENAMETOOLONG;
    }

    ntfs_inode *dir_ni = ntfs_pathname_to_inode(vol, NULL, parent);
    if (!dir_ni) {
        free(uname);
        return neg_errno();
    }

    ntfs_inode *ni = ntfs_create(dir_ni, const_cpu_to_le32(0), uname, (u8)ulen, type);
    if (!ni) {
        rc = neg_errno();
    } else {
        ntfs_inode_close(ni);
        rc = 0;
    }
    ntfs_inode_close(dir_ni);
    free(uname);
    return rc;
}

JNIEXPORT jint JNICALL
Java_com_techflyers_usbfs_UsbFsNative_nativeCreateFile(
    JNIEnv *env,
    jclass clazz,
    jlong handlePtr,
    jstring jPath
) {
    UsbFsVolume *vol = (UsbFsVolume *)(intptr_t)handlePtr;
    if (!vol || !jPath) return -EINVAL;
    if (vol->read_only) return -EROFS;

    const char *path = (*env)->GetStringUTFChars(env, jPath, NULL);
    if (!path) return -ENOMEM;

    int rc = 0;
    pthread_mutex_lock(&vol->lock);
    vol->cache->env = env;

    if (vol->fs_type == FS_TYPE_NTFS && vol->ntfs_vol) {
        rc = ntfs_create_object(vol->ntfs_vol, path, S_IFREG);
    } else if (vol->fs_type == FS_TYPE_FAT && vol->fat_fs) {
        char fpath[1024];
        make_fat_path(vol, path, fpath, sizeof(fpath));
        FIL fil;
        FRESULT fr = f_open(&fil, fpath, FA_WRITE | FA_CREATE_NEW);
        if (fr == FR_OK) {
            f_close(&fil);
            rc = 0;
        } else {
            rc = fat_error_to_errno(fr);
        }
    }

    pthread_mutex_unlock(&vol->lock);
    (*env)->ReleaseStringUTFChars(env, jPath, path);
    return (jint)rc;
}

JNIEXPORT jint JNICALL
Java_com_techflyers_usbfs_UsbFsNative_nativeMkdir(
    JNIEnv *env,
    jclass clazz,
    jlong handlePtr,
    jstring jPath
) {
    UsbFsVolume *vol = (UsbFsVolume *)(intptr_t)handlePtr;
    if (!vol || !jPath) return -EINVAL;
    if (vol->read_only) return -EROFS;

    const char *path = (*env)->GetStringUTFChars(env, jPath, NULL);
    if (!path) return -ENOMEM;

    int rc = 0;
    pthread_mutex_lock(&vol->lock);
    vol->cache->env = env;

    if (vol->fs_type == FS_TYPE_NTFS && vol->ntfs_vol) {
        rc = ntfs_create_object(vol->ntfs_vol, path, S_IFDIR);
    } else if (vol->fs_type == FS_TYPE_FAT && vol->fat_fs) {
        char fpath[1024];
        make_fat_path(vol, path, fpath, sizeof(fpath));
        FRESULT fr = f_mkdir(fpath);
        rc = fat_error_to_errno(fr);
    }

    pthread_mutex_unlock(&vol->lock);
    (*env)->ReleaseStringUTFChars(env, jPath, path);
    return (jint)rc;
}

JNIEXPORT jint JNICALL
Java_com_techflyers_usbfs_UsbFsNative_nativeDeletePath(
    JNIEnv *env,
    jclass clazz,
    jlong handlePtr,
    jstring jPath
) {
    UsbFsVolume *vol = (UsbFsVolume *)(intptr_t)handlePtr;
    if (!vol || !jPath) return -EINVAL;
    if (vol->read_only) return -EROFS;

    const char *path = (*env)->GetStringUTFChars(env, jPath, NULL);
    if (!path) return -ENOMEM;

    int rc = 0;
    pthread_mutex_lock(&vol->lock);
    vol->cache->env = env;

    if (vol->fs_type == FS_TYPE_NTFS && vol->ntfs_vol) {
        char parent[1024];
        const char *name = NULL;
        rc = split_parent_and_name(path, parent, sizeof(parent), &name);
        if (rc == 0) {
            ntfs_inode *ni = ntfs_pathname_to_inode(vol->ntfs_vol, NULL, path);
            if (!ni) {
                rc = neg_errno();
            } else if (ni->mft_no < FILE_first_user) {
                ntfs_inode_close(ni);
                rc = -EPERM;
            } else {
                ntfs_inode *dir_ni = ntfs_pathname_to_inode(vol->ntfs_vol, NULL, parent);
                if (!dir_ni) {
                    rc = neg_errno();
                    ntfs_inode_close(ni);
                } else {
                    ntfschar *uname = NULL;
                    int ulen = ntfs_mbstoucs(name, &uname);
                    if (ulen <= 0 || ulen > 255 || !uname) {
                        rc = (ulen > 255) ? -ENAMETOOLONG : neg_errno();
                        free(uname);
                        ntfs_inode_close(dir_ni);
                        ntfs_inode_close(ni);
                    } else {
                        // ntfs_delete closes both ni and dir_ni
                        if (ntfs_delete(vol->ntfs_vol, path, ni, dir_ni, uname, (u8)ulen) < 0) {
                            rc = neg_errno();
                        } else {
                            rc = 0;
                        }
                        free(uname);
                    }
                }
            }
        }
    } else if (vol->fs_type == FS_TYPE_FAT && vol->fat_fs) {
        char fpath[1024];
        make_fat_path(vol, path, fpath, sizeof(fpath));
        FRESULT fr = f_unlink(fpath);
        rc = fat_error_to_errno(fr);
    }

    pthread_mutex_unlock(&vol->lock);
    (*env)->ReleaseStringUTFChars(env, jPath, path);
    return (jint)rc;
}

JNIEXPORT jint JNICALL
Java_com_techflyers_usbfs_UsbFsNative_nativeRenamePath(
    JNIEnv *env,
    jclass clazz,
    jlong handlePtr,
    jstring jOldPath,
    jstring jNewPath
) {
    UsbFsVolume *vol = (UsbFsVolume *)(intptr_t)handlePtr;
    if (!vol || !jOldPath || !jNewPath) return -EINVAL;
    if (vol->read_only) return -EROFS;

    const char *oldPath = (*env)->GetStringUTFChars(env, jOldPath, NULL);
    const char *newPath = (*env)->GetStringUTFChars(env, jNewPath, NULL);
    if (!oldPath || !newPath) {
        if (oldPath) (*env)->ReleaseStringUTFChars(env, jOldPath, oldPath);
        if (newPath) (*env)->ReleaseStringUTFChars(env, jNewPath, newPath);
        return -ENOMEM;
    }

    int rc = 0;
    pthread_mutex_lock(&vol->lock);
    vol->cache->env = env;

    if (vol->fs_type == FS_TYPE_NTFS && vol->ntfs_vol) {
        char old_parent[1024], new_parent[1024];
        const char *old_name = NULL, *new_name = NULL;
        rc = split_parent_and_name(oldPath, old_parent, sizeof(old_parent), &old_name);
        if (rc == 0) {
            rc = split_parent_and_name(newPath, new_parent, sizeof(new_parent), &new_name);
        }
        if (rc == 0) {
            ntfs_inode *src_ni = ntfs_pathname_to_inode(vol->ntfs_vol, NULL, oldPath);
            if (!src_ni) {
                rc = neg_errno();
            } else {
                // Check if destination already exists
                ntfs_inode *existing = ntfs_pathname_to_inode(vol->ntfs_vol, NULL, newPath);
                if (existing) {
                    int same_inode = (existing->mft_no == src_ni->mft_no);
                    ntfs_inode_close(existing);
                    if (same_inode && strcmp(oldPath, newPath) != 0) {
                        // Case-only rename via temporary link+unlink
                        ntfs_inode_close(src_ni);
                        char tmpPath[1088];
                        if (strcmp(new_parent, "/") == 0) {
                            snprintf(tmpPath, sizeof(tmpPath), "/.prism_ren_%lld", (long long)time(NULL));
                        } else {
                            snprintf(tmpPath, sizeof(tmpPath), "%s/.prism_ren_%lld", new_parent, (long long)time(NULL));
                        }
                        // Link src -> tmp
                        ntfs_inode *s1 = ntfs_pathname_to_inode(vol->ntfs_vol, NULL, oldPath);
                        ntfs_inode *dp1 = ntfs_pathname_to_inode(vol->ntfs_vol, NULL, new_parent);
                        ntfschar *u_tmp = NULL, *u_old = NULL, *u_new = NULL;
                        const char *tmp_base = strrchr(tmpPath, '/') + 1;
                        int lt = ntfs_mbstoucs(tmp_base, &u_tmp);
                        int lo = ntfs_mbstoucs(old_name, &u_old);
                        int ln = ntfs_mbstoucs(new_name, &u_new);
                        if (s1 && dp1 && lt > 0 && lt <= 255 && lo > 0 && lo <= 255 && ln > 0 && ln <= 255) {
                            if (ntfs_link(s1, dp1, u_tmp, (u8)lt) == 0) {
                                ntfs_inode_close(dp1);
                                ntfs_inode_close(s1);
                                // Delete oldPath
                                ntfs_inode *s2 = ntfs_pathname_to_inode(vol->ntfs_vol, NULL, oldPath);
                                ntfs_inode *op2 = ntfs_pathname_to_inode(vol->ntfs_vol, NULL, old_parent);
                                if (s2 && op2) {
                                    // ntfs_delete closes both s2 and op2
                                    if (ntfs_delete(vol->ntfs_vol, oldPath, s2, op2, u_old, (u8)lo) == 0) {
                                        // Link tmp -> newPath
                                        ntfs_inode *s3 = ntfs_pathname_to_inode(vol->ntfs_vol, NULL, tmpPath);
                                        ntfs_inode *dp3 = ntfs_pathname_to_inode(vol->ntfs_vol, NULL, new_parent);
                                        if (s3 && dp3 && ntfs_link(s3, dp3, u_new, (u8)ln) == 0) {
                                            ntfs_inode_close(dp3);
                                            ntfs_inode_close(s3);
                                            ntfs_inode *s4 = ntfs_pathname_to_inode(vol->ntfs_vol, NULL, tmpPath);
                                            ntfs_inode *dp4 = ntfs_pathname_to_inode(vol->ntfs_vol, NULL, new_parent);
                                            if (s4 && dp4) {
                                                rc = ntfs_delete(vol->ntfs_vol, tmpPath, s4, dp4, u_tmp, (u8)lt) == 0 ? 0 : neg_errno();
                                            } else {
                                                rc = neg_errno();
                                                if (dp4) ntfs_inode_close(dp4);
                                                if (s4) ntfs_inode_close(s4);
                                            }
                                        } else {
                                            rc = neg_errno();
                                            if (dp3) ntfs_inode_close(dp3);
                                            if (s3) ntfs_inode_close(s3);
                                        }
                                    } else {
                                        rc = neg_errno();
                                    }
                                } else {
                                    rc = neg_errno();
                                    if (op2) ntfs_inode_close(op2);
                                    if (s2) ntfs_inode_close(s2);
                                }
                            } else {
                                rc = neg_errno();
                                ntfs_inode_close(dp1);
                                ntfs_inode_close(s1);
                            }
                        } else {
                            rc = (lt > 255 || lo > 255 || ln > 255) ? -ENAMETOOLONG : neg_errno();
                            if (dp1) ntfs_inode_close(dp1);
                            if (s1) ntfs_inode_close(s1);
                        }
                        free(u_tmp);
                        free(u_old);
                        free(u_new);
                    } else if (same_inode) {
                        ntfs_inode_close(src_ni);
                        rc = 0;
                    } else {
                        ntfs_inode_close(src_ni);
                        rc = -EEXIST;
                    }
                } else {
                    ntfs_inode *dst_dir_ni = ntfs_pathname_to_inode(vol->ntfs_vol, NULL, new_parent);
                    ntfschar *u_new = NULL;
                    int u_new_len = ntfs_mbstoucs(new_name, &u_new);
                    if (!dst_dir_ni || u_new_len <= 0 || u_new_len > 255 || !u_new) {
                        rc = (u_new_len > 255) ? -ENAMETOOLONG : neg_errno();
                        if (dst_dir_ni) ntfs_inode_close(dst_dir_ni);
                        ntfs_inode_close(src_ni);
                    } else {
                        if (ntfs_link(src_ni, dst_dir_ni, u_new, (u8)u_new_len) < 0) {
                            rc = neg_errno();
                            ntfs_inode_close(dst_dir_ni);
                            ntfs_inode_close(src_ni);
                        } else {
                            ntfs_inode_close(dst_dir_ni);
                            ntfs_inode_close(src_ni);
                            // Now unlink old path
                            ntfs_inode *old_ni = ntfs_pathname_to_inode(vol->ntfs_vol, NULL, oldPath);
                            ntfs_inode *old_dir_ni = ntfs_pathname_to_inode(vol->ntfs_vol, NULL, old_parent);
                            ntfschar *u_old = NULL;
                            int u_old_len = ntfs_mbstoucs(old_name, &u_old);
                            if (old_ni && old_dir_ni && u_old_len > 0 && u_old_len <= 255 && u_old) {
                                if (ntfs_delete(vol->ntfs_vol, oldPath, old_ni, old_dir_ni, u_old, (u8)u_old_len) < 0) {
                                    rc = neg_errno();
                                } else {
                                    rc = 0;
                                }
                            } else {
                                rc = (u_old_len > 255) ? -ENAMETOOLONG : neg_errno();
                                if (old_dir_ni) ntfs_inode_close(old_dir_ni);
                                if (old_ni) ntfs_inode_close(old_ni);
                            }
                            free(u_old);
                        }
                    }
                    free(u_new);
                }
            }
        }
    } else if (vol->fs_type == FS_TYPE_FAT && vol->fat_fs) {
        char fOld[1024], fNew[1024];
        make_fat_path(vol, oldPath, fOld, sizeof(fOld));
        make_fat_path(vol, newPath, fNew, sizeof(fNew));
        FRESULT fr = f_rename(fOld, fNew);
        rc = fat_error_to_errno(fr);
    }

    pthread_mutex_unlock(&vol->lock);
    (*env)->ReleaseStringUTFChars(env, jOldPath, oldPath);
    (*env)->ReleaseStringUTFChars(env, jNewPath, newPath);
    return (jint)rc;
}

JNIEXPORT jint JNICALL
Java_com_techflyers_usbfs_UsbFsNative_nativeSync(
    JNIEnv *env,
    jclass clazz,
    jlong handlePtr
) {
    UsbFsVolume *vol = (UsbFsVolume *)(intptr_t)handlePtr;
    if (!vol) return -EINVAL;

    pthread_mutex_lock(&vol->lock);
    vol->cache->env = env;
    int rc = 0;
    if (vol->fs_type == FS_TYPE_NTFS && vol->ntfs_vol && vol->ntfs_vol->dev) {
        rc = ntfs_device_sync(vol->ntfs_vol->dev);
    }
    pthread_mutex_unlock(&vol->lock);
    return (jint)rc;
}
