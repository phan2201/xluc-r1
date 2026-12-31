// Các vòng lặp nặng của ViVút (js/src/kernels.js, Apache 2.0) viết lại bằng C cho chip của loa (Cortex-A7, NEON). Vị trí và bước
// đếm theo số thực 32 bit trong một vùng nhớ chung F, giống hệt bản gốc; máy tính dùng cùng mã này để so kết quả.
#include <math.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#ifdef __ARM_NEON
#include <arm_neon.h>
#endif

typedef float v4 __attribute__((vector_size(16)));
typedef float v4u __attribute__((vector_size(16), aligned(4), may_alias));
typedef int32_t i4 __attribute__((vector_size(16)));
typedef int32_t i4u __attribute__((vector_size(16), aligned(4), may_alias));
#define L(p) (*(const v4u *)(p))
#define ST(p, v) (*(v4u *)(p) = (v))
#define V(x) ((v4){(x), (x), (x), (x)})
#define IN static inline __attribute__((always_inline))

static float *F;
enum { WINDOW = 512, HOP = 300, TAIL = WINDOW - HOP, BINS = 257, ROOM = 264 };

IN v4 pick(i4 m, v4 a, v4 b) { return (v4)((m & (i4)a) | (~m & (i4)b)); }
IN v4 vmin4(v4 a, v4 b) { return pick(a < b, a, b); }
IN v4 vmax4(v4 a, v4 b) { return pick(a > b, a, b); }
IN i4 to_int(v4 x) {
#ifdef __ARM_NEON
  return (i4)vcvtq_s32_f32((float32x4_t)x);
#else
  return (i4){(int)x[0], (int)x[1], (int)x[2], (int)x[3]};
#endif
}
IN v4 to_float(i4 x) {
#ifdef __ARM_NEON
  return (v4)vcvtq_f32_s32((int32x4_t)x);
#else
  return (v4){x[0], x[1], x[2], x[3]};
#endif
}
/** Số nguyên gần nhất (chỉ cho số nhỏ). */
IN i4 nearest(v4 x) { return to_int(x + pick(x < V(0), V(-0.5f), V(0.5f))); }
IN v4 inverse(v4 x) {                                            // Cortex-A7 không có phép chia NEON
#ifdef __ARM_NEON
  float32x4_t a = (float32x4_t)x, e = vrecpeq_f32(a);
  e = vmulq_f32(e, vrecpsq_f32(a, e));
  e = vmulq_f32(e, vrecpsq_f32(a, e));
  return (v4)e;
#else
  return V(1) / x;
#endif
}
IN float sum4(v4 x) { return (x[0] + x[2]) + (x[1] + x[3]); }

/** e^x, 0 khi dưới -50 (bản gốc cũng vậy), không quá e^50. */
IN v4 exp4(v4 x) {
  i4 live = x > V(-50);
  x = vmin4(vmax4(x, V(-50)), V(50));
  i4 n = nearest(x * V(1.44269504088896341f));
  v4 k = to_float(n);
  x = x - k * V(0.693359375f) - k * V(-2.12194440e-4f);
  v4 y = V(1.9875691500e-4f);
  y = y * x + V(1.3981999507e-3f);
  y = y * x + V(8.3334519073e-3f);
  y = y * x + V(4.1665795894e-2f);
  y = y * x + V(1.6666665459e-1f);
  y = y * x + V(5.0000001201e-1f);
  y = y * x * x + x + V(1);
  y = y * (v4)((n + 127) << 23);
  return (v4)(live & (i4)y);
}

IN void sincos4(v4 x, v4 *s, v4 *c) {
  i4 q = nearest(x * V(0.63661977236758134f));
  v4 k = to_float(q);
  x = ((x - k * V(1.5703125f)) - k * V(4.837512969970703e-4f)) - k * V(7.54978995489188216e-8f);
  v4 z = x * x;
  v4 a = ((V(-1.9515295891e-4f) * z + V(8.3321608736e-3f)) * z + V(-1.6666654611e-1f)) * z * x + x;
  v4 b = ((V(2.443315711809948e-5f) * z + V(-1.388731625493765e-3f)) * z + V(4.166664568298827e-2f)) * z * z - V(0.5f) * z + V(1);
  i4 swap = (q & 1) != 0;
  v4 ss = pick(swap, b, a), cc = pick(swap, a, b);
  *s = (v4)((i4)ss ^ ((q & 2) << 30));
  *c = (v4)((i4)cc ^ (((q + 1) & 2) << 30));
}

