package vn.r1.troly;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Âm thanh thư giãn. Tiếng thiên nhiên dùng bản thu thật (Tapes) khi đã tải về; còn lại, và lúc chưa có mạng, thì tự tổng hợp ngay trên loa.
 * Thuần tính toán, kiểm thử được trên máy tính. Mỗi loại là một nguồn mono 32 kHz; Mix trộn các nguồn theo âm lượng riêng.
 */
final class Ambient {
    private Ambient() { }
    static final int RATE = 32000;

    /** mã | tên | biểu tượng | nhóm | cách gọi bằng giọng nói (đã bỏ chữ "tiếng"). */
    static final String[] SOUNDS = {
        "rain|Mưa rơi|🌧️|rain|mưa rơi,mưa nhỏ,mưa,trời mưa",
        "roof|Mưa mái tôn|🏠|rain|mưa mái tôn,mưa trên mái tôn,mưa trên mái nhà,mái tôn,mưa rào,mưa lớn,mưa to",
        "thunder|Sấm xa|⛈️|rain|sấm sét,sấm chớp,sấm",
        "wind|Gió|🌬️|rain|gió thổi,gió rít,gió",
        "storm|Gió bão|🌀|rain|gió bão,mưa bão,giông bão,bão",
        "drip|Giọt nước hang động|💧|rain|giọt nước,nước nhỏ giọt,hang động",
        "fire|Bếp củi|🔥|nature|bếp củi,củi cháy,lửa trại,lò sưởi,đống lửa,bếp lửa,lửa cháy,lửa,củi",
        "waves|Sóng biển|🌊|nature|sóng biển,sóng vỗ,biển,sóng",
        "stream|Suối chảy|🏞️|nature|suối chảy,suối,nước chảy,róc rách",
        "cricket|Dế đêm|🦗|nature|dế kêu,dế,côn trùng,đêm hè",
        "frog|Ếch đồng|🐸|nature|ếch kêu,ếch nhái,ếch",
        "birds|Chim hót|🐦|nature|chim hót,chim kêu,chim,rừng cây",
        "white|Ồn trắng|🤍|noise|ồn trắng,nhiễu trắng,white noise",
        "pink|Ồn hồng|🌸|noise|ồn hồng,nhiễu hồng,pink noise",
        "brown|Ồn nâu|🤎|noise|ồn nâu,nhiễu nâu,brown noise",
        "fan|Quạt máy|🌀|noise|quạt máy,quạt điện,quạt",
        "train|Tàu hỏa|🚆|noise|tàu hỏa,tàu hoả,tàu lửa,xe lửa,tàu chạy",
        "clock|Đồng hồ tích tắc|🕰️|noise|đồng hồ tích tắc,tích tắc,đồng hồ",
        "cat|Mèo gừ|🐈|calm|mèo gừ,mèo kêu,mèo",
        "heart|Nhịp tim mẹ|💓|calm|nhịp tim mẹ,nhịp tim,tim đập",
        "bowl|Chuông xoay|🔔|calm|chuông xoay,chuông thiền,thiền",
        "chime|Chuông gió|🎐|calm|chuông gió",
        "lullaby|Hộp nhạc ru ngủ|🎶|calm|hộp nhạc,nhạc ru,ru ngủ,ru bé",
        "pad|Âm nền êm dịu|☁️|calm|âm nền,êm dịu,thư giãn,êm ái",
    };

    /** Bộ trộn sẵn: mã | tên | mã:âm lượng,… */
    static final String[] PRESETS = {
        "rainy|🌧️ Đêm mưa|rain:70,thunder:45,wind:20", "cabin|🔥 Nhà gỗ đêm đông|fire:75,wind:35", "tin|🏠 Mưa mái tôn|roof:75,thunder:35",
        "sea|🌊 Bãi biển|waves:80,wind:15", "camp|⛺ Cắm trại|fire:60,cricket:35,stream:25", "field|🌾 Đồng quê đêm hè|cricket:50,frog:40,wind:15",
        "forest|🌲 Rừng sớm|birds:45,stream:50", "storm|🌀 Đêm giông bão|storm:75,thunder:60", "focus|🤎 Ngủ sâu|brown:75", "baby|👶 Ru bé|heart:55,pink:40,lullaby:35",
        "zen|🧘 Thiền|bowl:55,pad:45,stream:20", "journey|🚆 Chuyến tàu đêm|train:70,rain:35", "cozy|🐈 Mèo và mưa|cat:55,rain:45,clock:15",
    };

