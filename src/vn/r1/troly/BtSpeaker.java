package vn.r1.troly;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;

/**
 * Chế độ loa Bluetooth: bật Bluetooth, đặt tên, cho điện thoại tìm thấy để kết nối phát nhạc.
 * Nhận nhạc Bluetooth (A2DP sink) do phần mềm gốc của loa lo; app chỉ bật và báo trạng thái.
 * Chưa thử trên loa thật: mọi bước đều bọc lỗi, không làm app chết.
 */
public final class BtSpeaker {
    static final int A2DP_SINK = 11;                 // BluetoothProfile.A2DP_SINK (ẩn trên Android 5.1)
    private final Context ctx;
    volatile String status = "tắt";
    volatile String connected = "";
    volatile Boolean sink = null;                    // loa có nhận nhạc Bluetooth không (null = chưa rõ)
    private BroadcastReceiver rx;
    private Runnable onConnect;
    /** Lúc bật chế độ Bluetooth hoặc lúc điện thoại cuối cùng ngắt kết nối (để tự tắt khi lâu không ai dùng). */
    volatile long idleSince = 0;
    volatile boolean on = false;

    private String helper(String... args) {
        try {
            String out = Root.run(Root.javaCmd(ctx.getApplicationInfo().sourceDir, "vn.r1.troly.BtHelper", args), 20000).trim();
            L.i("Bluetooth (quyền root): " + (out.isEmpty() ? "không có kết quả" : out));
            return out;
        } catch (Throwable e) {
            L.i("Bluetooth: không chạy được bằng quyền root (" + e.getMessage() + ")");
            return "";
        }
    }

    public BtSpeaker(Context ctx) { this.ctx = ctx.getApplicationContext(); }

    void onConnect(Runnable r) { onConnect = r; }

    public synchronized void apply(boolean on, String name) {
        try {
            BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
            if (a == null) { status = "loa không có Bluetooth"; return; }
            this.on = on;
            if (!on) {
                unregister();
                try { setScanMode(a, 21 /* SCAN_MODE_CONNECTABLE */, 0); } catch (Throwable ignored) { }
                try { if (connected.isEmpty()) a.disable(); } catch (Throwable ignored) { }
                connected = "";
                status = "tắt";
                return;
            }
            idleSince = System.currentTimeMillis();
            register();
            if (!a.isEnabled()) { a.enable(); status = "đang bật Bluetooth…"; waitOn(a); }
            if (name != null && !name.trim().isEmpty() && !name.trim().equals(a.getName())) a.setName(name.trim());
            boolean vis = false;
            try { vis = setScanMode(a, 23 /* SCAN_MODE_CONNECTABLE_DISCOVERABLE */, 0) && a.getScanMode() == 23; }
            catch (Throwable e) { L.i("Bluetooth: app không tự bật được chế độ cho tìm thấy (" + e.getClass().getSimpleName() + "), thử bằng quyền root"); }
            if (!vis) {                                         // app thường không được: nhờ quyền root của loa
                helper("on", name == null ? "" : name.trim());
                vis = a.getScanMode() == 23;
            }
            checkSink(a);
            status = vis ? "sẵn sàng — tìm “" + a.getName() + "” trên điện thoại rồi kết nối"
                    : "đã bật nhưng điện thoại có thể không tìm thấy loa (loa không cho bật chế độ hiển thị — xem nhật ký)";
            L.i("Bluetooth: " + status);
        } catch (Throwable e) {
            status = "lỗi: " + e.getMessage();
            L.e("Bluetooth", e);
        }
    }

