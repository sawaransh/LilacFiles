package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.*;

/**
 * Renders media, documents and archives grouped by parent folder.
 * - List view: standard folder rows + inline expandable "Other & app folders" row.
 * - Grid view (Images/Videos): gallery-style album cards + inline expandable stack card.
 * Separates WhatsApp clutter, .thumbnails, .statuses, Sent/Private, Stickers, Backup, and
 * Android/data|obb folders into an inline collapsible section inside the scrollable grid/list
 * so it never collides with the floating bottom navigation bar.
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

  private static final String TOGGLE_KEY = "__clutter_toggle__";

  private static final Set<String> CLUTTER_NAMES =
      new HashSet<>(
          Arrays.asList(
              ".thumbnails",
              "thumbnails",
              ".motodragimage",
              "motodragimage",
              "stickers",
              "whatsapp stickers",
              ".statuses",
              "statuses",
              ".sticker thumbs",
              "sticker thumbs",
              ".shared",
              "whatsapp backup",
              "whatsapp backup excluded",
              "databases",
              "backups",
              "cache",
              ".cache"));

  /** Known hidden media clutter folders probed on background category load when global hidden is off. */
  private static final String[] KNOWN_DOT_CLUTTER = {
    "DCIM/.thumbnails",
    "Pictures/.thumbnails",
    "Movies/.thumbnails",
    "Pictures/.motodragimage",
    "DCIM/.motodragimage",
    "Android/media/com.whatsapp/WhatsApp/Media/.Statuses",
    "Android/media/com.whatsapp/WhatsApp/Media/.Shared",
    "Android/media/com.whatsapp/WhatsApp/Media/.Sticker Thumbs",
    "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Stickers/.Sticker Thumbs",
    "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/.Statuses",
    "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/.Shared",
    "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/.Sticker Thumbs",
    "WhatsApp/Media/.Statuses",
    "WhatsApp/Media/.Shared",
    "WhatsApp/Media/.Sticker Thumbs"
  };

  static void appendKnownDotClutter(
      File root, int category, List<File> data, Map<File, Long> meta) {
    if (root == null || category < 0 || category > 2) return;
    Set<File> existing = new HashSet<>(data);
    for (String rel : KNOWN_DOT_CLUTTER) {
      File dir = new File(root, rel);
      File[] children;
      try {
        if (!dir.isDirectory()) continue;
        children = dir.listFiles();
      } catch (SecurityException e) {
        continue;
      }
      if (children == null) continue;
      for (File f : children) {
        try {
          if (!f.isFile() || Disk.fileKind(f) != category || !existing.add(f)) continue;
          data.add(f);
          meta.putIfAbsent(f, f.lastModified());
        } catch (SecurityException ignored) {
        }
      }
    }
  }

  /**
   * Returns true for hidden/dot folders, Android/data|obb subtrees, and WhatsApp clutter
   * (.statuses, Sent, Private, Stickers, .shared, .sticker thumbs, WhatsApp Backup, etc.).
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
    if (isClutterSegment(name, path.contains("whatsapp"))) return true;
    if (path.contains("/android/data") || path.contains("/android/obb")) return true;
    boolean inWhatsApp = path.contains("whatsapp");
    for (File cur = folder.getParentFile();
        cur != null && (root == null || !cur.equals(root));
        cur = cur.getParentFile()) {
      String pn = cur.getName().toLowerCase(Locale.ROOT);
      if (isClutterSegment(pn, inWhatsApp)) return true;
      if (pn.equals("android") && (path.contains("/android/data") || path.contains("/android/obb")))
        return true;
    }
    return false;
  }

  private static boolean isClutterSegment(String seg, boolean inWhatsApp) {
    if (seg.startsWith(".") || CLUTTER_NAMES.contains(seg)) return true;
    if (seg.contains("whatsapp backup") || seg.contains("sticker")) return true;
    if (inWhatsApp && (seg.equals("sent") || seg.equals("private") || seg.equals("shared")))
      return true;
    return false;
  }

  final Main m;
  final List<Album> mainAlbums;
  final List<Album> clutterAlbums;
  final List<Album> visible = new ArrayList<>();
  final int category;
  final boolean hasToggle;
  final Map<File,Long> folderBytes;

  AlbumRows(Main m, List<Album> albums, int category) {
    this(m, albums, Collections.emptyList(), category);
  }

  AlbumRows(Main m, List<Album> mainAlbums, List<Album> clutterAlbums, int category) {
    this(m,mainAlbums,clutterAlbums,category,Collections.emptyMap());
  }

  AlbumRows(Main m, List<Album> mainAlbums, List<Album> clutterAlbums, int category,
      Map<File,Long> folderBytes) {
    this.folderBytes = folderBytes;
    this.m = m;
    this.mainAlbums = mainAlbums;
    this.clutterAlbums = clutterAlbums;
    this.category = category;
    this.hasToggle = !mainAlbums.isEmpty() && !clutterAlbums.isEmpty();
    syncVisible();
  }

  private void syncVisible() {
    visible.clear();
    if (mainAlbums.isEmpty()) {
      visible.addAll(clutterAlbums);
      return;
    }
    visible.addAll(mainAlbums);
    if (hasToggle) {
      // Null placeholder at mainAlbums.size() represents the inline collapsible toggle item.
      visible.add(null);
      if (m.showClutterAlbums) {
        visible.addAll(clutterAlbums);
      }
    }
  }

  private void toggleClutter() {
    m.showClutterAlbums = !m.showClutterAlbums;
    Map<Object, RectF> before =
        m.listView != null ? GridMotion.capture(m.listView) : Collections.emptyMap();
    syncVisible();
    notifyDataSetChanged();
    if (m.listView != null && !before.isEmpty()) {
      GridMotion.reflow(m.listView, before);
    }
  }

  static Grouped groupSplit(List<File> files, Map<File, Long> meta, int category, int mode) {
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

  static List<Album> group(List<File> files, Map<File, Long> meta, int category, int mode) {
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
    if (category == 3) return n == 1 ? "1 document" : n + " documents";
    if (category == 4) return n == 1 ? "1 archive" : n + " archives";
    return n == 1 ? "1 track" : n + " tracks";
  }

  @Override
  public int getViewTypeCount() {
    return 2;
  }

  @Override
  public int getItemViewType(int position) {
    return visible.get(position) == null ? 1 : 0;
  }

  @Override
  public int getCount() {
    return visible.size();
  }

  @Override
  public Album getItem(int position) {
    return visible.get(position);
  }

  @Override
  public long getItemId(int position) {
    return position;
  }

  @Override
  public View getView(int position, View convertView, ViewGroup parent) {
    Album album = getItem(position);
    boolean galleryAlbum = m.grid && (category == 0 || category == 1);
    if (album == null) {
      if (galleryAlbum) return clutterCard(convertView);
      if (m.grid) return clutterTile(convertView);
      return clutterRow(convertView);
    }
    if (galleryAlbum) return albumCard(album, convertView);
    if (m.grid) return folderTile(album, convertView);
    return folderRow(album, convertView);
  }

  static final int ID_ALBUM_CARD = 0x71000001;
  static final int ID_FOLDER_TILE = 0x71000002;
  static final int ID_FOLDER_ROW = 0x71000003;
  static final int ID_CLUTTER_CARD = 0x71000004;
  static final int ID_CLUTTER_TILE = 0x71000005;
  static final int ID_CLUTTER_ROW = 0x71000006;

  private View clutterCard(View old) {
    boolean open = m.showClutterAlbums;
    int n = clutterAlbums.size();
    LinearLayout card = m.col();
    card.setId(ID_CLUTTER_CARD);
    card.setTag(TOGGLE_KEY);
    card.setBackground(m.shape(open ? m.chip : m.panel, 22));
    card.setClipToOutline(true);
    card.setForeground(
        new RippleDrawable(
            ColorStateList.valueOf(m.dark ? 0x26ffffff : 0x18000000),
            null,
            m.shape(Color.WHITE, 22)));

    FrameLayout frame = m.add(card, new PreviewFrame(m, false));
    frame.setBackgroundColor(open ? m.raised : m.pastels[Math.max(0, Math.min(6, category))]);

    // 2x2 mini mosaic of up to 4 clutter album covers
    LinearLayout grid2x2 = m.col();
    int gap = m.dp(4);
    grid2x2.setPadding(gap, gap, gap, gap);
    for (int r = 0; r < 2; r++) {
      LinearLayout row = m.row();
      for (int c = 0; c < 2; c++) {
        int idx = r * 2 + c;
        FrameLayout cell = new FrameLayout(m);
        cell.setBackground(m.shape(m.raised, 12));
        cell.setClipToOutline(true);
        ImageView iv = new ImageView(m);
        if (idx < clutterAlbums.size() && clutterAlbums.get(idx).cover != null) {
          Album ca = clutterAlbums.get(idx);
          iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
          iv.setImageResource(ic_folder_fill);
          iv.setColorFilter(m.sub);
          m.pad(iv, 12, 12);
          long len = 0;
          try {
            len = ca.cover.length();
          } catch (SecurityException ignored) {
          }
          long fl = len;
          iv.post(
              () -> {
                if (iv.isAttachedToWindow()) m.thumb(iv, ca.cover, ca.kind, ca.latest, fl);
              });
        } else {
          iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
          iv.setImageResource(ic_folder_open);
          iv.setColorFilter(m.sub);
          m.pad(iv, 14, 14);
        }
        cell.addView(iv, new FrameLayout.LayoutParams(MATCH, MATCH));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, MATCH, 1);
        if (c == 0) clp.rightMargin = gap;
        row.addView(cell, clp);
      }
      LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(MATCH, 0, 1);
      if (r == 0) rlp.bottomMargin = gap;
      grid2x2.addView(row, rlp);
    }
    frame.addView(grid2x2, new FrameLayout.LayoutParams(MATCH, MATCH));

    // Floating pill badge in bottom-right corner
    LinearLayout badge = m.row();
    badge.setGravity(Gravity.CENTER_VERTICAL);
    m.pad(badge, 10, 5);
    badge.setBackground(m.shape(m.accent, 999));
    TextView badgeTxt = m.one(open ? "Hide" : "+" + n, 11, m.onAccent, true);
    badge.addView(badgeTxt);
    m.gap(badge, 3);
    ImageView chev = m.icon(ic_keyboard_arrow_down, m.onAccent);
    chev.setRotation(open ? 180f : 0f);
    badge.addView(chev, new LinearLayout.LayoutParams(m.dp(15), m.dp(15)));
    FrameLayout.LayoutParams blp =
        new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM | Gravity.END);
    blp.rightMargin = m.dp(10);
    blp.bottomMargin = m.dp(10);
    frame.addView(badge, blp);

    LinearLayout meta = m.add(card, m.col());
    meta.setPadding(m.dp(12), m.dp(9), m.dp(12), m.dp(10));
    int titleColor = open ? m.onChip : m.fg;
    int subColor = open ? m.onChip : m.sub;
    TextView name = m.add(meta, m.one("Other & app folders", 14, titleColor, true));
    name.setEllipsize(TextUtils.TruncateAt.END);
    TextView count =
        m.add(
            meta,
            m.one(
                (open ? "Tap to hide · " : "Tap to show · ")
                    + n
                    + (n == 1 ? " folder" : " folders"),
                12,
                subColor,
                false));
    if (open) count.setAlpha(0.82f);

    card.setContentDescription(
        (open ? "Hide" : "Show") + " other and app folders, " + n + " folders");
    card.setOnClickListener(v -> toggleClutter());
    Motion.press(card, .97f);
    return card;
  }

  private View clutterTile(View old) {
    boolean open = m.showClutterAlbums;
    int n = clutterAlbums.size();
    LinearLayout card = m.col();
    card.setId(ID_CLUTTER_TILE);
    card.setTag(TOGGLE_KEY);
    card.setGravity(Gravity.CENTER);
    m.pad(card, 10, 14);
    card.setBackground(m.shape(open ? m.chip : m.panel, 22));
    card.setForeground(
        new RippleDrawable(
            ColorStateList.valueOf(m.dark ? 0x26ffffff : 0x18000000),
            null,
            m.shape(Color.WHITE, 22)));
    m.put(card, m.icon(open ? ic_visibility_off : ic_folder_copy, m.accent), 56, 56, 0);
    TextView name = m.add(card, m.one("Other & app folders", 13, open ? m.onChip : m.fg, true));
    name.setGravity(Gravity.CENTER);
    name.setEllipsize(TextUtils.TruncateAt.END);
    m.gap(card, 2);
    TextView count =
        m.add(
            card,
            m.one(
                (open ? "Hide · " : "Show · ") + n + (n == 1 ? " folder" : " folders"),
                12,
                open ? m.onChip : m.sub,
                false));
    count.setGravity(Gravity.CENTER);
    card.setOnClickListener(v -> toggleClutter());
    Motion.press(card, .97f);
    return card;
  }

  private View clutterRow(View old) {
    boolean open = m.showClutterAlbums;
    int n = clutterAlbums.size();
    LinearLayout row = m.row();
    row.setId(ID_CLUTTER_ROW);
    row.setTag(TOGGLE_KEY);
    row.setGravity(Gravity.CENTER_VERTICAL);
    m.pad(row, 12, 10);
    row.setBackground(m.shape(open ? m.chip : m.panel, 16));
    row.setForeground(
        new RippleDrawable(
            ColorStateList.valueOf(m.dark ? 0x26ffffff : 0x18000000),
            null,
            m.shape(Color.WHITE, 16)));

    FrameLayout badge = m.put(row, new FrameLayout(m), 44, 44, 0);
    badge.setBackground(m.shape(open ? m.accent : m.raised, 14));
    ImageView icon = m.icon(ic_folder_copy, open ? m.onAccent : m.accent);
    badge.addView(icon, new FrameLayout.LayoutParams(m.dp(22), m.dp(22), Gravity.CENTER));

    m.gap(row, 11);
    LinearLayout desc = m.put(row, m.col(), 0, WRAP, 1);
    int titleColor = open ? m.onChip : m.fg;
    int subColor = open ? m.onChip : m.sub;
    m.add(desc, m.one("Other & app folders", 15, titleColor, true));
    m.gap(desc, 2);
    TextView detail =
        m.add(
            desc,
            m.one(
                (open ? "Showing " : "Hidden · ")
                    + n
                    + (n == 1 ? " clutter folder" : " clutter folders")
                    + (open ? " · Tap to collapse" : " · Tap to expand"),
                12,
                subColor,
                false));
    if (open) detail.setAlpha(0.82f);

    ImageView chev = m.put(row, m.icon(ic_keyboard_arrow_down, titleColor), 22, 22, 0);
    chev.setRotation(open ? 180f : 0f);

    row.setContentDescription(
        (open ? "Collapse" : "Expand") + " other and app folders, " + n + " folders");
    row.setOnClickListener(v -> toggleClutter());
    Motion.press(row, .985f);
    return row;
  }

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
      FrameLayout frame = m.add(card, new PreviewFrame(m, false));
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
    count.setText(albumSummary(album));
    card.setContentDescription(m.title(album.folder) + ", " + albumSummary(album));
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

  private String albumSummary(Album album) {
    Long bytes = folderBytes.get(album.folder);
    String count = countLabel(album.count);
    return m.listDetails.showSize() && bytes != null ? m.size(bytes) + " · " + count : count;
  }

  private String folderDetail(Album album) {
    String count = albumSummary(album);
    File parent = album.folder.getParentFile();
    if (category < 3 || parent == null || album.folder.equals(m.root) || parent.equals(m.root))
      return count;
    return count + " · " + parent.getName();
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
    count.setText(folderDetail(album));
    card.setContentDescription(m.title(album.folder) + ", " + folderDetail(album));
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
      name = m.add(desc, m.one("", 15, m.fg, true));
      m.gap(desc, 2);
      detail = m.add(desc, m.one("", 12, m.sub, false));
      m.put(row, m.icon(ic_chevron_right, m.sub), 20, 20, 0);
      row.setGravity(Gravity.CENTER_VERTICAL);
    }
    row.setTag(album.folder);
    int style = m.prefs.getInt("style:" + album.folder, 0);
    m.organize.styleImage(icon, style, true);
    name.setText(m.title(album.folder));
    detail.setText(folderDetail(album));
    row.setContentDescription(m.title(album.folder) + ", " + folderDetail(album));
    row.setOnClickListener(v -> m.openAlbum(album.folder));
    Motion.press(row, .985f);
    return row;
  }
}
