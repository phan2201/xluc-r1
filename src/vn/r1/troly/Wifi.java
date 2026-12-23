package vn.r1.troly;

import android.content.Context;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Tìm và kết nối WiFi từ trang điều khiển (loa không màn hình). Đổi sang mạng mới mà không vào được trong 40 giây
 * thì tự quay lại mạng cũ, để không mất loa.
 */
public final class Wifi {
    private final WifiManager wm;
    volatile String status = "";
    private volatile boolean busy = false;
    static volatile long waitMs = 40000;
    volatile boolean joined = false;                       // lần kết nối gần nhất có vào được mạng không

    public Wifi(Context ctx) { wm = (WifiManager) ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE); }

    // ------------------------------------------------------------------ phần thuần (kiểm thử được)

    /** Số vạch sóng 0..4 theo dBm. */
    static int bars(int dbm) { return dbm >= -55 ? 4 : dbm >= -66 ? 3 : dbm >= -77 ? 2 : dbm >= -88 ? 1 : 0; }

    /** Kiểu bảo mật từ chuỗi capabilities: open | wep | psk | eap. */
    static String security(String caps) {
        String c = caps == null ? "" : caps.toUpperCase(java.util.Locale.US);
        if (c.contains("EAP")) return "eap";
        if (c.contains("PSK") || c.contains("SAE")) return "psk";
        if (c.contains("WEP")) return "wep";
        return "open";
    }

    static String quote(String s) { return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""; }

    static String unquote(String s) {
        if (s == null) return "";
        return s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"") ? s.substring(1, s.length() - 1) : s;
    }

    /** Gộp kết quả quét: mỗi tên mạng một dòng (giữ sóng mạnh nhất), bỏ mạng ẩn, sắp xếp sóng mạnh trước. */
    static List<String[]> merge(List<String[]> raw) {      // {ssid, capabilities, level}
        Map<String, String[]> best = new HashMap<>();
        for (String[] r : raw) {
            if (r[0] == null || r[0].trim().isEmpty()) continue;
            String[] o = best.get(r[0]);
            if (o == null || Integer.parseInt(r[2]) > Integer.parseInt(o[2])) best.put(r[0], r);
        }
        List<String[]> out = new ArrayList<>(best.values());
        java.util.Collections.sort(out, new java.util.Comparator<String[]>() {
            @Override public int compare(String[] a, String[] b) { return Integer.parseInt(b[2]) - Integer.parseInt(a[2]); }
        });
        return out;
    }

    // ------------------------------------------------------------------ Android

    public String currentSsid() {
        try {
            WifiInfo i = wm.getConnectionInfo();
            String s = i == null ? "" : unquote(i.getSSID());
            return s.equals("<unknown ssid>") || s.equals("0x") ? "" : s;
        } catch (Throwable e) { return ""; }
    }

    public JSONObject info() throws Exception {
        JSONObject o = new JSONObject().put("enabled", wm.isWifiEnabled()).put("ssid", currentSsid()).put("ip", Net.ip())
                .put("status", status).put("busy", busy).put("ap", Net.hotspot);
        try { WifiInfo i = wm.getConnectionInfo(); if (i != null) o.put("rssi", i.getRssi()).put("bars", bars(i.getRssi())); } catch (Throwable ignored) { }
        return o;
    }

    private volatile List<String[]> seen = new ArrayList<>();      // lần quét cuối: loa đang phát WiFi thì không quét được
    boolean busy() { return busy; }

    List<String[]> remember() throws Exception {
        try { wm.startScan(); } catch (Throwable ignored) { }
        Thread.sleep(3500);
        List<String[]> raw = new ArrayList<>();
        List<ScanResult> rs = wm.getScanResults();
        if (rs != null) for (ScanResult r : rs) raw.add(new String[]{r.SSID, r.capabilities, String.valueOf(r.level)});
        if (!raw.isEmpty()) seen = raw;
        return raw;
    }

    /** Mọi mạng đã lưu đều được tự nối (enableNetwork(…, true) tắt các mạng khác). */
    void enableAll() {
        try { for (WifiConfiguration c : wm.getConfiguredNetworks()) wm.enableNetwork(c.networkId, false); wm.saveConfiguration(); } catch (Throwable ignored) { }
    }

    static void check(String ssid, String password, String sec) throws Exception {
        if (ssid == null || ssid.trim().isEmpty()) throw new Exception("Chưa chọn mạng");
        if ("eap".equals(sec)) throw new Exception("Mạng doanh nghiệp (EAP) chưa hỗ trợ");
        if ("psk".equals(sec) && !password.isEmpty() && (password.length() < 8 || password.length() > 63))
            throw new Exception("Mật khẩu WiFi phải từ 8 đến 63 ký tự");
    }

    /** Quét mạng xung quanh (đợi tối đa ~4 giây cho kết quả mới). */
    public JSONArray scan() throws Exception {
        List<String[]> raw = Net.hotspot ? seen : remember();
        String cur = currentSsid();
        java.util.Set<String> saved = new java.util.HashSet<>();
        try { for (WifiConfiguration c : wm.getConfiguredNetworks()) saved.add(unquote(c.SSID)); } catch (Throwable ignored) { }
        JSONArray a = new JSONArray();
        for (String[] r : merge(raw)) {
            int lv = Integer.parseInt(r[2]);
            a.put(new JSONObject().put("ssid", r[0]).put("sec", security(r[1])).put("level", lv).put("bars", bars(lv))
                    .put("current", r[0].equals(cur)).put("saved", saved.contains(r[0])));
        }
        return a;
    }

    private WifiConfiguration find(String ssid) {
        try {
            for (WifiConfiguration c : wm.getConfiguredNetworks()) if (ssid.equals(unquote(c.SSID))) return c;
        } catch (Throwable ignored) { }
        return null;
    }

    /**
     * Kết nối mạng (chạy nền). password rỗng = dùng mật khẩu đã lưu (nếu có) hoặc mạng mở.
     * Không vào được trong 40 giây thì quay lại mạng trước đó.
     */
    public void connect(final String ssid, final String password, final String sec) throws Exception {
        if (busy) throw new Exception("Đang kết nối, đợi chút");
        check(ssid, password, sec);
        busy = true;
        joined = false;
        final String prevSsid = currentSsid();
        final int prevId = wm.getConnectionInfo() != null ? wm.getConnectionInfo().getNetworkId() : -1;
        new Thread(new Runnable() { @Override public void run() {
            try {
                status = "Đang kết nối “" + ssid + "”…";
                L.i("WiFi: kết nối " + ssid + (prevSsid.isEmpty() ? "" : " (đang ở " + prevSsid + ")"));
                WifiConfiguration old = find(ssid);
                int id;
                if (old != null && password.isEmpty()) id = old.networkId;
                else {
                    if (old != null) wm.removeNetwork(old.networkId);
                    WifiConfiguration c = new WifiConfiguration();
                    c.SSID = quote(ssid);
                    boolean shown = false;
                    for (String[] r : seen) shown |= ssid.equals(r[0]);
                    c.hiddenSSID = !shown;                                  // mạng ẩn / gõ tay: phải gọi đích danh
                    if ("psk".equals(sec)) c.preSharedKey = quote(password);
                    else if ("wep".equals(sec)) {
                        c.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE);
                        c.wepKeys[0] = password.matches("[0-9A-Fa-f]{10}|[0-9A-Fa-f]{26}") ? password : quote(password);
                        c.wepTxKeyIndex = 0;
                    } else c.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE);
                    id = wm.addNetwork(c);
                }
                if (id < 0) throw new Exception("Android không nhận cấu hình mạng này");
                wm.enableNetwork(id, true);
                wm.saveConfiguration();
                wm.reconnect();
                long until = System.currentTimeMillis() + waitMs;
                while (System.currentTimeMillis() < until) {
                    Thread.sleep(1000);
                    if (ssid.equals(currentSsid()) && Net.online() && wm.getConnectionInfo().getIpAddress() != 0) {
                        joined = true;
                        status = "Đã kết nối “" + ssid + "” — IP " + Net.ip();
                        L.i("WiFi: " + status);
                        if (prevId >= 0) try { wm.enableNetwork(prevId, false); } catch (Throwable ignored) { }   // mạng cũ vẫn được tự nối khi cần
                        return;
                    }
                }
                status = "Không vào được “" + ssid + "” (sai mật khẩu hoặc sóng yếu)" + (prevId >= 0 ? ", quay lại “" + prevSsid + "”" : "");
                L.i("WiFi: " + status);
                if (password.length() > 0) wm.removeNetwork(id);      // bỏ cấu hình sai
                if (prevId >= 0) { wm.enableNetwork(prevId, true); wm.reconnect(); }
            } catch (Throwable e) {
                status = "Lỗi kết nối WiFi: " + e.getMessage();
                L.e("WiFi", e);
                if (prevId >= 0) try { wm.enableNetwork(prevId, true); wm.reconnect(); } catch (Throwable ignored) { }
            } finally { busy = false; }
        } }, "wifi-connect").start();
    }

    public JSONArray saved() throws Exception {
        JSONArray a = new JSONArray();
        String cur = currentSsid();
        try { for (WifiConfiguration c : wm.getConfiguredNetworks()) { String s = unquote(c.SSID); a.put(new JSONObject().put("ssid", s).put("current", s.equals(cur))); } }
        catch (Throwable ignored) { }
        return a;
    }

    public boolean forget(String ssid) {
        if (ssid.equals(currentSsid())) return false;               // không quên mạng đang dùng (mất loa)
        WifiConfiguration c = find(ssid);
        if (c == null) return false;
        boolean ok = wm.removeNetwork(c.networkId);
        wm.saveConfiguration();
        return ok;
    }
}