static void k_dense(int y, int yStep, int x, int xStep, int w, int wStep, int b, int bStep, int rows, int inputs, int outputs) {
  for (int p = 0; p < outputs; p += 8, w += wStep) {
    int r = 0;
    for (; r + 1 < rows; r += 2) {                                // hai hàng một lượt: đọc trọng số một lần
      const float *in = F + x + r * xStep, *in2 = in + xStep, *u = F + w;
      const float *f1 = F + b + r * bStep + p, *f2 = f1 + bStep;
      v4 a = L(f1), c = L(f1 + 4), d = L(f2), e = L(f2 + 4);
      for (int i = 0; i < inputs; i++, u += 8) {
        v4 w0 = L(u), w1 = L(u + 4);
        a += w0 * in[i]; c += w1 * in[i];
        d += w0 * in2[i]; e += w1 * in2[i];
      }
      float *to = F + y + r * yStep + p;
      ST(to, a); ST(to + 4, c); ST(to + yStep, d); ST(to + yStep + 4, e);
    }
    for (; r < rows; r++) {
      const float *in = F + x + r * xStep, *u = F + w, *f1 = F + b + r * bStep + p;
      v4 a = L(f1), c = L(f1 + 4);
      for (int i = 0; i < inputs; i++, u += 8) { a += L(u) * in[i]; c += L(u + 4) * in[i]; }
      float *to = F + y + r * yStep + p;
      ST(to, a); ST(to + 4, c);
    }
  }
}

/** Như dense nhưng nhân bằng số nguyên 16 bit: mỗi cặp đầu vào một lượt. */
static void k_whole(int y, int yStep, int x, int xStep, int w, int scale, int b, int rows, int inputs, int outputs, int most, int room) {
  int16_t *S = (int16_t *)F;
  int begin = 2 * (room + ((rows + 3) & -4));
  for (int r = 0; r < rows; r++) {
    const float *in = F + x + r * xStep;
    float peak = 1e-20f;
    for (int i = 0; i < inputs; i++) { float t = fabsf(in[i]); if (t > peak) peak = t; }
    F[room + r] = peak / most;
    float by = most / peak;
    int16_t *to = S + begin + r * inputs;
    for (int i = 0; i < inputs; i++) to[i] = (int16_t)lrintf(in[i] * by);
  }
  for (int o = 0; o < outputs; o += 8) {
    const int16_t *u0 = S + w + o * inputs;
    for (int r = 0; r < rows; r++) {
      const int16_t *in = S + begin + r * inputs, *u = u0;
      i4 lo = {0}, hi = {0};
#ifdef __ARM_NEON
      int32x4_t a = vdupq_n_s32(0), c = a;
      for (int i = 0; i < inputs; i += 2, u += 16) {
        int16x4x2_t p = vld2_s16(u), q = vld2_s16(u + 8);
        int16x4_t s = vdup_n_s16(in[i]), t = vdup_n_s16(in[i + 1]);
        a = vmlal_s16(vmlal_s16(a, p.val[0], s), p.val[1], t);
        c = vmlal_s16(vmlal_s16(c, q.val[0], s), q.val[1], t);
      }
      lo = (i4)a; hi = (i4)c;
#else
      for (int i = 0; i < inputs; i += 2, u += 16)
        for (int j = 0; j < 4; j++) {
          lo[j] += in[i] * u[2 * j] + in[i + 1] * u[2 * j + 1];
          hi[j] += in[i] * u[8 + 2 * j] + in[i + 1] * u[9 + 2 * j];
        }
#endif
      v4 by = V(F[room + r]);
      float *to = F + y + r * yStep + o;
      ST(to, L(F + b + o) + to_float(lo) * (by * L(F + scale + o)));
      ST(to + 4, L(F + b + o + 4) + to_float(hi) * (by * L(F + scale + o + 4)));
    }
  }
}

