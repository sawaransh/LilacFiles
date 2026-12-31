package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.content.Intent;
import android.content.pm.*;
import android.content.res.ColorStateList;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.Environment;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.text.DateFormat;
import java.util.*;

/**
 * Full-screen App Manager workspace with instant search, User/System filter tabs,
 * Name/Size sorting, grouped Material/Lilac list rows, and in-page detail view.
 */
final class AppManager extends BaseAdapter {
  static final class AppEntry {
    final ApplicationInfo info;
    final String label;
    final String pkg;
    final long size;
    final boolean system;
    final int splits;

    AppEntry(ApplicationInfo info, String label, long size, boolean system, int splits) {
      this.info = info;
      this.label = label;
      this.pkg = info.packageName;
      this.size = size;
      this.system = system;
      this.splits = splits;
    }
  }

  final Main m;
  final List<AppEntry> allApps = new ArrayList<>();
  final List<AppEntry> visible = new ArrayList<>();
  final Map<String, Drawable> icons = new HashMap<>();
  WorkspaceScreen screen;
  FastScroll.List listView;
  LinearLayout listPage, detailPage, emptyState;
  TextView countLabel;
  ImageView sortBtn;
  String query = "";
  int filterMode = 0; // 0 = User, 1 = System, 2 = All
  boolean sortBySize = false;
  boolean loaded = false;
  boolean lastEmpty;
  int resultsVersion;
  AppEntry activeDetail;
  int savedPos, savedTop;

  AppManager(Main m) {
    this.m = m;
  }

  void open(boolean includeSystem) {
    filterMode = includeSystem ? 2 : 0;
    activeDetail = null;
    screen = new WorkspaceScreen(m, "App Manager", this::handleBack);
    sortBtn =
        screen.addHeaderAction(
            ic_sort,
            "Sort apps",
            () -> {
              if (activeDetail != null) return;
              sortBySize = !sortBySize;
              sortBtn.setColorFilter(sortBySize ? m.accent : m.fg);
              m.toast(sortBySize ? "Sorted by largest APK" : "Sorted by name");
              sortRows();
            });
    sortBtn.setColorFilter(sortBySize ? m.accent : m.fg);
    sortBtn.setTooltipText("Toggle sort by name or size");
    buildListPage();
    if (!loaded) loadApps();
    else applyFilter();
  }

  private void handleBack() {
    if (activeDetail != null) {
      activeDetail = null;
      screen.setTitle("App Manager");
      screen.actions.setVisibility(View.VISIBLE);
      showPage(listPage, detailPage, -1);
      if (listView != null) listView.setSelectionFromTop(savedPos, savedTop);
      return;
    }
    screen.close();
  }

  private void buildListPage() {
    screen.content.removeAllViews();
    FrameLayout pages = m.put(screen.content, new FrameLayout(m), MATCH, 0, 1);
    pages.addView(listPage = m.col(), MATCH, MATCH);
    pages.addView(detailPage = m.col(), MATCH, MATCH);
    detailPage.setVisibility(View.GONE);

    LinearLayout controls = m.add(listPage, m.col());
    controls.setPadding(m.dp(16), m.dp(6), m.dp(16), m.dp(2));
    screen.searchBar(
        controls,
        "Search installed apps…",
        q -> {
          query = q.trim().toLowerCase(Locale.ROOT);
          applyFilter(0, false);
        });
    m.gap(controls, 10);
    m.add(controls, new WorkspaceTabs(m, new String[] {"Installed", "System", "All apps"},
        filterMode, idx -> {
          int direction = Integer.compare(idx, filterMode);
          filterMode = idx;
          applyFilter(direction, true);
        }));
    m.gap(controls, 10);
    countLabel = m.add(controls, m.one("Loading applications…", 13, m.sub, true));
    m.pad(countLabel, 6, 4);
    m.gap(controls, 4);

    emptyState = m.put(listPage, m.col(), MATCH, 0, 1);
    emptyState.setGravity(Gravity.CENTER);
    m.pad(emptyState, 24, 24);
    ImageView emptyIcon = m.put(emptyState, m.icon(ic_search, m.accent), 56, 56, 0);
    emptyIcon.setBackground(m.shape(m.chip, 22));
    m.pad(emptyIcon, 14, 14);
    m.gap(emptyState, 14);
    m.add(emptyState, m.label("No matching apps", 17, m.fg, true)).setGravity(Gravity.CENTER);
    m.gap(emptyState, 4);
    m.add(emptyState, m.label("Try a different name, package, or tab.", 14, m.sub, false))
        .setGravity(Gravity.CENTER);
    emptyState.setVisibility(View.GONE);

    listView = m.put(listPage, new FastScroll.List(m), MATCH, 0, 1);
    listView.setDivider(new ColorDrawable(0));
    listView.setDividerHeight(m.dp(4));
    listView.setSelector(new ColorDrawable(0));
    listView.setPadding(m.dp(16), m.dp(2), m.dp(16), m.dp(20));
    listView.setClipToPadding(false);
    listView.setAdapter(this);
  }

