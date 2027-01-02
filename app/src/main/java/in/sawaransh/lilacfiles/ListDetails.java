package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.content.res.ColorStateList;
import android.text.format.DateUtils;
import android.util.LruCache;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.*;
import java.util.concurrent.*;

/** List and grid preferences, shared between folders and categories. */
final class ListDetails {
  private static final String DEFAULT = "Size,Modified,Tags";
  private static final String[] BASIC = {"Size","Modified","Time","Type","Folder","Tags"};
  private static final String[] MEDIA = {"Dimensions","Duration","Frame rate","Bit rate","Sample rate","Channels"};
  private static final String[] TAGS = {"Title","Artist","Album","Genre","Author","Language",
      "Original date","Camera","Description","Comment"};
  private final Main m;
  private final LinkedHashSet<String> fields = new LinkedHashSet<>();
  private boolean enabled, embedded, readTags, readTracks;
  int version;
  private final LruCache<String,String> cache = new LruCache<>(256);
  private final ThreadPoolExecutor worker = new ThreadPoolExecutor(0,1,10,TimeUnit.SECONDS,
      new ArrayBlockingQueue<>(64),new ThreadPoolExecutor.DiscardOldestPolicy());

  private final ThreadPoolExecutor folders = new ThreadPoolExecutor(0,1,10,TimeUnit.SECONDS,
      new ArrayBlockingQueue<>(128),new ThreadPoolExecutor.DiscardOldestPolicy());

  void invalidateFolders() {
    version++;
    cache.evictAll();
  }

  ListDetails(Main m) {
    this.m = m;
    enabled = m.prefs.getBoolean("listDetailsEnabled",false);
    for (String key : m.prefs.getString("listDetailsOrder",DEFAULT).split(",")) {
      if (Arrays.asList(BASIC).contains(key) || Arrays.asList(MEDIA).contains(key)
          || Arrays.asList(TAGS).contains(key)) fields.add(key);
    }
    configure();
  }

  void close() {
    worker.shutdownNow();
    folders.shutdownNow();
    cache.evictAll();
  }

  void tint() {
    if (m.detailButton == null) return;
    boolean active = enabled;
    String label = m.grid ? "Grid details" : "List details";
    m.detailButton.setContentDescription(label);
    m.detailButton.setTooltipText(label);
    m.detailButton.setSelected(active);
    m.detailButton.setColorFilter(active ? m.accent : m.fg);
    m.detailButton.setStateDescription(enabled ? "On" : "Off");
  }

  private void configure() {
    readTags = !Collections.disjoint(fields,Arrays.asList(TAGS));
    readTracks = fields.contains("Frame rate") || fields.contains("Channels") || fields.contains("Sample rate");
    embedded = enabled && (readTags || !Collections.disjoint(fields,Arrays.asList(MEDIA)));
    version++;
    cache.evictAll();
  }

  private void save() {
    configure();
    m.prefs.edit().putBoolean("listDetailsEnabled",enabled)
        .putString("listDetailsOrder",String.join(",",fields)).apply();
    tint();
    refresh(m.listView);
    refresh(m.navx.second);
  }

  private void refresh(GridView list) {
    if (list == null) return;
    if (list.getAdapter() instanceof AlbumRows) {
      ((AlbumRows) list.getAdapter()).notifyDataSetChanged();
      return;
    }
    for (int i = 0; i < list.getChildCount(); i++) {
      View child = list.getChildAt(i);
      if (child instanceof FileCell) ((FileCell) child).updateMetadata();
    }
  }

  boolean active(FileCell cell) {
    return enabled && m.page != 0;
  }

  boolean showSize() { return enabled && fields.contains("Size"); }

  int tileLines() { return Math.min(2, fields.size()); }

  boolean showTags() { return fields.contains("Tags"); }

  private String format(File f, boolean folder, long time, long length, String tags,
                        FileMetadata data) {
    StringJoiner out = new StringJoiner("  ·  ");
    for (String key : fields) {
      String value = null;
      switch (key) {
        case "Size":
          value = folder && length < 0 ? (length == -1 ? "…" : "Unavailable") : m.size(length);
          break;
        case "Type":
          value = folder ? "Folder"
              : Disk.ext(f).toUpperCase(Locale.ROOT);
          break;
        case "Modified":
          value = DateUtils.formatDateTime(m,time,DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_ABBREV_MONTH);
          break;
        case "Time": value = DateUtils.formatDateTime(m,time,DateUtils.FORMAT_SHOW_TIME); break;
        case "Folder": value = f.getParentFile() == null ? null : m.title(f.getParentFile()); break;
        case "Tags": value = tags; break;
        default:
          if (data != null) {
            if (key.equals("Camera")) value = data.camera.get("Model");
            else value = data.tags.getOrDefault(key,data.technical.get(key));
          }
      }
      if (value != null && !value.isEmpty()) {
        String clean = value.replace('\n',' ').replace('\r',' ');
        out.add(clean.length() > 80 ? clean.substring(0,79) + "…" : clean);
      }
    }
    return out.toString();
  }

