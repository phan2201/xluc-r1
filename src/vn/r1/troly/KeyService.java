package vn.r1.troly;

import android.accessibilityservice.AccessibilityService;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

/**
 * Nhận nút trên đầu loa ở mọi lúc (trợ năng lọc phím), không cần màn hình app ở trên cùng.
 * Trước đây nút chỉ chạy khi MainActivity đang hiện: app khác (AI BOX…) che là mất nút.
 * Dịch vụ được app tự bật qua ADB nội bộ (settings put secure enabled_accessibility_services …).
 */
public final class KeyService extends AccessibilityService {
    static volatile boolean running = false;

    static boolean isButton(int k) {
        return k == MainActivity.KEYCODE_PHICOMM_OK || k == KeyEvent.KEYCODE_HEADSETHOOK || k == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;
    }

    @Override protected void onServiceConnected() { running = true; L.i("Nút trên loa: nhận qua dịch vụ trợ năng"); }

    @Override protected boolean onKeyEvent(KeyEvent e) {
        if (!isButton(e.getKeyCode())) return false;
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
            TroLyService s = TroLyService.self;
            if (s != null) s.buttonDown("trợ năng");
        }
        return true;
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }
    @Override public void onInterrupt() { }
    @Override public boolean onUnbind(android.content.Intent i) { running = false; return super.onUnbind(i); }
    @Override public void onDestroy() { running = false; super.onDestroy(); }
}
