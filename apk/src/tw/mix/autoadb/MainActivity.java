package tw.mix.autoadb;

import android.app.Activity;
import android.os.Bundle;
import android.os.BatteryManager;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

/** One screen: status, a button to turn wireless debugging on now, and the one-time adb grant. */
public class MainActivity extends Activity {
    private TextView status;
    private Switch stayAwake;
    private Switch landscape;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(48, 96, 48, 48);
        root.setGravity(Gravity.CENTER_HORIZONTAL);

        TextView title = new TextView(this);
        title.setText("AutoADB");
        title.setTextSize(26);
        root.addView(title);

        status = new TextView(this);
        status.setTextSize(17);
        status.setPadding(0, 32, 0, 32);
        status.setTextIsSelectable(true);
        root.addView(status);

        Button now = new Button(this);
        now.setText("Turn on wireless debugging now");
        now.setTextSize(18);
        now.setOnClickListener(v -> refresh(true));
        root.addView(now);

        stayAwake = new Switch(this);
        stayAwake.setText("Keep screen on while charging");
        stayAwake.setTextSize(18);
        stayAwake.setPadding(0, 32, 0, 0);
        stayAwake.setOnCheckedChangeListener((button, checked) -> setStayAwake(checked));
        root.addView(stayAwake);

        landscape = new Switch(this);
        landscape.setText("Always landscape (all apps)");
        landscape.setTextSize(18);
        landscape.setPadding(0, 32, 0, 0);
        landscape.setOnCheckedChangeListener((button, checked) -> {
            AllowService.prefs(this).edit().putBoolean("landscape", checked).apply();
            if (AllowService.instance != null) AllowService.instance.applyLandscape();
        });
        root.addView(landscape);

        TextView ssidLabel = new TextView(this);
        ssidLabel.setText("Home Wi-Fi name (SSID) to auto-allow. Exact name, e.g. MyHome-5G. Empty = off.");
        ssidLabel.setTextSize(15);
        ssidLabel.setPadding(0, 40, 0, 8);
        root.addView(ssidLabel);
        android.widget.EditText ssid = new android.widget.EditText(this);
        ssid.setSingleLine(true);
        ssid.setText(AllowService.homeSsid(this));
        root.addView(ssid, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        Button save = new Button(this);
        save.setText("Save Wi-Fi name");
        save.setOnClickListener(v -> {
            AllowService.prefs(this).edit().putString("home_ssid", ssid.getText().toString().trim()).apply();
            android.widget.Toast.makeText(this, "Saved", android.widget.Toast.LENGTH_SHORT).show();
        });
        root.addView(save);

        android.widget.ScrollView scroll = new android.widget.ScrollView(this); // the screen got taller than a phone in landscape
        scroll.addView(root);
        setContentView(scroll);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh(false);
    }

    private void setStayAwake(boolean checked) {
        if (!EnableJob.granted(this)) return;
        int sources = checked ? BatteryManager.BATTERY_PLUGGED_AC
                | BatteryManager.BATTERY_PLUGGED_USB | BatteryManager.BATTERY_PLUGGED_WIRELESS : 0;
        try {
            if (!Settings.Global.putInt(getContentResolver(),
                    Settings.Global.STAY_ON_WHILE_PLUGGED_IN, sources)) {
                status.setText("Could not change the keep-screen-on setting.");
            }
        } catch (SecurityException e) {
            status.setText("Could not change the keep-screen-on setting: " + e.getMessage());
        }
        updateStayAwake();
    }

    private void updateStayAwake() {
        stayAwake.setEnabled(EnableJob.granted(this));
        boolean enabled = Settings.Global.getInt(getContentResolver(),
                Settings.Global.STAY_ON_WHILE_PLUGGED_IN, 0) != 0;
        stayAwake.setOnCheckedChangeListener(null);
        stayAwake.setChecked(enabled);
        stayAwake.setOnCheckedChangeListener((button, checked) -> setStayAwake(checked));
    }

    private String remoteUrl() {
        if (AllowService.instance == null) return "(turn on the accessibility service \"Auto-allow wireless debugging\" first)";
        String u = RemoteServer.url(this);
        return u == null ? "(not connected to Wi-Fi)" : u;
    }

    private void refresh(boolean turnOn) {
        updateStayAwake();
        landscape.setEnabled(AllowService.instance != null); // needs the accessibility service running
        landscape.setChecked(AllowService.prefs(this).getBoolean("landscape", false));
        if (!EnableJob.granted(this)) {
            status.setText("One more step: run this once on the computer\n\nadb shell pm grant tw.mix.autoadb android.permission.WRITE_SECURE_SETTINGS\n\nAfter that the app checks Wi-Fi regularly and turns wireless debugging on.");
            return;
        }
        EnableJob.schedule(this, false); // periodic check only: a startup job here would toggle adb on every app open
        if (turnOn) {
            status.setText("Restarting wireless debugging…");
            new Thread(() -> {
                String err = null;
                try {
                    EnableJob.enable(this, true); // the person pressed the button: really restart it
                } catch (SecurityException e) {
                    err = e.getMessage();
                }
                String e2 = err;
                runOnUiThread(() -> { if (e2 != null) status.setText("Failed to turn on: " + e2); else refresh(false); });
            }).start();
            return;
        }
        boolean on = Settings.Global.getInt(getContentResolver(), EnableJob.ADB_WIFI, 0) == 1;
        status.setText((on ? "● Wireless debugging: on" : "○ Wireless debugging: off")
                + "\n\nGranted. Checked at boot and periodically while on Wi-Fi; Android may delay the checks."
                + "\n\nRemote link for another phone (same Wi-Fi, open in a browser):\n" + remoteUrl());
    }
}
