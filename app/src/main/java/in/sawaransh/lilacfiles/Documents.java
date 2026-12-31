package in.sawaransh.lilacfiles;

import android.app.Activity;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import java.io.File;
import java.util.*;

/** One set of MIME types and read-only handoff rules for folders, archives and attachments. */
final class Documents {
  static final Map<String, String> office =
      Map.ofEntries(
          Map.entry("doc", "application/msword"),
          Map.entry("dot", "application/msword"),
          Map.entry(
              "docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
          Map.entry("docm", "application/vnd.ms-word.document.macroEnabled.12"),
          Map.entry(
              "dotx", "application/vnd.openxmlformats-officedocument.wordprocessingml.template"),
          Map.entry("dotm", "application/vnd.ms-word.template.macroEnabled.12"),
          Map.entry("xls", "application/vnd.ms-excel"),
          Map.entry("xlt", "application/vnd.ms-excel"),
          Map.entry("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
          Map.entry("xlsm", "application/vnd.ms-excel.sheet.macroEnabled.12"),
          Map.entry(
              "xltx", "application/vnd.openxmlformats-officedocument.spreadsheetml.template"),
          Map.entry("xltm", "application/vnd.ms-excel.template.macroEnabled.12"),
          Map.entry("ppt", "application/vnd.ms-powerpoint"),
          Map.entry("pps", "application/vnd.ms-powerpoint"),
          Map.entry("pot", "application/vnd.ms-powerpoint"),
          Map.entry(
              "pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation"),
          Map.entry("pptm", "application/vnd.ms-powerpoint.presentation.macroEnabled.12"),
          Map.entry(
              "ppsx", "application/vnd.openxmlformats-officedocument.presentationml.slideshow"),
          Map.entry("ppsm", "application/vnd.ms-powerpoint.slideshow.macroEnabled.12"),
          Map.entry(
              "potx", "application/vnd.openxmlformats-officedocument.presentationml.template"),
          Map.entry("potm", "application/vnd.ms-powerpoint.template.macroEnabled.12"),
          Map.entry("odt", "application/vnd.oasis.opendocument.text"),
          Map.entry("ott", "application/vnd.oasis.opendocument.text-template"),
          Map.entry("ods", "application/vnd.oasis.opendocument.spreadsheet"),
          Map.entry("ots", "application/vnd.oasis.opendocument.spreadsheet-template"),
          Map.entry("odp", "application/vnd.oasis.opendocument.presentation"),
          Map.entry("otp", "application/vnd.oasis.opendocument.presentation-template"),
          Map.entry("rtf", "application/rtf"),
          Map.entry("csv", "text/csv"),
          Map.entry("tsv", "text/tab-separated-values"));

  static boolean preview(File f) {
    return OfficeLayout.supports(f);
  }

  static String type(String name, String declared) {
    String known = name == null ? null : office.get(Disk.ext(new File(name)));
    if (known != null) return known;
    return declared == null || declared.isEmpty() ? "application/octet-stream" : declared;
  }

  static Intent view(Uri uri, String mime) {
    Intent i =
        new Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    i.setClipData(ClipData.newRawUri("Document", uri));
    return i;
  }

  static boolean available(Context c, Intent i) {
    try {
      for (ResolveInfo info :
          c.getPackageManager().queryIntentActivities(i, PackageManager.MATCH_DEFAULT_ONLY)) {
        ActivityInfo a = info.activityInfo;
        if (a != null
            && a.exported
            && !c.getPackageName().equals(a.packageName)
            && (a.permission == null
                || c.checkSelfPermission(a.permission) == PackageManager.PERMISSION_GRANTED))
          return true;
      }
    } catch (RuntimeException ignored) {
      /* A provider or app may have disappeared. */
    }
    return false;
  }

  static boolean launch(Activity a, Uri u, String mime, String preferred) {
    if (u == null || !"content".equals(u.getScheme()) || a.isFinishing() || a.isDestroyed())
      return false;
    try {
      Intent i = view(u, mime);
      if (preferred != null && !a.getPackageName().equals(preferred)) {
        Intent direct = new Intent(i).setPackage(preferred);
        if (available(a, direct)) {
          try {
            a.startActivity(direct);
            return true;
          } catch (RuntimeException ignored) {
            /* Recheck other apps below. */
          }
        }
      }
      if (!available(a, i)) return false;
      a.startActivity(
          Intent.createChooser(i, "Open with")
              .putExtra(
                  Intent.EXTRA_EXCLUDE_COMPONENTS,
                  new ComponentName[] {new ComponentName(a, AttachmentPlayer.class)}));
      return true;
    } catch (RuntimeException ignored) {
      return false;
    }
  }

  static void open(Main m, File f, String preferred) {
    try {
      if (launch(m, Reader.view(m, f), Reader.mime(f), preferred)) return;
    } catch (Exception e) {
      m.toast("Couldn’t read this document. Check file access.");
      return;
    }
    Viewers.unavailable(m, f, preview(f), 5);
  }

  static void text(Main m, File f) {
    try {
      m.startActivity(
          DocumentActivity.screen(m).putExtra("path", f.getPath()).putExtra("preview", true));
    } catch (RuntimeException ex) {
      m.toast("Couldn’t launch the document preview");
    }
  }
}
