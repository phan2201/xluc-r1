// Giọng đọc tiếng Việt ViVút (https://github.com/toantranct/vivut-tts, Apache 2.0) chạy ngay trên loa: mã JavaScript gốc chạy bằng QuickJS
// (https://github.com/quickjs-ng/quickjs, MIT), phần tính nặng nằm ở nhan.h. Tiến trình riêng, hỏng cũng không kéo app theo.
// Mỗi dòng vào:  giọng TAB tốc độ TAB câu
// Ra (số nguyên 32 bit, byte thấp trước): n > 0 rồi n mẫu 16 bit 24 kHz; 0 = hết câu; -1, độ dài, chữ báo lỗi. Đầu tiên in "SAN" khi sẵn sàng.
#include "quickjs.h"
#include "nhan.h"
#include <stdio.h>
#include <time.h>
#include <malloc.h>

extern const char js_ma[], js_ma_het[], bin_model[], bin_model_het[], bin_voices[], bin_voices_het[], bin_text[], bin_text_het[];
static float *memory;

static double ms(void) { struct timespec t; clock_gettime(CLOCK_MONOTONIC, &t); return t.tv_sec * 1000.0 + t.tv_nsec / 1e6; }
IN int I(JSContext *c, JSValueConst v) { if (JS_VALUE_GET_TAG(v) == JS_TAG_INT) return JS_VALUE_GET_INT(v); int32_t x = 0; JS_ToInt32(c, &x, v); return x; }
IN float D(JSContext *c, JSValueConst v) { double x = 0; JS_ToFloat64(c, &x, v); return (float)x; }
#define A(i) I(c, v[i])
#define FN(name) static JSValue f_##name(JSContext *c, JSValueConst self, int n, JSValueConst *v)
#define END return JS_UNDEFINED
static double spent;                                             // ms trong các hàm C, để biết phần JavaScript tốn bao nhiêu
#define TIMED(call) do { double t0 = ms(); call; spent += ms() - t0; } while (0)

FN(dense) { TIMED(k_dense(A(0), A(1), A(2), A(3), A(4), A(5), A(6), A(7), A(8), A(9), A(10))); END; }
FN(whole) { TIMED(k_whole(A(0), A(1), A(2), A(3), A(4), A(5), A(6), A(7), A(8), A(9), A(10), A(11))); END; }
FN(norm) { k_norm(A(0), A(1), A(2), A(3), A(4), A(5), A(6), A(7), A(8)); END; }
FN(add) { k_add(A(0), A(1), A(2), A(3), A(4), A(5)); END; }
FN(silu) { k_silu(A(0), A(1), A(2), A(3), A(4)); END; }
FN(softmax) { k_softmax(A(0), A(1), A(2), A(3), A(4), A(5), A(6)); END; }
FN(without) { k_without(A(0), A(1), A(2), A(3), A(4), A(5), A(6), A(7)); END; }
FN(remember) { k_remember(A(0), A(1), A(2), A(3), A(4), A(5), A(6), A(7), A(8), A(9)); END; }
FN(copy) { k_copy(A(0), A(1), A(2)); END; }
FN(gelu) { k_gelu(A(0), A(1), A(2), A(3)); END; }
FN(conv) { TIMED(k_conv(A(0), A(1), A(2), A(3), A(4), A(5), A(6), A(7), A(8), A(9))); END; }
FN(spectrum) { TIMED(k_spectrum(A(0), A(1), A(2), A(3))); END; }
FN(signal) { TIMED(k_signal(A(0), A(1), A(2), A(3))); END; }
FN(shape) { TIMED(k_shape(A(0), A(1), A(2), A(3), A(4), A(5), A(6), D(c, v[7]), D(c, v[8]), D(c, v[9]), D(c, v[10]))); END; }
FN(lap) { k_lap(A(0), A(1), A(2), A(3)); END; }
FN(chirp) { TIMED(k_chirp(A(0), A(1), A(2), A(3))); END; }

IN double D2(JSContext *c, JSValueConst v) { double x = 0; JS_ToFloat64(c, &x, v); return x; }
FN(pulses) { double x; TIMED(x = k_pulses(A(0), A(1), D2(c, v[2]), D2(c, v[3]), D2(c, v[4]), D2(c, v[5]), D2(c, v[6]), D2(c, v[7]), D2(c, v[8]), D2(c, v[9]))); return JS_NewFloat64(c, x); }
FN(describe) {
  size_t off = 0, len = 0, el, all;
  JSValue b = JS_GetTypedArrayBuffer(c, v[2], &off, &len, &el);
  if (JS_IsException(b)) return b;
  double x = k_describe(A(0), A(1), (float *)(JS_GetArrayBuffer(c, &all, b) + off), len / 4, A(3), A(4), D2(c, v[5]));
  JS_FreeValue(c, b);
  return JS_NewFloat64(c, x);
}

/** Vùng nhớ chung cho bấy nhiêu số thực. */
FN(room) {
  size_t size = 4 * (size_t)A(0);
  memory = F = memalign(64, size + 64);
  if (!F) return JS_ThrowOutOfMemory(c);
  memset(F, 0, size + 64);
  return JS_NewArrayBuffer(c, (uint8_t *)F, size, 0, NULL, NULL, false);
}
FN(now) { return JS_NewFloat64(c, ms()); }
FN(utf8) {
  size_t off = 0, len = 0, el = 0, all = 0;
  JSValue b = JS_GetTypedArrayBuffer(c, v[0], &off, &len, &el);
  uint8_t *p = JS_IsException(b) ? NULL : JS_GetArrayBuffer(c, &all, b);
  JSValue s = p ? JS_NewStringLen(c, (char *)p + off, len) : JS_EXCEPTION;
  JS_FreeValue(c, b);
  return s;
}
FN(noi) { size_t len; const char *s = JS_ToCStringLen(c, &len, v[0]); if (s) { fprintf(stderr, "%s\n", s); JS_FreeCString(c, s); } END; }

