#ifndef PRISM_WEBP_GUARD_H
#define PRISM_WEBP_GUARD_H

#include <stdint.h>
#include <stddef.h>
#include <stdio.h>
#include <string.h>

/*
 * Upstream libwebp bundled in Android-ImageMagick7 7.1.2-38 (libmagickcore-7.so)
 * omits the `if (root_table == NULL) continue;` check in BuildHuffmanTable's primary
 * table loop, causing a deterministic SIGSEGV (null dereference of `sorted` /
 * `root_table`) whenever decoding a lossless VP8L stream or lossless-compressed ALPH
 * alpha chunk with > 1 Huffman symbol.
 *
 * This header inspects RIFF/WEBP containers (including ANMF animation frames) in
 * bounded stack memory before MagickReadImage/MagickReadImageBlob runs so Prism can
 * reject unsafe WebP inputs cleanly and fall back to Android's native WebP decoder.
 */

typedef struct {
    const uint8_t *buf;
    uint64_t total_size;
    FILE *fp;
    uint64_t pos;
} prism_webp_source;

static inline uint32_t prism_read_le32(const uint8_t *p) {
    return (uint32_t) p[0]
        | ((uint32_t) p[1] << 8)
        | ((uint32_t) p[2] << 16)
        | ((uint32_t) p[3] << 24);
}

static int prism_source_seek(prism_webp_source *src, uint64_t offset) {
    if (offset > src->total_size) {
        return 0;
    }
    if (src->buf != NULL) {
        src->pos = offset;
        return 1;
    }
    if (src->fp != NULL) {
        if (fseeko(src->fp, (off_t) offset, SEEK_SET) != 0) {
            return 0;
        }
        src->pos = offset;
        return 1;
    }
    return 0;
}

static int prism_source_read(prism_webp_source *src, uint8_t *out, size_t n) {
    if (n > src->total_size - src->pos) {
        return 0;
    }
    if (src->buf != NULL) {
        memcpy(out, src->buf + src->pos, n);
        src->pos += n;
        return 1;
    }
    if (src->fp != NULL) {
        size_t got = fread(out, 1, n, src->fp);
        if (got != n) {
            return 0;
        }
        src->pos += n;
        return 1;
    }
    return 0;
}

static int prism_is_unsafe_alph_chunk(
    prism_webp_source *src,
    uint32_t chunk_size,
    uint64_t payload_start,
    uint64_t end_offset
) {
    if (chunk_size == 0 || payload_start >= end_offset) {
        return 1;
    }
    uint8_t alph_flags = 0;
    if (!prism_source_read(src, &alph_flags, 1)) {
        return 1;
    }
    /* Low 2 bits = compression method; non-zero uses lossless VP8L alpha. */
    return ((alph_flags & 0x03u) != 0u) ? 1 : 0;
}

static int prism_scan_webp_subchunks(
    prism_webp_source *src,
    uint64_t start_offset,
    uint64_t end_offset,
    int *budget
) {
    uint64_t cur = start_offset;
    while (cur + 8ULL <= end_offset) {
        if ((*budget)-- <= 0) {
            return 1;
        }
        if (!prism_source_seek(src, cur)) {
            return 1;
        }
        uint8_t hdr[8];
        if (!prism_source_read(src, hdr, 8)) {
            return 1;
        }
        uint32_t chunk_size = prism_read_le32(hdr + 4);
        uint64_t payload_start = cur + 8ULL;
        uint64_t padded_size = (uint64_t) chunk_size + ((uint64_t) chunk_size & 1ULL);

        if (memcmp(hdr, "VP8L", 4) == 0) {
            return 1;
        }
        if (memcmp(hdr, "ALPH", 4) == 0 &&
            prism_is_unsafe_alph_chunk(src, chunk_size, payload_start, end_offset)) {
            return 1;
        }
        if ((uint64_t) chunk_size > end_offset - payload_start) {
            return 1;
        }
        if (padded_size >= end_offset - payload_start) {
            return 0;
        }
        cur = payload_start + padded_size;
    }
    return (cur < end_offset) ? 1 : 0;
}

