package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.R.drawable.*;

import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import java.io.File;
import java.util.*;

/**
 * Pins selected local files and folders as native Android launcher shortcuts and routes incoming
 * shortcut taps directly to the target folder or file viewer.
 */
final class HomeShortcuts {
  static final String ACTION_OPEN = "in.sawaransh.lilacfiles.action.OPEN_SHORTCUT";
  static final String EXTRA_PATH = "shortcut_path";

  private HomeShortcuts() {}

  static String idFor(File target) {
    return "pin:" + target.getAbsolutePath();
  }

  static void pin(Main m, File target) {
    if (target == null) return;
    pin(m, Collections.singletonList(target));
  }

  static void pin(Main m, List<File> files) {
    if (files == null || files.isEmpty()) return;
    List<File> validTargets = new ArrayList<>();
    for (File f : files) {
      if (f != null && m.valid(f) && f.exists()) validTargets.add(f);
    }
    if (validTargets.isEmpty()) {
      m.toast("Item unavailable");
      return;
    }
    ShortcutManager sm = m.getSystemService(ShortcutManager.class);
    if (sm == null || !sm.isRequestPinShortcutSupported()) {
      m.toast("Home screen shortcuts are not supported by your launcher");
      return;
    }
    int requested = 0;
    for (File f : validTargets) {
      ShortcutInfo info = buildInfo(m, idFor(f), f);
      try {
        if (sm.requestPinShortcut(info, null)) requested++;
      } catch (RuntimeException e) {
        // Launcher rejected or throttled pin request.
      }
    }
    if (m.selecting) m.clearSelection();
    if (requested == 0) {
      m.toast("Couldn’t add shortcut to home screen");
    } else if (validTargets.size() > 1 && requested < validTargets.size()) {
      m.toast("Your launcher pins one shortcut at a time");
    }
  }

  static ShortcutInfo buildInfo(Main m, String shortcutId, File target) {
    boolean isDir = target.isDirectory();
    String label = isDir ? Shortcut.bookmark(m, target).name() : target.getName();
    if (label == null || label.trim().isEmpty()) label = m.title(target);

    Intent launch =
        new Intent(m, Main.class)
            .setAction(ACTION_OPEN)
            .putExtra(EXTRA_PATH, target.getAbsolutePath())
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);

    return new ShortcutInfo.Builder(m, shortcutId)
        .setShortLabel(label)
        .setLongLabel(label)
        .setIcon(buildAdaptiveIcon(m, target, isDir))
        .setIntent(launch)
        .build();
  }

  private static Icon buildAdaptiveIcon(Main m, File target, boolean isDir) {
    int bgColor;
    int fgColor;
    int drawableRes;

    if (isDir) {
      m.organize.ensureMigrated();
      int style = Math.max(0, m.prefs.getInt("style:" + target, 0));
      int colorIdx = (style / Organize.ICONS.length) % Organize.COLORS.length;
      int iconIdx = style % Organize.ICONS.length;
      drawableRes = Organize.ICONS[iconIdx];
      if (colorIdx == 0) {
        bgColor = m.chip;
        fgColor = m.accent;
      } else {
        bgColor = m.pastels[colorIdx - 1];
        fgColor = m.tints[colorIdx - 1];
      }
    } else {
      int k = Math.max(0, Math.min(6, Disk.fileKind(target)));
      bgColor = m.pastels[k];
      fgColor = m.tints[k];
      drawableRes = FileIcons.symbol(target, m.symbols[k]);
    }

    int size = 192;
    Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
    Canvas canvas = new Canvas(bmp);
    canvas.drawColor(bgColor);

    Drawable glyph = m.getDrawable(drawableRes);
    if (glyph != null) {
      Drawable d = glyph.mutate();
      d.setTint(fgColor);
      // Adaptive icon safe zone is central 66/108 (~61%); 84px inside 192px (~44%) stays crisp.
      int inset = (size - 84) / 2;
      d.setBounds(inset, inset, size - inset, size - inset);
      d.draw(canvas);
    }
    return Icon.createWithAdaptiveBitmap(bmp);
  }

  /**
   * Pre-positions Main's initial folder & page during cold start before the first render()
   * so opening a pinned folder shortcut lands straight inside that folder on frame 1.
   */
  static boolean prepareColdLaunch(Main m, Intent intent) {
    if (intent == null || !ACTION_OPEN.equals(intent.getAction())) return false;
    if (!m.all) return true;
    String rawPath = intent.getStringExtra(EXTRA_PATH);
    if (rawPath == null || rawPath.isEmpty()) return true;
    File target = new File(rawPath);
    if (!m.valid(target) || !target.exists()) return true;
    File folder = target.isDirectory() ? target : target.getParentFile();
    if (folder != null && m.valid(folder) && folder.isDirectory()) {
      int existing = m.tabs.indexOf(folder);
      if (existing >= 0) m.tab = existing;
      else m.tabs.set(m.tab, folder);
      m.dir = folder;
      m.saveTabs();
      m.page = 1;
    }
    return true;
  }

  /** Handles pinned shortcut launch intents on both cold start (post-render) and onNewIntent. */
  static boolean handleIntent(Main m, Intent intent, boolean coldStart) {
    if (intent == null || !ACTION_OPEN.equals(intent.getAction())) return false;
    intent.setAction(null);
    if (!m.all) {
      m.accessInfo();
      return true;
    }
    String rawPath = intent.getStringExtra(EXTRA_PATH);
    File target = rawPath == null || rawPath.isEmpty() ? null : new File(rawPath);
    if (target == null || !m.valid(target) || !target.exists()) {
      m.toast("Pinned item is no longer available");
      return true;
    }
    m.close();
    if (m.selecting) m.clearSelection();
    if (target.isDirectory()) {
      if (!coldStart || m.page != 1 || !target.equals(m.dir)) {
        m.openDir(target);
      }
    } else {
      File parent = target.getParentFile();
      if (!coldStart
          && parent != null
          && m.valid(parent)
          && parent.isDirectory()
          && (m.page != 1 || !parent.equals(m.dir))) {
        m.openDir(parent);
      }
      m.open(target);
    }
    return true;
  }

  /** Keeps pinned home screen shortcuts working when the user renames or moves files/folders. */
  static void relocate(Main m, Map<File, File> changes) {
    if (changes == null || changes.isEmpty()) return;
    ShortcutManager sm = m.getSystemService(ShortcutManager.class);
    if (sm == null) return;
    try {
      List<ShortcutInfo> pinned = sm.getPinnedShortcuts();
      if (pinned == null || pinned.isEmpty()) return;
      List<ShortcutInfo> updates = new ArrayList<>();
      for (ShortcutInfo info : pinned) {
        Intent intent = info.getIntent();
        if (intent == null) continue;
        String oldPath = intent.getStringExtra(EXTRA_PATH);
        if (oldPath == null || oldPath.isEmpty()) continue;
        for (File cur = new File(oldPath); cur != null; cur = cur.getParentFile()) {
          if (!changes.containsKey(cur)) continue;
          File dest = changes.get(cur);
          if (dest != null) {
            File relocated =
                new File(dest.getPath() + oldPath.substring(cur.getPath().length()));
            if (relocated.exists() && m.valid(relocated)) {
              updates.add(buildInfo(m, info.getId(), relocated));
            }
          }
          break;
        }
      }
      if (!updates.isEmpty()) sm.updateShortcuts(updates);
    } catch (RuntimeException ignored) {
    }
  }
}