    static String[] sound(String id) { for (String s : SOUNDS) if (s.startsWith(id + "|")) return s.split("\\|"); return null; }
    static String name(String id) { String[] s = sound(id); return s == null ? id : s[1]; }

    static Map<String, Integer> mix(String s) {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (String p : (s == null ? "" : s).split(",")) {
            String[] kv = p.trim().split(":");
            if (kv.length != 2 || sound(kv[0]) == null) continue;
            try { int v = Math.max(0, Math.min(100, Integer.parseInt(kv[1]))); if (v > 0) m.put(kv[0], v); } catch (NumberFormatException ignored) { }
        }
        return m;
    }

    static String text(Map<String, Integer> m) {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, Integer> e : m.entrySet()) b.append(b.length() > 0 ? "," : "").append(e.getKey()).append(':').append(e.getValue());
        return b.toString();
    }

    // ------------------------------------------------------------------ công cụ
    abstract static class Src {
        private int seed = 0x1234567 ^ (int) System.nanoTime();
        abstract float next();
        final float rnd() { seed ^= seed << 13; seed ^= seed >>> 17; seed ^= seed << 5; return seed * 4.656613e-10f; }        // -1..1
        final float uni() { return rnd() * .5f + .5f; }
        final boolean chance(float perSec) { return uni() < perSec / RATE; }
        final float range(float a, float b) { return a + (b - a) * uni(); }
    }

    static float k(float hz) { return (float) (1 - Math.exp(-2 * Math.PI * hz / RATE)); }
    static float decay(float sec) { return (float) Math.exp(-1 / (sec * RATE)); }

    /** Lọc thông thấp một cực. */
    static final class Lp { float y, a; Lp(float hz) { a = k(hz); } float f(float x) { return y += (x - y) * a; } void set(float hz) { a = k(hz); } }

    /** Lọc cộng hưởng (state variable): lấy dải giữa. */
    static final class Bp {
        float lo, bd, f, q;
        Bp(float hz, float q) { set(hz); this.q = 1 / q; }
        void set(float hz) { f = (float) (2 * Math.sin(Math.PI * Math.min(hz, RATE / 6.5f) / RATE)); }
        float f(float x) { lo += f * bd; float hi = x - lo - q * bd; bd += f * hi; return bd; }
    }

    static final class Pink {
        float a, b, c;
        float f(float w) { a = .99765f * a + w * .0990460f; b = .96300f * b + w * .2965164f; c = .57000f * c + w * 1.0526913f; return (a + b + c + w * .1848f) * .2f; }
    }

    /** Giá trị trôi ngẫu nhiên chậm trong 0..1 (gió mạnh dần, nhẹ dần). */
    static final class Drift {
        final Src r; final float lo, hi; float v = .5f, t = .5f, a; int n;
        Drift(Src r, float lo, float hi) { this.r = r; this.lo = lo; this.hi = hi; a = 1.6f / (lo * RATE); }
        float next() { if (--n <= 0) { n = (int) (r.range(lo, hi) * RATE); t = r.uni(); } return v += (t - v) * a; }
    }

    /** Nhóm hạt âm: tiếng "tách" / bong bóng ngắn, mỗi hạt là sin tắt dần có thể trượt cao độ. */
    static final class Grains {
        final float[] ph, dph, slide, amp, dec; int p;
        Grains(int n) { ph = new float[n]; dph = new float[n]; slide = new float[n]; amp = new float[n]; dec = new float[n]; }
        void add(float hz, float a, float sec, float up) { ph[p] = 0; dph[p] = hz / RATE; slide[p] = 1 + up / RATE; amp[p] = a; dec[p] = decay(sec); p = (p + 1) % ph.length; }
        float next() {
            float s = 0;
            for (int i = 0; i < ph.length; i++) {
                if (amp[i] < 1e-4f) continue;
                float x = ph[i] += dph[i];
                if (x >= 1) x = ph[i] -= 1;
                dph[i] *= slide[i];
                s += sin(x) * amp[i];
                amp[i] *= dec[i];
            }
            return s;
        }
    }

    private static final float[] SIN = new float[4097];
    static { for (int i = 0; i <= 4096; i++) SIN[i] = (float) Math.sin(2 * Math.PI * i / 4096); }
    static float sin(float x) { x -= (float) Math.floor(x); float q = x * 4096; int i = (int) q; return SIN[i] + (SIN[i + 1] - SIN[i]) * (q - i); }

    // ------------------------------------------------------------------ các nguồn
    /** Nguồn tiếng: bản thu thật nếu đã có trên loa, không thì tự tổng hợp. */
    static Src source(String id) { byte[] b = Tapes.get(id); return b == null ? make(id) : new Tapes.Tape(b, true); }

    static Src make(String id) {
        switch (id) {
            case "white": return new Src() { final Lp l = new Lp(9000); float next() { return l.f(rnd()) * .26f; } };
            case "pink": return new Src() { final Pink p = new Pink(); float next() { return p.f(rnd()) * .42f; } };
            case "brown": return new Src() { float b; final Lp l = new Lp(900); float next() { b = (b + .02f * rnd()) / 1.012f; return l.f(b) * 1.75f; } };
            case "rain": return new Rain(.42f, 170, 2400, 7000, .0032f, .115f, 5200);
            case "roof": return new Rain(.34f, 260, 520, 2300, .0085f, .15f, 2600);
            case "thunder": return new Thunder(9, 34);
            case "wind": return new Wind(.75f, 260, 620);
            case "storm": return new Src() {
                final Src w = new Wind(1f, 330, 1050), r = new Rain(.5f, 240, 1400, 5200, .004f, .12f, 4200), t = new Thunder(22, 60);
                float next() { return w.next() * .55f + r.next() * .62f + t.next() * .55f; }
            };
            case "drip": return new Src() {
                final Grains g = new Grains(8); final float[] d = new float[(int) (RATE * .37f)]; int i, wait; final Lp l = new Lp(2400), bed = new Lp(240);
                float next() {
                    if (--wait <= 0) { wait = (int) (range(.35f, 2.6f) * RATE); float a = range(.12f, .5f); g.add(range(750, 1500), a, .05f, 9); g.add(range(1700, 2900), a * .35f, .018f, 3); }
                    float x = g.next(), e = l.f(d[i]); d[i] = x + e * .52f; i = (i + 1) % d.length;
                    return x * .8f + e * .75f + bed.f(rnd()) * .10f;
                }
            };
            case "fire": return new Fire();
            case "waves": return new Src() {
                final Wave a = new Wave(this, 0), b = new Wave(this, .5f); final Lp low = new Lp(170);
                float next() { return a.next() + b.next() * .8f + low.f(rnd()) * .16f; }
            };
            case "stream": return new Src() {
                final Grains g = new Grains(26); final Bp b = new Bp(900, .8f), b2 = new Bp(2300, .9f); final Drift d = new Drift(this, .15f, .6f);
                float next() {
                    float v = d.next();
                    if (chance(34 + 50 * v)) g.add(range(380, 1500), range(.03f, .15f), range(.012f, .04f), range(2, 14));
                    float w = rnd(); return g.next() * .85f + b.f(w) * (.05f + .04f * v) + b2.f(w) * .035f;
                }
            };
            case "cricket": return new Src() {
                final Insect[] in = {new Insect(this, 4320, .62f, 3, .10f), new Insect(this, 4710, .81f, 4, .05f), new Insect(this, 3980, 1.13f, 2, .035f)}; float p, m; final Lp bed = new Lp(500);
                float next() { float s = 0; for (Insect i : in) s += i.next(); p += 3150f / RATE; if (p > 1) p -= 1; m += 38f / RATE; if (m > 1) m -= 1; return s * 1.9f + sin(p) * (.5f + .5f * sin(m)) * .02f + bed.f(rnd()) * .08f; }
            };
            case "frog": return new Src() {
                final Frog[] f = {new Frog(this, 620, 31, .30f), new Frog(this, 480, 24, .22f), new Frog(this, 860, 42, .13f)}; final Src c = make("cricket");
                float next() { float s = 0; for (Frog x : f) s += x.next(); return s * 3.2f + c.next() * .22f; }
            };
            case "birds": return new Birds();
            case "fan": return new Src() {
                final Pink p = new Pink(); final Lp l = new Lp(1300), l2 = new Lp(1300); float a, b;
                float next() { a += 88f / RATE; if (a > 1) a -= 1; b += 9.6f / RATE; if (b > 1) b -= 1; return l2.f(l.f(p.f(rnd()))) * (.95f + .07f * sin(b)) * .46f + sin(a) * .018f + sin(a * 2) * .009f; }
            };
            case "train": return new Src() {
                final Lp low = new Lp(150), mid = new Lp(700); final Bp a = new Bp(210, 5), b = new Bp(760, 4); int t; float e; final Drift d = new Drift(this, 2, 6);
                float next() {
                    float beat = 1.12f * RATE;
                    if (t == 0 || t == (int) (.17f * RATE) || t == (int) (.56f * RATE) || t == (int) (.73f * RATE)) e = t < .5f * RATE ? 1 : .75f;
                    if (++t >= beat) t = 0;
                    e *= .99885f; float w = rnd();
                    return low.f(w) * (.95f + .35f * d.next()) + mid.f(w) * .05f + (a.f(w * e) * .55f + b.f(w * e) * .16f);
                }
            };
            case "clock": return new Src() {
                final Grains g = new Grains(8); int t; boolean o; final Lp bed = new Lp(200);
                float next() { if (--t <= 0) { t = RATE; o = !o; g.add(o ? 2350 : 1900, .34f, .0045f, 0); g.add(o ? 5200 : 4300, .13f, .002f, 0); g.add(o ? 620 : 540, .20f, .011f, 0); } return g.next() + bed.f(rnd()) * .03f; }
            };
            case "cat": return new Src() {
                final Bp a = new Bp(130, 2.2f), b = new Bp(330, 2.5f); float p, br; boolean in = true; final Lp l = new Lp(900);
                float next() {
                    br += 1f / ((in ? 1.35f : 1.15f) * RATE); if (br >= 1) { br = 0; in = !in; }
                    p += (in ? 25.5f : 22.5f) / RATE; if (p >= 1) p -= 1;
                    float env = sin(br * .5f), x = (float) Math.exp(-p * 9) * (.75f + .5f * uni()) * (.25f + env);
                    return l.f(a.f(x) * .5f + b.f(x) * .3f + rnd() * .03f * env) * .95f;
                }
            };
            case "heart": return new Src() {
                final Grains g = new Grains(6); int t; final Lp a = new Lp(260), b = new Lp(260); float sw;
                float next() {
                    int c = (int) (RATE * 60f / 64);
                    if (t == 0) { g.add(58, .85f, .055f, -3); g.add(96, .22f, .03f, -2); }
                    if (t == (int) (.31f * RATE)) { g.add(74, .52f, .042f, -3); }
                    if (++t >= c) t = 0;
                    float ph = t / (float) c; sw = .35f + .65f * Math.max(0, sin(ph * .5f + .02f));
                    return g.next() * .8f + b.f(a.f(rnd())) * sw * .85f;
                }
            };
            case "bowl": return new Src() {
                final Grains g = new Grains(30); int t; final float[] f = {174.6f, 196f, 220f, 261.6f};
                float next() {
                    if (--t <= 0) { t = (int) (range(9, 16) * RATE); float h = f[(int) (uni() * 3.99f)]; g.add(h, .16f, 6.5f, 0); g.add(h + .7f, .14f, 6.5f, 0); g.add(h * 2.71f, .075f, 3.6f, 0); g.add(h * 2.71f + 1.1f, .06f, 3.4f, 0); g.add(h * 5.18f, .022f, 1.4f, 0); }
                    return g.next();
                }
            };
            case "chime": return new Src() {
                final Grains g = new Grains(40); final Drift d = new Drift(this, 2, 7); final float[] f = {1046.5f, 1174.7f, 1318.5f, 1568, 1760, 2093, 2349}; final Bp w = new Bp(420, 1.2f);
                float next() {
                    float v = d.next(); v *= v;
                    if (chance(.25f + 5.5f * v)) { float h = f[(int) (uni() * 6.99f)], a = range(.03f, .11f); g.add(h, a, 1.3f, 0); g.add(h * 2.76f, a * .35f, .5f, 0); g.add(h * 5.4f, a * .1f, .15f, 0); }
                    return g.next() + w.f(rnd()) * .05f * v;
                }
            };
            case "lullaby": return new Lullaby();
            case "pad": return new Pad();
            default: throw new IllegalArgumentException(id);
        }
    }

    private static final class Rain extends Src {
        final Pink p = new Pink(); final Lp hp = new Lp(700), lp; final Grains g = new Grains(30); final float bed, rate, f0, f1, dec, amp; final Drift d = new Drift(this, 2.5f, 8);
        Rain(float bed, float rate, float f0, float f1, float dec, float amp, float cut) { this.bed = bed; this.rate = rate; this.f0 = f0; this.f1 = f1; this.dec = dec; this.amp = amp; lp = new Lp(cut); }
        float next() {
            float v = .8f + .4f * d.next();
            if (chance(rate * v)) { float a = uni(); g.add(range(f0, f1), a * a * a * amp + .008f, dec * range(.6f, 1.5f), 0); }
            float x = p.f(rnd()); x -= hp.f(x) * .75f;
            return (lp.f(x) * bed * 1.35f + g.next()) * v;
        }
    }

    private static final class Thunder extends Src {
        final float lo, hi; int wait = (int) (RATE * 1.5f), age; float len, near; boolean on; float b; final Lp a = new Lp(120), c = new Lp(400); final Drift d = new Drift(this, .12f, .5f);
        Thunder(float lo, float hi) { this.lo = lo; this.hi = hi; }
        float next() {
            if (!on) { if (--wait > 0) return 0; on = true; age = 0; len = range(5, 9.5f); near = uni(); a.set(70 + 90 * near); }
            float t = age++ / (float) RATE;
            if (t > len) { on = false; wait = (int) (range(lo, hi) * RATE); return 0; }
            float at = .05f + .35f * (1 - near), env = (t < at ? t / at : (float) Math.exp(-(t - at) / (len * .27f))) * Math.min(1, (len - t) * 1.5f);
            float w = rnd(); b = (b + .05f * w) / 1.02f; float m = d.next();
            return Math.max(-.95f, Math.min(.95f, (a.f(b * 6 + w * .4f) * (.55f + 1.1f * m) + c.f(w) * near * .30f * (float) Math.exp(-t * 2.2f)) * env * (.75f + .7f * near)));
        }
    }

    private static final class Wind extends Src {
        final Bp a, b; final Lp low = new Lp(190); final Drift g = new Drift(this, 1.2f, 5), h = new Drift(this, .5f, 2); final float amp, f0, f1; int c;
        Wind(float amp, float f0, float f1) { this.amp = amp; this.f0 = f0; this.f1 = f1; a = new Bp(f0, 3.2f); b = new Bp(f0 * 2, 5); }
        float next() {
            float v = g.next(), q = h.next(), w = rnd();
            if (--c <= 0) { c = 32; a.set(f0 + (f1 - f0) * (.7f * v + .3f * q)); b.set((f0 + (f1 - f0) * v) * 2.1f); }
            float e = .22f + .78f * v * v * (.7f + .6f * q);
            return (a.f(w) * .13f * e + b.f(w) * .028f * e * v + low.f(w) * (.25f + .35f * v)) * amp * 2.3f;
        }
    }

    private static final class Wave {
        final Src r; float t, len = 10, big = .8f; final Lp a = new Lp(500), b = new Lp(500); int c;
        Wave(Src r, float start) { this.r = r; t = start * len; }
        float next() {
            t += 1f / RATE;
            if (t >= len) { t = 0; len = r.range(8.5f, 13); big = r.range(.55f, 1); }
            float x = t / len, e = x < .38f ? (float) Math.pow(x / .38f, 2.2) : (float) Math.exp(-(x - .38f) * 5.2f) * (1 - (x - .38f) / .62f);     // dâng chậm, vỡ, rút dần
            if (--c <= 0) { c = 64; float hz = 260 + 3000 * e * big + (x > .38f ? 1500 * (1 - x) : 0); a.set(hz); b.set(hz); }
            return b.f(a.f(r.rnd())) * (.05f + .95f * e) * big * .92f;
        }
    }

    private static final class Fire extends Src {
        float b; final Lp roar = new Lp(320), hiss = new Lp(3500); final Drift d = new Drift(this, .08f, .4f), act = new Drift(this, .8f, 3.5f); final Grains g = new Grains(18); float pop, pd; final Bp body = new Bp(1100, 1.6f);
        float next() {
            float w = rnd(), v = d.next(), k = act.next();
            if (chance(2 + 26 * k * k)) { float u = uni(), a = .03f + .42f * u * u * u * u; pop = Math.max(pop, a); pd = decay(range(.0007f, .004f)); g.add(range(700, 3600), a * .55f, range(.0015f, .007f), 0); if (u > .93f) g.add(range(220, 480), a * .6f, .018f, 0); }
            pop *= pd; b = (b + .02f * w) / 1.015f;
            return roar.f(b) * (.75f + .9f * v) * 1.15f + body.f(w * pop) * .5f + w * pop * .35f + g.next() + hiss.f(w) * .016f * (.5f + k);
        }
    }

    private static final class Insect {
        final Src r; final float hz, gap, amp; final int n; float p; int t;
        Insect(Src r, float hz, float gap, int n, float amp) { this.r = r; this.hz = hz; this.gap = gap; this.n = n; this.amp = amp; t = (int) (gap * RATE * r.uni()); }
        float next() {
            p += hz / RATE; if (p > 1) p -= 1;
            if (--t < 0) t = (int) (gap * RATE * r.range(.93f, 1.09f));
            float age = gap - t / (float) RATE, per = .027f;
            if (age < 0 || age >= n * per) return 0;
            float x = age / per; x -= (int) x;
            return sin(p) * sin(Math.min(1, x / .7f) * .5f) * amp;
        }
    }

    private static final class Frog {
        final Src r; final float hz, rate, amp; float p; int t, len, i; final Bp b; float e;
        Frog(Src r, float hz, float rate, float amp) { this.r = r; this.hz = hz; this.rate = rate; this.amp = amp; b = new Bp(hz, 7); t = (int) (r.range(.3f, 4) * RATE); }
        float next() {
            if (len <= 0) { if (--t <= 0) { len = (int) (r.range(.28f, .5f) * RATE); i = 0; t = (int) (r.range(.7f, 4.5f) * RATE); } }
            else { len--; if (i++ % (int) (RATE / rate) == 0) e = 1; }
            e *= .991f;
            return b.f(e * (.6f + .4f * r.rnd()) + 1e-9f * r.rnd()) * amp * .8f;
        }
    }

    private static final class Birds extends Src {
        final Lp l = new Lp(1500), l2 = new Lp(500); final Drift d = new Drift(this, 1.5f, 5); final B[] b = {new B(2600, .10f), new B(3400, .07f), new B(4300, .045f)};
        final class B { final float hz, amp; int wait, n, t, len, gap; float f, df, p, base; B(float hz, float amp) { this.hz = hz; this.amp = amp; wait = (int) (range(.2f, 4) * RATE); }
            float next() {
                if (len > 0) { float x = t++ / (float) len; if (t >= len) { len = 0; wait = --n > 0 ? gap : (int) (range(1.6f, 7) * RATE); } p += f / RATE; f += df; if (p > 1) p -= 1; return (sin(p) + .12f * sin(p * 2)) * sin(x * .5f) * amp; }
                if (--wait <= 0) { if (n <= 0) { n = 2 + (int) (uni() * 6); base = hz * range(.85f, 1.2f); gap = (int) (range(.05f, .16f) * RATE); } len = (int) (range(.05f, .16f) * RATE); t = 0; f = base * range(.88f, 1.15f); df = base * range(-.5f, .7f) / RATE / .1f * .35f; }
                return 0;
            } }
        float next() { float w = rnd(), x = l.f(w); x -= l2.f(x); return x * (.05f + .10f * d.next()) + (b[0].next() + b[1].next() + b[2].next()) * 1.7f; }
    }

    /** Hai bài ru đã hết bản quyền: Brahms Lullaby (1868) và Twinkle (thế kỷ 18), chơi chậm bằng tiếng hộp nhạc. */
    private static final class Lullaby extends Src {
        static final String A = "E1E1G4E1E1G4E1G1c2B3A1A2G2D1E1F2D2D1E1F4D1F1B1A1G2B2c4C1C1c4A1F1G4E1C1F2G2A2G4C1C1c4A1F1G4E1C1F2E2D2C8",
            B = "C2C2G2G2A2A2G4F2F2E2E2D2D2C4G2G2F2F2E2E2D4G2G2F2F2E2E2D4C2C2G2G2A2A2G4F2F2E2E2D2D2C8";
        static final String N = "CDEFGABc"; static final float[] H = {523.3f, 587.3f, 659.3f, 698.5f, 784, 880, 987.8f, 1046.5f};
        final Grains g = new Grains(30); String s = A; int i, t;
        float next() {
            if (--t <= 0) {
                if (i >= s.length()) { s = s == A ? B : A; i = 0; t = RATE * 3; return g.next(); }
                float h = H[N.indexOf(s.charAt(i))]; int l = s.charAt(i + 1) - '0'; i += 2; t = (int) (l * .36f * RATE * range(.98f, 1.03f));
                float a = range(.13f, .17f); g.add(h, a, .75f, 0); g.add(h * 2.003f, a * .4f, .4f, 0); g.add(h * 4.1f, a * .13f, .09f, 0); if (l >= 2) g.add(h / 2, a * .4f, .9f, 0);
            }
            return g.next();
        }
    }

    private static final class Pad extends Src {
        static final float[][] C = {{130.8f, 196, 246.9f, 329.6f, 293.7f}, {110, 164.8f, 261.6f, 329.6f, 246.9f}, {87.3f, 174.6f, 220, 329.6f, 261.6f}, {98, 146.8f, 246.9f, 293.7f, 392}};
        final float[] p = new float[10], f = new float[10], a = new float[10]; int c, t; float lfo;
        float next() {
            if (--t <= 0) { t = 11 * RATE; int o = c % 2 * 5; for (int i = 0; i < 5; i++) f[o + i] = C[c % 4][i]; c++; }
            lfo += .07f / RATE; if (lfo > 1) lfo -= 1;
            float s = 0; int cur = (c - 1) % 2;
            for (int i = 0; i < 10; i++) { a[i] += ((i / 5 == cur ? 1 : 0) - a[i]) * (1f / (3.2f * RATE)); if (a[i] < 1e-3f) continue; p[i] += f[i] / RATE; if (p[i] > 1) p[i] -= 1; s += (sin(p[i]) + .22f * sin(p[i] * 2 + lfo)) * a[i] * (.72f + .28f * sin(lfo * (1 + i % 3) + i * .13f)); }
            return s * .062f;
        }
    }

    // ------------------------------------------------------------------ trộn
    static final class Mix {
        private final Map<String, Src> src = new LinkedHashMap<>();
        private final Map<String, float[]> gain = new LinkedHashMap<>();                // {đang có, muốn tới}

        /** 0 = tắt dần rồi bỏ nguồn. */
        synchronized void set(String id, int vol) {
            float[] g = gain.get(id);
            if (g == null) { if (vol <= 0) return; src.put(id, source(id)); gain.put(id, g = new float[]{0, 0}); }
            g[1] = (float) Math.pow(vol / 100.0, 1.5) * 1.5f;
        }

        /** Bản thu vừa tải xong: chuyển êm sang. */
        void renew(String id) {
            byte[] b = Tapes.get(id);
            synchronized (this) { Src s = src.get(id); if (b != null && s != null && !(s instanceof Tapes.Tape) && !(s instanceof Tapes.Swap)) src.put(id, new Tapes.Swap(s, new Tapes.Tape(b, false))); }
        }

        synchronized boolean empty() { return src.isEmpty(); }

        synchronized void fill(short[] out, int n) {
            float[] b = new float[n];
            java.util.Iterator<Map.Entry<String, Src>> it = src.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<String, Src> e = it.next();
                float[] g = gain.get(e.getKey());
                Src s = e.getValue();
                float v = g[0], a = 1f / (.45f * RATE);
                for (int i = 0; i < n; i++) { v += (g[1] - v) * a * 3; b[i] += s.next() * v; }
                g[0] = v;
                if (g[1] == 0 && v < .002f) { it.remove(); gain.remove(e.getKey()); }
            }
            for (int i = 0; i < n; i++) { float x = b[i]; if (x > .6f || x < -.6f) x = Math.signum(x) * (.6f + .38f * (float) Math.tanh((Math.abs(x) - .6f) / .38f)); out[i] = (short) (x * 32000); }
        }
    }
}
