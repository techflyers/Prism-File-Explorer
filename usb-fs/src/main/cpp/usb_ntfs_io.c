#include "config.h"
#include <errno.h>
#include <fcntl.h>
#include <string.h>
#include <sys/stat.h>
#include <sys/ioctl.h>
#include <linux/fs.h>

#include "usb_ntfs_io.h"
#include "logging.h"

typedef struct {
    UsbBlockCache *cache;
    s64 pos;
} UsbNtfsPrivate;

#define CACHE_FROM_DEV(dev) ((UsbBlockCache *)((dev)->d_private))

static int usb_ntfs_open(struct ntfs_device *dev, int flags) {
    if (!dev || !dev->d_private) {
        errno = EINVAL;
        return -1;
    }
    if (NDevOpen(dev)) {
        errno = EBUSY;
        return -1;
    }
    NDevSetBlock(dev);
    if ((flags & O_ACCMODE) == O_RDONLY) {
        NDevSetReadOnly(dev);
    }
    NDevSetOpen(dev);
    return 0;
}

static int usb_ntfs_close(struct ntfs_device *dev) {
    if (!dev || !NDevOpen(dev)) {
        errno = EBADF;
        return -1;
    }
    NDevClearOpen(dev);
    return 0;
}

static s64 usb_ntfs_seek(struct ntfs_device *dev, s64 offset, int whence) {
    // libntfs-3g primarily uses pread/pwrite, seek only validates bounds if needed
    UsbBlockCache *cache = CACHE_FROM_DEV(dev);
    if (!cache) {
        errno = EBADF;
        return -1;
    }
    if (whence == SEEK_END) {
        return (s64)cache->total_bytes + offset;
    }
    return offset;
}

static s64 usb_ntfs_read(struct ntfs_device *dev, void *buf, s64 count) {
    errno = ENOSYS;
    return -1;
}

static s64 usb_ntfs_write(struct ntfs_device *dev, const void *buf, s64 count) {
    errno = ENOSYS;
    return -1;
}

static s64 usb_ntfs_pread(struct ntfs_device *dev, void *buf, s64 count, s64 offset) {
    UsbBlockCache *cache = CACHE_FROM_DEV(dev);
    if (!cache) {
        errno = EBADF;
        return -1;
    }
    return usb_block_cache_pread(cache, buf, count, offset);
}

static s64 usb_ntfs_pwrite(struct ntfs_device *dev, const void *buf, s64 count, s64 offset) {
    UsbBlockCache *cache = CACHE_FROM_DEV(dev);
    if (!cache) {
        errno = EBADF;
        return -1;
    }
    if (NDevReadOnly(dev)) {
        errno = EROFS;
        return -1;
    }
    NDevSetDirty(dev);
    return usb_block_cache_pwrite(cache, buf, count, offset);
}

static int usb_ntfs_sync(struct ntfs_device *dev) {
    if (!dev || !NDevOpen(dev)) {
        errno = EBADF;
        return -1;
    }
    NDevClearDirty(dev);
    return 0;
}

static int usb_ntfs_stat(struct ntfs_device *dev, struct stat *buf) {
    UsbBlockCache *cache = CACHE_FROM_DEV(dev);
    if (!cache || !buf) {
        errno = EINVAL;
        return -1;
    }
    memset(buf, 0, sizeof(*buf));
    buf->st_mode = S_IFBLK | 0600;
    buf->st_blksize = cache->sector_size;
    buf->st_size = (off_t)cache->total_bytes;
    return 0;
}

static int usb_ntfs_ioctl(struct ntfs_device *dev, unsigned long request, void *argp) {
    UsbBlockCache *cache = CACHE_FROM_DEV(dev);
    if (!cache) {
        errno = EBADF;
        return -1;
    }
    switch (request) {
#ifdef BLKGETSIZE64
        case BLKGETSIZE64:
            if (!argp) { errno = EINVAL; return -1; }
            *(u64 *)argp = (u64)cache->total_bytes;
            return 0;
#endif
#ifdef BLKGETSIZE
        case BLKGETSIZE:
            if (!argp) { errno = EINVAL; return -1; }
            *(unsigned long *)argp = (unsigned long)(cache->total_bytes / 512ULL);
            return 0;
#endif
#ifdef BLKSSZGET
        case BLKSSZGET:
            if (!argp) { errno = EINVAL; return -1; }
            *(int *)argp = (int)cache->sector_size;
            return 0;
#endif
#ifdef BLKBSZSET
        case BLKBSZSET:
            return 0;
#endif
        default:
            errno = EOPNOTSUPP;
            return -1;
    }
}

struct ntfs_device_operations usb_ntfs_device_ops = {
    .open = usb_ntfs_open,
    .close = usb_ntfs_close,
    .seek = usb_ntfs_seek,
    .read = usb_ntfs_read,
    .write = usb_ntfs_write,
    .pread = usb_ntfs_pread,
    .pwrite = usb_ntfs_pwrite,
    .sync = usb_ntfs_sync,
    .stat = usb_ntfs_stat,
    .ioctl = usb_ntfs_ioctl,
};
