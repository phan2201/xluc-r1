package vn.r1.troly;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Danh sách phát tự tạo ("lưu danh sách này là nhạc ngủ", "mở danh sách nhạc ngủ", nhập playlist YouTube bằng link)
 * và chỗ đang nghe dở của podcast / truyện audio / video dài ("nghe tiếp").
 */
public final class Playlists {
    static final int MAX_LISTS = 50, MAX_ITEMS = 300, MAX_MARKS = 30;
    /** Chỉ nhớ chỗ nghe dở của bài dài từ 10 phút (podcast, truyện, video dài). */
    static final int LONG_SEC = 600;

    private final File file;
    private final Map<String, List<Music.Item>> lists = new LinkedHashMap<>();
    private final List<JSONObject> marks = new ArrayList<>();      // {q,title,artist,thumb,dur,pos,at}, mới nhất trước

    private final File marksFile;

    public Playlists(File file) {
        this.file = file;
        this.marksFile = file == null ? null : new File(file.getParentFile(), "nghe-do.json");
        load();
    }

    /** So tên không phân biệt dấu / hoa thường: "Nhạc ngủ" = "nhac ngu". */
    static String key(String name) { return Commands.plain(name == null ? "" : name).trim(); }

    static String cleanName(String name) {
        String n = name == null ? "" : name.trim().replaceAll("\\s+", " ");
        n = n.replaceFirst("(?i)^(?:là|tên là|tên|với tên|thành|vào) ", "").replaceFirst("(?i)(?: (?:nhé|nha|đi|giùm|với))+$", "");
        return n.length() > 60 ? n.substring(0, 60) : n;
    }

    private static Music.Item item(JSONObject x) {
        String q = x.optString("q", "");
        if (q.isEmpty()) return null;
        return new Music.Item(x.optString("title", "Bài hát"), q, null).meta(x.optString("artist"), x.optString("thumb"), x.optInt("dur"));
    }

    private static List<Music.Item> copy(List<Music.Item> in) {
        List<Music.Item> out = new ArrayList<>();
        for (Music.Item it : in) {
            if (it == null || it.q == null || it.q.isEmpty() || out.size() >= MAX_ITEMS) continue;
            out.add(new Music.Item(it.title, it.q, null).meta(it.artist, it.thumb, it.dur));
        }
        return out;
    }

    private synchronized void load() {
        if (file != null && file.exists()) try {
            FileInputStream in = new FileInputStream(file);
            byte[] b = new byte[(int) Math.min(file.length(), 4 << 20)];
            int n = 0, r;
            while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r;
            in.close();
            JSONObject o = new JSONObject(new String(b, 0, n, "UTF-8"));
            JSONArray ls = o.optJSONArray("lists");
            for (int i = 0; ls != null && i < ls.length(); i++) {
                JSONObject l = ls.getJSONObject(i);
                List<Music.Item> items = new ArrayList<>();
                JSONArray a = l.optJSONArray("items");
                for (int k = 0; a != null && k < a.length(); k++) { Music.Item it = item(a.getJSONObject(k)); if (it != null) items.add(it); }
                lists.put(l.optString("name"), items);
            }
        } catch (Exception e) { L.e("Không đọc được danh sách phát", e); }
        if (marksFile == null || !marksFile.exists()) return;
        try {
            FileInputStream in = new FileInputStream(marksFile);
            byte[] b = new byte[(int) Math.min(marksFile.length(), 1 << 20)];
            int n = 0, r;
            while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r;
            in.close();
            JSONArray ms = new JSONArray(new String(b, 0, n, "UTF-8"));
            for (int i = 0; i < ms.length(); i++) marks.add(ms.getJSONObject(i));
        } catch (Exception e) { L.e("Không đọc được chỗ nghe dở", e); }
    }

    private void save() {
        if (file == null) return;
        try {
            JSONArray ls = new JSONArray();
            for (Map.Entry<String, List<Music.Item>> e : lists.entrySet()) {
                JSONArray a = new JSONArray();
                for (Music.Item it : e.getValue()) a.put(it.json());
                ls.put(new JSONObject().put("name", e.getKey()).put("items", a));
            }
            write(file, new JSONObject().put("lists", ls).toString());
        } catch (Exception e) { L.e("Không lưu được danh sách phát", e); }
    }

    private void saveMarks() {
        if (marksFile == null) return;
        try { write(marksFile, marksJson().toString()); } catch (Exception e) { L.e("Không lưu được chỗ nghe dở", e); }
    }

