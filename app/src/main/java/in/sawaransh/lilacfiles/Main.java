package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.*;
import android.content.*;
import android.content.res.*;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.provider.*;
import android.text.*;
import android.util.LruCache;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;
import org.json.JSONArray;

public class Main extends Activity {
  @Override
  protected void attachBaseContext(Context base) {
    super.attachBaseContext(Locales.apply(base));
  }

  static final int MATCH = -1, WRAP = -2;
  final String[] kinds = {"Images", "Videos", "Audio", "Documents", "Archives", "Apps", "Other"};
  final int[] symbols = {
    ic_image_fill,
    ic_movie_fill,
    ic_music_note_fill,
    ic_description_fill,
    ic_archive_fill,
    ic_android,
    ic_article_fill
  };
  final ExecutorService scan = Executors.newSingleThreadExecutor(),
      images = Executors.newFixedThreadPool(2);
  final ThreadPoolExecutor thumbs =
      new ThreadPoolExecutor(
          1,
          1,
          0,
          TimeUnit.MILLISECONDS,
          new ArrayBlockingQueue<>(64),
          (job, pool) -> {
            if (pool.isShutdown()) return;
            Runnable stale = pool.getQueue().poll();
            if (stale instanceof PreviewRequest) ((PreviewRequest) stale).retry();
            else if (stale instanceof Future<?>) ((Future<?>) stale).cancel(false);
            pool.execute(job);
          });
  // One speculative window at a time, separate from the visible rows.
  final ThreadPoolExecutor lookAhead =
      new ThreadPoolExecutor(
          0,
          1,
          5,
          TimeUnit.SECONDS,
          new ArrayBlockingQueue<>(1),
          new ThreadPoolExecutor.DiscardOldestPolicy());
  static final ExecutorService writes = Executors.newSingleThreadExecutor();
  final PreviewStore previews = new PreviewStore();
  final LruCache<String, Bitmap> cache =
      new LruCache<String, Bitmap>(
          (int) Math.min(36L << 20, Runtime.getRuntime().maxMemory() / 8)) {
        protected int sizeOf(String key, Bitmap b) {
          return b.getAllocationByteCount();
        }
      };
  final Handler ui = new Handler(Looper.getMainLooper());
  final ArrayList<File> tabs = new ArrayList<>();
  final LinkedHashSet<File> selected = new LinkedHashSet<>();
  SharedPreferences prefs;
  RecentFiles history;
  int recentRequest;
  boolean recentOpenedTab;
  File root, dir, importDir, albumDir;
  boolean showClutterAlbums;
  int page = 0, tab = 0, category, sort, epoch, prev, scrollAt, scrollY;
  boolean grid, hidden, dark, all, busy, first = true;
  private boolean launchingHome;
  private int tabsRevision;
  private int storageRequest;
  int bg, panel, raised, fg, sub, accent, chip, onChip, onAccent, line;
  int[] pastels, tints;
  LinearLayout frame, body, header, selectionBar, footer, sortRow, rangeRow;
  SearchControls searchChoices;
  TextView selectionCount, selectionBytes;
  final SelectionSize selectionSize = new SelectionSize(this);
  ListDetails listDetails;
  ImageView detailButton;
  ImageView layoutToggle;
  boolean selecting;
  int slideDirection;
  GridView listView;
  String query = "";
  boolean smartSearchMode;
  int smartDateMode; // 0 = Any date, 1 = Last 7 days, 2 = Last 30 days, 3 = Custom
  String smartFromText = "", smartToText = "";
  Future<?> loading;
  Dialog dialog;
  QuickTour tour;
  int resumeAt;
  float resumeRate = 1f;
  boolean autoplay = true, paused;

  final Organize organize = new Organize(this);
  final Secure secure = new Secure(this);
  final Toolbox toolbox = new Toolbox(this);
  final BrowseFab browseFab = new BrowseFab(this);
  final Preferences settingsUi = new Preferences(this);
  float sectionX, sectionY;
  boolean sectionSwipe, sectionDragging;
  Dock dock;
  final PageMotion pageMotion = new PageMotion(this);
  final DockMotion dockMotion = new DockMotion(this);
  final RangeDrag rangeDrag = new RangeDrag(this);
  View brand;
  boolean brandSwipe;
  LinearLayout browseExtras;
  final Undo undo = new Undo(this);
  final Navigator navx = new Navigator(this);
  boolean restoredAudioIntent;
  final MusicPlayer music = new MusicPlayer(this);
  final Builtins viewers = new Builtins(this);
  final Tools tools = new Tools(this);
  final DriveBackup drive = new DriveBackup(this);
  final Updates updates = new Updates(this);
  final Providers providers = new Providers(this);
  final Volumes volumes = new Volumes(this);
  final FolderTree tree = new FolderTree(this);
  final SidePanel side = new SidePanel(this);
  static final String[] SORT = {
    "Name A–Z",
    "Newest first",
    "Largest first",
    "Type A–Z",
    "Name Z–A",
    "Oldest first",
    "Smallest first",
    "Type Z–A"
  };

  FastScroll fastDragging;
  final GridMotion gridMotion = new GridMotion(this);

  @Override
  public boolean dispatchTouchEvent(MotionEvent e) {
    if (side.intercept(e) || tree.intercept(e) || fastDragging != null)
      return super.dispatchTouchEvent(e);
    if (e.getPointerCount() > 1) rangeDrag.stop();
    if (gridMotion.handle(e)) {
      if (e.getActionMasked() == MotionEvent.ACTION_POINTER_DOWN) {
        MotionEvent cancel = MotionEvent.obtain(e);
        cancel.setAction(MotionEvent.ACTION_CANCEL);
        super.dispatchTouchEvent(cancel);
        cancel.recycle();
      }
      return true;
    }
    boolean wasDragging = rangeDrag.dragging;
    boolean range = rangeDrag.handle(e);
    if (range && wasDragging) return true;
    if (range || sectionGesture(e) || navx.gesture(e)) {
      MotionEvent cancel = MotionEvent.obtain(e);
      cancel.setAction(MotionEvent.ACTION_CANCEL);
      super.dispatchTouchEvent(cancel);
      cancel.recycle();
      return true;
    }
    return super.dispatchTouchEvent(e);
  }

  void releasePage() {
    View surface = page == 0 ? homeScroll : body;
    if (surface != null && surface.getTranslationX() != 0)
      surface.animate().translationX(0).setDuration(210).setInterpolator(Motion.EASE).start();
  }

  boolean sectionGesture(MotionEvent e) {
    int action = e.getActionMasked();
    if (action == MotionEvent.ACTION_DOWN) {
      sectionDragging = false;
      Rect bounds = new Rect();
      brandSwipe =
          brand != null
              && brand.getGlobalVisibleRect(bounds)
              && bounds.contains((int) e.getX(), (int) e.getY());
      sectionSwipe =
          page != 5
              && !selecting
              && dialog == null
              && dock != null
              && e.getY() < footer.getY()
              && navx.pref("dockSwipe", true);
      sectionX = e.getX();
      sectionY = e.getY();
      return false;
    }
    if (!sectionSwipe) return false;
    float dx = e.getX() - sectionX, dy = e.getY() - sectionY;
    if (action == MotionEvent.ACTION_CANCEL
        || e.getPointerCount() > 1
        || selecting
        || rangeDrag.grid != null
        || dialog != null
        || (!sectionDragging && Math.abs(dy) > Math.max(dp(12), Math.abs(dx) * .7f))) {
      sectionSwipe = false;
      if (sectionDragging) releasePage();
      if (dock != null && sectionDragging) dock.settle();
      return false;
    }
    float minSwipe = Math.max(ViewConfiguration.get(this).getScaledTouchSlop() * 1.45f, dp(24));
    if (!sectionDragging && Math.abs(dx) > minSwipe && Math.abs(dx) > Math.abs(dy) * 1.8f) {
      sectionDragging = true;
      dockMotion.show();
      if (navx.tracking) navx.releaseGesture();
    }
    float distance = dx * (frame.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? 1 : -1);
    boolean drawer = page == 0 && (brandSwipe || distance < 0 && Dock.position(this) == 0);
    if (action == MotionEvent.ACTION_MOVE && sectionDragging && dock != null) {
      dock.preview(drawer ? 0 : distance / dp(128));
      if (Motion.enabled()) {
        View surface = page == 0 ? homeScroll : body;
        if (surface != null) {
          surface.animate().cancel();
          surface.setTranslationX((float) Math.tanh(dx / dp(165)) * dp(drawer ? 12 : 38));
        }
      }
    }
    if (action == MotionEvent.ACTION_UP) {
      if (sectionDragging) releasePage();
      sectionSwipe = false;
      if (sectionDragging && Math.abs(distance) > dp(60)) {
        int target = Dock.position(this) + (distance > 0 ? 1 : -1);
        if (drawer) frame.post(navx::drawer);
        else if (target >= 0 && target < dock.destinations.length)
          frame.post(() -> Dock.navigate(this, target));
        else if (dock != null) dock.settle();
      } else if (dock != null && sectionDragging) dock.settle();
    }
    return sectionDragging;
  }

  @Override
  public void onPictureInPictureModeChanged(
      boolean pinned, android.content.res.Configuration config) {
    super.onPictureInPictureModeChanged(pinned, config);
    if (dialog instanceof MediaStage) ((MediaStage) dialog).pipMode(pinned);
  }

  @Override
  public void onConfigurationChanged(android.content.res.Configuration config) {
    super.onConfigurationChanged(config);
    // The browser normally rebuilds its responsive panes; keep the live video surface on resize.
    if (!(dialog instanceof MediaStage) || ((MediaStage) dialog).movie == null) recreate();
  }

  @Override
  protected void onStop() {
    super.onStop();
    if (dialog instanceof MediaStage && ((MediaStage) dialog).movie != null)
      ((MediaStage) dialog).movie.video.pause();
    if (isChangingConfigurations()) return;
    for (Background.Task t : new ArrayList<>(Background.tasks))
      if (t.owner == this) t.visibility(true);
    if (!navx.pref("bgMusic", true) && MusicService.current != null) MusicService.current.pause();
  }

  @Override
  protected void onPause() {
    cancelDrop();
    paused = true;
    prefs.unregisterOnSharedPreferenceChangeListener(binChanges);
    rangeDrag.stop();
    if (secure.unlocked) secure.lock();
    if (dialog instanceof MediaStage && !isInPictureInPictureMode()) {
      Movie movie = ((MediaStage) dialog).movie;
      if (movie != null) movie.capturePlayback();
    }
    music.pause();
    super.onPause();
  }