  private void showPage(View incoming, View outgoing, int direction) {
    outgoing.animate().cancel();
    incoming.bringToFront();
    incoming.setVisibility(View.VISIBLE);
    incoming.setClickable(true);
    screen.reveal(incoming, direction);
    screen.reveal(screen.titleView, direction);
    if (!Motion.enabled()) outgoing.setVisibility(View.GONE);
    else {
      int sign = screen.root.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? -1 : 1;
      outgoing.animate().alpha(0f).translationX(-direction * sign * m.dp(16))
          .setDuration(135).setInterpolator(Motion.EASE)
          .withEndAction(() -> outgoing.setVisibility(View.GONE)).start();
    }
  }

  private void loadApps() {
    m.images.submit(
        () -> {
          PackageManager pm = m.getPackageManager();
          List<ApplicationInfo> raw = pm.getInstalledApplications(0);
          List<AppEntry> built = new ArrayList<>(raw.size());
          for (ApplicationInfo ai : raw) {
            boolean sys = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
            String label = String.valueOf(pm.getApplicationLabel(ai));
            long sz = ai.sourceDir == null ? 0 : new File(ai.sourceDir).length();
            if (ai.splitSourceDirs != null) {
              for (String sp : ai.splitSourceDirs) sz += new File(sp).length();
            }
            int splits = ai.splitSourceDirs == null ? 0 : ai.splitSourceDirs.length;
            built.add(new AppEntry(ai, label, sz, sys, splits));
          }
          m.ui.post(
              () -> {
                if (screen == null || m.dialog != screen.dialog) return;
                allApps.clear();
                allApps.addAll(built);
                loaded = true;
                applyFilter();
              });
        });
  }