static int prism_scan_webp_source(prism_webp_source *src) {
    if (src->total_size < 5ULL) {
        return 0;
    }
    uint8_t riff_hdr[12];
    size_t init_read = (src->total_size >= 12ULL) ? 12 : (size_t) src->total_size;
    if (!prism_source_seek(src, 0) || !prism_source_read(src, riff_hdr, init_read)) {
        return 0;
    }
    /* Catch raw headless VP8L streams if passed directly. */
    if (memcmp(riff_hdr, "VP8L", 4) == 0 && riff_hdr[4] == 0x2fu) {
        return 1;
    }
    if (init_read < 12 ||
        memcmp(riff_hdr, "RIFF", 4) != 0 ||
        memcmp(riff_hdr + 8, "WEBP", 4) != 0) {
        return 0;
    }

    uint64_t cur = 12ULL;
    int budget = 4096;
    int has_vp8x_alpha = 0;
    int has_vp8x_anim = 0;

    while (cur + 8ULL <= src->total_size) {
        if (budget-- <= 0) {
            return (has_vp8x_alpha || has_vp8x_anim) ? 1 : 0;
        }
        if (!prism_source_seek(src, cur)) {
            return (has_vp8x_alpha || has_vp8x_anim) ? 1 : 0;
        }
        uint8_t hdr[8];
        if (!prism_source_read(src, hdr, 8)) {
            return (has_vp8x_alpha || has_vp8x_anim) ? 1 : 0;
        }
        uint32_t chunk_size = prism_read_le32(hdr + 4);
        uint64_t payload_start = cur + 8ULL;
        uint64_t padded_size = (uint64_t) chunk_size + ((uint64_t) chunk_size & 1ULL);

        if (memcmp(hdr, "VP8L", 4) == 0) {
            return 1;
        }
        if (memcmp(hdr, "VP8X", 4) == 0) {
            if (chunk_size >= 1u && payload_start < src->total_size) {
                uint8_t vp8x_flags = 0;
                if (!prism_source_read(src, &vp8x_flags, 1)) {
                    return 1;
                }
                if ((vp8x_flags & 0x10u) != 0u) has_vp8x_alpha = 1;
                if ((vp8x_flags & 0x02u) != 0u) has_vp8x_anim = 1;
            } else {
                return 1;
            }
        } else if (memcmp(hdr, "ALPH", 4) == 0) {
            if (prism_is_unsafe_alph_chunk(src, chunk_size, payload_start, src->total_size)) {
                return 1;
            }
        } else if (memcmp(hdr, "ANMF", 4) == 0) {
            if (chunk_size < 16u || (uint64_t) chunk_size > src->total_size - payload_start) {
                return 1;
            }
            uint64_t anmf_end = payload_start + (uint64_t) chunk_size;
            if (prism_scan_webp_subchunks(src, payload_start + 16ULL, anmf_end, &budget)) {
                return 1;
            }
        }

        if ((uint64_t) chunk_size > src->total_size - payload_start) {
            return (has_vp8x_alpha || has_vp8x_anim) ? 1 : 0;
        }
        if (padded_size >= src->total_size - payload_start) {
            return 0;
        }
        cur = payload_start + padded_size;
    }

    return 0;
}

static inline int prism_is_unsafe_libwebp_bytes(const uint8_t *buf, size_t len) {
    if (!buf || len < 5) {
        return 0;
    }
    prism_webp_source src;
    src.buf = buf;
    src.total_size = (uint64_t) len;
    src.fp = NULL;
    src.pos = 0;
    return prism_scan_webp_source(&src);
}

static inline int prism_is_unsafe_libwebp_file(const char *path) {
    if (!path || path[0] == '\0') {
        return 0;
    }
    FILE *fp = fopen(path, "rb");
    if (!fp) {
        return 0;
    }
    if (fseeko(fp, 0, SEEK_END) != 0) {
        fclose(fp);
        return 0;
    }
    off_t sz = ftello(fp);
    if (sz < 5) {
        fclose(fp);
        return 0;
    }
    prism_webp_source src;
    src.buf = NULL;
    src.total_size = (uint64_t) sz;
    src.fp = fp;
    src.pos = 0;
    int unsafe = prism_scan_webp_source(&src);
    fclose(fp);
    return unsafe;
}

#endif
