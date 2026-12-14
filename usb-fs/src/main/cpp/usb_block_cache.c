#include "usb_block_cache.h"
#include <stdlib.h>
#include <string.h>
#include <errno.h>
#include <android/log.h>

#define LOG_TAG "UsbBlockCache"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

UsbBlockCache *usb_block_cache_create(
    JNIEnv *env,
    jobject block_dev,
    uint32_t sector_size,
    uint64_t total_sectors
) {
    if (!env || !block_dev || sector_size == 0 || total_sectors == 0) {
        return NULL;
    }

    UsbBlockCache *cache = (UsbBlockCache *)calloc(1, sizeof(UsbBlockCache));
    if (!cache) return NULL;

    jclass cls = (*env)->GetObjectClass(env, block_dev);
    if (!cls) {
        free(cache);
        return NULL;
    }

    cache->read_mid = (*env)->GetMethodID(env, cls, "readSectors", "(JI[BI)I");
    cache->write_mid = (*env)->GetMethodID(env, cls, "writeSectors", "(JI[BI)I");
    (*env)->DeleteLocalRef(env, cls);

    if (!cache->read_mid || !cache->write_mid) {
        LOGE("Failed to find readSectors/writeSectors methods on UsbBlockDevice");
        free(cache);
        return NULL;
    }

    cache->block_dev_ref = (*env)->NewGlobalRef(env, block_dev);
    jbyteArray local_buf = (*env)->NewByteArray(env, USB_MAX_IO_BYTES);
    if (!cache->block_dev_ref || !local_buf) {
        if (local_buf) (*env)->DeleteLocalRef(env, local_buf);
        if (cache->block_dev_ref) (*env)->DeleteGlobalRef(env, cache->block_dev_ref);
        free(cache);
        return NULL;
    }
    cache->io_jbuf = (jbyteArray)(*env)->NewGlobalRef(env, local_buf);
    (*env)->DeleteLocalRef(env, local_buf);
    if (!cache->io_jbuf) {
        (*env)->DeleteGlobalRef(env, cache->block_dev_ref);
        free(cache);
        return NULL;
    }

    cache->env = env;
    cache->sector_size = sector_size;
    cache->total_sectors = total_sectors;
    cache->total_bytes = total_sectors * (uint64_t)sector_size;

    for (int i = 0; i < USB_CACHE_SLOTS; i++) {
        cache->slots[i].data = (uint8_t *)malloc(USB_CACHE_CHUNK_SIZE);
        if (!cache->slots[i].data) {
            usb_block_cache_destroy(env, cache);
            return NULL;
        }
    }

    return cache;
}

void usb_block_cache_destroy(JNIEnv *env, UsbBlockCache *cache) {
    if (!cache) return;
    for (int i = 0; i < USB_CACHE_SLOTS; i++) {
        free(cache->slots[i].data);
        cache->slots[i].data = NULL;
    }
    if (env) {
        if (cache->io_jbuf) (*env)->DeleteGlobalRef(env, cache->io_jbuf);
        if (cache->block_dev_ref) (*env)->DeleteGlobalRef(env, cache->block_dev_ref);
    }
    free(cache);
}

void usb_block_cache_invalidate_all(UsbBlockCache *cache) {
    if (!cache) return;
    for (int i = 0; i < USB_CACHE_SLOTS; i++) {
        cache->slots[i].valid = 0;
    }
}

