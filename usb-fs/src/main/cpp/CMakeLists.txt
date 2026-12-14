cmake_minimum_required(VERSION 3.22.1)
project(usbfs C)

file(GLOB NTFS3G_SOURCES "${CMAKE_CURRENT_SOURCE_DIR}/ntfs-3g/libntfs-3g/*.c")

add_library(
    usbfs
    SHARED
    ${NTFS3G_SOURCES}
    fatfs/ff.c
    fatfs/ffunicode.c
    fatfs/ffsystem.c
    usb_block_cache.c
    usb_ntfs_io.c
    usb_fat_diskio.c
    usb_fs_jni.c
)

target_include_directories(
    usbfs
    PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
    ${CMAKE_CURRENT_SOURCE_DIR}/ntfs-3g/include/ntfs-3g
    ${CMAKE_CURRENT_SOURCE_DIR}/fatfs
)

target_compile_definitions(
    usbfs
    PRIVATE
    HAVE_CONFIG_H=1
    NO_NTFS_DEVICE_DEFAULT_IO_OPS=1
    DISABLE_PLUGINS=1
)

target_link_libraries(
    usbfs
    log
)
