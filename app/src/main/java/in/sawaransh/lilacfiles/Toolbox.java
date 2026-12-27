package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.*;

/**
 * Primary navigation-bar hub for discovering, launching, auditing, and enabling/disabling
 * Lilac Files' special tools and optional feature modules in one place.
 */
final class Toolbox {
  final Main m;
  int tab = 0; // 0 = All tools, 1 = Manage & audit modules
  String filter = "";
  int savedScrollY;

  Toolbox(Main m) {
    this.m = m;
  }

  void show() {
    boolean grid = m.prefs.getBoolean("toolboxGrid", true);
    LinearLayout h = m.header = m.add(m.frame, m.row());
    m.pad(h, 16, 6);
    m.put(h, m.one(m.getString(R.string.toolbox), 26, m.fg, true), 0, WRAP, 1);
    if (tab == 0) {
      m.button(
          h,
          grid ? ic_view_list : ic_grid_view,
          grid ? "List view" : "Grid view",
          () -> {
            m.prefs.edit().putBoolean("toolboxGrid", !grid).apply();
            m.render();
          });
    }
    m.button(
        h,
        ic_tune,
        tab == 0 ? "Manage optional tools" : "Back to tools",
        () -> {
          tab = tab == 0 ? 1 : 0;
          savedScrollY = 0;
          m.render();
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

    // Segmented mode switcher: Use tools vs. Manage & audit optional modules
    LinearLayout tabs = m.add(root, m.row());
    tabs.setBackground(m.shape(m.panel, 22));
    m.pad(tabs, 4, 4);
    String[] tabNames = {"Tools", "Manage & audit"};
    for (int i = 0; i < tabNames.length; i++) {
      final int idx = i;
      boolean active = tab == idx;
      LinearLayout seg = m.put(tabs, m.row(), 0, 40, 1);
      seg.setGravity(Gravity.CENTER);
      m.put(
          seg,
          m.one(tabNames[i], 14, active ? m.onAccent : m.fg, true),
          WRAP,
          WRAP,
          0);
      m.touch(
          seg,
          active ? m.accent : 0,
          18,
          () -> {
            if (tab != idx) {
              tab = idx;
              savedScrollY = 0;
              m.render();
            }
          });
    }

    m.gap(root, 12);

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
    searchIn.setHint(tab == 0 ? "Find a tool…" : "Filter optional modules…");
    if (!filter.isEmpty()) {
      searchIn.setText(filter);
      searchIn.setSelection(filter.length());
    }
    ImageView clearBtn = m.put(searchRow, m.icon(ic_close, m.sub), 32, 32, 0);
    m.pad(clearBtn, 6, 6);
    clearBtn.setVisibility(filter.isEmpty() ? View.GONE : View.VISIBLE);
    m.touch(clearBtn, 0, 16, () -> searchIn.setText(""));

    LinearLayout content = m.add(root, m.col());
    renderContent(content, sc);

    searchIn.addTextChangedListener(
        new TextWatcher() {
          public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

          public void onTextChanged(CharSequence s, int a, int b, int c) {}

          public void afterTextChanged(Editable e) {
            filter = e.toString().trim();
            clearBtn.setVisibility(filter.isEmpty() ? View.GONE : View.VISIBLE);
            renderContent(content, sc);
          }
        });

    if (savedScrollY > 0) {
      int y = savedScrollY;
      sc.post(() -> sc.scrollTo(0, y));
    }
  }

  private void renderContent(LinearLayout box, ScrollView sc) {
    box.removeAllViews();
    String q = filter.toLowerCase(Locale.ROOT);
    if (tab == 1) {
      renderManageTab(box, sc, q);
      return;
    }
    renderToolsTab(box, sc, q);
  }

  private void renderToolsTab(LinearLayout box, ScrollView sc, String q) {
    // 1. Optional modular tools that are currently enabled
    List<Modules.Module> enabledMods = new ArrayList<>();
    List<Modules.Module> disabledMods = new ArrayList<>();
    for (Modules.Module mod : Modules.ALL) {
      if (!matches(q, mod.title, mod.summary, mod.audit)) continue;
      if (Modules.installed(m, mod.id)) enabledMods.add(mod);
      else disabledMods.add(mod);
    }

    if (ShareService.anyRunning() && (q.isEmpty() || matches(q, "network wifi ftp server sharing"))) {
      m.gap(box, 12);
      LinearLayout live = m.add(box, m.row());
      live.setBackground(m.shape(m.chip, 20));
      m.pad(live, 14, 12);
      m.put(live, m.icon(ic_wifi, m.accent), 22, 22, 0);
      m.gap(live, 12);
      LinearLayout txt = m.put(live, m.col(), 0, WRAP, 1);
      m.add(txt, m.one("Sharing server active", 14, m.onChip, true));
      m.add(txt, m.one("Tap to view QR code or stop server", 12, m.sub, false));
      m.touch(
          live,
          m.chip,
          20,
          () -> new WifiShare(m).open(m.valid(m.dir) ? m.dir : m.root));
    }

    // Core built-in tools
    List<CoreTool> coreTools = buildCoreTools();
    List<CoreTool> matchingCore = new ArrayList<>();
    for (CoreTool ct : coreTools) {
      if (matches(q, ct.title, ct.subtitle, ct.keywords)) matchingCore.add(ct);
    }

    boolean grid = m.prefs.getBoolean("toolboxGrid", true);
    if (!enabledMods.isEmpty()) {
      sectionHeader(box, "Feature tools");
      if (grid) {
        for (int i = 0; i < enabledMods.size(); i += 2) {
          LinearLayout row = m.add(box, m.row());
          Modules.Module first = enabledMods.get(i);
          toolTile(
              row,
              first.icon,
              first.title,
              first.shortDesc,
              () -> Modules.launchTool(m, first.id),
              () -> showModuleAuditSheet(first, sc));
          m.gap(row, 8);
          if (i + 1 < enabledMods.size()) {
            Modules.Module second = enabledMods.get(i + 1);
            toolTile(
                row,
                second.icon,
                second.title,
                second.shortDesc,
                () -> Modules.launchTool(m, second.id),
                () -> showModuleAuditSheet(second, sc));
          } else {
            m.put(row, new View(m), 0, 1, 1);
          }
          if (i + 2 < enabledMods.size()) m.gap(box, 8);
        }
      } else {
        for (int i = 0; i < enabledMods.size(); i++) {
          Modules.Module mod = enabledMods.get(i);
          int pos = enabledMods.size() == 1 ? 3 : i == 0 ? 1 : i == enabledMods.size() - 1 ? 2 : 0;
          toolCard(
              box,
              mod.icon,
              mod.title,
              mod.shortDesc,
              pos,
              () -> Modules.launchTool(m, mod.id),
              () -> showModuleAuditSheet(mod, sc));
          if (i < enabledMods.size() - 1) m.gap(box, 4);
        }
      }
    }

    if (!matchingCore.isEmpty()) {
      sectionHeader(box, "Storage & organization");
      if (grid) {
        for (int i = 0; i < matchingCore.size(); i += 2) {
          LinearLayout row = m.add(box, m.row());
          CoreTool first = matchingCore.get(i);
          toolTile(row, first.icon, first.title, first.subtitle, first.action, null);
          m.gap(row, 8);
          if (i + 1 < matchingCore.size()) {
            CoreTool second = matchingCore.get(i + 1);
            toolTile(row, second.icon, second.title, second.subtitle, second.action, null);
          } else {
            m.put(row, new View(m), 0, 1, 1);
          }
          if (i + 2 < matchingCore.size()) m.gap(box, 8);
        }
      } else {
        for (int i = 0; i < matchingCore.size(); i++) {
          CoreTool ct = matchingCore.get(i);
          int pos = matchingCore.size() == 1 ? 3 : i == 0 ? 1 : i == matchingCore.size() - 1 ? 2 : 0;
          toolCard(box, ct.icon, ct.title, ct.subtitle, pos, ct.action, null);
          if (i < matchingCore.size() - 1) m.gap(box, 4);
        }
      }
    }

    if (!disabledMods.isEmpty()) {
      sectionHeader(box, "Disabled optional tools");
      for (int i = 0; i < disabledMods.size(); i++) {
        Modules.Module mod = disabledMods.get(i);
        int pos = disabledMods.size() == 1 ? 3 : i == 0 ? 1 : i == disabledMods.size() - 1 ? 2 : 0;
        disabledToolRow(box, mod, pos, sc);
        if (i < disabledMods.size() - 1) m.gap(box, 4);
      }
    }

    if (enabledMods.isEmpty() && matchingCore.isEmpty() && disabledMods.isEmpty()) {
      m.gap(box, 24);
      m.hint(box, "No tools match “" + filter + "”.");
    }

    m.gap(box, 16);
    LinearLayout manageLink = m.add(box, m.row());
    manageLink.setGravity(Gravity.CENTER);
    m.put(
        manageLink,
        m.pill(
            ic_tune,
            "Audit & manage optional modules (" + countEnabled() + "/" + Modules.ALL.size() + ")",
            m.panel,
            m.fg,
            () -> {
              tab = 1;
              savedScrollY = 0;
              m.render();
            }),
        WRAP,
        WRAP,
        0);
  }

  private void renderManageTab(LinearLayout box, ScrollView sc, String q) {
    m.gap(box, 12);
    int enabledCount = countEnabled();
    LinearLayout auditCard = m.add(box, m.col());
    auditCard.setBackground(m.shape(m.panel, 22));
    m.pad(auditCard, 16, 14);
    LinearLayout auditHead = m.add(auditCard, m.row());
    auditHead.setGravity(Gravity.CENTER_VERTICAL);
    m.put(auditHead, m.icon(ic_toolbox, m.accent), 22, 22, 0);
    m.gap(auditHead, 10);
    m.put(
        auditHead,
        m.one(enabledCount + " of " + Modules.ALL.size() + " optional tools enabled", 16, m.fg, true),
        0,
        WRAP,
        1);
    m.gap(auditCard, 6);
    m.add(
        auditCard,
        m.label(
            "All optional modules are bundled offline inside Lilac Files (~650 KB total APK) with"
                + " zero external dependencies or background telemetry. Disable any module to hide"
                + " its entries across menus and toolbars.",
            13,
            m.sub,
            false));
    m.gap(auditCard, 12);
    LinearLayout quickActions = m.add(auditCard, m.row());
    if (enabledCount < Modules.ALL.size()) {
      m.put(
          quickActions,
          m.pill(
              ic_check,
              "Enable all",
              m.chip,
              m.onChip,
              () -> {
                for (Modules.Module mod : Modules.ALL) Modules.setInstalled(m, mod.id, true);
                m.side.bind();
                savedScrollY = sc.getScrollY();
                m.render();
              }),
          WRAP,
          WRAP,
          0);
      m.gap(quickActions, 8);
    }
    if (enabledCount > 0) {
      m.put(
          quickActions,
          m.pill(
              ic_block,
              "Disable all",
              m.raised,
              m.fg,
              () -> {
                for (Modules.Module mod : Modules.ALL) Modules.setInstalled(m, mod.id, false);
                m.side.bind();
                savedScrollY = sc.getScrollY();
                m.render();
              }),
          WRAP,
          WRAP,
          0);
    }

    List<Modules.Module> shown = new ArrayList<>();
    for (Modules.Module mod : Modules.ALL) {
      if (matches(q, mod.title, mod.summary, mod.audit)) shown.add(mod);
    }

    if (shown.isEmpty()) {
      m.gap(box, 20);
      m.hint(box, "No modules match “" + filter + "”.");
      return;
    }

    sectionHeader(box, "Optional modules");
    for (int i = 0; i < shown.size(); i++) {
      Modules.Module mod = shown.get(i);
      boolean on = Modules.installed(m, mod.id);
      int pos = shown.size() == 1 ? 3 : i == 0 ? 1 : i == shown.size() - 1 ? 2 : 0;

      LinearLayout card = m.add(box, m.col());
      card.setBackground(groupedBg(pos));
      m.pad(card, 16, 14);

      LinearLayout head = m.add(card, m.row());
      head.setGravity(Gravity.CENTER_VERTICAL);
      ImageView icon = m.put(head, m.icon(mod.icon, on ? m.accent : m.sub), 38, 38, 0);
      icon.setBackground(m.shape(on ? m.chip : m.raised, 12));
      m.pad(icon, 8, 8);
      m.gap(head, 12);

      LinearLayout titleCol = m.put(head, m.col(), 0, WRAP, 1);
      m.add(titleCol, m.one(mod.title, 16, m.fg, true));
      m.add(
          titleCol,
          m.one(
              (on ? "Enabled" : "Disabled") + "  ·  " + mod.footprint,
              12,
              on ? m.accent : m.sub,
              false));

      Switch sw = m.put(head, new Switch(m), WRAP, WRAP, 0);
      sw.setChecked(on);
      int[][] states = {{android.R.attr.state_checked}, {}};
      sw.setTrackTintList(new ColorStateList(states, new int[] {m.accent, m.line}));
      sw.setThumbTintList(new ColorStateList(states, new int[] {m.onAccent, m.sub}));
      sw.setOnCheckedChangeListener(
          (v, enabled) -> {
            Modules.setInstalled(m, mod.id, enabled);
            m.side.bind();
            savedScrollY = sc.getScrollY();
            m.render();
          });

      m.gap(card, 8);
      m.add(card, m.label(mod.summary, 13, m.sub, false));
      m.gap(card, 6);
      m.add(card, m.label("Audit: " + mod.audit, 12, m.sub, false));

      if (on) {
        m.gap(card, 10);
        LinearLayout actions = m.add(card, m.row());
        m.put(
            actions,
            m.pill(
                ic_open_in_new,
                mod.openLabel != null ? mod.openLabel : "Open " + mod.title,
                m.chip,
                m.onChip,
                () -> Modules.launchTool(m, mod.id)),
            WRAP,
            WRAP,
            0);
      }

      if (i < shown.size() - 1) m.gap(box, 4);
    }
  }

  private void toolTile(
      LinearLayout row,
      int iconRes,
      String title,
      String subtitle,
      Runnable openAction,
      Runnable infoAction) {
    LinearLayout card = m.put(row, m.col(), 0, WRAP, 1);
    GradientDrawable bg = m.shape(m.blend(m.bg, m.fg, m.dark ? .105f : .067f), 20);
    card.setBackground(bg);
    card.setForeground(
        new android.graphics.drawable.RippleDrawable(
            ColorStateList.valueOf(m.dark ? 0x26ffffff : 0x16000000), null, bg));
    m.pad(card, 14, 14);
    card.setMinimumHeight(m.dp(116));

    LinearLayout top = m.add(card, m.row());
    top.setGravity(Gravity.CENTER_VERTICAL);
    ImageView icon = m.put(top, m.icon(iconRes, m.accent), 40, 40, 0);
    icon.setBackground(m.shape(m.chip, 13));
    m.pad(icon, 9, 9);
    m.put(top, new View(m), 0, 1, 1);
    if (infoAction != null) {
      ImageView auditBtn = m.put(top, m.icon(ic_info, m.sub), 30, 30, 0);
      m.pad(auditBtn, 5, 5);
      auditBtn.setContentDescription("Audit & manage " + title);
      m.touch(auditBtn, 0, 15, infoAction);
    }

    m.gap(card, 10);
    m.add(card, m.one(title, 15, m.fg, true));
    m.gap(card, 3);
    TextView sub = m.add(card, m.label(subtitle, 12, m.sub, false));
    sub.setMaxLines(2);
    sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
    card.setOnClickListener(v -> openAction.run());
  }

  private void toolCard(
      LinearLayout parent,
      int iconRes,
      String title,
      String subtitle,
      int pos,
      Runnable openAction,
      Runnable infoAction) {
    LinearLayout row = m.add(parent, m.row());
    row.setGravity(Gravity.CENTER_VERTICAL);
    m.pad(row, 14, 12);

    ImageView icon = m.put(row, m.icon(iconRes, m.accent), 42, 42, 0);
    icon.setBackground(m.shape(m.chip, 14));
    m.pad(icon, 10, 10);
    m.gap(row, 12);

    LinearLayout texts = m.put(row, m.col(), 0, WRAP, 1);
    m.add(texts, m.one(title, 16, m.fg, true));
    m.gap(texts, 2);
    m.add(texts, m.one(subtitle, 13, m.sub, false));

    if (infoAction != null) {
      ImageView auditBtn = m.put(row, m.icon(ic_info, m.sub), 36, 36, 0);
      m.pad(auditBtn, 8, 8);
      auditBtn.setContentDescription("Audit & manage " + title);
      m.touch(auditBtn, 0, 18, infoAction);
      m.gap(row, 2);
    }
    m.put(row, m.icon(ic_chevron_right, m.sub), 18, 18, 0);

    GradientDrawable bg = groupedBg(pos);
    row.setBackground(bg);
    row.setForeground(
        new android.graphics.drawable.RippleDrawable(
            ColorStateList.valueOf(m.dark ? 0x26ffffff : 0x16000000), null, bg));
    row.setOnClickListener(v -> openAction.run());
  }

  private void disabledToolRow(
      LinearLayout parent, Modules.Module mod, int pos, ScrollView sc) {
    LinearLayout row = m.add(parent, m.row());
    row.setGravity(Gravity.CENTER_VERTICAL);
    row.setBackground(groupedBg(pos));
    m.pad(row, 14, 11);

    ImageView icon = m.put(row, m.icon(mod.icon, m.sub), 38, 38, 0);
    icon.setBackground(m.shape(m.raised, 12));
    m.pad(icon, 9, 9);
    m.gap(row, 12);

    LinearLayout texts = m.put(row, m.col(), 0, WRAP, 1);
    m.add(texts, m.one(mod.title, 15, m.sub, true));
    m.add(texts, m.one("Disabled · Tap Enable to restore", 12, m.sub, false));

    m.put(
        row,
        m.pill(
            ic_add,
            "Enable",
            m.chip,
            m.onChip,
            () -> {
              Modules.setInstalled(m, mod.id, true);
              m.side.bind();
              savedScrollY = sc.getScrollY();
              m.render();
              m.toast("Enabled " + mod.title);
            }),
        WRAP,
        WRAP,
        0);
  }

  private void showModuleAuditSheet(Modules.Module mod, ScrollView sc) {
    LinearLayout b = m.sheet(mod.title);
    m.hint(b, mod.summary + "\n\nAudit · " + mod.footprint + "\n" + mod.audit);
    m.option(
        b,
        ic_open_in_new,
        mod.openLabel != null ? mod.openLabel : "Open " + mod.title,
        () -> Modules.launchTool(m, mod.id));
    m.option(
        b,
        ic_block,
        "Disable " + mod.title,
        () -> {
          Modules.setInstalled(m, mod.id, false);
          m.side.bind();
          savedScrollY = sc.getScrollY();
          m.render();
          m.toast("Disabled " + mod.title);
        });
  }

  private void sectionHeader(LinearLayout parent, String title) {
    m.gap(parent, 16);
    TextView tv = m.add(parent, m.label(title, 15, m.accent, true));
    m.pad(tv, 8, 4);
    m.gap(parent, 6);
  }

  private GradientDrawable groupedBg(int position) {
    float t = m.dp((position & 1) > 0 ? 24 : 8);
    float b = m.dp((position & 2) > 0 ? 24 : 8);
    GradientDrawable bg = m.shape(m.blend(m.bg, m.fg, m.dark ? .105f : .067f), 0);
    bg.setCornerRadii(new float[] {t, t, t, t, b, b, b, b});
    return bg;
  }

  private int countEnabled() {
    int n = 0;
    for (Modules.Module mod : Modules.ALL) if (Modules.installed(m, mod.id)) n++;
    return n;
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
    final String title, subtitle, keywords;
    final Runnable action;

    CoreTool(int icon, String title, String subtitle, String keywords, Runnable action) {
      this.icon = icon;
      this.title = title;
      this.subtitle = subtitle;
      this.keywords = keywords;
      this.action = action;
    }
  }

  private List<CoreTool> buildCoreTools() {
    return Arrays.asList(
        new CoreTool(
            ic_storage,
            "Storage cleaner",
            "Inspect large files, old downloads, APKs, and empty files",
            "clean space disk large",
            () -> {
              if (!m.all) m.accessInfo();
              else m.tools.insights();
            }),
        new CoreTool(
            ic_difference,
            "Duplicate finder",
            "Find exact byte-for-byte duplicate files across folders",
            "sha256 identical copies deduplicate",
            () -> {
              if (!m.all) m.accessInfo();
              else Folders.choose(
                  m,
                  "Scan folder for duplicates",
                  "Scan folder",
                  folder -> new Duplicates(m, false, folder).open());
            }),
        new CoreTool(
            ic_photo_library,
            "Similar photos",
            "Compare visually similar photos side-by-side",
            "pictures burst camera gallery",
            () -> {
              if (!m.all) m.accessInfo();
              else new Duplicates(m, true, m.root).open();
            }),
        new CoreTool(
            ic_tag_outline,
            "File tags",
            "Organize and browse tagged files and folders",
            "labels categories bookmarks",
            m.organize::library),
        new CoreTool(
            ic_cloud,
            "Cloud & storage providers",
            "Connect external drives, SAF providers, and Google Drive backups",
            "usb sd card backup restore zip",
            m.providers::locations));
  }
}
