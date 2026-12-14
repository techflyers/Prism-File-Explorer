#include <stdlib.h>
#include <pthread.h>
#include "ff.h"

#if FF_USE_LFN == 3

void* ff_memalloc(UINT msize) {
    return malloc((size_t)msize);
}

void ff_memfree(void* mblock) {
    free(mblock);
}

#endif

#if FF_FS_REENTRANT

static pthread_mutex_t g_ff_mutexes[FF_VOLUMES + 1];
static int g_ff_mutex_init[FF_VOLUMES + 1];

int ff_mutex_create(int vol) {
    if (vol < 0 || vol > FF_VOLUMES) return 0;
    if (!g_ff_mutex_init[vol]) {
        pthread_mutexattr_t attr;
        pthread_mutexattr_init(&attr);
        pthread_mutexattr_settype(&attr, PTHREAD_MUTEX_RECURSIVE);
        if (pthread_mutex_init(&g_ff_mutexes[vol], &attr) != 0) {
            pthread_mutexattr_destroy(&attr);
            return 0;
        }
        pthread_mutexattr_destroy(&attr);
        g_ff_mutex_init[vol] = 1;
    }
    return 1;
}

void ff_mutex_delete(int vol) {
    if (vol < 0 || vol > FF_VOLUMES) return;
    if (g_ff_mutex_init[vol]) {
        pthread_mutex_destroy(&g_ff_mutexes[vol]);
        g_ff_mutex_init[vol] = 0;
    }
}

int ff_mutex_take(int vol) {
    if (vol < 0 || vol > FF_VOLUMES || !g_ff_mutex_init[vol]) return 0;
    return pthread_mutex_lock(&g_ff_mutexes[vol]) == 0 ? 1 : 0;
}

void ff_mutex_give(int vol) {
    if (vol < 0 || vol > FF_VOLUMES || !g_ff_mutex_init[vol]) return;
    pthread_mutex_unlock(&g_ff_mutexes[vol]);
}

#endif
