#ifndef USB_BLOCK_CACHE_H
#define USB_BLOCK_CACHE_H

#include <jni.h>
#include <stdint.h>
#include <stddef.h>

#define USB_CACHE_CHUNK_SIZE (64 * 1024)
#define USB_CACHE_SLOTS 32
#define USB_MAX_IO_BYTES (256 * 1024)

typedef struct {
    int valid;
    uint64_t chunk_index;
    uint64_t last_used;
    size_t valid_bytes;
    uint8_t *data;
} UsbCacheSlot;

typedef struct {
    JNIEnv *env;
    jobject block_dev_ref;
    jmethodID read_mid;
    jmethodID write_mid;
    jbyteArray io_jbuf;
    uint32_t sector_size;
    uint64_t total_sectors;
    uint64_t total_bytes;
    uint64_t access_counter;
    UsbCacheSlot slots[USB_CACHE_SLOTS];
} UsbBlockCache;

UsbBlockCache *usb_block_cache_create(
    JNIEnv *env,
    jobject block_dev,
    uint32_t sector_size,
    uint64_t total_sectors
);

void usb_block_cache_destroy(JNIEnv *env, UsbBlockCache *cache);

void usb_block_cache_invalidate_all(UsbBlockCache *cache);

int usb_block_cache_read_sectors(
    UsbBlockCache *cache,
    uint64_t start_lba,
    uint32_t sector_count,
    uint8_t *dst
);

int usb_block_cache_write_sectors(
    UsbBlockCache *cache,
    uint64_t start_lba,
    uint32_t sector_count,
    const uint8_t *src
);

int64_t usb_block_cache_pread(
    UsbBlockCache *cache,
    void *buf,
    int64_t count,
    int64_t offset
);

int64_t usb_block_cache_pwrite(
    UsbBlockCache *cache,
    const void *buf,
    int64_t count,
    int64_t offset
);

#endif /* USB_BLOCK_CACHE_H */
