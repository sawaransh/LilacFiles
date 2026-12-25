package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.graphics.drawable.ColorDrawable;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.*;

/**
 * Full-screen Document Content & Custom Date Range Search workspace,
 * seamlessly accessible from Lilac's main Search screen and Settings → Optional features.
 */
final class SmartSearch extends BaseAdapter {
  final Main m;
  File scope;
  WorkspaceScreen screen;
  EditText queryField, fromField, toField;
  LinearLayout customDatesBox;
  TextView statusView;
  FastScroll.List listView;
  final List<ContentSearch.Hit> hits = new ArrayList<>();
  int dateMode = 0; // 0 = Any date, 1 = Last 30 days, 2 = Custom range
  int searchTicket;

  SmartSearch(Main m) {
    this.m = m;
  }

  void open(File initialScope) {
    open(initialScope, "");
  }

  void open(File initialScope, String initialQuery) {
    if (!m.all) {
      m.accessInfo();
      return;
    }
    scope = initialScope != null && initialScope.isDirectory() ? initialScope : m.root;
    screen = new WorkspaceScreen(m, "Content & date search", () -> screen.close());
    screen.addHeaderAction(
        ic_folder_open,
        "Change folder",
        () ->
            Folders.choose(
                m,
                "Search in folder",
                "Select folder",
                picked -> open(picked, queryField == null ? "" : queryField.getText().toString())));

    LinearLayout top = m.add(screen.content, m.col());
    m.pad(top, 16, 4);
    m.add(top, m.one("Folder: " + m.title(scope), 12, m.accent, true));
    m.gap(top, 6);

    queryField =
        screen.searchBar(
            top,
            "Find words inside text, code, or Office docs…",
            q -> scheduleSearch());
    if (initialQuery != null && !initialQuery.isEmpty()) {
      queryField.setText(initialQuery);
      queryField.setSelection(initialQuery.length());
    }

    m.gap(top, 8);
    LinearLayout dateTabs = m.add(top, m.col());
    customDatesBox = m.add(top, m.col());
    customDatesBox.setVisibility(View.GONE);
    m.gap(customDatesBox, 8);
    LinearLayout rangeRow = m.add(customDatesBox, m.row());
    fromField = m.organize.input(rangeRow, "From YYYY-MM-DD", "");
    m.gap(rangeRow, 8);
    toField = m.organize.input(rangeRow, "To YYYY-MM-DD", "");

    android.text.TextWatcher dateWatcher =
        new android.text.TextWatcher() {
          public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

          public void onTextChanged(CharSequence s, int a, int b, int c) {}

          public void afterTextChanged(android.text.Editable e) {
            scheduleSearch();
          }
        };
    fromField.addTextChangedListener(dateWatcher);
    toField.addTextChangedListener(dateWatcher);

    rebuildDateTabs(dateTabs);

    statusView =
        m.add(
            top,
            m.one(
                "Type words above to search inside .txt, code, .md, .json, .docx, .xlsx, and .pptx files.",
                13,
                m.sub,
                false));
    m.pad(statusView, 4, 8);

    listView = m.put(screen.content, new FastScroll.List(m), MATCH, 0, 1);
    listView.setDivider(null);
    listView.setSelector(new ColorDrawable(0));
    listView.setPadding(m.dp(14), 0, m.dp(14), m.dp(16));
    listView.setClipToPadding(false);
    listView.setAdapter(this);

    if (initialQuery != null && !initialQuery.isEmpty()) runNow();
  }

  private void rebuildDateTabs(LinearLayout holder) {
    holder.removeAllViews();
    screen.segmentedTabs(
        holder,
        new String[] {"Any date", "Last 30 days", "Custom dates"},
        dateMode,
        idx -> {
          dateMode = idx;
          customDatesBox.setVisibility(dateMode == 2 ? View.VISIBLE : View.GONE);
          rebuildDateTabs(holder);
          scheduleSearch();
        });
  }

  private final Runnable debounced = this::runNow;

  private void scheduleSearch() {
    m.ui.removeCallbacks(debounced);
    m.ui.postDelayed(debounced, 220);
  }

  private void runNow() {
    if (screen == null || m.dialog != screen.dialog) return;
    String q = queryField == null ? "" : queryField.getText().toString().trim();
    long fromMs = 0, toMs = 0;
    if (dateMode == 1) {
      fromMs = System.currentTimeMillis() - 30L * 86400000L;
    } else if (dateMode == 2) {
      String fs = fromField.getText().toString().trim();
      String ts = toField.getText().toString().trim();
      fromMs = parseDate(fs, false);
      toMs = parseDate(ts, true);
      if (fromMs == -1 || toMs == -1) {
        statusView.setText("Enter dates as YYYY-MM-DD (e.g. 2026-12-01).");
        return;
      }
    }
    if (q.isEmpty() && fromMs == 0 && toMs == 0) {
      hits.clear();
      notifyDataSetChanged();
      statusView.setText("Enter text to find inside files, or select a date range.");
      return;
    }

    int ticket = ++searchTicket;
    statusView.setText("Scanning files in " + m.title(scope) + "…");
    File target = scope;
    long fMs = fromMs, tMs = toMs;
    m.images.submit(
        () -> {
          List<ContentSearch.Hit> found = ContentSearch.search(target, q, fMs, tMs, true);
          m.ui.post(
              () -> {
                if (ticket != searchTicket || screen == null || m.dialog != screen.dialog) return;
                hits.clear();
                hits.addAll(found);
                statusView.setText(
                    hits.isEmpty()
                        ? "No matching files found."
                        : hits.size()
                            + (hits.size() >= ContentSearch.MAX_MATCHES ? "+ matches" : " matches"));
                notifyDataSetChanged();
              });
        });
  }

  @Override
  public int getCount() {
    return hits.size();
  }

  @Override
  public ContentSearch.Hit getItem(int pos) {
    return hits.get(pos);
  }

  @Override
  public long getItemId(int pos) {
    return pos;
  }

  @Override
  public View getView(int pos, View convertView, ViewGroup parent) {
    LinearLayout row = m.col();
    m.pad(row, 14, 11);
    ContentSearch.Hit h = getItem(pos);
    LinearLayout head = m.add(row, m.row());
    m.put(head, m.icon(ic_description_fill, m.accent), 20, 20, 0);
    m.gap(head, 10);
    m.put(head, m.one(h.file.getName(), 15, m.fg, true), 0, WRAP, 1);
    m.gap(row, 4);
    m.add(row, m.label(h.snippet, 13, m.sub, false));
    m.touch(
        row,
        m.panel,
        18,
        () -> {
          screen.close();
          m.open(h.file);
        });
    row.setLayoutParams(new AbsListView.LayoutParams(MATCH, WRAP));
    return row;
  }

  private static long parseDate(String s, boolean endOfDay) {
    if (s.isEmpty()) return 0;
    try {
      SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
      fmt.setLenient(false);
      Date d = fmt.parse(s);
      if (d == null) return -1;
      return endOfDay ? d.getTime() + 86400000L - 1 : d.getTime();
    } catch (Exception e) {
      return -1;
    }
  }
}
