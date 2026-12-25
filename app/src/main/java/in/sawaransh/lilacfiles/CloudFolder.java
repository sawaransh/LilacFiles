package in.sawaransh.lilacfiles;

import static android.provider.DocumentsContract.Document.*;
import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.*;
import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.*;
import android.provider.DocumentsContract;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.Future;

final class CloudFolder extends BaseAdapter {
  static final String[] COLUMNS = {
    COLUMN_DOCUMENT_ID,
    COLUMN_DISPLAY_NAME,
    COLUMN_MIME_TYPE,
    COLUMN_SIZE,
    COLUMN_FLAGS,
    COLUMN_LAST_MODIFIED
  };

  static final class Doc {
    String id, name, mime;
    long size = -1, time;
    int flags, scroll, offset;
    String anchor;

    Doc(String id, String name) {
      this.id = id;
      this.name = name;
    }

    Doc(Cursor c) {
      id = c.getString(c.getColumnIndexOrThrow(COLUMN_DOCUMENT_ID));
      name = c.getString(c.getColumnIndexOrThrow(COLUMN_DISPLAY_NAME));
      mime = c.getString(c.getColumnIndexOrThrow(COLUMN_MIME_TYPE));
      size = number(c, COLUMN_SIZE, -1);
      time = number(c, COLUMN_LAST_MODIFIED, 0);
      flags = (int) number(c, COLUMN_FLAGS, 0);
    }

    static long number(Cursor c, String key, long fallback) {
      int i = c.getColumnIndex(key);
      return i < 0 || c.isNull(i) ? fallback : c.getLong(i);
    }

    String extension() {
      int dot = name.lastIndexOf('.');
      return folder() || dot <= 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    boolean folder() {
      return MIME_TYPE_DIR.equals(mime);
    }
  }

  final Main m;
  final GridMotion motion;
  Uri tree, pendingTree;
  boolean resumeLoading;
  SidePanel panel;
  Dialog editor;
  final ContentResolver resolver;
  final Dialog dialog;
  final List<Doc> path = new ArrayList<>(),
      entries = new ArrayList<>(),
      visible = new ArrayList<>();
  LinearLayout crumbs, actions;
  TextView title, status;
  EditText search;
  ImageView sortButton;
  Dialog sortDialog;
  GridView grid;
  ProgressBar progress;
  Future<?> job;
  CancellationSignal signal;
  int generation, sort, retries;
  boolean tiles, writable;
  Doc displayed;
  final Runnable retry = () -> load();

  void rememberPosition() {
    if (displayed != here() || grid.getChildCount() == 0) return;
    int i = grid.getFirstVisiblePosition();
    if (i < 0 || i >= visible.size()) return;
    displayed.anchor = visible.get(i).id;
    displayed.scroll = i;
    displayed.offset = grid.getChildAt(0).getTop();
  }

  void restorePosition(Doc folder) {
    displayed = folder;
    if (visible.isEmpty()) return;
    int target = Math.min(folder.scroll, visible.size() - 1);
    if (folder.anchor != null)
      for (int i = 0; i < visible.size(); i++) {
        if (folder.anchor.equals(visible.get(i).id)) {
          target = i;
          break;
        }
      }
    grid.setSelectionFromTop(target, folder.offset);
  }

  CloudFolder(Main m, Uri tree) {
    this.m = m;
    motion = new GridMotion(m, this);
    this.tree = tree;
    resolver = m.getContentResolver();
    path.add(new Doc(DocumentsContract.getTreeDocumentId(tree), m.providers.title(tree)));
    dialog =
        new Dialog(m, android.R.style.Theme_Material_Light_NoActionBar) {
          @Override
          public boolean dispatchTouchEvent(MotionEvent event) {
            if (!motion.handle(event)) return super.dispatchTouchEvent(event);
            if (event.getActionMasked() == MotionEvent.ACTION_POINTER_DOWN) {
              MotionEvent cancel = MotionEvent.obtain(event);
              cancel.setAction(MotionEvent.ACTION_CANCEL);
              super.dispatchTouchEvent(cancel);
              cancel.recycle();
            }
            return true;
          }

          @Override
          public void onBackPressed() {
            back();
          }
        };
    sort = m.prefs.getInt("cloudSort", 0);
    tiles = m.prefs.getBoolean("cloudTiles", m.prefs.getBoolean("grid", false));
  }