static int raw_read_sectors(
    UsbBlockCache *cache,
    uint64_t start_lba,
    uint32_t sector_count,
    uint8_t *dst
) {
    if (!cache || !cache->env || !dst) return -EINVAL;
    if (start_lba >= cache->total_sectors) return -EIO;
    if (sector_count > cache->total_sectors - start_lba) {
        sector_count = (uint32_t)(cache->total_sectors - start_lba);
    }
    if (sector_count == 0) return 0;

    uint32_t max_sectors_per_call = USB_MAX_IO_BYTES / cache->sector_size;
    if (max_sectors_per_call == 0) max_sectors_per_call = 1;

    uint64_t lba = start_lba;
    uint32_t remaining = sector_count;
    size_t dst_off = 0;

    while (remaining > 0) {
        uint32_t batch = remaining > max_sectors_per_call ? max_sectors_per_call : remaining;
        jint rc = (*cache->env)->CallIntMethod(
            cache->env,
            cache->block_dev_ref,
            cache->read_mid,
            (jlong)lba,
            (jint)batch,
            cache->io_jbuf,
            (jint)0
        );
        if ((*cache->env)->ExceptionCheck(cache->env)) {
            (*cache->env)->ExceptionClear(cache->env);
            return -EIO;
        }
        if (rc != 0) {
            return rc < 0 ? rc : -EIO;
        }
        size_t bytes = (size_t)batch * cache->sector_size;
        (*cache->env)->GetByteArrayRegion(
            cache->env,
            cache->io_jbuf,
            0,
            (jsize)bytes,
            (jbyte *)(dst + dst_off)
        );
        lba += batch;
        remaining -= batch;
        dst_off += bytes;
    }
    return 0;
}

static int raw_write_sectors(
    UsbBlockCache *cache,
    uint64_t start_lba,
    uint32_t sector_count,
    const uint8_t *src
) {
    if (!cache || !cache->env || !src) return -EINVAL;
    if (start_lba >= cache->total_sectors || sector_count > cache->total_sectors - start_lba) {
        return -EIO;
    }
    if (sector_count == 0) return 0;

    uint32_t max_sectors_per_call = USB_MAX_IO_BYTES / cache->sector_size;
    if (max_sectors_per_call == 0) max_sectors_per_call = 1;

    uint64_t lba = start_lba;
    uint32_t remaining = sector_count;
    size_t src_off = 0;

    while (remaining > 0) {
        uint32_t batch = remaining > max_sectors_per_call ? max_sectors_per_call : remaining;
        size_t bytes = (size_t)batch * cache->sector_size;
        (*cache->env)->SetByteArrayRegion(
            cache->env,
            cache->io_jbuf,
            0,
            (jsize)bytes,
            (const jbyte *)(src + src_off)
        );
        jint rc = (*cache->env)->CallIntMethod(
            cache->env,
            cache->block_dev_ref,
            cache->write_mid,
            (jlong)lba,
            (jint)batch,
            cache->io_jbuf,
            (jint)0
        );
        if ((*cache->env)->ExceptionCheck(cache->env)) {
            (*cache->env)->ExceptionClear(cache->env);
            return -EIO;
        }
        if (rc != 0) {
            return rc < 0 ? rc : -EIO;
        }
        lba += batch;
        remaining -= batch;
        src_off += bytes;
    }
    return 0;
}

static UsbCacheSlot *get_or_load_chunk(UsbBlockCache *cache, uint64_t chunk_index) {
    int free_idx = -1;
    int lru_idx = 0;
    uint64_t lru_time = UINT64_MAX;

    for (int i = 0; i < USB_CACHE_SLOTS; i++) {
        if (cache->slots[i].valid && cache->slots[i].chunk_index == chunk_index) {
            cache->slots[i].last_used = ++cache->access_counter;
            return &cache->slots[i];
        }
        if (!cache->slots[i].valid && free_idx == -1) {
            free_idx = i;
        }
        if (cache->slots[i].last_used < lru_time) {
            lru_time = cache->slots[i].last_used;
            lru_idx = i;
        }
    }

    int target_idx = (free_idx != -1) ? free_idx : lru_idx;
    UsbCacheSlot *slot = &cache->slots[target_idx];
    slot->valid = 0;

    uint64_t chunk_byte_offset = chunk_index * USB_CACHE_CHUNK_SIZE;
    if (chunk_byte_offset >= cache->total_bytes) {
        return NULL;
    }

    uint64_t start_lba = chunk_byte_offset / cache->sector_size;
    uint64_t avail_bytes = cache->total_bytes - chunk_byte_offset;
    size_t to_read = avail_bytes > USB_CACHE_CHUNK_SIZE ? USB_CACHE_CHUNK_SIZE : (size_t)avail_bytes;
    uint32_t sectors = (uint32_t)((to_read + cache->sector_size - 1) / cache->sector_size);

    int rc = raw_read_sectors(cache, start_lba, sectors, slot->data);
    if (rc != 0) {
        errno = -rc;
        return NULL;
    }

    slot->valid = 1;
    slot->chunk_index = chunk_index;
    slot->valid_bytes = to_read;
    slot->last_used = ++cache->access_counter;
    return slot;
}

