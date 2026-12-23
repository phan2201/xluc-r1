package vn.r1.troly;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Bài hát yêu thích: "thích bài này" để lưu, "mở nhạc yêu thích" để nghe lại. Lưu ra file. */
public final class Favorites {
    public static final int MAX = 300;
    private final File file;
    private final List<Music.Item> items = new ArrayList<>();

    public Favorites(File file) {
        this.file = file;
        load();
    }

    /** Bài có thể lưu: có mã nguồn để lấy lại link sau này (link phát tạm thời thì không). */
    static boolean savable(Music.Item it) {
        return it != null && it.q != null && !it.q.isEmpty() && it.q.length() < 500 && !it.q.equals("airplay");   // điện thoại đang truyền: loa không có link
    }

    private static Music.Item fromJson(JSONObject o) {
        String q = o.optString("q", "");
        if (q.isEmpty()) return null;
        return new Music.Item(o.optString("title", "Bài hát"), q, null).meta(o.optString("artist"), o.optString("thumb"), o.optInt("dur"));
    }

    private synchronized void load() {
        if (file == null || !file.exists()) return;
        try {
            FileInputStream in = new FileInputStream(file);
            byte[] b = new byte[(int) Math.min(file.length(), 2 << 20)];
            int n = 0, r;
            while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r;
            in.close();
            JSONArray a = new JSONArray(new String(b, 0, n, "UTF-8"));
            for (int i = 0; i < a.length() && items.size() < MAX; i++) {
                Music.Item it = fromJson(a.getJSONObject(i));
                if (it != null) items.add(it);
            }
        } catch (Exception e) { L.e("Không đọc được danh sách yêu thích", e); }
    }

    private void save() {
        if (file == null) return;
        try {
            File tmp = new File(file.getPath() + ".tmp");
            FileOutputStream o = new FileOutputStream(tmp);
            o.write(json().toString().getBytes("UTF-8"));
            o.close();
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file); }
        } catch (Exception e) { L.e("Không lưu được danh sách yêu thích", e); }
    }

    private int find(String q) {
        for (int i = 0; i < items.size(); i++) if (items.get(i).q.equals(q)) return i;
        return -1;
    }

    public synchronized boolean has(Music.Item it) { return it != null && find(it.q) >= 0; }

    /** Thêm lên đầu danh sách. false nếu đã có. */
    public synchronized boolean add(Music.Item it) {
        if (!savable(it)) throw new IllegalArgumentException("Bài này không lưu được");
        if (find(it.q) >= 0) return false;
        Music.Item copy = new Music.Item(it.title, it.q, null).meta(it.artist, it.thumb, it.dur);
        items.add(0, copy);
        while (items.size() > MAX) items.remove(items.size() - 1);
        save();
        return true;
    }

    public synchronized boolean remove(String q) {
        int i = find(q);
        if (i < 0) return false;
        items.remove(i);
        save();
        return true;
    }

    /** Bản sao mới (link phát lấy lại khi tới lượt). */
    public synchronized List<Music.Item> list() {
        List<Music.Item> out = new ArrayList<>();
        for (Music.Item it : items) out.add(new Music.Item(it.title, it.q, null).meta(it.artist, it.thumb, it.dur));
        return out;
    }

    public synchronized int size() { return items.size(); }

    public synchronized JSONArray json() {
        JSONArray a = new JSONArray();
        for (Music.Item it : items) {
            try { a.put(it.json()); } catch (Exception ignored) { }
        }
        return a;
    }
}
