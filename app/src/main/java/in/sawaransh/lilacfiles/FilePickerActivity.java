package in.sawaransh.lilacfiles;

import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.DocumentsContract;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.text.DateFormat;
import java.util.*;

/**
 * Full system file picker for ACTION_OPEN_DOCUMENT, ACTION_CREATE_DOCUMENT,
 * ACTION_OPEN_DOCUMENT_TREE, ACTION_GET_CONTENT, ACTION_PICK, and OI PICK_FILE/PICK_DIRECTORY.
 * Returns selected or created file(s) as content:// URIs granted through {@link Reader}.
 */
public final class FilePickerActivity extends Activity {
  @Override
  protected void attachBaseContext(Context base) {
    super.attachBaseContext(Locales.apply(base));
  }

  private File root, dir;
  private boolean allowMultiple, filterActive = true, dark;
  private boolean createMode, treeMode, openDocMode;
  private String[] mimeFilters = new String[0];
  private String query = "";
  private int sortMode = 0; // 0: name, 1: newest, 2: largest
  private int bg, panel, fg, sub, accent, onAccent, chip, line;

  private final ArrayList<File> items = new ArrayList<>();
  private final LinkedHashSet<File> selected = new LinkedHashSet<>();

  private TextView pathView, subtitleView, emptyView;
  private Button doneBtn;
  private EditText createNameInput;
  private LinearLayout chipsRow;
  private ListView listView;
  private PickerAdapter adapter;
  private DateFormat dateFmt;

  @Override
  protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    dateFmt = DateFormat.getDateInstance(DateFormat.MEDIUM, Locales.current(this));
    initPalette();

