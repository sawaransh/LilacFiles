package in.sawaransh.lilacfiles;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.Build;
import android.widget.*;
import java.io.*;
import java.net.URL;
import java.security.MessageDigest;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

/** Automatic downloads require opt-in. Android confirms each installation. */
final class Updates {
  static final boolean STORE = false;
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
    browse("/releases/latest");
  }

  void browse(String path) {
    try {
      m.startActivity(
          new Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/" + REPO + path)));
    } catch (ActivityNotFoundException e) {
      m.toast("No browser available");
    }
  }

  static JSONObject latest() throws Exception {
    HttpsURLConnection c =
        (HttpsURLConnection)
            new URL("https://api.github.com/repos/" + REPO + "/releases/latest").openConnection();
    c.setUseCaches(false);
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
        return release;
      }
    } finally {
      c.disconnect();
    }
  }

  File verified;
  String tag = "", status = "Check for a new version without leaving Settings.";
  JSONObject asset;
  boolean downloading;
  int progress;
  ProgressBar meter;
  TextView note;

  boolean visible() {
    Preferences p = m.settingsUi;
    return !m.isDestroyed()
        && !m.isFinishing()
        && p.screen == 7
        && p.owner != null
        && m.dialog == p.owner;
  }

  void refresh() {
    if (visible()) m.settingsUi.show(7);
  }

  void controls(Preferences p) {
    note = m.add(p.box, m.label(status, 14, m.sub, false));
    m.pad(note, 10, 12);
    meter = m.add(p.box, new ProgressBar(m, null, android.R.attr.progressBarStyleHorizontal));
    meter.setIndeterminate(checking);
    meter.setProgress(progress);
    meter.setVisibility(checking || downloading ? 0 : 8);
    if (checking || downloading) return;
    if (verified != null) p.item(R.drawable.ic_download, "Install " + tag, 1, this::install);
    else if (asset != null)
      p.item(R.drawable.ic_download, "Download update · " + tag, 1, this::download);
    p.item(R.drawable.ic_sync, "Check now", asset == null ? 1 : 0, () -> check(true));
  }

  static JSONObject findApk(JSONObject release, String tag) throws Exception {
    String expected = "Lilac-Files-" + tag.replaceFirst("^v", "") + ".apk";
    org.json.JSONArray assets = release.getJSONArray("assets");
    for (int i = 0; i < assets.length(); i++) {
      JSONObject a = assets.getJSONObject(i);
      if (expected.equals(a.optString("name"))
          && a.optString("digest").matches("sha256:[0-9a-f]{64}")
          && ("https://github.com/" + REPO + "/releases/download/" + tag + "/" + expected)
              .equals(a.optString("browser_download_url"))) return a;
    }
    return null;
  }

  boolean prompts() {
    return m.prefs.getBoolean("githubCheck", true);
  }

  boolean automatic() {
    return m.prefs.getBoolean("autoUpdate", false);
  }

  final Runnable launch = this::onLaunch;

  void onLaunch() {
    if (!m.paused && !m.isDestroyed() && !m.isFinishing()) check(false);
  }

  void resume() {
    m.ui.removeCallbacks(launch);
    m.ui.postDelayed(launch, 2500);
  }

  private static final int UPDATE_NOTIFY_ID = 9002;
  private static final String UPDATE_CHANNEL = "updates";
  String prompted = "", notified = "";
  long retryAfter;

  private void notifyUpdate(String version, boolean ready) {
    if (m.isDestroyed() || m.isFinishing() || version == null || version.isEmpty()) return;
    String key = version + ":" + ready;
    if (key.equals(notified)) return;
    notified = key;
    try {
      NotificationManager nm = m.getSystemService(NotificationManager.class);
      if (nm == null) return;
      if (Build.VERSION.SDK_INT >= 26) {
        NotificationChannel ch =
            new NotificationChannel(
                UPDATE_CHANNEL, "App updates", NotificationManager.IMPORTANCE_DEFAULT);
        ch.setDescription(
            "Notifies when a new Lilac Files update is available or ready to install.");
        nm.createNotificationChannel(ch);
      }
      Intent open = new Intent(m, Main.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
      int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
      PendingIntent pi = PendingIntent.getActivity(m, UPDATE_NOTIFY_ID, open, flags);
      String title = ready ? "Update ready · " + version : "Update available · " + version;
      String text =
          ready
              ? "Tap to open Lilac Files and install the verified update."
              : "A new version of Lilac Files is available on GitHub.";
      Notification.Builder nb =
          Build.VERSION.SDK_INT >= 26
              ? new Notification.Builder(m, UPDATE_CHANNEL)
              : new Notification.Builder(m);
      nb.setSmallIcon(R.drawable.ic_download)
          .setContentTitle(title)
          .setContentText(text)
          .setAutoCancel(true)
          .setContentIntent(pi);
      nm.notify(UPDATE_NOTIFY_ID, nb.build());
    } catch (Exception ignored) {
    }
  }

  void prompt() {
    if (asset == null || !prompts() || prompted.equals(tag)) return;
    notifyUpdate(tag, verified != null);
    if (m.isDestroyed()
        || m.isFinishing()
        || m.paused
        || m.dialog != null
        || m.busy
        || m.selecting
        || m.page == 6) return;
    prompted = tag;
    LinearLayout b = m.sheet("Lilac Files " + tag);
    m.hint(
        b,
        verified == null
            ? "A new version is available · " + m.size(asset.optLong("size"))
            : "Your update is verified and ready to install.");
    if (verified != null) {
      m.option(b, R.drawable.ic_download, "Install " + tag, this::install);
    } else {
      m.option(b, R.drawable.ic_download, "Download update", () -> download(false));
    }
    m.option(
        b,
        R.drawable.ic_settings,
        "Review in Settings",
        () -> {
          m.settingsUi.open();
          m.settingsUi.show(7);
        });
    m.option(b, R.drawable.ic_close, "Later", () -> {});
  }

  File staged(String version) {
    return new File(m.getCacheDir(), "Lilac-" + version + ".apk");
  }

  void handle(boolean manual) {
    if (asset == null) return;
    if (verified != null && !verified.isFile()) verified = null;
    if (verified == null && (staged(tag).isFile() || automatic())) download(true);
    else if (!manual) prompt();
  }

  void check(boolean manual) {
    if (checking || downloading || m.isDestroyed()) return;
    long now = System.currentTimeMillis();
    if (!manual) {
      if ((!automatic() && !prompts()) || now < retryAfter) return;
      long elapsed = now - m.prefs.getLong("lastCheck", 0);
      if (elapsed >= 0 && elapsed < 21600000L) {
        if (asset == null) {
          try {
            String last = m.prefs.getString("lastRelease", "");
            String installed =
                m.getPackageManager().getPackageInfo(m.getPackageName(), 0).versionName;
            if (!newer(last, installed)) {
              if (last.matches("v?[0-9]+[.][0-9]+[.][0-9]+")) staged(last).delete();
              return;
            }
            JSONObject cached = new JSONObject(m.prefs.getString("releaseAsset", ""));
            asset =
                findApk(new JSONObject().put("assets", new org.json.JSONArray().put(cached)), last);
            if (asset == null) return;
            tag = last;
            status = tag + " available · " + m.size(asset.optLong("size"));
            refresh();
          } catch (Exception ignored) {
            return;
          }
        }
        handle(false);
        return;
      }
    }
    checking = true;
    status = "Checking GitHub…";
    refresh();
    m.images.submit(
        () -> {
          try {
            String installed =
                m.getPackageManager().getPackageInfo(m.getPackageName(), 0).versionName;
            JSONObject release = latest();
            String next = release.getString("tag_name");
            boolean available = newer(next, installed);
            JSONObject apk = available ? findApk(release, next) : null;
            m.ui.post(
                () -> {
                  if (m.isDestroyed()) return;
                  checking = false;
                  if (!tag.equals(next)
                      || apk == null
                      || asset == null
                      || !asset.optString("digest").equals(apk.optString("digest"))) {
                    if (verified != null) verified.delete();
                    verified = null;
                  }
                  tag = next;
                  asset = apk;
                  m.prefs
                      .edit()
                      .putLong("lastCheck", now)
                      .putString("lastRelease", tag)
                      .putString("releaseAsset", apk == null ? "" : apk.toString())
                      .apply();
                  status =
                      !available
                          ? "Up to date · " + installed
                          : apk == null
                              ? "No verifiable APK found for " + tag
                              : tag + " available · " + m.size(apk.optLong("size"));
                  if (!available) staged(next).delete();
                  if (verified != null)
                    status = "Verified · Android will ask you to confirm installation.";
                  refresh();
                  handle(manual);
                });
          } catch (Exception e) {
            m.ui.post(
                () -> {
                  checking = false;
                  retryAfter = System.currentTimeMillis() + 900000L;
                  status = "Couldn’t check GitHub. Try again.";
                  refresh();
                });
          }
        });
  }

  static void verifyUpdate(PackageInfo current, PackageInfo incoming, String tag)
      throws IOException {
    Disk.check(
        incoming != null, "Android couldn’t read the APK. Check again to download a fresh copy.");
    Disk.check(current.packageName.equals(incoming.packageName), "The APK is for a different app.");
    Disk.check(
        tag.replaceFirst("^v", "").equals(incoming.versionName),
        "The downloaded version doesn’t match " + tag + ". Check again.");
    Disk.check(
        incoming.getLongVersionCode() > current.getLongVersionCode()
            && newer(tag, current.versionName),
        "This update isn’t newer than the installed build ("
            + current.versionName
            + "). Check again.");
    verifySigners(
        current.signingInfo == null ? null : current.signingInfo.getApkContentsSigners(),
        incoming.signingInfo == null ? null : incoming.signingInfo.getApkContentsSigners());
  }

  static void verifySigners(Signature[] installed, Signature[] incoming) throws IOException {
    Disk.check(
        installed != null && installed.length > 0 && incoming != null && incoming.length > 0,
        "Android couldn’t verify the signing certificate. Try downloading again.");
    Disk.check(
        installed.length == incoming.length
            && new HashSet<>(Arrays.asList(installed))
                .equals(new HashSet<>(Arrays.asList(incoming))),
        "Signing keys differ. Update from the same source you installed Lilac Files from.");
  }

  void download() {
    download(false);
  }

  void download(boolean background) {
    if (asset == null || checking || downloading) return;
    downloading = true;
    progress = 0;
    status = "Downloading " + tag + "…";
    refresh();
    m.images.submit(
        () -> {
          File tmp = null;
          try {
            long size = asset.getLong("size");
            Disk.check(size > 0 && size <= 128L * 1024 * 1024, "Unexpected download size");
            File cache = staged(tag).getCanonicalFile();
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            if (cache.isFile() && cache.length() == size) {
              tmp = cache;
              try (InputStream in = new FileInputStream(cache)) {
                byte[] bytes = new byte[32768];
                for (int n; (n = in.read(bytes)) != -1; ) digest.update(bytes, 0, n);
              }
            } else {
              tmp = File.createTempFile("update-", ".apk", m.getCacheDir()).getCanonicalFile();
              HttpsURLConnection c =
                  (HttpsURLConnection)
                      new URL(asset.getString("browser_download_url")).openConnection();
              c.setConnectTimeout(10000);
              c.setReadTimeout(20000);
              try {
                Disk.check(
                    c.getResponseCode() == 200 && "https".equals(c.getURL().getProtocol()),
                    "Download unavailable");
                try (InputStream in = c.getInputStream();
                    OutputStream out = new FileOutputStream(tmp)) {
                  byte[] bytes = new byte[32768];
                  long count = 0;
                  int last = -1;
                  for (int n; (n = in.read(bytes)) != -1; ) {
                    count += n;
                    Disk.check(
                        count <= size && !Thread.currentThread().isInterrupted(),
                        "Download interrupted");
                    digest.update(bytes, 0, n);
                    out.write(bytes, 0, n);
                    int percent = (int) (100 * count / size);
                    if (percent != last) {
                      last = percent;
                      m.ui.post(
                          () -> {
                            progress = percent;
                            status =
                                percent == 100
                                    ? "Verifying update…"
                                    : "Downloading " + tag + " · " + percent + "%";
                            if (visible()) {
                              meter.setProgress(progress, true);
                              note.setText(status);
                            }
                          });
                    }
                  }
                  Disk.check(count == size, "Incomplete update");
                }
              } finally {
                c.disconnect();
              }
            }
            String actual =
                String.format(
                    Locale.ROOT, "sha256:%064x", new java.math.BigInteger(1, digest.digest()));
            Disk.check(actual.equals(asset.getString("digest")), "Checksum mismatch");
            PackageManager pm = m.getPackageManager();
            PackageInfo current =
                pm.getPackageInfo(m.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES);
            PackageInfo incoming =
                pm.getPackageArchiveInfo(tmp.getPath(), PackageManager.GET_SIGNING_CERTIFICATES);
            verifyUpdate(current, incoming, tag);
            if (!tmp.equals(cache)) Disk.check(tmp.renameTo(cache), "Cannot save update");
            File ready = cache;
            m.ui.post(
                () -> {
                  downloading = false;
                  verified = ready;
                  status = "Verified · Android will ask you to confirm installation.";
                  refresh();
                  if (!background && visible() && !m.paused) install();
                  else if (background) prompt();
                });
          } catch (Exception e) {
            if (tmp != null) tmp.delete();
            m.ui.post(
                () -> {
                  downloading = false;
                  retryAfter = System.currentTimeMillis() + 900000L;
                  // Never keep offering a failed, possibly superseded asset for six hours.
                  verified = null;
                  asset = null;
                  m.prefs
                      .edit()
                      .remove("lastCheck")
                      .remove("lastRelease")
                      .remove("releaseAsset")
                      .apply();
                  status = "Update unavailable · " + m.error(e);
                  refresh();
                });
          }
        });
  }

  void install() {
    if (verified == null || !verified.isFile()) {
      verified = null;
      status = "Download the update again.";
      refresh();
      return;
    }
    if (!m.getPackageManager().canRequestPackageInstalls()) {
      status = "Allow installs from Lilac Files in Android settings, then return and tap Install.";
      refresh();
      try {
        m.startActivity(
            new Intent(
                android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:" + m.getPackageName())));
      } catch (RuntimeException denied) {
        status = "Installation settings unavailable.";
        refresh();
      }
    } else m.installApk(verified);
  }
}
