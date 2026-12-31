/* Stand-in libais_client.so for testing nkcam off the car: same call shapes,
 * fills buffers with a UYVY test picture (left half dark, right half bright,
 * camera id = number of white bars at the top), 30 fps. */
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>

typedef struct { uint32_t w, h, stride, size; int64_t fd; void *virt; uint64_t phys; uint32_t flags, type, pad[8]; } cc_buf;
typedef struct { uint32_t fmt, flags; cc_buf *bufs; uint32_t n; } cc_bufs;
typedef struct { uint32_t idx, seq; uint64_t ts; uint32_t flags, field; uint8_t pad[24]; } cc_frame;
typedef struct { uint32_t id, n, next, seq, started; cc_buf b[8]; uint64_t due; } fake;

static fake cams[16];
static uint64_t now(void) { struct timespec t; clock_gettime(CLOCK_MONOTONIC, &t); return t.tv_sec * 1000000000ull + t.tv_nsec; }

void *qcarcam_initialize(void *p) { (void)p; return 0; }
static unsigned empty;
int qcarcam_uninitialize(void) { printf("empty answers %u\n", empty); return 0; }
void *qcarcam_open(uint32_t id) { if (id >= 16 || id == 4) return 0; cams[id].id = id; return &cams[id]; }
int qcarcam_close(void *h) { (void)h; return 0; }
int qcarcam_s_param(void *h, int id, void *v) { (void)h; (void)id; (void)v; return 0; }
int qcarcam_s_buffers(void *h, cc_bufs *b) {
    fake *f = h;
    if (b->fmt != 0x7080102u || b->n > 8) return 1;
    f->n = b->n;
    memcpy(f->b, b->bufs, sizeof(cc_buf) * b->n);
    return sizeof(cc_buf) == 80 ? 0 : 1;
}
static uint8_t *still[16];
int qcarcam_start(void *h) {
    fake *f = h;
    if (getenv("AIS_START_MS")) usleep(atoi(getenv("AIS_START_MS")) * 1000);   /* a camera slow to start */
    f->started = 1; f->due = now();
    char k[32]; snprintf(k, sizeof k, "AIS_STILL_%u", f->id);
    FILE *fp = getenv(k) ? fopen(getenv(k), "rb") : 0;
    if (fp) { still[f->id] = malloc(960 * 650 * 3); fseek(fp, 15, SEEK_SET); if (!fread(still[f->id], 960 * 650 * 3, 1, fp)) still[f->id] = 0; fclose(fp); }
    return 0;
}
int qcarcam_stop(void *h) { ((fake *)h)->started = 0; return 0; }
int qcarcam_release_frame(void *h, uint32_t i) { (void)h; (void)i; return 0; }
int qcarcam_get_frame(void *h, cc_frame *fr, uint64_t timeout, uint32_t fl) {
    (void)fl;
    fake *f = h;
    if (!f->started || f->id == 9) { usleep(timeout / 1000); return 6; }
    uint64_t t = now();
    if (t < f->due) { uint64_t w = f->due - t; if (w > timeout) { empty++; usleep(timeout / 1000); return 6; } usleep(w / 1000); }
    f->due += 33333333ull;
    uint32_t i = f->next++ % f->n;
    uint8_t *p = f->b[i].virt;
    for (uint32_t y = 0; y < f->b[i].h; y++) {
        uint8_t *r = p + (size_t)y * f->b[i].stride;
        for (uint32_t x = 0; x < f->b[i].w; x += 2) {
            uint8_t Y = x < f->b[i].w / 2 ? 40 : 200;
            if (y < 60 && x < 200 * (f->id + 1) && (x / 100) % 2 == 0) Y = 235;
            const uint8_t *s = still[f->id];
            if (s) {   /* BT.601 back from RGB */
                s += ((y / 2) * 960 + x / 2) * 3;
                Y = (uint8_t)(16 + (66 * s[0] + 129 * s[1] + 25 * s[2]) / 256);
                r[x * 2] = (uint8_t)(128 + (-38 * s[0] - 74 * s[1] + 112 * s[2]) / 256); r[x * 2 + 1] = Y;
                r[x * 2 + 2] = (uint8_t)(128 + (112 * s[0] - 94 * s[1] - 18 * s[2]) / 256); r[x * 2 + 3] = Y;
                continue;
            }
            r[x * 2] = 128; r[x * 2 + 1] = Y; r[x * 2 + 2] = 128; r[x * 2 + 3] = Y;
        }
    }
    memset(fr, 0, sizeof *fr);
    fr->idx = i; fr->seq = ++f->seq; fr->ts = now();
    return 0;
}