static void num(int32_t x) { fwrite(&x, 4, 1, stdout); }
/** Một mẩu tiếng (Float32Array) ra ngoài. */
FN(ghi) {
  size_t off, len, el, all;
  JSValue b = JS_GetTypedArrayBuffer(c, v[0], &off, &len, &el);
  if (JS_IsException(b)) return b;
  const float *x = (const float *)(JS_GetArrayBuffer(c, &all, b) + off);
  int m = len / 4;
  int16_t *s = malloc(2 * m + 2);
  for (int i = 0; i < m; i++) { float t = x[i] * 32767; s[i] = t > 32767 ? 32767 : t < -32768 ? -32768 : (int16_t)lrintf(t); }
  if (m) { num(m); fwrite(s, 2, m, stdout); fflush(stdout); }
  free(s);
  JS_FreeValue(c, b);
  END;
}

static void failed(JSContext *c) {
  JSValue e = JS_GetException(c);
  const char *s = JS_ToCString(c, e);
  JSValue st = JS_GetPropertyStr(c, e, "stack");
  const char *t = JS_ToCString(c, st);
  fprintf(stderr, "LOI %s\n%s\n", s ? s : "?", t ? t : "");
  int len = s ? strlen(s) : 0;
  num(-1); num(len); fwrite(s ? s : "", 1, len, stdout); fflush(stdout);
  JS_FreeCString(c, s); JS_FreeCString(c, t); JS_FreeValue(c, st); JS_FreeValue(c, e);
}

static int jobs(JSRuntime *rt) {
  JSContext *c;
  for (int r; (r = JS_ExecutePendingJob(rt, &c)) != 0;) if (r < 0) { failed(c); return -1; }
  return 0;
}

static JSValue bytes(JSContext *c, const char *from, const char *to) { return JS_NewArrayBufferCopy(c, (const uint8_t *)from, to - from); }

int main(int argc, char **argv) {
#ifdef __arm__
  uint32_t fp; __asm__ volatile("vmrs %0, fpscr" : "=r"(fp)); __asm__ volatile("vmsr fpscr, %0" : : "r"(fp | 1 << 24));   // số cực nhỏ coi như 0
#endif
  double t0 = ms();
  fft_start();
  JSRuntime *rt = JS_NewRuntime();
  JS_SetMaxStackSize(rt, 4 << 20);
  JSContext *c = JS_NewContext(rt);
  JSValue g = JS_GetGlobalObject(c), k = JS_NewObject(c);
#define ADD(o, name, n) JS_SetPropertyStr(c, o, #name, JS_NewCFunction(c, f_##name, #name, n))
  ADD(k, dense, 11); ADD(k, whole, 12); ADD(k, norm, 9); ADD(k, add, 6); ADD(k, silu, 5); ADD(k, softmax, 7); ADD(k, without, 8); ADD(k, remember, 10);
  ADD(k, copy, 3); ADD(k, gelu, 4); ADD(k, conv, 10); ADD(k, spectrum, 4); ADD(k, signal, 4); ADD(k, shape, 11); ADD(k, lap, 4); ADD(k, chirp, 4); ADD(k, pulses, 10); ADD(k, describe, 6);
  JSValue m = JS_NewObject(c);
  ADD(m, room, 1); ADD(m, now, 0); ADD(m, utf8, 1); ADD(m, noi, 1); ADD(m, ghi, 1);
  JS_SetPropertyStr(c, m, "nhan", k);
  JS_SetPropertyStr(c, m, "short", JS_NewBool(c, argc > 1 && !strcmp(argv[1], "16")));
  JS_SetPropertyStr(c, m, "model", bytes(c, bin_model, bin_model_het));
  JS_SetPropertyStr(c, m, "voices", bytes(c, bin_voices, bin_voices_het));
  JS_SetPropertyStr(c, m, "text", bytes(c, bin_text, bin_text_het));
  JS_SetPropertyStr(c, g, "MAY", m);
  JSValue r = JS_Eval(c, js_ma, js_ma_het - js_ma - 1, "ma.js", JS_EVAL_TYPE_GLOBAL);
  if (JS_IsException(r)) { failed(c); return 1; }
  JS_FreeValue(c, r);
  if (jobs(rt)) return 1;
  JSValue doc = JS_GetPropertyStr(c, g, "doc");
  if (!JS_IsFunction(c, doc)) { JSValue e = JS_GetPropertyStr(c, g, "loi"); JS_Throw(c, e); failed(c); return 1; }
  fprintf(stderr, "nap %.0f ms\n", ms() - t0);
  fwrite("SAN\n", 1, 4, stdout); fflush(stdout);

  char *line = NULL; size_t cap = 0;
  for (ssize_t n; (n = getline(&line, &cap, stdin)) > 0;) {
    while (n && (line[n - 1] == '\n' || line[n - 1] == '\r')) line[--n] = 0;
    double t = ms(); spent = 0;
    JSValue s = JS_NewStringLen(c, line, n), x = JS_Call(c, doc, JS_UNDEFINED, 1, (JSValueConst *)&s);
    JS_FreeValue(c, s);
    if (JS_IsException(x)) failed(c); else { num(0); fflush(stdout); }
    JS_FreeValue(c, x);
    jobs(rt);
    fprintf(stderr, "cau %.0f ms, rieng phan tinh %.0f ms\n", ms() - t, spent);
  }
  return 0;
}
