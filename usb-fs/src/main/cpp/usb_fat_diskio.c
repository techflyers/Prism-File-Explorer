#include "usb_fat_diskio.h"
#include <time.h>

typedef struct {
    UsbBlockCache *cache;
    int read_only;
} FatSlot;

static FatSlot g_fat_slots[FF_VOLUMES];

void usb_fat_bind_slot(BYTE pdrv, UsbBlockCache *cache, int read_only) {
    if (pdrv < FF_VOLUMES) {
        g_fat_slots[pdrv].cache = cache;
        g_fat_slots[pdrv].read_only = read_only;
    }
}

void usb_fat_unbind_slot(BYTE pdrv) {
    if (pdrv < FF_VOLUMES) {
        g_fat_slots[pdrv].cache = NULL;
        g_fat_slots[pdrv].read_only = 0;
    }
}

DSTATUS disk_initialize(BYTE pdrv) {
    return disk_status(pdrv);
}

DSTATUS disk_status(BYTE pdrv) {
    if (pdrv >= FF_VOLUMES || !g_fat_slots[pdrv].cache) {
        return STA_NOINIT | STA_NODISK;
    }
    return g_fat_slots[pdrv].read_only ? STA_PROTECT : 0;
}

DRESULT disk_read(BYTE pdrv, BYTE *buff, LBA_t sector, UINT count) {
    if (pdrv >= FF_VOLUMES || !g_fat_slots[pdrv].cache) {
        return RES_NOTRDY;
    }
    int rc = usb_block_cache_read_sectors(g_fat_slots[pdrv].cache, (uint64_t)sector, (uint32_t)count, buff);
    return (rc == 0) ? RES_OK : RES_ERROR;
}

DRESULT disk_write(BYTE pdrv, const BYTE *buff, LBA_t sector, UINT count) {
    if (pdrv >= FF_VOLUMES || !g_fat_slots[pdrv].cache) {
        return RES_NOTRDY;
    }
    if (g_fat_slots[pdrv].read_only) {
        return RES_WRPRT;
    }
    int rc = usb_block_cache_write_sectors(g_fat_slots[pdrv].cache, (uint64_t)sector, (uint32_t)count, buff);
    return (rc == 0) ? RES_OK : RES_ERROR;
}

DRESULT disk_ioctl(BYTE pdrv, BYTE cmd, void *buff) {
    if (pdrv >= FF_VOLUMES || !g_fat_slots[pdrv].cache) {
        return RES_NOTRDY;
    }
    UsbBlockCache *cache = g_fat_slots[pdrv].cache;
    switch (cmd) {
        case CTRL_SYNC:
            return RES_OK;
        case GET_SECTOR_COUNT:
            *(LBA_t *)buff = (LBA_t)cache->total_sectors;
            return RES_OK;
        case GET_SECTOR_SIZE:
            *(WORD *)buff = (WORD)cache->sector_size;
            return RES_OK;
        case GET_BLOCK_SIZE:
            *(DWORD *)buff = 1;
            return RES_OK;
        default:
            return RES_PARERR;
    }
}

DWORD get_fattime(void) {
    time_t t = time(NULL);
    struct tm tm_now;
    if (localtime_r(&t, &tm_now) == NULL) {
        return ((DWORD)(2026 - 1980) << 25) | ((DWORD)1 << 21) | ((DWORD)1 << 16);
    }
    int year = tm_now.tm_year + 1900;
    if (year < 1980) year = 1980;
    return ((DWORD)(year - 1980) << 25)
        | ((DWORD)(tm_now.tm_mon + 1) << 21)
        | ((DWORD)tm_now.tm_mday << 16)
        | ((DWORD)tm_now.tm_hour << 11)
        | ((DWORD)tm_now.tm_min << 5)
        | ((DWORD)(tm_now.tm_sec >> 1));
}
