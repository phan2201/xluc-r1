package vn.r1.troly;

import android.media.audiofx.BassBoost;
import android.media.audiofx.Equalizer;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Bộ chỉnh âm (EQ) cho toàn bộ âm thanh của loa (phiên âm thanh chung 0): các kiểu có sẵn, chỉnh từng dải, tăng bass.
 * Chưa thử trên loa thật: loa không hỗ trợ thì báo trên trang web, không làm app chết.
 */
public final class Eq {
    /** Kiểu chỉnh có sẵn: mã, tên, mức (dB) cho 5 vùng tần số: trầm sâu, trầm, giữa, cao vừa, cao. */
    static final Object[][] PRESETS = {
        {"flat", "Mặc định", new int[]{0, 0, 0, 0, 0}},
        {"bass", "Bass mạnh", new int[]{6, 4, 0, 0, 1}},
        {"voice", "Giọng nói rõ", new int[]{-3, -1, 3, 4, 1}},
        {"pop", "Pop / nhạc trẻ", new int[]{-1, 2, 4, 2, -1}},
        {"rock", "Rock / EDM", new int[]{5, 3, -1, 3, 5}},
        {"bolero", "Bolero / trữ tình", new int[]{3, 2, 1, 2, 2}},
        {"classic", "Cổ điển", new int[]{4, 2, -1, 2, 3}},
        {"treble", "Sáng tiếng (treble)", new int[]{-2, 0, 1, 4, 6}},
    };

    /** Vùng (0..4) của một dải theo tần số giữa (Hz). */
    static int zone(int hz) {
        return hz < 150 ? 0 : hz < 600 ? 1 : hz < 2500 ? 2 : hz < 6000 ? 3 : 4;
    }

    static int[] presetDb(String id) {
        for (Object[] p : PRESETS) if (p[0].equals(id)) return (int[]) p[2];
        return null;
    }

    /** Mức (millibel) cho từng dải của loa theo kiểu chỉnh, giới hạn trong khoảng loa cho phép. */
    static int[] levels(String preset, String custom, int[] centersHz, int min, int max) {
        int n = centersHz.length;
        int[] out = new int[n];
        int[] db = presetDb(preset);
        if (db == null) {                                             // tự chỉnh: "mức1,mức2,..." millibel
            String[] p = custom == null ? new String[0] : custom.split(",");
            for (int i = 0; i < n; i++) {
                try { out[i] = i < p.length ? Integer.parseInt(p[i].trim()) : 0; } catch (NumberFormatException e) { out[i] = 0; }
            }
        } else {
            for (int i = 0; i < n; i++) out[i] = db[zone(centersHz[i])] * 100;
        }
        for (int i = 0; i < n; i++) out[i] = Math.max(min, Math.min(max, out[i]));
        return out;
    }

    private Equalizer eq;
    private BassBoost bass;
    volatile String status = "chưa bật";

    private boolean open() {
        if (eq != null) return true;
        try {
            eq = new Equalizer(0, 0);
            try { bass = new BassBoost(0, 0); } catch (Throwable e) { bass = null; }
            return true;
        } catch (Throwable e) {
            status = "loa không hỗ trợ bộ chỉnh âm (" + e.getClass().getSimpleName() + ")";
            L.i("EQ: " + status);
            eq = null;
            return false;
        }
    }

    public synchronized void apply(Cfg cfg) {
        boolean on = cfg.b("eqOn");
        if (!on) {
            try { if (eq != null) eq.setEnabled(false); if (bass != null) bass.setEnabled(false); } catch (Throwable ignored) { }
            if (eq != null || !status.startsWith("loa không")) status = "tắt";
            return;
        }
        if (!open()) return;
        try {
            short nb = eq.getNumberOfBands();
            short[] r = eq.getBandLevelRange();
            int[] hz = new int[nb];
            for (short i = 0; i < nb; i++) hz[i] = eq.getCenterFreq(i) / 1000;
            int[] lv = levels(cfg.s("eqPreset"), cfg.s("eqBands"), hz, r[0], r[1]);
            for (short i = 0; i < nb; i++) eq.setBandLevel(i, (short) lv[i]);
            eq.setEnabled(true);
            int b = Math.max(0, Math.min(1000, cfg.i("eqBass")));
            if (bass != null) {
                if (bass.getStrengthSupported()) bass.setStrength((short) b);
                bass.setEnabled(b > 0);
            }
            status = "đang bật";
        } catch (Throwable e) {
            status = "lỗi: " + e.getMessage();
            L.e("EQ", e);
        }
    }

    /** Thông tin cho trang web: các dải, mức hiện tại, kiểu có sẵn. */
    public synchronized JSONObject info(Cfg cfg) throws Exception {
        JSONArray presets = new JSONArray();
        for (Object[] p : PRESETS) presets.put(new JSONObject().put("id", p[0]).put("name", p[1]));
        JSONObject o = new JSONObject().put("status", status).put("presets", presets).put("bass", bass != null);
        JSONArray bands = new JSONArray();
        if (open()) {
            try {
                short nb = eq.getNumberOfBands();
                short[] r = eq.getBandLevelRange();
                int[] hz = new int[nb];
                for (short i = 0; i < nb; i++) hz[i] = eq.getCenterFreq(i) / 1000;
                int[] lv = levels(cfg.s("eqPreset"), cfg.s("eqBands"), hz, r[0], r[1]);
                for (int i = 0; i < nb; i++) bands.put(new JSONObject().put("hz", hz[i]).put("level", lv[i]));
                o.put("min", r[0]).put("max", r[1]);
            } catch (Throwable e) { o.put("status", "lỗi: " + e.getMessage()); }
        }
        return o.put("bands", bands);
    }
}
