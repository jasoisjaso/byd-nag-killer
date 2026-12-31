/*
 * nkcam: read the Sealion 7's own surround cameras through Qualcomm's AIS
 * (QCarCam) client library and hand small frames to Nag Killer.
 *
 * Runs as the shell user (started over the app's own debugging link), the
 * same way the car's /vendor/bin/qcarcam_test does. Opens nothing else.
 *
 * Our own code. The QCarCam call shapes and struct sizes below are interface
 * facts (function names, argument order, field offsets) checked against the
 * car's library behaviour; no code is taken from another project.
 *
 *   nkcam info [ids]                 open/start/stop each id, print result
 *   nkcam snap <id> <out.ppm> [n]    keep frame n (default 15), write a
 *                                    960x650 RGB picture
 *   nkcam serve <port> <ids> [w h [token [view]]]
 *                                    stream the asked-for camera as RGB565
 *                                    to one client on 127.0.0.1:<port>
 *
 * serve protocol: client sends one byte = camera id to stream, 0xFF = none.
 * Server sends per frame a 24-byte header then w*h*2 bytes RGB565 (LE):
 *   u32 magic 'NKCF', u32 cam, u32 w, u32 h, u32 seq, u32 took_ms
 * took_ms = when the tool got the picture from the camera: CLOCK_MONOTONIC in
 * ms, low 32 bits (Android's SystemClock.uptimeMillis). The client works out
 * the picture's age from it, so one that waited in the line reads as old.
 * view = yaw,pitch,width,tilt in degrees (e.g. 49,4,74,27): instead of the whole
 * fisheye, what a door mirror shows. yaw = how far round towards the back from
 * straight out, tilt = how far down the lens points, mirrored like a mirror.
 * Only for the side cameras (1 right, 3 left).
 * With a token the client must send it first (any app on the car can reach
 * 127.0.0.1), and the server lives only as long as that client: it lets the
 * cameras go and exits when the client leaves, or if none comes within 5 s.
 * A token "ask:answer" has two halves: the client sends ask, and the server
 * sends answer back before any picture, so the client knows this is the tool
 * it started and not another program that took the port first.
 * The server exits 42 when frames stop for 1.5 s (another user of the
 * cameras, e.g. BYD's reverse view, took them) so it never holds them.
 *
 * MIT License, Copyright (c) 2026 jasoisjaso
 */
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <netinet/in.h>
#include <netinet/tcp.h>
#include <poll.h>
#include <signal.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <linux/dma-buf.h>
#include <math.h>
#include <sys/ioctl.h>
#include <sys/mman.h>
#include <sys/socket.h>
#include <sys/syscall.h>
#include <time.h>
#include <unistd.h>

#define W 1920
#define H 1300
#define STRIDE (W * 2)
#define BYTES (STRIDE * H)
#define NBUF 4
#define MAXCAM 8
#define FMT_UYVY 0x7080102u
#define HEAP_SYSTEM (1u << 25)
#define HEAP_ALT (1u << 1)

/* QCarCam buffer descriptor: 80 bytes. */
typedef struct {
    uint32_t width, height, stride, size; /* 0..15 */
    int64_t fd;                           /* 16 */
    void *virt;                           /* 24 */
    uint64_t phys;                        /* 32 */
    uint32_t flags, type;                 /* 40, 44 */
    uint32_t pad[8];                      /* 48..79 */
} cc_buf;

typedef struct {
    uint32_t fmt, flags; /* 0, 4 */
    cc_buf *bufs;        /* 8 */
    uint32_t n;          /* 16 */
} cc_bufs;

/* Frame info from get_frame: 48 bytes. */
typedef struct {
    uint32_t idx, seq;
    uint64_t ts_ns;
    uint32_t flags, field;
    uint8_t pad[24];
} cc_frame;

static void *(*cc_init)(void *);
static int (*cc_uninit)(void);
static void *(*cc_open)(uint32_t);
static int (*cc_close)(void *);
static int (*cc_s_buffers)(void *, cc_bufs *);
static int (*cc_s_param)(void *, int, void *);
static int (*cc_start)(void *);
static int (*cc_stop)(void *);
static int (*cc_get_frame)(void *, cc_frame *, uint64_t, uint32_t);
static int (*cc_release)(void *, uint32_t);

