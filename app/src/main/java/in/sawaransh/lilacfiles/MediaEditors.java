package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.content.*;
import android.content.pm.*;
import android.database.Cursor;
import android.graphics.ColorMatrix;
import android.net.Uri;
import android.provider.MediaStore;
import android.widget.*;
import java.io.*;
import java.util.*;

/** An EDIT handler for every file type is often a text editor. Require a media declaration. */
final class MediaEditors {
  static boolean accepts(IntentFilter filter, String mime) {
    if (filter == null || !filter.hasAction(Intent.ACTION_EDIT)) return false;
    int slash = mime.indexOf('/');
    if (slash <= 0) return false;
    String family = mime.substring(0, slash);
    if (!family.equals("image") && !family.equals("video")) return false;
    for (int i = 0; i < filter.countDataTypes(); i++) {
      String type = filter.getDataType(i);
      // Android can expose "image/*" as just "image" in a resolved filter.
      if (type.equals(mime) || type.equals(family) || type.equals(family + "/*")) return true;
    }
    return false;
  }

  static Intent edit(Uri uri, String mime) {
    return new Intent(Intent.ACTION_EDIT)
        .setDataAndType(uri, mime)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
  }

  // Some editors resolve metadata through MediaStore and reject private provider URIs.
  static Uri source(Context context, File file, String mime) throws IOException {
    Disk.safe(file);
    Disk.check(file.isFile() && file.canRead(), "File unavailable");
    Uri table =
        mime.startsWith("video/")
            ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            : MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
    try (Cursor cursor =
        context
            .getContentResolver()
            .query(
                table,
                new String[] {MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DATA},
                MediaStore.MediaColumns.DATA + " = ?",
                new String[] {file.getAbsolutePath()},
                null)) {
      if (cursor != null
          && cursor.moveToFirst()
          && file.getAbsolutePath().equals(cursor.getString(1)))
        return ContentUris.withAppendedId(table, cursor.getLong(0));
    } catch (RuntimeException unavailable) {
      // A private attachment or an unindexed file can still be opened via Lilac.
    }
    return Reader.grant(context, file);
  }

  // Rotate chroma around the neutral axis, keeping luminance and alpha intact.
  static ColorMatrix hue(float value) {
    ColorMatrix result = new ColorMatrix();
    if (value == 0) return result;
    result.setRGB2YUV();
    ColorMatrix rotation = new ColorMatrix();
    rotation.setRotate(0, value * 180f);
    result.postConcat(rotation);
    rotation.setYUV2RGB();
    result.postConcat(rotation);
    return result;
  }

  static LinearLayout strip(Main m, LinearLayout host) {
    if (host.getChildAt(0) instanceof HorizontalScrollView) {
      LinearLayout row = (LinearLayout) ((HorizontalScrollView) host.getChildAt(0)).getChildAt(0);
      row.removeAllViews();
      return row;
    }
    HorizontalScrollView rail = m.add(host, new HorizontalScrollView(m));
    rail.setHorizontalScrollBarEnabled(false);
    rail.setFillViewport(true);
    LinearLayout row = m.row();
    row.setGravity(android.view.Gravity.CENTER);
    rail.addView(row, new FrameLayout.LayoutParams(WRAP, WRAP));
    return row;
  }

