package app.ur;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.*;
import android.webkit.*;
import java.io.*;
import java.net.*;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONObject;
import static java.nio.charset.StandardCharsets.UTF_8;

// UI lives in assets/index.html; this class only does HTTP (no CORS in native), notifications and a keep-alive service.
public class Main extends Activity {
  WebView w;
  volatile boolean visible;
  final Map<String, HttpURLConnection> live = new ConcurrentHashMap<>();
  final AtomicInteger posts = new AtomicInteger();

  @Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    NotificationManager nm = getSystemService(NotificationManager.class);
    nm.createNotificationChannel(new NotificationChannel("run", "Running", NotificationManager.IMPORTANCE_LOW));
    nm.createNotificationChannel(new NotificationChannel("done", "Finished", NotificationManager.IMPORTANCE_DEFAULT));
    if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 0);
    // Studio's light/dark background behind the system bars
    boolean night = (getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
        == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    int bg = night ? 0xff181818 : 0xfffefefd;
    if (getActionBar() != null) getActionBar().hide();
    getWindow().setStatusBarColor(bg);
    getWindow().setNavigationBarColor(bg);
    if (!night) getWindow().getDecorView().setSystemUiVisibility(
        android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
    w = new WebView(this);
    w.setBackgroundColor(bg);
    w.getSettings().setJavaScriptEnabled(true);
    w.getSettings().setDomStorageEnabled(true);
    w.addJavascriptInterface(this, "Native");
    w.loadUrl("file:///android_asset/index.html");
    setContentView(w);
  }

  @Override protected void onResume() { super.onResume(); visible = true; }
  @Override protected void onPause() { super.onPause(); visible = false; }

  static PendingIntent tapOpens(Context c) {
    return PendingIntent.getActivity(c, 0, new Intent(c, Main.class), PendingIntent.FLAG_IMMUTABLE);
  }

  @Override public void onBackPressed() {
    w.evaluateJavascript("back()", v -> { if (!"true".equals(v)) super.onBackPressed(); });
  }

  // keep = long-lived stream that must survive the app going to the background
  @JavascriptInterface public void req(String id, String method, String url, String key, String body, boolean keep) {
    boolean post = keep;
    if (post) { posts.incrementAndGet(); startForegroundService(new Intent(this, Keep.class)); }
    new Thread(() -> {
      int code = -1;
      StringBuilder all = new StringBuilder();
      try {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        live.put(id, c);
        c.setConnectTimeout(15000);
        c.setReadTimeout(900000);
        c.setRequestMethod(method);
        c.setRequestProperty("Authorization", "Bearer " + key);
        if (!method.equals("GET")) { // Android's HttpURLConnection needs a (possibly empty) body for POST/PUT
          c.setDoOutput(true);
          c.setRequestProperty("Content-Type", "application/json");
          try (OutputStream o = c.getOutputStream()) { o.write(body.getBytes(UTF_8)); }
        }
        int rc = c.getResponseCode();
        InputStream in = rc < 400 ? c.getInputStream() : c.getErrorStream();
        if (in != null) try (BufferedReader r = new BufferedReader(new InputStreamReader(in, UTF_8))) {
          for (String l; (l = r.readLine()) != null; ) {
            // SSE data goes out as chunks; only the rest is kept for onDone (a long run's stream can be MBs)
            if (l.startsWith("data:")) js("onChunk", id, 0, l.substring(5).trim());
            else all.append(l).append('\n');
          }
        }
        code = rc;
      } catch (Exception e) { all.append(e); }
      live.remove(id);
      // stop goes through onStartCommand so it can never overtake the start
      if (post && posts.decrementAndGet() == 0) startService(new Intent(this, Keep.class).setAction("stop"));
      js("onDone", id, code, all.toString());
    }).start();
  }

  @JavascriptInterface public String get(String k) { return getSharedPreferences("s", 0).getString(k, null); }
  @JavascriptInterface public void set(String k, String v) { getSharedPreferences("s", 0).edit().putString(k, v).apply(); }

  @JavascriptInterface public void stop(String id) {
    HttpURLConnection c = live.get(id);
    if (c != null) new Thread(c::disconnect).start();
  }

  @JavascriptInterface public void open(String url) {
    try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception ignored) {}
  }

  @JavascriptInterface public void share(String text) {
    startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null));
  }

  @JavascriptInterface public void done(String title, String text) {
    if (!visible) getSystemService(NotificationManager.class).notify((int) System.currentTimeMillis(),
        new Notification.Builder(this, "done").setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(title).setContentText(text).setContentIntent(tapOpens(this)).setAutoCancel(true).build());
  }

  void js(String f, String id, int code, String s) {
    String q = f + "(" + JSONObject.quote(id) + "," + code + "," + JSONObject.quote(s) + ")";
    w.post(() -> w.evaluateJavascript(q, null));
  }

  // Keeps the process unfrozen while a prompt runs in the background; doubles as the "agent running" notification.
  public static class Keep extends Service {
    @Override public IBinder onBind(Intent i) { return null; }
    @Override public int onStartCommand(Intent i, int f, int id) {
      startForeground(1, new Notification.Builder(this, "run").setSmallIcon(android.R.drawable.stat_notify_sync)
          .setContentTitle("Agent running").setContentIntent(tapOpens(this)).build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
      if (i != null && "stop".equals(i.getAction())) stopSelf();
      return START_NOT_STICKY;
    }
  }
}
