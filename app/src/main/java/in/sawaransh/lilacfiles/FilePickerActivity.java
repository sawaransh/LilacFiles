package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.DocumentsContract;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.io.File;
import java.text.DateFormat;
import java.util.*;

/**
 * Native Material 3 system file picker for ACTION_OPEN_DOCUMENT, ACTION_CREATE_DOCUMENT,
 * ACTION_OPEN_DOCUMENT_TREE, ACTION_GET_CONTENT, ACTION_PICK, and OI PICK_FILE/PICK_DIRECTORY.
 */
public final class FilePickerActivity extends Activity {
  @Override
  protected void attachBaseContext(Context base) {
    super.attachBaseContext(Locales.apply(base));
  }

  private File root, dir;
  private Map<File, Volumes.Drive> externalVolumes = Collections.emptyMap();
  private boolean allowMultiple, filterActive = true, dark, amoled;
  private boolean createMode, treeMode, openDocMode;
  private String[] mimeFilters = new String[0];
  private String query = "";
  private int sortMode = 0; // 0: name, 1: newest, 2: largest
  private int bg, panel, raised, fg, sub, accent, chip, onChip, onAccent, line;

  private final ArrayList<Entry> items = new ArrayList<>();
  private final LinkedHashSet<Entry> selected = new LinkedHashSet<>();

  private LinearLayout rootView, topChrome, chipsRow, crumbRow, bottomBar;
  private TextView subtitleView, emptyView, doneBtnText, pickerTitle;
  private LinearLayout doneBtn;
  private EditText createNameInput, search;
  private LinearLayout saveBtn;
  private UriPermission connection;
  private final ArrayList<CloudFolder.Doc> path = new ArrayList<>();
  private final ArrayList<Entry> remote = new ArrayList<>();
  private final java.util.concurrent.ExecutorService io = java.util.concurrent.Executors.newFixedThreadPool(2);
  private final java.util.concurrent.ExecutorService thumbPool =
      java.util.concurrent.Executors.newFixedThreadPool(
          3,
          r -> {
            Thread t = new Thread(r, "lilac-picker-thumb");
            t.setDaemon(true);
            return t;
          });
  final android.util.LruCache<String, android.graphics.Bitmap> thumbCache =
      new android.util.LruCache<String, android.graphics.Bitmap>(
          Math.max(4 << 20, Math.min(24 << 20, (int) (Runtime.getRuntime().maxMemory() / 12)))) {
        @Override
        protected int sizeOf(String key, android.graphics.Bitmap value) {
          return Math.max(1, value.getAllocationByteCount());
        }
      };
  private final Set<String> missingThumbs = Collections.synchronizedSet(new HashSet<>());
  private CancellationSignal pending;
  private String status;
  private boolean saving, suppressSearchWatch;

  private static final class Entry {
    final File file;
    final Uri uri;
    final CloudFolder.Doc doc;
    final String name, mime;
    final long size, time;
    final boolean folder, writable;

    Entry(File f) {
      file = f;
      uri = Uri.fromFile(f);
      doc = null;
      name = f.getName();
      folder = f.isDirectory();
      mime = folder ? DocumentsContract.Document.MIME_TYPE_DIR : Reader.mime(f);
      size = f.length();
      time = f.lastModified();
      writable = true;
    }

    Entry(UriPermission grant, CloudFolder.Doc d) {
      file = null;
      doc = d;
      uri = DocumentsContract.buildDocumentUriUsingTree(grant.getUri(), d.id);
      name = d.name;
      mime = d.mime == null ? "application/octet-stream" : d.mime;
      folder = d.folder();
      size = d.size;
      time = d.time;
      writable = grant.isWritePermission() && (d.flags & DocumentsContract.Document.FLAG_SUPPORTS_WRITE) != 0;
    }

    @Override public boolean equals(Object other) {
      return other instanceof Entry && uri.equals(((Entry) other).uri);
    }

    @Override public int hashCode() { return uri.hashCode(); }
  }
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
    if (dir == null && intent != null) dir = resolveInitialDir(intent);
    if (dir == null) dir = root;

    setContentView(buildUi(intent));
    applySystemBars();

    if (Build.VERSION.SDK_INT >= 33) {
      getOnBackInvokedDispatcher()
          .registerOnBackInvokedCallback(
              android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::handleBack);
    }

    if (Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager()) {
      UriPermission grant = connections().stream().findFirst().orElse(null);
      if (grant == null) showPermissionPrompt();
      else connect(grant, title(grant.getUri()));
    } else {
      loadDir(dir, 0);
    }

