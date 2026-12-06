package tw.mix.autoadb;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;

/**
 * Remote buttons for another phone's browser: http://PHONE-IP:8765/?k=KEY (home Wi-Fi only, key shown in the app).
 * Runs inside AllowService, which the system keeps bound, so it is up after every boot with no extra service.
 * ponytail: one connection at a time, request line only; enough for a handful of button presses
 */
class RemoteServer extends Thread {
    static final int PORT = 8765;
    private final AllowService svc;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile ServerSocket socket;

    RemoteServer(AllowService svc) { this.svc = svc; setDaemon(true); }

    /** The access key: random, made once, kept in device-protected storage (readable at boot). */
    static String key(Context c) {
        String k = AllowService.prefs(c).getString("remote_key", null);
        if (k == null) {
            byte[] b = new byte[6];
            new SecureRandom().nextBytes(b);
            StringBuilder s = new StringBuilder();
            for (byte x : b) s.append(String.format("%02x", x));
            k = s.toString();
            AllowService.prefs(c).edit().putString("remote_key", k).apply();
        }
        return k;
    }

    /** The URL to open on the other phone, or null when there's no IPv4 network. */
    static String url(Context c) {
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        LinkProperties lp = cm.getLinkProperties(cm.getActiveNetwork());
        if (lp == null) return null;
        for (LinkAddress a : lp.getLinkAddresses()) {
            if (a.getAddress() instanceof Inet4Address) {
                return "http://" + a.getAddress().getHostAddress() + ":" + PORT + "/?k=" + key(c);
            }
        }
        return null;
    }

    void close() {
        interrupt();
        try { if (socket != null) socket.close(); } catch (IOException ignored) {}
    }

    @Override
    public void run() {
        try (ServerSocket s = new ServerSocket(PORT)) {
            socket = s;
            Log.i(EnableJob.TAG, "remote buttons on port " + PORT);
            while (!isInterrupted()) {
                try (Socket c = s.accept()) {
                    c.setSoTimeout(5000);
                    handle(c);
                } catch (IOException e) {
                    if (s.isClosed()) return;
                }
            }
        } catch (IOException e) {
            Log.w(EnableJob.TAG, "remote buttons: cannot listen", e);
        }
    }

    private void handle(Socket c) throws IOException {
        BufferedReader in = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8));
        String line = in.readLine(); // "POST /a/vol_up?k=KEY HTTP/1.1"
        if (line == null) return;
        String[] parts = line.split(" ");
        if (parts.length < 2) { reply(c, "400 Bad Request", "text/plain", "bad request"); return; }
        String method = parts[0], target = parts[1];
        int q = target.indexOf("?k=");
        String path = q < 0 ? target : target.substring(0, q);
        String given = q < 0 ? "" : target.substring(q + 3);
        if (!MessageDigest.isEqual(given.getBytes(StandardCharsets.UTF_8), key(svc).getBytes(StandardCharsets.UTF_8))) {
            reply(c, "403 Forbidden", "text/plain; charset=utf-8", "Open the full link shown in the AutoADB app");
            return;
        }
        if (path.equals("/") && method.equals("GET")) {
            reply(c, "200 OK", "text/html; charset=utf-8", PAGE);
        } else if (path.startsWith("/a/") && method.equals("POST")) {
            String action = path.substring(3);
            main.post(() -> act(action));
            reply(c, "204 No Content", "text/plain", "");
        } else {
            reply(c, "404 Not Found", "text/plain", "not found");
        }
    }

    private void act(String a) {
        AudioManager audio = svc.getSystemService(AudioManager.class);
        switch (a) {
            case "vol_up": audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI); break;
            case "vol_down": audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI); break;
            case "mute": audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI); break;
            case "play_pause": media(audio, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE); break;
            case "next": media(audio, KeyEvent.KEYCODE_MEDIA_NEXT); break;
            case "prev": media(audio, KeyEvent.KEYCODE_MEDIA_PREVIOUS); break;
            case "back": svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK); break;
            case "home": svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME); break;
            case "screen_off": svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN); break;
            case "screen_on": wake(); break;
            default: Log.w(EnableJob.TAG, "remote buttons: unknown action");
        }
    }

    private static void media(AudioManager audio, int code) {
        long t = SystemClock.uptimeMillis();
        audio.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0));
        audio.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0));
    }

    @SuppressWarnings("deprecation") // ACQUIRE_CAUSES_WAKEUP is still the only way for an app to turn the screen on
    private void wake() {
        PowerManager pm = svc.getSystemService(PowerManager.class);
        pm.newWakeLock(PowerManager.FULL_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP, "autoadb:wake").acquire(3000);
        svc.startActivity(new Intent(svc, UnlockActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); // swipe lock away
    }

    private static void reply(Socket c, String status, String type, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        OutputStream out = c.getOutputStream();
        out.write(("HTTP/1.1 " + status + "\r\nContent-Type: " + type + "\r\nContent-Length: " + b.length
                + "\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(b);
        out.flush();
    }

    private static final String PAGE = "<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"utf-8\">"
        + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>Phone remote</title><style>"
        + "body{margin:0;font-family:system-ui,sans-serif;background:#111;color:#eee;display:flex;flex-direction:column;align-items:center;padding:16px}"
        + "h1{font-size:20px;margin:8px 0 16px}.g{display:grid;grid-template-columns:repeat(3,1fr);gap:12px;width:100%;max-width:420px}"
        + "button{font-size:18px;padding:22px 4px;border:0;border-radius:14px;background:#2a2a2a;color:#eee}"
        + "button:active{background:#4a7bd0}.w{grid-column:span 3}#s{margin-top:14px;min-height:1.2em;color:#9a9}"
        + "</style></head><body><h1>Phone remote</h1><div class=\"g\">"
        + "<button data-a=\"vol_down\">Vol −</button><button data-a=\"mute\">Mute</button><button data-a=\"vol_up\">Vol +</button>"
        + "<button data-a=\"prev\">⏮ Prev</button><button data-a=\"play_pause\">⏯ Play</button><button data-a=\"next\">Next ⏭</button>"
        + "<button data-a=\"back\">↩ Back</button><button data-a=\"home\">⌂ Home</button><button data-a=\"screen_on\">☀ Screen on</button>"
        + "<button class=\"w\" data-a=\"screen_off\">Screen off</button></div><div id=\"s\"></div><script>"
        + "const k=new URLSearchParams(location.search).get('k')||'',s=document.getElementById('s');"
        + "document.querySelectorAll('button').forEach(b=>b.onclick=async()=>{"
        + "try{const r=await fetch('/a/'+b.dataset.a+'?k='+encodeURIComponent(k),{method:'POST'});"
        + "s.textContent=r.ok?'✓ '+b.textContent:'Failed ('+r.status+')'}catch(e){s.textContent='Cannot reach the phone'}});"
        + "</script></body></html>";
}