static void k_norm(int y, int yStep, int x, int xStep, int more, int scale, int shift, int rows, int n) {
  for (int r = 0; r < rows; r++, y += yStep, x += xStep) {
    v4 mean = V(0), power = V(0);
    for (int i = 0; i < n; i += 4) { v4 t = L(F + x + i) + L(F + more + i); ST(F + y + i, t); mean += t; }
    v4 m = V(sum4(mean) / n);
    for (int i = 0; i < n; i += 4) { v4 t = L(F + y + i) - m; power += t * t; }
    v4 by = V(1 / sqrtf(sum4(power) / n + 1e-5f));
    for (int i = 0; i < n; i += 4) ST(F + y + i, (L(F + y + i) - m) * by * L(F + scale + i) + L(F + shift + i));
  }
}

static void k_add(int y, int yStep, int x, int xStep, int rows, int n) {
  for (int r = 0; r < rows; r++, y += yStep, x += xStep)
    for (int i = 0; i < n; i += 4) ST(F + y + i, L(F + y + i) + L(F + x + i));
}

static void k_silu(int x, int xStep, int other, int rows, int n) {
  for (int r = 0; r < rows; r++, x += xStep)
    for (int i = x; i < x + n; i += 4) {
      v4 a = L(F + i), t = a * inverse(V(1) + exp4(-a));
      ST(F + i, other ? t * L(F + i + other) : t);
    }
}

static void k_softmax(int s, int first, int last, int n, int t, int few, int size) {
  const float low = -1e30f, by = 1 / sqrtf(size);
  const int more = (few + 3) & -4;
  for (int i = few; i < more; i++) F[t + i] = low;
  for (int i = 0; i < first; i++) F[s + i] = low;
  for (int i = last; i < n; i++) F[s + i] = low;
  v4 top = V(low);
  for (int i = 0; i < more; i += 4) top = vmax4(top, L(F + t + i));
  for (int i = 0; i < n; i += 4) top = vmax4(top, L(F + s + i));
  float most = low;
  for (int i = 0; i < 4; i++) if (top[i] > most) most = top[i];
  v4 sum = V(0), m = V(most), k = V(by);
  for (int i = 0; i < more; i += 4) { v4 e = exp4((L(F + t + i) - m) * k); ST(F + t + i, e); sum += e; }
  for (int i = 0; i < n; i += 4) { v4 e = exp4((L(F + s + i) - m) * k); ST(F + s + i, e); sum += e; }
  v4 d = V(1 / sum4(sum));
  for (int i = 0; i < more; i += 4) ST(F + t + i, L(F + t + i) * d);
  for (int i = 0; i < n; i += 4) ST(F + s + i, L(F + s + i) * d);
}

static void k_without(int z, int zStep, int y, int yStep, int own, int ownStep, int rows, int n) {
  for (int r = 0; r < rows; r++, z += zStep, y += yStep, own += ownStep) {
    float both = 0, size = 0;
    for (int i = 0; i < n; i++) { both += F[y + i] * F[own + i]; size += F[own + i] * F[own + i]; }
    float d = sqrtf(size) + 1e-6f, by = both / (d * d);
    for (int i = 0; i < n; i++) F[z + i] = F[y + i] - by * F[own + i];
  }
}

static void k_remember(int g, int dim, int query, int own, int keys, int values, int room, int turn, int heads, int half) {
  const int head = 2 * half, wide = (head + 7) & -8;
  for (int j = 0; j < heads; j++, g += head, query += head, own += head, keys += room * head, values += room * wide) {
    for (int i = 0; i < half; i++) {
      float c = F[turn + i], s = F[turn + half + i], a = F[g + i], b = F[g + half + i], d = F[g + dim + i], e = F[g + dim + half + i];
      F[query + i] = a * c - b * s;
      F[query + half + i] = a * s + b * c;
      F[keys + i * 8] = d * c - e * s;
      F[keys + (half + i) * 8] = d * s + e * c;
    }
    for (int i = 0; i < head; i++) F[values + (i & -8) * room + (i & 7)] = F[own + i] = F[g + 2 * dim + i];
  }
}

static void k_copy(int to, int from, int n) { memmove(F + to, F + from, 4 * ((n + 7) & -8)); }

