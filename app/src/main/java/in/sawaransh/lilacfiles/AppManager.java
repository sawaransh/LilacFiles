package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.Dialog;
import android.content.Intent;
import android.content.pm.*;
import android.net.Uri;
import android.os.Environment;
import android.provider.Settings;
import android.widget.*;
import java.io.*;
import java.util.*;

/**
 * Zero-dependency App Manager: explore installed apps, inspect package info & permissions,
 * launch apps, and extract APKs (including split APKs) into Downloads/Lilac APKs.
 */
final class AppManager {
  final Main m;

  AppManager(Main m) {
    this.m = m;
  }

  void open(boolean includeSystem) {
    LinearLayout box = m.sheet(includeSystem ? "All apps" : "Installed apps");
    Dialog owner = m.dialog;
    m.option(
        box,
        ic_tune,
        includeSystem ? "Show user apps only" : "Include system apps",
        () -> open(!includeSystem));
    TextView status = m.add(box, m.label("Loading installed apps…", 14, m.sub, false));

    m.images.submit(
        () -> {
          PackageManager pm = m.getPackageManager();
          List<ApplicationInfo> apps = pm.getInstalledApplications(PackageManager.GET_META_DATA);
          List<ApplicationInfo> filtered = new ArrayList<>();
          for (ApplicationInfo ai : apps) {
            boolean system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
            if (includeSystem || !system) filtered.add(ai);
          }
          Map<String, String> labels = new HashMap<>();
          for (ApplicationInfo ai : filtered) {
            labels.put(ai.packageName, String.valueOf(pm.getApplicationLabel(ai)));
          }
          filtered.sort(
              (a, b) ->
                  labels
                      .getOrDefault(a.packageName, a.packageName)
                      .compareToIgnoreCase(labels.getOrDefault(b.packageName, b.packageName)));

          m.ui.post(
              () -> {
                if (m.dialog != owner) return;
                box.removeView(status);
                m.hint(box, filtered.size() + " application(s)");
                for (ApplicationInfo ai : filtered) {
                  String label = labels.getOrDefault(ai.packageName, ai.packageName);
                  long size = ai.sourceDir == null ? 0 : new File(ai.sourceDir).length();
                  m.option(
                      box,
                      ic_android,
                      label + "  ·  " + m.size(size),
                      () -> details(ai, label));
                }
              });
        });
  }

  private void details(ApplicationInfo ai, String label) {
    LinearLayout box = m.sheet(label);
    PackageManager pm = m.getPackageManager();
    String pkg = ai.packageName;
    try {
      PackageInfo pi = pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS);
      long baseSize = ai.sourceDir == null ? 0 : new File(ai.sourceDir).length();
      int splits = ai.splitSourceDirs == null ? 0 : ai.splitSourceDirs.length;
      m.hint(
          box,
          pkg
              + "\nVersion "
              + (pi.versionName == null ? "?" : pi.versionName)
              + "  ·  Code "
              + pi.getLongVersionCode()
              + "\nBase APK: "
              + m.size(baseSize)
              + (splits > 0 ? "  ·  " + splits + " split APK(s)" : "")
              + "\nMin SDK "
              + ai.minSdkVersion
              + "  ·  Target SDK "
              + ai.targetSdkVersion);

      m.option(box, ic_download, splits > 0 ? "Extract APK & splits" : "Extract APK", () -> extract(ai, label, pi.versionName));

      Intent launch = pm.getLaunchIntentForPackage(pkg);
      if (launch != null) {
        m.option(
            box,
            ic_open_in_new,
            "Open app",
            () -> {
              try {
                m.startActivity(launch);
              } catch (RuntimeException e) {
                m.toast("Unable to launch app");
              }
            });
      }
      m.option(
          box,
          ic_settings,
          "Android app info",
          () -> {
            try {
              m.startActivity(
                  new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                      .setData(Uri.fromParts("package", pkg, null)));
            } catch (RuntimeException e) {
              m.toast("App info unavailable");
            }
          });
      if (pi.requestedPermissions != null && pi.requestedPermissions.length > 0) {
        m.hint(box, pi.requestedPermissions.length + " requested permission(s)");
      }
    } catch (PackageManager.NameNotFoundException e) {
      m.hint(box, "Package no longer installed.");
    }
  }

  private void extract(ApplicationInfo ai, String label, String version) {
    if (ai.sourceDir == null) {
      m.toast("APK path unavailable");
      return;
    }
    String safeLabel = label.replaceAll("[^a-zA-Z0-9._ -]", "_").trim();
    String ver = version == null ? "" : "-" + version.replaceAll("[^a-zA-Z0-9._-]", "_");
    File baseOut =
        new File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "Lilac APKs");
    m.transfer(
        "Extracting APK",
        () -> {
          Disk.check(baseOut.exists() || baseOut.mkdirs(), "Cannot create Downloads/Lilac APKs");
          boolean hasSplits = ai.splitSourceDirs != null && ai.splitSourceDirs.length > 0;
          if (!hasSplits) {
            File dest = Disk.unique(baseOut, safeLabel + ver + ".apk");
            copyFile(new File(ai.sourceDir), dest);
            return "Saved " + dest.getName() + " to Downloads/Lilac APKs";
          }
          File dir = Disk.unique(baseOut, safeLabel + ver);
          Disk.check(dir.mkdirs(), "Cannot create extraction folder");
          copyFile(new File(ai.sourceDir), new File(dir, "base.apk"));
          for (String split : ai.splitSourceDirs) {
            File sf = new File(split);
            copyFile(sf, Disk.unique(dir, sf.getName()));
          }
          return "Saved base + " + ai.splitSourceDirs.length + " split APK(s) to " + dir.getName();
        },
        () -> m.reveal(baseOut));
  }

  private static void copyFile(File src, File dest) throws IOException {
    try (InputStream in = new FileInputStream(src);
        OutputStream out = new FileOutputStream(dest)) {
      byte[] buf = new byte[65536];
      int n;
      while ((n = in.read(buf)) != -1) {
        Disk.checkpoint(n);
        out.write(buf, 0, n);
      }
    }
  }
}
