package vn.r1.troly;

/**
 * Hiệu ứng cho đèn RGB ở đế loa. Phần cứng R1 chỉ có 7 màu (mã msgcenter): 500 đỏ, 252 cam, 501 xanh lá,
 * 255 xanh ngọc, 502 xanh dương, 253 tím, 202 trắng nhịp thở; 504 tắt đèn đế. Viền sáng: 503 bật, 505 tắt.
 * Cầu vồng / nhấp nháy / theo nhạc là đổi mã theo thời gian (giống R1BOX).
 */
final class LedFx {
    private LedFx() { }

    static final int[] RAINBOW = {500, 252, 501, 255, 502, 253};
    static final int[] WARM = {500, 252, 253}, COOL = {502, 255, 501};
    static final String RGB_OFF = "504", RIM_ON = "503", RIM_OFF = "505";

    /**
     * Mã đèn đế lúc này.
     * @param mode   off | solid | rainbow | blink | music | status (kiểu cũ: dùng mã ledIdle / ledMusic)
     * @param color  mã màu cho solid / blink / music lúc không phát nhạc
     * @param stepMs thời gian mỗi bước đổi màu
     */
    static String code(String mode, String color, boolean playing, long now, long stepMs, String idleCode, String musicCode) {
        return code(mode, color, "502", playing, now, stepMs, idleCode, musicCode, "309");
    }

    /**
     * Thêm: random (màu ngẫu nhiên) · alternate (xen kẽ color và color2) · police (đỏ/xanh dương nhanh) ·
     * warm (đỏ-cam-tím) · cool (xanh dương-xanh ngọc-xanh lá) · fw (mã hiệu ứng có sẵn của loa, loa tự chạy).
     */
    static String code(String mode, String color, String color2, boolean playing, long now, long stepMs,
                       String idleCode, String musicCode, String fwCode) {
        long step = Math.max(300, stepMs);
        String c = color == null || !color.matches("\\d+") ? "255" : color;
        String c2 = color2 == null || !color2.matches("\\d+") ? "502" : color2;
        long k = now / step;
        if (mode == null) mode = "solid";
        switch (mode) {
            case "random": { long h = (k * 2654435761L) >>> 7; return String.valueOf(RAINBOW[(int) (h % RAINBOW.length)]); }
            case "alternate": return k % 2 == 0 ? c : c2;
            case "police": return (now / Math.max(300, step / 6)) % 2 == 0 ? "500" : "502";
            case "warm": return String.valueOf(WARM[(int) (k % WARM.length)]);
            case "cool": return String.valueOf(COOL[(int) (k % COOL.length)]);
            case "fw": return fwCode != null && fwCode.matches("\\d+") ? fwCode : "309";
            case "off": return RGB_OFF;
            case "rainbow": return String.valueOf(RAINBOW[(int) ((now / step) % RAINBOW.length)]);
            case "blink": return (now / step) % 2 == 0 ? c : RGB_OFF;
            case "music": return playing ? String.valueOf(RAINBOW[(int) ((now / Math.max(300, step / 3)) % RAINBOW.length)]) : c;
            case "status": return playing ? musicCode : idleCode;
            // ---- hiệu ứng nhiều màu (bản 2.7.2): đế R1 mỗi lúc sáng một màu cho cả dải, nên hiệu ứng là đổi màu theo nhịp
            case "rainbowfast": return seq(RAINBOW, now, step / 3);
            case "pingpong": return seq(PINGPONG, now, step);
            case "aurora": return seq(AURORA, now, step);
            case "ocean": return seq(OCEAN, now, step);
            case "sunset": return seq(SUNSET, now, step);
            case "forest": return seq(FOREST, now, step);
            case "candy": return seq(CANDY, now, step / 2);
            case "xmas": return seq(XMAS, now, step / 2);
            case "tet": return seq(TET, now, step / 2);
            case "ambulance": return seq(AMBULANCE, now, step / 4);
            case "heart": return seq(new int[]{Integer.parseInt(c), 504, Integer.parseInt(c), 504, 504, 504, 504}, now, step / 4);
            case "strobe": return seq(new int[]{Integer.parseInt(c), 504}, now, step / 5);
            case "fire": { long t = now / Math.max(250, step / 3); return String.valueOf(FIRE[(int) (hash(t) % FIRE.length)]); }
            case "disco": { long t = now / Math.max(250, step / 4); return String.valueOf(RAINBOW[(int) (hash(t) % RAINBOW.length)]); }
            case "fireworks": {
                long t = now / Math.max(250, step / 3);
                return t % 3 == 0 ? String.valueOf(RAINBOW[(int) (hash(t / 3) % RAINBOW.length)]) : t % 3 == 1 ? "202" : RGB_OFF;
            }
            case "beat": {
                if (!playing) return c;
                long t = now / Math.max(250, step / 4);
                return String.valueOf(RAINBOW[(int) (hash(t) % RAINBOW.length)]);
            }
            case "rainbowrim": return seq(RAINBOW, now, step);
            default: return c;
        }
    }

    static final int[] PINGPONG = {500, 252, 501, 255, 502, 253, 502, 255, 501, 252};
    static final int[] AURORA = {501, 255, 502, 253, 502, 255};
    static final int[] OCEAN = {502, 255, 501, 255};
    static final int[] SUNSET = {252, 500, 253, 500};
    static final int[] FOREST = {501, 255, 501, 202};
    static final int[] CANDY = {253, 255, 202, 253, 252};
    static final int[] XMAS = {500, 501, 500, 501, 202};
    static final int[] TET = {500, 252, 500, 252, 202};
    static final int[] AMBULANCE = {500, 202};
    static final int[] FIRE = {500, 500, 252, 500, 252, 252, 504};

    static String seq(int[] codes, long now, long unit) {
        return String.valueOf(codes[(int) ((now / Math.max(250, unit)) % codes.length)]);
    }

    static long hash(long k) { return ((k * 2654435761L) >>> 7) & 0x7fffffff; }

    /** Hiệu ứng có cho viền sáng chớp theo (viền chỉ bật / tắt). */
    static boolean rimFx(String mode) {
        return mode != null && mode.matches("strobe|heart|fireworks|disco|beat|rainbowrim|police|ambulance");
    }

    /** Mã viền lúc này: hiệu ứng có viền thì chớp theo nhịp, không thì theo cài đặt. */
    static String rim(String mode, boolean rimOn, String rgbNow, boolean playing, long now, long stepMs) {
        if (!rimOn) return RIM_OFF;
        if (!rimFx(mode) || ("beat".equals(mode) && !playing)) return RIM_ON;
        if (mode.matches("strobe|heart|fireworks")) return RGB_OFF.equals(rgbNow) ? RIM_OFF : RIM_ON;   // viền chớp cùng đế
        long u = Math.max(250, Math.max(300, stepMs) / ("rainbowrim".equals(mode) ? 2 : 4));
        return (now / u) % 2 == 0 ? RIM_ON : RIM_OFF;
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
