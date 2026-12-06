package tw.mix.autoadb;

import android.app.Activity;
import android.app.KeyguardManager;
import android.os.Bundle;
import android.util.Log;

/**
 * The "allow wireless debugging" dialog hides behind the lock screen at boot, out of AllowService's reach.
 * Show over the lock screen and ask to dismiss it: a swipe-only lock goes away; a PIN/pattern just shows its prompt.
 */
public class UnlockActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setShowWhenLocked(true);
        getSystemService(KeyguardManager.class).requestDismissKeyguard(this, new KeyguardManager.KeyguardDismissCallback() {
            @Override public void onDismissSucceeded() { done("dismissed"); }
            @Override public void onDismissCancelled() { done("cancelled"); }
            @Override public void onDismissError() { done("error"); }
        });
    }

    private void done(String how) {
        Log.i(EnableJob.TAG, "lock screen " + how);
        finish();
    }
}