  void save(Bundle state) {
    state.putParcelable("cloud", tree);
    rememberPosition();
    String[] ids = new String[path.size()], names = new String[path.size()];
    int[] positions = new int[path.size()];
    for (int i = 0; i < path.size(); i++) {
      Doc item = path.get(i);
      ids[i] = item.id;
      names[i] = item.name;
      positions[i] = item.scroll;
    }
    state.putStringArray("cloudIds", ids);
    state.putStringArray("cloudNames", names);
    state.putIntArray("cloudPositions", positions);
    state.putInt("cloudSort", sort);
    state.putString("cloudSearch", search.getText().toString());
  }

  void restore(Bundle state) {
    String[] ids = state.getStringArray("cloudIds"), names = state.getStringArray("cloudNames");
    int[] positions = state.getIntArray("cloudPositions");
    path.clear();
    for (int i = 0; i < ids.length; i++) {
      Doc item = new Doc(ids[i], names[i]);
      item.scroll = positions[i];
      path.add(item);
    }
    sort = state.getInt("cloudSort");
    open();
    search.setText(state.getString("cloudSearch", ""));
  }

  Doc here() {
    return path.get(path.size() - 1);
  }

  Uri uri(Doc d) {
    return DocumentsContract.buildDocumentUriUsingTree(tree, d.id);
  }

  void back() {
    if (pendingTree != null) {
      abandonSwitch();
      return;
    }
    if (search.length() > 0) {
      search.setText("");
      return;
    }
    if (path.size() == 1) m.close();
    else jump(path.size() - 2);
  }

  void jump(int n) {
    displayed = null;
    path.subList(n + 1, path.size()).clear();
    retries = 0;
    entries.clear();
    search.setText("");
    load();
  }

