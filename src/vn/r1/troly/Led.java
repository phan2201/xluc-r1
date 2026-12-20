package vn.r1.troly;

import android.os.IBinder;
import java.lang.reflect.Method;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Vòng đèn LED của Phicomm R1, qua dịch vụ hệ thống "msgcenter" (IMessageCenterService.sendMsg(4096, mã, 0)).
 * Không cần root. Cách gọi và các mã hiệu ứng tham khảo dự án db-robot-phincomR1 (giấy phép Apache 2.0):
 * 501 nghe lệnh · 204 trả lời · 309 phát nhạc · 504 chờ · "505,309,503" nhịp thở · "309,210" báo lỗi.
 * Mỗi trạng thái là một dãy mã (CSV), gửi lần lượt cách nhau 120 ms.
 */
public final class Led {
    private Object service;
    private Method sendMsg;
    private boolean inited;
    public volatile boolean available = false;
    private volatile String last = null;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();   // gửi mã theo đúng thứ tự

    private synchronized void ensure() {
        if (inited) return;
        inited = true;
        try {
            Class<?> sm = Class.forName("android.os.ServiceManager");
            IBinder b = (IBinder) sm.getMethod("getService", String.class).invoke(null, "msgcenter");
            if (b == null) { L.i("Loa không có dịch vụ đèn msgcenter"); return; }
            Class<?> stub = Class.forName("android.os.IMessageCenterService$Stub");
            service = stub.getMethod("asInterface", IBinder.class).invoke(null, b);
            sendMsg = service.getClass().getMethod("sendMsg", int.class, int.class, int.class);
            available = true;
            L.i("Đèn LED sẵn sàng");
        } catch (Throwable e) {
            L.i("Không điều khiển được đèn LED: " + e);
        }
    }

    /** Đổi hiệu ứng; bỏ qua nếu trùng hiệu ứng đang hiện (trừ khi force). */
    public void show(final String csv, boolean force) {
        if (csv == null || csv.trim().isEmpty()) return;
        if (!force && csv.equals(last)) return;
        last = csv;
        worker.execute(new Runnable() {
            @Override public void run() {
                ensure();
                if (!available) return;
                for (String c : csv.split(",")) {
                    try {
                        sendMsg.invoke(service, 4096, Integer.parseInt(c.trim()), 0);
                        Thread.sleep(120);
                    } catch (NumberFormatException ignored) {
                    } catch (Throwable e) { L.i("Gửi mã đèn " + c + " lỗi: " + e); }
                }
            }
        });
    }

    public void forget() { last = null; }
}
