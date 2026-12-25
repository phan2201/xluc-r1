package vn.r1.troly;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Ghi lại bài / đài đang nghe để loa mất điện, bật lại thì phát tiếp. */
public final class Resume {
    /** Mất điện quá lâu thì thôi không phát tiếp. */
    static final long MAX_AGE = 12 * 3600 * 1000L;

    public static final class State {
        public final List<Music.Item> queue;
        public final int index;
        public final long pos;
        public final int volume;
        public final boolean playing;
        public final long saved;

        State(List<Music.Item> q, int index, long pos, int volume, boolean playing, long saved) {
            this.queue = q; this.index = index; this.pos = pos; this.volume = volume; this.playing = playing; this.saved = saved;
        }
    }

    static JSONObject json(List<Music.Item> q, int index, long pos, int volume, boolean playing, long now) throws Exception {
        JSONArray a = new JSONArray();
        int from = Math.max(0, Math.min(index, q.size()) - 20), to = Math.min(q.size(), from + 200);   // giữ gọn file
        for (int i = from; i < to; i++) a.put(q.get(i).json());
        return new JSONObject().put("queue", a).put("index", index - from).put("pos", pos).put("volume", volume)
                .put("playing", playing).put("saved", now);
    }

    static State parse(String s) throws Exception {
        JSONObject o = new JSONObject(s);
        JSONArray a = o.getJSONArray("queue");
        List<Music.Item> q = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject x = a.getJSONObject(i);
            String key = x.optString("q", "");
            if (key.isEmpty()) continue;
            q.add(new Music.Item(x.optString("title", "Bài hát"), key, null).meta(x.optString("artist"), x.optString("thumb"), x.optInt("dur")));
        }
        return new State(q, Math.max(0, Math.min(o.optInt("index"), q.size() - 1)), o.optLong("pos"), o.optInt("volume", -1),
                o.optBoolean("playing"), o.optLong("saved"));
    }

    /** Có nên phát tiếp không. */
    /** Đồng hồ loa đang sớm hơn lúc lưu: chưa chỉnh giờ sau khi cắm điện. */
    static boolean clockBehind(State s, long now) { return now < s.saved - 60000; }

    static boolean shouldResume(State s, long now) {
        return s != null && s.playing && !s.queue.isEmpty() && now - s.saved < MAX_AGE && now >= s.saved - 60000;
    }

    private final File file;
    private String last = "";

    public Resume(File file) { this.file = file; }

    public State load() {
        if (file == null || !file.exists()) return null;
        try {
            FileInputStream in = new FileInputStream(file);
            byte[] b = new byte[(int) Math.min(file.length(), 1 << 20)];
            int n = 0, r;
            while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r;
            in.close();
            return parse(new String(b, 0, n, "UTF-8"));
        } catch (Exception e) { return null; }
    }

    /** Lưu (bỏ qua nếu không đổi gì ngoài thời điểm). */
    public synchronized void save(List<Music.Item> q, int index, long pos, int volume, boolean playing) {
        if (file == null) return;
        try {
            JSONObject o = json(q, index, pos, volume, playing, System.currentTimeMillis());
            String key = o.optJSONArray("queue").length() + "|" + index + "|" + pos / 5000 + "|" + volume + "|" + playing
                    + "|" + (q.isEmpty() || index < 0 || index >= q.size() ? "" : q.get(index).q);
            if (key.equals(last) && playing) return;
            last = key;
            File tmp = new File(file.getPath() + ".tmp");
            FileOutputStream out = new FileOutputStream(tmp);
            out.write(o.toString().getBytes("UTF-8"));
            out.close();
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file); }
        } catch (Exception e) { L.e("Không lưu được bài đang nghe", e); }
    }
}