  boolean hasFullAccess() {
    try {
      return Environment.isExternalStorageManager();
    } catch (RuntimeException e) {
      return false;
    }
  }

  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    RootAccess.init(this);
    kinds[0] = getString(R.string.cat_images);
    kinds[1] = getString(R.string.cat_videos);
    kinds[2] = getString(R.string.cat_audio);
    kinds[3] = getString(R.string.cat_documents);
    kinds[4] = getString(R.string.cat_archives);
    kinds[5] = getString(R.string.cat_apps);
    kinds[6] = getString(R.string.cat_other);
    restoredAudioIntent = state != null;
    prefs = getSharedPreferences("lilac", 0);
    history = new RecentFiles(this);
    recentOpenedTab = !history.isSmartDefault();
    listDetails = new ListDetails(this);
    root = Environment.getExternalStorageDirectory().getAbsoluteFile();
    // Standard emulated storage is already absolute and canonical. Resolve OEM aliases.
    if (!root.getPath().matches("/storage/emulated/[0-9]+")) {
      try {
        root = root.getCanonicalFile();
      } catch (IOException | SecurityException ignored) {
      }
    }
    all = hasFullAccess();
    grid = prefs.getBoolean("grid", false);
    hidden = prefs.getBoolean("hidden", false);
    sort = prefs.getInt("sort", 0);
    launchingHome =
        state == null
            && !(this instanceof AttachmentPlayer)
            && (getIntent() == null
                || getIntent().getAction() == null
                || Intent.ACTION_MAIN.equals(getIntent().getAction()))
            && StartPage.key(this).equals("home");
    if (launchingHome) {
      tabs.add(root);
      dir = root;
      volumes.startInBackground();
    } else {
      if (!(this instanceof AttachmentPlayer)) volumes.start();
      restoreTabs(readTabs(volumes.mounted.keySet()));
    }
    navx.split = prefs.getBoolean("split", false);
    Uri startTree = null;
    if (state == null && !(this instanceof AttachmentPlayer)) {
      if (!HomeShortcuts.prepareColdLaunch(this, getIntent())
          && (getIntent() == null
              || getIntent().getAction() == null
              || Intent.ACTION_MAIN.equals(getIntent().getAction()))) {
        startTree = StartPage.apply(this);
      }
    }
    if (state != null && state.containsKey("other")) {
      navx.other = new File(state.getString("other"));
      navx.secondActive = state.getBoolean("side");
      tree.restore(state);
      navx.denyAuto = state.getBoolean("denyAuto");
    }
    if (state != null) {
      Bundle feedback = state.getBundle("feedback");
      if (feedback != null) settingsUi.feedback.drafts.putAll(feedback);
      music.requested = state.getBoolean("musicOpen") && MusicService.current != null;
      music.showLyrics = state.getBoolean("musicLyrics");
      page = state.getInt("page");
      prev = state.getInt("prev");
      category = state.getInt("cat");
      query = state.getString("q", "");
      if (state.containsKey("driveFolder")) drive.folder = new File(state.getString("driveFolder"));
      scrollAt = state.getInt("scroll");
      scrollY = state.getInt("offset");
      providers.pendingUpload = state.getParcelable("uploadTarget");
      if (state.containsKey("export")) providers.exportFile = new File(state.getString("export"));
      tools.recursive = state.getBoolean("searchRecursive", prefs.getBoolean("recursive", true));
      tools.days = state.getInt("days");
      tools.preset = state.getInt("preset");
      tools.types = state.getInt("searchTypes", 0);
      tools.minBytes = state.getLong("minimum", 0);
      if (state.containsKey("import")) importDir = new File(state.getString("import"));
    }
    if (Build.VERSION.SDK_INT >= 34)
      Motion.predictive(
          getOnBackInvokedDispatcher(), () -> page == 0 && !selecting ? null : frame, this::back);
    else if (Build.VERSION.SDK_INT >= 33)
      getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0, this::back);
    frame =
        new LinearLayout(this) {
          @Override
          protected void dispatchDraw(Canvas canvas) {
            // Carry the dock surface under the system bars, keeping the buttons inside safe bounds.
            int edge = -1;
            if (dock != null && dockMotion.fixed > 0 && dock.getParent() != null) {
              edge = footer.getTop() + ((View) dock.getParent()).getTop();
              int save = canvas.save();
              canvas.clipRect(0, edge, getWidth(), getHeight());
              canvas.drawColor(blend(bg, dockMotion.surface(), dockMotion.fixed));
              canvas.restoreToCount(save);
            }
            super.dispatchDraw(canvas);
            if (edge > 0)
              dockMotion.drawJoin(
                  canvas, edge, getWidth(), getLayoutDirection() == View.LAYOUT_DIRECTION_RTL);
          }
        };
    frame.setOrientation(LinearLayout.VERTICAL);
    getWindow().setDecorFitsSystemWindows(false);
    frame.setOnApplyWindowInsetsListener(
        (v, i) -> {
          Insets b =
              i.getInsets(
                  WindowInsets.Type.systemBars()
                      | WindowInsets.Type.displayCutout()
                      | WindowInsets.Type.ime());
          if (searchChoices != null)
            searchChoices.visibility(side.shortWindow() && i.isVisible(WindowInsets.Type.ime()));
          boolean rtl = v.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
          v.setPadding(
              side.wide() && !rtl ? 0 : b.left, b.top, side.wide() && rtl ? 0 : b.right, b.bottom);
          return i;
        });
    FrameLayout window = new FrameLayout(this);
    window.addView(frame, new FrameLayout.LayoutParams(MATCH, MATCH));
    side.attach(window, frame, null);
    noticeText = label("", 14, fg, true);
    noticeText.setGravity(Gravity.CENTER);
    noticeBar = row();
    noticeBar.setGravity(Gravity.CENTER_VERTICAL);
    noticeBar.setVisibility(View.GONE);
    noticeBar.addView(noticeText, new LinearLayout.LayoutParams(WRAP, WRAP));
    noticeAction = one("Show folder", 14, fg, true);
    noticeAction.setGravity(Gravity.CENTER);
    noticeAction.setVisibility(View.GONE);
    put(noticeBar, noticeAction, WRAP, 48, 0);
    noticeText.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    window.addView(
        noticeBar,
        new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
    window.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> positionFeedback());
    setContentView(window);
    colors();
    banner = new DeleteBanner(this);

    Object retained = getLastNonConfigurationInstance();
    if (all && retained instanceof Rotation) {
      Rotation saved = (Rotation) retained;
      if (page != 6 && (page != 1 || saved.dir.equals(dir))) selected.addAll(saved.selected);
      if (!navx.dual() && page == 1) selected.removeIf(f -> !dir.equals(f.getParentFile()));
    }
    render();
    if (launchingHome) {
      // Submit the first frame before competing with index deserialization and traversal.
      frame
          .getViewTreeObserver()
          .addOnPreDrawListener(
              new ViewTreeObserver.OnPreDrawListener() {
                @Override
                public boolean onPreDraw() {
                  frame.getViewTreeObserver().removeOnPreDrawListener(this);
                  ui.post(
                      () -> {
                        if (isDestroyed() || isFinishing()) return;
                        launchingHome = false;
                        BinCleanup.sync(Main.this);
                        if (all && page == 0) homeIndex.request(Main.this);
                      });
                  return true;
                }
              });
    }
    if (startTree != null) providers.browse(startTree);
    if (state != null) providers.restorePickerState(state);
    if (state != null && state.containsKey("settingsPage")) {
      settings();
      settingsUi.viewerType = state.getInt("viewerType");
      int screen = state.getInt("settingsPage");
      settingsUi.scrollPositions[screen] = state.getInt("settingsScroll");
      settingsUi.screen = -1;
      settingsUi.show(screen);
    }
    if (getLastNonConfigurationInstance() instanceof Deletion)
      ((Deletion) getLastNonConfigurationInstance()).attach(this);
    if (state != null && state.containsKey("cloud")) {
      providers.current = new CloudFolder(this, state.getParcelable("cloud"));
      providers.current.restore(state);
    }
    if (state != null && state.getBoolean("compareOpen")) {
      FolderCompare.Result retainedCompare =
          retained instanceof Rotation ? ((Rotation) retained).compareResult : null;
      FolderCompare.restore(this, state, retainedCompare);
    }
    if (state != null && state.containsKey("media")) {
      File media = new File(state.getString("media"));
      if (all && valid(media) && media.isFile()) {
        resumeAt = state.getInt("resumeAt");
        resumeRate = state.getFloat("videoRate", 1f);
        autoplay = state.getBoolean("autoplay", true);
        launchFile(media, null, false);
        resumeAt = 0;
        resumeRate = 1f;
        autoplay = true;
        if (activeCompare != null && activeCompare.suspendedForViewer && dialog != null) {
          activeCompare.watchViewerUntilReturn(dialog);
        }
        if (state.containsKey("videoOptions") && dialog instanceof MediaStage) {
          MediaStage stage = (MediaStage) dialog;
          VideoSettings.show(stage);
          ScrollView options = stage.videoOptions;
          if (options != null)
            options.post(() -> options.scrollTo(0, state.getInt("videoOptions")));
        }
      }
    }
    QuickTour.launch(this, state);
  }

  boolean valid(File f) {
    try {
      return Volumes.allowed(volumes.rootFor(f), f);
    } catch (Exception e) {
      return false;
    }
  }

  List<File> readTabs(Collection<File> drives) {
    List<File> saved = new ArrayList<>();
    try {
      JSONArray arr = new JSONArray(prefs.getString("tabs" + root, "[]"));
      for (int i = 0; i < arr.length(); i++) {
        if (Thread.currentThread().isInterrupted()) break;
        File f = new File(arr.getString(i));
        try {
          if (Volumes.allowed(Volumes.rootFor(root, drives, f), f) && f.isDirectory()) saved.add(f);
        } catch (IOException | SecurityException ignored) {
          // A disconnected tab must not invalidate the remaining tabs.
        }
      }
    } catch (org.json.JSONException ignored) {
    }
    if (saved.isEmpty()) saved.add(root);
    return saved;
  }

  void restoreTabs(List<File> saved) {
    if (tabsRevision != 0 || page == 1 || page == 5) return;
    tabs.clear();
    tabs.addAll(saved);
    tab = Math.max(0, Math.min(tabs.size() - 1, prefs.getInt("index" + root, 0)));
    dir = tabs.get(tab);
  }

  void saveTabs() {
    tabsRevision++;
    prefs
        .edit()
        .putString("tabs" + root, new JSONArray(tabs).toString())
        .putInt("index" + root, tab)
        .apply();
  }

  @Override
  protected void onSaveInstanceState(Bundle b) {
    super.onSaveInstanceState(b);
    if (tour != null) tour.save(b);
    providers.savePicker(b);
    b.putBoolean("musicOpen", music.player != null && music.player.owner.isShowing());
    b.putBoolean("musicLyrics", music.showLyrics);
    b.putBundle("feedback", new Bundle(settingsUi.feedback.drafts));
    if (dialog != null && dialog == settingsUi.owner && settingsUi.sc != null) {
      b.putInt("settingsPage", settingsUi.screen);
      b.putInt("viewerType", settingsUi.viewerType);
      b.putInt("settingsScroll", settingsUi.sc.getScrollY());
    }
    if (dialog instanceof MediaStage) {
      MediaStage stage = (MediaStage) dialog;
      b.putString("media", stage.file.getPath());
      if (stage.movie != null) {
        if (stage.videoOptions != null) b.putInt("videoOptions", stage.videoOptions.getScrollY());
        if (!paused) stage.movie.capturePlayback();
        b.putInt("resumeAt", stage.movie.savedPosition);
        b.putFloat("videoRate", stage.movie.rate);
        b.putBoolean("autoplay", stage.movie.savedPlaying);
      }
    }
    if (activeCompare != null) activeCompare.saveState(b);
    if (navx.other != null) b.putString("other", navx.other.getPath());
    if (providers.current != null && dialog == providers.current.dialog) providers.current.save(b);
    b.putBoolean("searchRecursive", tools.recursive);
    b.putParcelable("uploadTarget", providers.pendingUpload);
    if (providers.exportFile != null) b.putString("export", providers.exportFile.getPath());
    b.putInt("days", tools.days);
    b.putInt("preset", tools.preset);
    b.putInt("searchTypes", tools.types);
    b.putLong("minimum", tools.minBytes);
    b.putBoolean("side", navx.secondActive);
    tree.save(b);
    b.putBoolean("denyAuto", navx.denyAuto);
    b.putInt("page", page);
    b.putInt("cat", category);
    b.putInt("prev", prev);
    b.putString("q", query);
    if (drive.folder != null) b.putString("driveFolder", drive.folder.getPath());
    if (importDir != null) b.putString("import", importDir.getPath());
    if (listView != null) {
      b.putInt("scroll", listView.getFirstVisiblePosition());
      if (listView.getChildCount() > 0) b.putInt("offset", listView.getChildAt(0).getTop());
    }
  }

  void receive(Intent intent) {
    if (HomeShortcuts.handleIntent(this, intent, first)) return;
    music.receive(intent);
  }

  @Override
  protected void onNewIntent(Intent intent) {
    super.onNewIntent(intent);
    if (MusicService.SHOW.equals(intent.getAction())) music.expand();
    else receive(intent);
  }

  @Override
  public void onResume() {
    super.onResume();
    paused = false;
    if (!first && !(this instanceof AttachmentPlayer)) volumes.refresh();
    boolean resumeTransfer = false;
    for (Background.Task t : new ArrayList<>(Background.tasks)) {
      if (t.owner == null && !t.photo && !(this instanceof AttachmentPlayer)) {
        t.owner = this;
        busy = true;
        resumeTransfer = true;
      }
      if (t.owner == this) t.visibility(false);
    }
    if (resumeTransfer) updateFooter(false);
    boolean access = first ? all : hasFullAccess();
    if (access != all) {
      if (access && tour != null) tour.finish();
      all = access;
      close();
      resetStorage();
    } else if (all && !first && !busy && dialog == null && page == 5 && !selecting) {
      if (!homeIndex.isInitialScanInFlight(root, hidden)
          && !homeIndex.isRecentlyVerified(root, hidden, 15000)) {
        homeIndex.invalidate();
      }
      homeIndex.request(this);
    } else if (all && !first && !busy && dialog == null && page != 5) {
      if (!homeIndex.isInitialScanInFlight(root, hidden)
          && !homeIndex.isRecentlyVerified(root, hidden, 15000)) {
        homeIndex.invalidate();
      }
      if (page == 0 && hidden == homeIndex.hidden) {
        refreshStorage();
        refreshRecent();
        homeIndex.request(this);
      } else if (page == 1 && listView != null) {
        checkFolderOnReturn();
      } else if (page == 4 && listView != null && listView.getAdapter() instanceof FileRows) {
        checkCategoryOnReturn();
      } else refresh();
    }
    prefs.registerOnSharedPreferenceChangeListener(binChanges);
    if (all) reportExpired();
    if (!launchingHome) BinCleanup.sync(this);
    music.resume();
    if (first && getIntent() != null && !restoredAudioIntent) receive(getIntent());
    updates.resume();
    if (pendingReceipt != null && dialog == null) {
      if (all) showReceipt(pendingReceipt);
      pendingReceipt = null;
    }
    first = false;
  }

  @Override
  public void onDestroy() {
    ui.removeCallbacks(clearArrivals);
    selectionSize.close();
    if (listDetails != null) listDetails.close();
    if (navx.menu != null) navx.menu.finish();
    tree.detach();
    volumes.stop();
    for (Background.Task t : new ArrayList<>(Background.tasks))
      if (t.owner == this && !t.photo) {
        if (!t.background && !isChangingConfigurations()) t.cancel();
        t.owner = null;
        t.label = null;
        t.toggle = null;
      }
    pageMotion.finish();
    secure.cancelPrompt();
    dockMotion.reset();
    if (banner != null) ui.removeCallbacks(banner.timeout);
    if (deletion != null && deletion.owner == this) {
      if (deletion.background != null && !deletion.background.background)
        deletion.background.cancel();
      deletion.owner = null;
    }
    close();
    music.pause();
    if (music.editor != null) music.editor.close();
    if (music.player != null) music.player.owner.dismiss();
    if (!isChangingConfigurations()) RootAccess.closeSession();
    homeIndex.invalidate();
    homeIndex.worker.shutdownNow();
    tree.checks.shutdownNow();
    scan.shutdownNow();
    lookAhead.shutdownNow();
    thumbs.shutdownNow();
    previews.close();
    images.shutdownNow();
    ui.removeCallbacksAndMessages(null);
    super.onDestroy();
  }

  void resetStorage() {
    homeIndex.invalidate();
    homeScroll = null;
    connectedRows = null;
    homeIndex.result = displayedHome = null;
    homeRecent = null;
    navx.reset();
    undo.last = null;
    selected.clear();
    dir = root;
    tabs.clear();
    tabs.add(root);
    tab = 0;
    try {
      JSONArray a = new JSONArray(prefs.getString("tabs" + root, "[]"));
      for (int i = 0; i < a.length(); i++) {
        File f = new File(a.getString(i));
        if (!f.equals(root) && valid(f) && f.isDirectory()) tabs.add(f);
      }
    } catch (Exception ignored) {
    }
    saveTabs();
    go(0);
  }

  int blend(int a, int b, float t) {
    return Color.rgb(
        (int) (Color.red(a) * (1 - t) + Color.red(b) * t),
        (int) (Color.green(a) * (1 - t) + Color.green(b) * t),
        (int) (Color.blue(a) * (1 - t) + Color.blue(b) * t));
  }

  boolean amoled() {
    return prefs.getInt("mode", 0) >= 3;
  }

  static final String[] ACCENT_NAMES = {
    "Lilac", "Ocean", "Emerald", "Rose", "Amber", "Coral", "Indigo", "Teal"
  };
  static final int[] ACCENTS_LIGHT = {
    0xff70538f, 0xff2b5ea7, 0xff1f6e58, 0xff9c3658, 0xff855416, 0xff9e432b, 0xff484f9e, 0xff176873
  };
  static final int[] ACCENTS_DARK = {
    0xffd5bced, 0xffa8c8ff, 0xff97dfc7, 0xffffb2c7, 0xfff7c47e, 0xffffb5a0, 0xffbfc4ff, 0xff8fd5e0
  };
  static final int[] ON_ACCENTS_DARK = {
    0xff211931, 0xff0d2547, 0xff082e23, 0xff3b0d1d, 0xff331f04, 0xff3b1308, 0xff181c45, 0xff062b30
  };

  void colors() {
    int mode = prefs.getInt("mode", 0);
    dark = mode == 0 ? (getResources().getConfiguration().uiMode & 48) == 32 : mode >= 2;
    boolean dyn = mode != 4 && prefs.getBoolean("dyn", false);
    int accentIdx = Math.max(0, Math.min(ACCENT_NAMES.length - 1, prefs.getInt("accentColor", 0)));
    bg = dark ? 0xff17141d : 0xfffaf8fc;
    fg = dark ? 0xffedeaf3 : 0xff201c29;
    sub = dark ? 0xffc9c3d2 : 0xff625d6b;
    accent = dark ? ACCENTS_DARK[accentIdx] : ACCENTS_LIGHT[accentIdx];
    if (dyn) {
      bg =
          getColor(dark ? android.R.color.system_neutral1_900 : android.R.color.system_neutral1_10);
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
    if (mode >= 3) bg = Color.BLACK;
    if (mode == 4) accent = 0xffd8d8d8;
    if (mode >= 3) {
      fg = 0xffeeeeee;
      sub = 0xffbdbdbd;
    }
    panel = dark ? blend(bg, fg, .065f) : Color.WHITE;
    raised = mode >= 3 ? 0xff1a1a1a : blend(bg, accent, dark ? .12f : .07f);
    line = blend(bg, fg, .14f);
    chip = mode >= 3 ? 0xff343434 : blend(bg, accent, dark ? .25f : .19f);
    onChip = mode >= 3 ? fg : blend(fg, accent, .38f);
    onAccent = mode >= 3 ? 0xff161616 : dark ? (dyn ? 0xff161616 : ON_ACCENTS_DARK[accentIdx]) : Color.WHITE;
    dockMotion.highlight = mode >= 3 ? chip : accent;
    dockMotion.onHighlight = mode >= 3 ? accent : onAccent;
    pastels =
        new int[] {
          0xffd7e7ff, 0xffffdbe6, 0xfff8e7b6, 0xffd0efdc, 0xffeadfff, 0xfffddfc9, 0xffe4e5ed
        };
    tints =
        new int[] {
          0xff22558c, 0xff922d55, 0xff74510a, 0xff226145, 0xff64409a, 0xff8b4524, 0xff494e63
        };
    if (dark)
      for (int i = 0; i < 7; i++) {
        int c = pastels[i];
        pastels[i] = mode == 4 ? Color.rgb(35 + i, 35 + i, 35 + i) : blend(bg, tints[i], .48f);
        tints[i] = mode == 4 ? Color.rgb(206 + i, 206 + i, 206 + i) : c;
      }
    frame.setBackgroundColor(bg);
    if (frame.getParent() instanceof View) ((View) frame.getParent()).setBackgroundColor(bg);
    getWindow().setBackgroundDrawable(new ColorDrawable(bg));
    systemBars(getWindow());
  }

  void systemBars(Window window) {
    int light =
        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
    window.getInsetsController().setSystemBarsAppearance(dark ? 0 : light, light);
    window.setNavigationBarContrastEnforced(false);
  }

  int dp(float x) {
    return Math.round(x * getResources().getDisplayMetrics().density);
  }

  LinearLayout col() {
    LinearLayout l = new LinearLayout(this);
    l.setOrientation(LinearLayout.VERTICAL);
    return l;
  }

  LinearLayout row() {
    LinearLayout l = new LinearLayout(this);
    l.setGravity(Gravity.CENTER_VERTICAL);
    return l;
  }

  <T extends View> T put(LinearLayout p, T v, int w, int h, float weight) {
    p.addView(v, new LinearLayout.LayoutParams(w < 0 ? w : dp(w), h < 0 ? h : dp(h), weight));
    return v;
  }

  <T extends View> T add(LinearLayout p, T v) {
    return put(p, v, MATCH, WRAP, 0);
  }

  void gap(LinearLayout p, int n) {
    put(p, new Space(this), n, n, 0);
  }

  void pad(View v, int x, int y) {
    v.setPadding(dp(x), dp(y), dp(x), dp(y));
  }

  GradientDrawable shape(int color, int radius) {
    GradientDrawable g = new GradientDrawable();
    g.setColor(color);
    g.setCornerRadius(dp(radius));
    return g;
  }

  void touch(View v, int color, int r, Runnable run) {
    v.setBackground(
        new RippleDrawable(
            ColorStateList.valueOf(dark ? 0x30ffffff : 0x20000000),
            shape(color, r),
            shape(Color.WHITE, r)));
    v.setOnClickListener(x -> run.run());
  }

  TextView label(String s, int size, int color, boolean medium) {
    TextView v = new TextView(this);
    v.setText(s);
    v.setTextSize(size);
    v.setTextColor(color);
    v.setGravity(Gravity.CENTER_VERTICAL);
    v.setIncludeFontPadding(false);
    v.setTypeface(Typeface.create(Typeface.SANS_SERIF, medium ? 550 : 400, false));
    return v;
  }

  TextView one(String s, int size, int color, boolean medium) {
    TextView v = label(s, size, color, medium);
    v.setSingleLine(true);
    v.setHorizontallyScrolling(false);
    v.setEllipsize(TextUtils.TruncateAt.END);
    return v;
  }

  ImageView icon(int id, int color) {
    ImageView i = new ImageView(this);
    i.setImageResource(id);
    if (id != lilac_badge) i.setColorFilter(color);
    i.setScaleType(ImageView.ScaleType.FIT_CENTER);
    return i;
  }

  ImageView button(LinearLayout l, int id, String hint, Runnable r) {
    ImageView i = put(l, icon(id, fg), 48, 48, 0);
    i.setContentDescription(hint);
    pad(i, 12, 12);
    touch(i, 0, 24, r);
    Motion.press(i, .88f);
    i.setTooltipText(hint);

    return i;
  }

  LinearLayout pill(int id, String title, int color, int ink, Runnable r) {
    LinearLayout l = row();
    pad(l, 17, 12);
    l.setMinimumHeight(dp(48));
    l.setGravity(Gravity.CENTER);
    if (id != 0) {
      put(l, icon(id, ink), 21, 21, 0);
      gap(l, 8);
    }
    put(l, one(title, 14, ink, true), WRAP, WRAP, 0);
    touch(l, color, 30, r);
    Motion.press(l, .955f);

    return l;
  }

  @Override
  public void onTrimMemory(int level) {
    super.onTrimMemory(level);
    if (level >= TRIM_MEMORY_BACKGROUND || level == TRIM_MEMORY_RUNNING_CRITICAL) cache.evictAll();
    else if (level == TRIM_MEMORY_RUNNING_LOW) cache.trimToSize(cache.maxSize() / 2);
    if (level >= TRIM_MEMORY_BACKGROUND || level == TRIM_MEMORY_RUNNING_CRITICAL) previews.trim();
    thumbs.purge();
  }

  void toast(String text) {
    if (Looper.myLooper() == Looper.getMainLooper()
        && dialog == null
        && footer != null
        && !paused
        && !isDestroyed()) {
      notice(text, false);
      return;
    }
    Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
  }

  void hideKeyboard() {
    getSystemService(InputMethodManager.class).hideSoftInputFromWindow(frame.getWindowToken(), 0);
  }

  void go(int n) {
    if (!all && n != 0 && n != 6) {
      accessInfo();
      return;
    }
    hideKeyboard();
    selected.clear();
    page = n;
    scrollAt = 0;
    scrollY = 0;
    render();
  }

  void openDir(File f) {
    if (!all) {
      accessInfo();
      return;
    }
    navx.visit(f, true);
  }

  String title(File f) {
    Volumes.Drive drive = volumes.mounted.get(f);
    return f.equals(root)
        ? getString(R.string.internal_storage)
        : drive != null ? drive.name : f.getName();
  }

  @Override
  public void onBackPressed() {
    back();
  }

  void back() {
    if (dropPanel != null) {
      dismissDrop();
      return;
    }
    if (providers.awaitingFolder()) return;
    if (browseFab.isOpen()) {
      browseFab.close(true);
    } else if (selecting) {
      clearSelection();
    } else if (page == 6 && secure.up()) return;
    else if (page == 0 && previewHome) finishPreview(true);
    else if (page == 4 && albumDir != null) {
      albumDir = null;
      slideDirection = -1;
      render();
    } else if (page == 5) go(prev);
    else if (page == 1 && navx.pref("lastFolder", false) && !navx.past.isEmpty())
      navx.history(true);
    else if (page == 1 && !volumes.atRoot(dir)) openDir(dir.getParentFile());
    else if (page != 0) go(0);
    else moveTaskToBack(true);
  }

  void previewLayout() {
    settingsUi.refreshOnClose = false;
    close();
    previewHome = true;
    go(0);
  }

  void finishPreview(boolean edit) {
    previewHome = false;
    if (homeScroll != null) homeScroll.scrollTo(0, 0);
    render();
    if (edit) {
      settings();
      settingsUi.show(14);
    }
  }

  void refresh() {
    if (page == 4 && category >= 0) homeIndex.invalidate();
    if (listView != null) {
      scrollAt = listView.getFirstVisiblePosition();
      scrollY = listView.getChildCount() > 0 ? listView.getChildAt(0).getTop() : 0;
    }
    render();
  }

  void render() {
    cancelDrop();
    selectionSize.cancel();
    detailButton = null;
    rangeDrag.stop();
    dockMotion.reset();
    brand = null;
    if (page != 0 || !all) previewHome = false;
    if (!all && page != 6 && page != 7) page = 0;
    if (navx.tracking) navx.releaseGesture();
    epoch++;
    if (loading != null) loading.cancel(true);
    if (page != 0 && (!dir.isDirectory() || !valid(dir))) {
      dir = root;
      tabs.set(tab, root);
      saveTabs();
    }
    if (gallery()) {
      grid = prefs.getBoolean("mediaGrid", true);
      sort = prefs.getInt("mediaSort", 1);
    } else if (leavingGallery || page == 1) {
      grid = prefs.getBoolean("grid", false);
      sort = prefs.getInt(navx.sortKey(), prefs.getInt("sort", 0));
    }
    leavingGallery = gallery();
    if (selectionBar != null && selectionBar.getParent() == frame.getParent())
      ((ViewGroup) frame.getParent()).removeView(selectionBar);
    tree.detach();
    pageMotion.before();
    frame.removeAllViews();
    listView = navx.second = null;
    navx.secondaryBody = null;
    header = selectionBar = sortRow = rangeRow = null;
    searchChoices = null;
    selecting = !selected.isEmpty();
    if (page != 6) secure.reset();
    if (secure.unlocked) getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
    side.bind();
    if (page == 6) secure.show();
    else if (page == 7) toolbox.show();
    else if (page == 0) home();
    else explorer();
    browseExtras = null;
    footer = add(frame, col());
    footer.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> positionFeedback());
    updateFooter(false);
    browseFab.attachIfNeeded();
    pageMotion.after();
  }

  void updateFooter(boolean animate) {
    if (animate && footer.isLaidOut() && Motion.enabled()) {
      android.transition.Fade fade = new android.transition.Fade();
      fade.setDuration(165);
      fade.setInterpolator(Motion.EASE);
      android.transition.TransitionManager.beginDelayedTransition(footer, fade);
    }
    // Keep the dock mounted during transfers.
    boolean reuse = page == 1 && animate && browseExtras != null && dock != null;
    if (!reuse) {
      footer.removeAllViews();
      footer.setBackground(null);
      browseExtras = page == 1 ? add(footer, col()) : null;
    } else browseExtras.removeAllViews();
    LinearLayout extras = page == 1 ? browseExtras : footer;
    Background.Task transfer = Background.transfer();
    if (busy && transfer != null && transfer.owner == this) {
      banner.transferProgress(transfer, transfer.title.startsWith("Moving"));
    } else if (busy && deletion == null) {
      ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
      bar.setIndeterminate(true);
      put(extras, bar, MATCH, 6, 0);
    }
    if (!reuse && (page != 5 || selecting)) {
      footer.setBackground(
          new GradientDrawable(
              GradientDrawable.Orientation.TOP_BOTTOM,
              new int[] {bg & 0x00ffffff, (bg & 0x00ffffff) | 0xb0000000, bg}));
      LinearLayout holder = add(footer, row());
      holder.setClipToPadding(false); // Let the floating shadow extend into the bottom gap.
      holder.setGravity(Gravity.CENTER);
      holder.setClickable(true);
      holder.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);

      dock = new Dock(this, dock);
      put(holder, dock, WRAP, WRAP, 0);
    } else if (!reuse) dock = null;
    if (!reuse) music.mount();
    if (page == 1 && dock != null) dock.selectionState();
    dockMotion.layout();
    navx.updateHeaders();
  }

  void section(LinearLayout l, String s) {
    gap(l, 21);
    TextView v = add(l, label(s, 17, fg, true));
    pad(v, 4, 0);
    gap(l, 11);
  }

  String size(long n) {
    return android.text.format.Formatter.formatShortFileSize(this, n);
  }

  final HomeIndex homeIndex = new HomeIndex();
  HomeIndex.Result displayedHome;
  ScrollView homeScroll;
  LinearLayout connectedRows;

  void refreshConnectedRows() {
    if (connectedRows == null || !connectedRows.isAttachedToWindow()) return;
    connectedRows.removeAllViews();
    providers.shortcuts(
        connectedRows,
        new HomeLayout(this).shows(HomeLayout.STORAGE)
            ? Providers.Surface.HOME_WITH_METERS
            : Providers.Surface.HOME);
  }

  LinearLayout homeRecent, recentHead, homeStars;
  int recentLimit;
  boolean previewHome;
  TextView[] homeCounts, homeSizes;
  LinearLayout storageCard, internalStorageRow;
  final List<DriveMeter> driveMeters = new ArrayList<>();
  TextView homeUsed, homeFree, homeTotal;
  ProgressBar gauge;

  private void refreshStorage() {
    int request = ++storageRequest;
    File base = root;
    images.execute(
        () -> {
          long total = base.getTotalSpace(), free = base.getUsableSpace();
          ui.post(
              () -> {
                if (request == storageRequest
                    && all
                    && !isDestroyed()
                    && page == 0
                    && base.equals(root)) updateStorage(total, free);
              });
        });
  }

  void updateStorage(long total, long available) {
    if (gauge == null) return;
    storageRequest++;
    long free = Math.max(0, Math.min(total, available));
    long used = total - free;
    int progress = total <= 0 ? 0 : (int) Math.round(1000d * used / total);
    gauge.setProgress(progress, gauge.isLaidOut() && Motion.enabled());
    gauge.setContentDescription(
        total <= 0 ? "Storage unavailable" : Math.round(progress / 10f) + "% of storage used");
    homeUsed.setText(total <= 0 ? "—" : size(used));
    homeFree.setText(total <= 0 ? "—" : size(free));
    homeTotal.setText(total <= 0 ? "Unavailable" : size(total) + " total");
    for (DriveMeter meter : driveMeters) meter.refresh();
  }

  TextView metric(LinearLayout parent, String title, boolean primary) {
    LinearLayout column = put(parent, col(), 0, WRAP, 1);
    LinearLayout line = add(column, row());
    put(line, new View(this), 9, 9, 0)
        .setBackground(shape(primary ? accent : blend(panel, accent, .29f), 5));
    gap(line, 6);
    put(line, label(title, 14, sub, false), WRAP, WRAP, 0);
    gap(column, 3);
    return add(column, label("", 21, fg, true));
  }

  int homeTheme;
  int homeOptions;

  int homePalette() {
    return Objects.hash(bg, accent, fg);
  }

  void storageTouch(View row, Runnable open) {
    // Draw one continuous highlight over the whole row, including the meter and text.
    row.setForeground(new RippleDrawable(
        ColorStateList.valueOf(dark ? 0x30ffffff : 0x20000000), null, new ColorDrawable(Color.WHITE)));
    row.setOnClickListener(v -> open.run());
  }

  void styleStorage() {
    storageCard.setBackground(shape(panel, 22));
    storageCard.setClipToOutline(true);
    storageTouch(internalStorageRow, () -> openDir(root));
    styleMeter(gauge);
    for (DriveMeter drive : driveMeters) styleMeter(drive.gauge);
  }

  void styleMeter(ProgressBar gauge) {
    LayerDrawable meter =
        new LayerDrawable(
            new Drawable[] {
              shape(blend(panel, accent, .29f), 8),
              new ScaleDrawable(shape(accent, 8), Gravity.START, 1f, -1f)
            });
    meter.setId(0, android.R.id.background);
    meter.setId(1, android.R.id.progress);
    gauge.setProgressDrawable(meter);
    meter.getDrawable(1).setLevel(gauge.getProgress() * 10);
  }

  void home() {
    if (!all) {
      LinearLayout h = add(frame, row());
      pad(h, 16, 8);

      put(h, icon(mark, accent), 44, 44, 0);
      put(h, one("Lilac Files", 23, fg, true), 0, WRAP, 1);
      ScrollView access = put(frame, new ScrollView(this), MATCH, 0, 1);
      access.setFillViewport(true);
      body = col();
      access.addView(body);
      body.setGravity(Gravity.CENTER);
      pad(body, 24, 12);
      put(body, icon(ic_folder_open, accent), 56, 56, 0);
      gap(body, 16);
      put(body, label("Connect phone storage", 21, fg, true), WRAP, WRAP, 0);
      TextView detail =
          add(
              body,
              label(
                  "Allow file access to browse folders, manage files and import backups.",
                  15,
                  sub,
                  false));
      detail.setGravity(Gravity.CENTER);
      pad(detail, 8, 16);
      put(body, pill(ic_storage, "Connect storage", chip, onChip, this::accessInfo), WRAP, WRAP, 0);
      gap(body, 10);
      put(
          body,
          pill(ic_folder_shared, "Connect folder", panel, fg, providers::locations),
          WRAP,
          WRAP,
          0);
      gap(body, 10);
      // Before storage access is granted, the Locations drawer is unavailable.
      if (!side.wide()) {
        put(body, pill(ic_settings, "Settings", panel, fg, this::settings), WRAP, WRAP, 0);
        gap(body, 10);
      }
      providers.shortcuts(body, Providers.Surface.FOLDERS_ONLY);
      return;
    }
    boolean sameScope = root.equals(homeIndex.root) && hidden == homeIndex.hidden;
    HomeLayout layout = new HomeLayout(this);
    int options =
        Objects.hash(
            all,
            providers.revision,
            volumes.revision,
            side.contentWidth(),
            layout.key(),
            previewHome,
            true,
            navx.pref("extension", true),
            navx.pref("fullName", false),
            true);
    int theme = homePalette();
    if (launchingHome && first) homeIndex.hydrate(this);
    else homeIndex.request(this);
    if (sameScope && homeScroll != null && homeTheme == theme && homeOptions == options) {
      homeScroll.animate().cancel();
      homeScroll.setTranslationX(0);
      homeRecent.animate().cancel();
      homeRecent.setAlpha(1);
      put(frame, homeScroll, MATCH, 0, 1);
      body = (LinearLayout) homeScroll.getChildAt(0);
      brand = body.getChildAt(0);
      header = recentHead;
      buildSelectionBar();
      refreshStorage();
      updateCells(homeRecent);
      refreshRecent();
      homeStars.removeAllViews();
      layout.starred(homeStars);
      if (homeIndex.result != null) bindHome(homeIndex.result);
      return;
    }
    homeTheme = theme;
    homeOptions = options;
    displayedHome = null;
    ScrollView scroll = homeScroll = put(frame, new ScrollView(this), MATCH, 0, 1);
    scroll.setVerticalScrollBarEnabled(false);
    dockMotion.watch(scroll);
    body = col();
    scroll.addView(body);
    pad(body, 18, 10);
    LinearLayout h = add(body, row());
    brand = h;
    ImageView locations = put(h, icon(mark, accent), 48, 48, 0);
    locations.setContentDescription("Locations");
    touch(locations, 0, 24, navx::drawer);
    gap(h, 6);
    TextView wordmark = put(h, one("Lilac Files", 25, fg, true), 0, 44, 1);
    wordmark.setAutoSizeTextTypeUniformWithConfiguration(14, 25, 1, 2);
    LinearLayout actions = actionGroup(h);
    if (previewHome) {
      wordmark.setText("Preview");
      button(actions, ic_edit, "Edit layout", () -> finishPreview(true));
      button(actions, ic_check, "Done", () -> finishPreview(false));
    } else {
      button(actions, ic_search, "Search files", this::search).setTag("searchAnchor");
    }
    gap(body, 17);
    LinearLayout[] parts = new LinearLayout[HomeLayout.names.length];
    for (int i = 0; i < parts.length; i++) parts[i] = col();
    recentLimit = layout.limit;
    storageCard = add(parts[HomeLayout.STORAGE], col());
    internalStorageRow = add(storageCard, col());
    pad(internalStorageRow, 18, 15);
    Configuration config = getResources().getConfiguration();
    if (side.contentWidth() >= 380 && config.fontScale <= 1.1f) {
      LinearLayout heading = add(internalStorageRow, row());
      put(heading, label(getString(R.string.internal_storage), 18, fg, true), 0, WRAP, 1);
      gap(heading, 8);
      homeTotal = put(heading, label("", 14, sub, false), WRAP, WRAP, 0);
    } else {
      add(internalStorageRow, label(getString(R.string.internal_storage), 18, fg, true));
      gap(internalStorageRow, 4);
      homeTotal = add(internalStorageRow, label("", 14, sub, false));
    }
    gap(internalStorageRow, 10);
    gauge =
        put(
            internalStorageRow,
            new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal),
            MATCH,
            12,
            0);
    gauge.setMax(1000);
    gap(internalStorageRow, 10);
    LinearLayout values = add(internalStorageRow, row());
    homeUsed = metric(values, getString(R.string.used), true);
    gap(values, 8);
    put(values, new View(this), 1, 34, 0).setBackground(shape(line, 1));
    gap(values, 16);
    homeFree = metric(values, getString(R.string.free), false);
    driveMeters.clear();
    if (layout.shows(HomeLayout.STORAGE) && !volumes.mounted.isEmpty()) {

      View divider = put(storageCard, new View(this), MATCH, 1, 0);
      divider.setBackground(shape(line, 0));
      ((LinearLayout.LayoutParams) divider.getLayoutParams()).setMargins(dp(18), 0, dp(18), 0);
      for (Volumes.Drive d : volumes.shortcuts())
        if (d.root != null) driveMeters.add(new DriveMeter(this, d));
      if (!driveMeters.isEmpty()) {
        View last = driveMeters.get(driveMeters.size() - 1).row;
        last.setPadding(dp(18), dp(11), dp(18), dp(18));
      }
    }
    styleStorage();
    if (homeIndex.result == null || homeIndex.result.total <= 0) {
      homeTotal.setText("…");
      homeFree.setText("—");
      homeUsed.setText("—");
      refreshStorage();
    }
    layout.storageTools(parts[HomeLayout.TOOLS]);
    connectedRows = parts[HomeLayout.CONNECTED];
    if (layout.shows(HomeLayout.CONNECTED)) {
      providers.shortcuts(
          connectedRows,
          layout.shows(HomeLayout.STORAGE)
              ? Providers.Surface.HOME_WITH_METERS
              : Providers.Surface.HOME);
    }
    LinearLayout categories = parts[HomeLayout.CATEGORIES];
    if (layout.categories != 0) {
      add(categories, label(getString(R.string.categories), 17, fg, true));
      gap(categories, 10);
    }
    TextView[] counts = homeCounts = new TextView[6];
    homeSizes = new TextView[6];
    int columns = side.contentWidth() >= 700 ? 6 : Integer.bitCount(layout.categories) == 4 ? 2 : 3;
    LinearLayout row = null;
    int placed = 0;
    for (int i = 0; i < 6; i++) {
      if ((layout.categories & (1 << i)) == 0) continue;
      final int n = i;
      if (placed++ % columns == 0) {
        if (placed > 1) gap(categories, 8);
        row = add(categories, row());
      } else gap(row, 8);
      LinearLayout tile = put(row, col(), 0, WRAP, 1);
      int pad = side.contentWidth() < 380 ? 8 : 12;
      pad(tile, pad, 13);
      Motion.press(tile, .95f);
      touch(
          tile,
          pastels[i],
          23,
          () -> {
            category = n;
            go(4);
          });

      LinearLayout metrics = add(tile, row());
      put(metrics, icon(symbols[i], tints[i]), 26, 26, 0);
      gap(metrics, 3);
      homeSizes[i] = put(metrics, one("", 11, tints[i], true), 0, 26, 1);
      homeSizes[i].setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
      homeSizes[i].setAutoSizeTextTypeUniformWithConfiguration(9, 11, 1, 2);
      gap(tile, 11);
      TextView title = add(tile, one(kinds[i], 14, tints[i], true));
      title.setAutoSizeTextTypeUniformWithConfiguration(10, 14, 1, 2);
      gap(tile, 4);
      counts[i] = add(tile, one("…", 12, tints[i], false));
    }
    QuickAccess.tiles(
        this, parts[HomeLayout.QUICK], null, QuickAccess.labels, QuickAccess.icons, 3);
    LinearLayout recent = parts[HomeLayout.RECENT];
    header = recentHead = add(recent, row());
    pad(recentHead, 4, 2);
    put(recentHead, label(getString(R.string.recent_files), 17, fg, true), 0, WRAP, 1);
    button(
        recentHead,
        ic_arrow_forward,
        "All recent files",
        () -> {
          category = -1;
          recentOpenedTab = !history.isSmartDefault();
          go(4);
        });
    buildSelectionBar();
    homeStars = parts[HomeLayout.STARS];
    layout.starred(homeStars);
    homeRecent = add(recent, col());
    layout.mount(body, parts);
    refreshRecent();
    homeRecent.setBackground(shape(panel, 24));
    if (homeIndex.result != null) bindHome(homeIndex.result);
  }

  void bindHome(HomeIndex.Result data) {
    if (data == displayedHome || (selecting && homeRecent.getChildCount() > 0)) return;
    HomeIndex.Result prior = displayedHome;
    displayedHome = data;
    if (data.total > 0 && (prior == null || prior.total != data.total || prior.free != data.free))
      updateStorage(data.total, data.free);
    for (int i = 0; i < 6; i++) {
      if (homeSizes[i] == null) continue;
      int n = data.counts[i];
      if (prior == null || prior.bytes[i] != data.bytes[i]) {
        homeSizes[i].setText(data.bytes[i] == 0 ? "" : size(data.bytes[i]));
        if (prior != null) Motion.fade(homeSizes[i]);
      }
      if (prior == null || prior.counts[i] != n)
        homeCounts[i].setText(n + (n == 1 ? " file" : " files"));
    }
  }

  private void refreshRecent() {
    int request = ++recentRequest;
    if (homeRecent == null || homeRecent.getParent() == null || selecting || !all) return;
    List<File> roots = volumes.roots();
    boolean show = hidden;
    int limit = recentLimit;
    scan.execute(() -> {
      List<HomeIndex.Entry> rows = history.readHome(roots, show, limit);
      ui.post(() -> {
        if (request != recentRequest || isDestroyed() || page != 0 || selecting || homeRecent == null)
          return;
        if (rows.size() == homeRecent.getChildCount() && !rows.isEmpty()) {
          boolean same = true;
          for (int i = 0; i < rows.size(); i++) {
            View child = homeRecent.getChildAt(i);
            if (!(child instanceof FileCell) || !rows.get(i).matches(((FileCell) child).recentEntry)) {
              same = false;
              break;
            }
          }
          if (same) return;
        }
        boolean firstRows = homeRecent.getChildCount() == 0;
        homeRecent.removeAllViews();
        if (rows.isEmpty())
          pad(
              add(
                  homeRecent,
                  label(
                      history.isSmartDefault()
                          ? "New downloads, screenshots and documents will appear here."
                          : "Files you open in Lilac will appear here.",
                      15,
                      sub,
                      false)),
              18,
              18);
        for (HomeIndex.Entry entry : rows) {
          FileCell cell = new FileCell(this, false, false);
          cell.recentEntry = entry;
          add(homeRecent, cell.bind(entry.file, entry));
        }
        if (firstRows && homeRecent.isAttachedToWindow()) Motion.fade(homeRecent);
      });
    });
  }

  boolean walk(File start, boolean show, List<File> out, String text, int kind, int[] count) {
    return walk(start, show, out, text, kind, count, true);
  }

  boolean walk(
      File start,
      boolean show,
      List<File> out,
      String text,
      int kind,
      int[] count,
      boolean recursive) {
    ArrayDeque<File> queue = new ArrayDeque<>();
    queue.add(start);
    int visited = 0;
    while (!queue.isEmpty()) {
      if (Thread.currentThread().isInterrupted()) return true;
      File d = queue.remove();
      File[] items = d.listFiles();
      if (items == null) continue;
      for (File f : items) {
        if (++visited > 60000 || Thread.currentThread().isInterrupted()) return true;
        if (f.getName().equalsIgnoreCase(Disk.BIN)
            || (!show && f.isHidden())
            || Files.isSymbolicLink(f.toPath())) continue;
        if (f.isDirectory()) {
          if (recursive) queue.add(f);
          if (!text.isEmpty() && f.getName().toLowerCase(Locale.ROOT).contains(text)) out.add(f);
        } else {
          int k = Disk.kind(f);
          if (count != null) count[k]++;
          if ((kind == -1 || k == kind) && f.getName().toLowerCase(Locale.ROOT).contains(text))
            out.add(f);
        }
      }
    }
    return false;
  }

  void search() {
    tools.preset = tools.days = 0;
    tools.types = 0;
    tools.minBytes = 0;
    tools.recursive = prefs.getBoolean("recursive", true);
    prev = page;
    query = "";
    go(5);
  }

  ImageView tonalButton(LinearLayout row, int id, String label, Runnable click, boolean selected) {
    ImageView icon = button(row, id, label, click);
    icon.setColorFilter(selected ? onChip : fg);
    touch(icon, selected ? chip : panel, 24, click);
    icon.setBackground(new InsetDrawable(icon.getBackground(), dp(4)));
    pad(icon, 13, 13);
    return icon;
  }

  LinearLayout actionGroup(LinearLayout row) {
    LinearLayout group = put(row, row(), WRAP, 48, 0);
    group.setBackground(new InsetDrawable(shape(panel, 24), 0, dp(4), 0, dp(4)));
    return group;
  }

  void explorer() {
    LinearLayout h = header = add(frame, page == 5 ? new SearchBar(this) : row());
    if (page == 5) {
      LinearLayout.LayoutParams margins = (LinearLayout.LayoutParams) h.getLayoutParams();
      int gap = dp(side.shortWindow() ? 2 : 10);
      margins.setMargins(dp(14), gap, dp(14), gap);
    } else pad(h, 10, side.shortWindow() ? 1 : 6);
    buildSelectionBar();
    explorerContent(h);
  }

  void buildSelectionBar() {
    selectionBar = row();
    if (page == 0) {
      ((ViewGroup) frame.getParent()).addView(selectionBar, DeleteBanner.layout(this));
      selectionBar.setElevation(dp(5));
      selectionBar.setClickable(true);
    } else add(frame, selectionBar);
    pad(selectionBar, 10, page == 5 ? 4 : 6);
    if (page == 0) selectionBar.setBackground(shape(chip, 27));
    else selectionBar.setBackgroundColor(raised);
    selectionBar.setMinimumHeight(dp(page == 5 ? 58 : 56));
    tonalButton(selectionBar, ic_close, "Cancel selection", this::clearSelection, true);
    gap(selectionBar, 8);
    LinearLayout summary = put(selectionBar, col(), 0, WRAP, 1);
    selectionCount = add(summary, one("", page == 0 ? 15 : 19, page == 0 ? onChip : fg, true));
    selectionBytes = add(summary, one("", 12, page == 0 ? onChip : accent, true));
    selectionBytes.setVisibility(View.GONE);
    selectionBytes.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    selectionCount.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    int[] actions = Dock.selectionActions(this);
    if (side.shortWindow() || page == 5 || page == 0) {
      if (!Dock.contains(actions, 7))
        button(selectionBar, ic_select_all, "Select all", this::selectAll);
      if (page != 0 && !Dock.contains(actions, 17))
        button(selectionBar, ic_target, "Invert", tools::invert);
    }
    if (page != 3 && !Dock.contains(actions, 14)) {
      ImageView more = button(selectionBar, ic_more_vert, "Selection options", () -> {});
      more.setTag("selectionMore");
      more.setOnClickListener(this::selectionOptions);
    }
    showSelectionHeader();
    selectionSize.update();
  }

  void showSelectionHeader() {
    if (page != 0) header.setVisibility(selecting ? View.GONE : View.VISIBLE);
    selectionBar.setVisibility(selecting ? View.VISIBLE : View.GONE);
    if (selecting)
      selectionCount.setText(selected.isEmpty() ? "Select files" : selected.size() + " selected");
  }

  void explorerContent(LinearLayout h) {
    if (page == 5) {
      button(h, ic_arrow_back, "Back", this::back);
      EditText input = put(h, new EditText(this), 0, 50, 1);
      input.setText(query);
      input.setTextColor(fg);
      input.setHintTextColor(sub);
      input.setBackground(null);
      input.setSingleLine();

      input.setSelection(query.length());
      input.setTextSize(16);
      input.setImeOptions(
          android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
              | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
      input.setOnEditorActionListener(
          (v, a, e) -> {
            hideKeyboard();
            return true;
          });
      String normalHint =
          "Search " + (prev == 1 && tools.preset == 0 && !dir.equals(root) ? title(dir) : "files");
      input.setHint(
          smartSearchMode ? "Find words inside text, code or documents" : normalHint);
      ImageView clear =
          button(
              h,
              ic_close,
              "Clear search",
              () -> {
                input.setText("");
                input.requestFocus();
                getSystemService(InputMethodManager.class).showSoftInput(input, 0);
              });
      clear.setVisibility(query.isEmpty() ? View.GONE : View.VISIBLE);
      if (Modules.installed(this, Modules.SEARCH)) {
        ImageView smartBtn =
            button(
                h,
                ic_find_in_page,
                "Smart search",
                () -> {});
        Runnable styleSmart =
            () -> {
              smartBtn.setBackground(smartSearchMode ? shape(accent, 20) : shape(0, 20));
              smartBtn.setColorFilter(smartSearchMode ? onAccent : fg);
              input.setHint(
                  smartSearchMode ? "Find words inside text, code or documents" : normalHint);
            };
        styleSmart.run();
        smartBtn.setOnClickListener(
            v -> {
              smartSearchMode = !smartSearchMode;
              styleSmart.run();
              if (Motion.enabled()) {
                v.animate().scaleX(0.9f).scaleY(0.9f).setDuration(80).withEndAction(
                    () -> v.animate().scaleX(1f).scaleY(1f).setDuration(120).start()).start();
                body.setAlpha(0.35f);
                body.animate().alpha(1f).setDuration(180).setInterpolator(Motion.EASE).start();
              }
              load();
            });
      }
      ImageView filters =
          tonalButton(h, ic_tune, "Search filters", () -> searchChoices.filters(), true);
      searchChoices = new SearchControls(this, filters);
      input.addTextChangedListener(
          new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

            public void onTextChanged(CharSequence s, int a, int b, int c) {}

            public void afterTextChanged(Editable e) {
              if (header != h || page != 5) return;
              query = e.toString();
              clear.setVisibility(query.isEmpty() ? View.GONE : View.VISIBLE);
              // Results for the previous query must not remain selectable during debounce.
              body.removeAllViews();
              listView = null;
              int id = ++epoch;
              if (loading != null) loading.cancel(true);
              ui.postDelayed(
                  () -> {
                    if (epoch == id) load();
                  },
                  120);
            }
          });
      if (query.isEmpty()
          && !selecting
          && tools.preset == 0
          && tools.days == 0
          && tools.types == 0
          && tools.minBytes == 0)
        input.post(
            () -> {
              if (header != h || !input.isAttachedToWindow() || page != 5) return;
              input.requestFocus();
              getSystemService(InputMethodManager.class).showSoftInput(input, 0);
            });
    } else {
      if (page == 1)
        tonalButton(
            h,
            ic_arrow_upward,
            "Up",
            () -> {
              if (volumes.atRoot(dir)) go(0);
              else openDir(dir.getParentFile());
            },
            true);
      else tonalButton(h, ic_arrow_back, "Back", this::back, true);
      gap(h, 8);
      String name =
          page == 1
              ? (navx.dual() ? getString(R.string.browse) : title(dir))
              : page == 2
                  ? getString(R.string.starred)
                  : page == 3
                      ? getString(R.string.bin)
                      : albumDir != null
                          ? title(albumDir)
                          : category < 0 ? getString(R.string.recent_files) : kinds[category];
      TextView head = put(h, one(name, 21, fg, true), 0, WRAP, 1);
      if (page == 1) {
        touch(head, 0, 12, navx::path);
        head.setOnLongClickListener(
            v -> {
              tools.copyPath(dir);
              return true;
            });
      }
      gap(h, 6);
      LinearLayout actions = actionGroup(h);
      if (page != 3) button(actions, ic_search, "Search", this::search).setTag("searchAnchor");
      if (side.shortWindow()) {
        button(
            actions,
            page == 3 ? ic_delete_forever : ic_sort,
            page == 3 ? "Empty bin" : "Sort",
            page == 3 ? this::emptyBin : this::sorting);
        layoutToggle =
            button(
                actions,
                grid ? ic_view_list : ic_grid_view,
                grid ? "List view" : "Grid view",
                this::changeLayout);
        if (folderCategory()) addCategoryFolderToggle(actions);
      }
      if (page == 1 && side.shortWindow()) {
        dualButton(actions);
        button(actions, ic_refresh, "Refresh", this::refreshFiles);
      }
      if (page == 3) button(actions, ic_settings, "Settings", this::settings);
      else if (page == 1 || page == 4) {
        detailButton = button(actions, ic_info, "List details", listDetails::show);
        listDetails.tint();
      } else button(actions, ic_more_vert, "More options", this::options);
    }
    boolean showTabs = page == 1 && !navx.dual() && !side.shortWindow() && navx.pref("tabs", true);
    if (page == 5) {
      add(frame, searchChoices);
      frame.requestApplyInsets();
    }
    if (page != 5 && !side.shortWindow()) {
      LinearLayout tools = sortRow = add(frame, row());
      rangeRow = add(frame, row());
      pad(rangeRow, 16, 1);
      rangeRow.setMinimumHeight(dp(58));
      put(rangeRow, one("Swipe across to select", 13, sub, false), 0, WRAP, 1);
      int[] actions = Dock.selectionActions(this);
      if (!Dock.contains(actions, 7))
        tonalButton(rangeRow, ic_select_all, "Select all", this::selectAll, true);
      if (!Dock.contains(actions, 17)) {
        gap(rangeRow, 8);
        tonalButton(rangeRow, ic_target, "Invert selection", this.tools::invert, true);
      }
      tools.setVisibility(selecting ? View.GONE : View.VISIBLE);
      rangeRow.setVisibility(selecting ? View.VISIBLE : View.GONE);
      pad(tools, 12, 5);
      int groupBy = SearchControls.groupMode(this);
      String txt =
          page == 3
              ? "Empty bin"
              : page == 4 && category < 0
                  ? "Last opened"
                  : SORT[sort] + (groupBy > 0 ? " · " + SearchControls.GROUPS[groupBy] : "");
      LinearLayout sortSlot = put(tools, row(), 0, WRAP, 1);
      gap(tools, 6);
      if (page == 4 && category < 0) {
        LinearLayout seg = put(sortSlot, row(), WRAP, WRAP, 0);
        seg.setBackground(shape(raised, 22));
        pad(seg, 3, 3);
        String[] modeLabels = {"Recent", "Opened"};
        for (int i = 0; i < 2; i++) {
          final boolean openedMode = i == 1;
          boolean on = recentOpenedTab == openedMode;
          TextView chipView = put(seg, one(modeLabels[i], 13, on ? onAccent : sub, true), WRAP, 36, 0);
          chipView.setGravity(Gravity.CENTER);
          pad(chipView, 14, 0);
          touch(
              chipView,
              on ? accent : 0,
              19,
              () -> {
                if (recentOpenedTab == openedMode) return;
                recentOpenedTab = openedMode;
                render();
              });
          Motion.press(chipView, .96f);
          if (i == 0) gap(seg, 3);
        }
      } else {
        LinearLayout sortButton =
            put(
                sortSlot,
                pill(
                    page == 3 ? ic_delete_forever : ic_sort,
                    txt,
                    chip,
                    onChip,
                    page == 3 ? this::emptyBin : this::sorting),
                WRAP,
                WRAP,
                0);
        sortButton.setBackground(new InsetDrawable(sortButton.getBackground(), 0, dp(4), 0, dp(4)));
        pad(sortButton, 14, 8);
        sortButton.setContentDescription(txt);
      }
      LinearLayout views = actionGroup(tools);
      if (folderCategory()) addCategoryFolderToggle(views);
      if (page == 1 && !navx.pref("pullHidden", true)) {
        ImageView reveal =
            button(views, hidden ? ic_visibility : ic_visibility_off, "Hidden files", navx::hidden);
        reveal.setSelected(hidden);
        reveal.setColorFilter(hidden ? accent : fg);
      }
      layoutToggle =
          button(
              views,
              grid ? ic_view_list : ic_grid_view,
              grid ? "List view" : "Grid view",
              this::changeLayout);
      if (page == 1) dualButton(views);
      button(views, ic_refresh, "Refresh", this::refreshFiles);
    }
    if (showTabs && tabs.size() > 1) navx.bars();
    if (page == 1
        && !volumes.atRoot(dir)
        && !side.shortWindow()
        && !navx.dual()
        && navx.pref("crumbs", true)) {
      LinearLayout pathRow = add(frame, row());
      HorizontalScrollView sc = put(pathRow, new HorizontalScrollView(this), 0, WRAP, 1);
      if (showTabs && tabs.size() == 1) {
        tonalButton(pathRow, ic_add, "New tab", () -> navx.newTab(root), false);
        gap(pathRow, 10);
      }
      sc.setHorizontalScrollBarEnabled(false);
      LinearLayout crumbs = row();
      sc.addView(crumbs);
      pad(crumbs, 8, 0);
      ArrayDeque<File> path = new ArrayDeque<>();
      for (File f = dir; f != null; f = f.getParentFile()) {
        path.push(f);
        if (volumes.atRoot(f)) break;
      }
      for (File f : path) {
        if (crumbs.getChildCount() > 0) put(crumbs, icon(ic_chevron_right, sub), 16, 16, 0);
        TextView crumb =
            put(
                crumbs,
                one(title(f), 13, f.equals(dir) ? accent : sub, f.equals(dir)),
                WRAP,
                40,
                0);
        pad(crumb, 12, 0);
        crumb.setMaxWidth(dp(200));
        navx.drop(crumb, f);
        touch(
            crumb,
            0,
            22,
            () -> {
              if (f.equals(dir)) navx.path();
              else openDir(f);
            });
      }
      sc.post(() -> sc.fullScroll(View.FOCUS_RIGHT));
    }
    if (page == 3 && prefs.getBoolean(BinCleanup.ENABLED, true)) {
      TextView policy =
          add(frame, label("Items are permanently deleted after 30 days", 13, sub, false));
      pad(policy, 18, 5);
    }
    navx.setupBody();
  }

  void message(int symbol, String header, String detail) {
    body.removeAllViews();
    LinearLayout state = put(body, col(), MATCH, 0, 1);
    state.setGravity(Gravity.CENTER);
    pad(state, 18, 0);
    ImageView im = put(state, icon(symbol, accent), 72, 72, 0);
    im.setBackground(shape(chip, 28));
    pad(im, 18, 18);
    gap(state, 16);
    TextView h = add(state, label(header, 21, fg, true));
    h.setGravity(Gravity.CENTER);
    gap(state, 7);
    TextView v = add(state, label(detail, 14, sub, false));
    v.setGravity(Gravity.CENTER);
    Motion.enter(state, 0, dp(8));
  }

  void restrictedLocationMessage(File target, String detail) {
    boolean restrictedAndroid = RootAccess.isRestrictedAndroidDir(volumes.rootFor(target), target);
    if (restrictedAndroid
        && (prefs.getBoolean("rootAccess", false) || prefs.getBoolean("shizukuAccess", false))) {
      RootBrowser.open(this, target);
    }
    message(ic_lock_fill, "Can’t open location", detail);
    if (body.getChildCount() == 0 || !(body.getChildAt(0) instanceof LinearLayout)) return;
    LinearLayout state = (LinearLayout) body.getChildAt(0);
    gap(state, 18);
    LinearLayout actions = put(state, col(), WRAP, WRAP, 0);
    actions.setGravity(Gravity.CENTER_HORIZONTAL);
    LinearLayout rootBtn =
        pill(
            ic_terminal,
            "Open with Root (su)",
            accent,
            onAccent,
            () -> {
              toast("Requesting root access…");
              scan.submit(
                  () -> {
                    boolean ok = RootAccess.requestRoot();
                    ui.post(
                        () -> {
                          if (isDestroyed()) return;
                          if (ok) {
                            prefs.edit().putBoolean("rootAccess", true).apply();
                            RootBrowser.open(this, target);
                          } else {
                            toast("Root access denied or unavailable");
                          }
                        });
                  });
            });
    put(actions, rootBtn, WRAP, WRAP, 0);
    gap(actions, 10);
    LinearLayout shizukuBtn =
        pill(
            ic_enhanced_encryption,
            "Open with Shizuku",
            chip,
            onChip,
            () -> {
              scan.submit(
                  () -> {
                    boolean ready = RootAccess.ensureShizuku(this);
                    ui.post(
                        () -> {
                          if (isDestroyed()) return;
                          if (ready) {
                            prefs.edit().putBoolean("shizukuAccess", true).apply();
                            RootBrowser.open(this, target);
                          } else if (ShizukuBridge.isRunning(this)) {
                            toast("Grant permission in Shizuku, then tap again");
                          } else {
                            toast("Start Shizuku first to use Shizuku access");
                          }
                        });
                  });
            });
    put(actions, shizukuBtn, WRAP, WRAP, 0);
    if (restrictedAndroid) {
      gap(actions, 10);
      LinearLayout safBtn =
          pill(
              ic_folder_open,
              "Open with Android picker",
              raised,
              fg,
              () -> providers.connect(target));
      put(actions, safBtn, WRAP, WRAP, 0);
    }
  }

  Set<String> stars() {
    return new HashSet<>(prefs.getStringSet("stars", Collections.emptySet()));
  }

  List<String> orderedStars() {
    Set<String> active = stars();
    List<String> out = new ArrayList<>();
    try {
      JSONArray saved = new JSONArray(prefs.getString("starOrder", "[]"));
      for (int i = 0; i < saved.length(); i++) {
        String p = saved.getString(i);
        if (active.remove(p)) out.add(p);
      }
    } catch (Exception ignored) {
    }
    List<String> rest = new ArrayList<>(active);
    rest.sort(String.CASE_INSENSITIVE_ORDER);
    out.addAll(rest);
    return out;
  }

  void saveStarOrder(List<String> ordered) {
    persistStarOrder(ordered);
    side.bind();
    if (page == 2) refresh();
  }

  void persistStarOrder(List<String> ordered) {
    prefs.edit().putString("starOrder", new JSONArray(ordered).toString()).apply();
    if (page == 0 && homeStars != null) {
      homeStars.removeAllViews();
      new HomeLayout(this).starred(homeStars);
    }
  }

  List<File> binItems() throws IOException {
    List<File> items = BinCleanup.items(prefs, bin(root));
    for (File drive : volumes.mounted.keySet()) {
      try {
        File location = bin(drive);
        Disk.safe(location);
        items.addAll(BinCleanup.items(prefs, location));
      } catch (IOException | SecurityException ignored) {
        /* An ejected drive must not hide the internal Bin. */
      }
    }
    return items;
  }

  File bin(File base) {
    return new File(base, Disk.BIN);
  }

  void emptyList(int p, boolean truncated) {
    if (p == 4 && category < 0) {
      message(
          ic_history,
          recentOpenedTab ? "No opened files yet" : "No recent files",
          recentOpenedTab
              ? "Files you open in Lilac will appear here."
              : "New downloads, screenshots and documents will appear here.");
      return;
    }
    message(
        p == 2 ? ic_star : p == 3 ? ic_delete : p == 5 ? ic_search : ic_folder_open,
        p == 2
            ? "No stars yet"
            : p == 3
                ? "Your bin is empty"
                : p == 5 ? "No matches" : p == 1 ? "Empty folder" : "No files here",
        truncated
            ? "Search limit reached. Try a smaller folder."
            : p == 2
                ? "Star a file or folder from its menu."
                : p == 3
                    ? "Move files here to restore them later."
                    : p == 5
                        ? "Try a shorter name or clear a filter."
                        : p == 1
                            ? "Use + to create a folder or import files."
                            : "Try another category or storage location.");
  }

  Set<File> omissions = new HashSet<>();

  // Query only on the scan worker. A player returning to Audio shouldn't rebuild the screen.
  private long mediaGeneration() {
    try {
      return MediaStore.getGeneration(this, MediaStore.VOLUME_EXTERNAL_PRIMARY);
    } catch (RuntimeException unavailable) {
      return -1;
    }
  }

  private void checkCategoryOnReturn() {
    FileRows rows = (FileRows) listView.getAdapter();
    int ticket = epoch;
    long before = rows.folderStamp;
    long age = SystemClock.elapsedRealtime() - rows.loadedAt;
    List<java.util.function.BooleanSupplier> checks = new ArrayList<>();
    FileRows.visibleChecks(checks, listView);
    scan.execute(
        () -> {
          long now = mediaGeneration();
          // Providers without generation support still get periodic background reconciliation.
          boolean changed = now != before || (now < 0 && age >= 60000);
          for (java.util.function.BooleanSupplier check : checks) {
            if (changed || Thread.currentThread().isInterrupted()) break;
            changed = check.getAsBoolean();
          }
          if (!changed) return;
          ui.post(
              () -> {
                if (ticket != epoch
                    || page != 4
                    || isDestroyed()
                    || paused
                    || busy
                    || selecting
                    || listView == null
                    || listView.getAdapter() != rows) return;
                homeIndex.invalidate();
                load(true);
              });
        });
  }

  private void checkFolderOnReturn() {
    int ticket = epoch;
    File primary = dir;
    File secondary = navx.dual() ? navx.other : null;
    List<java.util.function.BooleanSupplier> checks = new ArrayList<>();
    FileRows.addChecks(checks, listView, primary);
    if (secondary != null) {
      if (navx.second != null) FileRows.addChecks(checks, navx.second, secondary);
      else {
        long before = navx.emptyFolderStamp;
        checks.add(() -> before == 0 || FileRows.stamp(secondary) != before);
      }
    }
    scan.execute(
        () -> {
          for (java.util.function.BooleanSupplier changed : checks) {
            if (Thread.currentThread().isInterrupted()) return;
            if (!changed.getAsBoolean()) continue;
            ui.post(
                () -> {
                  if (ticket == epoch && page == 1 && !isDestroyed() && !paused && !busy)
                    refreshFiles();
                });
            return;
          }
        });
  }

  void refreshFiles() {
    listDetails.invalidateFolders();
    if (page != 1 || listView == null || !valid(dir) || !dir.isDirectory()) {
      refresh();
      return;
    }
    if (loading != null) loading.cancel(true);
    load(true);
    if (navx.dual()) navx.loadOther();
    if (tree.list != null) tree.refreshBranches();
  }

  private void loadInlineSmartSearch(int id, File scope, String q, boolean recursive) {
    LinearLayout controls = add(body, col());
    pad(controls, 14, 4);
    LinearLayout chips = add(controls, row());
    String[] labels = {"Any date", "7 days", "30 days", "Custom"};
    for (int i = 0; i < labels.length; i++) {
      final int mode = i;
      boolean active = smartDateMode == mode;
      LinearLayout chipBtn = pill(0, labels[i], active ? accent : panel, active ? onAccent : fg, () -> {
        smartDateMode = mode;
        load();
      });
      put(chips, chipBtn, WRAP, WRAP, 0);
      if (i < labels.length - 1) gap(chips, 8);
    }
    if (smartDateMode == 3) {
      gap(controls, 8);
      LinearLayout dates = add(controls, row());
      EditText fromIn = organize.input(dates, "From YYYY-MM-DD", smartFromText);
      gap(dates, 8);
      EditText toIn = organize.input(dates, "To YYYY-MM-DD", smartToText);
      TextWatcher tw =
          new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

            public void onTextChanged(CharSequence s, int a, int b, int c) {}

            public void afterTextChanged(Editable e) {
              smartFromText = fromIn.getText().toString();
              smartToText = toIn.getText().toString();
              int nextId = ++epoch;
              if (loading != null) loading.cancel(true);
              ui.postDelayed(
                  () -> {
                    if (epoch == nextId && smartSearchMode && page == 5) load();
                  },
                  280);
            }
          };
      fromIn.addTextChangedListener(tw);
      toIn.addTextChangedListener(tw);
    }
    gap(controls, 8);
    long fromMs = 0, toMs = 0;
    if (smartDateMode == 1) fromMs = System.currentTimeMillis() - 7L * 86400000L;
    else if (smartDateMode == 2) fromMs = System.currentTimeMillis() - 30L * 86400000L;
    else if (smartDateMode == 3) {
      fromMs = ContentSearch.parseDate(smartFromText, false);
      toMs = ContentSearch.parseDate(smartToText, true);
      if (fromMs == -1 || toMs == -1) {
        hint(controls, "Enter dates as YYYY-MM-DD (or DD/MM/YYYY).");
        return;
      }
    }
    if (q.isEmpty() && fromMs == 0 && toMs == 0) {
      hint(
          controls,
          "Searching inside .txt, code, .md, .json, .docx, .xlsx, and .pptx files in "
              + title(scope)
              + ".\nType words above or pick a date range.");
      return;
    }
    TextView status = add(controls, one("Scanning files in " + title(scope) + "…", 13, sub, false));
    gap(controls, 6);
    FastScroll.List resultsList = put(body, new FastScroll.List(this), MATCH, 0, 1);
    resultsList.setDivider(new ColorDrawable(0));
    resultsList.setDividerHeight(dp(8));
    resultsList.setSelector(new ColorDrawable(0));
    resultsList.setPadding(dp(14), 0, dp(14), dp(18));
    resultsList.setClipToPadding(false);
    final long fMs = fromMs, tMs = toMs;
    loading =
        scan.submit(
            () -> {
              List<ContentSearch.Hit> found =
                  ContentSearch.search(scope, q, fMs, tMs, recursive);
              ui.post(
                  () -> {
                    if (id != epoch || !smartSearchMode || page != 5 || isDestroyed()) return;
                    status.setText(
                        found.isEmpty()
                            ? "No matching files found."
                            : found.size()
                                + (found.size() >= ContentSearch.MAX_MATCHES
                                    ? "+ matches"
                                    : found.size() == 1 ? " match" : " matches"));
                    resultsList.setAdapter(
                        new BaseAdapter() {
                          @Override
                          public int getCount() {
                            return found.size();
                          }

                          @Override
                          public ContentSearch.Hit getItem(int pos) {
                            return found.get(pos);
                          }

                          @Override
                          public long getItemId(int pos) {
                            return pos;
                          }

                          @Override
                          public View getView(int pos, View convertView, ViewGroup parent) {
                            return SmartSearch.buildHitRow(
                                Main.this, found.get(pos), convertView, () -> open(found.get(pos).file));
                          }
                        });
                  });
            });
  }

  void load() {
    if (page == 5 && loading != null) loading.cancel(true);
    load(false);
  }

  private void load(boolean keepList) {
    omissions = new HashSet<>();
    if (page == 3 && deletion != null && !deletion.permanent) {
      message(
          ic_delete, "Moving files to bin", "Your items will appear here when the move finishes.");
      return;
    }

    int id = ++epoch, p = page, k = category;
    File reveal = p == 1 ? revealFile : null;
    int direction = slideDirection;
    slideDirection = 0;
    File base = root, current = dir, scope = prev == 1 && tools.preset == 0 ? dir : root;
    String q = query.trim().toLowerCase(Locale.ROOT);
    boolean needTree = p == 1 && tree.list != null;
    boolean show = hidden;
    boolean recursive = tools.recursive;
    int days = tools.days, preset = tools.preset;
    int typeMask = tools.types;
    int mode;
    if (p == 5) mode = SearchControls.sortMode(this);
    else if ((p == 4 && k == -1) || p == 3) mode = 1;
    else mode = sort;
    long minFilter = tools.minBytes;
    if (!keepList) {
      body.removeAllViews();
      listView = null;
    }
    if (p == 5 && smartSearchMode) {
      loadInlineSmartSearch(id, scope, q, recursive);
      return;
    }
    if (p == 5
        && preset == 0
        && days == 0
        && q.isEmpty()
        && tools.types == 0
        && tools.minBytes == 0) {
      SearchBar.suggestions(this, scope);
      return;
    }
    ui.postDelayed(
        () -> {
          if (id != epoch || body.getChildCount() != 0 || isDestroyed()) return;
          ProgressBar progress = put(body, new ProgressBar(this), 36, 36, 0);
          progress.setIndeterminateTintList(ColorStateList.valueOf(accent));
          ((LinearLayout.LayoutParams) progress.getLayoutParams()).gravity =
              Gravity.CENTER_HORIZONTAL;
          Motion.enter(progress, 0, dp(-6));
        },
        180);
    boolean byTag = p == 5 && q.startsWith("tag:");
    boolean externalSearch = p == 5 && !scope.toPath().startsWith(root.toPath());
    if (p == 5 && !byTag && !externalSearch) homeIndex.request(this);
    boolean recentOnly = p == 4 && k < 0;
    boolean groupAsFolders = p == 4 && categoryFolders() && albumDir == null;
    Map<File,Long> folderBytes = groupAsFolders ? new HashMap<>() : null;
    List<File> recentRoots = recentOnly ? volumes.roots() : null;
    HomeIndex.Result snapshot = p == 4 && !recentOnly ? homeIndex.current(this) : homeIndex.searchable;
    if (p == 5 && !byTag && !externalSearch && snapshot == null) return;
    if (p == 3) BinCleanup.check(this);
    ExecutorService loader = p == 3 ? writes : scan;
    loading =
        loader.submit(
            () -> {
              try {
                ArrayList<File> data = new ArrayList<>();
                boolean limited = false;
                long folderStamp = p == 1 ? FileRows.stamp(current) : p == 4 ? mediaGeneration() : 0;
                if (p == 1) {
                  try (java.nio.file.DirectoryStream<java.nio.file.Path> entries =
                      Files.newDirectoryStream(current.toPath())) {
                    for (java.nio.file.Path path : entries) {
                      if (Thread.currentThread().isInterrupted()) return;
                      File f = path.toFile();
                      if (!f.getName().equalsIgnoreCase(Disk.BIN)
                          && (show || !f.isHidden())
                          && !Files.isSymbolicLink(path)) data.add(f);
                    }
                  }
                } else if (p == 2) {
                  for (String path : stars()) {
                    File f = new File(path);
                    if (valid(f) && f.exists()) data.add(f);
                  }
                } else if (p == 3) {
                  data.addAll(binItems());
                } else if (recentOnly) {
                  List<HomeIndex.Entry> items =
                      recentOpenedTab
                          ? history.read(recentRoots, show, Integer.MAX_VALUE)
                          : history.readSmart(recentRoots, show, 150);
                  for (HomeIndex.Entry item : items) data.add(item.file);
                } else if (p == 4 && snapshot == null)
                  limited = walk(base, show, data, "", k, null, true);
                if (Thread.currentThread().isInterrupted()) return;
                Map<File, Long> meta = new HashMap<>();
                Set<File> dirs = new HashSet<>();
                if (p == 4 && !recentOnly && snapshot != null) {
                  snapshot.index.search(
                      base,
                      base,
                      true,
                      "",
                      k < 0 ? 0 : 1 << k,
                      0,
                      0,
                      0,
                      data,
                      meta,
                      dirs,
                      mode % 4, folderBytes);
                } else if (p == 5) {
                  if (byTag) {
                    File origin = externalSearch ? scope : base;
                    organize
                        .index(origin, show, q.substring(4).trim())
                        .search(
                            origin, scope, recursive, q, typeMask, minFilter, days, preset, data,
                            meta, dirs, mode % 4);
                  } else {
                    HomeIndex.Result local = snapshot;
                    File origin = base;
                    if (externalSearch || snapshot.limited && !scope.equals(base)) {
                      origin = scope;
                      local = HomeIndex.collect(scope, show);
                      if (local == null) return;
                    }
                    local.index.search(
                        origin, scope, recursive, q, typeMask, minFilter, days, preset, data, meta,
                        dirs, mode % 4);
                    limited = local.limited;
                  }
                } else if (!recentOnly)
                  for (File f : data) {
                    if (Thread.currentThread().isInterrupted()) return;
                    if (groupAsFolders) {
                      try {
                        java.nio.file.attribute.BasicFileAttributes attrs = Files.readAttributes(
                            f.toPath(), java.nio.file.attribute.BasicFileAttributes.class);
                        folderBytes.merge(f.getParentFile(),attrs.size(),Long::sum);
                        meta.put(f,mode % 4 == 2 ? attrs.size() : attrs.lastModifiedTime().toMillis());
                      } catch (IOException | SecurityException missing) {
                        meta.put(f,0L);
                      }
                      continue;
                    }
                    if (f.isDirectory()) dirs.add(f);
                    if (mode % 4 == 1 || mode % 4 == 2)
                      meta.put(
                          f,
                          mode % 4 == 2
                              ? f.length()
                              : p == 3
                                  ? prefs.getLong(
                                      BinCleanup.timeKey(f.getParentFile()),
                                      f.getParentFile().lastModified())
                                  : f.lastModified());
                  }
                int groupBy = SearchControls.groupMode(this);
                long nowMs = System.currentTimeMillis();
                Comparator<File> name =
                    Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER);
                Comparator<File> order =
                    mode % 4 == 0
                        ? name
                        : mode % 4 == 3
                            ? Comparator.comparing(Disk::ext)
                            : Comparator.<File>comparingLong(meta::get).reversed();
                if (mode >= 4) order = order.reversed();
                if (!recentOnly) data.sort(
                    Comparator.<File>comparingInt(
                            f -> SearchControls.groupBucket(f, dirs.contains(f), groupBy, nowMs))
                        .thenComparing(order)
                        .thenComparing(name)
                        .thenComparing(File::getPath));
                List<File> folders = needTree ? new ArrayList<>(dirs) : null;
                if (needTree) folders.sort(name);
                int indexed = data.size();
                boolean insideAlbum = p == 4 && albumDir != null;
                if (p == 4 && !show && (groupAsFolders || insideAlbum)) {
                  AlbumRows.appendKnownDotClutter(base, k, data, meta);
                }
                if (groupAsFolders) {
                  // Only unindexed files require a separate size lookup.
                  for (int i = indexed; i < data.size(); i++) {
                    if (Thread.currentThread().isInterrupted()) return;
                    File item = data.get(i);
                    folderBytes.merge(item.getParentFile(), item.length(), Long::sum);
                  }
                }
                File targetAlbum = albumDir;
                if (insideAlbum) {
                  data.removeIf(f -> !targetAlbum.equals(f.getParentFile()));
                }
                final AlbumRows.Grouped grouped =
                    groupAsFolders ? AlbumRows.groupSplit(data, meta, k, mode, root) : null;
                boolean truncated = limited;
                ui.post(
                    () -> {
                      if (id != epoch || isDestroyed()) return;
                      if (!omissions.isEmpty()) data.removeIf(f -> Deletion.contains(omissions, f));
                      if (needTree) {
                        if (!omissions.isEmpty())
                          folders.removeIf(f -> Deletion.contains(omissions, f));
                        tree.loaded(folders);
                      }
                      if (keepList && !groupAsFolders && listView != null && !data.isEmpty()) {
                        FileRows.replace(listView, data, folderStamp);
                        return;
                      }
                      body.removeAllViews();
                      listView = null;
                      if (data.isEmpty()
                          || (groupAsFolders
                              && grouped.main.isEmpty()
                              && grouped.clutter.isEmpty())) {
                        emptyList(p, truncated);
                        return;
                      }
                      if (truncated)
                        add(
                            body,
                            label(
                                "Partial scan · Try a smaller folder for more results.",
                                13,
                                sub,
                                false));
                      GridView g = put(body, new FastScroll.Grid(this), MATCH, 0, 1);
                      listView = g;
                      configureGrid(g);
                      dockMotion.watch(g);
                      g.setSelector(new ColorDrawable(0));
                      if (groupAsFolders) {
                        g.setAdapter(new AlbumRows(this, grouped.main, grouped.clutter, k, folderBytes));
                      } else {
                        g.setAdapter(new FileRows(this, data, false, folderStamp));
                        if (reveal != null) {
                          int position = data.indexOf(reveal);
                          if (position >= 0) g.setSelectionFromTop(position, 0);
                        } else if (scrollAt > 0 || scrollY != 0)
                          g.setSelectionFromTop(Math.min(scrollAt, data.size() - 1), scrollY);
                      }
                      scrollAt = 0;
                      scrollY = 0;
                      if (direction != 0) Motion.enter(g, dp(26 * direction), 0);
                      else if (p == 4 || p == 5) Motion.fade(g);
                    });
              } catch (OutOfMemoryError pressure) {
                cache.evictAll();
                ui.post(
                    () -> {
                      if (id == epoch && !isDestroyed())
                        message(
                            ic_folder_open,
                            "Low memory",
                            "Close other apps and refresh this folder.");
                    });
              } catch (Exception e) {
                ui.post(
                    () -> {
                      if (id == epoch) {
                        listView = null;
                        if (p == 1 && current != null) {
                          restrictedLocationMessage(current, error(e));
                        } else {
                          message(ic_lock_fill, "Can’t open location", error(e));
                        }
                      }
                    });
              }
            });
  }

  boolean leavingGallery;

  boolean gallery() {
    return page == 4 && (category == 0 || category == 1);
  }

  boolean folderCategory() {
    return page == 4 && category >= 0 && category <= 4;
  }

  boolean categoryFolders() {
    return folderCategory() && prefs.getBoolean("catFolders:" + category, true);
  }

  void openAlbum(File folder) {
    if (folder == null || !valid(folder) || !folder.isDirectory()) return;
    albumDir = folder;
    slideDirection = 1;
    scrollAt = 0;
    scrollY = 0;
    selected.clear();
    render();
  }

  void toggleCategoryFolders() {
    boolean next = !categoryFolders();
    albumDir = null;
    prefs.edit().putBoolean("catFolders:" + category, next).apply();
    if (Motion.enabled() && body != null) {
      android.transition.Fade fade = new android.transition.Fade();
      fade.setDuration(190);
      fade.setInterpolator(Motion.EASE);
      android.transition.TransitionManager.beginDelayedTransition(body, fade);
    }
    render();
  }

  private void addCategoryFolderToggle(LinearLayout host) {
    if (albumDir != null) return;
    boolean on = categoryFolders();
    ImageView btn =
        button(
            host,
            on ? ic_folder_fill : ic_folder_open,
            on ? "Show all files" : "Group by folder",
            this::toggleCategoryFolders);
    btn.setSelected(on);
    // Clean highlighted color indicator inside actionGroup (no nested box/pill).
    btn.setColorFilter(on ? accent : fg);
  }

  void albums() {
    if (listView == null) return;
    Map<File, Integer> folders = new LinkedHashMap<>();
    for (int i = 0; i < listView.getCount(); i++) {
      Object item = listView.getItemAtPosition(i);
      if (item == null) continue;
      File folder =
          item instanceof AlbumRows.Album
              ? ((AlbumRows.Album) item).folder
              : ((File) item).getParentFile();
      folders.merge(folder, 1, Integer::sum);
    }
    LinearLayout sheet = sheet("Albums");
    for (Map.Entry<File, Integer> item : folders.entrySet()) {
      File f = item.getKey();
      option(sheet, ic_folder_fill, title(f) + "  ·  " + item.getValue(), () -> openDir(f));
    }
  }

  void configureGrid(GridView g) {
    int width = tree.fileWidth();
    boolean albumMode = gridMotion.albumGrid();
    boolean insideGalleryAlbum = gallery() && albumDir != null;
    g.setNumColumns(grid ? gridMotion.columns(width) : 1);
    g.setHorizontalSpacing(dp(insideGalleryAlbum ? 3 : albumMode ? 9 : gallery() ? 4 : 7));
    g.setVerticalSpacing(
        dp(grid ? (insideGalleryAlbum ? 3 : albumMode ? 9 : gallery() ? 4 : 7) : 4));
  }

  private void dualButton(LinearLayout actions) {
    button(actions, navx.dual() ? ic_close_fullscreen : ic_vertical_split,
        "Dual panel", navx::dualToggle);
  }

  void changeLayout() {
    grid = !grid;
    listDetails.tint();
    prefs.edit().putBoolean(gallery() ? "mediaGrid" : "grid", grid).apply();
    layoutToggle.setImageResource(grid ? ic_view_list : ic_grid_view);
    layoutToggle.setContentDescription(grid ? "List view" : "Grid view");
    layoutToggle.setTooltipText(layoutToggle.getContentDescription());
    if (listView == null) return;
    dockMotion.show();
    int first = listView.getFirstVisiblePosition();
    Map<Object, RectF> before = GridMotion.capture(listView);
    if (Motion.enabled()) {
      android.transition.Fade fade = new android.transition.Fade();
      fade.setDuration(180);
      fade.setInterpolator(Motion.EASE);
      android.transition.TransitionManager.beginDelayedTransition(body, fade);
    }
    configureGrid(listView);
    if (listView.getAdapter() instanceof AlbumRows) {
      listView.setAdapter(listView.getAdapter());
    } else {
      ((BaseAdapter) listView.getAdapter()).notifyDataSetChanged();
    }
    listView.setSelection(first);
    GridMotion.reflow(listView, before);
  }

  private static void displayThumbnail(ImageView view, Bitmap bitmap) {
    view.clearColorFilter();
    view.setPadding(0, 0, 0, 0);
    view.setScaleType(ImageView.ScaleType.CENTER_CROP);
    view.setImageBitmap(bitmap);
    view.setClipToOutline(true);
  }

  static String previewKey(File f, int kind, long modified, long length, android.util.Size box) {
    int coverSize = Math.max(256, Math.max(box.getWidth(), box.getHeight()));
    return f.getPath() + ":" + modified + ":" + length + ":" + (kind == 2 ? coverSize : box);
  }

  Bitmap loadThumbnail(String key, File f, int kind, android.util.Size box, boolean browsing) {
    try {
      Bitmap b = cache.get(key);
      if (b == null && browsing) b = previews.get(key);
      boolean fresh = b == null;
      if (fresh) {
        int coverSize = Math.max(256, Math.max(box.getWidth(), box.getHeight()));
        if (kind == 0) b = PreviewFrame.photo(f, box);
        else if (kind == 1) b = PreviewFrame.video(f, box);
        else if (kind == 2) b = AudioTags.thumbnail(f, coverSize);
        else b = DocumentThumbs.render(f, box);
      }
      if (b != null) {
        cache.put(key, b);
        if (fresh && browsing) previews.save(getCacheDir(), key, b);
      } else if (browsing && kind >= 2) previews.noArtwork(key);
      return b;
    } catch (OutOfMemoryError pressure) {
      cache.evictAll();
      previews.trim();
    } catch (Exception ignored) {
      // A deleted or unreadable file keeps its file type icon.
      if (browsing && kind >= 2) previews.noArtwork(key);
    }
    return null;
  }

  private final class PreviewRequest extends FutureTask<Void> {
    final ImageView view;
    final String key;

    PreviewRequest(ImageView view, String key, Runnable decode) {
      super(decode, null);
      this.view = view;
      this.key = key;
    }

    void retry() {
      ui.postDelayed(
          () -> {
            if (isCancelled() || isDestroyed() || !view.isShown() || !key.equals(view.getTag())) {
              cancel(false);
            } else if (thumbs.getQueue().remainingCapacity() > 0) {
              thumbs.execute(this);
            } else retry();
          },
          48);
    }
  }

  Future<?> thumb(ImageView v, File f, int kind, long modified, long length) {
    ViewGroup.LayoutParams params = v.getLayoutParams();
    android.util.Size box =
        PreviewFrame.target(
            params.width > 0 ? params.width : v.getWidth(),
            params.height > 0 ? params.height : v.getHeight());
    String key = previewKey(f, kind, modified, length, box);
    v.setTag(key);
    Bitmap cached = cache.get(key);
    if (cached != null) {
      displayThumbnail(v, cached);
      return null;
    }
    boolean browsing = page != 0;
    if (browsing && previews.missing(key)) return null;
    Bitmap mini = browsing ? previews.placeholder(key) : null;
    if (mini != null) displayThumbnail(v, mini);
    PreviewRequest request =
        new PreviewRequest(
            v,
            key,
            () -> {
              if (isDestroyed()) return;
              Bitmap bitmap = loadThumbnail(key, f, kind, box, browsing);
              if (bitmap == null) return;
              // Bind the completed bitmap directly. A fast fling can evict it before the UI
              // callback.
              ui.post(
                  () -> {
                    if (!isDestroyed() && key.equals(v.getTag())) displayThumbnail(v, bitmap);
                  });
            });
    thumbs.execute(request);
    return request;
  }

  void toggle(File f) {
    frame.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
    if (!selected.remove(f)) selected.add(f);
    selectionChanged();
  }

  void clearSelection() {
    selected.clear();
    selectionChanged();
  }

  GridView selectionScope() {
    if (navx.dual() && !selected.isEmpty()) {
      File parent = selected.iterator().next().getParentFile();
      if (!dir.equals(parent) && parent.equals(navx.other)) return navx.second;
    }
    return listView;
  }

  void selectRecent(boolean invert) {
    if (homeRecent == null) return;
    for (int i = 0; i < homeRecent.getChildCount(); i++) {
      View row = homeRecent.getChildAt(i);
      if (!(row instanceof FileCell)) continue;
      File f = ((FileCell) row).file;
      if (!invert || !selected.remove(f)) selected.add(f);
    }
    selectionChanged();
  }

  void selectAll() {
    if (page == 0) {
      selectRecent(false);
      return;
    }
    GridView scope = selectionScope();
    if (scope == null) return;
    for (int i = 0; i < scope.getCount(); i++) selected.add((File) scope.getItemAtPosition(i));
    selectionChanged();
  }

  boolean selectCopyMode;

  void beginSelect() {
    if (listView == null || listView.getCount() == 0) {
      toast("No items to select");
      return;
    }
    selectCopyMode = false;
    selectionChanged(true);
  }

  void beginCopy() {
    if (listView == null || listView.getCount() == 0) {
      toast("No items to copy");
      return;
    }
    selectCopyMode = true;
    selectionChanged(true);
  }

  void selectionChanged() {
    selectionChanged(!selected.isEmpty());
  }

  void selectionChanged(boolean active) {
    cancelDrop();
    if (selecting != active) {
      selecting = active;
      dockMotion.show();
      if (active && page == 5) hideKeyboard();
      if (searchChoices != null) searchChoices.updateVisibility();
      if (page == 0) {
        if (active) banner.collapse();
        showSelectionHeader();
        if (active) {
          positionFeedback();
          Motion.enter(selectionBar, 0, -dp(12));
        }
      } else {
        header.setVisibility(active ? View.GONE : View.VISIBLE);
        selectionBar.setVisibility(active ? View.VISIBLE : View.GONE);
        Motion.fade(active ? selectionBar : header);
      }
      if (sortRow != null) {
        sortRow.setVisibility(active ? View.GONE : View.VISIBLE);
        rangeRow.setVisibility(active ? View.VISIBLE : View.GONE);
        Motion.fade(active ? rangeRow : sortRow);
      }
      if (!active) selectCopyMode = false;
      browseFab.attachIfNeeded();
      if (page == 5 || dock == null || (busy && deletion == null)) updateFooter(true);
      else dock.selectionState();
    }
    if (page == 1 && dock != null) {
      if (!active || selected.size() <= 1) navx.updateHeaders();
    }
    if (active) {
      boolean empty = selected.isEmpty();
      selectionCount.setText(
          empty && rangeDrag.grid == null
              ? (selectCopyMode ? "Select items to copy" : "Select files")
              : selected.size() + " selected");
      View more = selectionBar.findViewWithTag("selectionMore");
      if (more != null) more.setVisibility(empty ? View.GONE : View.VISIBLE);
    }
    selectionSize.update();
    if (page == 0) {
      updateCells(homeRecent);
      if (!active && homeIndex.result != null) bindHome(homeIndex.result);
      if (!active) refreshRecent();
    }
    updateCells(listView);
    updateCells(navx.second);
  }

  private void updateCells(ViewGroup gridView) {
    if (gridView == null) return;
    for (int i = 0; i < gridView.getChildCount(); i++) {
      View v = gridView.getChildAt(i);
      if (v instanceof FileCell) ((FileCell) v).updateSelection(true);
    }
  }

  void selectionOptions() {
    View anchor = null;
    if (dock != null && dock.getChildCount() > 0) {
      int[] slots = dock.picking ? dock.actions : dock.ids;
      for (int i = 0; i < Math.min(slots.length, dock.getChildCount()); i++) {
        if (slots[i] == 14) {
          anchor = dock.getChildAt(i);
          break;
        }
      }
    }
    selectionOptions(anchor);
  }

  void selectionOptions(View anchor) {
    if (selected.isEmpty()) return;
    List<File> files = new ArrayList<>(selected);
    if (SideSheet.landscape(this)) {
      if (files.size() == 1) {
        File target = files.get(0);
        LinearLayout box = sheet(target.getName());
        selectionSingleItems(box, (ScrollView) box.getParent(), target, true, true, null, null);
      } else {
        tools.batch(files);
      }
      return;
    }

    close();
    ScrollView popupPanel = new ScrollView(this);
    LinearLayout items = col();
    pad(items, 6, 6);
    popupPanel.setBackground(shape(panel, 23));
    popupPanel.setClipToOutline(true);
    popupPanel.setClickable(true);
    popupPanel.setElevation(dp(12));
    popupPanel.setScrollbarFadingEnabled(false);
    popupPanel.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
    popupPanel.setVerticalFadingEdgeEnabled(true);
    popupPanel.setFadingEdgeLength(dp(24));
    popupPanel.addView(items);

    Rect bounds = getWindowManager().getCurrentWindowMetrics().getBounds();
    int winW = bounds.width() > 0 ? bounds.width() : getResources().getDisplayMetrics().widthPixels;
    int winH =
        bounds.height() > 0 ? bounds.height() : getResources().getDisplayMetrics().heightPixels;
    boolean rtl = frame.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
    int[] pos = new int[2];
    boolean hasAnchor = anchor != null && anchor.isAttachedToWindow() && anchor.getWidth() > 0;
    if (hasAnchor) anchor.getLocationInWindow(pos);
    boolean fromTop = hasAnchor && pos[1] < winH / 2;

    final android.animation.Animator[] popupReveal = {null};
    Dialog popupDialog =
        new Dialog(this, android.R.style.Theme_Material_Light_NoActionBar) {
          @Override
          public void cancel() {
            if (popupReveal[0] != null) {
              popupReveal[0].cancel();
              popupReveal[0] = null;
            }
            if (!Motion.enabled() || !popupPanel.isLaidOut()) {
              super.cancel();
              return;
            }
            popupPanel.setPivotX(rtl ? 0 : popupPanel.getWidth());
            popupPanel.setPivotY(fromTop ? 0 : popupPanel.getHeight());
            popupPanel
                .animate()
                .alpha(0f)
                .scaleX(0.92f)
                .scaleY(0.92f)
                .setDuration(135)
                .setInterpolator(Motion.EASE)
                .withEndAction(
                    () -> {
                      if (dialog == this) close();
                      else dismiss();
                    })
                .start();
          }
        };
    dialog = popupDialog;

    FrameLayout overlay = new FrameLayout(this);
    overlay.setOnClickListener(v -> popupDialog.cancel());

    int popupW = Math.min(winW - dp(24), dp(244));
    FrameLayout.LayoutParams params =
        new FrameLayout.LayoutParams(
            popupW, WRAP, Gravity.END | (fromTop ? Gravity.TOP : Gravity.BOTTOM));
    int footerH = Math.max(dp(68), footer != null ? footer.getHeight() : 0);
    if (fromTop) {
      params.topMargin = pos[1] + anchor.getHeight() + dp(6);
      params.bottomMargin = frame.getPaddingBottom() + footerH + dp(12);
    } else {
      int dockClearance =
          hasAnchor && pos[1] > 0
              ? (winH - pos[1] + dp(10))
              : (frame.getPaddingBottom() + footerH + dp(12));
      params.bottomMargin = Math.max(dp(76), dockClearance);
      int headerH =
          selectionBar != null && selectionBar.getHeight() > 0 ? selectionBar.getHeight() : dp(56);
      params.topMargin = Math.max(dp(64), frame.getPaddingTop() + headerH + dp(10));
    }
    int rawEnd = hasAnchor ? (rtl ? pos[0] : winW - pos[0] - anchor.getWidth()) : dp(14);
    params.setMarginEnd(
        Math.max(dp(12), Math.min(Math.max(dp(12), winW - popupW - dp(12)), rawEnd)));
    overlay.addView(popupPanel, params);

    if (files.size() == 1) {
      selectionSingleItems(
          items, popupPanel, files.get(0), false, fromTop, popupDialog::cancel, popupReveal);
    } else if (page == 3) {
      option(items, ic_history, "Restore", () -> restore(files));
      option(items, ic_delete_forever, "Delete permanently", () -> remove(files, true));
      option(items, ic_target, "Invert selection", tools::invert);
      option(items, ic_info, "Details", () -> SelectionDetails.show(this, files));
    } else {
      tools.populateBatch(items, files, true);
    }

    Window w = popupDialog.getWindow();
    w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
    w.setWindowAnimations(0);
    w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
    w.setDecorFitsSystemWindows(false);
    popupDialog.setContentView(overlay);
    w.setLayout(MATCH, MATCH);
    popupDialog.setOnDismissListener(
        closed -> {
          if (popupReveal[0] != null) {
            popupReveal[0].cancel();
            popupReveal[0] = null;
          }
          if (closed == dialog) dialog = null;
        });
    popupDialog.show();
    systemBars(w);
    Motion.animatePopupOpen(
        popupPanel, dp(42), dp(23), !fromTop, rtl, anim -> popupReveal[0] = anim);
  }

  private void viewingOptions(LinearLayout items, File f) {
    if (Documents.preview(f))
      option(items, ic_article_fill, "View document", () -> Documents.text(this, f));
    option(items, ic_open_in_new, "Open with", () -> external(f, false));
    if (Conversions.supports(f))
      option(items, ic_file_save, "Convert", () -> Conversions.show(this, f));
  }

  void selectionFallbacks(LinearLayout items, List<File> files) {
    int[] actions = Dock.selectionActions(this);
    if (!Dock.contains(actions, 15))
      option(items, ic_drive_file_move, "Move to…", () -> chooseDestination(files, true));
    if (!Dock.contains(actions, Dock.STAR)) {
      Set<String> starred = stars();
      boolean remove = files.stream().allMatch(file -> starred.contains(file.getPath()));
      option(items, ic_star, remove ? "Remove star" : "Star", () -> star(files));
    }
  }

  private void selectionSingleItems(
      LinearLayout items,
      ScrollView popupPanel,
      File target,
      boolean hasHeader,
      boolean fromTop,
      Runnable dismissPopup,
      android.animation.Animator[] popupReveal) {
    List<File> one = Collections.singletonList(target);
    if (page == 3) {
      populateMenu(items, target);
      return;
    }
    selectionFallbacks(items, one);
    if (!target.isDirectory()) {
      if (Disk.ext(target).equals("apk")) {
        option(items, ic_android, "Install app", () -> installApk(target));
      }
      viewingOptions(items, target);
    } else {
      option(
          items,
          ic_tab,
          "Open in new tab",
          () -> {
            tabs.add(target);
            tab = tabs.size() - 1;
            openDir(target);
          });
      if (Modules.installed(this, Modules.COMPARE)) {
        option(items, ic_compare_arrows, "Compare folder…", () -> FolderCompare.open(this, target));
      }
    }
    option(items, ic_edit, "Rename", () -> renameFile(target));
    if (!Dock.contains(Dock.selectionOrder(this), 23)) {
      option(
          items,
          ic_folder_zip_fill,
          Modules.installed(this, Modules.ARCHIVES) ? "Create archive…" : "Compress to ZIP",
          () -> compress(one));
    }
    option(items, ic_tag_outline, "Tags", () -> organize.edit(one));
    option(
        items,
        ic_add_to_home,
        getString(R.string.add_to_home_screen),
        () -> HomeShortcuts.pin(this, target));
    option(items, ic_copy_path, "Copy path", () -> tools.copyPath(target));
    option(items, ic_info, "Details", () -> showFileDetails(target));
    optionRow(
        items,
        ic_more_horiz,
        "All file actions",
        () -> {
          int oldH = popupPanel.getHeight();
          if (popupReveal != null && popupReveal[0] != null) {
            popupReveal[0].cancel();
            popupReveal[0] = null;
          }
          popupPanel.setClipBounds(null);
          popupPanel.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
          items.removeAllViews();
          if (!hasHeader && dismissPopup != null) {
            optionRow(items, ic_close, "Close actions", dismissPopup);
          }
          populateMenu(items, target);
          popupPanel.scrollTo(0, 0);
          if (hasHeader) {
            Motion.fade(items);
          } else {
            Motion.animatePopupExpand(
                popupPanel,
                items,
                oldH,
                dp(23),
                !fromTop,
                anim -> {
                  if (popupReveal != null) popupReveal[0] = anim;
                });
          }
        });
  }

  void close() {
    if (dialog != null) {
      Dialog old = dialog;
      dialog = null;
      old.dismiss();
      if (banner != null && banner.running) banner.host();
    }
  }

  LinearLayout sheet(String title) {
    return sheet(title, false);
  }

  LinearLayout sheet(String title, boolean drawer) {
    return sheet(title, drawer, null);
  }

  LinearLayout sheet(String title, boolean drawer, CloudFolder folder) {
    if (folder == null) close();
    boolean fromEnd = !drawer && SideSheet.landscape(this);
    ScrollView sc = new ScrollView(this);
    LinearLayout drawerRoot = drawer ? col() : null;
    View sheetSurface = drawer ? drawerRoot : sc;
    View shade = new View(this);
    Dialog owner =
        new Dialog(this, android.R.style.Theme_Material_Light_NoActionBar) {
          @Override
          public void cancel() {
            if (!Motion.enabled()) {
              super.cancel();
              return;
            }
            int side = frame.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? 1 : -1;
            shade.animate().alpha(0).setDuration(180).setInterpolator(Motion.EASE).start();
            if (fromEnd) {
              SideSheet.exit(
                  sc,
                  () -> {
                    if (dialog == this) close();
                    else if (folder != null) dismiss();
                  });
              return;
            }
            sheetSurface.animate()
                .translationX(drawer ? side * sheetSurface.getWidth() : 0)
                .translationY(drawer ? 0 : sheetSurface.getHeight())
                .setDuration(180)
                .setInterpolator(Motion.EASE)
                .withEndAction(
                    () -> {
                      if (dialog == this) close();
                      else if (folder != null) dismiss();
                    })
                .start();
          }
        };
    if (folder == null) dialog = owner;
    else folder.editor = owner;
    Window w = owner.getWindow();
    w.setBackgroundDrawable(new ColorDrawable(0));
    w.setGravity(Gravity.BOTTOM);
    w.setWindowAnimations(0);
    // Only blur the window behind the sheet. Keep text and controls at native resolution.
    w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
    w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    FrameLayout scrim = new FrameLayout(this);
    scrim.addView(shade, new FrameLayout.LayoutParams(MATCH, MATCH));
    if (Motion.enabled()) shade.setAlpha(0f);
    WindowManager manager = getWindowManager();
    java.util.function.Consumer<Boolean> backdrop =
        enabled -> {
          WindowManager.LayoutParams attrs = w.getAttributes();
          if (enabled) attrs.flags |= WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
          else attrs.flags &= ~WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
          attrs.setBlurBehindRadius(enabled ? Math.min(48, dp(14)) : 0);
          w.setAttributes(attrs);
          shade.setBackgroundColor(
              amoled() ? (enabled ? 0x45000000 : 0x80000000) : (enabled ? 0x450e0917 : 0x800e0917));
        };
    scrim.addOnAttachStateChangeListener(
        new View.OnAttachStateChangeListener() {
          public void onViewAttachedToWindow(View v) {
            manager.addCrossWindowBlurEnabledListener(getMainExecutor(), backdrop);
          }

          public void onViewDetachedFromWindow(View v) {
            manager.removeCrossWindowBlurEnabledListener(backdrop);
          }
        });
    backdrop.accept(manager.isCrossWindowBlurEnabled());
    scrim.setOnClickListener(v -> owner.cancel());
    LinearLayout b = col();
    b.setPadding(dp(17), dp(drawer || fromEnd ? 15 : 4), dp(17), dp(15));
    sc.addView(b);
    if (fromEnd) {
      SideSheet.attach(this, scrim, sc, panel);
    } else {
      GradientDrawable surface = shape(panel, 0);
      float r = dp(30);
      surface.setCornerRadii(
          drawer ? new float[] {0, 0, r, r, r, r, 0, 0} : new float[] {r, r, r, r, 0, 0, 0, 0});
      sheetSurface.setBackground(surface);
      sheetSurface.setElevation(dp(10));
      sheetSurface.setClipToOutline(true);
      sheetSurface.setClickable(true);
      FrameLayout.LayoutParams lp =
          new FrameLayout.LayoutParams(
              Math.min(dp(550), getResources().getDisplayMetrics().widthPixels),
              WRAP,
              Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
      lp.bottomMargin = 0;
      lp.topMargin = dp(36);
      if (drawer) {
        put(drawerRoot, sc, MATCH, 0, 1);
        put(drawerRoot, new View(this), MATCH, 1, 0).setBackgroundColor(line);
        LinearLayout drawerFooter = add(drawerRoot, row());
        drawerFooter.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        pad(drawerFooter, 16, 12);
        ImageView settingsBtn = put(drawerFooter, icon(ic_settings, onChip), 48, 48, 0);
        pad(settingsBtn, 12, 12);
        settingsBtn.setContentDescription("Settings");
        settingsBtn.setTooltipText("Settings");
        touch(
            settingsBtn,
            chip,
            24,
            () -> {
              close();
              settings();
            });
        Motion.press(settingsBtn, .94f);
      }
      scrim.addView(sheetSurface, lp);
      scrim.setOnApplyWindowInsetsListener(
          (v, i) -> {
            Insets a =
                i.getInsets(
                    WindowInsets.Type.systemBars()
                        | WindowInsets.Type.ime()
                        | WindowInsets.Type.displayCutout());
            v.setPadding(0, drawer ? 0 : a.top, 0, 0);
            sheetSurface.setPadding(a.left, drawer ? a.top : 0, a.right, a.bottom);
            return i;
          });
      if (!drawer) {
        LinearLayout grip = put(b, row(), MATCH, 24, 0);
        grip.setGravity(Gravity.CENTER);
        put(grip, new View(this), 36, 4, 0).setBackground(shape(blend(panel, sub, .42f), 2));
        dragSheet(grip, sc, shade, owner);
      }
    }
    LinearLayout h = add(b, row());
    gap(h, 7);
    TextView name = put(h, label(title, 21, fg, true), 0, WRAP, 1);
    name.setMaxLines(2);
    name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
    if (!drawer) button(h, ic_close, "Close", owner::cancel);
    gap(b, 6);
    owner.setContentView(scrim);
    w.setLayout(MATCH, MATCH);
    w.setDecorFitsSystemWindows(false);
    owner.setOnDismissListener(
        closed -> {
          if (closed == dialog) dialog = null;
          if (folder != null && closed == folder.editor) {
            folder.editor = null;
            folder.panel.highlight(folder.tree);
          }
        });
    owner.show();
    if (Motion.enabled())
      shade.animate().alpha(1).setDuration(190).setInterpolator(Motion.EASE).start();
    systemBars(w);
    if (fromEnd) return b;
    int side = frame.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? 1 : -1;
    sheetSurface.addOnLayoutChangeListener(
        new View.OnLayoutChangeListener() {
          public void onLayoutChange(
              View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
            v.removeOnLayoutChangeListener(this);
            Motion.enter(
                sheetSurface,
                drawer ? side * sheetSurface.getWidth() : 0,
                drawer ? 0 : sheetSurface.getHeight());
          }
        });
    return b;
  }

  void dragSheet(View grip, ScrollView sheet, View shade, Dialog owner) {
    grip.setOnTouchListener(
        new View.OnTouchListener() {
          float start;
          long down;

          public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
              case MotionEvent.ACTION_DOWN:
                v.getParent().requestDisallowInterceptTouchEvent(true);
                shade.animate().cancel();
                sheet.animate().cancel();
                sheet.setAlpha(1f);
                start = e.getRawY() - sheet.getTranslationY();
                down = e.getEventTime();
                break;
              case MotionEvent.ACTION_MOVE:
                sheet.setTranslationY(Math.max(0, e.getRawY() - start));
                shade.setAlpha(
                    Math.max(0, 1 - sheet.getTranslationY() / Math.max(1, sheet.getHeight())));
                break;
              case MotionEvent.ACTION_CANCEL:
              case MotionEvent.ACTION_UP:
                boolean dismiss =
                    e.getActionMasked() == MotionEvent.ACTION_UP
                        && (sheet.getTranslationY() > Math.min(dp(84), sheet.getHeight() * .3f)
                            || sheet.getTranslationY() > dp(28)
                                && sheet.getTranslationY() * 1000
                                    > dp(800) * (e.getEventTime() - down));
                shade
                    .animate()
                    .alpha(dismiss ? 0 : 1)
                    .setDuration(160)
                    .setInterpolator(Motion.EASE)
                    .start();
                sheet
                    .animate()
                    .translationY(dismiss ? sheet.getHeight() + dp(20) : 0)
                    .setDuration(160)
                    .setInterpolator(Motion.EASE)
                    .withEndAction(
                        () -> {
                          if (dismiss && dialog == owner) close();
                          else if (dismiss) owner.dismiss();
                        })
                    .start();
                break;
            }
            return true;
          }
        });
  }

  void option(LinearLayout box, int icon, String name, Runnable action) {
    optionRow(
        box,
        icon,
        name,
        () -> {
          close();
          action.run();
        });
  }

  void optionRow(LinearLayout box, int icon, String name, Runnable action) {
    LinearLayout l = add(box, row());
    pad(l, 13, 14);
    put(l, icon(icon, accent), 23, 23, 0);
    gap(l, 15);
    put(l, one(name, 16, fg, false), 0, WRAP, 1);
    touch(l, 0, 20, action);
    Motion.press(l, .974f);
  }

  void hint(LinearLayout box, String text) {
    TextView t = add(box, label(text, 14, sub, false));
    pad(t, 9, 9);
    t.setLineSpacing(dp(3), 1);
  }

  void confirm(String title, String desc, String action, Runnable yes) {
    LinearLayout l = sheet(title);
    hint(l, desc);
    gap(l, 10);
    add(
        l,
        pill(
            0,
            action,
            accent,
            onAccent,
            () -> {
              close();
              yes.run();
            }));
  }

  void ask(String title, String initial, java.util.function.Consumer<String> accept) {
    LinearLayout l = sheet(title);
    EditText input = add(l, new EditText(this));
    input.setSingleLine();
    input.setText(initial);
    input.setTextColor(fg);
    input.setHintTextColor(sub);
    boolean path = title.equals("Go to folder");
    input.setHint(path ? "Folder path" : "Name");
    if (path)
      input.setImeOptions(
          android.view.inputmethod.EditorInfo.IME_ACTION_GO
              | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
    input.setSelection(
        0, !path && initial.lastIndexOf('.') > 0 ? initial.lastIndexOf('.') : initial.length());
    input.setBackground(shape(raised, 18));
    pad(input, 15, 15);
    gap(l, 14);
    Runnable done =
        () -> {
          String value = input.getText().toString().trim();
          if (value.isEmpty()) {
            input.setError("Enter a name");
            return;
          }
          close();
          accept.accept(value);
        };
    add(l, pill(ic_check, path ? "Open" : "Save", accent, onAccent, done));
    input.setOnEditorActionListener(
        (v, a, e) -> {
          done.run();
          return true;
        });
    input.requestFocus();
    input.post(() -> getSystemService(InputMethodManager.class).showSoftInput(input, 0));
  }

  void settings() {
    settingsUi.open();
  }

  void accessInfo() {
    confirm(
        "Connect phone storage",
        "Android’s All files access lets Lilac read and change shared files across your phone. The"
            + " optional GitHub checker never sends your files.",
        "Open Android settings",
        this::permission);
  }

  void permission() {
    try {
      startActivity(
          new Intent(
              Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
              Uri.parse("package:" + getPackageName())));
    } catch (Exception e) {
      try {
        startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
      } catch (Exception ignored) {
        toast("Open Special app access in Android settings");
      }
    }
  }

  void tabsSheet() {
    LinearLayout l = sheet("Tabs");
    for (int i = 0; i < tabs.size(); i++) {
      int n = i;
      File f = tabs.get(n);
      LinearLayout item = add(l, row());
      gap(item, 10);
      put(item, icon(n == tab ? ic_folder_fill : ic_folder_open, accent), 23, 23, 0);
      gap(item, 12);
      TextView v = put(item, one(title(f), 16, fg, true), 0, 54, 1);
      v.setContentDescription(f.getPath());
      if (tabs.size() > 1)
        button(
            item,
            ic_close,
            "Close " + title(f),
            () -> {
              tabs.remove(n);
              if (n < tab || tab == tabs.size()) tab--;
              dir = tabs.get(tab);
              saveTabs();
              close();
              go(1);
            });
      touch(
          item,
          n == tab ? chip : 0,
          20,
          () -> {
            close();
            tab = n;
            dir = tabs.get(tab);
            saveTabs();
            go(1);
          });
    }
    {
      gap(l, 10);
      add(
          l,
          pill(
              ic_add,
              "New tab",
              accent,
              onAccent,
              () -> {
                close();
                tabs.add(root);
                tab = tabs.size() - 1;
                openDir(root);
              }));
    }
  }

  void sorting() {
    if (page == 4 && category < 0) {
      toast("Recent files are sorted by when you opened them");
      return;
    }
    LinearLayout l = sheet("Sort & group");
    SearchControls.sortOptions(
        this,
        l,
        sort,
        this::close,
        next -> {
          sort = next;
          prefs.edit().putInt(gallery() ? "mediaSort" : navx.sortKey(), sort).apply();
          render();
        });
  }

  void options() {
    if (page == 3) {
      emptyBin();
      return;
    }
    LinearLayout l = sheet("Options");
    if (side.shortWindow()) {
      option(l, ic_refresh, "Refresh", this::refreshFiles);
      if (page == 1 && !navx.pref("pullHidden", true))
        option(
            l,
            hidden ? ic_visibility : ic_visibility_off,
            hidden ? "Hide hidden files" : "Show hidden files",
            navx::hidden);
    }
    if (page == 1) {
      if (!volumes.atRoot(dir) && Modules.installed(this, Modules.COMPARE))
        option(l, ic_compare_arrows, "Compare folder", () -> FolderCompare.open(this, dir));
      undo.offer(l);
      if (!volumes.atRoot(dir) && !Dock.contains(Dock.order(this, false), 3))
        option(
            l,
            ic_star,
            stars().contains(dir.getPath()) ? "Remove folder bookmark" : "Bookmark this folder",
            () -> star(Collections.singletonList(dir)));
      if (!volumes.atRoot(dir))
        option(l, ic_palette, "Customize folder", () -> organize.folder(dir));
      option(l, ic_tag_outline, "File tags", organize::library);
      option(
          l,
          ic_vertical_split,
          navx.dual() ? "Close second panel" : "Dual panel",
          navx::dualToggle);
      option(l, ic_history, "Folder history", tools::history);
      option(l, ic_open_in_new, "Other storage & cloud", providers::locations);
      option(l, ic_copy_path, "Copy path", () -> tools.copyPath(dir));
    }

    if (page == 2 && stars().size() > 1)
      option(l, ic_swap_vert, "Order starred items", () -> new HomeLayout(this).reorderSheet());
    option(l, ic_settings, "Settings", this::settings);
  }

  void createMenu() {
    LinearLayout l = sheet("Add to " + title(dir));
    option(l, ic_create_new_folder, "New folder", () -> create(dir));
    option(
        l,
        ic_note_add,
        "New text file",
        () ->
            ask(
                "New text file",
                "Note.txt",
                name -> {
                  try {
                    edit(Disk.child(dir, name), true);
                  } catch (Exception e) {
                    toast(error(e));
                  }
                }));
    option(l, ic_upload_file, "Import files", () -> pick(dir));
  }

  void create(File parent) {
    ask(
        "New folder",
        "New folder",
        n ->
            job(
                () -> {
                  Disk.check(
                      Disk.child(parent, n).mkdir(),
                      "Could not create folder. Check the name and access.");
                  return "Folder created";
                },
                () -> openDir(parent)));
  }

  void renameFile(File f) {
    ask(
        "Rename",
        f.getName(),
        s ->
            job(
                () -> {
                  File dest = Disk.child(f.getParentFile(), s);
                  Disk.transfer(f, dest, true);
                  relink(f, dest);
                  undo.record("rename", Collections.singletonList(new Undo.Change(f, dest)));
                  return "Renamed";
                },
                null));
  }

  void menu(File f) {
    populateMenu(sheet(f.getName()), f);
  }

  void populateMenu(LinearLayout l, File f) {
    List<File> one = Collections.singletonList(f);
    if (page == 3) {
      hint(l, "Original location\n" + prefs.getString("bin:" + f.getParentFile(), "Unknown"));
      long moved = prefs.getLong(BinCleanup.timeKey(f.getParentFile()), 0);
      if (moved > 0) {
        java.text.DateFormat date =
            java.text.DateFormat.getDateTimeInstance(
                java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT);
        hint(
            l,
            "Moved to Bin · "
                + date.format(new Date(moved))
                + (prefs.getBoolean(BinCleanup.ENABLED, true)
                    ? "\nAuto-delete after · " + date.format(new Date(moved + BinCleanup.AGE))
                    : "\nAuto-delete off"));
      }
      option(l, ic_history, "Restore", () -> restore(one));
      option(l, ic_delete_forever, "Delete permanently", () -> remove(one, true));
      return;
    }
    boolean fromDock = selecting && !(dialog instanceof MediaStage);
    hint(l, fromDock ? "Open" : "Open & share");
    if (!f.isDirectory()) {
      if (Disk.ext(f).equals("apk")) {
        option(l, ic_android, "Install app", () -> installApk(f));
        option(l, ic_info, "Package details", () -> viewers.apk(f));
      }
      viewingOptions(l, f);
      if (!fromDock) option(l, ic_share, "Share", () -> external(f, true));
      option(l, ic_file_save, "Save a copy to…", () -> providers.export(f));
      if (f.length() <= DocumentActivity.LIMIT)
        option(l, ic_article_fill, "Open as text", () -> edit(f, false));
    } else {
      option(
          l,
          ic_tab,
          "Open in new tab",
          () -> {
            tabs.add(f);
            tab = tabs.size() - 1;
            openDir(f);
          });
      option(
          l,
          ic_vertical_split,
          "Open in other panel",
          () -> {
            navx.other = f;
            navx.split = true;
            prefs.edit().putBoolean("split", true).apply();
            go(1);
          });
      option(l, ic_wifi, "Share over Wi-Fi", () -> new WifiShare(this).open(f));
    }

    hint(l, "Organize");
    if ((page == 0 || (page == 4 && category < 0))
        && f.getParentFile() != null
        && (page == 0 ? history.isSmartDefault() : !recentOpenedTab)) {
      File parentFolder = f.getParentFile();
      option(
          l,
          ic_visibility_off,
          "Hide \"" + title(parentFolder) + "\" from Recent",
          () -> {
            history.excludeFolder(parentFolder);
            toast("Hidden from Recent");
            if (page == 0) refreshRecent();
            else load();
          });
    }
    if (!fromDock || !Dock.contains(Dock.selectionOrder(this), Dock.STAR))
      option(l, ic_star, stars().contains(f.getPath()) ? "Remove star" : "Star", () -> star(one));
    option(
        l,
        ic_add_to_home,
        getString(R.string.add_to_home_screen),
        () -> HomeShortcuts.pin(this, f));
    option(l, ic_edit, "Rename", () -> renameFile(f));
    boolean isHiddenFile = f.getName().startsWith(".");
    option(
        l,
        isHiddenFile ? ic_visibility : ic_visibility_off,
        isHiddenFile ? "Unhide" : "Hide",
        () -> toggleHideFile(f));
    if (!fromDock) option(l, ic_content_copy, "Copy to…", () -> chooseDestination(one, false));
    if (!fromDock || !Dock.contains(Dock.selectionOrder(this), 15))
      option(l, ic_drive_file_move, "Move to…", () -> chooseDestination(one, true));
    if (dialog instanceof MediaStage) {
      MediaStage stage = (MediaStage) dialog;
      optionRow(
          l,
          ic_tag_outline,
          "Tags",
          () -> {
            stage.hideMenu();
            organize.media(f);
          });
    } else option(l, ic_tag_outline, "Tags", () -> organize.edit(one));
    if (f.isDirectory()) option(l, ic_palette, "Customize folder", () -> organize.folder(f));
    if (f.isDirectory() && stars().contains(f.getPath()))
      option(l, ic_edit, "Edit shortcut", () -> Shortcut.bookmark(this, f).edit(false));
    option(l, ic_lock_fill, "Move to Secure", () -> secure.move(one));
    option(l, ic_copy_path, "Copy path", () -> tools.copyPath(f));

    hint(l, "Tools & archive");
    if (!f.isDirectory()) {
      if (Disk.ext(f).equals("pdf") && Modules.installed(this, Modules.PDF))
        option(l, ic_article_fill, "PDF Toolbox", () -> PdfTools.open(this, f));
      if (Disk.kind(f) == 0 && Modules.installed(this, Modules.MEDIA)) {
        option(l, ic_edit, "Edit photo", () -> PhotoEditor.open(this, f));
        option(l, ic_compress, "Reduce photo size", () -> PhotoEditor.open(this, f, true));
        option(l, ic_image_fill, "Image tools", () -> MediaStudio.imageTools(this, f));
      }
      if (Disk.kind(f) == 1 && Modules.installed(this, Modules.MEDIA)) {
        option(l, ic_edit, "Edit video", () -> VideoEditor.open(this, f));
        option(l, ic_compress, "Reduce video size", () -> VideoEditor.open(this, f, true));
      }
      option(l, ic_manage_search, "Inspect format", () -> UniversalInspector.show(this, f));
      option(l, ic_code, "Hex viewer", () -> viewers.hex(f, 0));
      option(l, ic_fingerprint, "Checksums", () -> tools.hash(f));
      if (Archives.isBrowsableArchive(f)) {
        option(l, ic_folder_zip, "Browse archive", () -> Archives.browse(this, f));
        option(l, ic_unarchive, "Extract here", () -> Archives.extractHere(this, f));
        option(
            l,
            ic_compress,
            "Extract in place (save space)",
            () -> Archives.confirmInPlace(this, f, null));
      } else if (Archives.isSingleStreamCompressed(f)) {
        option(l, ic_unarchive, "Decompress here", () -> Archives.extractHere(this, f));
        option(
            l,
            ic_compress,
            "Decompress in place (save space)",
            () -> Archives.confirmInPlace(this, f, null));
      }
      if (EncryptedArchive.isEncrypted(f)) {
        option(l, ic_unarchive, "Decrypt & extract", () -> Archives.extractHere(this, f));
        option(
            l,
            ic_compress,
            "Decrypt in place (save space)",
            () -> Archives.confirmInPlace(this, f, null));
      }
      if (!Archives.isExtractable(f))
        option(l, ic_compress, "Compress to GZIP", () -> viewers.gzip(f, false));
    } else if (Modules.installed(this, Modules.COMPARE)) {
      option(l, ic_compare_arrows, "Compare folder…", () -> FolderCompare.open(this, f));
    }
    if (!fromDock || !Dock.contains(Dock.selectionOrder(this), 23))
      option(
          l,
          ic_folder_zip_fill,
          Modules.installed(this, Modules.ARCHIVES) ? "Create archive…" : "Compress to ZIP",
          () -> compress(one));

    hint(l, "Info");
    if (dialog instanceof MediaStage) {
      MediaStage stage = (MediaStage) dialog;
      optionRow(l, ic_info, "Details", () -> {
        stage.hideMenu();
        stage.information();
      });
      optionRow(
          l,
          ic_delete,
          "Move to bin",
          () -> {
            stage.hideMenu();
            stage.confirmDelete();
          });
    } else {
      option(l, ic_info, "Details", () -> showFileDetails(f));
      if (!fromDock) option(l, ic_delete, "Move to bin", () -> remove(one, false));
    }
  }

  void showFileDetails(File f) {
    if (f.isDirectory()) {
      SelectionDetails.show(this, Collections.singletonList(f));
      return;
    }
    FileInformation.show(this, f);
  }

  void toggleHideFile(File f) {
    File parent = f.getParentFile();
    if (parent == null) return;
    String name = f.getName();
    boolean currentlyHidden = name.startsWith(".");
    String targetName = currentlyHidden ? name.substring(1) : "." + name;
    if (targetName.isEmpty()) return;
    File dest = new File(parent, targetName);
    if (dest.exists()) {
      toast("A file named " + targetName + " already exists");
      return;
    }
    if (f.renameTo(dest)) {
      clearSelection();
      refresh();
      toast(currentlyHidden ? "Unhidden " + targetName : "Hidden " + name);
    } else {
      toast("Could not update visibility");
    }
  }

  void star(List<File> files) {
    Set<String> values = stars();
    List<String> order = orderedStars();
    boolean remove = true;
    for (File f : files) if (!values.contains(f.getPath())) remove = false;
    for (File f : files) {
      if (remove) {
        values.remove(f.getPath());
        order.remove(f.getPath());
      } else {
        values.add(f.getPath());
        if (!order.contains(f.getPath())) order.add(f.getPath());
      }
    }
    prefs
        .edit()
        .putStringSet("stars", values)
        .putString("starOrder", new JSONArray(order).toString())
        .apply();
    clearSelection();
    if (page == 0 && homeStars != null) {
      homeStars.removeAllViews();
      new HomeLayout(this).starred(homeStars);
    }
    side.bind();
    if (page == 2) refresh();
    toast(remove ? "Removed from starred" : "Starred");
  }

  void relink(File old, File dest) {
    relink(Collections.singletonMap(old, dest));
  }

  void relink(Map<File, File> paths) {
    Organize.relocate(prefs, paths);
    HomeShortcuts.relocate(this, paths);
    Set<String> updated = new HashSet<>();
    List<String> ordered = new ArrayList<>();
    outer:
    for (String s : orderedStars()) {
      for (File f = new File(s); f != null; f = f.getParentFile()) {
        if (!paths.containsKey(f)) continue;
        File dest = paths.get(f);
        if (dest != null) {
          String next = dest.getPath() + s.substring(f.getPath().length());
          if (updated.add(next)) ordered.add(next);
        }
        continue outer;
      }
      if (updated.add(s)) ordered.add(s);
    }
    prefs
        .edit()
        .putStringSet("stars", updated)
        .putString("starOrder", new JSONArray(ordered).toString())
        .apply();
  }

  String error(Exception e) {
    return e.getMessage() == null ? "Operation unavailable" : e.getMessage();
  }

  interface Work {
    String run() throws Exception;
  }

  void transfer(String title, Work work, Runnable success) {
    transfer(title, work, success, null);
  }

  private void transfer(String title, Work work, Runnable success, TransferReceipt receipt) {
    if (busy || Background.transfer() != null) {
      toast("Another operation is running");
      return;
    }
    Background.Task t = new Background.Task(this, title, false);
    busy = true;
    dockMotion.show();
    ui.removeCallbacks(hideStatus);
    hideStatus.run();
    positionFeedback();
    banner.transferProgress(t, title.startsWith("Moving"));
    if (selecting) clearSelection();
    else updateFooter(false);
    writes.submit(
        () -> {
          Disk.monitor.set(t);
          String message = null;
          Exception problem = null;
          try {
            t.step(0);
            message = work.run();
          } catch (Exception e) {
            problem = e;
          } finally {
            Disk.monitor.remove();
          }
          final String msg = message;
          final Exception error = problem;
          Background.ui.post(
              () -> {
                Main target = t.owner;
                t.finish(error == null);
                if (target == null || target.isDestroyed()) return;
                target.busy = false;
                if (receipt != null && !receipt.destinations.isEmpty())
                  target.markArrivals(receipt.destinations);
                boolean move = title.startsWith("Moving");
                target.homeIndex.invalidate();
                target.cache.evictAll();
                if (error == null && target == this && !paused && dialog == null && success != null)
                  success.run();
                else target.refresh();
                if (error != null) {
                  if (t.cancelled) {
                    target.banner.completeTransfer(
                        "Cancelled", "Completed items kept", move, true, null);
                  } else {
                    target.banner.running = false;
                    target.banner.collapse();
                    if (!target.paused)
                      target.hint(
                          target.sheet("Operation stopped"),
                          target.error(error) + "\nCompleted items were kept.");
                  }
                } else if (receipt != null && receipt.first != null) {
                  target.banner.running = false;
                  target.banner.collapse();
                  if (target.paused) target.pendingReceipt = receipt;
                  else if (target.dialog == null) target.showReceipt(receipt);
                  else target.toast(receipt.message());
                } else if (msg != null && !target.paused) {
                  target.banner.completeTransfer(msg, null, move, false, null);
                } else {
                  target.banner.running = false;
                  target.banner.collapse();
                }
              });
        });
  }

  void job(Work task, Runnable success) {
    if (busy) {
      toast("Another operation is running");
      return;
    }
    dockMotion.show();
    busy = true;
    if (selecting) clearSelection();
    else updateFooter(false);
    writes.submit(
        () -> {
          try {
            String msg = task.run();
            ui.post(
                () -> {
                  if (isDestroyed()) return;
                  busy = false;
                  homeIndex.invalidate();
                  cache.evictAll();
                  if (success != null) success.run();
                  else refresh();
                  if (msg != null) toast(msg);
                });
          } catch (Exception e) {
            ui.post(
                () -> {
                  if (isDestroyed()) return;
                  busy = false;
                  homeIndex.invalidate();
                  refresh();
                  hint(
                      sheet("Operation stopped"),
                      error(e) + "\nAny completed items have been kept.");
                });
          }
        });
  }

  void chooseDestination(List<File> files, boolean cut) {
    List<File> items = new ArrayList<>(files);
    Folders.choose(
        this,
        null,
        cut ? "Move to" : "Copy to",
        cut ? "Move here" : "Copy here",
        true,
        dest -> transferTo(items, cut, dest),
        cut ? () -> secure.move(items) : null);
  }

  List<File> top(List<File> files) {
    Set<File> set = new HashSet<>(files);
    List<File> result = new ArrayList<>();
    outer:
    for (File file : files) {
      for (File p = file.getParentFile(); p != null; p = p.getParentFile())
        if (set.contains(p)) continue outer;
      result.add(file);
    }
    return result;
  }

  void transferTo(List<File> files, boolean cut, File dest) {
    if (!all || !valid(dest) || !dest.isDirectory()) {
      toast("Destination is unavailable");
      return;
    }
    List<File> items = top(files);
    if (busy || items.isEmpty()) return;
    File targetVolume = volumes.rootFor(dest);
    Volumes.Drive drive = volumes.mounted.get(targetVolume);
    if (drive != null && drive.readOnly) {
      toast("This drive is read only");
      return;
    }
    if (cut) {
      for (File file : items) {
        Volumes.Drive source = volumes.mounted.get(volumes.rootFor(file));
        if (source != null && source.readOnly) {
          confirm(
              "This drive is read only",
              "The originals cannot be removed. Copy the selection to " + title(dest) + " instead?",
              "Copy here",
              () -> transferTo(items, false, dest));
          return;
        }
      }
    }
    TransferReceipt receipt = new TransferReceipt(cut);
    transfer(
        cut ? "Moving files" : "Copying files",
        () -> {
          ArrayList<Undo.Change> changes = new ArrayList<>();
          MediaUpdates media = new MediaUpdates();
          try {
            int index = 0;
            for (File f : items) {
              Disk.checkpoint(0);
              Disk.check(valid(f) && !volumes.atRoot(f), "Source unavailable");
              if (cut && dest.equals(f.getParentFile())) continue;
              File target = Disk.unique(dest, f.getName());
              try {
                if (cut) volumes.move(f, target);
                else Disk.transfer(f, target, false);
              } finally {
                // A cancelled directory copy may already have completed individual files.
                if (target.exists()) media.add(cut ? f : null, target);
              }
              if (receipt.first == null) receipt.first = target;
              receipt.count++;
              receipt.destinations.add(target);
              if (cut) {
                relink(f, target);
                changes.add(new Undo.Change(f, target));
              }
              Disk.monitor.get().progress(++index, items.size());
            }
          } finally {
            media.publish(this);
            if (cut && !changes.isEmpty()) undo.record("move", changes);
          }
          return receipt.count == 0 ? "Already in this folder" : null;
        },
        null, receipt);
  }

  void compress(List<File> files) {
    if (files.isEmpty()) return;
    List<File> items = top(files);
    File source = items.get(0).getParentFile();
    boolean extended = Modules.installed(this, Modules.ARCHIVES);
    LinearLayout b = sheet(extended ? "Create archive" : "Create ZIP");
    TextView subHint =
        add(
            b,
            label(
                items.size()
                    + (items.size() == 1 ? " item" : " items")
                    + "  ·  Originals stay in place",
                13,
                sub,
                false));
    gap(b, 8);

    int[] fmt = {0}; // 0=ZIP, 1=TAR.GZ, 2=TAR.XZ, 3=TAR, 4=Encrypted (.lzip)
    int[] zipLevel = {6}; // 1=Fast, 6=Balanced, 9=Maximum
    boolean[] deleteOriginals = {false};
    String[] suffixes = {".zip", ".tar.gz", ".tar.xz", ".tar", ".lzip"};
    String stem = items.size() == 1 ? items.get(0).getName() : "Archive";

    LinearLayout fmtRow = extended ? add(b, row()) : null;
    if (fmtRow != null) {
      fmtRow.setBackground(shape(raised, 22));
      pad(fmtRow, 4, 4);
      gap(b, 10);
    }

    EditText name = add(b, new EditText(this));
    name.setSingleLine(true);
    name.setTextColor(fg);
    name.setHintTextColor(sub);
    name.setBackground(shape(raised, 18));
    pad(name, 14, 12);
    name.setHint("Archive name");
    name.setContentDescription("Archive name");
    name.setText(stem + ".zip");
    name.setSelection(0, stem.length());

    LinearLayout levelWrap = add(b, col());
    ((LinearLayout.LayoutParams) levelWrap.getLayoutParams()).topMargin = dp(8);
    LinearLayout levelRow = add(levelWrap, row());
    levelRow.setBackground(shape(raised, 20));
    pad(levelRow, 4, 4);
    int[] levels = {1, 6, 9};
    String[] levelNames = {"Fast", "Balanced", "Maximum"};
    Runnable renderLevels =
        new Runnable() {
          public void run() {
            levelRow.removeAllViews();
            for (int i = 0; i < levels.length; i++) {
              final int lv = levels[i];
              boolean on = zipLevel[0] == lv;
              TextView c = put(levelRow, one(levelNames[i], 12, on ? onAccent : sub, true), 0, 34, 1);
              c.setGravity(Gravity.CENTER);
              touch(
                  c,
                  on ? accent : 0,
                  16,
                  () -> {
                    zipLevel[0] = lv;
                    run();
                  });
              if (i + 1 < levels.length) gap(levelRow, 4);
            }
          }
        };
    renderLevels.run();

    EditText pw = add(b, new EditText(this));
    pw.setSingleLine(true);
    pw.setTextColor(fg);
    pw.setHintTextColor(sub);
    pw.setBackground(shape(raised, 18));
    pad(pw, 14, 12);
    pw.setHint("Encryption password (AES-256)");
    pw.setInputType(
        android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
    pw.setVisibility(View.GONE);
    ((LinearLayout.LayoutParams) pw.getLayoutParams()).topMargin = dp(8);

    if (fmtRow != null) {
      String[] labels = {"ZIP", "TAR.GZ", "TAR.XZ", "TAR", "AES"};
      Runnable renderFmt =
          new Runnable() {
            public void run() {
              fmtRow.removeAllViews();
              for (int i = 0; i < labels.length; i++) {
                final int idx = i;
                boolean on = fmt[0] == i;
                TextView chipView =
                    put(fmtRow, one(labels[i], 12, on ? onAccent : sub, true), 0, 38, 1);
                chipView.setGravity(Gravity.CENTER);
                touch(
                    chipView,
                    on ? accent : 0,
                    18,
                    () -> {
                      if (fmt[0] == idx) return;
                      String cur = name.getText().toString().trim();
                      for (String sfx : suffixes) {
                        if (cur.toLowerCase(Locale.ROOT).endsWith(sfx)) {
                          cur = cur.substring(0, cur.length() - sfx.length());
                          break;
                        }
                      }
                      if (cur.isEmpty()) cur = stem;
                      fmt[0] = idx;
                      name.setText(cur + suffixes[idx]);
                      name.setSelection(0, cur.length());
                      levelWrap.setVisibility(idx == 0 ? View.VISIBLE : View.GONE);
                      pw.setVisibility(idx == 4 ? View.VISIBLE : View.GONE);
                      run();
                    });
                if (i + 1 < labels.length) gap(fmtRow, 3);
              }
            }
          };
      renderFmt.run();
    }

    gap(b, 10);
    LinearLayout inPlaceRow = add(b, row());
    pad(inPlaceRow, 14, 10);
    put(inPlaceRow, one("Remove originals after archiving", 14, fg, false), 0, WRAP, 1);
    Switch delSwitch = put(inPlaceRow, new Switch(this), WRAP, WRAP, 0);
    delSwitch.setClickable(false);
    delSwitch.setFocusable(false);
    delSwitch.setThumbTintList(ColorStateList.valueOf(sub));
    delSwitch.setTrackTintList(ColorStateList.valueOf(chip));
    touch(
        inPlaceRow,
        raised,
        18,
        () -> {
          deleteOriginals[0] = !deleteOriginals[0];
          delSwitch.setChecked(deleteOriginals[0]);
          delSwitch.setThumbTintList(ColorStateList.valueOf(deleteOriginals[0] ? accent : sub));
          subHint.setText(
              items.size()
                  + (items.size() == 1 ? " item" : " items")
                  + (deleteOriginals[0]
                      ? "  ·  Originals removed after verified archive"
                      : "  ·  Originals stay in place"));
        });

    gap(b, 10);
    RadioGroup destinations = add(b, new RadioGroup(this));
    ArrayList<File> folders = new ArrayList<>();
    for (File folder : new File[] {source, dir}) {
      if (folders.contains(folder) || items.contains(folder)) continue;
      folders.add(folder);
      RadioButton option = new RadioButton(this);
      option.setId(View.generateViewId());
      option.setTextColor(fg);
      option.setText(title(folder) + (folder.equals(source) ? " · Source folder" : " · Browse"));
      option.setMinimumHeight(dp(48));
      add(destinations, option);
    }
    destinations.check(destinations.getChildAt(0).getId());
    gap(b, 12);
    add(
        b,
        pill(
            ic_folder_zip_fill,
            "Create archive",
            accent,
            onAccent,
            () -> {
              String base = name.getText().toString().trim();
              String sfx = suffixes[fmt[0]];
              if (base.isEmpty()
                  || base.equalsIgnoreCase(sfx)
                  || base.contains("/")
                  || base.contains("\\")) {
                name.setError("Enter a file name");
                return;
              }
              char[] password = fmt[0] == 4 ? pw.getText().toString().toCharArray() : null;
              if (fmt[0] == 4 && (password == null || password.length == 0)) {
                pw.setError("Enter a password");
                return;
              }
              File folder =
                  folders.get(
                      destinations.indexOfChild(
                          destinations.findViewById(destinations.getCheckedRadioButtonId())));
              String filename =
                  base.toLowerCase(Locale.ROOT).endsWith(sfx) ? base : base + sfx;
              File[] output = new File[1];
              int chosenFmt = fmt[0];
              int chosenLevel = zipLevel[0];
              boolean removeSrc = deleteOriginals[0];
              close();
              transfer(
                  chosenFmt == 1
                      ? "Creating TAR.GZ"
                      : chosenFmt == 2
                          ? "Creating TAR.XZ"
                          : chosenFmt == 3
                              ? "Creating TAR"
                              : chosenFmt == 4 ? "Encrypting archive" : "Creating ZIP",
                  () -> {
                    output[0] = Disk.unique(folder, filename);
                    if (chosenFmt == 1)
                      TarArchive.create(items, output[0], TarArchive.COMP_GZIP);
                    else if (chosenFmt == 2)
                      TarArchive.create(items, output[0], TarArchive.COMP_XZ);
                    else if (chosenFmt == 3)
                      TarArchive.create(items, output[0], TarArchive.COMP_NONE);
                    else if (chosenFmt == 4) {
                      EncryptedArchive.create(items, output[0], password);
                      Arrays.fill(password, '\0');
                    } else {
                      Archives.createZip(items, output[0], chosenLevel);
                    }
                    if (removeSrc && output[0].isFile() && output[0].length() > 0) {
                      for (File srcFile : items) {
                        if (!srcFile.equals(output[0])) Disk.erase(srcFile);
                      }
                    }
                    return "Created " + output[0].getName();
                  },
                  () -> {
                    clearSelection();
                    reveal(folder);
                    if (chosenFmt <= 3) Archives.browse(this, output[0]);
                  });
            }));
  }

  void extract(File f) {
    Archives.extractHere(this, f);
  }

  void reveal(File folder) {
    openDir(folder);
  }

  void encryptArchive(List<File> items) {
    if (items.isEmpty()) return;
    File folder = items.get(0).getParentFile();
    String base = items.size() == 1 ? items.get(0).getName() : "Encrypted";
    LinearLayout b = sheet("Encrypt archive (.lzip)");
    hint(b, "Protected with AES-256-GCM. Remember this password — it cannot be recovered.");
    EditText pw = new EditText(this);
    pw.setHint("Password");
    pw.setTextColor(fg);
    pw.setHintTextColor(sub);
    pw.setSingleLine(true);
    pw.setInputType(
        android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
    add(b, pw);
    gap(b, 10);
    add(
        b,
        pill(
            ic_lock_fill,
            "Create encrypted archive",
            accent,
            onAccent,
            () -> {
              char[] password = pw.getText().toString().toCharArray();
              if (password.length == 0) {
                pw.setError("Enter password");
                return;
              }
              transfer(
                  "Encrypting archive",
                  () -> {
                    File dest = Disk.unique(folder, base + ".lzip");
                    EncryptedArchive.create(items, dest, password);
                    Arrays.fill(password, '\0');
                    return "Created " + dest.getName();
                  },
                  () -> reveal(folder));
            }));
  }

  void compressTarGz(List<File> items) {
    if (items.isEmpty()) return;
    File folder = items.get(0).getParentFile();
    String base = items.size() == 1 ? items.get(0).getName() : "Archive";
    File[] output = new File[1];
    transfer(
        "Creating TAR.GZ",
        () -> {
          File dest = output[0] = Disk.unique(folder, base + ".tar.gz");
          TarArchive.create(items, dest, true);
          return "Created " + dest.getName();
        },
        () -> reveal(folder));
  }

  void extractTo(File f, File folder) {
    Archives.extractTo(this, f, folder);
  }

  Deletion deletion;
  DeleteBanner banner;
  Duplicates comparing;
  FolderCompare activeCompare;

  // The receipt records actual destinations, including any collision suffixes.
  final Set<File> arrivals = new HashSet<>();
  final Runnable clearArrivals = () -> {
    arrivals.clear();
    invalidateArrivalRows();
  };

  private void invalidateArrivalRows() {
    for (ViewGroup host : new ViewGroup[]{listView,navx.second,homeRecent}) {
      if (host == null) continue;
      for (int i=0; i<host.getChildCount(); i++) host.getChildAt(i).invalidate();
    }
  }

  private void markArrivals(Set<File> destinations) {
    arrivals.addAll(destinations);
    ui.removeCallbacks(clearArrivals);
    ui.postDelayed(clearArrivals, 60000);
    invalidateArrivalRows();
  }

  LinearLayout dropPanel;

  private void dismissDrop() {
    // Remove hit targets immediately. Only the visual panel remains during the fade.
    LinearLayout panel = dropPanel;
    if (panel != null && panel.isLaidOut() && Motion.enabled()
        && noticeBar.getParent() instanceof ViewGroup) {
      ViewGroupOverlay overlay = ((ViewGroup) noticeBar.getParent()).getOverlay();
      panel.animate().cancel();
      overlay.add(panel);
      panel.animate().alpha(0).translationY(dp(5)).setDuration(120)
          .setInterpolator(Motion.EASE).withEndAction(() -> overlay.remove(panel)).start();
    }
    cancelDrop();
  }

  void cancelDrop() {
    if (dropPanel == null) return;
    noticeBar.removeView(dropPanel);
    dropPanel = null;
    noticeText.setVisibility(View.VISIBLE);
    noticeBar.setVisibility(View.GONE);
  }

  void confirmDrop(List<File> files, File dest) {
    if (paused || busy || dialog != null || files.isEmpty() || isDestroyed()) return;
    ui.removeCallbacks(hideStatus);
    hideStatus.run();
    positionFeedback();
    LinearLayout panel = dropPanel = col();
    int width = Math.min(390, side.contentWidth() - 28);
    put(noticeBar, panel, width, WRAP, 0);
    noticeBar.setPadding(0,0,0,0);
    noticeBar.setBackground(null);
    panel.setBackground(shape(chip,26));
    panel.setClickable(true);
    panel.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    noticeText.setVisibility(View.GONE);
    pad(panel,10,10);
    String what = files.size() == 1 ? files.get(0).getName() : files.size() + " items";
    TextView summary = add(panel, one(what,15,onChip,true));
    summary.setEllipsize(TextUtils.TruncateAt.MIDDLE);
    pad(summary,8,3);
    TextView path = add(panel, one("To " + volumes.relative(dest),13,onChip,false));
    path.setEllipsize(TextUtils.TruncateAt.MIDDLE);
    pad(path,8,3);
    gap(panel,8);
    LinearLayout actions = add(panel,row());
    boolean copyOnly = false;
    for (File file : files) {
      Volumes.Drive drive = volumes.mounted.get(volumes.rootFor(file));
      if (drive != null && drive.readOnly) { copyOnly = true; break; }
    }
    boolean[] move = {!copyOnly};
    TextView mode = put(actions,one("",14,onChip,true),0,48,1);
    mode.setGravity(Gravity.CENTER);
    Runnable sync = () -> {
      mode.setText(move[0] ? "Move" : "Copy");
      mode.setContentDescription(move[0] ? "Move, switch to copy" : "Copy, switch to move");
      mode.setCompoundDrawablesRelativeWithIntrinsicBounds(0,0,ic_keyboard_arrow_down,0);
      mode.setCompoundDrawableTintList(ColorStateList.valueOf(onChip));
    };
    sync.run();
    if (copyOnly) {
      mode.setContentDescription("Copy");
      mode.setCompoundDrawables(null,null,null,null);
    } else {
      pad(mode,6,0);
      touch(mode,blend(chip,onChip,.08f),22,() -> {
        move[0] = !move[0];
        sync.run();
        Motion.fade(mode);
      });
    }
    gap(actions,4);
    TextView cancel = put(actions,one("Cancel",14,onChip,true),0,48,1);
    cancel.setContentDescription("Cancel");
    cancel.setGravity(Gravity.CENTER);
    touch(cancel,0,24,() -> {
      if (dropPanel != panel) return;
      dismissDrop();
    });
    TextView confirm = put(actions,one("Confirm",14,onAccent,true),0,48,1.15f);
    confirm.setContentDescription("Confirm");
    confirm.setGravity(Gravity.CENTER);
    touch(confirm,accent,24,() -> {
      if (dropPanel != panel || paused || isDestroyed() || dialog != null || busy) return;
      dismissDrop();
      transferTo(files,move[0],dest);
    });
    Motion.press(cancel,.96f);
    Motion.press(confirm,.96f);
    noticeBar.setVisibility(View.VISIBLE);
    Motion.fade(noticeBar);
    Motion.enter(panel,0,dp(6));
  }

  LinearLayout noticeBar;
  TextView noticeText, noticeAction;
  final Runnable hideStatus = () -> {
    cancelDrop();
    noticeBar.setVisibility(View.GONE);
    noticeAction.setOnClickListener(null);
    noticeAction.setVisibility(View.GONE);
  };

  private static final class TransferReceipt {
    final boolean move;
    final Set<File> destinations = new HashSet<>();
    File first;
    int count;

    TransferReceipt(boolean move) { this.move = move; }

    String message() {
      return count + (count == 1 ? " item" : " items") + (move ? " moved" : " copied");
    }
  }

  private TransferReceipt pendingReceipt;
  private File revealFile;

  private void showReceipt(TransferReceipt receipt) {
    File folder = receipt.first.getParentFile();
    notice(receipt.message(), false);
    ui.removeCallbacks(hideStatus);
    noticeAction.setVisibility(View.VISIBLE);
    noticeAction.setTextColor(onChip);
    pad(noticeAction, 14, 0);
    touch(noticeAction, blend(chip, onChip, .10f), 24, () -> {
      hideStatus.run();
      if (!all || !valid(folder) || !folder.isDirectory()) {
        toast("Destination is unavailable");
        return;
      }
      navx.secondActive = false;
      revealFile = receipt.first;
      openDir(folder);
      revealFile = null;
    });
    noticeText.setMaxWidth(Math.max(dp(64), dp(side.contentWidth() - 60)
        - (int) Math.ceil(noticeAction.getPaint().measureText(noticeAction.getText().toString())) - dp(28)));
    noticeBar.setPaddingRelative(0, dp(4), dp(4), dp(4));
    noticeBar.setBackground(shape(chip, 28));
    Motion.press(noticeAction, .96f);

    int duration = getSystemService(android.view.accessibility.AccessibilityManager.class)
        .getRecommendedTimeoutMillis(5500, android.view.accessibility.AccessibilityManager.FLAG_CONTENT_TEXT
            | android.view.accessibility.AccessibilityManager.FLAG_CONTENT_CONTROLS);
    ui.postDelayed(hideStatus, duration);
  }

  static final class Rotation {
    final File dir;
    final List<File> selected;
    final FolderCompare.Result compareResult;

    Rotation(Main m) {
      dir = m.dir;
      selected = new ArrayList<>(m.selected);
      compareResult = m.activeCompare != null ? m.activeCompare.result : null;
    }
  }

  @Override
  public Object onRetainNonConfigurationInstance() {
    if (deletion != null && deletion.owner == this) deletion.owner = null;
    if (deletion == null && (!selected.isEmpty() && page != 6 || activeCompare != null))
      return new Rotation(this);
    return deletion;
  }

  void positionFeedback() {
    if (footer == null) return;
    noticeBar.setTranslationX(side.centerOffset());
    positionBanner(banner);
    if (page == 0) positionBanner(selectionBar);
    int inset = frame.getPaddingBottom();
    int gap = dock == null || dockMotion.fixed == 1 ? dp(8) : Math.max(0, inset + dp(14) - dp(7));
    noticeBar.setTranslationY(-inset - footer.getHeight() - gap);
    browseFab.syncPosition();
  }

  void positionBanner(View overlay) {
    if (overlay != null && overlay.getParent() == frame.getParent()) {
      overlay.setTranslationX(side.centerOffset());
      FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) overlay.getLayoutParams();
      int width = Math.min(dp(500), dp(side.contentWidth() - 24));
      if (width > 0 && lp.width != width) {
        lp.width = width;
        overlay.setLayoutParams(lp);
      }
      int top = frame.getPaddingTop() + dp(6);
      if (lp.topMargin != top) {
        lp.topMargin = top;
        overlay.setLayoutParams(lp);
      }
    }
  }

  void showDeletionProgress(int done, int total) {
    ui.removeCallbacks(hideStatus);
    hideStatus.run();
    positionFeedback();
    banner.progress(deletion, done);
  }

  void notice(String msg, boolean error) {
    cancelDrop();
    ui.removeCallbacks(hideStatus);
    positionFeedback();
    noticeText.setTextColor(onChip);
    noticeText.setText(msg);
    noticeAction.setOnClickListener(null);
    noticeAction.setVisibility(View.GONE);
    noticeBar.setPadding(0, 0, 0, 0);
    noticeBar.setBackground(shape(chip, 22));
    pad(noticeText, 18, 10);
    noticeText.setMaxWidth(Math.max(dp(160), dp(side.contentWidth() - 40)));
    noticeText.setMaxLines(3);
    noticeText.setEllipsize(TextUtils.TruncateAt.END);
    noticeBar.setVisibility(View.VISIBLE);
    Motion.fade(noticeBar);
    ui.postDelayed(hideStatus, error ? 5000 : 1800);
  }

  final SharedPreferences.OnSharedPreferenceChangeListener binChanges =
      (prefs, key) -> {
        if (BinCleanup.COUNT.equals(key) && !paused && !isDestroyed()) {
          if (page == 3 && !busy) {
            selected.removeIf(f -> !prefs.contains("bin:" + f.getParentFile()));
            if (selecting) selectionChanged();
            load();
          }
          reportExpired();
        }
      };

  void reportExpired() {
    int total = prefs.getInt(BinCleanup.COUNT, 0);
    int n = total - prefs.getInt("binReported", 0);
    if (n <= 0) return;
    prefs.edit().putInt("binReported", total).apply();
    notice(
        n + (n == 1 ? " item" : " items") + " automatically deleted from Bin after 30 days", false);
  }

  void emptyBin() {
    if (busy) {
      notice("Another operation is running", true);
      return;
    }
    int id = epoch;
    writes.execute(
        () -> {
          try {
            List<File> items = binItems();
            ui.post(
                () -> {
                  if (id != epoch
                      || isDestroyed()
                      || isFinishing()
                      || page != 3
                      || busy
                      || dialog != null) return;
                  if (items.isEmpty()) {
                    notice("Your bin is empty", false);
                    return;
                  }
                  String n = items.size() == 1 ? "1 item" : items.size() + " items";
                  confirm(
                      "Empty bin?",
                      "Permanently delete " + n + " from the Bin? This cannot be undone.",
                      "Empty bin",
                      () -> startDeletion(items, true, false));
                });
          } catch (IOException | RuntimeException e) {
            ui.post(
                () -> {
                  if (!isDestroyed()) notice("Couldn’t read the Bin", true);
                });
          }
        });
  }

  void remove(List<File> files, boolean forever) {
    if (files.isEmpty()) return;
    if (busy) {
      notice("Another operation is running", true);
      return;
    }
    List<File> items = top(new ArrayList<>(new LinkedHashSet<>(files)));
    String n = items.size() == 1 ? items.get(0).getName() : items.size() + " items";
    if (forever) {
      confirm(
          "Permanently delete?",
          n + " will be deleted. This cannot be undone.",
          "Delete permanently",
          () -> startDeletion(items, true, false));
      return;
    }
    boolean[] skipBin = {prefs.getBoolean("permanentDeleteDefault", false)};
    LinearLayout l = sheet(skipBin[0] ? "Permanently delete?" : "Move to bin?");
    View hv = l.getChildCount() >= 2 ? l.getChildAt(l.getChildCount() - 2) : null;
    TextView heading =
        hv instanceof LinearLayout
                && ((LinearLayout) hv).getChildCount() > 1
                && ((LinearLayout) hv).getChildAt(1) instanceof TextView
            ? (TextView) ((LinearLayout) hv).getChildAt(1)
            : null;
    TextView desc = add(l, label("", 14, sub, false));
    pad(desc, 9, 9);
    desc.setLineSpacing(dp(3), 1);

    LinearLayout toggleRow = add(l, row());
    pad(toggleRow, 14, 12);
    put(toggleRow, icon(ic_delete_forever, fg), 21, 21, 0);
    gap(toggleRow, 12);
    put(toggleRow, one("Delete permanently (skip Bin)", 15, fg, false), 0, WRAP, 1);
    Switch sw = put(toggleRow, new Switch(this), WRAP, WRAP, 0);
    sw.setClickable(false);
    sw.setFocusable(false);
    sw.setChecked(skipBin[0]);
    sw.setTrackTintList(ColorStateList.valueOf(chip));

    gap(l, 12);
    LinearLayout actionHolder = add(l, col());
    Runnable refreshUi =
        () -> {
          boolean perm = skipBin[0];
          if (heading != null) heading.setText(perm ? "Permanently delete?" : "Move to bin?");
          desc.setText(
              perm
                  ? n + " will be permanently deleted right away. This cannot be undone."
                  : n
                      + (prefs.getBoolean(BinCleanup.ENABLED, true)
                          ? " can be restored from the Bin for 30 days."
                          : " can be restored from Lilac’s bin."));
          sw.setChecked(perm);
          sw.setThumbTintList(ColorStateList.valueOf(perm ? accent : sub));
          actionHolder.removeAllViews();
          add(
              actionHolder,
              pill(
                  perm ? ic_delete_forever : ic_delete,
                  perm ? "Delete permanently" : "Move to bin",
                  accent,
                  onAccent,
                  () -> {
                    close();
                    startDeletion(items, perm, false);
                  }));
        };
    touch(
        toggleRow,
        raised,
        18,
        () -> {
          skipBin[0] = !skipBin[0];
          refreshUi.run();
        });
    refreshUi.run();
  }

  void startDeletion(List<File> items, boolean forever, boolean privateCopy) {
    startDeletion(items, forever, privateCopy, Collections.emptyMap());
  }

  void startDeletion(
      List<File> items,
      boolean forever,
      boolean privateCopy,
      Map<File, DuplicateScan.Guard> guards) {
    if (busy
        || items.isEmpty()
        || isFinishing()
        || isDestroyed()
        || privateCopy && !secure.unlocked) return;
    dockMotion.show();
    if (selecting) clearSelection();
    Deletion task = new Deletion(this, items, forever, privateCopy);
    task.guards = guards;
    if (!guards.isEmpty() && comparing != null && comparing.similar && navx.pref("bgPhotos", false))
      task.background = new Background.Task(this, "Moving photos to Bin", true);
    if (guards.isEmpty() && page == 5 && tools.preset != 0) task.cleaner = tools.preset;
    task.attach(this);
    writes.execute(task);
  }

  void finishDeletion(Deletion task) {
    if (deletion != task || isDestroyed() || isFinishing()) return;
    deletion = null;
    task.owner = null;
    busy = false;

    rangeDrag.stop();
    int completed = task.removed.size();
    Set<File> removed = new HashSet<>(task.removed);
    removed.addAll(task.missing);
    if (task.privateCopy) {
      if (page == 6 && secure.unlocked) render();
      banner.complete(task, completed);
      return;
    }
    if (!removed.isEmpty()) {
      listDetails.invalidateFolders();
      arrivals.removeIf(f -> Deletion.contains(removed,f));
      history.forget(removed);
      ++recentRequest;
      homeIndex.invalidate();
      Set<String> starred = stars();
      if (starred.removeIf(path -> Deletion.contains(removed, new File(path))))
        prefs.edit().putStringSet("stars", starred).apply();
      if (selected.removeIf(f -> Deletion.contains(removed, f)) && header != null)
        selectionChanged();
      if (homeIndex.result != null)
        homeIndex.result.recent.removeIf(entry -> Deletion.contains(removed, entry.file));
      if (homeRecent != null)
        for (int i = homeRecent.getChildCount() - 1; i >= 0; i--) {
          View row = homeRecent.getChildAt(i);
          if (row instanceof FileCell && Deletion.contains(removed, ((FileCell) row).file))
            homeRecent.removeViewAt(i);
        }
      if (page == 0 && all && homeStars != null) {
        refreshRecent();
        homeStars.removeAllViews();
        new HomeLayout(this).starred(homeStars);
        homeIndex.request(this);
      }
      if (Deletion.contains(removed, dir)
          || navx.dual() && Deletion.contains(removed, navx.other)) {
        if (Deletion.contains(removed, dir)) {
          dir = root;
          tabs.set(tab, root);
          saveTabs();
        }
        if (navx.dual() && Deletion.contains(removed, navx.other)) navx.other = root;
        if (page == 1) render();
      }
      if (listView == null || navx.dual() && navx.second == null) omissions.addAll(removed);
      FileRows.prune(listView, removed);
      FileRows.prune(navx.second, removed);
      tree.prune(removed);
    }
    if (page == 3 && !task.permanent) load();
    if (dialog instanceof MediaStage && ((MediaStage) dialog).deleting) {
      ((MediaStage) dialog).deleted(task);
    }
    if (comparing != null && dialog == comparing.dialog && comparing.moving)
      comparing.moved(removed, task.removed, task.recoverable);
    banner.complete(task, completed);
  }

  void restore(List<File> files) {
    job(
        () -> {
          int restoredCount = 0;
          String failure = null;
          for (File f : files) {
            try {
              File box = f.getParentFile();
              File volume = volumes.rootFor(f);
              Disk.check(volume != null, "Reconnect the drive to restore this item");
              File b = bin(volume);
              Disk.safe(b);
              String path = BinCleanup.validate(prefs, b, f);
              File orig = new File(path);
              File parent = orig.getParentFile();
              Disk.check(!orig.equals(volume) && Volumes.allowed(volume, orig), "Invalid path");
              Disk.safe(parent);
              Disk.check(parent.isDirectory() || parent.mkdirs(), "Original folder unavailable");
              File restored = Disk.unique(parent, orig.getName());
              Disk.transfer(f, restored, true);
              Organize.relocate(prefs, Collections.singletonMap(f, restored));
              box.delete();
              SharedPreferences.Editor edit = prefs.edit();
              BinCleanup.forget(edit, box);
              edit.apply();
              restoredCount++;
            } catch (IOException | RuntimeException ex) {
              if (failure == null) failure = error(ex);
            }
          }
          return failure == null
              ? "Restored"
              : restoredCount + " of " + files.size() + " restored · " + failure;
        },
        null);
  }

  void pick(File folder) {
    if (!all) {
      accessInfo();
      return;
    }
    importDir = folder;
    try {
      startActivityForResult(
          new Intent(Intent.ACTION_OPEN_DOCUMENT)
              .setType("*/*")
              .addCategory(Intent.CATEGORY_OPENABLE)
              .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true),
          8);
    } catch (Exception e) {
      toast("No file picker is available");
    }
  }

  @Override
  protected void onActivityResult(int code, int result, Intent data) {
    super.onActivityResult(code, result, data);
    if (code == 117) {
      if (result == RESULT_OK && data != null && data.getData() != null && music.editor != null)
        music.editor.image(data.getData());
      return;
    }
    if (code == RootBrowser.REQ_IMPORT) {
      if (result == RESULT_OK && data != null && RootBrowser.active != null) {
        ArrayList<Uri> uris = new ArrayList<>();
        if (data.getClipData() != null) {
          for (int i = 0; i < data.getClipData().getItemCount(); i++)
            uris.add(data.getClipData().getItemAt(i).getUri());
        } else if (data.getData() != null) {
          uris.add(data.getData());
        }
        RootBrowser browser = RootBrowser.active;
        scan.submit(
            () -> {
              ArrayList<File> staged = new ArrayList<>();
              File stageDir = new File(getCacheDir(), "root_import");
              stageDir.mkdirs();
              for (Uri u : uris) {
                try {
                  String n = "Imported";
                  try (Cursor c =
                      getContentResolver()
                          .query(u, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                    if (c != null && c.moveToFirst() && !c.isNull(0)) n = c.getString(0);
                  }
                  File tmp = new File(stageDir, n);
                  try (InputStream in = getContentResolver().openInputStream(u)) {
                    if (in != null) {
                      Disk.write(in, tmp, Long.MAX_VALUE);
                      staged.add(tmp);
                    }
                  }
                } catch (Exception ignored) {
                }
              }
              ui.post(() -> browser.importFiles(staged));
            });
      }
      return;
    }
    if (drive.result(code, result, data)) return;
    if (providers.result(code, result, data)) return;
    if (code != 8 || result != RESULT_OK || data == null || importDir == null) return;
    File target = importDir;
    importDir = null;
    if (!valid(target)) {
      toast("Select the destination again");
      return;
    }
    ArrayList<Uri> uris = new ArrayList<>();
    if (data.getClipData() != null)
      for (int i = 0; i < data.getClipData().getItemCount(); i++)
        uris.add(data.getClipData().getItemAt(i).getUri());
    else if (data.getData() != null) uris.add(data.getData());
    job(
        () -> {
          for (Uri u : uris) {
            Disk.check(u != null && "content".equals(u.getScheme()), "Unsupported file");
            String n = "Imported file";
            try (Cursor c =
                getContentResolver()
                    .query(u, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
              if (c != null && c.moveToFirst() && !c.isNull(0)) n = c.getString(0);
            }
            try (InputStream stream = getContentResolver().openInputStream(u)) {
              Disk.check(stream != null, "Cannot open file");
              Disk.write(stream, Disk.unique(target, n), Long.MAX_VALUE);
            }
          }
          return "Imported " + uris.size();
        },
        () -> {
          openDir(target);
        });
  }

  void installApk(File file) {
    try {
      Disk.check(
          (valid(file) || file.equals(updates.verified))
              && file.isFile()
              && file.canRead()
              && Disk.ext(file).equals("apk"),
          "APK unavailable");
      Disk.safe(file);
      // The system installer handles per-install approval as well as trusted sources.
      Uri uri = Reader.grant(this, file);
      Intent install =
          new Intent(Intent.ACTION_VIEW)
              .setDataAndType(uri, Reader.APK_MIME)
              .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
      install.setClipData(ClipData.newRawUri("APK", uri));
      startActivity(install);
    } catch (ActivityNotFoundException e) {
      hint(
          sheet("Installer unavailable"),
          "No Android package installer is available on this device.");
    } catch (SecurityException denied) {
      LinearLayout box = sheet("Installation blocked");
      hint(
          box,
          "Check whether Android allows Lilac Files to request installations. Your device"
              + " administrator may restrict this.");
      option(
          box,
          ic_settings,
          "Installation settings",
          () -> {
            try {
              startActivity(
                  new Intent(
                      Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                      Uri.parse("package:" + getPackageName())));
            } catch (ActivityNotFoundException | SecurityException unavailable) {
              toast("Installation settings unavailable");
            }
          });
    } catch (Exception e) {
      hint(sheet("Couldn’t open APK"), error(e));
    }
  }

  void external(File f, boolean share) {
    if (!share && Documents.office.containsKey(Disk.ext(f))) {
      Documents.open(this, f, null);
      return;
    }
    try {
      Uri u = share ? Reader.grant(this, f) : Reader.view(this, f);
      String type = Reader.mime(f);
      Intent i = new Intent(share ? Intent.ACTION_SEND : Intent.ACTION_VIEW);
      if (share) i.setType(type).putExtra(Intent.EXTRA_STREAM, u);
      else i.setDataAndType(u, type);
      i.setClipData(ClipData.newRawUri("File", u));
      i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
      try {
        startActivity(
            Intent.createChooser(i, share ? "Share file" : "Open with")
                .putExtra(
                    Intent.EXTRA_EXCLUDE_COMPONENTS,
                    new ComponentName[] {new ComponentName(this, AttachmentPlayer.class)}));
      } catch (ActivityNotFoundException e) {
        // Some handlers reject the specific MIME; fall back to a generic type.
        Intent fallback = new Intent(i);
        if (share) fallback.setType("*/*");
        else fallback.setDataAndType(u, "*/*");
        fallback.setClipData(ClipData.newRawUri("File", u));
        fallback.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(
            Intent.createChooser(fallback, share ? "Share file" : "Open with")
                .putExtra(
                    Intent.EXTRA_EXCLUDE_COMPONENTS,
                    new ComponentName[] {new ComponentName(this, AttachmentPlayer.class)}));
      }
    } catch (ActivityNotFoundException e) {
      if (!share) UniversalInspector.show(this, f);
      else toast("No app found to share this file");
    } catch (Exception e) {
      toast(error(e));
    }
  }

  void open(File f) {
    open(f, null);
  }

  void open(File f, ImageView source) {
    launchFile(f, source, true);
  }

  private void launchFile(File f, ImageView source, boolean userOpened) {
    try {
      if (f == null) {
        toast("File unavailable");
        return;
      }
      if (!Viewers.route(this, f)) openBuiltIn(f, source);
      if (userOpened && !(this instanceof AttachmentPlayer) && valid(f) && f.isFile() && f.canRead()) {
        history.opened(f);
        if (page == 0) refreshRecent();
      }
    } catch (RuntimeException e) {
      toast("Couldn’t open this file. Check access or try another app.");
    }
  }

  void openBuiltIn(File f, ImageView source) {
    if (viewers.open(f, source)) return;
    if (Documents.preview(f)) {
      Documents.text(this, f);
      return;
    }
    if (DocumentActivity.textFile(f) && f.length() <= DocumentActivity.LIMIT) {
      edit(f, false);
      return;
    }
    // Universal magic-byte & container detection for unknown, misnamed, or extensionless files
    try {
      FileTypeDetector.Result det = FileTypeDetector.detect(f);
      if (!det.extension.isEmpty() && viewers.canOpenExtension(det.extension, f)) {
        if (!det.extensionMatches || Disk.ext(f).isEmpty()) {
          toast("Opening as " + det.label);
        }
        if (viewers.openAs(f, det.extension, source)) return;
      }
    } catch (Exception ignored) {
    }
    UniversalInspector.show(this, f);
  }

  void edit(File f, boolean fresh) {
    try {
      Disk.safe(f);
      Disk.check(
          valid(f) && f.equals(Disk.child(f.getParentFile(), f.getName())), "Invalid location");
      Disk.check(
          fresh ? !f.exists() : f.isFile() && f.length() <= DocumentActivity.LIMIT,
          "Choose another file name");
      startActivity(
          DocumentActivity.screen(this).putExtra("path", f.getPath()).putExtra("new", fresh));
    } catch (Exception e) {
      toast(error(e));
    }
  }
}
