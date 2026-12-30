package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.*;

/**
 * Renders category media (Images, Videos, Audio) grouped by parent folder.
 * - List view: standard folder rows.
 * - Grid view (Images/Videos): gallery-style album cards with live cover previews.
 * Separates WhatsApp clutter, .thumbnails, .statuses, Sent/Private, and Android/data folders
 * so they can be shown inside a collapsible section at the bottom.
 */
final class AlbumRows extends BaseAdapter {
  static final class Album {
    final File folder;
    final File cover;
    final int count;
    final long latest;
    final int kind;
    final boolean clutter;

    Album(File folder, File cover, int count, long latest, int kind, boolean clutter) {
      this.folder = folder;
      this.cover = cover;
      this.count = count;
      this.latest = latest;
      this.kind = kind;
      this.clutter = clutter;
    }
  }

  static final class Grouped {
    final List<Album> main;
    final List<Album> clutter;

    Grouped(List<Album> main, List<Album> clutter) {
      this.main = main;
      this.clutter = clutter;
    }
  }

  private static final Set<String> CLUTTER_NAMES =
      new HashSet<>(
          Arrays.asList(
              ".thumbnails",
              ".motodragimage",
              "stickers",
              "whatsapp stickers",
              ".statuses",
              "statuses",
              ".sticker thumbs",
              "sticker thumbs",
              ".shared",
              "whatsapp backup",
              "databases",
              "backups",
              "cache",
              ".cache"));

  /**
   * Returns true for hidden/dot folders, Android/data|obb subtrees, and WhatsApp clutter
   * (.statuses, Sent, Private, Stickers, .shared, .sticker thumbs, etc.).
   * Main WhatsApp Images / WhatsApp Video / WhatsApp Audio folders return false.
   */
  static boolean isClutter(File folder) {
    return isClutter(folder, null);
  }

  static boolean isClutter(File folder, File root) {
    if (folder == null) return false;
    String name = folder.getName().toLowerCase(Locale.ROOT);
    String path = folder.getPath().toLowerCase(Locale.ROOT);
    if (root != null) {
      String rp = root.getPath().toLowerCase(Locale.ROOT);
      if (path.startsWith(rp)) path = path.substring(rp.length());
    }
    if (name.startsWith(".") || CLUTTER_NAMES.contains(name)) return true;
    if (path.contains("/android/data") || path.contains("/android/obb")) return true;
    boolean inWhatsApp = path.contains("whatsapp");
    if (inWhatsApp && (name.equals("sent") || name.equals("private"))) return true;
    for (File cur = folder.getParentFile();
        cur != null && (root == null || !cur.equals(root));
        cur = cur.getParentFile()) {
      String pn = cur.getName().toLowerCase(Locale.ROOT);
      if (pn.startsWith(".") || CLUTTER_NAMES.contains(pn)) return true;
      if (pn.equals("android") && (path.contains("/android/data") || path.contains("/android/obb")))
        return true;
      if (inWhatsApp && (pn.equals("sent") || pn.equals("private"))) return true;
    }
    return false;
  }

  final Main m;
  final List<Album> albums;
  final int category;

  AlbumRows(Main m, List<Album> albums, int category) {
    this.m = m;
    this.albums = albums;
    this.category = category;
  }

  static Grouped groupSplit(
      List<File> files, Map<File, Long> meta, int category, int mode) {
    return groupSplit(files, meta, category, mode, null);
  }

  static Grouped groupSplit(
      List<File> files, Map<File, Long> meta, int category, int mode, File root) {
    List<Album> all = group(files, meta, category, mode, root);
    List<Album> main = new ArrayList<>();
    List<Album> clutter = new ArrayList<>();
    for (Album a : all) {
      if (a.clutter) clutter.add(a);
      else main.add(a);
    }
    return new Grouped(main, clutter);
  }

  static List<Album> group(
      List<File> files, Map<File, Long> meta, int category, int mode) {
    return group(files, meta, category, mode, null);
  }