struct ion_alloc {
    uint64_t len;
    uint32_t heap_mask, flags, fd, unused;
};
#define ION_ALLOC _IOWR('I', 0, struct ion_alloc)

typedef struct {
    int id;
    void *h;
    int fd[NBUF];
    void *p[NBUF];
    cc_buf d[NBUF];
    int on;
    uint32_t frames;
    uint64_t took; /* when its last frame was taken */
} cam;

static volatile int running = 1;
static void on_sig(int s) { (void)s; running = 0; }

static uint64_t now_ns(void) {
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    return (uint64_t)t.tv_sec * 1000000000ull + t.tv_nsec;
}

static int load(void) {
    void *lib = dlopen("libais_client.so", RTLD_NOW | RTLD_GLOBAL);
    if (!lib) lib = dlopen("/vendor/lib64/libais_client.so", RTLD_NOW | RTLD_GLOBAL);
    if (!lib) { fprintf(stderr, "nkcam: no libais_client: %s\n", dlerror()); return -1; }
#define SYM(v, n) if (!(*(void **)&v = dlsym(lib, n))) { fprintf(stderr, "nkcam: missing %s\n", n); return -1; }
    SYM(cc_init, "qcarcam_initialize");
    SYM(cc_uninit, "qcarcam_uninitialize");
    SYM(cc_open, "qcarcam_open");
    SYM(cc_close, "qcarcam_close");
    SYM(cc_s_buffers, "qcarcam_s_buffers");
    SYM(cc_s_param, "qcarcam_s_param");
    SYM(cc_start, "qcarcam_start");
    SYM(cc_stop, "qcarcam_stop");
    SYM(cc_get_frame, "qcarcam_get_frame");
    SYM(cc_release, "qcarcam_release_frame");
    int rc = (int)(intptr_t)cc_init(NULL);
    if (rc != 0) { fprintf(stderr, "nkcam: initialize rc=%d\n", rc); return -1; }
    return 0;
}

static int ion_buf(int ion, void **out) {
    uint32_t heaps[2] = {HEAP_SYSTEM, HEAP_ALT};
    for (int i = 0; ion >= 0 && i < 2; i++) {
        struct ion_alloc a = {BYTES, heaps[i], 1, 0, 0};
        if (ioctl(ion, ION_ALLOC, &a) < 0) continue;
        void *p = mmap(NULL, BYTES, PROT_READ | PROT_WRITE, MAP_SHARED, (int)a.fd, 0);
        if (p == MAP_FAILED) { close((int)a.fd); continue; }
        *out = p;
        return (int)a.fd;
    }
    /* No ION: plain shared memory. The car's AIS may refuse it (s_buffers
     * reports that); it lets the tool run against a stand-in library. */
    int fd = (int)syscall(SYS_memfd_create, "nkcam", 0u);
    if (fd >= 0 && ftruncate(fd, BYTES) == 0) {
        void *p = mmap(NULL, BYTES, PROT_READ | PROT_WRITE, MAP_SHARED, fd, 0);
        static int said;
        if (!said++) printf("nkcam: using memfd, not ION\n");
        if (p != MAP_FAILED) { *out = p; return fd; }
    }
    if (fd >= 0) close(fd);
    *out = NULL;
    return -1;
}

static void no_event(void *h, unsigned id, void *pl) { (void)h; (void)id; (void)pl; }