static void update_cache_for_write(
    UsbBlockCache *cache,
    uint64_t byte_offset,
    size_t byte_len,
    const uint8_t *data
) {
    size_t pos = 0;
    while (pos < byte_len) {
        uint64_t abs_pos = byte_offset + pos;
        uint64_t chunk_idx = abs_pos / USB_CACHE_CHUNK_SIZE;
        size_t chunk_off = (size_t)(abs_pos % USB_CACHE_CHUNK_SIZE);
        size_t span = USB_CACHE_CHUNK_SIZE - chunk_off;
        if (span > byte_len - pos) span = byte_len - pos;

        for (int i = 0; i < USB_CACHE_SLOTS; i++) {
            if (cache->slots[i].valid && cache->slots[i].chunk_index == chunk_idx) {
                memcpy(cache->slots[i].data + chunk_off, data + pos, span);
                if (chunk_off + span > cache->slots[i].valid_bytes) {
                    cache->slots[i].valid_bytes = chunk_off + span;
                }
                cache->slots[i].last_used = ++cache->access_counter;
                break;
            }
        }
        pos += span;
    }
}

int usb_block_cache_read_sectors(
    UsbBlockCache *cache,
    uint64_t start_lba,
    uint32_t sector_count,
    uint8_t *dst
) {
    int64_t bytes = (int64_t)sector_count * cache->sector_size;
    int64_t offset = (int64_t)start_lba * cache->sector_size;
    int64_t rd = usb_block_cache_pread(cache, dst, bytes, offset);
    return (rd == bytes) ? 0 : -EIO;
}

int usb_block_cache_write_sectors(
    UsbBlockCache *cache,
    uint64_t start_lba,
    uint32_t sector_count,
    const uint8_t *src
) {
    int rc = raw_write_sectors(cache, start_lba, sector_count, src);
    if (rc == 0) {
        update_cache_for_write(
            cache,
            start_lba * (uint64_t)cache->sector_size,
            (size_t)sector_count * cache->sector_size,
            src
        );
    } else {
        usb_block_cache_invalidate_all(cache);
    }
    return rc;
}

int64_t usb_block_cache_pread(
    UsbBlockCache *cache,
    void *buf,
    int64_t count,
    int64_t offset
) {
    if (!cache || !buf || offset < 0 || count < 0) {
        errno = EINVAL;
        return -1;
    }
    if (count == 0 || (uint64_t)offset >= cache->total_bytes) {
        return 0;
    }

    uint64_t uoff = (uint64_t)offset;
    uint64_t max_avail = cache->total_bytes - uoff;
    size_t to_read = (uint64_t)count > max_avail ? (size_t)max_avail : (size_t)count;
    uint8_t *out = (uint8_t *)buf;
    size_t done = 0;

    // Bypass LRU cache for large sector-aligned bulk transfers
    if (to_read > USB_CACHE_CHUNK_SIZE) {
        uint32_t sec = cache->sector_size;
        uint32_t head_rem = (uint32_t)(uoff % sec);
        if (head_rem != 0) {
            size_t head_bytes = sec - head_rem;
            if (head_bytes > to_read) head_bytes = to_read;
            int64_t r = usb_block_cache_pread(cache, out, (int64_t)head_bytes, (int64_t)uoff);
            if (r < 0) return -1;
            done += (size_t)r;
            uoff += (uint64_t)r;
        }
        size_t remaining = to_read - done;
        uint32_t aligned_sectors = (uint32_t)(remaining / sec);
        if (aligned_sectors > 0) {
            uint64_t start_lba = uoff / sec;
            int rc = raw_read_sectors(cache, start_lba, aligned_sectors, out + done);
            if (rc != 0) {
                errno = -rc;
                return done > 0 ? (int64_t)done : -1;
            }
            size_t aligned_bytes = (size_t)aligned_sectors * sec;
            done += aligned_bytes;
            uoff += aligned_bytes;
        }
        if (done < to_read) {
            int64_t r = usb_block_cache_pread(cache, out + done, (int64_t)(to_read - done), (int64_t)uoff);
            if (r < 0) return done > 0 ? (int64_t)done : -1;
            done += (size_t)r;
        }
        return (int64_t)done;
    }

    while (done < to_read) {
        uint64_t abs_pos = uoff + done;
        uint64_t chunk_idx = abs_pos / USB_CACHE_CHUNK_SIZE;
        size_t chunk_off = (size_t)(abs_pos % USB_CACHE_CHUNK_SIZE);

        UsbCacheSlot *slot = get_or_load_chunk(cache, chunk_idx);
        if (!slot || chunk_off >= slot->valid_bytes) {
            return done > 0 ? (int64_t)done : -1;
        }

        size_t avail_in_chunk = slot->valid_bytes - chunk_off;
        size_t copy_len = to_read - done;
        if (copy_len > avail_in_chunk) copy_len = avail_in_chunk;

        memcpy(out + done, slot->data + chunk_off, copy_len);
        done += copy_len;
    }

    return (int64_t)done;
}

