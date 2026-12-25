package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.content.res.ColorStateList;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.StringJoiner;

/** Search has its own order. File type choices stay on screen and combine as a union. */
final class SearchControls extends LinearLayout {
  private static final String[] FIELDS = {"Name", "Modified", "Size", "Type"};
  static final String[] GROUPS = {"None", "Type", "Date", "Size"};
  private static final int[] DAYS = {0, 1, 7, 30, 90, 365};
  private static final String[] DATES = {
    "Any time", "24 hours", "7 days", "30 days", "90 days", "1 year"
  };
  private static final long[] BYTES = {0, 1000000, 10000000, 100000000, 500000000, 1000000000};
  private static final String[] SIZES = {"Any size", "1 MB", "10 MB", "100 MB", "500 MB", "1 GB"};
  private final Main m;
  private final Tools tools;
  private final ImageView filter, arrow;
  private final TextView order, summary;
  private final LinearLayout types, details, sort;
  private final HorizontalScrollView scroll;
  private boolean compact;

  // Main.SORT lists newest/largest first but name/type A–Z first.
  private static int mode(int field, boolean descending) {
    return field + (descending == (field == 1 || field == 2) ? 0 : 4);
  }

  private static boolean descending(int order) {
    return order == mode(order % 4, true);
  }

  private static String sortKey(Main m) {
    return m.tools.preset == 0 ? "searchSort" : "cleanerSort:" + m.tools.preset;
  }

  static int sortMode(Main m) {
    return m.prefs.getInt(sortKey(m), m.tools.preset == 1 ? 2 : 0);
  }

  static int groupMode(Main m) {
    return m.prefs.getInt("groupBy", 0);
  }

  static int groupBucket(File f, boolean isDir, int groupBy, long now) {
    if (groupBy == 1) return isDir ? -1 : Disk.kind(f);
    if (groupBy == 2) {
      long age = Math.max(0L, now - f.lastModified());
      if (age < 86400000L) return 0; // Today
      if (age < 2L * 86400000L) return 1; // Yesterday
      if (age < 7L * 86400000L) return 2; // This week
      if (age < 30L * 86400000L) return 3; // This month
      if (age < 365L * 86400000L) return 4; // This year
      return 5; // Older
    }
    if (groupBy == 3) {
      if (isDir) return 0;
      long len = f.length();
      if (len < 102400L) return 1; // < 100 KB
      if (len < 10L * 1024 * 1024) return 2; // < 10 MB
      if (len < 100L * 1024 * 1024) return 3; // < 100 MB
      return 4; // >= 100 MB
    }
    return isDir ? 0 : 1;
  }

  SearchControls(Main activity, ImageView filter) {
    super(activity);
    m = activity;
    tools = m.tools;
    this.filter = filter;
    setOrientation(VERTICAL);
    LinearLayout bar = m.add(this, m.row());
    bar.setPadding(m.dp(14), 0, 0, 0);
    sort = m.put(bar, m.row(), WRAP, 48, 0);
    order = m.put(sort, m.one("", 14, m.accent, true), WRAP, WRAP, 0);
    order.setMaxWidth(m.dp(86));
    m.gap(sort, 4);
    arrow = m.put(sort, m.icon(ic_arrow_upward, m.accent), 16, 16, 0);
    sort.setContentDescription("Sort by");
    button(sort, m.panel, this::sorting);
    m.pad(sort, 13, 0);
    m.gap(bar, 9);
    m.put(bar, new View(m), 1, 22, 0).setBackground(m.shape(m.line, 1));
    scroll = m.put(bar, new HorizontalScrollView(m), 0, 48, 1);
    scroll.setHorizontalScrollBarEnabled(false);
    scroll.setHorizontalFadingEdgeEnabled(true);
    scroll.setFadingEdgeLength(m.dp(16));
    types = m.row();
    scroll.addView(types);
    m.pad(types, 9, 0);
    if (tools.preset == 0) {
      addType("All", 0);
      for (int k = 0; k < m.kinds.length; k++) addType(m.kinds[k], 1 << k);
      addType("Folders", SearchIndex.FOLDERS);
    } else {
      // Cleaner results have their own type and deletion safeguards.
      m.put(types, m.one(SearchIndex.labels[tools.preset], 14, m.fg, true), WRAP, 48, 0);
    }
    details = m.add(this, m.row());
    details.setPadding(m.dp(18), 0, m.dp(8), 0);
    summary = m.put(details, m.label("", 13, m.sub, false), 0, WRAP, 1);
    m.button(details, ic_close, "Clear filters", this::reset);
    update();
    updateVisibility();
  }

