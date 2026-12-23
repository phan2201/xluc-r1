package vn.r1.troly;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Bộ vẽ đèn: tính màu cho từng bóng theo thời gian. R1 có 15 bóng RGB ở đế (vòng tròn) và 24 bóng trắng ở vành trên.
 * Thuần tính toán (không Android). Trang điều khiển có bản dịch JavaScript của các hàm base() / rim() để xem trước:
 * sửa một bên thì sửa cả bên kia (Tests so khớp bằng các giá trị mẫu trong test/led-golden.txt, sinh bởi tools/led_golden.js).
 */
final class LedArt {
    private LedArt() { }
    static final int BASE = 15, RIM = 24;

    /** Dải màu: mã | tên | các màu nối vòng. */
    static final String[] PALETTES = {
        "rainbow|Cầu vồng|ff0000,ff7a00,ffe000,28ff00,00ffa8,0090ff,5a00ff,ff00b4",
        "aurora|Cực quang|00ff87,00e5c8,0091ff,7a3cff,00ffb0",
        "ocean|Đại dương|001eff,0072ff,00d4ff,00ffc8,0050ff",
        "sunset|Hoàng hôn|ff2a00,ff7a00,ffb400,ff2d6f,8a1cff",
        "sunrise|Bình minh|ff3c6e,ff7a3c,ffc850,ffe6a0,ff9a5a",
        "lava|Dung nham|ff0000,ff3200,ff8200,ffc800,c80000",
        "forest|Rừng xanh|00a028,50ff28,b4ff00,00ff78,008c50",
        "candy|Kẹo ngọt|ff4fa0,ffa0dc,8c78ff,50dcff,ffc878",
        "galaxy|Ngân hà|2800ff,8c00ff,ff00c8,3c50ff,00b4ff",
        "neon|Neon|ff00a0,7800ff,00c8ff,00ffc8,ff00dc",
        "cyber|Cyberpunk|ffe600,ff0078,00f0ff,7800ff",
        "sakura|Anh đào|ff5a96,ffa0be,ffdce6,ff78b4,d25aff",
        "gold|Vàng kim|ff9600,ffc828,ffe68c,ff7800",
        "ice|Băng giá|b4f0ff,50c8ff,0078ff,dcfaff,78dcff",
        "mint|Bạc hà|00ffaa,78ffd2,00dcff,b4ffc8",
        "peacock|Lông công|00c88c,00a0ff,3c28ff,00ffd2,a0e600",
        "tropic|Nhiệt đới|ff5000,ffd200,00ff96,00b4ff,ff3cb4",
        "love|Tình yêu|ff0028,ff3c78,ff82b4,ff0064,c80050",
        "royal|Hoàng gia|5000ff,a028ff,ffb400,7800c8",
        "fireice|Lửa và băng|ff2800,ff7800,00b4ff,0032ff",
        "toxic|Chất độc|78ff00,c8ff00,00ff3c,a000ff",
        "xmas|Giáng sinh|ff0000,ff0000,00ff14,00ff14,ffffff",
        "tet|Tết|ff0000,ff5000,ffc800,ff1e00,ffdc50",
        "halloween|Halloween|ff6400,ff2800,8c00ff,50ff00,ff8c00",
        "vietnam|Cờ đỏ sao vàng|ff0000,ff0a00,ffd200,ff0000",
        "siri|Siri|00d2ff,3c78ff,b43cff,ff3c96,ff8c50",
        "alexa|Alexa|0028ff,00c8ff,00ffff,0064ff",
        "google|Google|4285f4,ea4335,fbbc05,34a853",
        "white|Trắng ấm|ffb464,ffdcaa,fff0dc,ffc882",
        "police|Cảnh sát|ff0000,ff0000,0028ff,0028ff",
        "custom|Màu của bạn|",
    };