  void bind(FileCell cell, boolean folder, long time, long length, String tags) {
    File f = cell.file;
    int kind = folder ? -1 : Disk.fileKind(f);
    boolean dimensions = fields.contains("Dimensions"), tracks = readTracks, metadata = readTags;
    boolean read = embedded && !folder && !cell.secure && (kind == 0 ? dimensions || metadata
        : kind == 1 || kind == 2 || (metadata && (kind == 3 || kind == 4)));
    boolean measure = folder && showSize();
    String key = read || measure ? f.getPath() + ":" + time + ":" + length + ":" + tags
        + (measure ? ":" + m.epoch : "") : null;
    String ready = read ? cache.get(key) : null;
    cell.customLine(ready != null ? ready : format(f,folder,time,measure ? -1 : length,tags,null));
    if (key == null || ready != null) return;
    int revision = version;
    cell.loadDetails = () -> {
      if (!cell.isAttachedToWindow() || version != revision || m.isDestroyed()) return;
      ThreadPoolExecutor queue = measure ? folders : worker;
      queue.purge();
      cell.detailJob = queue.submit(() -> {
        SelectionDetails.Total total = measure
            ? new SelectionDetails(Collections.singletonList(f),null).measure() : null;
        FileMetadata data = read ? FileMetadata.read(f,dimensions,tracks,metadata,false) : null;
        if (Thread.currentThread().isInterrupted()) return;
        m.ui.post(() -> {
          if (m.isDestroyed() || version != revision) return;
          long bytes = total == null ? length : total.skipped > 0 ? -2 : total.bytes;
          String text = format(f,folder,time,bytes,tags,data);
          cache.put(key,text);
          if (cell.isAttachedToWindow() && f.equals(cell.file) && key.equals(cell.detailKey)) {
            cell.customLine(text);
            if (!text.isEmpty()) Motion.fade(cell.detail);
          }
        });
      });
    };
    cell.detailKey = key;
    if (cell.isAttachedToWindow()) cell.postDelayed(cell.loadDetails,140);
  }

