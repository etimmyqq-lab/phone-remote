package tw.mix.autoadb;

import android.accessibilityservice.AccessibilityService;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.List;

/**
 * Some phones (seen on a Sony Xperia, Android 12) lose the trusted-network list on every boot
 * (AdbKeyStore "Expected keyStore, but got tag=adbKey"), so System UI asks "allow wireless debugging on this network?"
 * each time. Press Allow, but only on the Wi-Fi whose name was entered in the app.
 */
public class AllowService extends AccessibilityService {
    /** The Wi-Fi name (SSID) typed in the app; empty = never auto-allow. */
    static String homeSsid(android.content.Context c) {
        return prefs(c).getString("home_ssid", "").trim();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        String home = homeSsid(this);
        if (home.isEmpty()) return;
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null || !"com.android.systemui".contentEquals(root.getPackageName())) {
            // the dialog may not be the active window (e.g. under the lock screen): look through all windows
            root = null;
            for (android.view.accessibility.AccessibilityWindowInfo w : getWindows()) {
                AccessibilityNodeInfo r = w.getRoot();
                if (r != null && "com.android.systemui".contentEquals(r.getPackageName()) && hasSsid(r)) { root = r; break; }
            }
            if (root == null) return;
        }
        StringBuilder text = new StringBuilder();
        collect(root, text);
        String all = text.toString();
        // the dialog shows "Network Name (SSID)" + the SSID and a BSSID line
        boolean isDialog = all.contains("SSID") && all.contains("BSSID");
        // System UI shows the SSID in quotes: match the whole name, not a part of it
        if (!isDialog || !all.contains("\"" + home + "\"")) return;

        List<AccessibilityNodeInfo> allow = root.findAccessibilityNodeInfosByViewId("android:id/button1");
        if (allow.isEmpty()) return;
        AccessibilityNodeInfo box = findCheckBox(root);
        if (box != null && !box.isChecked()) box.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        allow.get(0).performAction(AccessibilityNodeInfo.ACTION_CLICK);
        Log.i(EnableJob.TAG, "allowed wireless debugging on home Wi-Fi");
    }

    private static boolean hasSsid(AccessibilityNodeInfo r) {
        StringBuilder t = new StringBuilder();
        collect(r, t);
        return t.indexOf("SSID") >= 0;
    }

    private static void collect(AccessibilityNodeInfo n, StringBuilder out) {
        if (n == null) return;
        if (n.getText() != null) out.append(n.getText()).append('\n');
        for (int i = 0; i < n.getChildCount(); i++) collect(n.getChild(i), out);
    }

    private static AccessibilityNodeInfo findCheckBox(AccessibilityNodeInfo n) {
        if (n == null) return null;
        if (n.isCheckable()) return n;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo f = findCheckBox(n.getChild(i));
            if (f != null) return f;
        }
        return null;
    }

    // --- always landscape: an invisible overlay that asks for landscape forces every app to follow ---
    static AllowService instance; // set while the system has us bound; MainActivity flips the switch through it
    private android.view.View rotView;
    private RemoteServer server; // remote buttons page for another phone

    static android.content.SharedPreferences prefs(android.content.Context c) {
        // device-protected: readable at boot before the first unlock
        return c.createDeviceProtectedStorageContext().getSharedPreferences("autoadb", MODE_PRIVATE);
    }

    @Override
    protected void onServiceConnected() {
        instance = this;
        applyLandscape();
        if (server == null) { server = new RemoteServer(this); server.start(); }
    }

    @Override
    public boolean onUnbind(android.content.Intent i) {
        instance = null;
        if (server != null) { server.close(); server = null; }
        return super.onUnbind(i);
    }

    void applyLandscape() {
        boolean on = prefs(this).getBoolean("landscape", false);
        android.view.WindowManager wm = getSystemService(android.view.WindowManager.class);
        if (on && rotView == null) {
            android.view.WindowManager.LayoutParams lp = new android.view.WindowManager.LayoutParams(0, 0,
                    android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                    android.graphics.PixelFormat.TRANSLUCENT);
            lp.screenOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE;
            rotView = new android.view.View(this);
            wm.addView(rotView, lp);
        } else if (!on && rotView != null) {
            wm.removeView(rotView);
            rotView = null;
        }
    }

    @Override
    public void onInterrupt() {}
}