    /** Hiệu ứng: mã | tên | kiểu | dải màu | tốc độ | hệ số | vành đi kèm | nhóm | cách gọi bằng giọng nói. */
    static final String[] EFFECTS = {
        "rainbow|🌈 Cầu vồng xoay|flow|rainbow|1|1|spin|flow|cầu vồng,bảy màu,7 màu,nhiều màu",
        "rainbow2|🌈 Cầu vồng đôi|flow|rainbow|1.2|2|twin|flow|cầu vồng đôi",
        "aurora|🌌 Cực quang|aurora|aurora|1|1|wave|nature|cực quang",
        "ocean|🌊 Sóng đại dương|shimmer|ocean|1|1|wave|nature|đại dương,biển xanh,sóng biển",
        "sunset|🌅 Hoàng hôn|plasma|sunset|.7|1|breathe|nature|hoàng hôn",
        "sunrise|🌄 Bình minh|tide|sunrise|.6|1|tide|nature|bình minh",
        "fire|🔥 Ngọn lửa|fire|lava|1|1|flicker|nature|ngọn lửa,lửa",
        "lava|🌋 Đèn dung nham|lava|lava|.8|1|breathe|nature|dung nham",
        "forest|🌲 Rừng xanh|swirl|forest|.8|1|twinkle|nature|rừng xanh,rừng",
        "rain|🌧️ Mưa rơi|ripple|ice|1|1|twinkle|nature|mưa rơi,mưa",
        "firefly|✨ Đom đóm|twinkle|mint|.7|1|twinkle|nature|đom đóm",
        "stars|⭐ Bầu trời sao|twinkle|galaxy|1|1|twinkle|nature|bầu trời sao,sao trời",
        "sakura|🌸 Hoa anh đào|drops|sakura|.8|1|wave|nature|anh đào",
        "galaxy|🪐 Ngân hà|swirl|galaxy|1|1|spin|flow|ngân hà,vũ trụ",
        "neon|💜 Neon trôi|flow|neon|.9|1|spin|flow|neon",
        "cyber|🤖 Cyberpunk|pinwheel|cyber|1.2|1|quad|flow|cyberpunk",
        "candy|🍬 Kẹo ngọt|swirl|candy|1|1|wave|flow|kẹo ngọt",
        "peacock|🦚 Lông công|plasma|peacock|1|1|wave|flow|lông công",
        "tropic|🍹 Nhiệt đới|shimmer|tropic|1|1|twin|flow|nhiệt đới",
        "fireice|❄️ Lửa và băng|dna|fireice|1|1|twin|flow|lửa và băng",
        "dna|🧬 Xoắn kép|dna|neon|1|1|twin|flow|xoắn kép",
        "pinwheel|🎡 Chong chóng|pinwheel|rainbow|1|1|quad|flow|chong chóng",
        "plasma|🔮 Plasma|plasma|neon|1.2|1|spin|flow|plasma",
        "comet|☄️ Sao chổi|comet|rainbow|1|1|spin|run|sao chổi",
        "comet3|☄️ Ba sao chổi|comet|neon|1|3|quad|run|ba sao chổi",
        "meteor|🌠 Mưa sao băng|comet|ice|1.5|2|spin|run|sao băng",
        "scanner|👁️ Quét qua lại|scanner|rainbow|1|1|scan|run|quét",
        "chase|🎪 Đèn chạy đuổi|chase|rainbow|1|1|quad|run|chạy đuổi",
        "wipe|🖌️ Quét sơn|wipe|rainbow|1|1|spin|run|quét sơn",
        "meet|💥 Va chạm|meet|galaxy|1|1|meet|run|va chạm",
        "tide|🌙 Thủy triều|tide|ocean|1|1|tide|calm|thủy triều",
        "breathe|🫁 Dải màu thở|breathe|rainbow|1|1|breathe|calm|nhịp thở,thở",
        "calm|🧘 Thư giãn|breathe|aurora|.5|1|breathe|calm|thư giãn",
        "candle|🕯️ Nến ấm|fire|white|.5|1|flicker|calm|nến",
        "warm|🛋️ Trắng ấm|static|white|1|1|on|calm|trắng ấm",
        "still|🎨 Dải màu đứng yên|static|rainbow|1|1|on|calm|đứng yên",
        "solid|⬤ Một màu|solid|custom|1|1|on|calm|",
        "gold|🏆 Vàng kim|shimmer|gold|.8|1|spin|calm|vàng kim",
        "love|💓 Nhịp tim|heart|love|1|1|heart|party|nhịp tim,trái tim",
        "firework|🎆 Pháo hoa|firework|rainbow|1|1|beatless|party|pháo hoa",
        "confetti|🎉 Pháo giấy|drops|tropic|1.6|1|twinkle|party|pháo giấy",
        "xmas|🎄 Giáng sinh|pinwheel|xmas|.6|1|twinkle|party|giáng sinh,noel",
        "tet|🧧 Tết|shimmer|tet|1|1|twin|party|tết",
        "vietnam|🇻🇳 Cờ đỏ sao vàng|swirl|vietnam|.8|1|spin|party|cờ đỏ,việt nam",
        "halloween|🎃 Halloween|lava|halloween|1|1|flicker|party|halloween,ma quái",
        "police|🚓 Cảnh sát|police|police|1|1|twin|party|cảnh sát",
        "strobe|⚡ Chớp|strobe|rainbow|1|1|strobe|party|chớp,nhấp nháy,nháy",
        "mspec|🎚️ Phổ âm thanh|m_spec|rainbow|1|1|spec|music|phổ âm thanh,theo nhạc,nhảy theo",
        "mwave|🔊 Sóng âm lan tỏa|m_wave|neon|1|1|vu|music|sóng âm",
        "mpulse|🥁 Nhịp trống|m_pulse|sunset|1|1|beat|music|nhịp trống",
        "mripple|💧 Gợn theo nhịp|m_ripple|ocean|1|1|beat|music|gợn theo nhịp",
        "mparty|🪩 Sàn nhảy|m_party|rainbow|1|1|beat|music|sàn nhảy,disco",
        "mvu|📶 Cột âm lượng|m_vu|forest|1|1|vu|music|cột âm lượng",
        "mtri|🎛️ Trầm · giữa · cao|m_tri|cyber|1|1|spec|music|ba dải",
    };

