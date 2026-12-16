package in.sawaransh.lilacfiles;

import android.content.*;
import android.net.Uri;
import android.widget.*;
import java.io.*;
import java.net.URL;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

/** Checks public release metadata only. Downloads and installation stay outside this feature. */
final class Updates {
  static final String REPO = "sawaransh/LilacFiles";
  final Main m;
  boolean checking;

  Updates(Main m) {
    this.m = m;
  }

  static boolean newer(String tag, String installed) {
    if (!tag.matches("v?[0-9]{1,8}([.][0-9]{1,8}){2}")) return false;
    String[] next = tag.replaceFirst("^v", "").split("[.]"), current = installed.split("[.]");
    for (int i = 0; i < 3; i++) {
      int cmp = Integer.compare(Integer.parseInt(next[i]), Integer.parseInt(current[i]));
      if (cmp != 0) return cmp > 0;
    }
    return false;
  }

  void releases() {
    try {
      m.startActivity(
          new Intent(
              Intent.ACTION_VIEW, Uri.parse("https://github.com/" + REPO + "/releases/latest")));
    } catch (ActivityNotFoundException e) {
      m.toast("No browser available");
    }
  }

  static String latest() throws Exception {
    HttpsURLConnection c =
        (HttpsURLConnection)
            new URL("https://api.github.com/repos/" + REPO + "/releases/latest").openConnection();
    c.setConnectTimeout(8000);
    c.setReadTimeout(10000);
    c.setRequestProperty("User-Agent", "LilacFiles-Android");
    c.setRequestProperty("Accept", "application/vnd.github+json");
    try {
      if (c.getResponseCode() != 200)
        throw new IOException("GitHub returned " + c.getResponseCode());
      try (InputStream in = c.getInputStream();
          ByteArrayOutputStream out = new ByteArrayOutputStream()) {
        Disk.pump(in, out, 524288);
        JSONObject release = new JSONObject(out.toString("UTF-8"));
        if (release.optBoolean("draft") || release.optBoolean("prerelease"))
          throw new IOException();
        String tag = release.getString("tag_name");
        if (!tag.matches("v?[0-9]{1,8}([.][0-9]{1,8}){2}")) throw new IOException();
        return tag;
      }
    } finally {
      c.disconnect();
    }
  }

  void check(boolean manual) {
    if (checking) {
      if (manual) m.toast("Already checking GitHub");
      return;
    }
    long now = System.currentTimeMillis();
    if (!manual
        && (!m.prefs.getBoolean("githubCheck", false)
            || now - m.prefs.getLong("lastCheck", 0) < 86400000L)) return;
    android.app.Dialog origin = m.dialog;
    checking = true;
    if (manual) m.toast("Checking GitHub…");
    m.images.submit(
        () -> {
          try {
            String installed =
                m.getPackageManager().getPackageInfo(m.getPackageName(), 0).versionName;
            String tag = latest();
            boolean available = newer(tag, installed);
            m.ui.post(
                () -> {
                  checking = false;
                  if (m.isDestroyed() || (!manual && !m.prefs.getBoolean("githubCheck", false)))
                    return;
                  m.prefs.edit().putLong("lastCheck", now).putString("lastRelease", tag).apply();
                  if (m.paused || m.isFinishing()) return;
                  if (manual && origin != m.dialog) {
                    m.toast(available ? "Update available · " + tag : "Up to date");
                    return;
                  }
                  if (!manual && (!available || m.dialog != null || m.page != 0 || m.selecting)) {
                    if (available) m.toast("Lilac Files " + tag + " available in Settings");
                    return;
                  }
                  LinearLayout b = m.sheet(available ? "Update available" : "Up to date");
                  m.hint(
                      b,
                      "Installed "
                          + installed
                          + "   ·   Latest "
                          + tag
                          + (available ? "\n\nChoose whether to download the APK on GitHub." : ""));
                  m.option(b, R.drawable.ic_open_in_new, "View GitHub release", this::releases);
                });
          } catch (Exception error) {
            m.ui.post(
                () -> {
                  checking = false;
                  if (manual && !m.isDestroyed())
                    m.toast("Couldn’t check GitHub. Try again later.");
                });
          }
        });
  }
}