static int cam_up(cam *c, int ion) {
    c->h = cc_open((uint32_t)c->id);
    if (!c->h) { printf("cam %d: open failed\n", c->id); return -1; }
    struct { void *fn; void *cookie; } cb = {(void *)no_event, NULL};
    cc_s_param(c->h, 1, &cb);
    uint32_t mask = 0xf;
    cc_s_param(c->h, 2, &mask);
    for (int b = 0; b < NBUF; b++) {
        c->fd[b] = ion_buf(ion, &c->p[b]);
        if (c->fd[b] < 0) { printf("cam %d: no ION buffer\n", c->id); return -1; }
        memset(&c->d[b], 0, sizeof(cc_buf));
        c->d[b].width = W; c->d[b].height = H; c->d[b].stride = STRIDE;
        c->d[b].size = BYTES; c->d[b].fd = c->fd[b]; c->d[b].virt = c->p[b];
        c->d[b].type = 1;
    }
    cc_bufs bs = {FMT_UYVY, 0, c->d, NBUF};
    int rc = cc_s_buffers(c->h, &bs);
    if (rc) { printf("cam %d: s_buffers rc=%d\n", c->id, rc); return -1; }
    rc = cc_start(c->h);
    if (rc) { printf("cam %d: start rc=%d\n", c->id, rc); return -1; }
    c->on = 1;
    return 0;
}

static void cam_down(cam *c) {
    if (c->on) cc_stop(c->h);
    if (c->h) cc_close(c->h);
    for (int b = 0; b < NBUF; b++)
        if (c->p[b]) { munmap(c->p[b], BYTES); close(c->fd[b]); c->p[b] = NULL; }
    c->on = 0; c->h = NULL;
}

static inline uint8_t clamp8(int v) { return v < 0 ? 0 : v > 255 ? 255 : (uint8_t)v; }

/* The buffers are cached: without this the CPU can read what was there before
 * the camera wrote. Fails harmlessly on plain memory. */
static void cpu_read(int fd, int begin) {
    struct dma_buf_sync s = {DMA_BUF_SYNC_READ | (begin ? DMA_BUF_SYNC_START : DMA_BUF_SYNC_END)};
    ioctl(fd, DMA_BUF_IOCTL_SYNC, &s);
}

/* One small-picture pixel: brightness averaged over 4 samples of the block it
 * stands for (one sample alone shimmers), colour from the first. */
static inline uint16_t small565(const uint8_t *f, int x, int y, int sx, int sy) {
    const uint8_t *a = f + (size_t)y * STRIDE, *b = f + (size_t)(y + sy) * STRIDE;
    const uint8_t *q = a + (size_t)(x & ~1) * 2;
    int yy = ((a[x * 2 + 1] + a[(x + sx) * 2 + 1] + b[x * 2 + 1] + b[(x + sx) * 2 + 1] + 2) >> 2) - 16;
    int u = q[0] - 128, v = q[2] - 128, c = 298 * yy;
    int r = clamp8((c + 409 * v + 128) >> 8), g = clamp8((c - 100 * u - 208 * v + 128) >> 8);
    int bl = clamp8((c + 516 * u + 128) >> 8);
    return (uint16_t)(((r >> 3) << 11) | ((g >> 2) << 5) | (bl >> 3));
}

/* The lens, from stills on the owner's car (1 Jan 2027): equidistant fisheye,
 * r = LENS_F * angle, centre near the middle of the picture. */
#define LENS_F 600.0
#define LENS_X 960.0
#define LENS_Y 650.0
#define NOWHERE 0xFFFFFFFFu

/* For each pixel of the small picture, where to look in the big one: a flat
 * camera turned back along the car. side = +1 right camera, -1 left. */
static uint32_t *view_map(const char *view, int side, int ow, int oh) {
    double yaw, pitch, wide, tilt;
    if (sscanf(view, "%lf,%lf,%lf,%lf", &yaw, &pitch, &wide, &tilt) != 4 || wide < 20 || wide > 120) return NULL;
    uint32_t *m = malloc((size_t)ow * oh * sizeof *m);
    if (!m) return NULL;
    const double rad = M_PI / 180, fl = ow / 2.0 / tan(wide * rad / 2);
    const double cp = cos(pitch * rad), sp = sin(pitch * rad), ca = cos(side * yaw * rad), sa = sin(side * yaw * rad);
    const double ct = cos(tilt * rad), st = sin(tilt * rad);
    for (int j = 0; j < oh; j++) {
        for (int i = 0; i < ow; i++) {
            double x = (ow - 1 - i) - ow / 2.0 + 0.5, y = j - oh / 2.0 + 0.5, z = fl;   /* i backwards: a mirror */
            double y1 = cp * y + sp * z, z1 = cp * z - sp * y;                /* looking down a little */
            double x2 = ca * x + sa * z1, z2 = ca * z1 - sa * x;              /* round towards the back */
            double y3 = ct * y1 - st * z2, z3 = ct * z2 + st * y1;            /* the lens itself points down */
            double n = sqrt(x2 * x2 + y3 * y3 + z3 * z3), t = acos(z3 / n), r = sqrt(x2 * x2 + y3 * y3);
            double u = LENS_X, v = LENS_Y;
            if (r > 1e-9) { u += LENS_F * t * x2 / r; v += LENS_F * t * y3 / r; }
            m[j * ow + i] = u < 0 || v < 0 || u >= W - 2 || v >= H - 2 ? NOWHERE : ((uint32_t)v << 16) | (uint32_t)u;
        }
    }
    return m;
}