  static List<Album> group(
      List<File> files, Map<File, Long> meta, int category, int mode, File root) {
    Map<File, List<File>> byFolder = new LinkedHashMap<>();
    for (File f : files) {
      File parent = f.getParentFile();
      if (parent == null) continue;
      byFolder.computeIfAbsent(parent, k -> new ArrayList<>()).add(f);
    }
    List<Album> result = new ArrayList<>(byFolder.size());
    for (Map.Entry<File, List<File>> entry : byFolder.entrySet()) {
      File folder = entry.getKey();
      List<File> items = entry.getValue();
      File newest = items.get(0);
      long maxTime = meta.getOrDefault(newest, 0L);
      if (maxTime == 0L) {
        try {
          maxTime = newest.lastModified();
        } catch (SecurityException ignored) {
        }
      }
      for (File f : items) {
        long t = meta.getOrDefault(f, 0L);
        if (t == 0L) {
          try {
            t = f.lastModified();
          } catch (SecurityException ignored) {
          }
        }
        if (t > maxTime) {
          maxTime = t;
          newest = f;
        }
      }
      result.add(new Album(folder, newest, items.size(), maxTime, category, isClutter(folder, root)));
    }
    int sortField = mode % 4;
    boolean reversed = mode >= 4;
    Comparator<Album> cmp;
    if (sortField == 1) cmp = Comparator.comparingLong((Album a) -> a.latest).reversed();
    else if (sortField == 2) cmp = Comparator.comparingInt((Album a) -> a.count).reversed();
    else cmp = Comparator.comparing(a -> a.folder.getName(), String.CASE_INSENSITIVE_ORDER);
    if (reversed) cmp = cmp.reversed();
    result.sort(cmp.thenComparing(a -> a.folder.getName(), String.CASE_INSENSITIVE_ORDER));
    return result;
  }

  private String countLabel(int n) {
    if (category == 0) return n == 1 ? "1 photo" : n + " photos";
    if (category == 1) return n == 1 ? "1 video" : n + " videos";
    return n == 1 ? "1 track" : n + " tracks";
  }

  @Override
  public int getCount() {
    return albums.size();
  }

  @Override
  public Album getItem(int position) {
    return albums.get(position);
  }

  @Override
  public long getItemId(int position) {
    return position;
  }

  @Override
  public View getView(int position, View convertView, ViewGroup parent) {
    Album album = getItem(position);
    boolean galleryAlbum = m.grid && (category == 0 || category == 1);
    if (galleryAlbum) return albumCard(album, convertView);
    if (m.grid) return folderTile(album, convertView);
    return folderRow(album, convertView);
  }

  static final int ID_ALBUM_CARD = 0x71000001;
  static final int ID_FOLDER_TILE = 0x71000002;
  static final int ID_FOLDER_ROW = 0x71000003;

  private View albumCard(Album album, View old) {
    LinearLayout card;
    ImageView preview;
    TextView name, count;
    if (old instanceof LinearLayout && old.getId() == ID_ALBUM_CARD) {
      card = (LinearLayout) old;
      preview = (ImageView) ((FrameLayout) card.getChildAt(0)).getChildAt(0);
      LinearLayout meta = (LinearLayout) card.getChildAt(1);
      name = (TextView) meta.getChildAt(0);
      count = (TextView) meta.getChildAt(1);
    } else {
      card = m.col();
      card.setId(ID_ALBUM_CARD);
      card.setBackground(m.shape(m.panel, 22));
      card.setClipToOutline(true);
      card.setForeground(
          new RippleDrawable(
              ColorStateList.valueOf(m.dark ? 0x26ffffff : 0x18000000),
              null,
              m.shape(Color.WHITE, 22)));
      FrameLayout frame = m.add(card, new PreviewFrame(m, category == 1));
      preview = new ImageView(m);
      preview.setScaleType(ImageView.ScaleType.CENTER_CROP);
      frame.addView(preview, new FrameLayout.LayoutParams(MATCH, MATCH));

      View scrim = new View(m);
      scrim.setBackground(
          new GradientDrawable(
              GradientDrawable.Orientation.TOP_BOTTOM,
              new int[] {Color.TRANSPARENT, m.dark ? 0x55000000 : 0x28000000}));
      frame.addView(scrim, new FrameLayout.LayoutParams(MATCH, m.dp(28), Gravity.BOTTOM));

      LinearLayout meta = m.add(card, m.col());
      meta.setPadding(m.dp(12), m.dp(9), m.dp(12), m.dp(10));
      name = m.add(meta, m.one("", 14, m.fg, true));
      name.setEllipsize(TextUtils.TruncateAt.END);
      count = m.add(meta, m.one("", 12, m.sub, false));
    }

    card.setTag(album.folder); // Key used by GridMotion.capture/reflow
    name.setText(m.title(album.folder));
    count.setText(countLabel(album.count));
    card.setContentDescription(m.title(album.folder) + ", " + countLabel(album.count));
    card.setOnClickListener(v -> m.openAlbum(album.folder));
    Motion.press(card, .97f);

    preview.animate().cancel();
    preview.setTag(null);
    preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
    preview.setBackgroundColor(m.pastels[Math.max(0, Math.min(6, category))]);
    preview.setImageResource(ic_folder_fill);
    preview.setColorFilter(m.tints[Math.max(0, Math.min(6, category))]);
    m.pad(preview, 22, 22);
    if (album.cover != null) {
      long modified = album.latest;
      long length = 0;
      try {
        length = album.cover.length();
      } catch (SecurityException ignored) {
      }
      if (preview.getWidth() > 0) {
        m.thumb(preview, album.cover, album.kind, modified, length);
      } else {
        long finalLen = length;
        preview.post(
            () -> {
              if (preview.isAttachedToWindow()) {
                m.thumb(preview, album.cover, album.kind, modified, finalLen);
              }
            });
      }
    }
    return card;
  }