  void open() {
    m.dialog = dialog;
    LinearLayout body = m.col();
    body.setBackgroundColor(m.bg);
    LinearLayout h = m.add(body, m.row());
    body.setOnApplyWindowInsetsListener(
        (v, i) -> {
          android.graphics.Insets a =
              i.getInsets(
                  WindowInsets.Type.systemBars()
                      | WindowInsets.Type.displayCutout()
                      | WindowInsets.Type.ime());
          boolean typing = m.side.shortWindow() && i.isVisible(WindowInsets.Type.ime());
          h.setVisibility(typing ? View.GONE : View.VISIBLE);
          ((View) crumbs.getParent())
              .setVisibility(!typing && path.size() > 1 ? View.VISIBLE : View.GONE);
          actions.setVisibility(typing ? View.GONE : View.VISIBLE);
          status.setVisibility(typing ? View.GONE : View.VISIBLE);
          boolean rtl = v.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
          v.setPadding(
              (m.side.wide() && !rtl ? 0 : a.left) + m.dp(12),
              a.top + m.dp(6),
              (m.side.wide() && rtl ? 0 : a.right) + m.dp(12),
              a.bottom + m.dp(12));
          return i;
        });
    m.tonalButton(h, ic_arrow_back, "Back", this::back, true);
    m.gap(h, 8);
    title = m.put(h, m.one(here().name, 20, m.fg, true), 0, WRAP, 1);
    m.button(
        h,
        ic_refresh,
        "Refresh",
        () -> {
          retries = 0;
          load();
        });
    ImageView layout = m.button(h, tiles ? ic_view_list : ic_grid_view, "Switch layout", () -> {});
    layout.setOnClickListener(
        v -> {
          tiles = !tiles;
          m.prefs.edit().putBoolean("cloudTiles", tiles).apply();
          layout.setImageResource(tiles ? ic_view_list : ic_grid_view);
          configure();
        });
    HorizontalScrollView strip = m.put(body, new HorizontalScrollView(m), MATCH, 48, 0);
    strip.setHorizontalScrollBarEnabled(false);
    crumbs = m.row();
    strip.addView(crumbs);
    LinearLayout bar = m.add(body, m.row());
    search = m.put(bar, new EditText(m), 0, 48, 1);
    search.setBackground(m.shape(m.panel, 24));
    search.setSingleLine();
    search.setHint("Search this folder");
    search.setImeOptions(
        android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
    search.setOnEditorActionListener(
        (v, a, e) -> {
          m.getSystemService(android.view.inputmethod.InputMethodManager.class)
              .hideSoftInputFromWindow(v.getWindowToken(), 0);
          return true;
        });
    search.setTextSize(15);
    search.setTextColor(m.fg);
    search.setHintTextColor(m.sub);
    m.pad(search, 17, 0);
    search.addTextChangedListener(
        new TextWatcher() {
          public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

          public void onTextChanged(CharSequence s, int a, int b, int c) {}

          public void afterTextChanged(Editable s) {
            filter();
            grid.setSelection(0);
          }
        });
    m.gap(bar, 6);
    sortButton = m.tonalButton(bar, ic_sort, "Sort", this::sorting, false);
    sortButton.setStateDescription(SORT[sort]);
    status = m.add(body, m.label("", 13, m.sub, false));
    m.pad(status, 8, 10);
    progress =
        m.put(
            body, new ProgressBar(m, null, android.R.attr.progressBarStyleHorizontal), MATCH, 3, 0);
    progress.setIndeterminate(true);
    grid = m.put(body, new FastScroll.Grid(m), MATCH, 0, 1);
    grid.setHorizontalSpacing(m.dp(7));
    grid.setVerticalSpacing(m.dp(7));
    grid.setAdapter(this);
    grid.setOnItemClickListener((p, v, i, id) -> enter(visible.get(i)));
    grid.setOnItemLongClickListener(
        (p, v, i, id) -> {
          options(v, visible.get(i));
          return true;
        });
    configure();
    m.gap(body, 10);
    actions = m.add(body, m.row());
    FrameLayout host = new FrameLayout(m);
    host.addView(body, new FrameLayout.LayoutParams(MATCH, MATCH));
    panel = new SidePanel(m);
    panel.attach(host, body, tree);
    panel.bind();
    dialog.setContentView(host);
    Window w = dialog.getWindow();
    w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(m.bg));
    w.setDecorFitsSystemWindows(false);
    w.setWindowAnimations(0);
    w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    dialog.setOnDismissListener(
        x -> {
          cancel();
          if (editor != null) editor.dismiss();
          if (sortDialog != null) sortDialog.dismiss();
          if (m.dialog == dialog) m.dialog = null;
          if (m.providers.current == this) {
            m.providers.current = null;
            if (m.listView != null && m.grid && !m.gallery() && !m.isDestroyed())
              m.configureGrid(m.listView);
          }
        });
    dialog.show();
    m.systemBars(w);
    if (Build.VERSION.SDK_INT >= 34)
      Motion.predictive(dialog.getOnBackInvokedDispatcher(), () -> body, this::back);
    else if (Build.VERSION.SDK_INT >= 33)
      dialog.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0, this::back);
    load();
  }

  void configure() {
    grid.setNumColumns(tiles ? motion.columns(m.side.contentWidth()) : 1);
    notifyDataSetChanged();
  }

  void cancel() {
    generation++;
    m.ui.removeCallbacks(retry);
    if (signal != null) signal.cancel();
    if (job != null) job.cancel(true);
  }

  void header(Doc folder) {
    title.setText(folder.name);
    ((View) crumbs.getParent()).setVisibility(path.size() > 1 ? View.VISIBLE : View.GONE);
    crumbs.removeAllViews();
    for (int n = 0; n < path.size(); n++) {
      int pos = n;
      if (n > 0) m.put(crumbs, m.icon(ic_chevron_right, m.sub), 18, 18, 0);
      TextView link = m.put(crumbs, m.one(path.get(n).name, 13, m.onChip, true), WRAP, 38, 0);
      link.setMaxWidth(m.dp(185));
      m.pad(link, 12, 0);
      m.touch(link, n == path.size() - 1 ? m.chip : 0, 20, () -> jump(pos));
    }
    crumbs.post(() -> ((HorizontalScrollView) crumbs.getParent()).fullScroll(View.FOCUS_RIGHT));
  }

  void switchTo(Uri target) {
    if (target.equals(pendingTree)) return;
    if (target.equals(tree)) {
      if (pendingTree != null) {
        abandonSwitch();
      }
      return;
    }
    load(target);
  }

  void abandonSwitch() {
    cancel();
    finishSwitch();
    if (resumeLoading) load();
  }

