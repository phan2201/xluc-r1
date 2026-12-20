package vn.r1.troly;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Bật loa, hoặc vừa tự cập nhật xong (MY_PACKAGE_REPLACED): chạy dịch vụ và mở màn hình app (để nhận nút bấm). */
public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        c.startService(new Intent(c, TroLyService.class));
        try {
            c.startActivity(new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception ignored) { }
    }
}