    static final String[] RIMS = {"off|Tắt", "on|Sáng đều", "spin|Vệt sáng chạy", "twin|Hai vệt chạy", "quad|Bốn vệt chạy", "scan|Quét qua lại", "wave|Sóng sáng", "breathe|Nhịp thở",
        "tide|Dâng rồi hạ", "twinkle|Lấp lánh", "flicker|Bập bùng", "meet|Va chạm", "heart|Nhịp tim", "clock|Đồng hồ kim", "vu|Mức âm lượng nhạc", "beat|Theo nhịp trống", "spec|Phổ âm thanh"};

    static String[] effect(String id) {
        for (String e : EFFECTS) if (e.startsWith(id + "|")) return e.split("\\|", -1);
        return EFFECTS[0].split("\\|", -1);
    }

    static boolean hasEffect(String id) { for (String e : EFFECTS) if (e.startsWith(id + "|")) return true; return false; }

    /** Hiệu ứng khớp câu nói ("đèn cực quang"): tên dài nhất thắng; null nếu không có. */
    static String byVoice(String text) {
        String p = " " + text + " ", best = null;
        int len = 0;
        for (String e : EFFECTS) {
            String[] f = e.split("\\|", -1);
            for (String w : f[8].split(",")) if (w.length() > len && p.contains(" " + w + " ")) { best = f[0]; len = w.length(); }
        }
        return best;
    }

    private static final Map<String, double[][]> PAL = new LinkedHashMap<>();
    static {
        for (String p : PALETTES) { String[] f = p.split("\\|", -1); PAL.put(f[0], colors(f[2])); }
    }

    /** "ff0000,00ff00" → {{1,0,0},{0,1,0}}; bỏ màu sai, không còn màu nào thì trắng. */
    static double[][] colors(String csv) {
        java.util.List<double[]> l = new java.util.ArrayList<>();
        for (String h : (csv == null ? "" : csv).split(",")) {
            h = h.trim().replace("#", "");
            if (!h.matches("[0-9a-fA-F]{6}") || l.size() >= 8) continue;
            int c = Integer.parseInt(h, 16);
            l.add(new double[]{(c >> 16 & 255) / 255.0, (c >> 8 & 255) / 255.0, (c & 255) / 255.0});
        }
        if (l.isEmpty()) l.add(new double[]{1, 1, 1});
        return l.toArray(new double[0][]);
    }