static void k_gelu(int x, int xStep, int rows, int n) {
  for (int r = 0; r < rows; r++, x += xStep)
    for (int i = x; i < x + n; i += 4) {
      v4 a = L(F + i), size = vmax4(a, -a), z = size * V(0.70710678118654752f), t = inverse(V(1) + z * V(0.5f));
      v4 p = V(0.17087277f);
      p = p * t + V(-0.82215223f); p = p * t + V(1.48851587f); p = p * t + V(-1.13520398f); p = p * t + V(0.27886807f);
      p = p * t + V(-0.18628806f); p = p * t + V(0.09678418f); p = p * t + V(0.37409196f); p = p * t + V(1.00002368f);
      v4 above = t * exp4(-z * z - V(1.26551223f) + t * p);
      ST(F + i, vmax4(a, V(0)) - size * above * V(0.5f));
    }
}

static void k_conv(int y, int yStep, int x, int xStep, int far, int w, int wStep, int b, int rows, int n) {
  for (int r = 0; r < rows; r++, y += yStep, x += xStep)
    for (int i = 0; i < n; i += 4) {
      v4 sum = L(F + b + i);
      for (int k = 0; k < 7; k++) sum += L(F + x + i + k * far) * L(F + w + i + k * wStep);
      ST(F + y + i, sum);
    }
}

// ---- biến đổi Fourier 512 số thực qua 256 số phức (cơ số 4, tự sắp xếp)
static float W1[2][257], ST4[4][3][2][64], re1[256], im1[256], re2[256], im2[256];

static void fft_start(void) {
  for (int k = 0; k < 257; k++) { W1[0][k] = cos(-2 * M_PI * k / 512); W1[1][k] = sin(-2 * M_PI * k / 512); }
  for (int s = 0, n = 256; s < 4; s++, n >>= 2)
    for (int j = 1; j < 4; j++)
      for (int p = 0; p < n / 4; p++) { ST4[s][j - 1][0][p] = cos(-2 * M_PI * j * p / n); ST4[s][j - 1][1][p] = sin(-2 * M_PI * j * p / n); }
}

#define BUTTERFLY(T, LD, SV, C) \
  T x0r = LD(re + q), x0i = LD(im + q), x1r = LD(re + q + step), x1i = LD(im + q + step); \
  T x2r = LD(re + q + 2 * step), x2i = LD(im + q + 2 * step), x3r = LD(re + q + 3 * step), x3i = LD(im + q + 3 * step); \
  T pr = x0r + x2r, pi = x0i + x2i, mr = x0r - x2r, mi = x0i - x2i, qr = x1r + x3r, qi = x1i + x3i, nr = x1r - x3r, ni = x1i - x3i; \
  T ur = mr + ni, ui = mi - nr, vr = pr - qr, vi = pi - qi, tr = mr - ni, ti = mi + nr; \
  SV(or_ + to, pr + qr); SV(oi_ + to, pi + qi); \
  SV(or_ + to + s, ur * C(w1r) - ui * C(w1i)); SV(oi_ + to + s, ur * C(w1i) + ui * C(w1r)); \
  SV(or_ + to + 2 * s, vr * C(w2r) - vi * C(w2i)); SV(oi_ + to + 2 * s, vr * C(w2i) + vi * C(w2r)); \
  SV(or_ + to + 3 * s, tr * C(w3r) - ti * C(w3i)); SV(oi_ + to + 3 * s, tr * C(w3i) + ti * C(w3r));
#define LD1(p) (*(p))
#define SV1(p, v) (*(p) = (v))
#define ID(x) (x)

static void transform(void) {                                    // bốn lượt nên kết quả nằm lại ở re1, im1
  float *re = re1, *im = im1, *or_ = re2, *oi_ = im2;
  for (int n = 256, s = 1, stage = 0; n > 1; n >>= 2, s <<= 2, stage++) {
    const int m = n >> 2, step = s * m;
    for (int p = 0; p < m; p++) {
      const float w1r = ST4[stage][0][0][p], w1i = ST4[stage][0][1][p], w2r = ST4[stage][1][0][p], w2i = ST4[stage][1][1][p], w3r = ST4[stage][2][0][p], w3i = ST4[stage][2][1][p];
      int q = s * p, to = 4 * s * p;
      const int end = q + s;
      if (s >= 4) for (; q < end; q += 4, to += 4) { BUTTERFLY(v4, L, ST, V) }
      else { BUTTERFLY(float, LD1, SV1, ID) }
    }
    float *t = re; re = or_; or_ = t; t = im; im = oi_; oi_ = t;
  }
}