    private static void write(File f, String s) throws Exception {
        File tmp = new File(f.getPath() + ".tmp");
        FileOutputStream o = new FileOutputStream(tmp);
        o.write(s.getBytes("UTF-8"));
        o.close();
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f); }
    }

    /** Tên đúng của danh sách khớp với tên nói ra (bỏ dấu; khớp đúng trước, rồi khớp một phần). */
    public synchronized String find(String name) {
        String k = key(cleanName(name));
        if (k.isEmpty()) return null;
        for (String n : lists.keySet()) if (key(n).equals(k)) return n;
        for (String n : lists.keySet()) { String kn = key(n); if (kn.contains(k) || k.contains(kn)) return n; }
        return null;
    }

    /** Lưu (ghi đè nếu trùng tên). Trả về tên đã lưu. */
    public synchronized String put(String name, List<Music.Item> items) {
        String n = cleanName(name);
        if (n.isEmpty()) throw new IllegalArgumentException("Chưa có tên danh sách");
        List<Music.Item> c = copy(items);
        if (c.isEmpty()) throw new IllegalArgumentException("Danh sách trống");
        String old = find(n);
        if (old != null && key(old).equals(key(n))) { lists.remove(old); }
        else if (lists.size() >= MAX_LISTS) throw new IllegalStateException("Đã có quá nhiều danh sách");
        lists.put(n, c);
        save();
        return n;
    }

    /** Thêm một bài vào danh sách (chưa có thì tạo). Trả về số bài. */
    public synchronized int add(String name, Music.Item it) {
        if (!Favorites.savable(it)) throw new IllegalArgumentException("Bài này không lưu được");
        String n = find(name);
        if (n == null || !key(n).equals(key(cleanName(name)))) {
            List<Music.Item> one = new ArrayList<>();
            one.add(it);
            put(name, one);
            return 1;
        }
        List<Music.Item> l = lists.get(n);
        for (Music.Item x : l) if (x.q.equals(it.q)) return l.size();
        if (l.size() < MAX_ITEMS) l.add(new Music.Item(it.title, it.q, null).meta(it.artist, it.thumb, it.dur));
        save();
        return l.size();
    }

    public synchronized boolean remove(String name) {
        String n = find(name);
        if (n == null) return false;
        lists.remove(n);
        save();
        return true;
    }

    public synchronized List<Music.Item> get(String name) {
        String n = find(name);
        return n == null ? null : copy(lists.get(n));
    }

    public synchronized JSONArray json() throws Exception {
        JSONArray a = new JSONArray();
        for (Map.Entry<String, List<Music.Item>> e : lists.entrySet()) {
            JSONArray it = new JSONArray();
            for (Music.Item x : e.getValue()) it.put(x.json());
            a.put(new JSONObject().put("name", e.getKey()).put("count", e.getValue().size()).put("items", it));
        }
        return a;
    }

    // ------------------------------------------------------------------ nghe dở

    static boolean isLong(Music.Item it) { return it != null && it.dur >= LONG_SEC && !it.q.startsWith("radio:"); }

    /** Ghi chỗ đang nghe (gọi định kỳ). Nghe gần hết thì xóa. */
    public synchronized void mark(Music.Item it, long posMs, long now) {
        if (!isLong(it)) return;
        for (int i = 0; i < marks.size(); i++) if (marks.get(i).optString("q").equals(it.q)) { marks.remove(i); break; }
        long durMs = it.dur * 1000L;
        if (posMs >= 30000 && posMs < durMs - 60000) {
            try {
                marks.add(0, it.json().put("pos", posMs).put("at", now));
            } catch (Exception ignored) { }
            while (marks.size() > MAX_MARKS) marks.remove(marks.size() - 1);
        }
        saveMarks();
    }

    /** Chỗ nghe dở của bài này (ms), 0 nếu không có. */
    public synchronized long position(Music.Item it) {
        if (it == null) return 0;
        for (JSONObject m : marks) if (m.optString("q").equals(it.q)) return m.optLong("pos");
        return 0;
    }

    /** Bài nghe dở gần nhất. */
    public synchronized Music.Item lastMark() {
        return marks.isEmpty() ? null : item(marks.get(0));
    }

    public synchronized boolean unmark(String q) {
        for (int i = 0; i < marks.size(); i++) if (marks.get(i).optString("q").equals(q)) { marks.remove(i); saveMarks(); return true; }
        return false;
    }

    public synchronized Music.Item markItem(String q) {
        for (JSONObject m : marks) if (m.optString("q").equals(q)) return item(m);
        return null;
    }

    public synchronized JSONArray marksJson() {
        JSONArray a = new JSONArray();
        for (JSONObject m : marks) a.put(m);
        return a;
    }
}
