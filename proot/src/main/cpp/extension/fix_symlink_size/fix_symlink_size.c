#include <dirent.h>    /* DIR, struct dirent, opendir, closedir, readdir) */
#include <fcntl.h>     /* AT_SYMLINK_NOFOLLOW, */
#include <stdint.h>    /* int64_t, uint32_t, uint64_t, UINT32_MAX, */
#include <stddef.h>    /* offsetof, */
#include <stdio.h>     /* rename(2), */
#include <stdlib.h>    /* atoi */
#include <unistd.h>    /* symlink(2), symlinkat(2), readlink(2), lstat(2), unlink(2), unlinkat(2)*/
#include <string.h>    /* str*, strrchr, strcat, strcpy, strncpy, strncmp */
#include <sys/types.h> /* lstat(2), */
#include <sys/stat.h>  /* lstat(2), */
#include <errno.h>     /* E*, */
#include <limits.h>    /* PATH_MAX, */

#include "extension/extension.h"
#include "tracee/tracee.h"
#include "tracee/abi.h"
#include "tracee/mem.h"
#include "tracee/statx.h"
#include "syscall/syscall.h"
#include "syscall/sysnum.h"
#include "path/path.h"
#include "arch.h"
#include "attribute.h"

#define PREFIX ".proot.l2s."
#define DELETED_SUFFIX " (deleted)"

/*
 * Linux ABI offsets of st_size across architectures verified against NDK <asm/stat.h>
 * and <sys/stat.h>:
 *   - legacy 32-bit kernel struct stat (ARM & i386 PR_lstat): offset 20, uint32_t (4 bytes)
 *   - ARM EABI struct stat64 (PR_lstat64, PR_fstatat64):       offset 48, int64_t  (8 bytes)
 *   - i386 struct stat64 (PR_lstat64, PR_fstatat64):           offset 44, int64_t  (8 bytes)
 *   - aarch64 / x86_64 / x32 struct stat:                      offsetof(struct stat, st_size) (48), int64_t (8 bytes)
 */
#define OFFSETOF_LEGACY_STAT_SIZE_32 20
#define OFFSETOF_STAT64_SIZE_ARM32   48
#define OFFSETOF_STAT64_SIZE_I386    44

static int write_symlink_stat_size(Tracee *tracee, word_t sysnum, word_t stat_addr, ssize_t link_size)
{
    off_t size_offset;
    bool is_u32 = false;

    if (sysnum == PR_lstat) {
#if defined(ARCH_ARM_EABI) || defined(ARCH_X86)
        size_offset = OFFSETOF_LEGACY_STAT_SIZE_32;
        is_u32 = true;
#elif defined(ARCH_X86_64)
        if (is_32on64_mode(tracee) && get_abi(tracee) == ABI_2) {
            size_offset = OFFSETOF_LEGACY_STAT_SIZE_32;
            is_u32 = true;
        } else {
            size_offset = (off_t)offsetof(struct stat, st_size);
        }
#elif defined(ARCH_ARM64)
        if (is_32on64_mode(tracee)) {
            size_offset = OFFSETOF_LEGACY_STAT_SIZE_32;
            is_u32 = true;
        } else {
            size_offset = (off_t)offsetof(struct stat, st_size);
        }
#else
        size_offset = (off_t)offsetof(struct stat, st_size);
#endif
    } else {
        /* PR_lstat64, PR_fstatat64, PR_newfstatat */
#if defined(ARCH_ARM64)
        size_offset = is_32on64_mode(tracee)
            ? OFFSETOF_STAT64_SIZE_ARM32
            : (off_t)offsetof(struct stat, st_size);
#elif defined(ARCH_X86_64)
        size_offset = (is_32on64_mode(tracee) && get_abi(tracee) == ABI_2)
            ? OFFSETOF_STAT64_SIZE_I386
            : (off_t)offsetof(struct stat, st_size);
#elif defined(ARCH_ARM_EABI)
        size_offset = (off_t)offsetof(struct stat64, st_size);
#elif defined(ARCH_X86)
        size_offset = (off_t)offsetof(struct stat64, st_size);
#else
        size_offset = (off_t)offsetof(struct stat, st_size);
#endif
    }

    if (is_u32) {
        if ((uint64_t)link_size > UINT32_MAX)
            return 0;
        uint32_t value32 = (uint32_t)link_size;
        return write_data(tracee, stat_addr + (word_t)size_offset, &value32, sizeof(value32));
    }

    int64_t value64 = (int64_t)link_size;
    return write_data(tracee, stat_addr + (word_t)size_offset, &value64, sizeof(value64));
}