  void visibility(boolean compact) {
    this.compact = compact;
    updateVisibility();
  }

  void updateVisibility() {
    setVisibility(compact || m.selecting ? GONE : VISIBLE);
  }

  private void button(View view, int color, Runnable action) {
    m.touch(view, color, 22, action);
    view.setBackground(new InsetDrawable(view.getBackground(), 0, m.dp(5), 0, m.dp(5)));
    Motion.press(view, .97f);
  }

  private void addType(String label, int mask) {
    if (types.getChildCount() > 0) m.gap(types, 6);
    TextView tag = m.put(types, m.one(label, 14, m.fg, true), WRAP, 48, 0);
    tag.setTag(mask);
    tag.setContentDescription(label);
    button(
        tag,
        m.panel,
        () -> {
          int next = mask == 0 ? 0 : tools.types ^ mask;
          if (next == tools.types) return;
          tools.types = next;
          if (next == 0) scroll.smoothScrollTo(0, 0);
          else
            tag.requestRectangleOnScreen(
                new android.graphics.Rect(0, 0, tag.getWidth(), tag.getHeight()));
          refresh();
        });
    m.pad(tag, 14, 0);
    if (mask != 0 && (tools.types & mask) != 0)
      tag.post(() -> scroll.scrollTo(Math.max(0, tag.getLeft() - m.dp(9)), 0));
  }

  private void update() {
    int mode = sortMode(m);
    order.setText(FIELDS[mode % 4]);
    arrow.setImageResource(descending(mode) ? ic_arrow_downward : ic_arrow_upward);
    sort.setStateDescription(order.getText() + (descending(mode) ? ", descending" : ", ascending"));
    for (int i = 0; i < types.getChildCount(); i++) {
      View view = types.getChildAt(i);
      if (!(view.getTag() instanceof Integer)) continue;
      int mask = (int) view.getTag();
      boolean on = mask == 0 ? tools.types == 0 : (tools.types & mask) != 0;
      TextView tag = (TextView) view;
      tag.setSelected(on);
      tag.setTextColor(on ? m.onAccent : m.fg);
      InsetDrawable inset = (InsetDrawable) tag.getBackground();
      RippleDrawable ripple = (RippleDrawable) inset.getDrawable();
      ((GradientDrawable) ripple.getDrawable(0)).setColor(on ? m.accent : m.panel);
    }
    StringJoiner active = new StringJoiner("  ·  ");
    if (!tools.recursive) active.add("This folder only");
    if (tools.days > 0)
      active.add(
          tools.days == 1
              ? "Last 24 hours"
              : tools.days == 365 ? "Past 12 months" : "Last " + tools.days + " days");
    if (tools.minBytes > 0) active.add("≥ " + m.size(tools.minBytes));
    summary.setText(active.toString());
    details.setVisibility(active.length() == 0 ? GONE : VISIBLE);
    filter.setStateDescription(active.length() == 0 ? "No additional filters" : active.toString());
  }

  void refresh() {
    update();
    m.scrollAt = m.scrollY = 0;
    m.load();
  }

  private void reset() {
    tools.recursive = true;
    tools.days = 0;
    tools.minBytes = 0;
    m.prefs.edit().putBoolean("recursive", true).apply();
    refresh();
  }

  private static final class Choices {
    final Main m;
    final TextView[] items;
    int selected;

    Choices(Main m, LinearLayout box, String[] labels, int columns, int initial) {
      this.m = m;
      items = new TextView[labels.length];
      LinearLayout row = null;
      for (int i = 0; i < labels.length; i++) {
        if (i % columns == 0) {
          if (i > 0) m.gap(box, 6);
          row = m.add(box, m.row());
        } else m.gap(row, 6);
        int index = i;
        TextView item = items[i] = m.put(row, m.label(labels[i], 14, m.fg, true), 0, WRAP, 1);
        item.setContentDescription(labels[i]);
        item.setGravity(Gravity.CENTER);
        item.setMinimumHeight(m.dp(48));
        m.touch(item, m.raised, 18, () -> select(index));
        m.pad(item, 5, 9);
        Motion.press(item, .96f);
      }
      select(initial);
    }

