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

    public BtSpeaker(Context ctx) { this.ctx = ctx.getApplicationContext(); }

    void onConnect(Runnable r) { onConnect = r; }

    public synchronized void apply(boolean on, String name) {
        try {
            BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
            if (a == null) { status = "loa không có Bluetooth"; return; }
            if (!on) {
                unregister();
                try { setScanMode(a, 21 /* SCAN_MODE_CONNECTABLE */, 0); } catch (Throwable ignored) { }
                status = a.isEnabled() ? "đang bật (không cho tìm thấy)" : "tắt";
                return;
            }
            register();
            if (!a.isEnabled()) { a.enable(); status = "đang bật Bluetooth…"; waitOn(a); }
            if (name != null && !name.trim().isEmpty() && !name.trim().equals(a.getName())) a.setName(name.trim());
            boolean vis = false;
            try { vis = setScanMode(a, 23 /* SCAN_MODE_CONNECTABLE_DISCOVERABLE */, 0); }
            catch (Throwable e) { L.i("Bluetooth: không tự bật được chế độ cho tìm thấy (" + e + ")"); }
            checkSink(a);
            status = (vis ? "sẵn sàng — tìm “" + a.getName() + "” trên điện thoại" : "đã bật, tên “" + a.getName() + "” (có thể phải ghép đôi bằng nút trên loa)");
            L.i("Bluetooth: " + status);
        } catch (Throwable e) {
            status = "lỗi: " + e.getMessage();
            L.e("Bluetooth", e);
        }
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
                        L.i("Bluetooth: " + n + " đã kết nối");
                        Runnable r = onConnect;
                        if (r != null) r.run();
                    } else if (act.equals(BluetoothDevice.ACTION_ACL_DISCONNECTED)) {
                        if (n.equals(connected)) connected = "";
                        L.i("Bluetooth: " + n + " đã ngắt");
                    } else if (act.equals("android.bluetooth.device.action.PAIRING_REQUEST")) {
                        L.i("Bluetooth: " + n + " xin ghép đôi");
                        try {                                              // cần quyền hệ thống: thử, không được thì để loa tự xử lý
                            BluetoothDevice.class.getMethod("setPairingConfirmation", boolean.class).invoke(d, true);
                        } catch (Throwable e) { L.i("Bluetooth: không tự đồng ý ghép đôi được (" + e.getClass().getSimpleName() + ")"); }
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
