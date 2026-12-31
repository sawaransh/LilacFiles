package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.text.Editable;
import android.text.TextWatcher;
import android.view.*;
import android.widget.*;
import java.util.*;

/** A single responsive grid. Optional tool preferences live in Settings. */
final class Toolbox {
  final Main m;
  String filter = "";

  Toolbox(Main m) {
    this.m = m;
  }

  void show() {
    LinearLayout h = m.header = m.add(m.frame, m.row());
    m.pad(h, 16, 6);
    m.put(h, m.one(m.getString(R.string.toolbox), 26, m.fg, true), 0, WRAP, 1);
    m.button(
        h,
        ic_tune,
        "Manage optional tools",
        () -> {
          m.settings();
          m.settingsUi.show(24);
        });
    m.button(h, ic_settings, "Settings", m::settings);

    ScrollView sc = m.put(m.frame, new ScrollView(m), MATCH, 0, 1);
    sc.setVerticalScrollBarEnabled(false);
    sc.setClipToPadding(false);
    sc.setPadding(0, 0, 0, m.dp(96));
    m.dockMotion.watch(sc);

    LinearLayout root = m.body = m.col();
    sc.addView(root);
    m.pad(root, 16, 6);

    // Quick filter input
    LinearLayout searchRow = m.put(root, m.row(), MATCH, 46, 0);
    searchRow.setBackground(m.shape(m.panel, 23));
    m.pad(searchRow, 14, 0);
    m.put(searchRow, m.icon(ic_search, m.sub), 19, 19, 0);
    m.gap(searchRow, 10);
    EditText searchIn = m.put(searchRow, new EditText(m), 0, 46, 1);
    searchIn.setSingleLine(true);
    searchIn.setBackground(null);
    searchIn.setTextSize(15);
    searchIn.setTextColor(m.fg);
    searchIn.setHintTextColor(m.sub);
    searchIn.setHint("Find a tool…");
    if (!filter.isEmpty()) {
      searchIn.setText(filter);
      searchIn.setSelection(filter.length());
    }
    ImageView clearBtn = m.put(searchRow, m.icon(ic_close, m.sub), 32, 32, 0);
    m.pad(clearBtn, 6, 6);
    clearBtn.setVisibility(filter.isEmpty() ? View.GONE : View.VISIBLE);
    m.touch(clearBtn, 0, 16, () -> searchIn.setText(""));

    LinearLayout content = m.add(root, m.col());
    renderContent(content);

    searchIn.addTextChangedListener(
        new TextWatcher() {
          public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

          public void onTextChanged(CharSequence s, int a, int b, int c) {}

          public void afterTextChanged(Editable e) {
            filter = e.toString().trim();
            clearBtn.setVisibility(filter.isEmpty() ? View.GONE : View.VISIBLE);
            renderContent(content);
          }
        });
  }

  private void renderContent(LinearLayout box) {
    box.removeAllViews();
    String q = filter.toLowerCase(Locale.ROOT);
    List<CoreTool> tools = new ArrayList<>();
    for (Modules.Module mod : Modules.ALL) {
      if (Modules.installed(m, mod.id) && matches(q, mod.title, mod.summary, mod.shortDesc))
        tools.add(new CoreTool(mod.icon, mod.title, () -> Modules.launchTool(m, mod.id)));
    }
    if (matches(
        q,
        "Storage analyzer",
        "Storage cleaner clean space disk large files exact duplicates similar photos images folder usage"))
      tools.add(new CoreTool(ic_storage, "Storage analyzer", m.tools::insights));
    if (matches(q, "File tags", "labels categories bookmarks"))
      tools.add(new CoreTool(ic_tag_outline, "File tags", m.organize::library));
    if (matches(q, "Cloud & storage providers", "usb sd card backup restore google drive"))
      tools.add(new CoreTool(ic_cloud, "Cloud & storage providers", m.providers::locations));

    if (ShareService.anyRunning()
        && (q.isEmpty() || matches(q, "network wifi ftp server sharing"))) {
      m.gap(box, 12);
      LinearLayout live = m.add(box, m.row());
      live.setBackground(m.shape(m.chip, 20));
      m.pad(live, 14, 12);
      m.put(live, m.icon(ic_wifi, m.accent), 22, 22, 0);
      m.gap(live, 12);
      LinearLayout txt = m.put(live, m.col(), 0, WRAP, 1);
      m.add(txt, m.one("Sharing server active", 14, m.onChip, true));
      m.touch(live, m.chip, 20, () -> new WifiShare(m).open(m.valid(m.dir) ? m.dir : m.root));
    }

    if (tools.isEmpty()) {
      m.hint(box, "No matching tools");
      return;
    }
    int columns =
        Math.max(
            1,
            Math.min(
                4,
                (int)
                    ((m.side.contentWidth() - 24)
                        / (146 * Math.max(1f, m.getResources().getConfiguration().fontScale)))));
    m.gap(box, 6);
    for (int i = 0; i < tools.size(); i += columns) {
      m.gap(box, 10);
      LinearLayout row = m.add(box, m.row());
      row.setBaselineAligned(false);
      for (int j = 0; j < columns; j++) {
        if (j > 0) m.gap(row, 10);
        if (i + j >= tools.size()) m.put(row, new View(m), 0, 1, 1);
        else toolTile(row, tools.get(i + j));
      }
    }
    if (box.isLaidOut()) Motion.fade(box);
  }

  private void toolTile(LinearLayout row, CoreTool tool) {
    LinearLayout card = m.put(row, m.col(), 0, WRAP, 1);
    m.pad(card, 14, 14);
    ImageView icon = m.put(card, m.icon(tool.icon, m.onChip), 42, 42, 0);
    icon.setBackground(m.shape(m.chip, 15));
    m.pad(icon, 9, 9);
    m.gap(card, 10);
    TextView title = m.add(card, m.label(tool.title, 15, m.fg, true));
    title.setMinLines(2);
    title.setGravity(Gravity.CENTER_VERTICAL);
    card.setContentDescription(tool.title);
    m.touch(card, m.panel, 22, tool.action);
    Motion.press(card, .965f);
  }

  private static boolean matches(String q, String... fields) {
    if (q.isEmpty()) return true;
    for (String f : fields) {
      if (f != null && f.toLowerCase(Locale.ROOT).contains(q)) return true;
    }
    return false;
  }

  private static final class CoreTool {
    final int icon;
    final String title;
    final Runnable action;

    CoreTool(int icon, String title, Runnable action) {
      this.icon = icon;
      this.title = title;
      this.action = action;
    }
  }
}