    Intent intent = getIntent();
    String action = intent != null && intent.getAction() != null ? intent.getAction() : "";
    createMode = Intent.ACTION_CREATE_DOCUMENT.equals(action);
    treeMode =
        Intent.ACTION_OPEN_DOCUMENT_TREE.equals(action)
            || "org.openintents.action.PICK_DIRECTORY".equals(action);
    openDocMode = Intent.ACTION_OPEN_DOCUMENT.equals(action);
    allowMultiple =
        !createMode
            && !treeMode
            && intent != null
            && intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false);
    mimeFilters = intent != null ? resolveMimeFilters(intent) : new String[0];
    filterActive = !createMode && !treeMode && mimeFilters.length > 0;

    try {
      root = Environment.getExternalStorageDirectory().getCanonicalFile();
    } catch (Exception e) {
      root = Environment.getExternalStorageDirectory().getAbsoluteFile();
    }
    if (savedInstanceState != null) {
      String savedPath = savedInstanceState.getString("dir");
      if (savedPath != null && new File(savedPath).isDirectory()) dir = new File(savedPath);
    }
    if (dir == null && intent != null) {
      dir = resolveInitialDir(intent);
    }
    if (dir == null) dir = root;

    setContentView(buildUi(intent));
    Window w = getWindow();
    if (w != null && w.getInsetsController() != null) {
      int light =
          WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
              | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
      w.getInsetsController().setSystemBarsAppearance(dark ? 0 : light, light);
    }
    if (Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager()) {
      showPermissionPrompt();
    } else {
      loadDir(dir);
    }
  }

  private File resolveInitialDir(Intent intent) {
    try {
      Uri initial = intent.getParcelableExtra(DocumentsContract.EXTRA_INITIAL_URI);
      if (initial != null && "com.android.externalstorage.documents".equals(initial.getAuthority())) {
        String id = DocumentsContract.getDocumentId(initial);
        if (id != null && id.startsWith("primary:")) {
          File candidate = new File(root, id.substring(8));
          if (candidate.isDirectory()) return candidate;
        }
      }
      Uri data = intent.getData();
      if (data != null && "file".equals(data.getScheme()) && data.getPath() != null) {
        File candidate = new File(data.getPath());
        if (candidate.isDirectory()) return candidate;
        if (candidate.getParentFile() != null && candidate.getParentFile().isDirectory()) {
          return candidate.getParentFile();
        }
      }
    } catch (Exception ignored) {
    }
    return null;
  }

  @Override
  protected void onResume() {
    super.onResume();
    if (Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager() && items.isEmpty()) {
      loadDir(dir);
    }
  }

  @Override
  protected void onSaveInstanceState(Bundle out) {
    super.onSaveInstanceState(out);
    if (dir != null) out.putString("dir", dir.getAbsolutePath());
  }

  @Override
  public void onBackPressed() {
    if (dir != null && root != null && !dir.equals(root)) {
      File parent = dir.getParentFile();
      if (parent != null && parent.getAbsolutePath().startsWith(root.getAbsolutePath())) {
        loadDir(parent);
        return;
      }
    }
    setResult(RESULT_CANCELED);
    super.onBackPressed();
  }

  private void initPalette() {
    SharedPreferences prefs = getSharedPreferences("lilac", 0);
    int mode = prefs.getInt("mode", 0);
    boolean sysDark =
        (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
            == Configuration.UI_MODE_NIGHT_YES;
    dark = mode == 0 ? sysDark : mode >= 2;
    boolean amoled = mode >= 3;
    if (amoled) {
      bg = Color.BLACK;
      panel = 0xFF141414;
      fg = 0xFFEEEEEE;
      sub = 0xFFBDBDBD;
      accent = mode == 4 ? 0xFFD8D8D8 : 0xFFD5BCED;
      onAccent = 0xFF161616;
      chip = 0xFF282828;
      line = 0xFF2C2C2C;
    } else if (dark) {
      bg = 0xFF17141D;
      panel = 0xFF231F2A;
      fg = 0xFFEDEAF3;
      sub = 0xFFC9C3D2;
      accent = 0xFFD5BCED;
      onAccent = 0xFF211931;
      chip = 0xFF332D3F;
      line = 0xFF363240;
    } else {
      bg = 0xFFFAF8FC;
      panel = 0xFFFFFFFF;
      fg = 0xFF201C29;
      sub = 0xFF625D6B;
      accent = 0xFF70538F;
      onAccent = 0xFFFFFFFF;
      chip = 0xFFE5DCF0;
      line = 0xFFE6E0E9;
    }
    Window w = getWindow();
    if (w != null) {
      w.setStatusBarColor(panel);
      w.setNavigationBarColor(bg);
    }
  }

  private int dp(int v) {
    return Math.round(v * getResources().getDisplayMetrics().density);
  }

  private View buildUi(Intent intent) {
    LinearLayout rootView = new LinearLayout(this);
    rootView.setOrientation(LinearLayout.VERTICAL);
    rootView.setBackgroundColor(bg);

    // Header
    LinearLayout header = new LinearLayout(this);
    header.setOrientation(LinearLayout.HORIZONTAL);
    header.setGravity(Gravity.CENTER_VERTICAL);
    header.setBackgroundColor(panel);
    header.setPadding(dp(8), dp(10), dp(12), dp(10));

    ImageButton closeBtn = new ImageButton(this);
    closeBtn.setImageResource(R.drawable.ic_arrow_back);
    closeBtn.setColorFilter(fg);
    closeBtn.setBackgroundColor(Color.TRANSPARENT);
    closeBtn.setContentDescription("Cancel");
    closeBtn.setOnClickListener(v -> onBackPressed());
    header.addView(closeBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));

    LinearLayout titleBox = new LinearLayout(this);
    titleBox.setOrientation(LinearLayout.VERTICAL);
    titleBox.setPadding(dp(8), 0, dp(8), 0);

    TextView title = new TextView(this);
    title.setText(
        createMode
            ? "Save file"
            : treeMode ? "Select folder" : allowMultiple ? "Select files" : "Select a file");
    title.setTextColor(fg);
    title.setTextSize(18);
    title.setTypeface(Typeface.DEFAULT_BOLD);
    titleBox.addView(title);

    subtitleView = new TextView(this);
    subtitleView.setTextColor(sub);
    subtitleView.setTextSize(12);
    subtitleView.setSingleLine(true);
    subtitleView.setEllipsize(TextUtils.TruncateAt.MIDDLE);
    titleBox.addView(subtitleView);

    header.addView(
        titleBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

    ImageButton sortBtn = new ImageButton(this);
    sortBtn.setImageResource(R.drawable.ic_sort);
    sortBtn.setColorFilter(fg);
    sortBtn.setBackgroundColor(Color.TRANSPARENT);
    sortBtn.setContentDescription("Sort");
    sortBtn.setOnClickListener(this::showSortMenu);
    header.addView(sortBtn, new LinearLayout.LayoutParams(dp(40), dp(40)));

    if (allowMultiple) {
      doneBtn = new Button(this);
      doneBtn.setText("Done");
      doneBtn.setAllCaps(false);
      doneBtn.setTextColor(onAccent);
      doneBtn.setBackground(pill(accent, dp(20)));
      doneBtn.setEnabled(false);
      doneBtn.setAlpha(0.5f);
      doneBtn.setPadding(dp(16), 0, dp(16), 0);
      doneBtn.setOnClickListener(v -> finishWithSelection(new ArrayList<>(selected)));
      LinearLayout.LayoutParams lp =
          new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36));
      lp.leftMargin = dp(6);
      header.addView(doneBtn, lp);
    }

    rootView.addView(header);

    // Search bar
    LinearLayout searchWrap = new LinearLayout(this);
    searchWrap.setOrientation(LinearLayout.HORIZONTAL);
    searchWrap.setBackgroundColor(panel);
    searchWrap.setPadding(dp(12), 0, dp(12), dp(8));

    EditText search = new EditText(this);
    search.setHint("Filter this folder…");
    search.setHintTextColor(sub);
    search.setTextColor(fg);
    search.setTextSize(14);
    search.setSingleLine(true);
    search.setBackground(pill(bg, dp(20)));
    search.setPadding(dp(16), dp(8), dp(16), dp(8));
    search.addTextChangedListener(
        new TextWatcher() {
          public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

          public void onTextChanged(CharSequence s, int start, int before, int count) {}

          public void afterTextChanged(Editable s) {
            query = s.toString().trim().toLowerCase(Locale.ROOT);
            refreshList();
          }
        });
    searchWrap.addView(
        search, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)));
    rootView.addView(searchWrap);

    // Quick location chips
    HorizontalScrollView chipScroll = new HorizontalScrollView(this);
    chipScroll.setHorizontalScrollBarEnabled(false);
    chipScroll.setBackgroundColor(panel);
    chipScroll.setPadding(dp(12), dp(2), dp(12), dp(10));

    chipsRow = new LinearLayout(this);
    chipsRow.setOrientation(LinearLayout.HORIZONTAL);
    chipScroll.addView(chipsRow);
    rootView.addView(chipScroll);
    rebuildChips();

    // Path bar
    pathView = new TextView(this);
    pathView.setTextColor(sub);
    pathView.setTextSize(12);
    pathView.setPadding(dp(16), dp(8), dp(16), dp(6));
    pathView.setSingleLine(true);
    pathView.setEllipsize(TextUtils.TruncateAt.START);
    rootView.addView(pathView);

    View divider = new View(this);
    divider.setBackgroundColor(line);
    rootView.addView(divider, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));

    // List + empty state
    FrameLayout content = new FrameLayout(this);
    listView = new ListView(this);
    listView.setDivider(null);
    listView.setDividerHeight(0);
    adapter = new PickerAdapter();
    listView.setAdapter(adapter);
    listView.setOnItemClickListener(
        (parent, view, position, id) -> onItemClick(items.get(position)));
    content.addView(listView);

    emptyView = new TextView(this);
    emptyView.setText(treeMode ? "No subfolders" : "No matching files in this folder");
    emptyView.setTextColor(sub);
    emptyView.setTextSize(14);
    emptyView.setGravity(Gravity.CENTER);
    emptyView.setVisibility(View.GONE);
    content.addView(emptyView);

    rootView.addView(
        content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

    if (createMode) {
      LinearLayout saveBar = new LinearLayout(this);
      saveBar.setOrientation(LinearLayout.HORIZONTAL);
      saveBar.setGravity(Gravity.CENTER_VERTICAL);
      saveBar.setBackgroundColor(panel);
      saveBar.setPadding(dp(14), dp(10), dp(14), dp(12));

      createNameInput = new EditText(this);
      String suggested = intent != null ? intent.getStringExtra(Intent.EXTRA_TITLE) : null;
      createNameInput.setText(suggested != null && !suggested.isEmpty() ? suggested : "file.bin");
      createNameInput.setSingleLine(true);
      createNameInput.setTextColor(fg);
      createNameInput.setHintTextColor(sub);
      createNameInput.setHint("File name");
      createNameInput.setTextSize(15);
      createNameInput.setBackground(pill(bg, dp(16)));
      createNameInput.setPadding(dp(14), dp(10), dp(14), dp(10));
      saveBar.addView(
          createNameInput, new LinearLayout.LayoutParams(0, dp(44), 1));

      Button saveBtn = new Button(this);
      saveBtn.setText("Save");
      saveBtn.setContentDescription("Save");
      saveBtn.setAllCaps(false);
      saveBtn.setTextColor(onAccent);
      saveBtn.setBackground(pill(accent, dp(22)));
      saveBtn.setPadding(dp(20), 0, dp(20), 0);
      saveBtn.setOnClickListener(v -> finishWithCreatedFile());
      LinearLayout.LayoutParams sLp =
          new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
      sLp.leftMargin = dp(10);
      saveBar.addView(saveBtn, sLp);
      rootView.addView(saveBar);
    } else if (treeMode) {
      LinearLayout treeBar = new LinearLayout(this);
      treeBar.setOrientation(LinearLayout.HORIZONTAL);
      treeBar.setGravity(Gravity.CENTER_VERTICAL);
      treeBar.setBackgroundColor(panel);
      treeBar.setPadding(dp(16), dp(10), dp(16), dp(12));

      Button pickFolderBtn = new Button(this);
      pickFolderBtn.setText("Use this folder");
      pickFolderBtn.setAllCaps(false);
      pickFolderBtn.setTextColor(onAccent);
      pickFolderBtn.setBackground(pill(accent, dp(22)));
      pickFolderBtn.setOnClickListener(v -> finishWithTreeFolder());
      treeBar.addView(
          pickFolderBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)));
      rootView.addView(treeBar);
    }

    return rootView;
  }

  private void rebuildChips() {
    chipsRow.removeAllViews();
    addChip("Internal", root, false);
    addChip(
        "Downloads",
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
        false);
    addChip(
        "Documents",
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
        false);
    addChip(
        "Pictures",
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
        false);
    addChip(
        "Music", Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), false);
    addChip(
        "Movies",
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
        false);
    if (!createMode && !treeMode && mimeFilters.length > 0) {
      addFilterChip();
    }
  }

  private void addChip(String label, File target, boolean active) {
    if (target == null || !target.exists()) return;
    TextView tv = new TextView(this);
    tv.setText(label);
    tv.setTextSize(13);
    tv.setTextColor(active ? onAccent : fg);
    tv.setBackground(pill(active ? accent : chip, dp(16)));
    tv.setPadding(dp(14), dp(6), dp(14), dp(6));
    tv.setOnClickListener(v -> loadDir(target));
    LinearLayout.LayoutParams lp =
        new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    lp.rightMargin = dp(8);
    chipsRow.addView(tv, lp);
  }

  private void addFilterChip() {
    TextView tv = new TextView(this);
    tv.setText(filterActive ? "Matching types" : "All files");
    tv.setTextSize(13);
    tv.setTextColor(filterActive ? onAccent : fg);
    tv.setBackground(pill(filterActive ? accent : chip, dp(16)));
    tv.setPadding(dp(14), dp(6), dp(14), dp(6));
    tv.setOnClickListener(
        v -> {
          filterActive = !filterActive;
          rebuildChips();
          refreshList();
        });
    LinearLayout.LayoutParams lp =
        new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    lp.rightMargin = dp(8);
    chipsRow.addView(tv, lp);
  }

  private GradientDrawable pill(int color, int radius) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(color);
    d.setCornerRadius(radius);
    return d;
  }

  private void showSortMenu(View anchor) {
    PopupMenu menu = new PopupMenu(this, anchor);
    menu.getMenu().add(0, 0, 0, "Name A–Z");
    menu.getMenu().add(0, 1, 1, "Newest first");
    menu.getMenu().add(0, 2, 2, "Largest first");
    menu.setOnMenuItemClickListener(
        item -> {
          sortMode = item.getItemId();
          refreshList();
          return true;
        });
    menu.show();
  }

  private void showPermissionPrompt() {
    new AlertDialog.Builder(this)
        .setTitle("Storage access needed")
        .setMessage("Allow Lilac Files to access your files so you can pick a document.")
        .setPositiveButton(
            "Allow",
            (d, w) -> {
              if (Build.VERSION.SDK_INT >= 30) {
                try {
                  Intent i = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                  i.setData(Uri.parse("package:" + getPackageName()));
                  startActivity(i);
                } catch (Exception e) {
                  startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                }
              }
            })
        .setNegativeButton("Cancel", (d, w) -> finish())
        .show();
  }

  private void loadDir(File target) {
    if (target == null || !target.isDirectory()) return;
    dir = target;
    String rel = target.getAbsolutePath();
    if (rel.startsWith(root.getAbsolutePath())) {
      rel = "Internal storage" + rel.substring(root.getAbsolutePath().length());
    }
    pathView.setText(rel);
    subtitleView.setText(
        filterActive && mimeFilters.length > 0
            ? TextUtils.join(", ", mimeFilters)
            : target.getName());
    refreshList();
  }

  private void refreshList() {
    items.clear();
    if (dir != null) {
      File[] files = dir.listFiles();
      if (files != null) {
        for (File f : files) {
          if (f.getName().startsWith(".")) continue;
          if (treeMode && !f.isDirectory()) continue;
          if (!query.isEmpty() && !f.getName().toLowerCase(Locale.ROOT).contains(query)) continue;
          if (f.isFile() && filterActive && mimeFilters.length > 0 && !matchesMime(f)) continue;
          items.add(f);
        }
      }
    }
    items.sort(
        (a, b) -> {
          if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
          if (sortMode == 1) return Long.compare(b.lastModified(), a.lastModified());
          if (sortMode == 2 && a.isFile() && b.isFile())
            return Long.compare(b.length(), a.length());
          return a.getName().compareToIgnoreCase(b.getName());
        });
    adapter.notifyDataSetChanged();
    emptyView.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
    updateDoneButton();
  }

  private void onItemClick(File f) {
    if (f.isDirectory()) {
      loadDir(f);
      return;
    }
    if (createMode) {
      if (createNameInput != null) createNameInput.setText(f.getName());
      return;
    }
    if (allowMultiple) {
      if (selected.contains(f)) selected.remove(f);
      else selected.add(f);
      adapter.notifyDataSetChanged();
      updateDoneButton();
    } else {
      ArrayList<File> one = new ArrayList<>();
      one.add(f);
      finishWithSelection(one);
    }
  }

  private void updateDoneButton() {
    if (doneBtn == null) return;
    int n = selected.size();
    doneBtn.setText(n > 0 ? "Done (" + n + ")" : "Done");
    doneBtn.setEnabled(n > 0);
    doneBtn.setAlpha(n > 0 ? 1f : 0.5f);
  }

  private void finishWithCreatedFile() {
    if (dir == null || createNameInput == null) return;
    String raw = createNameInput.getText().toString().trim();
    if (raw.isEmpty() || raw.contains("/") || raw.equals(".") || raw.equals("..")) {
      createNameInput.setError("Enter a valid file name");
      return;
    }
    try {
      File target = new File(dir, raw);
      if (!target.exists()) target.createNewFile();
      Uri uri = LilacDocumentsProvider.documentUri(target);
      Intent result = new Intent();
      result.setData(uri);
      result.addFlags(
          Intent.FLAG_GRANT_READ_URI_PERMISSION
              | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
              | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
      setResult(RESULT_OK, result);
      finish();
    } catch (Exception e) {
      Toast.makeText(this, "Cannot create file: " + e.getMessage(), Toast.LENGTH_SHORT).show();
    }
  }

  private void finishWithTreeFolder() {
    if (dir == null) {
      setResult(RESULT_CANCELED);
      finish();
      return;
    }
    Intent result = new Intent();
    String action = getIntent() != null ? getIntent().getAction() : "";
    if ("org.openintents.action.PICK_DIRECTORY".equals(action)) {
      result.setData(Uri.fromFile(dir));
    } else {
      Uri treeUri = LilacDocumentsProvider.treeUri(dir);
      result.setData(treeUri);
      result.addFlags(
          Intent.FLAG_GRANT_READ_URI_PERMISSION
              | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
              | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
              | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
    }
    setResult(RESULT_OK, result);
    finish();
  }

  private void finishWithSelection(ArrayList<File> files) {
    if (files.isEmpty()) {
      setResult(RESULT_CANCELED);
      finish();
      return;
    }
    try {
      Intent result = new Intent();
      int flags = Intent.FLAG_GRANT_READ_URI_PERMISSION;
      if (openDocMode) {
        flags |=
            Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION;
      }
      result.addFlags(flags);
      if (files.size() == 1) {
        File f = files.get(0);
        Uri uri = openDocMode ? LilacDocumentsProvider.documentUri(f) : Reader.grant(this, f);
        result.setData(uri);
      } else {
        ClipData clip = null;
        for (File f : files) {
          Uri uri = openDocMode ? LilacDocumentsProvider.documentUri(f) : Reader.grant(this, f);
          if (clip == null)
            clip = new ClipData("Files", new String[] {Reader.mime(f)}, new ClipData.Item(uri));
          else clip.addItem(new ClipData.Item(uri));
        }
        result.setClipData(clip);
        if (clip != null && clip.getItemCount() > 0) {
          result.setData(clip.getItemAt(0).getUri());
        }
      }
      setResult(RESULT_OK, result);
      finish();
    } catch (Exception e) {
      Toast.makeText(this, "Cannot share selected file: " + e.getMessage(), Toast.LENGTH_SHORT)
          .show();
    }
  }

  private static String[] resolveMimeFilters(Intent intent) {
    ArrayList<String> list = new ArrayList<>();
    String[] extra = intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES);
    if (extra != null) {
      for (String m : extra) {
        if (m != null && !m.isEmpty() && !"*/*".equals(m)) list.add(m.toLowerCase(Locale.ROOT));
      }
    }
    String type = intent.getType();
    if (list.isEmpty() && type != null && !type.isEmpty() && !"*/*".equals(type)) {
      list.add(type.toLowerCase(Locale.ROOT));
    }
    return list.toArray(new String[0]);
  }

  private boolean matchesMime(File f) {
    String mime = Reader.mime(f).toLowerCase(Locale.ROOT);
    for (String filter : mimeFilters) {
      if (filter.equals("*/*") || filter.equals(mime)) return true;
      if (filter.endsWith("/*")) {
        String prefix = filter.substring(0, filter.length() - 1);
        if (mime.startsWith(prefix)) return true;
      }
    }
    return false;
  }

  private static String humanSize(long bytes) {
    if (bytes < 1024) return bytes + " B";
    double kb = bytes / 1024.0;
    if (kb < 1024) return String.format(Locale.ROOT, "%.1f KB", kb);
    double mb = kb / 1024.0;
    if (mb < 1024) return String.format(Locale.ROOT, "%.1f MB", mb);
    return String.format(Locale.ROOT, "%.2f GB", mb / 1024.0);
  }

  private static final class Holder {
    ImageView icon;
    TextView name, meta;
    CheckBox check;
  }

  private final class PickerAdapter extends BaseAdapter {
    public int getCount() {
      return items.size();
    }

    public Object getItem(int position) {
      return items.get(position);
    }

    public long getItemId(int position) {
      return position;
    }

    public View getView(int position, View convertView, ViewGroup parent) {
      File f = items.get(position);
      LinearLayout row;
      Holder h;

      if (convertView instanceof LinearLayout && convertView.getTag() instanceof Holder) {
        row = (LinearLayout) convertView;
        h = (Holder) row.getTag();
      } else {
        row = new LinearLayout(FilePickerActivity.this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(10), dp(16), dp(10));

        h = new Holder();
        h.icon = new ImageView(FilePickerActivity.this);
        row.addView(h.icon, new LinearLayout.LayoutParams(dp(36), dp(36)));

        LinearLayout textBox = new LinearLayout(FilePickerActivity.this);
        textBox.setOrientation(LinearLayout.VERTICAL);
        textBox.setPadding(dp(14), 0, dp(8), 0);

        h.name = new TextView(FilePickerActivity.this);
        h.name.setTextColor(fg);
        h.name.setTextSize(15);
        h.name.setSingleLine(true);
        h.name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        textBox.addView(h.name);

        h.meta = new TextView(FilePickerActivity.this);
        h.meta.setTextColor(sub);
        h.meta.setTextSize(12);
        h.meta.setSingleLine(true);
        textBox.addView(h.meta);

        row.addView(
            textBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        h.check = new CheckBox(FilePickerActivity.this);
        h.check.setClickable(false);
        h.check.setFocusable(false);
        row.addView(h.check);

        row.setTag(h);
      }

      boolean isDir = f.isDirectory();
      h.icon.setImageResource(isDir ? R.drawable.ic_folder_fill : R.drawable.ic_description_fill);
      h.icon.setColorFilter(isDir ? accent : sub);
      h.name.setText(f.getName());
      if (isDir) {
        h.meta.setText("Folder · " + dateFmt.format(new Date(f.lastModified())));
      } else {
        h.meta.setText(humanSize(f.length()) + " · " + dateFmt.format(new Date(f.lastModified())));
      }
      boolean isSelected = selected.contains(f);
      h.check.setVisibility(allowMultiple && !isDir ? View.VISIBLE : View.GONE);
      h.check.setChecked(isSelected);
      row.setBackgroundColor(isSelected ? chip : Color.TRANSPARENT);
      return row;
    }
  }
}