  void finishSwitch() {
    pendingTree = null;
    panel.connected = tree;
    panel.highlight(tree);
    grid.setEnabled(true);
    sortButton.setEnabled(true);
    search.setEnabled(true);
    for (int i = 0; i < actions.getChildCount(); i++) actions.getChildAt(i).setEnabled(true);
    progress.setVisibility(View.INVISIBLE);
  }

  void load() {
    load(tree);
  }

  void load(Uri source) {
    if (dialog != m.dialog) return;
    cancel();
    int id = generation;
    boolean switching = !tree.equals(source);
    Doc folder =
        switching
            ? new Doc(DocumentsContract.getTreeDocumentId(source), m.providers.title(source))
            : here();
    Uri parent = DocumentsContract.buildDocumentUriUsingTree(source, folder.id);
    if (switching) {
      // Keep the old list visible but inert until the requested provider returns.
      if (pendingTree == null) resumeLoading = progress.getVisibility() == View.VISIBLE;
      pendingTree = source;
      panel.highlight(source);
      grid.setEnabled(false);
      sortButton.setEnabled(false);
      search.setEnabled(false);
      for (int i = 0; i < actions.getChildCount(); i++) actions.getChildAt(i).setEnabled(false);
    } else {
      if (pendingTree != null) finishSwitch();
      header(folder);
      status.setText("Opening folder…");
      actions.removeAllViews();
    }
    progress.setVisibility(View.VISIBLE);
    CancellationSignal stop = signal = new CancellationSignal();
    job =
        m.images.submit(
            () -> {
              ArrayList<Doc> next = new ArrayList<>();
              Doc metadata = null;
              try (Cursor c = resolver.query(parent, COLUMNS, null, null, null, stop)) {
                if (c != null && c.moveToFirst()) metadata = new Doc(c);
              } catch (Exception ignored) {
              }
              final Doc details = metadata;
              try (Cursor c =
                  resolver.query(
                      DocumentsContract.buildChildDocumentsUriUsingTree(source, folder.id),
                      COLUMNS,
                      null,
                      null,
                      null,
                      stop)) {
                Disk.check(c != null, "Folder unavailable");
                while (c.moveToNext()) {
                  stop.throwIfCanceled();
                  Doc doc = new Doc(c);
                  if (doc.id != null && doc.name != null) next.add(doc);
                }
                boolean loading = c.getExtras().getBoolean(DocumentsContract.EXTRA_LOADING);
                String error = c.getExtras().getString(DocumentsContract.EXTRA_ERROR);
                if (error != null) throw new IOException(error);
                m.ui.post(
                    () -> {
                      if (id != generation || dialog != m.dialog) return;
                      if (switching) {
                        tree = source;
                        path.clear();
                        path.add(folder);
                        displayed = null;
                        retries = 0;
                        entries.clear();
                        if (search.length() != 0) search.setText("");
                        actions.removeAllViews();
                        header(folder);
                        finishSwitch();
                        Motion.enter(grid, 0, m.dp(6));
                      }
                      if (details != null && details.name != null) {
                        folder.name = details.name;
                        folder.flags = details.flags;
                        title.setText(folder.name);
                        ((TextView) crumbs.getChildAt(crumbs.getChildCount() - 1))
                            .setText(folder.name);
                        if (path.size() == 1) m.providers.remember(tree, folder.name);
                      }
                      rememberPosition();
                      entries.clear();
                      entries.addAll(next);
                      sortAndFilter();
                      restorePosition(folder);
                      if (loading && retries++ < 12) {
                        status.setText("Syncing folder…");
                        m.ui.postDelayed(retry, Math.min(3000, 400 * retries));
                        return;
                      }
                      progress.setVisibility(View.INVISIBLE);
                      if (loading) status.setText("Still syncing · Tap refresh to retry");
                      writable =
                          m.checkUriPermission(
                                  parent,
                                  android.os.Process.myPid(),
                                  android.os.Process.myUid(),
                                  Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                              == android.content.pm.PackageManager.PERMISSION_GRANTED;
                      if (writable && (folder.flags & FLAG_DIR_SUPPORTS_CREATE) != 0) {
                        m.put(
                            actions,
                            m.pill(
                                ic_create_new_folder,
                                "New folder",
                                m.panel,
                                m.fg,
                                () -> name(null)),
                            0,
                            WRAP,
                            1);
                        m.gap(actions, 8);
                        m.put(
                            actions,
                            m.pill(
                                ic_upload_file,
                                "Upload",
                                m.chip,
                                m.onChip,
                                () -> m.providers.upload(parent)),
                            0,
                            WRAP,
                            1);
                      } else
                        m.hint(
                            actions,
                            writable
                                ? "Hold a file for more options"
                                : "Read only · Hold a file for more options");
                    });
              } catch (Exception e) {
                m.ui.post(
                    () -> {
                      if (id != generation || dialog != m.dialog) return;
                      if (switching) {
                        abandonSwitch();
                        m.toast("Couldn’t open this folder. Check the connection and try again.");
                        return;
                      }
                      progress.setVisibility(View.INVISIBLE);
                      status.setText(
                          "Couldn’t open this folder. Reconnect the drive or grant access to the"
                              + " folder.");
                      m.add(
                          actions,
                          m.pill(
                              ic_cloud,
                              "Manage folders",
                              m.chip,
                              m.onChip,
                              m.providers::locations));
                    });
              }
            });
  }

  void sorting() {
    if (sortDialog != null && sortDialog.isShowing()) return;
    m.getSystemService(android.view.inputmethod.InputMethodManager.class)
        .hideSoftInputFromWindow(search.getWindowToken(), 0);
    // Keep the folder dialog attached while its provider finishes loading.
    Dialog sheet = sortDialog = new Dialog(m, android.R.style.Theme_Material_NoActionBar);
    FrameLayout host = new FrameLayout(m);
    host.setOnClickListener(v -> sheet.cancel());
    ScrollView scroll = new ScrollView(m);
    LinearLayout box = m.col();
    m.pad(box, 18, 16);
    scroll.addView(box);
    LinearLayout header = m.add(box, m.row());
    m.put(header, m.label("Sort by", 21, m.fg, true), 0, WRAP, 1);
    m.button(header, ic_close, "Close", sheet::cancel);
    m.gap(box, 8);
    SearchControls.sortOptions(
        m,
        box,
        sort,
        sheet::dismiss,
        next -> {
          sort = next;
          m.prefs.edit().putInt("cloudSort", sort).apply();
          sortButton.setStateDescription(SORT[sort]);
          sortAndFilter();
          grid.setSelection(0);
        });
    if (SideSheet.landscape(m)) SideSheet.attach(m, host, scroll, m.panel);
    else {
      scroll.setBackground(m.shape(m.panel, 26));
      scroll.setClickable(true);
      FrameLayout.LayoutParams lp =
          new FrameLayout.LayoutParams(
              Math.min(m.dp(500), m.getResources().getDisplayMetrics().widthPixels - m.dp(24)),
              WRAP,
              Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
      lp.setMargins(0, m.dp(12), 0, m.dp(12));
      host.addView(scroll, lp);
      host.setOnApplyWindowInsetsListener(
          (v, insets) -> {
            android.graphics.Insets bars =
                insets.getInsets(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
          });
      Motion.enter(scroll, 0, m.dp(24));
    }
    sheet.setContentView(host);
    Window w = sheet.getWindow();
    w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
    w.setDecorFitsSystemWindows(false);
    w.setWindowAnimations(0);
    w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
    w.setDimAmount(.42f);
    sheet.setOnDismissListener(x -> sortDialog = null);
    sheet.show();
    m.systemBars(w);
  }

  void sortAndFilter() {
    Comparator<Doc> name = Comparator.comparing(x -> x.name, String.CASE_INSENSITIVE_ORDER);
    int field = sort % 4;
    Comparator<Doc> order = name;
    if (field == 1) order = Comparator.comparingLong((Doc x) -> x.time).reversed();
    if (field == 2) order = Comparator.comparingLong((Doc x) -> x.size).reversed();
    if (field == 3) order = Comparator.comparing(Doc::extension);
    if (sort >= 4) order = order.reversed();
    entries.sort(
        Comparator.comparingInt((Doc d) -> d.folder() ? 0 : 1)
            .thenComparingInt(d -> (field == 1 && d.time <= 0 || field == 2 && d.size < 0) ? 1 : 0)
            .thenComparing(order)
            .thenComparing(name));
    filter();
  }

  void filter() {
    String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
    visible.clear();
    for (Doc d : entries) if (d.name.toLowerCase(Locale.ROOT).contains(q)) visible.add(d);
    status.setText(
        (visible.isEmpty()
                ? (q.isEmpty() ? "Empty folder" : "No matches")
                : visible.size() == 1 ? "1 item" : visible.size() + " items")
            + "  ·  "
            + SORT[sort]);
    notifyDataSetChanged();
  }

  void enter(Doc d) {
    if (d.folder()) {
      rememberPosition();
      path.add(d);
      jump(path.size() - 1);
      Motion.enter(grid, m.dp(20), 0);
      return;
    }
    if (d.mime != null && d.mime.startsWith("image/")) {
      PhotoPreview.open(m, d.name, android.graphics.ImageDecoder.createSource(resolver, uri(d)));
      return;
    }
    external(d);
  }

  void external(Doc d) {
    try {
      String type = Documents.type(d.name, d.mime);
      if (Documents.office.containsValue(type)) {
        if (!Documents.launch(m, uri(d), type, null))
          m.toast("No compatible app found. Hold the file to save a copy.");
        return;
      }
      Intent view =
          new Intent(Intent.ACTION_VIEW)
              .setDataAndType(uri(d), d.mime == null ? "*/*" : d.mime)
              .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
      m.startActivity(view);
    } catch (Exception e) {
      m.toast("No viewer available. Hold the file to save a copy.");
    }
  }

  void options(View anchor, Doc d) {
    if (pendingTree != null || !visible.contains(d)) return;
    PopupMenu menu = new PopupMenu(m, anchor);
    menu.getMenu()
        .add(0, 1, 0, d.folder() ? "Open folder" : "Open")
        .setOnMenuItemClickListener(
            x -> {
              enter(d);
              return true;
            });
    if (d.mime != null && d.mime.startsWith("image/"))
      menu.getMenu()
          .add(0, 2, 0, "Open with…")
          .setOnMenuItemClickListener(
              x -> {
                external(d);
                return true;
              });
    if (!d.folder())
      menu.getMenu()
          .add(0, 3, 0, "Save a copy to…")
          .setOnMenuItemClickListener(
              x -> {
                Folders.choose(
                    m,
                    "Save a copy",
                    "Save here",
                    dest ->
                        m.job(
                            () -> {
                              try (InputStream in = resolver.openInputStream(uri(d))) {
                                Disk.check(in != null, "File unavailable");
                                Disk.write(in, Disk.unique(dest, d.name), Long.MAX_VALUE);
                              }
                              return "Saved " + d.name;
                            },
                            () -> m.openDir(dest)));
                return true;
              });
    if (writable && (d.flags & FLAG_SUPPORTS_RENAME) != 0)
      menu.getMenu()
          .add(0, 4, 0, "Rename")
          .setOnMenuItemClickListener(
              x -> {
                name(d);
                return true;
              });
    SideSheet.overflow(m, anchor, menu, d.name, m.panel, m.fg, m.chip);
  }

  void name(Doc d) {
    EditText input = new EditText(m);
    input.setSingleLine();
    input.setText(d == null ? "" : d.name);
    input.selectAll();
    Uri parent = uri(here());
    new AlertDialog.Builder(m)
        .setTitle(d == null ? "New folder" : "Rename")
        .setView(input)
        .setNegativeButton("Cancel", null)
        .setPositiveButton(
            d == null ? "Create" : "Rename",
            (a, i) -> {
              String value = input.getText().toString().trim();
              if (value.isEmpty()
                  || value.equals(".")
                  || value.equals("..")
                  || value.contains("/")
                  || value.contains("\\")) {
                m.toast("Choose a valid name");
                return;
              }
              m.job(
                  () -> {
                    Uri result =
                        d == null
                            ? DocumentsContract.createDocument(
                                resolver, parent, MIME_TYPE_DIR, value)
                            : DocumentsContract.renameDocument(resolver, uri(d), value);
                    Disk.check(result != null, "Provider declined the change");
                    return d == null ? "Folder created" : "Renamed";
                  },
                  this::load);
            })
        .show();
  }

  static String upload(ContentResolver resolver, Uri source, Uri parent) throws IOException {
    String name = "Upload";
    try (Cursor c = resolver.query(source, new String[] {COLUMN_DISPLAY_NAME}, null, null, null)) {
      if (c != null && c.moveToFirst() && !c.isNull(0)) name = c.getString(0);
    }
    String mime = resolver.getType(source);
    try (InputStream in = resolver.openInputStream(source)) {
      Disk.check(in != null, "Source unavailable");
      Uri dest =
          DocumentsContract.createDocument(
              resolver, parent, mime == null ? "application/octet-stream" : mime, name);
      Disk.check(dest != null, "Upload unavailable");
      try (OutputStream out = resolver.openOutputStream(dest, "w")) {
        Disk.check(out != null, "Cannot write here");
        Disk.pump(in, out, Long.MAX_VALUE);
      } catch (Exception error) {
        try {
          DocumentsContract.deleteDocument(resolver, dest);
        } catch (Exception ignored) {
        }
        throw error;
      }
    }
    return "Uploaded " + name;
  }

  public int getCount() {
    return visible.size();
  }

  public Doc getItem(int n) {
    return visible.get(n);
  }

  public long getItemId(int n) {
    return n;
  }

  public View getView(int n, View old, ViewGroup parent) {
    Doc doc = getItem(n);
    LinearLayout row = tiles ? m.col() : m.row();
    row.setTag(doc);
    row.setGravity(Gravity.CENTER);
    if (tiles) row.setClipToOutline(true);
    else m.pad(row, 14, 12);
    row.setBackground(m.shape(m.panel, 20));
    boolean folder = doc.folder();
    File file = new File(doc.name);
    int icon = folder ? ic_folder_fill : FileIcons.symbol(file, m.symbols[Disk.fileKind(file)]);
    int size = folder ? (tiles ? 72 : 44) : (tiles ? 64 : 42);
    boolean preview =
        !folder && (doc.flags & FLAG_SUPPORTS_THUMBNAIL) != 0;
    ImageView image = m.icon(icon, m.accent);
    if (tiles) {
      PreviewFrame header = m.add(row, new PreviewFrame(m, false));
      int edge = preview ? MATCH : m.dp(size);
      header.addView(image, new FrameLayout.LayoutParams(edge, edge, Gravity.CENTER));
      PreviewFrame.fit(image, preview, folder, m.dp(size));
    } else m.put(row, image, preview ? 64 : size, preview ? 48 : size, 0);
    if (folder) {
      m.organize.styleImage(image, 0, tiles);
    } else {
      image.setBackground(m.shape(m.chip, 14));
      m.pad(image, 8, 8);
    }
    if (preview) {
      Uri target = uri(doc);
      image.addOnLayoutChangeListener(
          (v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l == or - ol && b - t == ob - ot) return;
            android.util.Size request = PreviewFrame.target(r - l, b - t);
            image.setTag(request);
            m.thumbs.submit(
                () -> {
                  try {
                    android.graphics.Bitmap bitmap = resolver.loadThumbnail(target, request, null);
                    m.ui.post(
                        () -> {
                          if (bitmap != null && dialog == m.dialog && image.getTag() == request) {
                            image.clearColorFilter();
                            if (image.getParent() instanceof PreviewFrame)
                              image.setBackground(null);
                            image.setPadding(0, 0, 0, 0);
                            image.setClipToOutline(true);
                            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                            image.setImageBitmap(bitmap);
                          }
                        });
                  } catch (Exception | OutOfMemoryError ignored) {
                  }
                });
          });
    }
    m.gap(row, tiles ? 4 : folder ? 8 : 11);
    LinearLayout text = m.put(row, m.col(), tiles ? MATCH : 0, WRAP, tiles ? 0 : 1);
    if (tiles) text.setPadding(m.dp(6), 0, m.dp(6), m.dp(8));
    TextView label = m.add(text, m.one(doc.name, 15, m.fg, true));
    label.setEllipsize(TextUtils.TruncateAt.MIDDLE);
    String type = doc.folder() ? "Folder" : doc.size < 0 ? "File" : m.size(doc.size);
    TextView desc =
        m.add(
            text,
            m.one(
                type
                    + (doc.time > 0
                        ? " · "
                            + android.text.format.DateFormat.getMediumDateFormat(m)
                                .format(new Date(doc.time))
                        : ""),
                12,
                m.sub,
                false));
    if (tiles) {
      label.setGravity(Gravity.CENTER);
      desc.setGravity(Gravity.CENTER);
    } else {
      ImageView more = m.button(row, ic_more_vert, "Options for " + doc.name, () -> {});
      more.setFocusable(false);
      more.setOnClickListener(v -> options(v, doc));
    }
    return row;
  }
}