    static double[][] palette(String id, String custom) {
        double[][] p = "custom".equals(id) ? null : PAL.get(id);
        return p != null ? p : colors(custom);
    }

    /** Thông tin nhạc / giờ cho một khung hình. */
    static final class Ear {
        double level, bass, mid, treb, beat, beatAge = 9;      // 0..1; beat tắt dần sau mỗi nhịp trống
        int beats;
        final double[] band = new double[8], hist = new double[12];   // phổ thấp → cao; mức vừa qua (0 = mới nhất)
        double dawn;                                           // bình minh: 0 = tối, 1 = sáng hẳn
        double hour;                                           // giờ dạng thập phân (đồng hồ kim)
    }

    // ------------------------------------------------------------------ công cụ
    static double fr(double x) { return x - Math.floor(x); }
    static double cl(double x) { return x < 0 ? 0 : x > 1 ? 1 : x; }
    static double sn(double x) { return Math.sin(2 * Math.PI * x); }
    static double hs(double n) { return fr(Math.sin(n * 12.9898 + 4.1414) * 43758.5453); }
    /** Khoảng cách trên vòng tròn, 0..0.5. */
    static double ring(double a, double b) { double d = Math.abs(fr(a) - fr(b)); return d > .5 ? 1 - d : d; }
    static double noise(double x, double seed) {
        double i = Math.floor(x), f = x - i;
        f = f * f * (3 - 2 * f);
        return hs(i + seed * 57) * (1 - f) + hs(i + 1 + seed * 57) * f;
    }

    /** Màu ở vị trí x trên dải nối vòng; trộn theo bình phương cho màu giữa hai mốc không bị xỉn. */
    static double[] at(double[][] p, double x) {
        if (p.length == 1) return p[0].clone();
        double q = fr(x) * p.length;
        int i = (int) q % p.length;
        double f = q - Math.floor(q);
        double[] a = p[i], b = p[(i + 1) % p.length], o = new double[3];
        for (int c = 0; c < 3; c++) o[c] = Math.sqrt(a[c] * a[c] * (1 - f) + b[c] * b[c] * f);
        return o;
    }

    private static double[] mul(double[] c, double v) { c[0] *= v; c[1] *= v; c[2] *= v; return c; }
    private static double[] add(double[] a, double[] b, double v) { for (int i = 0; i < 3; i++) a[i] += b[i] * v; return a; }
    private static double[] mix(double[] a, double[] b, double f) { for (int i = 0; i < 3; i++) a[i] = a[i] * (1 - f) + b[i] * f; return a; }
    /** Sáng quá mức thì hạ đều ba kênh, giữ đúng sắc màu. */
    private static double[] cap(double[] c) { double m = Math.max(c[0], Math.max(c[1], c[2])); return m > 1 ? mul(c, 1 / m) : c; }
    private static final double[] WHITE = {1, 1, 1};

    /** Độ sáng vệt sao chổi: d = khoảng cách sau đầu (0..1 vòng), len = độ dài đuôi, px = bề rộng một bóng. */
    static double tail(double d, double len, double px) {
        if (d < len) { double v = 1 - d / len; return v * v; }
        return d > 1 - px ? (d - 1 + px) / px : 0;                       // mép trước sáng dần: vệt trôi mượt, không nhảy từng bóng
    }

    static double pulse(double t) {                                      // hai nhịp tim rồi nghỉ, chu kỳ 1,2 giây
        double x = fr(t / 1.2) * 1.2;
        double a = x < .35 ? Math.exp(-x * 9) * cl(x * 30) : 0, y = x - .28;
        return cl(a + (y > 0 ? .75 * Math.exp(-y * 7) * cl(y * 30) : 0));
    }

