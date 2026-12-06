package tw.mix.autoadb;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.provider.Settings;
import android.util.Log;

public class EnableJob extends JobService {
    static final String TAG = "AutoAdb";
    static final String ADB_WIFI = "adb_wifi_enabled"; // Android's constant is hidden.
    private static final int STARTUP_JOB = 1;
    private static final int PERIODIC_JOB = 2;

    static void schedule(Context context) { schedule(context, true); }

    /** startup=false when boot already turned it on, so the startup job does not toggle it again. */
    static void schedule(Context context, boolean startup) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        ComponentName service = new ComponentName(context, EnableJob.class);
        if (!startup) scheduler.cancel(STARTUP_JOB);
        else if (scheduler.getPendingJob(STARTUP_JOB) == null) {
            scheduleJob(scheduler, new JobInfo.Builder(STARTUP_JOB, service)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build());
        }
        if (scheduler.getPendingJob(PERIODIC_JOB) == null) {
            scheduleJob(scheduler, new JobInfo.Builder(PERIODIC_JOB, service)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(15 * 60 * 1000L).setPersisted(true).build());
        }
    }

    private static void scheduleJob(JobScheduler scheduler, JobInfo job) {
        if (scheduler.schedule(job) != JobScheduler.RESULT_SUCCESS) {
            Log.e(TAG, "cannot schedule job: " + job.getId());
        }
    }

    static boolean wifiConnected(Context context) {
        ConnectivityManager connectivity = context.getSystemService(ConnectivityManager.class);
        for (Network network : connectivity.getAllNetworks()) {
            NetworkCapabilities capabilities = connectivity.getNetworkCapabilities(network);
            if (capabilities != null && capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                return true;
            }
        }
        return false;
    }

    /**
     * force: at boot the system skips adbwifi when Wi-Fi is not up yet but leaves the setting at 1,
     * so "already 1" proves nothing. Toggle 0 -> 1 to really start it (only where no laptop is connected yet).
     */
    static boolean enable(Context context, boolean force) {
        if (!wifiConnected(context)) return false;
        android.content.ContentResolver r = context.getContentResolver();
        if (Settings.Global.getInt(r, ADB_WIFI, 0) == 1) {
            if (!force) return true;
            Settings.Global.putInt(r, ADB_WIFI, 0);
            android.os.SystemClock.sleep(3000); // a short gap gets both changes read as "1" by a busy system_server
        }
        return Settings.Global.putInt(r, ADB_WIFI, 1);
    }

    /** Turn on AllowService (needs the same WRITE_SECURE_SETTINGS grant); keeps any other enabled services. */
    static void enableAllowService(Context context) {
        android.content.ContentResolver r = context.getContentResolver();
        String me = new ComponentName(context, AllowService.class).flattenToString();
        String list = Settings.Secure.getString(r, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (list == null || list.isEmpty()) list = me;
        else if (!list.contains(me)) list = list + ":" + me;
        Settings.Secure.putString(r, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, list);
        Settings.Secure.putInt(r, Settings.Secure.ACCESSIBILITY_ENABLED, 1);
    }

    static boolean granted(Context context) {
        return context.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS)
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public boolean onStartJob(JobParameters parameters) {
        // boot often brings mobile data up before Wi-Fi: retry the startup job (30s backoff) instead of waiting 15 min
        if (parameters.getJobId() == STARTUP_JOB && !wifiConnected(this)) {
            jobFinished(parameters, true);
            return true;
        }
        try {
            boolean startup = parameters.getJobId() == STARTUP_JOB;
            Log.i(TAG, "job " + parameters.getJobId() + ": wireless debugging on = " + enable(this, startup));
        } catch (SecurityException e) {
            Log.w(TAG, "missing WRITE_SECURE_SETTINGS grant", e);
        }
        return false;
    }

    @Override
    public boolean onStopJob(JobParameters parameters) {
        return true;
    }
}