/* One UYVY sample at (x,y) to RGB (BT.601, limited range). */
static inline void px(const uint8_t *f, int x, int y, uint8_t *r, uint8_t *g, uint8_t *b) {
    const uint8_t *q = f + (size_t)y * STRIDE + (size_t)(x & ~1) * 2;
    int u = q[0] - 128, yy = (x & 1 ? q[3] : q[1]) - 16, v = q[2] - 128;
    int c = 298 * yy;
    *r = clamp8((c + 409 * v + 128) >> 8);
    *g = clamp8((c - 100 * u - 208 * v + 128) >> 8);
    *b = clamp8((c + 516 * u + 128) >> 8);
}

static int parse_ids(const char *s, int *ids) {
    int n = 0;
    char tmp[64];
    snprintf(tmp, sizeof tmp, "%s", s);
    for (char *t = strtok(tmp, ","); t && n < MAXCAM; t = strtok(NULL, ",")) ids[n++] = atoi(t);
    return n;
}

static int do_info(const char *list, int ion) {
    int ids[MAXCAM], n = parse_ids(list ? list : "0,1,2,3,4,5,8,9", ids);
    for (int i = 0; i < n; i++) {
        cam c = {0};
        c.id = ids[i];
        uint64_t t0 = now_ns();
        if (cam_up(&c, ion) == 0) {
            cc_frame f;
            int got = 0;
            while (!got && now_ns() - t0 < 2000000000ull)
                if (cc_get_frame(c.h, &f, 100000000ull, 0) == 0) { got = 1; cc_release(c.h, f.idx); }
            printf("cam %d: %s, %llu ms\n", c.id, got ? "frame" : "no frame in 2 s",
                   (unsigned long long)((now_ns() - t0) / 1000000));
        }
        cam_down(&c);
    }
    return 0;
}

static int do_snap(int id, const char *out, int keep, int ion) {
    cam c = {0};
    c.id = id;
    uint64_t t0 = now_ns();
    if (cam_up(&c, ion)) { cam_down(&c); return 1; }
    int n = 0, rc = 1;
    while (running && now_ns() - t0 < 5000000000ull) {
        cc_frame f;
        if (cc_get_frame(c.h, &f, 100000000ull, 0)) continue;
        if (++n == keep && f.idx < NBUF) {
            cpu_read(c.fd[f.idx], 1);
            FILE *fp = fopen(out, "wb");
            if (fp) {
                fprintf(fp, "P6\n%d %d\n255\n", W / 2, H / 2);
                uint8_t row[(W / 2) * 3];
                for (int y = 0; y < H; y += 2) {
                    for (int x = 0; x < W; x += 2)
                        px(c.p[f.idx], x, y, &row[x / 2 * 3], &row[x / 2 * 3 + 1], &row[x / 2 * 3 + 2]);
                    fwrite(row, 1, sizeof row, fp);
                }
                fclose(fp);
                rc = 0;
            }
            cpu_read(c.fd[f.idx], 0);
            cc_release(c.h, f.idx);
            break;
        }
        cc_release(c.h, f.idx);
    }
    printf("cam %d: %s after %d frames, %llu ms\n", id, rc ? "no picture" : out, n,
           (unsigned long long)((now_ns() - t0) / 1000000));
    cam_down(&c);
    return rc;
}