/**
 * Ensure lstat/fstatat(AT_SYMLINK_NOFOLLOW) report the real symlink target length
 * instead of a PRoot/filesystem-distorted st_size.
 * This function returns -errno if an error occurred, otherwise 0.
 */
static int handle_sysexit_end(Tracee *tracee)
{
    word_t sysnum;

    sysnum = get_sysnum(tracee, ORIGINAL);

    switch (sysnum) {

    case PR_lstat64:                   //int lstat64(const char *path, struct stat64 *buf);
    case PR_lstat:                     //int lstat(const char *path, struct stat *buf);
    case PR_fstatat64:                 //int fstatat64(int dirfd, const char *path, struct stat64 *buf, int flags);
    case PR_newfstatat: {              //int newfstatat(int dirfd, const char *path, struct stat *buf, int flags);
        word_t result;
        Reg sysarg_stat;
        Reg sysarg_path;
        int status;
        struct stat statl;
        ssize_t size;
        char original[PATH_MAX];
        char intermediate[PATH_MAX];

        /* Override only if it succeeded. */
        result = peek_reg(tracee, CURRENT, SYSARG_RESULT);
        if (result != 0)
            return 0;

        if (sysnum == PR_fstatat64 || sysnum == PR_newfstatat) {
            if ((peek_reg(tracee, ORIGINAL, SYSARG_4) & AT_SYMLINK_NOFOLLOW) == 0)
                return 0;
            sysarg_path = SYSARG_2;
            sysarg_stat = SYSARG_3;
        } else {
            sysarg_path = SYSARG_1;
            sysarg_stat = SYSARG_2;
        }

        /* For lstat, link2symlink should already have drilled past fake hard links,
           so if the path still points to a symlink, it is a genuine symlink. */
        size = read_string(tracee, original, peek_reg(tracee, MODIFIED, sysarg_path), PATH_MAX);
        if (size < 0)
            return size;
        if (size >= PATH_MAX)
            return -ENAMETOOLONG;

        /* Check if it is a link; leave kernel result intact if it raced away. */
        status = lstat(original, &statl);
        if (status < 0)
            return 0;

        if (!S_ISLNK(statl.st_mode))
            return 0;

        size = readlink(original, intermediate, sizeof(intermediate));
        if (size < 0)
            return 0;

        /* Write only st_size using the tracee ABI's exact offset and width. */
        status = write_symlink_stat_size(tracee, sysnum, peek_reg(tracee, ORIGINAL, sysarg_stat), size);
        if (status < 0)
            return status;

        return 0;
    }

    default:
        return 0;
    }
}

static int fix_symlink_size_handle_statx(struct statx_syscall_state *state)
{
    struct stat statl;
    char intermediate[PATH_MAX];
    ssize_t size;

    if (state == NULL || !state->do_lstat)
        return 0;
    if ((state->statx_buf.stx_mask & STATX_SIZE) == 0)
        return 0;
    if ((state->statx_buf.stx_mask & STATX_TYPE) != 0 && !S_ISLNK(state->statx_buf.stx_mode))
        return 0;
    if (state->host_path[0] == '\0')
        return 0;

    if (lstat(state->host_path, &statl) < 0)
        return 0;
    if (!S_ISLNK(statl.st_mode))
        return 0;

    size = readlink(state->host_path, intermediate, sizeof(intermediate));
    if (size < 0)
        return 0;

    if (state->statx_buf.stx_size != (uint64_t)size) {
        state->statx_buf.stx_size = (uint64_t)size;
        state->updated_stats = true;
    }
    return 0;
}

/**
 * Handler for this @extension.  It is triggered each time an @event
 * occurred.  See ExtensionEvent for the meaning of @data1 and @data2.
 */
int fix_symlink_size_callback(Extension *extension, ExtensionEvent event,
                  intptr_t data1, intptr_t data2 UNUSED)
{
    switch (event) {
    case INITIALIZATION: {
        /* List of syscalls handled by this extension. */
        static FilteredSysnum filtered_sysnums[] = {
            { PR_lstat,      FILTER_SYSEXIT },
            { PR_lstat64,    FILTER_SYSEXIT },
            { PR_fstatat64,  FILTER_SYSEXIT },
            { PR_newfstatat, FILTER_SYSEXIT },
            FILTERED_SYSNUM_END,
        };
        extension->filtered_sysnums = filtered_sysnums;
        return 0;
    }

    case SYSCALL_EXIT_END: {
        return handle_sysexit_end(TRACEE(extension));
    }

    case STATX_SYSCALL: {
        return fix_symlink_size_handle_statx((struct statx_syscall_state *)data1);
    }

    default:
        return 0;
    }
}