    void select(int index) {
      selected = index;
      for (int i = 0; i < items.length; i++) {
        TextView item = items[i];
        boolean on = i == selected;
        item.setSelected(on);
        item.setTextColor(on ? m.onAccent : m.fg);
        ((GradientDrawable) ((RippleDrawable) item.getBackground()).getDrawable(0))
            .setColor(on ? m.accent : m.raised);
      }
    }
  }

  private void sorting() {
    m.hideKeyboard();
    int current = sortMode(m);
    LinearLayout box = m.sheet("Sort & group");
    sortOptions(
        m,
        box,
        current,
        m::close,
        next -> {
          m.prefs.edit().putInt(sortKey(m), next).apply();
          refresh();
        });
  }

  static void sortOptions(
      Main m, LinearLayout box, int current, Runnable close, java.util.function.IntConsumer apply) {
    int prevGroup = groupMode(m);
    Choices field = new Choices(m, box, FIELDS, 2, current % 4);
    m.section(box, "Order");
    Choices direction =
        new Choices(
            m, box, new String[] {"Ascending", "Descending"}, 2, descending(current) ? 1 : 0);
    m.section(box, "Group by");
    Choices group = new Choices(m, box, GROUPS, 2, prevGroup);
    m.gap(box, 18);
    m.add(
        box,
        m.pill(
            ic_check,
            "Apply",
            m.accent,
            m.onAccent,
            () -> {
              close.run();
              int next = mode(field.selected, direction.selected == 1);
              int nextGroup = group.selected;
              if (nextGroup != prevGroup) m.prefs.edit().putInt("groupBy", nextGroup).apply();
              if (current != next || nextGroup != prevGroup) apply.accept(next);
            }));
  }

  void filters() {
    m.hideKeyboard();
    LinearLayout box = m.sheet("Search filters");
    Switch recursive = m.put(box, new Switch(m), MATCH, 52, 0);
    m.pad(recursive, 10, 0);
    recursive.setText("Include subfolders");
    recursive.setContentDescription("Include subfolders");
    recursive.setTextSize(16);
    recursive.setTextColor(m.fg);
    recursive.setChecked(tools.recursive);
    int[][] states = {{android.R.attr.state_checked}, {}};
    recursive.setTrackTintList(new ColorStateList(states, new int[] {m.accent, m.line}));
    recursive.setThumbTintList(new ColorStateList(states, new int[] {m.onAccent, m.sub}));
    m.section(box, "Modified");
    int date = 0, size = 0;
    for (int i = 0; i < DAYS.length; i++) if (DAYS[i] == tools.days) date = i;
    for (int i = 0; i < BYTES.length; i++) if (BYTES[i] == tools.minBytes) size = i;
    int columns =
        m.getResources().getConfiguration().fontScale > 1.2f || m.side.contentWidth() < 310 ? 2 : 3;
    Choices modified = new Choices(m, box, DATES, columns, date);
    m.section(box, "Minimum size");
    Choices minimum = new Choices(m, box, SIZES, columns, size);
    if (Modules.installed(m, Modules.SEARCH)) {
      m.gap(box, 14);
      m.option(
          box,
          ic_find_in_page,
          "Search inside document text & custom dates",
          () -> new SmartSearch(m).open(m.prev == 1 ? m.dir : m.root, m.query));
    }
    m.gap(box, 18);
    LinearLayout actions = m.add(box, m.row());
    m.put(
        actions,
        m.pill(
            0,
            "Reset",
            m.raised,
            m.fg,
            () -> {
              m.close();
              reset();
            }),
        0,
        WRAP,
        1);
    m.gap(actions, 8);
    m.put(
        actions,
        m.pill(
            ic_check,
            "Apply",
            m.accent,
            m.onAccent,
            () -> {
              m.close();
              tools.recursive = recursive.isChecked();
              tools.days = DAYS[modified.selected];
              tools.minBytes = BYTES[minimum.selected];
              m.prefs.edit().putBoolean("recursive", tools.recursive).apply();
              refresh();
            }),
        0,
        WRAP,
        1);
  }
}