  static void editors(Main m, File file, LinearLayout host, Runnable beforeOpen) {
    LinearLayout row = strip(m, host);
    TextView message = m.one("Finding editors…", 14, m.sub, false);
    m.put(row, message, WRAP, 48, 0);
    message.setGravity(android.view.Gravity.CENTER);
    m.images.submit(() -> {
      try {
        PackageManager pm = m.getPackageManager();
        String mime = Reader.mime(file);
        Intent request = edit(source(m, file, mime), mime);
        request.setClipData(ClipData.newRawUri(file.getName(), request.getData()));
        List<ResolveInfo> apps = new ArrayList<>(pm.queryIntentActivities(request,
            PackageManager.MATCH_DEFAULT_ONLY | PackageManager.GET_RESOLVED_FILTER));
        apps.sort(new ResolveInfo.DisplayNameComparator(pm));
        Set<String> seen = new HashSet<>();
        for (ResolveInfo result : apps) {
          ActivityInfo app = result.activityInfo;
          if (app == null || !app.exported || m.getPackageName().equals(app.packageName)
              || !accepts(result.filter, mime) || seen.contains(app.packageName)) continue;
          ComponentName target = new ComponentName(app.packageName, app.name);
          try {
            android.graphics.drawable.Drawable icon = result.loadIcon(pm);
            String label = result.loadLabel(pm).toString();
            seen.add(app.packageName);
            m.ui.post(() -> {
              if (!row.isAttachedToWindow() || m.isDestroyed()) return;
              row.removeView(message);
              LinearLayout tile = m.col();
              tile.setGravity(android.view.Gravity.CENTER);
              m.put(tile, new ImageView(m), 34, 34, 0).setImageDrawable(icon);
              m.gap(tile, 4);
              TextView caption = m.one(label, 12, m.fg, false);
              caption.setGravity(android.view.Gravity.CENTER);
              caption.setEllipsize(android.text.TextUtils.TruncateAt.END);
              m.add(tile, caption);
              tile.setContentDescription(label);
              m.touch(tile, 0, 16, () -> {
                try {
                  beforeOpen.run();
                  m.startActivity(new Intent(request).setComponent(target));
                } catch (RuntimeException unavailable) {
                  m.toast("Editor unavailable");
                }
              });
              Motion.press(tile, .94f);
              m.put(row, tile, 94, 66, 0);
              Motion.fade(tile);
            });
          } catch (RuntimeException removed) {
            // An app can disappear while its resources are loading.
          }
        }
        if (seen.isEmpty()) m.ui.post(() -> message.setText("No compatible editors installed"));
      } catch (IOException | RuntimeException unavailable) {
        m.ui.post(() -> message.setText("Editors unavailable"));
      }
    });
  }

  static void show(MediaStage stage) {
    if (stage.menu != null || stage.closing) return;
    Main m = stage.m;
    File file = stage.file;
    LinearLayout body =
        stage.actionPanel(stage.movie == null ? "Edit photo" : "Edit video", "Close editors");
    FrameLayout overlay = stage.menu;
    m.hint(body, "Finding editors…");
    m.images.submit(
        () -> {
          try {
            String mime = Reader.mime(file);
            Intent request = edit(source(m, file, mime), mime);
            request.setClipData(ClipData.newRawUri(file.getName(), request.getData()));
            List<ResolveInfo> apps =
                m.getPackageManager()
                    .queryIntentActivities(
                        request,
                        PackageManager.MATCH_DEFAULT_ONLY | PackageManager.GET_RESOLVED_FILTER);
            m.ui.post(
                () -> {
                  if (stage.menu != overlay || m.dialog != stage || stage.closing) return;
                  body.removeAllViews();
                  choices(stage, body, file, request, apps);
                });
          } catch (IOException | RuntimeException failure) {
            m.ui.post(
                () -> {
                  if (stage.menu != overlay || m.dialog != stage) return;
                  stage.hideMenu();
                  stage.notifyUser("Couldn’t open this file for editing");
                });
          }
        });
  }

  private static void choices(
      MediaStage stage, LinearLayout body, File file, Intent request, List<ResolveInfo> apps) {
    Main m = stage.m;
    PackageManager pm = m.getPackageManager();
    Set<String> seen = new HashSet<>();
    for (ResolveInfo result : apps) {
      ActivityInfo app = result.activityInfo;
      if (app == null
          || !app.exported
          || m.getPackageName().equals(app.packageName)
          || !accepts(result.filter, request.getType())
          || !seen.add(app.packageName)) continue;
      ComponentName target = new ComponentName(app.packageName, app.name);
      LinearLayout row = m.put(body, m.row(), MATCH, 60, 0);
      m.pad(row, 14, 0);
      ImageView icon = m.put(row, new ImageView(m), 32, 32, 0);
      icon.setImageDrawable(result.loadIcon(pm));
      m.gap(row, 14);
      m.put(row, m.one(result.loadLabel(pm).toString(), 16, m.fg, true), 0, WRAP, 1);
      m.put(row, m.icon(ic_open_in_new, m.sub), 20, 20, 0);
      m.touch(
          row,
          m.panel,
          18,
          () -> {
            stage.hideMenu();
            try {
              m.startActivity(new Intent(request).setComponent(target));
            } catch (ActivityNotFoundException | SecurityException unavailable) {
              stage.notifyUser("Editor unavailable");
            }
          });
      m.gap(body, 4);
    }
    m.hint(
        body,
        seen.isEmpty()
            ? "No installed editor offers to edit this format. Try sharing a copy to an app that"
                + " supports imports."
            : "Choose an editor to save a copy. For apps that only import files, use Share.");
    m.optionRow(
        body,
        ic_share,
        "Share to another app",
        () -> {
          stage.hideMenu();
          m.external(file, true);
        });
  }
}
