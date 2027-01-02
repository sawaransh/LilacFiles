package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.Dialog;
import android.transition.*;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.text.*;
import java.util.*;

/** Shared by the browser sheet and the in-place photo/video inspector. */
final class FileInformation {
  static void show(Main m, File file) {
    LinearLayout host = m.sheet("File information");
    bind(m, m.add(host, m.col()), file);
    m.option(host, ic_folder_open, "Show in folder", () -> m.openDir(file.getParentFile()));
  }

  static void hideScrollIndicator(View host) {
    for (ViewParent p = host.getParent(); p != null; p = p.getParent()) {
      if (p instanceof ScrollView) {
        ((ScrollView) p).setVerticalScrollBarEnabled(false);
        return;
      }
    }
  }

  static void bind(Main m, LinearLayout host, File file) {
    hideScrollIndicator(host);
    Dialog owner = m.dialog;
    host.removeAllViews();
    LinearLayout header = m.add(host, m.row());
    m.pad(header, 8, 8);
    ImageView icon = m.put(header, m.icon(ic_info,m.accent), 46,46,0);
    icon.setBackground(m.shape(m.chip, 16));
    m.pad(icon,11,11);
    m.gap(header,12);
    LinearLayout summary = m.put(header,m.col(),0,WRAP,1);
    TextView name = m.add(summary,m.label(file.getName(),16,m.fg,true));
    name.setTextIsSelectable(true);
    m.gap(summary,4);
    String ext = Disk.ext(file).toUpperCase(Locale.ROOT);
    long bytes = file.length(), modified = file.lastModified();
    m.add(summary,m.label((ext.isEmpty() || ext.length() > 12 ? "" : ext + "  ·  ")
        + m.size(bytes),14,m.sub,false));

    LinearLayout content = m.add(host,m.col());
    Map<String,String> basic = new LinkedHashMap<>();
    basic.put("Type",Reader.mime(file));
    basic.put("Size",NumberFormat.getIntegerInstance().format(bytes) + (bytes == 1 ? " byte" : " bytes"));
    if (modified > 0) basic.put("Modified",DateFormat.getDateTimeInstance().format(new Date(modified)));
    basic.put("Path",file.getPath());
    section(m,content,"File",basic);
    m.images.submit(() -> {
      FileMetadata data = FileMetadata.read(file);
      m.ui.post(() -> {
        if (m.isDestroyed() || owner != m.dialog || content.getParent() != host) return;
        if (data.header != null && Modules.installed(m, Modules.SEARCH)) basic.put("Detected format",data.header);
        if (data.tags.isEmpty() && data.camera.isEmpty() && data.technical.isEmpty()
            && !basic.containsKey("Detected format")) return;
        if (Motion.enabled() && host.isShown()) {
          TransitionManager.beginDelayedTransition(host, new AutoTransition().setOrdering(TransitionSet.ORDERING_TOGETHER)
              .setDuration(180).setInterpolator(Motion.EASE));
        }
        content.removeAllViews();
        section(m,content,"Embedded metadata",data.tags);
        section(m,content,"Camera",data.camera);
        section(m,content,"Technical",data.technical);
        section(m,content,"File",basic);
      });
    });
  }

  private static void section(Main m, LinearLayout host, String title, Map<String,String> fields) {
    if (fields.isEmpty()) return;
    m.gap(host,8);
    LinearLayout card = m.add(host,m.col());
    card.setBackground(m.shape(m.raised,22));
    LinearLayout head = m.add(card,m.row());
    m.pad(head,16,0);
    head.setMinimumHeight(m.dp(48));
    m.put(head,m.label(title,15,m.accent,true),0,WRAP,1);
    ImageView arrow = m.put(head,m.icon(ic_keyboard_arrow_down,m.accent),22,22,0);
    LinearLayout rows = m.add(card,m.col());
    rows.setPadding(m.dp(16),0,m.dp(16),m.dp(10));
    boolean stack = m.getResources().getConfiguration().fontScale > 1.25f;
    for (Map.Entry<String,String> field : fields.entrySet()) {
      LinearLayout row = m.add(rows,stack ? m.col() : m.row());
      row.setGravity(Gravity.TOP);
      m.pad(row,0,7);
      TextView key = m.label(field.getKey(),13,m.sub,false);
      if (stack) m.add(row,key);
      else m.put(row,key,0,WRAP,.36f);
      m.gap(row,stack ? 4 : 10);
      TextView value = m.label(field.getValue(),14,m.fg,false);
      value.setTextIsSelectable(true);
      if (stack) m.add(row,value);
      else m.put(row,value,0,WRAP,.64f);
    }
    arrow.setRotation(180);
    head.setStateDescription("Expanded");
    m.touch(head,0,22,() -> {
      boolean show = rows.getVisibility() != View.VISIBLE;
      if (Motion.enabled()) {
        TransitionManager.beginDelayedTransition(host,new ChangeBounds().setDuration(190).setInterpolator(Motion.EASE));
        arrow.animate().rotation(show ? 180 : 0).setDuration(190).setInterpolator(Motion.EASE).start();
      } else arrow.setRotation(show ? 180 : 0);
      rows.setVisibility(show ? View.VISIBLE : View.GONE);
      head.setStateDescription(show ? "Expanded" : "Collapsed");
    });
  }
}