  private void sortRows() {
    if (!Motion.enabled() || listView.getChildCount() == 0) {
      applyFilter();
      return;
    }
    Map<String, Float> positions = new HashMap<>();
    for (int i = 0; i < listView.getChildCount(); i++) {
      View row = listView.getChildAt(i);
      positions.put(((RowHolder) row.getTag()).pkg, row.getY());
    }
    applyFilter(0, false);
    screen.reveal(countLabel, 0);
    int version = resultsVersion;
    listView.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
      public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
        v.removeOnLayoutChangeListener(this);
        if (version != resultsVersion || activeDetail != null || !Motion.enabled()) return;
        for (int i = 0; i < listView.getChildCount(); i++) {
          View row = listView.getChildAt(i);
          Float old = positions.get(((RowHolder) row.getTag()).pkg);
          row.setTranslationY(old == null ? m.dp(12) : old - row.getTop());
          row.setAlpha(old == null ? .35f : 1f);
          row.animate().translationY(0).alpha(1).setDuration(235).setInterpolator(Motion.EASE).start();
        }
      }
    });
  }

  private void applyFilter() {
    applyFilter(0, true);
  }

  private void applyFilter(int direction, boolean animateResults) {
    if (!loaded) return;
    resultsVersion++;
    visible.clear();
    for (AppEntry e : allApps) {
      if (filterMode == 0 && e.system) continue;
      if (filterMode == 1 && !e.system) continue;
      if (!query.isEmpty()
          && !e.label.toLowerCase(Locale.ROOT).contains(query)
          && !e.pkg.toLowerCase(Locale.ROOT).contains(query)) continue;
      visible.add(e);
    }
    if (sortBySize) {
      visible.sort(
          Comparator.<AppEntry>comparingLong(a -> a.size)
              .reversed()
              .thenComparing(a -> a.label, String.CASE_INSENSITIVE_ORDER));
    } else {
      visible.sort(Comparator.comparing(a -> a.label, String.CASE_INSENSITIVE_ORDER));
    }
    countLabel.setText(
        Locales.formatNumber(m, visible.size())
            + (visible.size() == 1 ? " app" : " apps")
            + (sortBySize ? "  ·  Largest first" : "  ·  A–Z"));
    boolean empty = visible.isEmpty();
    emptyState.setVisibility(empty ? View.VISIBLE : View.GONE);
    listView.setVisibility(empty ? View.GONE : View.VISIBLE);
    notifyDataSetChanged();
    listView.setSelection(0);
    // Don't flash the whole list on every keystroke.
    if (animateResults || lastEmpty != empty) {
      screen.reveal(empty ? emptyState : listView, direction);
      screen.reveal(countLabel, 0);
    }
    lastEmpty = empty;
  }

  @Override
  public int getCount() {
    return visible.size();
  }

  @Override
  public AppEntry getItem(int position) {
    return visible.get(position);
  }

  @Override
  public long getItemId(int position) {
    return position;
  }

  private Drawable groupedCardBg(int position, int count) {
    float top = m.dp(position == 0 ? 24 : 8);
    float bottom = m.dp(position == count - 1 ? 24 : 8);
    GradientDrawable bg = m.shape(m.blend(m.bg, m.fg, m.dark ? .105f : .067f), 0);
    bg.setCornerRadii(new float[] {top, top, top, top, bottom, bottom, bottom, bottom});
    int ripple = m.amoled() ? 0x24ffffff : 0x307e79bd;
    return new RippleDrawable(ColorStateList.valueOf(ripple), bg, null);
  }

  @Override
  public View getView(int position, View convertView, ViewGroup parent) {
    RowHolder h;
    LinearLayout row;
    if (convertView instanceof LinearLayout && convertView.getTag() instanceof RowHolder) {
      row = (LinearLayout) convertView;
      h = (RowHolder) row.getTag();
    } else {
      row = m.row();
      row.setMinimumHeight(m.dp(66));
      m.pad(row, 15, 10);
      ImageView icon = m.put(row, new ImageView(m), 40, 40, 0);
      icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
      m.gap(row, 14);
      LinearLayout text = m.put(row, m.col(), 0, WRAP, 1);
      TextView title = m.add(text, m.one("", 15, m.fg, true));
      m.gap(text, 3);
      TextView sub = m.add(text, m.one("", 12, m.sub, false));
      m.gap(row, 10);
      ImageView chev = m.put(row, m.icon(ic_chevron_right, m.sub), 18, 18, 0);
      Motion.press(row, .98f);
      h = new RowHolder(icon, title, sub, chev);
      row.setTag(h);
      row.setLayoutParams(new AbsListView.LayoutParams(MATCH, WRAP));
    }

    AppEntry entry = getItem(position);
    row.animate().cancel();
    row.setTranslationY(0);
    row.setAlpha(1f);
    h.icon.animate().cancel();
    h.icon.setAlpha(1f);
    h.pkg = entry.pkg;
    h.title.setText(entry.label);
    h.sub.setText(
        entry.pkg
            + "  ·  "
            + m.size(entry.size)
            + (entry.splits > 0 ? "  ·  " + (entry.splits + 1) + " APKs" : ""));

    Drawable cached = icons.get(entry.pkg);
    if (cached != null) {
      h.icon.clearColorFilter();
      h.icon.setPadding(0, 0, 0, 0);
      h.icon.setImageDrawable(cached);
    } else {
      h.icon.setImageResource(ic_android);
      h.icon.setColorFilter(m.accent);
      m.pad(h.icon, 6, 6);
      final RowHolder target = h;
      m.thumbs.execute(
          () -> {
            try {
              Drawable d = m.getPackageManager().getApplicationIcon(entry.info);
              m.ui.post(
                  () -> {
                    icons.put(entry.pkg, d);
                    if (entry.pkg.equals(target.pkg)) {
                      target.icon.clearColorFilter();
                      target.icon.setPadding(0, 0, 0, 0);
                      target.icon.setImageDrawable(d);
                      Motion.fade(target.icon);
                    }
                  });
            } catch (Exception ignored) {
            }
          });
    }

    row.setBackground(groupedCardBg(position, visible.size()));
    row.setOnClickListener(
        v -> {
          if (listView != null) {
            savedPos = listView.getFirstVisiblePosition();
            savedTop = listView.getChildCount() > 0 ? listView.getChildAt(0).getTop() : 0;
          }
          showDetail(entry);
        });
    return row;
  }

  private void sectionHeader(LinearLayout parent, String title) {
    m.gap(parent, 16);
    TextView tv = m.add(parent, m.label(title, 16, m.accent, true));
    m.pad(tv, 10, 4);
    m.gap(parent, 6);
  }

  private void detailRow(LinearLayout card, String key, String value, boolean first, boolean last) {
    LinearLayout row = m.add(card, m.row());
    row.setMinimumHeight(m.dp(46));
    m.pad(row, 16, 10);
    m.put(row, m.one(key, 14, m.sub, false), 0, WRAP, 1);
    m.gap(row, 12);
    TextView val = m.put(row, m.one(value, 14, m.fg, true), WRAP, WRAP, 0);
    val.setGravity(Gravity.END);
    float top = m.dp(first ? 24 : 8);
    float bottom = m.dp(last ? 24 : 8);
    GradientDrawable bg = m.shape(m.blend(m.bg, m.fg, m.dark ? .105f : .067f), 0);
    bg.setCornerRadii(new float[] {top, top, top, top, bottom, bottom, bottom, bottom});
    row.setBackground(bg);
    if (!last) m.gap(card, 4);
  }

  private void showDetail(AppEntry entry) {
    activeDetail = entry;
    screen.setTitle(entry.label);
    screen.actions.setVisibility(View.GONE);
    m.hideKeyboard();
    detailPage.removeAllViews();

    ScrollView sc = m.put(detailPage, new ScrollView(m), MATCH, 0, 1);
    sc.setVerticalScrollBarEnabled(false);
    LinearLayout body = m.col();
    body.setPadding(m.dp(16), m.dp(8), m.dp(16), m.dp(24));
    sc.addView(body);

    // Hero card
    LinearLayout hero = m.add(body, m.col());
    hero.setBackground(m.shape(m.blend(m.bg, m.fg, m.dark ? .105f : .067f), 24));
    m.pad(hero, 18, 18);

    LinearLayout top = m.add(hero, m.row());
    ImageView icon = m.put(top, new ImageView(m), 52, 52, 0);
    icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
    Drawable d = icons.get(entry.pkg);
    if (d != null) icon.setImageDrawable(d);
    else {
      icon.setImageResource(ic_android);
      icon.setColorFilter(m.accent);
      m.pad(icon, 8, 8);
    }
    m.gap(top, 14);
    LinearLayout titles = m.put(top, m.col(), 0, WRAP, 1);
    m.add(titles, m.label(entry.label, 18, m.fg, true));
    m.gap(titles, 3);
    TextView pkgView = m.add(titles, m.label(entry.pkg, 13, m.sub, false));
    pkgView.setTextIsSelectable(true);

    PackageManager pm = m.getPackageManager();
    PackageInfo pi = null;
    try {
      pi = pm.getPackageInfo(entry.pkg, PackageManager.GET_PERMISSIONS);
    } catch (PackageManager.NameNotFoundException ignored) {
    }
    final String verName = pi != null && pi.versionName != null ? pi.versionName : "1.0";

    m.gap(hero, 16);
    m.add(
        hero,
        m.pill(
            ic_download,
            entry.splits > 0 ? "Extract APK bundle" : "Extract APK",
            m.accent,
            m.onAccent,
            () -> extract(entry.info, entry.label, verName)));

    Intent launch = pm.getLaunchIntentForPackage(entry.pkg);
    m.gap(hero, 8);
    LinearLayout secActions = m.add(hero, m.row());
    if (launch != null) {
      m.put(
          secActions,
          m.pill(
              ic_open_in_new,
              "Open app",
              m.chip,
              m.onChip,
              () -> {
                try {
                  m.startActivity(launch);
                } catch (RuntimeException ex) {
                  m.toast("Unable to launch app");
                }
              }),
          0,
          WRAP,
          1);
      m.gap(secActions, 8);
    }
    m.put(
        secActions,
        m.pill(
            ic_settings,
            "System info",
            m.chip,
            m.onChip,
            () -> {
              try {
                m.startActivity(
                    new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                        .setData(Uri.fromParts("package", entry.pkg, null)));
              } catch (RuntimeException ex) {
                m.toast("App info unavailable");
              }
            }),
        0,
        WRAP,
        1);

    // Structured package details matching Preferences grouped schema
    sectionHeader(body, "Package details");
    List<String[]> rows = new ArrayList<>();
    rows.add(
        new String[] {
          "Version",
          pi != null ? verName + " (" + pi.getLongVersionCode() + ")" : verName
        });
    rows.add(
        new String[] {
          "APK size",
          entry.splits > 0
              ? m.size(entry.size) + " · " + (entry.splits + 1) + " files"
              : m.size(entry.size)
        });
    rows.add(new String[] {"Type", entry.system ? "System app" : "User app"});
    rows.add(
        new String[] {
          "SDK", "Min " + entry.info.minSdkVersion + " · Target " + entry.info.targetSdkVersion
        });
    if (pi != null && pi.firstInstallTime > 0) {
      rows.add(new String[] {"Installed", Locales.formatDate(m, pi.firstInstallTime)});
      if (pi.lastUpdateTime > pi.firstInstallTime) {
        rows.add(new String[] {"Updated", Locales.formatDate(m, pi.lastUpdateTime)});
      }
    }
    for (int i = 0; i < rows.size(); i++) {
      detailRow(body, rows.get(i)[0], rows.get(i)[1], i == 0, i == rows.size() - 1);
    }

    // Permissions card
    if (pi != null && pi.requestedPermissions != null && pi.requestedPermissions.length > 0) {
      sectionHeader(body, "Permissions (" + pi.requestedPermissions.length + ")");
      LinearLayout permCard = m.add(body, m.col());
      permCard.setBackground(m.shape(m.blend(m.bg, m.fg, m.dark ? .105f : .067f), 24));
      m.pad(permCard, 16, 14);
      int cap = Math.min(pi.requestedPermissions.length, 40);
      for (int i = 0; i < cap; i++) {
        String p = pi.requestedPermissions[i];
        if (p.startsWith("android.permission.")) p = p.substring("android.permission.".length());
        TextView tv = m.add(permCard, m.one(p, 13, m.sub, false));
        tv.setPadding(0, m.dp(3), 0, m.dp(3));
      }
      if (pi.requestedPermissions.length > cap) {
        m.gap(permCard, 4);
        m.add(
            permCard,
            m.one(
                "… and " + (pi.requestedPermissions.length - cap) + " more", 13, m.accent, true));
      }
    }
    showPage(detailPage, listPage, 1);
  }

  private void extract(ApplicationInfo ai, String label, String version) {
    if (ai.sourceDir == null) {
      m.toast("APK path unavailable");
      return;
    }
    String safeLabel = label.replaceAll("[^a-zA-Z0-9._ -]", "_").trim();
    String ver = version == null ? "" : "-" + version.replaceAll("[^a-zA-Z0-9._-]", "_");
    File baseOut =
        new File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "Lilac APKs");
    screen.close();
    m.transfer(
        "Extracting APK",
        () -> {
          Disk.check(baseOut.exists() || baseOut.mkdirs(), "Cannot create Downloads/Lilac APKs");
          boolean hasSplits = ai.splitSourceDirs != null && ai.splitSourceDirs.length > 0;
          if (!hasSplits) {
            File dest = Disk.unique(baseOut, safeLabel + ver + ".apk");
            copyFile(new File(ai.sourceDir), dest);
            return "Saved " + dest.getName() + " to Downloads/Lilac APKs";
          }
          File dir = Disk.unique(baseOut, safeLabel + ver);
          Disk.check(dir.mkdirs(), "Cannot create extraction folder");
          copyFile(new File(ai.sourceDir), new File(dir, "base.apk"));
          for (String split : ai.splitSourceDirs) {
            File sf = new File(split);
            copyFile(sf, Disk.unique(dir, sf.getName()));
          }
          return "Saved base + " + ai.splitSourceDirs.length + " split APK(s) to " + dir.getName();
        },
        () -> m.reveal(baseOut));
  }

  private static void copyFile(File src, File dest) throws IOException {
    try (InputStream in = new FileInputStream(src);
        OutputStream out = new FileOutputStream(dest)) {
      byte[] buf = new byte[65536];
      int n;
      while ((n = in.read(buf)) != -1) {
        Disk.checkpoint(n);
        out.write(buf, 0, n);
      }
    }
  }

  private static final class RowHolder {
    final ImageView icon, chevron;
    final TextView title, sub;
    String pkg;

    RowHolder(ImageView icon, TextView title, TextView sub, ImageView chevron) {
      this.icon = icon;
      this.title = title;
      this.sub = sub;
      this.chevron = chevron;
    }
  }
}