static void k_spectrum(int t, int x, int outRe, int outIm) {
  (void)t;
  for (int i = 0; i < 256; i++) { re1[i] = F[x + 2 * i]; im1[i] = F[x + 2 * i + 1]; }
  transform();
  for (int k = 0; k <= 256; k++) {
    const int a = k & 255, b = (256 - k) & 255;
    const float er = (re1[a] + re1[b]) * 0.5f, ei = (im1[a] - im1[b]) * 0.5f, o = (im1[a] + im1[b]) * 0.5f, i = (re1[b] - re1[a]) * 0.5f;
    F[outRe + k] = er + o * W1[0][k] - i * W1[1][k];
    F[outIm + k] = ei + o * W1[1][k] + i * W1[0][k];
  }
}

static void k_signal(int t, int inRe, int inIm, int x) {
  (void)t;
  F[inIm] = F[inIm + BINS - 1] = 0;
  for (int k = 0; k < 256; k++) {
    const float ar = F[inRe + k], br = F[inRe + 256 - k], ai = F[inIm + k], bi = F[inIm + 256 - k];
    const float er = ar + br, ei = ai - bi, dr = ar - br, di = ai + bi;
    im1[k] = er + dr * W1[1][k] - di * W1[0][k];
    re1[k] = ei + dr * W1[0][k] + di * W1[1][k];
  }
  transform();
  for (int i = 0; i < 256; i++) { F[x + 2 * i] = im1[i] / 512; F[x + 2 * i + 1] = re1[i] / 512; }
}

IN v4 clamp4(v4 x, float low, float high) { return vmin4(vmax4(x, V(low)), V(high)); }

static void k_shape(int re, int im, int raw, int env, int noisy, int noise, int creak, float open, float creaky, float voiced, float phase) {
  float tmp[10][4];
  for (int b = 0; b < BINS; b += 4) {
    const int one = b + 4 > BINS;                                // ô 257 đứng riêng: không đọc lấn sang phần kế bên
    const int at[10] = {env + b, env + BINS + b, raw + b, raw + BINS + b, noisy + b, raw + 2 * BINS + b, re + b, im + b, 0, 0};
    v4 in[8];
    for (int j = 0; j < 8; j++) {
      if (one) { memset(tmp[j], 0, 16); tmp[j][0] = F[at[j]]; in[j] = L(tmp[j]); } else in[j] = L(F + at[j]);
    }
    v4 size = exp4(clamp4(in[0] * V(4), -12, 6)) * V(open), s, c;
    sincos4(in[1] * V(phase), &s, &c);
    v4 a = V(1) + in[2], d = in[3];
    v4 gainRe = size * (a * c - d * s), gainIm = size * (a * s + d * c);
    v4 by = size * (V(1) - V(voiced) * (V(1) - clamp4(in[4], 0.03f, 1))) * exp4(clamp4(in[5], -4, 3));
    v4 x = in[6] + V(creaky) * L(F + creak + b), y = in[7] + V(creaky) * L(F + creak + ROOM + b);
    v4 outRe = x * gainRe - y * gainIm + L(F + noise + b) * by, outIm = x * gainIm + y * gainRe + L(F + noise + ROOM + b) * by;
    if (one) { F[re + b] = outRe[0]; F[im + b] = outIm[0]; } else { ST(F + re + b, outRe); ST(F + im + b, outIm); }
  }
}

static void k_lap(int frame, int window, int tail, int out) {
  for (int n = 0; n < HOP; n++) {
    float x = n < TAIL ? F[frame + n] * F[window + n] + F[tail + n] : F[frame + n];
    F[out + n] = x < -0.99f ? -0.99f : x > 0.99f ? 0.99f : x;
  }
  for (int n = 0; n < TAIL; n++) F[tail + n] = F[frame + HOP + n] * F[window + HOP + n];
}

IN void turn4(double *P, int at, int re, int im) {
  for (int i = at; i < at + 4; i++) {
    double a = P[i], b = P[i + 4], c = P[re < 0 ? i - re : re], d = P[re < 0 ? i - re + 4 : im];
    P[i] = a * c - b * d;
    P[i + 4] = a * d + b * c;
  }
}

