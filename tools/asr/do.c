/* Đo TinyASR trên loa: nạp mô hình, nhận chữ từng file PCM 16 kHz 16-bit mono, in mỗi dòng một JSON.
 * do <vi.tzf> <silero_vad.onnx> <số luồng> <beam> <gợi ý> <file.pcm>... */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include "tinyasr.h"

static unsigned char *rd(const char *p, size_t *n) {
    FILE *f = fopen(p, "rb");
    if (!f) return NULL;
    fseek(f, 0, SEEK_END); long l = ftell(f); rewind(f);
    unsigned char *b = l > 0 ? malloc((size_t) l) : NULL;
    if (!b || fread(b, 1, (size_t) l, f) != (size_t) l) { fclose(f); free(b); return NULL; }
    fclose(f); *n = (size_t) l; return b;
}
static double now(void) { struct timespec t; clock_gettime(CLOCK_MONOTONIC, &t); return t.tv_sec + t.tv_nsec * 1e-9; }
static long rss(void) {                                /* bộ nhớ nhiều nhất đã dùng, KB */
    FILE *f = fopen("/proc/self/status", "r"); char s[256]; long k = 0;
    if (!f) return 0;
    while (fgets(s, sizeof s, f)) if (sscanf(s, "VmHWM: %ld", &k) == 1) break;
    fclose(f); return k;
}
static int fail(const char *m) { printf("{\"loi\":\"%s\"}\n", m); return 1; }

int main(int c, char **v) {
    char e[256] = "";
    if (c < 7) return fail("thieu tham so");
    double t0 = now();
    tinyasr_models *m = tinyasr_load_file(v[1], v[2], e, sizeof e);
    if (!m) return fail("khong nap duoc mo hinh");
    int th = atoi(v[3]);
    if (th > 1) tinyasr_set_threads(m, (unsigned) th);
    printf("{\"nap\":%.3f,\"luong\":%d}\n", now() - t0, th); fflush(stdout);
    for (int i = 6; i < c; i++) {
        size_t n; short *p = (short *) rd(v[i], &n);
        if (!p) return fail("khong doc duoc tieng");
        n /= 2;
        float *x = malloc(n * sizeof *x);
        for (size_t k = 0; k < n; k++) x[k] = p[k] / 32768.f;
        double s = now();
        tinyasr_file *f = tinyasr_file_new(m, "vi", (unsigned) atoi(v[4]), e, sizeof e);
        if (!f) return fail("khong mo duoc");
        if (v[5][0]) tinyasr_file_set_context(f, v[5], NULL, NULL, 0);
        tinyasr_file_push(f, x, n); tinyasr_file_finish(f);
        printf("{\"i\":%d,\"kq\":[", i - 6);
        const char *r; int d = 0;
        while ((r = tinyasr_file_next(f))) { printf("%s%s", d++ ? "," : "", r); }
        printf("],\"giay\":%.3f,\"dai\":%.2f}\n", now() - s, n / 16000.); fflush(stdout);
        tinyasr_file_free(f); free(x); free(p);
    }
    printf("{\"ram\":%ld}\n", rss());
    return 0;
}