    // ------------------------------------------------------------------ đèn đế: màu của bóng i lúc T (giây, đã nhân tốc độ)
    static double[] base(String kind, double[][] p, int i, double T, double k, Ear a) {
        double u = i / (double) BASE, px = 1.0 / BASE, x, v, d, f, c;
        double[] o;
        switch (kind) {
            case "flow": return at(p, u * k - T * .12);
            case "shimmer": return mul(at(p, u - T * .08), .42 + .58 * (.5 + .5 * sn(u * 2 + T * .35)) * (.75 + .25 * sn(u * 3 - T * .21)));
            case "swirl": return mix(at(p, u - T * .10), at(p, .5 - u + T * .07), .5 + .5 * sn(u + T * .06));
            case "breathe": v = (1 - Math.cos(2 * Math.PI * T / 4.5)) / 2; return mul(at(p, u * .6 - T * .035), .07 + .93 * Math.pow(v, 1.6));
            case "comet": {
                d = fr(T * .32 - u);
                double h = fr(d * k) / k;
                v = tail(fr(d * k), Math.min(.92, .5 + .12 * k), px * k);
                return mul(at(p, T * .05 + h * 1.4 + Math.floor(d * k) / k), v);
            }
            case "scanner": { x = fr(T * .28) * 2; double pos = (x < 1 ? x : 2 - x) * (BASE - 1); d = i - pos; return mul(at(p, u + T * .05), .03 + .97 * Math.exp(-d * d / 3.2)); }
            case "aurora": x = .5 + .27 * sn(u + T * .05) + .23 * sn(u * 2 - T * .037 + .2); v = .5 + .3 * sn(u + T * .09 + .3) + .2 * sn(u * 2 - T * .13); return mul(at(p, x * .8 + T * .012), .12 + .88 * cl(v));
            case "plasma": x = (sn(u + T * .10) + sn(u * 2 - T * .13) + sn(T * .07 + .3)) / 6 + .5; return at(p, x + T * .02);
            case "fire": { double n = .6 * noise(i * .8 + T * .4, Math.floor(i / 5.0)) + .4 * noise(T * 3.1 + i * 7.3, 3); return mul(at(p, .02 + n * .55), .22 + .78 * cl(n * 1.25 - .1)); }
            case "lava": {
                o = mul(at(p, T * .02 + u * .3), .10);
                for (int q = 0; q < 3; q++) { d = ring(u, .5 + .5 * sn(T * .021 * (q + 1.3) + q * .37)) / .13; add(o, at(p, q / 3.0 + T * .02), Math.exp(-d * d)); }
                return cap(o);
            }
            case "twinkle": {
                o = mul(at(p, u - T * .03), .10);
                double ph = T * .55 + hs(i) * 10; c = Math.floor(ph); f = ph - c;
                if (hs(i * 7.0 + c * 13) > .42) add(o, mix(at(p, hs(i * 3.0 + c * 5)), WHITE, .25), cl(f * 7) * (1 - f) * (1 - f));
                return o;
            }
            case "drops": {
                double ph = T * .7 + hs(i + 40) * 10; c = Math.floor(ph); f = ph - c;
                return hs(i * 5.0 + c * 11) > .3 ? mul(at(p, hs(i * 2.0 + c * 7)), cl(f * 9) * Math.pow(1 - f, 1.7)) : new double[3];
            }
            case "ripple": {
                o = mul(at(p, u - T * .04), .07);
                for (int q = 0; q < 3; q++) {
                    double ph = T * .42 + q / 3.0; c = Math.floor(ph); f = ph - c;
                    d = (ring(u, hs(c * 3 + q * 17)) * 2 - f * 1.05) * 5.5;
                    add(o, at(p, hs(c + q * 5)), Math.exp(-d * d) * (1 - f) * cl(f * 7));
                }
                return o;
            }
            case "chase": v = .5 + .5 * Math.cos(2 * Math.PI * (u * 3 - T * .5)); return mul(at(p, u - T * .06), .02 + .98 * v * v);
            case "wipe": { double q = T * .2; c = Math.floor(q); f = (q - c) * (1 + px * 2); v = cl((f - u) / (px * 2)); return mix(at(p, (c - 1) * .27 + u * .35), at(p, c * .27 + u * .35), v); }
            case "meet": {
                f = fr(T * .38); x = ring(u, 0); c = Math.floor(T * .38);
                if (f < .62) { double h = f / .62 * .5; d = h - x; v = d >= 0 ? Math.pow(cl(1 - d / .3), 2) : cl(1 + d / px); return mul(at(p, c * .21 + (u < .5 ? 0 : .4) + d * .5), v); }
                double g = (f - .62) / .38; return mul(mix(at(p, c * .21 + x), WHITE, cl(1 - g * 3)), (1 - g) * (1 - g));
            }
            case "tide": { double l = .5 - .5 * Math.cos(2 * Math.PI * T / 7); d = ring(u, 0) * 2; return mul(at(p, d * .7 - T * .05), .05 + .95 * cl((l * 1.15 - d) / .18)); }
            case "dna": { double s = .5 + .5 * sn(u * 2 - T * .28); return add(mul(at(p, T * .03), Math.pow(s, 2.2)), at(p, .5 + T * .03), Math.pow(1 - s, 2.2)); }
            case "pinwheel": { double q = (u - T * .14) * p.length; c = Math.floor(q); f = cl((q - c - .7) / .3); int n = p.length; return mix(p[(int) (((c % n) + n) % n)].clone(), p[(int) (((c + 1) % n + n) % n)], f); }
            case "heart": d = ring(u, 0) * 2; return mul(at(p, d * .5 + T * .02), .04 + .96 * pulse(T - d * .16));
            case "firework": {
                o = new double[3];
                for (int q = 0; q < 2; q++) {
                    double ph = T * .55 + q * .5; c = Math.floor(ph); f = ph - c;
                    d = ring(u, hs(c * 2.0 + q * 31)); double R = Math.sqrt(f) * .42;
                    double e = (d - R) * 11, s = d < R ? .45 * hs(i * 9.0 + Math.floor(T * 9)) : 0;
                    add(o, mix(at(p, hs(c * 5.0 + q * 3)), WHITE, cl(1 - f * 9)), (Math.exp(-e * e) + s) * (1 - f) * (1 - f));
                }
                return o;
            }
            case "police": { x = fr(T * .9); boolean l = x < .5; double q = fr(x * 2) * 3; v = q < 2 && fr(q) < .55 ? 1 : .05; return mul(at(p, l == u < .5 ? (l ? .1 : .6) : 0), l == u < .5 ? v : 0); }
            case "strobe": x = fr(T * 2.2); return mul(at(p, u * .5 + Math.floor(T * 2.2) * .17), x < .22 ? 1 : .03);
            case "dawn": { x = a.dawn; o = x < .5 ? mix(new double[]{1, .12, 0}, new double[]{1, .5, .08}, x * 2) : mix(new double[]{1, .5, .08}, new double[]{1, .86, .6}, x * 2 - 1); return mul(o, (.04 + .96 * Math.pow(x, 1.5)) * (.9 + .1 * sn(u - T * .05))); }
            case "static": return at(p, u * k);
            case "solid": return p[0].clone();
            // ---- theo nhạc
            case "m_spec": d = Math.abs(i - 7); return mul(at(p, d / 8 + T * .03), .05 + .95 * a.band[(int) Math.min(7, d)]);
            case "m_wave": d = Math.abs(i - 7); return mul(at(p, d * .07 + T * .06), .05 + .95 * a.hist[(int) d]);
            case "m_pulse": return mul(at(p, u - T * .10 - a.beats * .06), .10 + .90 * cl(a.beat + a.bass * .25));
            case "m_ripple": d = ring(u, 0) * 2; x = (d - a.beatAge * 2.2) * 4.5; return add(mul(at(p, u - T * .06), .08 + .35 * a.mid), at(p, a.beats * .19), Math.exp(-x * x) * cl(1.2 - a.beatAge * 1.6));
            case "m_party": return mul(at(p, u + hs(a.beats) + T * .05), .15 + .85 * a.beat);
            case "m_vu": d = Math.abs(i - 7) / 7.0; return mul(at(p, d * .6 + T * .02), .03 + .97 * cl((a.level * 1.12 - d) / .16));
            case "m_tri": { int z = i / 5; d = Math.abs(i % 5 - 2) / 2.5; double e = z == 0 ? a.bass : z == 1 ? a.mid : a.treb; return mul(at(p, z / 3.0 + T * .03), .04 + .96 * cl((e * 1.3 - d) / .35 + .1 * e)); }
            // ---- lúc trò chuyện
            case "listen": v = .35 + .65 * cl(a.level * 1.4); d = ring(u, 0) * 2; return mul(at(p, u * .8 - T * .16), cl(v * (1.1 - d * .35 * (1 - a.level))));
            case "think": d = fr(T * .75 - u); return mul(at(p, u - T * .3), .10 + .90 * Math.max(tail(d, .6, px), tail(fr(d + .5), .6, px)));
            case "speak": d = Math.abs(i - 7) / 7.0; return mul(at(p, u * .7 - T * .12), .16 + .84 * cl(a.hist[(int) (Math.abs(i - 7) / 2)] * 1.3 - d * .15));
            case "ring": v = .5 + .5 * sn(T * 1.1); return mul(at(p, u + T * .6), .15 + .85 * v);
            default: return new double[3];
        }
    }

