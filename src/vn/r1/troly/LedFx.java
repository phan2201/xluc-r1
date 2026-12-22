package vn.r1.troly;

/**
 * Đường lùi khi loa không cho điều khiển từng bóng: dịch vụ msgcenter chỉ có 7 màu cho cả đế (500 đỏ, 252 cam, 501 xanh lá, 255 xanh ngọc,
 * 502 xanh dương, 253 tím, 202 trắng thở; 504 tắt) và viền bật / tắt (503 / 505). Hiệu ứng mới được quy về mã gần nhất.
 */
final class LedFx {
    private LedFx() { }

    static final String RGB_OFF = "504", RIM_ON = "503", RIM_OFF = "505";

    /** Mã đế gần nhất với màu của khung hình (15 x RGB, 0..1). */
    static int nearest(double[][] base, double bright) {
        double[] c = base[0];
        if (Math.max(c[0], Math.max(c[1], c[2])) < .25 * bright) for (double[] x : base) if (sum(x) > sum(c)) c = x;   // bóng 0 đang tối: lấy bóng sáng nhất
        double mx = Math.max(c[0], Math.max(c[1], c[2])), mn = Math.min(c[0], Math.min(c[1], c[2]));
        if (mx < .14 * bright) return 504;
        if ((mx - mn) / mx < .3) return 202;
        double h = mx == c[0] ? (c[1] - c[2]) / (mx - mn) : mx == c[1] ? 2 + (c[2] - c[0]) / (mx - mn) : 4 + (c[0] - c[1]) / (mx - mn);
        h = (h * 60 + 360) % 360;
        return h < 14 || h >= 340 ? 500 : h < 68 ? 252 : h < 160 ? 501 : h < 198 ? 255 : h < 252 ? 502 : 253;
    }

    private static double sum(double[] c) { return c[0] + c[1] + c[2]; }

    static int rimCode(double[] rim) { double m = 0; for (double v : rim) m = Math.max(m, v); return m > .3 ? 503 : 505; }

    /** Mã màu (lệnh nói) → màu RGB cho hiệu ứng "một màu". */
    static String hex(int code) {
        switch (code) {
            case 500: return "ff0000"; case 252: return "ff6a00"; case 501: return "00ff20"; case 255: return "00ffc8";
            case 502: return "0040ff"; case 253: return "b400ff"; default: return "ffffff";
        }
    }

    /** Kiểu đèn của bản ≤ 2.16 → hiệu ứng mới. */
    static String fromOld(String mode) {
        switch (mode == null ? "" : mode) {
            case "solid": case "fw": case "status": case "": return "solid";
            case "rainbowfast": case "random": case "pingpong": case "rainbowrim": return "rainbow2";
            case "alternate": return "dna";
            case "blink": case "strobe": return "strobe";
            case "music": return "mspec"; case "beat": return "mpulse"; case "disco": return "mparty";
            case "warm": return "sunset"; case "cool": return "ocean";
            case "ambulance": case "police": return "police"; case "heart": return "love"; case "fireworks": return "firework";
            default: return LedArt.hasEffect(mode) ? mode : "rainbow";
        }
    }

    /** Giờ hiện tại có nằm trong khoảng ban đêm [from, to) không (qua nửa đêm được, ví dụ 22 → 6). */
    static boolean night(int hour, int from, int to) {
        if (from == to) return false;
        return from < to ? hour >= from && hour < to : hour >= from || hour < to;
    }

    static String colorName(int code) {
        switch (code) {
            case 500: return "đỏ";
            case 252: return "cam";
            case 501: return "xanh lá";
            case 255: return "xanh ngọc";
            case 502: return "xanh dương";
            case 253: return "tím";
            case 202: return "trắng";
            default: return String.valueOf(code);
        }
    }
}