    if (Motion.enabled()) {
      rootView.addOnLayoutChangeListener(
          new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(
                View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
              v.removeOnLayoutChangeListener(this);
              Motion.enter(v, 0, dp(20));
            }
          });
    }
  }

  private void applySystemBars() {
    Window w = getWindow();
    if (w == null) return;
    w.setDecorFitsSystemWindows(false);
    w.setStatusBarColor(Color.TRANSPARENT);
    w.setNavigationBarColor(Color.TRANSPARENT);
    w.setNavigationBarContrastEnforced(false);
    w.setBackgroundDrawable(new ColorDrawable(bg));
    WindowInsetsController ic = w.getInsetsController();
    if (ic != null) {
      int light =
          WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
              | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
      ic.setSystemBarsAppearance(dark ? 0 : light, light);
    }
  }

  private File resolveInitialDir(Intent intent) {
    try {
      Uri initial = intent.getParcelableExtra(DocumentsContract.EXTRA_INITIAL_URI);
      if (initial != null
          && ("com.android.externalstorage.documents".equals(initial.getAuthority())
              || LilacDocumentsProvider.AUTHORITY.equals(initial.getAuthority()))) {
        String id = DocumentsContract.getDocumentId(initial);
        if (id != null && id.startsWith("primary:")) {
          File candidate = new File(root, id.substring(8));
          if (candidate.isDirectory()) return candidate.getCanonicalFile();
        }
      }
      Uri data = intent.getData();
      if (data != null && "file".equals(data.getScheme()) && data.getPath() != null) {
        File candidate = new File(data.getPath());
        if (candidate.isDirectory()) return candidate.getCanonicalFile();
        if (candidate.getParentFile() != null && candidate.getParentFile().isDirectory()) {
          return candidate.getParentFile().getCanonicalFile();
        }
      }
    } catch (Exception ignored) {
    }
    return null;
  }

  @Override
  protected void onResume() {
    super.onResume();
    externalVolumes = Volumes.discover(this);
    if (Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager() && connection == null && items.isEmpty()) {
      loadDir(dir, 0);
    }
  }

  @Override
  protected void onSaveInstanceState(Bundle out) {
    super.onSaveInstanceState(out);
    if (dir != null) out.putString("dir", dir.getAbsolutePath());
  }

  @Override
  public void onBackPressed() {
    handleBack();
  }

  private File activeVolumeRoot() {
    if (dir == null || root == null) return root;
    File found = Volumes.rootFor(root, externalVolumes.keySet(), dir);
    return found != null ? found : root;
  }

  private void handleBack() {
    if (saving) return;
    if (connection != null) {
      if (path.size() > 1) goBackTo(path.size() - 2);
      else if (Environment.isExternalStorageManager()) loadDir(dir, -1);
      else finish();
      return;
    }
    File volRoot = activeVolumeRoot();
    if (dir != null && volRoot != null && !dir.equals(volRoot)) {
      File parent = dir.getParentFile();
      if (parent != null && parent.getAbsolutePath().startsWith(volRoot.getAbsolutePath())) {
        loadDir(parent, -1);
        return;
      }
    }
    setResult(RESULT_CANCELED);
    finish();
  }

  private static int blend(int a, int b, float t) {
    return Color.rgb(
        (int) (Color.red(a) * (1 - t) + Color.red(b) * t),
        (int) (Color.green(a) * (1 - t) + Color.green(b) * t),
        (int) (Color.blue(a) * (1 - t) + Color.blue(b) * t));
  }

  private void initPalette() {
    SharedPreferences prefs = getSharedPreferences("lilac", 0);
    int mode = prefs.getInt("mode", 0);
    boolean sysDark =
        (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
            == Configuration.UI_MODE_NIGHT_YES;
    dark = mode == 0 ? sysDark : mode >= 2;
    amoled = mode >= 3;
    boolean dyn = mode != 4 && prefs.getBoolean("dyn", false);
    int accentIdx =
        Math.max(0, Math.min(Main.ACCENT_NAMES.length - 1, prefs.getInt("accentColor", 0)));

    bg = dark ? 0xff17141d : 0xfffaf8fc;
    fg = dark ? 0xffedeaf3 : 0xff201c29;
    sub = dark ? 0xffc9c3d2 : 0xff625d6b;
    accent = dark ? Main.ACCENTS_DARK[accentIdx] : Main.ACCENTS_LIGHT[accentIdx];
    if (dyn) {
      bg =
          getColor(
              dark ? android.R.color.system_neutral1_900 : android.R.color.system_neutral1_10);
      bg =
          blend(
              bg,
              dark ? Color.BLACK : getColor(android.R.color.system_accent1_100),
              dark ? .33f : .15f);
      accent =
          getColor(dark ? android.R.color.system_accent1_200 : android.R.color.system_accent1_600);
      fg =
          getColor(
              dark ? android.R.color.system_neutral1_100 : android.R.color.system_neutral1_900);
      sub =
          getColor(
              dark ? android.R.color.system_neutral2_200 : android.R.color.system_neutral2_700);
    }
    if (amoled) {
      bg = Color.BLACK;
      fg = 0xffeeeeee;
      sub = 0xffbdbdbd;
    }
    if (mode == 4) accent = 0xffd8d8d8;
    panel = dark ? blend(bg, fg, .065f) : Color.WHITE;
    raised = amoled ? 0xff1a1a1a : blend(bg, accent, dark ? .12f : .07f);
    line = blend(bg, fg, .14f);
    chip = amoled ? 0xff343434 : blend(bg, accent, dark ? .25f : .19f);
    onChip = amoled ? fg : blend(fg, accent, .38f);
    onAccent =
        amoled
            ? 0xff161616
            : dark ? (dyn ? 0xff161616 : Main.ON_ACCENTS_DARK[accentIdx]) : Color.WHITE;
  }

  private int dp(int v) {
    return Math.round(v * getResources().getDisplayMetrics().density);
  }

  private GradientDrawable shape(int color, int radiusDp) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(color);
    d.setCornerRadius(dp(radiusDp));
    return d;
  }

  private void touch(View v, int color, int radiusDp, Runnable click) {
    v.setBackground(
        new RippleDrawable(
            ColorStateList.valueOf(dark ? 0x30ffffff : 0x20000000),
            shape(color, radiusDp),
            shape(Color.WHITE, radiusDp)));
    v.setOnClickListener(x -> click.run());
  }

  private TextView makeLabel(String text, float sp, int color, boolean medium) {
    TextView tv = new TextView(this);
    tv.setText(text);
    tv.setTextSize(sp);
    tv.setTextColor(color);
    tv.setSingleLine(true);
    tv.setEllipsize(TextUtils.TruncateAt.END);
    tv.setIncludeFontPadding(false);
    tv.setTypeface(Typeface.create(Typeface.SANS_SERIF, medium ? 550 : 400, false));
    return tv;
  }

  private ImageView makeIcon(int res, int tint) {
    ImageView iv = new ImageView(this);
    iv.setImageResource(res);
    iv.setColorFilter(tint);
    iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
    return iv;
  }

  private View buildUi(Intent intent) {
    rootView = new LinearLayout(this);
    rootView.setOrientation(LinearLayout.VERTICAL);
    rootView.setBackgroundColor(bg);

    // Top chrome (padded cleanly below status bar & display cutout via insets)
    topChrome = new LinearLayout(this);
    topChrome.setOrientation(LinearLayout.VERTICAL);
    topChrome.setPadding(dp(14), dp(8), dp(14), dp(6));

    // Header row
    LinearLayout header = new LinearLayout(this);
    header.setOrientation(LinearLayout.HORIZONTAL);
    header.setGravity(Gravity.CENTER_VERTICAL);

    ImageView backBtn = makeIcon(ic_arrow_back, fg);
    backBtn.setPadding(dp(10), dp(10), dp(10), dp(10));
    backBtn.setContentDescription("Back");
    touch(backBtn, panel, 21, this::handleBack);
    Motion.press(backBtn, .9f);
    header.addView(backBtn, new LinearLayout.LayoutParams(dp(42), dp(42)));

    LinearLayout titleBox = new LinearLayout(this);
    titleBox.setOrientation(LinearLayout.VERTICAL);
    titleBox.setPadding(dp(12), 0, dp(8), 0);

    TextView title =
        makeLabel(
            createMode
                ? "Save file"
                : treeMode ? "Select folder" : allowMultiple ? "Select files" : "Select a file",
            20,
            fg,
            true);
    titleBox.addView(title);
    pickerTitle = title;

    subtitleView = makeLabel("", 12, sub, false);
    subtitleView.setEllipsize(TextUtils.TruncateAt.MIDDLE);
    subtitleView.setPadding(0, dp(2), 0, 0);
    titleBox.addView(subtitleView);

    header.addView(
        titleBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

    ImageView sortBtn = makeIcon(ic_sort, fg);
    sortBtn.setPadding(dp(10), dp(10), dp(10), dp(10));
    sortBtn.setContentDescription("Sort");
    touch(sortBtn, panel, 21, () -> showSortMenu(sortBtn));
    Motion.press(sortBtn, .9f);
    header.addView(sortBtn, new LinearLayout.LayoutParams(dp(42), dp(42)));

    if (allowMultiple) {
      doneBtn = new LinearLayout(this);
      doneBtn.setOrientation(LinearLayout.HORIZONTAL);
      doneBtn.setGravity(Gravity.CENTER);
      doneBtn.setPadding(dp(16), dp(9), dp(16), dp(9));
      doneBtnText = makeLabel("Done", 14, onAccent, true);
      doneBtn.addView(doneBtnText);
      touch(doneBtn, accent, 20, () -> finishWithSelection(new ArrayList<>(selected)));
      Motion.press(doneBtn, .95f);
      doneBtn.setEnabled(false);
      doneBtn.setAlpha(0.45f);
      LinearLayout.LayoutParams dlp =
          new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
      dlp.setMarginStart(dp(8));
      header.addView(doneBtn, dlp);
    }

    topChrome.addView(header);

    // Search bar
    LinearLayout searchWrap = new LinearLayout(this);
    searchWrap.setOrientation(LinearLayout.HORIZONTAL);
    searchWrap.setGravity(Gravity.CENTER_VERTICAL);
    searchWrap.setBackground(shape(panel, 22));
    searchWrap.setPadding(dp(14), 0, dp(8), 0);
    LinearLayout.LayoutParams slp =
        new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
    slp.topMargin = dp(10);

    ImageView searchIc = makeIcon(ic_search, sub);
    searchWrap.addView(searchIc, new LinearLayout.LayoutParams(dp(19), dp(19)));

    search = new EditText(this);
    search.setHint("Filter this folder…");
    search.setHintTextColor(sub);
    search.setTextColor(fg);
    search.setTextSize(14);
    search.setSingleLine(true);
    search.setBackground(null);
    search.setPadding(dp(10), 0, dp(8), 0);
    searchWrap.addView(search, new LinearLayout.LayoutParams(0, dp(44), 1));

    ImageView clearSearch = makeIcon(ic_close, sub);
    clearSearch.setPadding(dp(6), dp(6), dp(6), dp(6));
    clearSearch.setVisibility(View.GONE);
    touch(clearSearch, 0, 16, () -> search.setText(""));
    searchWrap.addView(clearSearch, new LinearLayout.LayoutParams(dp(32), dp(32)));

    search.addTextChangedListener(
        new TextWatcher() {
          public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

          public void onTextChanged(CharSequence s, int start, int before, int count) {}

          public void afterTextChanged(Editable s) {
            query = s.toString().trim().toLowerCase(Locale.ROOT);
            clearSearch.setVisibility(query.isEmpty() ? View.GONE : View.VISIBLE);
            if (!suppressSearchWatch) refreshList(0);
          }
        });
    topChrome.addView(searchWrap, slp);

    // Quick location chips
    HorizontalScrollView chipScroll = new HorizontalScrollView(this);
    chipScroll.setHorizontalScrollBarEnabled(false);
    LinearLayout.LayoutParams clp =
        new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    clp.topMargin = dp(10);
    chipsRow = new LinearLayout(this);
    chipsRow.setOrientation(LinearLayout.HORIZONTAL);
    chipScroll.addView(chipsRow);
    topChrome.addView(chipScroll, clp);

    // Interactive Breadcrumb trail
    HorizontalScrollView crumbScroll = new HorizontalScrollView(this);
    crumbScroll.setHorizontalScrollBarEnabled(false);
    LinearLayout.LayoutParams blp =
        new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    blp.topMargin = dp(8);
    crumbRow = new LinearLayout(this);
    crumbRow.setOrientation(LinearLayout.HORIZONTAL);
    crumbRow.setGravity(Gravity.CENTER_VERTICAL);
    crumbScroll.addView(crumbRow);
    topChrome.addView(crumbScroll, blp);

    rootView.addView(topChrome);

    // File list + empty state
    FrameLayout content = new FrameLayout(this);
    listView = new ListView(this);
    listView.setDivider(new ColorDrawable(0));
    listView.setDividerHeight(dp(6));
    listView.setSelector(new ColorDrawable(0));
    listView.setClipToPadding(false);
    listView.setPadding(dp(14), dp(4), dp(14), dp(18));
    adapter = new PickerAdapter();
    listView.setAdapter(adapter);
    listView.setOnItemClickListener(
        (parent, view, position, id) -> onItemClick(items.get(position)));
    content.addView(listView);

    emptyView = makeLabel(treeMode ? "No subfolders" : "No matching files", 14, sub, false);
    emptyView.setGravity(Gravity.CENTER);
    emptyView.setVisibility(View.GONE);
    content.addView(
        emptyView,
        new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

    rootView.addView(
        content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

    // Optional bottom action bar (Save file / Select folder)
    if (createMode) {
      bottomBar = new LinearLayout(this);
      bottomBar.setOrientation(LinearLayout.HORIZONTAL);
      bottomBar.setGravity(Gravity.CENTER_VERTICAL);
      bottomBar.setBackgroundColor(panel);
      bottomBar.setElevation(dp(6));
      bottomBar.setPadding(dp(14), dp(12), dp(14), dp(12));

      createNameInput = new EditText(this);
      String suggested = intent != null ? intent.getStringExtra(Intent.EXTRA_TITLE) : null;
      createNameInput.setText(suggested != null && !suggested.isEmpty() ? suggested : "file.bin");
      createNameInput.setSingleLine(true);
      createNameInput.setTextColor(fg);
      createNameInput.setHintTextColor(sub);
      createNameInput.setHint("File name");
      createNameInput.setTextSize(15);
      createNameInput.setBackground(shape(raised, 16));
      createNameInput.setPadding(dp(14), dp(10), dp(14), dp(10));
      createNameInput.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
      createNameInput.setOnEditorActionListener(
          (v, a, e) -> {
            finishWithCreatedFile();
            return true;
          });
      bottomBar.addView(createNameInput, new LinearLayout.LayoutParams(0, dp(46), 1));

      saveBtn = new LinearLayout(this);
      saveBtn.setOrientation(LinearLayout.HORIZONTAL);
      saveBtn.setGravity(Gravity.CENTER);
      saveBtn.setPadding(dp(20), dp(10), dp(20), dp(10));
      saveBtn.setContentDescription("Save");
      saveBtn.addView(makeLabel("Save", 14, onAccent, true));
      touch(saveBtn, accent, 23, this::finishWithCreatedFile);
      Motion.press(saveBtn, .95f);
      LinearLayout.LayoutParams sLp =
          new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(46));
      sLp.setMarginStart(dp(10));
      bottomBar.addView(saveBtn, sLp);
      rootView.addView(bottomBar);
    } else if (treeMode) {
      bottomBar = new LinearLayout(this);
      bottomBar.setOrientation(LinearLayout.HORIZONTAL);
      bottomBar.setGravity(Gravity.CENTER_VERTICAL);
      bottomBar.setBackgroundColor(panel);
      bottomBar.setElevation(dp(6));
      bottomBar.setPadding(dp(16), dp(12), dp(16), dp(12));

      LinearLayout pickFolderBtn = new LinearLayout(this);
      pickFolderBtn.setOrientation(LinearLayout.HORIZONTAL);
      pickFolderBtn.setGravity(Gravity.CENTER);
      pickFolderBtn.setContentDescription("Use this folder");
      ImageView checkIc = makeIcon(ic_check, onAccent);
      pickFolderBtn.addView(checkIc, new LinearLayout.LayoutParams(dp(19), dp(19)));
      Space sp = new Space(this);
      pickFolderBtn.addView(sp, new LinearLayout.LayoutParams(dp(8), dp(1)));
      pickFolderBtn.addView(makeLabel("Use this folder", 15, onAccent, true));
      touch(pickFolderBtn, accent, 24, this::finishWithTreeFolder);
      Motion.press(pickFolderBtn, .96f);
      bottomBar.addView(
          pickFolderBtn,
          new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));
      rootView.addView(bottomBar);
    }

    // Proper edge-to-edge WindowInsets so nothing ever overlaps status bar, cutout, or nav bar
    rootView.setOnApplyWindowInsetsListener(
        (v, insets) -> {
          Insets safe =
              insets.getInsets(
                  WindowInsets.Type.systemBars()
                      | WindowInsets.Type.displayCutout()
                      | WindowInsets.Type.ime());
          topChrome.setPadding(
              safe.left + dp(14), safe.top + dp(8), safe.right + dp(14), dp(6));
          if (bottomBar != null) {
            bottomBar.setPadding(
                safe.left + dp(14), dp(12), safe.right + dp(14), safe.bottom + dp(12));
            listView.setPadding(safe.left + dp(14), dp(4), safe.right + dp(14), dp(12));
          } else {
            listView.setPadding(
                safe.left + dp(14), dp(4), safe.right + dp(14), safe.bottom + dp(18));
          }
          return insets;
        });

    rebuildChips();
    return rootView;
  }

  private List<UriPermission> connections() {
    ArrayList<UriPermission> grants = new ArrayList<>();
    if (getIntent().getBooleanExtra(Intent.EXTRA_LOCAL_ONLY, false)) return grants;
    for (UriPermission grant : getContentResolver().getPersistedUriPermissions())
      if (grant.isReadPermission() && DocumentsContract.isTreeUri(grant.getUri())
          && !LilacDocumentsProvider.AUTHORITY.equals(grant.getUri().getAuthority())) grants.add(grant);
    return grants;
  }

  private String title(Uri tree) {
    SharedPreferences prefs = getSharedPreferences("lilac", 0);
    String label = prefs.getString("shortcutName:tree:" + tree, prefs.getString("tree:" + tree, ""));
    if (!label.trim().isEmpty()) return label;
    android.content.pm.ProviderInfo info = getPackageManager().resolveContentProvider(tree.getAuthority(), 0);
    return info == null ? tree.getAuthority() : info.loadLabel(getPackageManager()).toString();
  }

  private void connect(UriPermission grant, String label) {
    if (saving) return;
    connection = grant;
    path.clear();
    path.add(new CloudFolder.Doc(DocumentsContract.getTreeDocumentId(grant.getUri()), label));
    loadConnected(0);
  }

  private void goBackTo(int index) {
    if (saving) return;
    path.subList(index + 1, path.size()).clear();
    loadConnected(-1);
  }

  private Uri currentDocument() {
    return DocumentsContract.buildDocumentUriUsingTree(connection.getUri(), path.get(path.size()-1).id);
  }

  private void cancelLoad() {
    if (pending != null) pending.cancel();
    pending = null;
  }

  @Override protected void onDestroy() {
    cancelLoad();
    io.shutdownNow();
    thumbPool.shutdownNow();
    thumbCache.evictAll();
    super.onDestroy();
  }

  private void clearSearchQuietly() {
    query = "";
    if (search != null && search.getText().length() > 0) {
      suppressSearchWatch = true;
      search.setText("");
      suppressSearchWatch = false;
    }
  }

  private void loadConnected(int direction) {
    cancelLoad();
    remote.clear();
    status = "Loading…";
    clearSearchQuietly();
    subtitleView.setText(createMode && !connection.isWritePermission() ? "Read only" : path.get(path.size()-1).name);
    updateSave();
    rebuildChips();
    rebuildBreadcrumbs();
    refreshList(direction);
    pending = new CancellationSignal();
    queryConnected(connection, currentDocument(), pending, 0);
  }

  private void queryConnected(UriPermission grant, Uri parent, CancellationSignal signal, int attempt) {
    if (signal != pending || isFinishing()) return;
    io.execute(() -> {
      ArrayList<Entry> rows = new ArrayList<>();
      Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(parent, DocumentsContract.getDocumentId(parent));
      try (android.database.Cursor c = getContentResolver().query(children, CloudFolder.COLUMNS, null, null, null, signal)) {
        if (c == null) throw new java.io.IOException();
        while (c.moveToNext()) {
          signal.throwIfCanceled();
          CloudFolder.Doc doc = new CloudFolder.Doc(c);
          if (doc.id != null && doc.name != null) rows.add(new Entry(grant, doc));
        }
        boolean loading = c.getExtras().getBoolean(DocumentsContract.EXTRA_LOADING);
        String error = c.getExtras().getString(DocumentsContract.EXTRA_ERROR);
        runOnUiThread(() -> {
          if (signal != pending) return;
          remote.clear();
          remote.addAll(rows);
          status = error;
          if (loading && attempt < 30) {
            status = "Loading…";
            listView.postDelayed(() -> queryConnected(grant, parent, signal, attempt+1), 1000);
          } else if (loading) status = "Still loading. Tap the folder name to retry.";
          refreshList(0);
        });
      } catch (Exception e) {
        runOnUiThread(() -> {
          if (signal != pending) return;
          status = "Folder unavailable. Check access and try again.";
          refreshList(0);
        });
      }
    });
  }

  private void updateSave() {
    if (saveBtn == null) return;
    boolean enabled = !saving && (connection == null || connection.isWritePermission());
    saveBtn.setEnabled(enabled);
    saveBtn.setAlpha(enabled ? 1f : .45f);
  }

  private void createConnected(String name) {
    if (saving || !connection.isWritePermission()) return;
    Uri parent = currentDocument();
    String type = getIntent().getType();
    String mime = type == null || type.contains("*") ? "application/octet-stream" : type;
    saving = true;
    updateSave();
    subtitleView.setText("Creating file…");
    io.execute(() -> {
      try {
        Uri created = DocumentsContract.createDocument(getContentResolver(), parent, mime, name);
        if (created == null) throw new java.io.IOException();
        Uri link = Reader.proxy(this, created, name, -1, mime, true);
        runOnUiThread(() -> {
          if (isDestroyed()) return;
          setResult(RESULT_OK, new Intent().setData(link).addFlags(
              Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION));
          finish();
        });
      } catch (Exception e) {
        runOnUiThread(() -> {
          if (isDestroyed()) return;
          saving = false;
          updateSave();
          subtitleView.setText(path.get(path.size()-1).name);
          createNameInput.setError("Cannot create file in this folder");
        });
      }
    });
  }

  private void rebuildChips() {
    chipsRow.removeAllViews();
    if (externalVolumes.isEmpty()) externalVolumes = Volumes.discover(this);
    for (UriPermission grant : connections()) {
      Uri tree = grant.getUri();
      String label = title(tree);
      boolean active = connection != null && tree.equals(connection.getUri());
      int icon = Shortcut.connectedIcon(getSharedPreferences("lilac", 0), tree);
      addChipView(label, active, icon, () -> connect(grant, label));
    }
    addChip("Internal", root);
    for (Volumes.Drive d : externalVolumes.values()) {
      if (d.root != null) addChip(d.name, d.root);
    }
    addChip(
        "Downloads",
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS));
    File dcim = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM);
    if (dcim != null) addChip("Camera", new File(dcim, "Camera"));
    File pics = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES);
    File shots = pics != null && new File(pics, "Screenshots").isDirectory()
        ? new File(pics, "Screenshots")
        : dcim != null ? new File(dcim, "Screenshots") : null;
    if (shots != null) addChip("Screenshots", shots);
    addChip(
        "Documents",
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS));
    addChip("Pictures", pics);
    addChip("Music", Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC));
    addChip("Movies", Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES));
    if (!createMode && !treeMode && mimeFilters.length > 0) {
      addFilterChip();
    }
  }

  private void addChip(String label, File rawTarget) {
    if (rawTarget == null || !rawTarget.exists()) return;
    File target;
    try {
      target = rawTarget.getCanonicalFile();
    } catch (Exception e) {
      target = rawTarget;
    }
    boolean active =
        connection == null && dir != null
            && (dir.equals(target)
                || ((target.equals(root) || externalVolumes.containsKey(target))
                    && target.equals(activeVolumeRoot())
                    && !externalVolumes.isEmpty()));
    File dest = target;
    addChipView(label, active, 0, () -> {
      if (connection != null || !dest.equals(dir)) loadDir(dest, 0);
    });
  }

  private void addChipView(String label, boolean active, int icon, Runnable click) {
    TextView tv = makeLabel(label, 13, active ? onChip : sub, active);
    tv.setPadding(dp(14), dp(8), dp(14), dp(8));
    if (icon != 0) {
      android.graphics.drawable.Drawable d = getDrawable(icon).mutate();
      d.setBounds(0, 0, dp(16), dp(16));
      d.setTint(active ? onChip : sub);
      tv.setCompoundDrawablePadding(dp(6));
      tv.setCompoundDrawablesRelative(d, null, null, null);
    }
    touch(tv, active ? chip : panel, 18, click);
    Motion.press(tv, .95f);
    LinearLayout.LayoutParams lp =
        new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    lp.setMarginEnd(dp(8));
    chipsRow.addView(tv, lp);
  }

  private void addFilterChip() {
    TextView tv =
        makeLabel(
            filterActive ? "Matching types" : "All files",
            13,
            filterActive ? onAccent : sub,
            true);
    tv.setPadding(dp(14), dp(8), dp(14), dp(8));
    touch(
        tv,
        filterActive ? accent : panel,
        18,
        () -> {
          filterActive = !filterActive;
          rebuildChips();
          refreshList(0);
        });
    Motion.press(tv, .95f);
    LinearLayout.LayoutParams lp =
        new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    lp.setMarginEnd(dp(8));
    chipsRow.addView(tv, lp);
  }

  private void rebuildBreadcrumbs() {
    crumbRow.removeAllViews();
    if (connection != null) {
      for (int i = 0; i < path.size(); i++) {
        int index = i;
        if (i > 0) crumbRow.addView(makeIcon(ic_chevron_right, sub), dp(14), dp(14));
        addCrumb(path.get(i).name, i == path.size()-1, () -> goBackTo(index));
      }
    } else {
    if (dir == null || root == null) return;
    File volRoot = activeVolumeRoot();
    Volumes.Drive ext = externalVolumes.get(volRoot);
    String rootTitle = ext != null ? ext.name : "Internal storage";
    addCrumb(rootTitle, dir.equals(volRoot), () -> {
      if (!dir.equals(volRoot)) loadDir(volRoot, -1);
    });
    if (!dir.equals(volRoot) && dir.getAbsolutePath().startsWith(volRoot.getAbsolutePath())) {
      ArrayList<File> chain = new ArrayList<>();
      for (File cur = dir; cur != null && !cur.equals(volRoot); cur = cur.getParentFile()) {
        chain.add(cur);
      }
      Collections.reverse(chain);
      for (File step : chain) {
        ImageView sep = makeIcon(ic_chevron_right, sub);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(14), dp(14));
        slp.setMarginStart(dp(3));
        slp.setMarginEnd(dp(3));
        crumbRow.addView(sep, slp);
        boolean last = step.equals(dir);
        addCrumb(
            step.getName(),
            last,
            () -> {
              if (!last) loadDir(step, -1);
            });
      }
    }
    }
    if (crumbRow.getParent() instanceof HorizontalScrollView) {
      HorizontalScrollView hs = (HorizontalScrollView) crumbRow.getParent();
      hs.post(() -> hs.fullScroll(View.FOCUS_RIGHT));
    }
  }

  private void addCrumb(String label, boolean active, Runnable click) {
    TextView tv = makeLabel(label, 12, active ? fg : sub, active);
    tv.setPadding(dp(10), dp(5), dp(10), dp(5));
    touch(tv, active ? raised : 0, 14, click);
    crumbRow.addView(tv);
  }

  private void showSortMenu(View anchor) {
    PopupMenu menu = new PopupMenu(this, anchor);
    menu.getMenu().add(0, 0, 0, "Name A–Z");
    menu.getMenu().add(0, 1, 1, "Newest first");
    menu.getMenu().add(0, 2, 2, "Largest first");
    menu.setOnMenuItemClickListener(
        item -> {
          sortMode = item.getItemId();
          refreshList(0);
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

  private void loadDir(File target, int navDir) {
    if (saving || target == null || !target.isDirectory()) return;
    if (!Environment.isExternalStorageManager()) {
      showPermissionPrompt();
      return;
    }
    cancelLoad();
    connection = null;
    path.clear();
    remote.clear();
    status = null;
    updateSave();
    clearSearchQuietly();
    try {
      dir = target.getCanonicalFile();
    } catch (Exception e) {
      dir = target;
    }
    subtitleView.setText(
        filterActive && mimeFilters.length > 0
            ? TextUtils.join(", ", mimeFilters)
            : dir.equals(root) ? "Internal storage" : dir.getName());
    rebuildChips();
    rebuildBreadcrumbs();
    refreshList(navDir);
  }

  private void refreshList(int navDir) {
    items.clear();
    if (connection != null) items.addAll(remote);
    else if (dir != null) {
      File[] files = dir.listFiles();
      if (files != null) for (File file : files) items.add(new Entry(file));
    }
    items.removeIf(f -> f.name.startsWith(".") || (treeMode && !f.folder)
        || !f.name.toLowerCase(Locale.ROOT).contains(query)
        || (!f.folder && filterActive && !matchesMime(f.mime)));
    items.sort((a, b) -> {
      if (a.folder != b.folder) return a.folder ? -1 : 1;
      if (sortMode == 1) return Long.compare(b.time, a.time);
      if (sortMode == 2 && !a.folder) return Long.compare(b.size, a.size);
      return a.name.compareToIgnoreCase(b.name);
    });
    emptyView.setText(status != null ? status : treeMode ? "No subfolders" : "No matching files");
    adapter.notifyDataSetChanged();
    listView.setSelection(0);
    emptyView.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
    updateDoneButton();

    listView.animate().cancel();
    if (Motion.enabled()) {
      if (navDir != 0) {
        int rtlSign = rootView.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? -1 : 1;
        listView.setTranslationX(dp(24) * navDir * rtlSign);
        listView.setAlpha(0.35f);
        listView
            .animate()
            .translationX(0f)
            .alpha(1f)
            .setDuration(190)
            .setInterpolator(Motion.EASE)
            .start();
      } else {
        listView.setAlpha(0.55f);
        listView
            .animate()
            .translationX(0f)
            .alpha(1f)
            .setDuration(155)
            .setInterpolator(Motion.EASE)
            .start();
      }
    } else {
      listView.setTranslationX(0f);
      listView.setAlpha(1f);
    }
  }

  private void onItemClick(Entry f) {
    if (saving) return;
    if (f.folder) {
      if (f.file != null) loadDir(f.file, 1);
      else {
        path.add(f.doc);
        loadConnected(1);
      }
      return;
    }
    if (createMode) {
      if (createNameInput != null) createNameInput.setText(f.name);
      return;
    }
    if (allowMultiple) {
      if (selected.contains(f)) selected.remove(f);
      else selected.add(f);
      adapter.notifyDataSetChanged();
      updateDoneButton();
    } else {
      ArrayList<Entry> one = new ArrayList<>();
      one.add(f);
      finishWithSelection(one);
    }
  }

  private void updateDoneButton() {
    if (doneBtn == null || doneBtnText == null) return;
    int n = selected.size();
    doneBtnText.setText(n > 0 ? "Done (" + n + ")" : "Done");
    String title = "Select files";
    if (n > 1) {
      long bytes = 0;
      boolean partial = false;
      for (Entry entry : selected) {
        if (entry.size < 0) partial = true;
        else bytes += entry.size;
      }
      title = partial && bytes == 0 ? "Size unavailable" : humanSize(bytes) + (partial ? " · partial" : "");
    }
    if (!title.contentEquals(pickerTitle.getText())) {
      pickerTitle.setText(title);
      Motion.fade(pickerTitle);
    }
    doneBtn.setEnabled(n > 0);
    doneBtn.animate().alpha(n > 0 ? 1f : 0.45f).setDuration(140).start();
  }

  private void finishWithCreatedFile() {
    if (dir == null || createNameInput == null) return;
    String raw = createNameInput.getText().toString().trim();
    if (raw.isEmpty() || raw.contains("/") || raw.equals(".") || raw.equals("..")) {
      createNameInput.setError("Enter a valid file name");
      return;
    }
    if (connection != null) {
      createConnected(raw);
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
    if (connection != null) {
      result.setData(ConnectedTree.share(this, currentDocument(), connection.isWritePermission()));
      result.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
          | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
          | (connection.isWritePermission() ? Intent.FLAG_GRANT_WRITE_URI_PERMISSION : 0));
    } else if ("org.openintents.action.PICK_DIRECTORY".equals(action)) {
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

  private void finishWithSelection(ArrayList<Entry> files) {
    if (files.isEmpty()) {
      setResult(RESULT_CANCELED);
      finish();
      return;
    }
    try {
      Intent result = new Intent();
      boolean write = openDocMode && files.stream().allMatch(f -> f.writable);
      result.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
      if (write) result.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
      if (openDocMode && files.stream().allMatch(f -> f.file != null))
        result.addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
      String[] types = files.stream().map(f -> f.mime).distinct().toArray(String[]::new);
      ClipData clip = null;
      for (Entry f : files) {
        Uri uri = f.file == null ? Reader.proxy(this, f.uri, f.name, f.size, f.mime, write)
            : openDocMode ? LilacDocumentsProvider.documentUri(f.file) : Reader.grant(this, f.file);
        if (clip == null) clip = new ClipData("Files", types, new ClipData.Item(uri));
        else clip.addItem(new ClipData.Item(uri));
      }
      result.setData(clip.getItemAt(0).getUri());
      if (files.size() > 1) result.setClipData(clip);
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

  private boolean matchesMime(String type) {
    String mime = type.toLowerCase(Locale.ROOT);
    for (String filter : mimeFilters) {
      if (filter.equals("*/*") || filter.equals(mime)) return true;
      if (filter.endsWith("/*")) {
        String prefix = filter.substring(0, filter.length() - 1);
        if (mime.startsWith(prefix)) return true;
      }
    }
    return false;
  }

  private static int iconFor(File f) {
    String ext = Disk.ext(f);
    if (ext.equals("apk")) return ic_android;
    if (ext.equals("pdf")) return ic_picture_as_pdf;
    if (ext.matches("zip|tar|gz|tgz|rar|7z|jar")) return ic_folder_zip_fill;
    int kind = Disk.kind(f);
    int fallback =
        kind == 0
            ? ic_image_fill
            : kind == 1 ? ic_movie_fill : kind == 2 ? ic_music_note_fill : ic_description_fill;
    return FileIcons.symbol(f, fallback);
  }

  static boolean supportsThumbnail(Entry f) {
    if (f == null || f.folder) return false;
    String mime = f.mime == null ? "" : f.mime.toLowerCase(Locale.ROOT);
    if (f.file != null) {
      String ext = Disk.ext(f.file);
      if (ext.equals("apk") || ext.equals("pdf")) return true;
      int kind = Disk.fileKind(f.file);
      return (kind >= 0 && kind <= 2)
          || mime.startsWith("image/")
          || mime.startsWith("video/")
          || mime.startsWith("audio/");
    }
    return (f.doc != null
            && (f.doc.flags & DocumentsContract.Document.FLAG_SUPPORTS_THUMBNAIL) != 0)
        || mime.startsWith("image/")
        || mime.startsWith("video/");
  }

  private static String thumbKey(Entry f, int px) {
    return (f.file != null ? f.file.getAbsolutePath() : f.uri.toString())
        + ":"
        + f.time
        + ":"
        + f.size
        + ":"
        + px;
  }

  static android.graphics.Bitmap decodeApkThumb(Context ctx, File file, int px) {
    try {
      android.content.pm.PackageManager pm = ctx.getPackageManager();
      String path = file.getAbsolutePath();
      android.content.pm.PackageInfo info = pm.getPackageArchiveInfo(path, 0);
      if (info == null || info.applicationInfo == null || info.applicationInfo.icon == 0)
        return null;
      android.content.pm.ApplicationInfo app = info.applicationInfo;
      app.sourceDir = app.publicSourceDir = path;
      android.graphics.drawable.Drawable d =
          pm.getResourcesForApplication(app).getDrawable(app.icon, null);
      if (d == null) return null;
      int size = Math.max(48, Math.min(256, px));
      android.graphics.Bitmap bmp =
          android.graphics.Bitmap.createBitmap(
              size, size, android.graphics.Bitmap.Config.ARGB_8888);
      d.setBounds(0, 0, size, size);
      d.draw(new android.graphics.Canvas(bmp));
      return bmp;
    } catch (Throwable ignored) {
      return null;
    }
  }

  static android.graphics.Bitmap decodePdfThumb(File file, int px) {
    try (ParcelFileDescriptor pfd =
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
        android.graphics.pdf.PdfRenderer renderer = new android.graphics.pdf.PdfRenderer(pfd)) {
      if (renderer.getPageCount() <= 0) return null;
      try (android.graphics.pdf.PdfRenderer.Page page = renderer.openPage(0)) {
        int pw = Math.max(1, page.getWidth()), ph = Math.max(1, page.getHeight());
        float scale = Math.max((float) px / pw, (float) px / ph);
        scale = Math.min(scale, 512f / Math.max(pw, ph));
        int w = Math.max(1, Math.round(pw * scale));
        int h = Math.max(1, Math.round(ph * scale));
        android.graphics.Bitmap bmp =
            android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888);
        bmp.eraseColor(Color.WHITE);
        page.render(bmp, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
        return bmp;
      }
    } catch (Throwable ignored) {
      return null;
    }
  }

  private android.graphics.Bitmap decodeEntryThumbnail(Entry f, int px) {
    android.util.Size box = new android.util.Size(px, px);
    String mime = f.mime == null ? "" : f.mime.toLowerCase(Locale.ROOT);
    try {
      if (f.file != null) {
        String ext = Disk.ext(f.file);
        if (ext.equals("apk")) return decodeApkThumb(this, f.file, px);
        if (ext.equals("pdf")) return decodePdfThumb(f.file, px);
        int kind = Disk.fileKind(f.file);
        if (kind == 0 || mime.startsWith("image/")) return PreviewFrame.photo(f.file, box);
        if (kind == 1 || mime.startsWith("video/")) return PreviewFrame.video(f.file, box);
        if (kind == 2 || mime.startsWith("audio/"))
          return AudioTags.thumbnail(f.file, Math.max(192, px));
        return null;
      }
      ContentResolver cr = getContentResolver();
      try {
        android.graphics.Bitmap thumb =
            DocumentsContract.getDocumentThumbnail(
                cr, f.uri, new android.graphics.Point(px, px), null);
        if (thumb != null) return thumb;
      } catch (Throwable ignored) {
      }
      try {
        android.graphics.Bitmap thumb = cr.loadThumbnail(f.uri, box, null);
        if (thumb != null) return thumb;
      } catch (Throwable ignored) {
      }
      if (mime.startsWith("image/") && (f.size <= 0 || f.size <= 15L * 1024 * 1024)) {
        android.graphics.BitmapFactory.Options opts = new android.graphics.BitmapFactory.Options();
        opts.inJustDecodeBounds = true;
        try (java.io.InputStream in = cr.openInputStream(f.uri)) {
          if (in != null) android.graphics.BitmapFactory.decodeStream(in, null, opts);
        }
        if (opts.outWidth > 0 && opts.outHeight > 0) {
          int sample = 1;
          while ((opts.outWidth / sample > px * 2 && opts.outHeight / sample > px * 2)
              || Math.max(opts.outWidth, opts.outHeight) / sample > 2048) {
            sample *= 2;
          }
          opts.inJustDecodeBounds = false;
          opts.inSampleSize = sample;
          try (java.io.InputStream in = cr.openInputStream(f.uri)) {
            if (in != null) return android.graphics.BitmapFactory.decodeStream(in, null, opts);
          }
        }
      }
    } catch (OutOfMemoryError oom) {
      thumbCache.evictAll();
    } catch (Throwable ignored) {
    }
    return null;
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
    ImageView icon, trail;
    TextView name, meta;
    java.util.concurrent.Future<?> thumbTask;
  }

  private void bindThumbnailBitmap(
      ImageView view, android.graphics.Bitmap bmp, boolean isApk, boolean animate) {
    view.clearColorFilter();
    if (isApk) {
      int pad = dp(4);
      view.setPadding(pad, pad, pad, pad);
      view.setScaleType(ImageView.ScaleType.FIT_CENTER);
      view.setClipToOutline(false);
    } else {
      view.setPadding(0, 0, 0, 0);
      view.setScaleType(ImageView.ScaleType.CENTER_CROP);
      view.setClipToOutline(true);
    }
    view.setImageBitmap(bmp);
    if (animate && Motion.enabled()) Motion.fade(view);
  }

  private final class PickerAdapter extends BaseAdapter {
    public int getCount() {
      return items.size();
    }

    public Object getItem(int position) {
      Entry f = items.get(position);
      return f.file == null ? f.uri : f.file;
    }

    public long getItemId(int position) {
      return position;
    }

    public View getView(int position, View convertView, ViewGroup parent) {
      Entry f = items.get(position);
      LinearLayout row;
      Holder h;

      if (convertView instanceof LinearLayout && convertView.getTag() instanceof Holder) {
        row = (LinearLayout) convertView;
        h = (Holder) row.getTag();
      } else {
        row = new LinearLayout(FilePickerActivity.this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(62));
        row.setPadding(dp(14), dp(10), dp(14), dp(10));

        h = new Holder();
        h.icon = new ImageView(FilePickerActivity.this);
        h.icon.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
        row.addView(h.icon, new LinearLayout.LayoutParams(dp(44), dp(44)));

        LinearLayout textBox = new LinearLayout(FilePickerActivity.this);
        textBox.setOrientation(LinearLayout.VERTICAL);
        textBox.setPadding(dp(13), 0, dp(8), 0);

        h.name = makeLabel("", 15, fg, true);
        h.name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        textBox.addView(h.name);

        h.meta = makeLabel("", 12, sub, false);
        h.meta.setPadding(0, dp(2), 0, 0);
        textBox.addView(h.meta);

        row.addView(
            textBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        h.trail = new ImageView(FilePickerActivity.this);
        h.trail.setScaleType(ImageView.ScaleType.FIT_CENTER);
        row.addView(h.trail, new LinearLayout.LayoutParams(dp(20), dp(20)));

        row.setTag(h);
      }

      if (h.thumbTask != null) {
        h.thumbTask.cancel(false);
        h.thumbTask = null;
      }
      h.icon.animate().cancel();
      h.icon.setAlpha(1f);
      h.icon.setTag(null);

      boolean isDir = f.folder;
      boolean isSelected = selected.contains(f);
      boolean isApk = !isDir && "apk".equals(Disk.ext(new File(f.name)));
      int thumbPx = Math.max(96, dp(44) * 2);
      String key = supportsThumbnail(f) ? thumbKey(f, thumbPx) : null;
      android.graphics.Bitmap cached = key != null ? thumbCache.get(key) : null;

      h.icon.setBackground(shape(isSelected && cached == null ? accent : isDir ? chip : raised, 12));
      if (cached != null) {
        h.icon.setTag(key);
        bindThumbnailBitmap(h.icon, cached, isApk, false);
      } else {
        int pad = dp(10);
        h.icon.setPadding(pad, pad, pad, pad);
        h.icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        h.icon.setClipToOutline(false);
        h.icon.setImageResource(
            isSelected ? ic_check_circle_fill : isDir ? ic_folder_fill : iconFor(new File(f.name)));
        h.icon.setColorFilter(isSelected ? onAccent : isDir ? accent : sub);
        if (key != null && !missingThumbs.contains(key)) {
          h.icon.setTag(key);
          ImageView targetView = h.icon;
          Holder targetHolder = h;
          boolean apkTarget = isApk;
          h.thumbTask =
              thumbPool.submit(
                  () -> {
                    if (Thread.currentThread().isInterrupted() || isDestroyed()) return;
                    android.graphics.Bitmap decoded = thumbCache.get(key);
                    if (decoded == null) {
                      decoded = decodeEntryThumbnail(f, thumbPx);
                      if (decoded != null) thumbCache.put(key, decoded);
                      else missingThumbs.add(key);
                    }
                    if (decoded == null || isDestroyed()) return;
                    android.graphics.Bitmap ready = decoded;
                    runOnUiThread(
                        () -> {
                          if (isDestroyed() || !key.equals(targetView.getTag())) return;
                          targetHolder.thumbTask = null;
                          targetView.setBackground(shape(raised, 12));
                          bindThumbnailBitmap(targetView, ready, apkTarget, true);
                        });
                  });
        }
      }

      h.name.setText(f.name);
      String detail = isDir ? "Folder" : f.size < 0 ? f.mime : humanSize(f.size);
      h.meta.setText(f.time > 0 ? detail + " · " + dateFmt.format(new Date(f.time)) : detail);

      if (isDir) {
        h.trail.setVisibility(View.VISIBLE);
        h.trail.setImageResource(ic_chevron_right);
        h.trail.setColorFilter(sub);
      } else if (allowMultiple) {
        h.trail.setVisibility(View.VISIBLE);
        h.trail.setImageResource(isSelected ? ic_check_circle_fill : ic_radio_button_unchecked);
        h.trail.setColorFilter(isSelected ? accent : sub);
      } else {
        h.trail.setVisibility(View.GONE);
      }

      row.setBackground(
          new RippleDrawable(
              ColorStateList.valueOf(dark ? 0x26ffffff : 0x16000000),
              shape(isSelected ? chip : panel, 18),
              shape(Color.WHITE, 18)));
      return row;
    }
  }
}