int64_t usb_block_cache_pwrite(
    UsbBlockCache *cache,
    const void *buf,
    int64_t count,
    int64_t offset
) {
    if (!cache || !buf || offset < 0 || count < 0) {
        errno = EINVAL;
        return -1;
    }
    if (count == 0) return 0;
    if ((uint64_t)offset >= cache->total_bytes) {
        errno = ENOSPC;
        return -1;
    }

    uint64_t uoff = (uint64_t)offset;
    uint64_t max_avail = cache->total_bytes - uoff;
    size_t to_write = (uint64_t)count > max_avail ? (size_t)max_avail : (size_t)count;
    const uint8_t *in = (const uint8_t *)buf;
    size_t done = 0;
    uint32_t sec = cache->sector_size;
    uint8_t sector_tmp[4096];
    if (sec > sizeof(sector_tmp)) {
        errno = EINVAL;
        return -1;
    }

    // 1. Unaligned head sector
    uint32_t head_off = (uint32_t)(uoff % sec);
    if (head_off != 0) {
        uint64_t lba = uoff / sec;
        int rc = usb_block_cache_read_sectors(cache, lba, 1, sector_tmp);
        if (rc != 0) {
            errno = -rc;
            return -1;
        }
        size_t chunk = sec - head_off;
        if (chunk > to_write) chunk = to_write;
        memcpy(sector_tmp + head_off, in, chunk);
        rc = usb_block_cache_write_sectors(cache, lba, 1, sector_tmp);
        if (rc != 0) {
            errno = -rc;
            return -1;
        }
        done += chunk;
        uoff += chunk;
    }

    // 2. Aligned middle sectors
    size_t remaining = to_write - done;
    uint32_t aligned_sectors = (uint32_t)(remaining / sec);
    if (aligned_sectors > 0) {
        uint64_t start_lba = uoff / sec;
        int rc = usb_block_cache_write_sectors(cache, start_lba, aligned_sectors, in + done);
        if (rc != 0) {
            errno = -rc;
            return done > 0 ? (int64_t)done : -1;
        }
        size_t aligned_bytes = (size_t)aligned_sectors * sec;
        done += aligned_bytes;
        uoff += aligned_bytes;
    }

    // 3. Unaligned tail sector
    if (done < to_write) {
        size_t tail_bytes = to_write - done;
        uint64_t lba = uoff / sec;
        int rc = usb_block_cache_read_sectors(cache, lba, 1, sector_tmp);
        if (rc != 0) {
            errno = -rc;
            return done > 0 ? (int64_t)done : -1;
        }
        memcpy(sector_tmp, in + done, tail_bytes);
        rc = usb_block_cache_write_sectors(cache, lba, 1, sector_tmp);
        if (rc != 0) {
            errno = -rc;
            return done > 0 ? (int64_t)done : -1;
        }
        done += tail_bytes;
    }

    return (int64_t)done;
}
