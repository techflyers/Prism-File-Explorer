#ifndef USB_FAT_DISKIO_H
#define USB_FAT_DISKIO_H

#include "usb_block_cache.h"
#include "fatfs/ff.h"
#include "fatfs/diskio.h"

void usb_fat_bind_slot(BYTE pdrv, UsbBlockCache *cache, int read_only);
void usb_fat_unbind_slot(BYTE pdrv);

#endif /* USB_FAT_DISKIO_H */