  private View folderTile(Album album, View old) {
    LinearLayout card;
    ImageView icon;
    TextView name, count;
    if (old instanceof LinearLayout && old.getId() == ID_FOLDER_TILE) {
      card = (LinearLayout) old;
      icon = (ImageView) card.getChildAt(0);
      name = (TextView) card.getChildAt(1);
      count = (TextView) card.getChildAt(3);
    } else {
      card = m.col();
      card.setId(ID_FOLDER_TILE);
      card.setGravity(Gravity.CENTER);
      m.pad(card, 10, 14);
      card.setBackground(m.shape(m.panel, 22));
      card.setForeground(
          new RippleDrawable(
              ColorStateList.valueOf(m.dark ? 0x26ffffff : 0x18000000),
              null,
              m.shape(Color.WHITE, 22)));
      icon = m.put(card, m.icon(ic_folder_fill, m.accent), 56, 56, 0);
      name = m.add(card, m.one("", 13, m.fg, true));
      name.setGravity(Gravity.CENTER);
      name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
      m.gap(card, 2);
      count = m.add(card, m.one("", 12, m.sub, false));
      count.setGravity(Gravity.CENTER);
    }
    card.setTag(album.folder);
    int style = m.prefs.getInt("style:" + album.folder, 0);
    m.organize.styleImage(icon, style, true);
    name.setText(m.title(album.folder));
    count.setText(countLabel(album.count));
    card.setContentDescription(m.title(album.folder) + ", " + countLabel(album.count));
    card.setOnClickListener(v -> m.openAlbum(album.folder));
    Motion.press(card, .97f);
    return card;
  }

  private View folderRow(Album album, View old) {
    LinearLayout row;
    ImageView icon;
    TextView name, detail;
    if (old instanceof LinearLayout && old.getId() == ID_FOLDER_ROW) {
      row = (LinearLayout) old;
      icon = (ImageView) row.getChildAt(0);
      LinearLayout desc = (LinearLayout) row.getChildAt(2);
      name = (TextView) desc.getChildAt(0);
      detail = (TextView) desc.getChildAt(2);
    } else {
      row = m.row();
      row.setId(ID_FOLDER_ROW);
      m.pad(row, 12, 8);
      row.setBackground(m.shape(m.panel, 16));
      row.setForeground(
          new RippleDrawable(
              ColorStateList.valueOf(m.dark ? 0x26ffffff : 0x18000000),
              null,
              m.shape(Color.WHITE, 16)));
      icon = m.put(row, m.icon(ic_folder_fill, m.accent), 44, 44, 0);
      m.gap(row, 11);
      LinearLayout desc = m.put(row, m.col(), 0, WRAP, 1);
      name = m.add(desc, m.one("", 16, m.fg, true));
      name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
      m.gap(desc, 4);
      detail = m.add(desc, m.one("", 12, m.sub, false));
      m.put(row, m.icon(ic_chevron_right, m.sub), 20, 20, 0);
    }
    row.setTag(album.folder);
    int style = m.prefs.getInt("style:" + album.folder, 0);
    m.organize.styleImage(icon, style, false);
    name.setText(m.title(album.folder));
    detail.setText(countLabel(album.count));
    row.setContentDescription(m.title(album.folder) + ", " + countLabel(album.count));
    row.setOnClickListener(v -> m.openAlbum(album.folder));
    return row;
  }
}
