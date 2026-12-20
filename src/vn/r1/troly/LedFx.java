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
            default: return c;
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
