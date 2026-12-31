package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.Dialog;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;
import org.json.JSONObject;

/**
 * Inspects and installs split-APK bundles (.apks, .apkm, .xapk) using Android's PackageInstaller.Session.
 * Zero external dependencies.
 */
final class SplitApkInstaller {
  static boolean isSplitBundle(File f) {
    return Disk.ext(f).matches("apks|apkm|xapk");
  }

  static void show(Main m, File file) {
    LinearLayout box = m.sheet(file.getName());
    Dialog owner = m.dialog;
    TextView summary = m.add(box, m.label("Inspecting APK bundle…", 14, m.sub, false));
    m.pad(summary, 12, 8);

    m.option(box, ic_android, "Install app bundle", () -> install(m, file));
    m.option(box, ic_folder_zip, "Browse bundle archive", () -> m.viewers.archive(file, ""));
    m.option(box, ic_fingerprint, "Checksums", () -> m.tools.hash(file));
    m.option(box, ic_open_in_new, "Open with another app", () -> m.external(file, false));

    m.images.submit(
        () -> {
          try (ZipFile zip = new ZipFile(file)) {
            List<String> apks = new ArrayList<>();
            List<String> obbs = new ArrayList<>();
            long totalApkBytes = 0;
            String metaSummary = "";

            for (String metaName : new String[] {"manifest.json", "info.json"}) {
              ZipEntry me = zip.getEntry(metaName);
              if (me != null && me.getSize() > 0 && me.getSize() < 512 * 1024) {
                String json =
                    new String(zip.getInputStream(me).readAllBytes(), StandardCharsets.UTF_8);
                JSONObject obj = new JSONObject(json);
                String pkg = obj.optString("package_name", obj.optString("pname", ""));
                String ver = obj.optString("version_name", obj.optString("versioncode", ""));
                String appName = obj.optString("name", obj.optString("app_name", ""));
                StringBuilder sb = new StringBuilder();
                if (!appName.isEmpty()) sb.append(appName).append('\n');
                if (!pkg.isEmpty()) sb.append(pkg);
                if (!ver.isEmpty()) sb.append("  ·  v").append(ver);
                metaSummary = sb.toString().trim();
                break;
              }
            }

            Enumeration<? extends ZipEntry> en = zip.entries();
            while (en.hasMoreElements()) {
              ZipEntry e = en.nextElement();
              if (e.isDirectory()) continue;
              String lower = e.getName().toLowerCase(Locale.ROOT);
              if (lower.endsWith(".apk")) {
                apks.add(e.getName());
                if (e.getSize() > 0) totalApkBytes += e.getSize();
              } else if (lower.endsWith(".obb")) {
                obbs.add(e.getName());
              }
            }

            String infoText =
                (metaSummary.isEmpty() ? "" : metaSummary + "\n")
                    + apks.size()
                    + (apks.size() == 1 ? " APK split" : " APK splits")
                    + (totalApkBytes > 0 ? "  ·  " + m.size(totalApkBytes) : "")
                    + (obbs.isEmpty()
                        ? ""
                        : "\nNote: Bundle also contains "
                            + obbs.size()
                            + " OBB expansion file(s); extract manually if required by the app.");
            m.ui.post(
                () -> {
                  if (m.dialog == owner) summary.setText(infoText);
                });
          } catch (Exception e) {
            m.ui.post(
                () -> {
                  if (m.dialog == owner) summary.setText(m.error(e));
                });
          }
        });
  }

  static void install(Main m, File file) {
    try {
      Disk.safe(file);
      Disk.check(m.valid(file) && file.isFile() && file.canRead(), "Bundle unavailable");
      if (!m.getPackageManager().canRequestPackageInstalls()) {
        LinearLayout box = m.sheet("Allow app installations");
        m.hint(
            box,
            "Enable “Install unknown apps” for Lilac Files so Android can install split APK bundles.");
        m.option(
            box,
            ic_settings,
            "Open installation settings",
            () -> {
              try {
                m.startActivity(
                    new Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + m.getPackageName())));
              } catch (Exception ex) {
                m.toast("Settings unavailable");
              }
            });
        return;
      }
    } catch (Exception e) {
      m.toast(m.error(e));
      return;
    }

    m.transfer(
        "Staging APK bundle",
        () -> {
          PackageInstaller installer = m.getPackageManager().getPackageInstaller();
          List<ZipEntry> apkEntries = new ArrayList<>();
          long totalSize = 0;

          try (ZipFile zip = new ZipFile(file)) {
            Enumeration<? extends ZipEntry> en = zip.entries();
            while (en.hasMoreElements()) {
              ZipEntry e = en.nextElement();
              if (!e.isDirectory() && e.getName().toLowerCase(Locale.ROOT).endsWith(".apk")) {
                apkEntries.add(e);
                if (e.getSize() > 0) totalSize += e.getSize();
              }
            }
            Disk.check(!apkEntries.isEmpty(), "No .apk splits found inside bundle");
            Disk.check(totalSize <= 2L * 1024 * 1024 * 1024, "Bundle exceeds 2 GB install limit");

            PackageInstaller.SessionParams params =
                new PackageInstaller.SessionParams(
                    PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            if (totalSize > 0) params.setSize(totalSize);

            int sessionId = installer.createSession(params);
            boolean committed = false;
            try (PackageInstaller.Session session = installer.openSession(sessionId)) {
              int idx = 0;
              byte[] buf = new byte[65536];
              for (ZipEntry entry : apkEntries) {
                String slot = "split_" + (idx++) + ".apk";
                long declared = entry.getSize() > 0 ? entry.getSize() : -1;
                try (InputStream in = zip.getInputStream(entry);
                    OutputStream out = session.openWrite(slot, 0, declared)) {
                  int r;
                  long written = 0;
                  while ((r = in.read(buf)) != -1) {
                    Disk.check(!Thread.currentThread().isInterrupted(), "Installation cancelled");
                    written += r;
                    Disk.check(written <= 1024L * 1024 * 1024, "APK split too large");
                    out.write(buf, 0, r);
                    Disk.checkpoint(r);
                  }
                  session.fsync(out);
                }
              }

              Intent callback = new Intent(m, SplitInstallReceiver.class);
              int flags =
                  PendingIntent.FLAG_UPDATE_CURRENT
                      | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
              PendingIntent pi = PendingIntent.getBroadcast(m, sessionId, callback, flags);
              session.commit(pi.getIntentSender());
              committed = true;
            } finally {
              if (!committed) {
                try {
                  installer.abandonSession(sessionId);
                } catch (Exception ignored) {
                }
              }
            }
          }
          return "Handed " + apkEntries.size() + " APK split(s) to Android installer";
        },
        () -> {});
  }
}
