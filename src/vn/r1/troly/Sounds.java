package vn.r1.troly;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.json.JSONArray;
import org.json.JSONObject;

/** Kho âm báo của người dùng: tải nhiều file (hoặc một file zip), đặt từng tiếng dùng lúc gọi trợ lý, lúc tạm biệt, cả hai hoặc không dùng. Nhiều tiếng thì loa chọn ngẫu nhiên. */
final class Sounds {
    interface Codec { /** Giải mã file thành WAV gọn (cắt im lặng, tối đa 4 giây). */ byte[] clip(File in) throws Exception; }

    static final int MAX = 80;
    private final File dir, index;
    private final Codec codec;
    private final List<JSONObject> list = new ArrayList<>();
    private String lastWake = "", lastBye = "";
    private final java.util.Random rnd = new java.util.Random();

    Sounds(File dir, Codec codec) {
        this.dir = dir;
        this.codec = codec;
        index = new File(dir, "sounds.json");
        try { if (index.exists()) { JSONArray a = new JSONArray(new String(read(new FileInputStream(index), 1 << 20), "UTF-8")); for (int i = 0; i < a.length(); i++) list.add(a.getJSONObject(i)); } }
        catch (Exception e) { L.e("Kho âm báo", e); }
    }

    static byte[] read(InputStream in, int max) throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[16384];
        int n;
        while ((n = in.read(b)) > 0) { o.write(b, 0, n); if (o.size() > max) throw new Exception("File quá lớn"); }
        return o.toByteArray();
    }

    private void save() throws Exception {
        dir.mkdirs();
        File t = new File(dir, "sounds.tmp");
        FileOutputStream o = new FileOutputStream(t);
        o.write(new JSONArray(list).toString().getBytes("UTF-8"));
        o.close();
        t.renameTo(index);
    }

    File file(String id) { return new File(dir, id.replaceAll("[^a-zA-Z0-9]", "") + ".wav"); }
    synchronized JSONArray json() { return new JSONArray(list); }
    private JSONObject find(String id) throws Exception { for (JSONObject o : list) if (o.optString("id").equals(id)) return o; throw new Exception("Không còn âm thanh này"); }

    static String title(String file) {
        String t = file.replaceAll("^.*[/\\\\]", "").replaceAll("\\.[A-Za-z0-9]{2,4}$", "").replaceAll("[_]+", " ").trim();
        return t.isEmpty() ? "Âm thanh" : t.length() > 40 ? t.substring(0, 40) : t;
    }

    private static boolean media(String n) { return n.toLowerCase(java.util.Locale.ROOT).matches(".*\\.(mp3|wav|m4a|aac|ogg|opus|mp4|flac|3gp|webm)$"); }

    /** Thư mục trong zip nói luôn vai trò: "Gọi/…" → wake, "Tạm biệt/…" → bye, "Cả hai/…" → cả hai (không phân biệt dấu, hoa thường, gạch nối). */
    static String role(String path) {
        int i = path.lastIndexOf('/');
        if (i < 0) return "";
        String d = java.text.Normalizer.normalize(path.substring(0, i), java.text.Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(java.util.Locale.ROOT).replace('đ', 'd').replaceAll("[^a-z/]+", " ");
        String r = "";
        for (String p : d.split("/")) {
            p = " " + p.trim() + " ";
            if (p.contains(" ca hai ")) r += "wake bye ";
            if (p.contains(" goi ") || p.contains(" wake ")) r += "wake ";
            if (p.contains(" tam biet ") || p.contains(" bye ")) r += "bye ";
        }
        return r;
    }

    /** Nhận một file âm thanh hoặc zip. Trả về số tiếng đã thêm. Trùng tên thì thay tiếng cũ, giữ vai trò đã gán. */
    int add(String name, File up) throws Exception {
        byte[] head = new byte[4];
        try (FileInputStream f = new FileInputStream(up)) { if (f.read(head) < 4) throw new Exception("File trống"); }
        if (!(head[0] == 'P' && head[1] == 'K')) { one(name, up, ""); return 1; }
        int n = 0;
        String err = null;
        try (ZipInputStream z = new ZipInputStream(new FileInputStream(up))) {
            ZipEntry e;
            while ((e = z.getNextEntry()) != null) {
                String en = e.getName();
                if (e.isDirectory() || en.contains("__MACOSX") || !media(en)) continue;
                File t = new File(dir, "zip.tmp");
                dir.mkdirs();
                FileOutputStream o = new FileOutputStream(t);
                try { o.write(read(z, 12 << 20)); } finally { o.close(); }
                try { one(en, t, role(en)); n++; } catch (Exception x) { err = title(en) + ": " + x.getMessage(); } finally { t.delete(); }
            }
        }
        if (n == 0) throw new Exception(err != null ? err : "Trong file zip không có âm thanh nào");
        return n;
    }

    private synchronized void one(String name, File src, String role) throws Exception {
        String nm = title(name);
        JSONObject old = null;
        for (JSONObject o : list) if (o.optString("name").equalsIgnoreCase(nm)) old = o;
        if (old == null && list.size() >= MAX) throw new Exception("Kho đã đủ " + MAX + " tiếng, xóa bớt rồi thêm");
        byte[] wav = codec.clip(src);
        String id = old != null ? old.optString("id") : "s" + Long.toHexString(System.nanoTime() & 0xffffffffffL);
        dir.mkdirs();
        FileOutputStream o = new FileOutputStream(file(id));
        try { o.write(wav); } finally { o.close(); }
        int rate = (wav[24] & 255) | (wav[25] & 255) << 8 | (wav[26] & 255) << 16;
        JSONObject n = old != null ? old : new JSONObject().put("id", id).put("wake", false).put("bye", false);
        n.put("name", nm).put("sec", Math.round((wav.length - 44) / 2.0 / Math.max(1, rate) * 10) / 10.0);
        if (role.contains("wake")) n.put("wake", true);
        if (role.contains("bye")) n.put("bye", true);
        if (old == null) list.add(n);
        save();
    }

    synchronized void edit(String id, JSONObject in) throws Exception {
        JSONObject o = find(id);
        if (in.has("wake")) o.put("wake", in.optBoolean("wake"));
        if (in.has("bye")) o.put("bye", in.optBoolean("bye"));
        if (!in.optString("name").trim().isEmpty()) o.put("name", title(in.optString("name")));
        save();
    }

    synchronized void delete(String id) throws Exception { list.remove(find(id)); file(id).delete(); save(); }

    synchronized void clear() throws Exception { for (JSONObject o : list) file(o.optString("id")).delete(); list.clear(); save(); }

    /** Chọn ngẫu nhiên một tiếng cho lúc gọi (wake) / tạm biệt (bye), tránh lặp tiếng vừa phát; null nếu chưa gán tiếng nào. */
    synchronized File pick(String role) {
        List<String> l = new ArrayList<>();
        for (JSONObject o : list) if (o.optBoolean(role) && file(o.optString("id")).exists()) l.add(o.optString("id"));
        if (l.isEmpty()) return null;
        String last = role.equals("wake") ? lastWake : lastBye;
        if (l.size() > 1) l.remove(last);
        String id = l.get(rnd.nextInt(l.size()));
        if (role.equals("wake")) lastWake = id; else lastBye = id;
        return file(id);
    }

    /** Mã các tiếng đã gán vai trò này. */
    synchronized List<String> ids(String role) { List<String> l = new ArrayList<>(); for (JSONObject o : list) if (o.optBoolean(role) && file(o.optString("id")).exists()) l.add(o.optString("id")); return l; }

    synchronized int count(String role) { int n = 0; for (JSONObject o : list) if (o.optBoolean(role)) n++; return n; }
}
