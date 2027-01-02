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

/** List-only preferences, shared between folders and categories. */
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
    cache.evictAll();
  }

  void tint() {
    if (m.detailButton == null) return;
    boolean active = enabled && !m.grid;
    m.detailButton.setSelected(active);
    m.detailButton.setColorFilter(active ? m.accent : m.fg);
    m.detailButton.setStateDescription(!enabled ? "Off" : m.grid ? "On in list view" : "On");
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
    for (int i = 0; i < list.getChildCount(); i++) {
      View child = list.getChildAt(i);
      if (child instanceof FileCell && !((FileCell) child).tile) ((FileCell) child).updateMetadata();
    }
  }

  boolean active(FileCell cell) {
    return enabled && !cell.tile && m.page != 0;
  }

  boolean showTags() { return fields.contains("Tags"); }

  private String format(File f, boolean folder, long time, long length, String tags,
                        FileMetadata data) {
    StringJoiner out = new StringJoiner("  ·  ");
    for (String key : fields) {
      String value = null;
      switch (key) {
        case "Size": value = folder ? "Folder" : m.size(length); break;
        case "Type":
          value = folder ? (fields.contains("Size") ? null : "Folder")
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
    String key = read ? f.getPath() + ":" + time + ":" + length + ":" + tags : null;
    String ready = read ? cache.get(key) : null;
    cell.customLine(ready != null ? ready : format(f,folder,time,length,tags,null));
    if (!read || ready != null) return;
    int revision = version;
    cell.loadDetails = () -> {
      if (!cell.isAttachedToWindow() || version != revision || m.isDestroyed()) return;
      cell.detailJob = worker.submit(() -> {
        FileMetadata data = FileMetadata.read(f,dimensions,tracks,metadata,false);
        if (Thread.currentThread().isInterrupted()) return;
        m.ui.post(() -> {
          if (m.isDestroyed() || version != revision) return;
          String text = format(f,false,time,length,tags,data);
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
    LinearLayout box = m.sheet("List details");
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
    sample.setBackground(m.shape(m.raised,22));
    m.pad(sample,14,14);
    m.put(sample,m.icon(ic_article_fill,m.accent),36,36,0);
    m.gap(sample,12);
    LinearLayout labels = m.put(sample,m.col(),0,WRAP,1);
    m.add(labels,m.one("Morning light.mp4",16,m.fg,true));
    TextView example = m.add(labels,m.label("",12,m.sub,false));
    example.setMaxLines(3);
    example.setEllipsize(android.text.TextUtils.TruncateAt.END);
    m.hint(box,"List view only. Tap fields in the order you want them shown.");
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
            System.currentTimeMillis(),12400000,"#Travel",demo) : "12.4 MB   ·   Jan 12";
        example.setText(line);
        example.setVisibility(line.isEmpty() ? View.GONE : View.VISIBLE);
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
            Motion.fade(example);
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
      Motion.fade(example);
    });
    m.optionRow(choices,ic_refresh,"Reset fields",() -> {
      fields.clear();
      Collections.addAll(fields,DEFAULT.split(","));
      save();
      editor.draw();
      Motion.fade(example);
    });
    if (m.page == 1 && (m.dock == null || !Dock.contains(m.dock.ids,14)))
      m.option(box,ic_folder_open,"Folder options",m::options);
    if (m.page == 4 && m.side.shortWindow()) m.option(box,ic_refresh,"Refresh",m::refreshFiles);
    editor.draw();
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