static int send_all(int s, const void *buf, size_t len) {
    const uint8_t *p = buf;
    while (len) {
        ssize_t k = send(s, p, len, MSG_NOSIGNAL);
        if (k < 0) { if (errno == EINTR) continue; return -1; }
        p += k; len -= (size_t)k;
    }
    return 0;
}

/* The client's first bytes must be the token (its half before any ':'). 1 s to say it. */
static int knows(int s, const char *token) {
    char got[64];
    size_t n = strcspn(token, ":"), have = 0;
    uint64_t t0 = now_ns();
    if (n > sizeof got) return 0;
    while (have < n && now_ns() - t0 < 1000000000ull) {
        struct pollfd p = {s, POLLIN, 0};
        if (poll(&p, 1, 100) <= 0) continue;
        ssize_t k = recv(s, got + have, n - have, 0);
        if (k <= 0) return 0;
        have += (size_t)k;
    }
    return have == n && !memcmp(got, token, n);
}

static int do_serve(int port, const char *list, int ow, int oh, const char *token, const char *view, int ion) {
    if (ow < 16 || oh < 16 || ow > W / 2 || oh > H / 2) { printf("nkcam: bad size\n"); return 2; }
    int ids[MAXCAM], n = parse_ids(list, ids);
    cam cams[MAXCAM];
    memset(cams, 0, sizeof cams);
    int up = 0;
    for (int i = 0; i < n; i++) { cams[i].id = ids[i]; if (cam_up(&cams[i], ion) == 0) up++; }
    if (!up) { for (int i = 0; i < n; i++) cam_down(&cams[i]); return 1; }

    int ls = socket(AF_INET, SOCK_STREAM, 0), one = 1;
    setsockopt(ls, SOL_SOCKET, SO_REUSEADDR, &one, sizeof one);
    struct sockaddr_in a = {0};
    a.sin_family = AF_INET; a.sin_port = htons((uint16_t)port);
    a.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
    if (bind(ls, (struct sockaddr *)&a, sizeof a) || listen(ls, 1)) {
        printf("nkcam: port %d busy\n", port);
        for (int i = 0; i < n; i++) cam_down(&cams[i]);
        return 1;
    }
    fcntl(ls, F_SETFL, O_NONBLOCK);
    printf("nkcam: serving %d of %d cameras on 127.0.0.1:%d as %dx%d\n", up, n, port, ow, oh);

    size_t olen = (size_t)ow * oh * 2;
    uint32_t *maps[MAXCAM] = {0};
    for (int i = 0; view && i < n; i++)
        if (ids[i] == 1 || ids[i] == 3) maps[i] = view_map(view, ids[i] == 1 ? 1 : -1, ow, oh);
    uint8_t *out = malloc(24 + olen);
    int cl = -1, want = -1, rc = 0, had = 0, sx = W / ow / 2, sy = H / oh / 2;
    uint64_t last = now_ns(), begun = last;
    while (running) {
        if (cl < 0) {
            cl = accept(ls, NULL, NULL);
            if (cl >= 0 && token && !knows(cl, token)) { printf("nkcam: a stranger, sent away\n"); close(cl); cl = -1; }
            if (cl >= 0) {
                int room = (int)olen;   /* about one picture on the way, never a queue of old ones */
                setsockopt(cl, SOL_SOCKET, SO_SNDBUF, &room, sizeof room);
                setsockopt(cl, IPPROTO_TCP, TCP_NODELAY, &one, sizeof one);
                want = -1;
                had = 1;
                /* our half of the token, so the client knows who it reached */
                const char *me = token ? strchr(token, ':') : NULL;
                if (me && send_all(cl, me + 1, strlen(me + 1))) { close(cl); cl = -1; }
            }
        }
        if (token && cl < 0 && (had || now_ns() - begun > 5000000000ull)) {
            printf("nkcam: %s, letting go\n", had ? "the app left" : "nobody came");
            break;
        }
        if (cl >= 0) {
            struct pollfd p = {cl, POLLIN, 0};
            while (poll(&p, 1, 0) > 0) {
                uint8_t b;
                if (recv(cl, &b, 1, 0) <= 0) { close(cl); cl = -1; break; }
                want = b == 0xFF ? -1 : b;
            }
        }
        int got = 0;
        for (int i = 0; i < n; i++) {
            if (!cams[i].on) continue;
            /* 30 a second: ask when the next one is about due and wait for it there. Asking all the
             * time made the car's library log an error for every empty answer, hundreds a second. */
            uint64_t t = now_ns(), since = t - cams[i].took;
            if (since < 27000000ull) continue;
            cc_frame f;
            if (cc_get_frame(cams[i].h, &f, 15000000ull, 0)) continue;
            got = 1;
            cams[i].took = now_ns();
            cams[i].frames++;
            /* only the newest counts: hand back any older one that waited */
            for (int k = 1; since > 50000000ull && k < NBUF; k++) {
                cc_frame g;
                if (cl < 0 || cams[i].id != want || cc_get_frame(cams[i].h, &g, 1000000ull, 0)) break;
                cc_release(cams[i].h, f.idx);
                f = g;
                cams[i].took = now_ns();
                cams[i].frames++;
            }
            if (cl >= 0 && cams[i].id == want && f.idx < NBUF) {
                const uint8_t *src = cams[i].p[f.idx];
                uint16_t *d = (uint16_t *)(out + 24);
                cpu_read(cams[i].fd[f.idx], 1);
                const uint32_t *m = maps[i];
                for (size_t k = 0; m && k < olen / 2; k++)
                    d[k] = m[k] == NOWHERE ? 0 : small565(src, (int)(m[k] & 0xFFFF), (int)(m[k] >> 16), 1, 1);
                for (int y = 0; !m && y < oh; y++) {
                    int top = y * H / oh;
                    for (int x = 0; x < ow; x++) *d++ = small565(src, x * W / ow, top, sx, sy);
                }
                cpu_read(cams[i].fd[f.idx], 0);
                /* our own clock, not the camera's ts_ns: which clock that is on the car isn't known */
                uint32_t took = (uint32_t)(cams[i].took / 1000000);
                uint32_t hd[6] = {0x4E4B4346u, (uint32_t)cams[i].id, (uint32_t)ow, (uint32_t)oh, f.seq, took};
                memcpy(out, hd, 24);
                if (send_all(cl, out, 24 + olen)) { close(cl); cl = -1; }
            }
            cc_release(cams[i].h, f.idx);
        }
        if (got) last = now_ns();
        else {
            usleep(1000);
            if (now_ns() - last > 1500000000ull) { printf("nkcam: frames stopped, letting go\n"); rc = 42; break; }
        }
    }
    if (cl >= 0) close(cl);
    close(ls);
    free(out);
    for (int i = 0; i < n; i++) free(maps[i]);
    for (int i = 0; i < n; i++) { printf("cam %d: %u frames\n", cams[i].id, cams[i].frames); cam_down(&cams[i]); }
    return rc;
}