    /** Câu nói đúng với trạng thái thật sau khi bật / tắt (trước đây loa luôn nói "đã bật" dù không bật được). */
    String spoken(boolean wantOn, String name) {
        try {
            BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
            if (a == null) return "Loa này không có Bluetooth.";
            if (!wantOn) return a.isEnabled() && !connected.isEmpty() ? "Đã tắt chế độ loa Bluetooth." : "Đã tắt Bluetooth.";
            if (!a.isEnabled()) return "Loa chưa bật được Bluetooth. Bạn xem nhật ký trên trang điều khiển nhé.";
            String n = a.getName() == null ? name : a.getName();
            if (a.getScanMode() == 23) return "Đã bật Bluetooth. Trên điện thoại, tìm " + n + " rồi kết nối.";
            return "Đã bật Bluetooth, nhưng loa chưa cho điện thoại mới tìm thấy. Điện thoại đã từng ghép đôi với loa thì vẫn kết nối được.";
        } catch (Throwable e) { return "Bluetooth bị lỗi: " + e.getMessage(); }
    }

    private static void waitOn(BluetoothAdapter a) {
        for (int i = 0; i < 50 && !a.isEnabled(); i++) try { Thread.sleep(200); } catch (InterruptedException e) { return; }
    }

    /** BluetoothAdapter.setScanMode(mode, duration) là hàm ẩn: gọi bằng phản chiếu. */
    static boolean setScanMode(BluetoothAdapter a, int mode, int duration) throws Exception {
        try {
            Object r = BluetoothAdapter.class.getMethod("setScanMode", int.class, int.class).invoke(a, mode, duration);
            return Boolean.TRUE.equals(r);
        } catch (NoSuchMethodException e) {
            Object r = BluetoothAdapter.class.getMethod("setScanMode", int.class).invoke(a, mode);
            return Boolean.TRUE.equals(r);
        }
    }

    private void checkSink(BluetoothAdapter a) {
        try {
            boolean ok = a.getProfileProxy(ctx, new BluetoothProfile.ServiceListener() {
                @Override public void onServiceConnected(int p, BluetoothProfile proxy) {
                    sink = true;
                    try { a.closeProfileProxy(p, proxy); } catch (Throwable ignored) { }
                }
                @Override public void onServiceDisconnected(int p) { }
            }, A2DP_SINK);
            if (!ok) sink = false;
        } catch (Throwable e) { sink = false; }
    }

    private void register() {
        if (rx != null) return;
        rx = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                try {
                    BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                    String n = d == null ? "" : String.valueOf(d.getName());
                    String act = String.valueOf(i.getAction());
                    if (act.equals(BluetoothDevice.ACTION_ACL_CONNECTED)) {
                        connected = n;
                        status = "đang kết nối " + n;
                        L.i("Bluetooth: " + n + " đã kết nối");
                        Runnable r = onConnect;
                        if (r != null) r.run();
                    } else if (act.equals(BluetoothDevice.ACTION_ACL_DISCONNECTED)) {
                        if (n.equals(connected)) connected = "";
                        idleSince = System.currentTimeMillis();
                        if (BtSpeaker.this.on) status = "sẵn sàng — chờ điện thoại kết nối";
                        L.i("Bluetooth: " + n + " đã ngắt");
                    } else if (act.equals("android.bluetooth.device.action.PAIRING_REQUEST")) {
                        L.i("Bluetooth: " + n + " xin ghép đôi");
                        boolean ok = false;
                        try {                                              // cần quyền hệ thống: app thường thường bị từ chối
                            ok = Boolean.TRUE.equals(BluetoothDevice.class.getMethod("setPairingConfirmation", boolean.class).invoke(d, true));
                        } catch (Throwable e) { ok = false; }
                        if (!ok && d != null) {                            // loa không màn hình để bấm đồng ý: đồng ý bằng quyền root
                            final String mac = d.getAddress();
                            new Thread(new Runnable() { @Override public void run() { helper("pair", mac); } }, "bt-pair").start();
                        }
                    }
                } catch (Throwable e) { L.e("Bluetooth", e); }
            }
        };
        IntentFilter f = new IntentFilter();
        f.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
        f.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
        f.addAction("android.bluetooth.device.action.PAIRING_REQUEST");
        f.setPriority(IntentFilter.SYSTEM_HIGH_PRIORITY - 1);
        ctx.registerReceiver(rx, f);
    }

    private void unregister() {
        if (rx == null) return;
        try { ctx.unregisterReceiver(rx); } catch (Throwable ignored) { }
        rx = null;
    }

    public void stop() { unregister(); }
}