  void show() {
    boolean grid = m.grid;
    LinearLayout box = m.sheet(grid ? "Grid details" : "List details");
    FileInformation.hideScrollIndicator(box);
    LinearLayout toggle = m.add(box,m.row());
    m.pad(toggle,16,10);
    m.put(toggle,m.label("Custom details",16,m.fg,true),0,WRAP,1);
    Switch sw = m.put(toggle,new Switch(m),WRAP,WRAP,0);
    sw.setContentDescription("Custom details");
    sw.setChecked(enabled);
    sw.setThumbTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked},{}},
        new int[]{m.accent,m.sub}));
    sw.setTrackTintList(ColorStateList.valueOf(m.chip));
    m.touch(toggle,m.raised,22,sw::toggle);
    m.gap(box,10);
    LinearLayout sample = m.add(box,m.row());
    sample.setGravity(Gravity.CENTER);
    TextView example = preview(sample,grid,false);
    TextView directory = null;
    if (grid) {
      m.gap(sample,8);
      directory = preview(sample,true,true);
    }
    final TextView folderExample = directory;
    m.hint(box,"Tap fields in display order. Applies to lists and grids.");
    LinearLayout choices = m.add(box,m.col());
    Map<String,LinearLayout> buttons = new LinkedHashMap<>();
    group(choices,buttons,"File",BASIC);
    group(choices,buttons,"Media",MEDIA);
    group(choices,buttons,"Embedded tags",TAGS);
    class Editor {
      void draw() {
        choices.setVisibility(enabled ? View.VISIBLE : View.GONE);
        FileMetadata demo = new FileMetadata();
        String[] values = {"1920 × 1080","0:02:48","30 fps","640 kb/s","48 kHz","2 channels"};
        for (int i = 0; i < values.length; i++) demo.technical.put(MEDIA[i],values[i]);
        String[] names = {"Morning light","Mira","Daybreak","Ambient","Ari","English",
            "2025","Pixel","Sunrise","First take"};
        for (int i = 0; i < names.length; i++) demo.tags.put(TAGS[i],names[i]);
        demo.camera.put("Model","Pixel");
        String line = enabled ? format(new File(m.root,"Movies/Morning light.mp4"),false,
            System.currentTimeMillis(),12400000,"#Travel",demo) : grid ? "12.4 MB" : "12.4 MB   ·   Jan 12";
        if (grid) {
          folderExample.setText(enabled ? format(new File(m.root,"Movies/Trips"),true,
              System.currentTimeMillis(),82000000,"",null) : "Folder");
          folderExample.setVisibility(enabled && fields.isEmpty() ? View.GONE : View.VISIBLE);
          example.setLines(enabled ? Math.max(1,tileLines()) : 1);
          folderExample.setLines(enabled ? Math.max(1,tileLines()) : 1);
        }
        example.setText(line);
        example.setVisibility(line.isEmpty() && (!grid || fields.isEmpty()) ? View.GONE : View.VISIBLE);
        List<String> order = new ArrayList<>(fields);
        for (Map.Entry<String,LinearLayout> entry : buttons.entrySet()) {
          String field = entry.getKey();
          LinearLayout button = entry.getValue();
          int at = order.indexOf(field);
          boolean on = at >= 0;
          button.setSelected(on);
          button.setStateDescription(on ? "Position " + (at+1) : "Off");
          TextView number = (TextView) button.getChildAt(0);
          number.setText(on ? String.valueOf(at+1) : "+");
          number.setTextColor(on ? m.onAccent : m.sub);
          number.setBackground(m.shape(on ? m.accent : m.panel,14));
          ((TextView)button.getChildAt(2)).setTextColor(on ? m.onChip : m.fg);
          m.touch(button,on ? m.chip : m.raised,22,() -> {
            if (!fields.remove(field)) fields.add(field);
            save();
            draw();
            Motion.fade(sample);
          });
        }
      }
    }
    Editor editor = new Editor();
    sw.setOnCheckedChangeListener((v,on) -> {
      if (Motion.enabled() && box.getParent() instanceof ViewGroup) {
        android.transition.TransitionManager.beginDelayedTransition(
            (ViewGroup) box.getParent(), new android.transition.ChangeBounds()
                .setDuration(210).setInterpolator(Motion.EASE));
      }
      enabled = on;
      save();
      editor.draw();
      if (on) Motion.enter(choices,0,m.dp(8));
      Motion.fade(sample);
    });
    m.optionRow(choices,ic_refresh,"Reset fields",() -> {
      fields.clear();
      Collections.addAll(fields,DEFAULT.split(","));
      save();
      editor.draw();
      Motion.fade(sample);
    });
    if (m.page == 1 && (m.dock == null || !Dock.contains(m.dock.ids,14)))
      m.option(box,ic_folder_open,"Folder options",m::options);
    if (m.page == 4 && m.side.shortWindow()) m.option(box,ic_refresh,"Refresh",m::refreshFiles);
    editor.draw();
  }


  private TextView preview(LinearLayout host, boolean tile, boolean folder) {
    LinearLayout card = m.put(host,tile ? m.col() : m.row(),0,WRAP,1);
    card.setGravity(Gravity.CENTER);
    card.setBackground(m.shape(m.raised,tile ? 22 : 16));
    m.pad(card, tile ? 8 : 14, 12);
    m.put(card,m.icon(folder ? ic_folder_fill : m.symbols[1],m.accent),tile ? 48 : 36,tile ? 48 : 36,0);
    m.gap(card,tile ? 6 : 12);
    LinearLayout labels = tile ? m.add(card,m.col()) : m.put(card,m.col(),0,WRAP,1);
    TextView title = m.add(labels,m.one(folder ? "Trips" : "Morning light.mp4",tile ? 13 : 16,m.fg,true));
    m.gap(labels,4);
    TextView example = m.add(labels,m.label("",12,m.sub,false));
    example.setMaxLines(tile ? 2 : 3);
    example.setEllipsize(android.text.TextUtils.TruncateAt.END);
    if (tile) {
      title.setGravity(Gravity.CENTER);
      title.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
      example.setGravity(Gravity.CENTER);
    }
    return example;
  }

  private void group(LinearLayout parent, Map<String,LinearLayout> buttons, String title, String[] keys) {
    m.gap(parent,10);
    m.pad(m.add(parent,m.label(title,14,m.accent,true)),8,6);
    LinearLayout row = null;
    for (int i = 0; i < keys.length; i++) {
      if (i % 2 == 0) {
        m.gap(parent,6);
        row = m.add(parent,m.row());
      } else m.gap(row,6);
      LinearLayout button = m.put(row,m.row(),0,WRAP,1);
      button.setMinimumHeight(m.dp(48));
      m.pad(button,10,6);
      m.put(button,m.one("",12,m.fg,true),24,24,0).setGravity(Gravity.CENTER);
      m.gap(button,7);
      m.put(button,m.label(keys[i],14,m.fg,false),0,WRAP,1);
      Motion.press(button,.96f);
      buttons.put(keys[i],button);
    }
  }
}