int main(int argc, char **argv) {
    setvbuf(stdout, NULL, _IONBF, 0);
    signal(SIGINT, on_sig);
    signal(SIGTERM, on_sig);
    signal(SIGPIPE, SIG_IGN);
    if (argc < 2) {
        fprintf(stderr, "nkcam info [ids] | snap <id> <out.ppm> [n] | serve <port> <ids> [w h [token [view]]]\n");
        return 2;
    }
    if (load()) return 1;
    int ion = open("/dev/ion", O_RDONLY | O_CLOEXEC);
    if (ion < 0) printf("nkcam: /dev/ion: %s\n", strerror(errno));
    int rc = 2;
    if (!strcmp(argv[1], "info")) rc = do_info(argc > 2 ? argv[2] : NULL, ion);
    else if (!strcmp(argv[1], "snap") && argc > 3) rc = do_snap(atoi(argv[2]), argv[3], argc > 4 ? atoi(argv[4]) : 15, ion);
    else if (!strcmp(argv[1], "serve") && argc > 3)
        rc = do_serve(atoi(argv[2]), argv[3], argc > 5 ? atoi(argv[4]) : 640, argc > 5 ? atoi(argv[5]) : 400,
                      argc > 6 ? argv[6] : NULL, argc > 7 ? argv[7] : NULL, ion);
    cc_uninit();
    if (ion >= 0) close(ion);
    return rc;
}