static void chirp(double *P, int out, int window, int n) {
  const double r = P[36], r2 = P[37], high = P[38], higher = P[39], gain = P[40], twice = P[41], below = P[42];
  for (int k = 0; k < n; k += 4) {
    for (int i = 0; i < 4; i++) {
      double both = P[i] * P[16 + i] - P[4 + i] * P[20 + i], sum = r * P[i] - r2 - high * both + higher * P[16 + i];
      F[out + k + i] = (float)(sum / (below - twice * P[i]) * gain) * F[window + k + i];
    }
    turn4(P, 0, -8, 0);
    turn4(P, 8, 32, 33);
    turn4(P, 16, -8, 0);
    turn4(P, 24, 34, 35);
  }
}

static void k_chirp(int out, int window, int p, int n) {
  double P[43];
  memcpy(P, (char *)F + 8 * p, sizeof P);
  chirp(P, out, window, n);
}

// ---- Vocoder.pulses, chirp, lanes và Engine.describe của js/src/engine.js: chạy mỗi khung (80 lần một giây tiếng)
static void lanes(double *P, int at, int far, double a, double b, double c) {
  const double pr = cos(2 * c), pi = sin(2 * c);
  double step[14], xr = cos(a), xi = sin(a), ur = cos(b + c), ui = sin(b + c), t;
  for (int i = 0; i < 7; i++) {
    if (i < 4) { P[at + i] = xr; P[at + 4 + i] = xi; t = xr * ur - xi * ui; xi = xr * ui + xi * ur; xr = t; }
    step[2 * i] = ur; step[2 * i + 1] = ui;
    t = ur * pr - ui * pi; ui = ur * pi + ui * pr; ur = t;
  }
  for (int i = 0; i < 4; i++) {
    double re = 1, im = 0;
    for (int j = 2 * i; j < 2 * i + 8; j += 2) { t = re * step[j] - im * step[j + 1]; im = re * step[j + 1] + im * step[j]; re = t; }
    P[at + 8 + i] = re; P[at + 12 + i] = im;
  }
  P[far] = cos(32 * c); P[far + 1] = sin(32 * c);
}

static double k_pulses(int frame, int window, double angle, double r, double before, double pitch, double after, double v0, double voiced, double v2) {
#define RADIANS(x) (2 * M_PI / 24000 * exp((x) < 3.85 ? 3.85 : (x) > 6.2 ? 6.2 : (x)))
  const double speed = RADIANS(pitch), into = v0 > 0.5 && voiced > 0.5 ? speed - RADIANS(before) : 0, out = voiced > 0.5 && v2 > 0.5 ? RADIANS(after) - speed : 0;
  int many = (int)floor(0.9 * M_PI / speed);
  if (many < 1) many = 1;
  const int half = HOP / 2;
  const double end = pow(r, many), gain = voiced / sqrt(0.5 * r * r * (1 - end * end) / (1 - r * r) + 1e-8);
  double P[43];
  for (int part = 0; part < 2; part++) {
    const int from = part ? half : 0, to = part ? WINDOW : half;
    const double a = part ? angle + speed * half - into * half / 4 : angle, b = part ? speed : speed - into / 2, c = (part ? out : into) / (2 * HOP);
    lanes(P, 0, 32, a, b, c);
    lanes(P, 16, 34, many * a, many * b, many * c);
    P[36] = r; P[37] = r * r; P[38] = end * r; P[39] = end * r * r; P[40] = gain; P[41] = 2 * r; P[42] = 1 + r * r;
    chirp(P, frame + from, window + from, to - from);
  }
  const double last = angle + speed * HOP + HOP / 8.0 * (out - into);
  return last - 2 * M_PI * floor(last / (2 * M_PI));
}

IN float sigmoid1(float x) { return 1 / (1 + expf(-x)); }
/** Trả về cao độ; f là các đặc trưng của khung. mean nằm ở F[mean]. */
static double k_describe(int at, int mean, float *f, int n, int curves, int bands, double up) {
  const float x = F[at] + F[mean];
  const double pitch = (x < 3.85f ? 3.85f : x > 6.2f ? 6.2f : x) + up;
  f[0] = (pitch - 5.2) * 2.5;
  f[1] = sigmoid1(F[at + 1]);
  int i = 2;
  for (; i < 2 + curves; i++) f[i] = (F[at + i] + F[mean + i]) / 4;
  for (; i < 2 + curves + bands; i++) f[i] = 0.03f + 0.97f * sigmoid1(F[at + i]);
  for (; i < n; i++) f[i] = F[at + i];
  return pitch;
}
