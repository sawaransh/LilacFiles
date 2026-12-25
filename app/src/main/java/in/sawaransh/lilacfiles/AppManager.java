package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.content.Intent;
import android.content.pm.*;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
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
 * Name/Size sorting, virtualized ListView with async app icons, and in-page detail view.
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
  LinearLayout listPage, detailPage;
  TextView countLabel;
  String query = "";
  int filterMode = 0; // 0 = User, 1 = System, 2 = All
  boolean sortBySize = false;
  boolean loaded = false;
  AppEntry activeDetail;
  int savedPos, savedTop;

  AppManager(Main m) {
    this.m = m;
  }

  void open(boolean includeSystem) {
    filterMode = includeSystem ? 2 : 0;
    screen = new WorkspaceScreen(m, "App Manager", this::handleBack);
    ImageView sortBtn =
        screen.addHeaderAction(
            ic_sort,
            "Sort apps",
            () -> {
              if (activeDetail != null) return;
              sortBySize = !sortBySize;
              m.toast(sortBySize ? "Sorted by largest APK" : "Sorted by name");
              applyFilter();
            });
    sortBtn.setTooltipText("Toggle sort by name or size");
    buildListPage();
    if (!loaded) loadApps();
    else applyFilter();
  }

  private void handleBack() {
    if (activeDetail != null) {
      activeDetail = null;
      screen.setTitle("App Manager");
      detailPage.setVisibility(View.GONE);
      listPage.setVisibility(View.VISIBLE);
      if (listView != null) listView.setSelectionFromTop(savedPos, savedTop);
      return;
    }
    screen.close();
  }

  private void buildListPage() {
    screen.content.removeAllViews();
    listPage = m.put(screen.content, m.col(), MATCH, 0, 1);
    detailPage = m.put(screen.content, m.col(), MATCH, 0, 1);
    detailPage.setVisibility(View.GONE);

    LinearLayout controls = m.add(listPage, m.col());
    m.pad(controls, 16, 4);
    screen.searchBar(
        controls,
        "Search installed apps…",
        q -> {
          query = q.trim().toLowerCase(Locale.ROOT);
          applyFilter();
        });
    m.gap(controls, 8);
    LinearLayout tabHolder = m.add(controls, m.col());
    rebuildTabs(tabHolder);
    countLabel = m.add(controls, m.one("Loading applications…", 13, m.sub, false));
    m.pad(countLabel, 6, 8);

    listView = m.put(listPage, new FastScroll.List(m), MATCH, 0, 1);
    listView.setDivider(null);
    listView.setSelector(new ColorDrawable(0));
    listView.setPadding(m.dp(14), 0, m.dp(14), m.dp(16));
    listView.setClipToPadding(false);
    listView.setAdapter(this);
  }

  private void rebuildTabs(LinearLayout holder) {
    holder.removeAllViews();
    screen.segmentedTabs(
        holder,
        new String[] {"Installed", "System", "All apps"},
        filterMode,
        idx -> {
          filterMode = idx;
          rebuildTabs(holder);
          applyFilter();
        });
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

  private void applyFilter() {
    if (!loaded) return;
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
        visible.size()
            + (visible.size() == 1 ? " app" : " apps")
            + (sortBySize ? "  ·  Largest first" : "  ·  A–Z"));
    notifyDataSetChanged();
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

  @Override
  public View getView(int position, View convertView, ViewGroup parent) {
    RowHolder h;
    LinearLayout row;
    if (convertView instanceof LinearLayout && convertView.getTag() instanceof RowHolder) {
      row = (LinearLayout) convertView;
      h = (RowHolder) row.getTag();
    } else {
      row = m.row();
      m.pad(row, 14, 11);
      ImageView icon = m.put(row, new ImageView(m), 42, 42, 0);
      icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
      m.gap(row, 14);
      LinearLayout text = m.put(row, m.col(), 0, WRAP, 1);
      TextView title = m.add(text, m.one("", 15, m.fg, true));
      m.gap(text, 2);
      TextView sub = m.add(text, m.one("", 12, m.sub, false));
      ImageView chev = m.put(row, m.icon(ic_chevron_right, m.sub), 18, 18, 0);
      h = new RowHolder(icon, title, sub, chev);
      row.setTag(h);
    }

    AppEntry entry = getItem(position);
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
      h.icon.setImageDrawable(cached);
    } else {
      h.icon.setImageResource(ic_android);
      h.icon.setColorFilter(m.accent);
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
                      target.icon.setImageDrawable(d);
                    }
                  });
            } catch (Exception ignored) {
            }
          });
    }

    LinearLayout container = new LinearLayout(m);
    container.setOrientation(LinearLayout.VERTICAL);
    if (convertView instanceof LinearLayout && !(convertView.getTag() instanceof RowHolder)) {
      // Unused branch.
    }
    m.touch(
        row,
        m.panel,
        20,
        () -> {
          if (listView != null) {
            savedPos = listView.getFirstVisiblePosition();
            savedTop = listView.getChildCount() > 0 ? listView.getChildAt(0).getTop() : 0;
          }
          showDetail(entry);
        });
    AbsListView.LayoutParams lp = new AbsListView.LayoutParams(MATCH, WRAP);
    row.setLayoutParams(lp);
    return row;
  }

  private void showDetail(AppEntry entry) {
    activeDetail = entry;
    screen.setTitle(entry.label);
    listPage.setVisibility(View.GONE);
    detailPage.removeAllViews();
    detailPage.setVisibility(View.VISIBLE);

    ScrollView sc = m.put(detailPage, new ScrollView(m), MATCH, 0, 1);
    sc.setVerticalScrollBarEnabled(false);
    LinearLayout body = m.col();
    m.pad(body, 16, 10);
    sc.addView(body);

    // Hero card
    LinearLayout hero = screen.card(body);
    LinearLayout top = m.add(hero, m.row());
    ImageView icon = m.put(top, new ImageView(m), 56, 56, 0);
    Drawable d = icons.get(entry.pkg);
    if (d != null) icon.setImageDrawable(d);
    else {
      icon.setImageResource(ic_android);
      icon.setColorFilter(m.accent);
    }
    m.gap(top, 14);
    LinearLayout titles = m.put(top, m.col(), 0, WRAP, 1);
    m.add(titles, m.label(entry.label, 19, m.fg, true));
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

    m.gap(hero, 14);
    LinearLayout primaryActions = m.add(hero, m.row());
    m.put(
        primaryActions,
        m.pill(
            ic_download,
            entry.splits > 0 ? "Extract APK bundle" : "Extract APK",
            m.accent,
            m.onAccent,
            () -> extract(entry.info, entry.label, verName)),
        0,
        WRAP,
        1);

    Intent launch = pm.getLaunchIntentForPackage(entry.pkg);
    m.gap(body, 8);
    LinearLayout secActions = m.add(body, m.row());
    if (launch != null) {
      m.put(
          secActions,
          m.pill(
              ic_open_in_new,
              "Open app",
              m.panel,
              m.fg,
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
            m.panel,
            m.fg,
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

    // Metadata card
    m.gap(body, 14);
    LinearLayout meta = screen.card(body);
    m.add(meta, m.one("Package details", 15, m.accent, true));
    m.gap(meta, 8);
    DateFormat df = DateFormat.getDateInstance(DateFormat.MEDIUM);
    StringBuilder info = new StringBuilder();
    info.append("Version: ").append(verName);
    if (pi != null) info.append(" (").append(pi.getLongVersionCode()).append(")");
    info.append("\nTotal APK size: ").append(m.size(entry.size));
    if (entry.splits > 0) info.append(" (base + ").append(entry.splits).append(" split APKs)");
    info.append("\nType: ").append(entry.system ? "System application" : "User-installed application");
    info.append("\nTarget SDK: ").append(entry.info.targetSdkVersion)
        .append("  ·  Min SDK: ").append(entry.info.minSdkVersion);
    if (pi != null && pi.firstInstallTime > 0) {
      info.append("\nInstalled: ").append(df.format(new Date(pi.firstInstallTime)));
      if (pi.lastUpdateTime > pi.firstInstallTime) {
        info.append("  ·  Updated: ").append(df.format(new Date(pi.lastUpdateTime)));
      }
    }
    TextView metaText = m.add(meta, m.label(info.toString(), 14, m.sub, false));
    metaText.setLineSpacing(m.dp(4), 1);

    if (pi != null && pi.requestedPermissions != null && pi.requestedPermissions.length > 0) {
      m.gap(body, 12);
      LinearLayout permCard = screen.card(body);
      m.add(
          permCard,
          m.one("Permissions (" + pi.requestedPermissions.length + ")", 15, m.accent, true));
      m.gap(permCard, 8);
      StringBuilder perms = new StringBuilder();
      int cap = Math.min(pi.requestedPermissions.length, 40);
      for (int i = 0; i < cap; i++) {
        String p = pi.requestedPermissions[i];
        if (p.startsWith("android.permission.")) p = p.substring("android.permission.".length());
        if (i > 0) perms.append('\n');
        perms.append("• ").append(p);
      }
      if (pi.requestedPermissions.length > cap) {
        perms.append("\n… and ").append(pi.requestedPermissions.length - cap).append(" more");
      }
      TextView pt = m.add(permCard, m.label(perms.toString(), 13, m.sub, false));
      pt.setLineSpacing(m.dp(3), 1);
    }
    Motion.fade(body);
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
