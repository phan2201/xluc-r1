package vn.r1.troly;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;
import android.widget.TextView;

/**
 * Màn hình của app. Loa không có màn hình, nhưng app cần một màn hình đang ở trên cùng để nhận nút bấm
 * trên đầu loa (KEYCODE_PHICOMM_OK = 275). Dịch vụ tự mở lại màn hình này nếu bị che (cài đặt keepFront).
 */
public class MainActivity extends Activity {
    public static volatile boolean visible = false;
    static final int KEYCODE_PHICOMM_OK = 275;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        startService(new Intent(this, TroLyService.class));
        TextView tv = new TextView(this);
        tv.setTextSize(22);
        tv.setPadding(40, 40, 40, 40);
        tv.setText("XLUC R1 đang chạy.\nBấm nút trên đầu loa để nói, bấm lần nữa để dừng.\n"
                + "Trang điều khiển: http://" + Net.ip() + ":" + WebServer.port);
        setContentView(tv);
    }

    @Override protected void onResume() { super.onResume(); visible = true; }
    @Override protected void onPause() { visible = false; super.onPause(); }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (k == KEYCODE_PHICOMM_OK || k == KeyEvent.KEYCODE_HEADSETHOOK || k == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0 && !KeyService.running) {   // trợ năng đã nhận thì thôi
                TroLyService s = TroLyService.self;
                if (s != null) s.hardwareButton();
                else startService(new Intent(this, TroLyService.class));
            }
            return true;
        }
        if (k == KeyEvent.KEYCODE_BACK) return true;   // giữ app ở trên cùng
        return super.dispatchKeyEvent(e);
    }
}
