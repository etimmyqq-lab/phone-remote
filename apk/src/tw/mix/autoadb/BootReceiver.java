package tw.mix.autoadb;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.util.Log;

public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        boolean boot = Intent.ACTION_BOOT_COMPLETED.equals(i.getAction());
        PendingResult pending = goAsync(); // background broadcast: ~60s budget
        new Thread(() -> {
            boolean on = false;
            try {
                EnableJob.enableAllowService(c);
                if (boot) {
                    // system_server is busy right after boot and drops a quick 0->1 toggle: let it settle
                    SystemClock.sleep(20_000);
                    for (int t = 0; t < 4 && !EnableJob.wifiConnected(c); t++) SystemClock.sleep(5_000);
                }
                // force only at boot: an app update arrives over this very adb link, toggling would cut it
                on = EnableJob.enable(c, boot);
                Log.i(EnableJob.TAG, (boot ? "boot" : "update") + ": wireless debugging on = " + on);
                if (boot && on) {
                    // the trust dialog pops up behind the lock screen: once it's there, clear the lock so AllowService can press it
                    // (background start allowed: the system binds our AllowService)
                    SystemClock.sleep(3_000);
                    c.startActivity(new Intent(c, UnlockActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                }
            } catch (SecurityException e) {
                Log.w(EnableJob.TAG, "missing WRITE_SECURE_SETTINGS grant", e);
            } finally {
                EnableJob.schedule(c, !on); // still no Wi-Fi: the startup job retries until there is
                pending.finish();
            }
        }).start();
    }
}
