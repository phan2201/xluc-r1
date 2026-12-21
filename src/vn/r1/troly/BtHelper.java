package vn.r1.troly;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.os.Looper;

/**
 * Chạy bằng quyền root qua app_process (không phải trong app): làm những việc Bluetooth cần quyền hệ thống mà
 * loa không màn hình không bấm được — cho điện thoại tìm thấy mãi, đồng ý ghép đôi.
 *   CLASSPATH=<apk> app_process /system/bin vn.r1.troly.BtHelper on "XLUC R1" | off | pair AA:BB:CC:DD:EE:FF | info
 */
public final class BtHelper {
    public static void main(String[] a) {
        try {
            if (Looper.myLooper() == null) Looper.prepare();
            BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
            if (ad == null) { System.out.println("ERR không có Bluetooth"); return; }
            String cmd = a.length > 0 ? a[0] : "info";
            switch (cmd) {
                case "on": {
                    if (!ad.isEnabled()) { ad.enable(); for (int i = 0; i < 50 && !ad.isEnabled(); i++) Thread.sleep(200); }
                    if (a.length > 1 && !a[1].isEmpty()) ad.setName(a[1]);
                    try { BluetoothAdapter.class.getMethod("setDiscoverableTimeout", int.class).invoke(ad, 0); } catch (Throwable ignored) { }
                    boolean ok = BtSpeaker.setScanMode(ad, 23, 0);
                    System.out.println("OK on enabled=" + ad.isEnabled() + " scan=" + ad.getScanMode() + " set=" + ok + " name=" + ad.getName());
                    break;
                }
                case "off":
                    try { BtSpeaker.setScanMode(ad, 21, 0); } catch (Throwable ignored) { }
                    ad.disable();
                    System.out.println("OK off");
                    break;
                case "pair": {
                    BluetoothDevice d = ad.getRemoteDevice(a[1]);
                    boolean c = false, p = false;
                    try { c = (Boolean) BluetoothDevice.class.getMethod("setPairingConfirmation", boolean.class).invoke(d, true); } catch (Throwable e) { System.out.println("confirm: " + e); }
                    try { p = (Boolean) BluetoothDevice.class.getMethod("setPin", byte[].class).invoke(d, (Object) "0000".getBytes("UTF-8")); } catch (Throwable ignored) { }
                    System.out.println("OK pair confirm=" + c + " pin=" + p + " bond=" + d.getBondState());
                    break;
                }
                default:
                    StringBuilder b = new StringBuilder("OK info enabled=" + ad.isEnabled() + " scan=" + ad.getScanMode() + " name=" + ad.getName() + " bonded=");
                    for (BluetoothDevice d : ad.getBondedDevices()) b.append(d.getName()).append(';');
                    System.out.println(b);
            }
        } catch (Throwable e) {
            System.out.println("ERR " + e);
        }
        System.exit(0);
    }
}
