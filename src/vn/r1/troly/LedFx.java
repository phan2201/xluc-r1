package vn.r1.troly;

/**
 * Hiệu ứng cho đèn RGB ở đế loa. Phần cứng R1 chỉ có 7 màu (mã msgcenter): 500 đỏ, 252 cam, 501 xanh lá,
 * 255 xanh ngọc, 502 xanh dương, 253 tím, 202 trắng nhịp thở; 504 tắt đèn đế. Viền sáng: 503 bật, 505 tắt.
 * Cầu vồng / nhấp nháy / theo nhạc là đổi mã theo thời gian (giống R1BOX).
 */
final class LedFx {
    private LedFx() { }

    static final int[] RAINBOW = {500, 252, 501, 255, 502, 253};
    static final String RGB_OFF = "504", RIM_ON = "503", RIM_OFF = "505";

    /**
     * Mã đèn đế lúc này.
     * @param mode   off | solid | rainbow | blink | music | status (kiểu cũ: dùng mã ledIdle / ledMusic)
     * @param color  mã màu cho solid / blink / music lúc không phát nhạc
     * @param stepMs thời gian mỗi bước đổi màu
     */
    static String code(String mode, String color, boolean playing, long now, long stepMs, String idleCode, String musicCode) {
        long step = Math.max(300, stepMs);
        String c = color == null || !color.matches("\\d+") ? "255" : color;
        if (mode == null) mode = "solid";
        switch (mode) {
            case "off": return RGB_OFF;
            case "rainbow": return String.valueOf(RAINBOW[(int) ((now / step) % RAINBOW.length)]);
            case "blink": return (now / step) % 2 == 0 ? c : RGB_OFF;
            case "music": return playing ? String.valueOf(RAINBOW[(int) ((now / Math.max(300, step / 3)) % RAINBOW.length)]) : c;
            case "status": return playing ? musicCode : idleCode;
            default: return c;
        }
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