    // ------------------------------------------------------------------ vành trên: độ sáng bóng j (chỉ màu trắng)
    static double rim(String kind, int j, double T, Ear a) {
        double u = j / (double) RIM, px = 1.0 / RIM, d, x, v;
        switch (kind) {
            case "on": return 1;
            case "spin": return tail(fr(T * .32 - u), .45, px);
            case "twin": d = fr(T * .25 - u); return tail(fr(d * 2), .6, px * 2);
            case "quad": d = fr(T * .2 - u); return tail(fr(d * 4), .7, px * 4);
            case "scan": x = fr(T * .28) * 2; d = ring(u, (x < 1 ? x : 2 - x)) * RIM; return Math.exp(-d * d / 5);
            case "wave": return .08 + .92 * Math.pow(.5 + .5 * sn(u * 2 - T * .22), 2);
            case "breathe": v = (1 - Math.cos(2 * Math.PI * T / 4.5)) / 2; return .04 + .96 * Math.pow(v, 1.6);
            case "tide": v = .5 - .5 * Math.cos(2 * Math.PI * T / 7); return cl((v * 1.1 - ring(u, 0) * 2) / .12);
            case "twinkle": { x = T * .6 + hs(j + 90) * 10; double c = Math.floor(x), f = x - c; return hs(j * 7.0 + c * 13) > .6 ? cl(f * 7) * (1 - f) * (1 - f) : .02; }
            case "flicker": return .15 + .5 * noise(T * 4 + j * 3.7, 5) * noise(T * 1.3, 8) + .2 * noise(T * 2.2, 6);
            case "meet": { double f = fr(T * .38); x = ring(u, 0); if (f < .62) { d = f / .62 * .5 - x; return d >= 0 ? Math.pow(cl(1 - d / .25), 2) : cl(1 + d / px); } x = 1 - (f - .62) / .38; return x * x; }
            case "heart": return .03 + .97 * pulse(T);
            case "beatless": return Math.pow(1 - fr(T * .55), 5) * .8;
            case "strobe": return fr(T * 2.2) < .22 ? 1 : 0;
            case "dawn": return cl(a.dawn * 1.5 - .5) * (.8 + .2 * sn(u - T * .08));
            case "clock": { double m = fr(a.hour), h = fr(a.hour / 12); return Math.max(Math.max(cl(1 - ring(u, h) * RIM), .55 * cl(1 - ring(u, m) * RIM)), j % 6 == 0 ? .06 : 0); }
            case "vu": return cl((a.level * 1.1 - ring(u, 0) * 2) / .1);
            case "beat": return .03 + .97 * a.beat;
            case "spec": return .02 + .98 * a.band[(int) Math.min(7, ring(u, 0) * 2 * 8)];
            // ---- lúc trò chuyện
            case "listen": d = ring(u, 0) * 2; x = cl(T * 2.6); return x < 1 ? cl((x * 1.1 - (1 - d)) / .15) : .30 + .70 * cl(a.level * 1.5);
            case "think": d = fr(T * .75 - u); return Math.max(tail(d, .4, px), tail(fr(d + .5), .4, px));
            case "speak": return .12 + .88 * cl((a.level * 1.5 - ring(u, 0) * 2 * .8) / .3);
            case "ring": return fr(T * 1.1) < .5 ? 1 : .1;
            default: return 0;
        }
    }

    /** Sáng cảm nhận (0..1) → mức PWM 0..255. */
    static int pwm(double v, double bright) {
        v = cl(v) * bright;
        return v <= .004 ? 0 : (int) Math.max(1, Math.round(Math.pow(v, 2.2) * 255));
    }
}
