package in.sawaransh.lilacfiles;

import android.graphics.*;
import android.os.*;
import android.view.*;
import java.io.*;
import java.util.concurrent.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;

@RunWith(RobolectricTestRunner.class)
@Config(shadows = RunTest.Storage.class, sdk = 37, qualifiers = "w412dp-h892dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class RunTest {
  org.robolectric.android.controller.ActivityController<? extends Main> controller;

  @Implements(Environment.class)
  public static class Storage extends org.robolectric.shadows.ShadowEnvironment {
    static boolean allowed;

    @Implementation
    public static boolean isExternalStorageManager() {
      return allowed;
    }
  }

  Main start() {
    Storage.allowed = true;
    controller = Robolectric.buildActivity(Main.class).setup();
    Main m = controller.get();
    m.root.mkdirs();
    // Keep tests offline, including those that advance time through the launch check.
    m.prefs.edit().putLong("lastCheck", System.currentTimeMillis()).apply();
    return m;
  }

  private Main launchTour() {
    Storage.allowed = false;
    android.content.Intent intent = new android.content.Intent(android.content.Intent.ACTION_MAIN)
        .addCategory(android.content.Intent.CATEGORY_LAUNCHER);
    controller = Robolectric.buildActivity(Main.class, intent).setup();
    return controller.get();
  }

  @Test
  public void tourExistingInstallReplaysFromSettings() throws Exception {
    Main m = start();
    m.saveTabs();
    controller.pause().stop().destroy();
    m = launchTour();
    Assert.assertNull(m.tour);
    m.settings();
    click(m, "Quick tour");
    Assert.assertNotNull(m.tour);
    click(m, "Skip");
    waitFor(m, "Quick tour");
  }

  @Test
  public void tourSkipReplayAndRestore() throws Exception {
    Main m = launchTour();
    Assert.assertNotNull(m.tour);
    click(m, "Skip");
    idle();
    Assert.assertNull(m.dialog);
    controller.pause().stop().destroy();
    m = launchTour();
    Assert.assertNull(m.dialog);
    m.settings();
    click(m, "Quick tour");
    click(m, "Next");
    click(m, "Next");
    controller.recreate();
    m = controller.get();
    click(m, "Open Android settings");
    Assert.assertEquals(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
        Shadows.shadowOf(m).getNextStartedActivity().getAction());
    controller.pause().resume();
    click(m, "Not now");
    waitFor(m, "Quick tour");
  }

  @Test
  @Config(qualifiers = "w800dp-h412dp-land-420dpi", sdk = 37)
  public void tourConnectStorage() throws Exception {
    Main m = launchTour();
    click(m, "Next");
    click(m, "Next");
    click(m, "Open Android settings");
    controller.pause();
    Storage.allowed = true;
    controller.resume();
    idle();
    Assert.assertTrue(m.all);
    Assert.assertNull(m.dialog);
    Assert.assertNull(m.tour);
    Assert.assertTrue(m.prefs.getBoolean("quickTourSeen", false));
  }

  @After
  public void release() {
    if (controller != null) {
      controller.pause().stop().destroy();
      idle();
    }
  }

  View action(View v, String title) {
    if (v.isClickable() && title.equals(v.getContentDescription())) return v;
    if (v instanceof android.widget.TextView
        && ((android.widget.TextView) v).getText().toString().equals(title)
        && v.getParent() instanceof View
        && ((View) v.getParent()).isClickable()) return (View) v.getParent();
    if (v instanceof ViewGroup) {
      ViewGroup group = (ViewGroup) v;
      for (int i = 0; i < group.getChildCount(); i++) {
        View x = action(group.getChildAt(i), title);
        if (x != null) return x;
      }
    }
    return null;
  }

  void waitJob(Main m) throws Exception {
    Main.writes.submit(() -> {}).get(5, TimeUnit.SECONDS);
    Shadows.shadowOf(Looper.getMainLooper()).idleFor(500, TimeUnit.MILLISECONDS);
  }

  static final String[] panels = {"home", "browse", "split"};

  void snap(Main m, String name) throws Exception {
    if (m.page == 3) waitJob(m);
    m.homeIndex.worker.submit(() -> {}).get(5, TimeUnit.SECONDS);
    m.scan.submit(() -> {}).get(5, TimeUnit.SECONDS);
    Shadows.shadowOf(Looper.getMainLooper()).idleFor(500, TimeUnit.MILLISECONDS);
    View v =
        java.util.List.of("settings", "backup", "navigation").contains(name)
            ? m.settingsUi.sc
            : m.frame;
    int w = name.equals("wide") ? 2260 : 1080, h = name.equals("wide") ? 1080 : 2260;
    v.measure(
        View.MeasureSpec.makeMeasureSpec(w, 1073741824),
        View.MeasureSpec.makeMeasureSpec(h, 1073741824));
    v.layout(0, 0, w, h);
    if (m.listView != null) m.listView.setAlpha(1);
    Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
    v.draw(new Canvas(b));
    try (OutputStream out = new FileOutputStream(name + ".png")) {
      b.compress(Bitmap.CompressFormat.PNG, 100, out);
    }
    if ((name.equals("browse") || name.equals("split"))
        && new File("home.png").exists()
        && new File("browse.png").exists()
        && new File("split.png").exists()) compose();
  }

  @Test
  @Config(qualifiers = "w892dp-h412dp-land-420dpi", sdk = 37)
  public void landscape() throws Exception {
    Main m = start();
    m.prefs.edit().putBoolean("dyn", false).putInt("mode", 2).apply();
    m.colors();
    File left = new File(m.root, "Documents"), right = new File(m.root, "Music");
    left.mkdirs();
    right.mkdirs();
    for (String name : new String[] {"Lectures", "Receipts", "Work"}) new File(left, name).mkdirs();
    for (String name : new String[] {"Albums", "Concerts", "Playlists"})
      new File(right, name).mkdirs();
    m.navx.other = right;
    m.openDir(left);
    snap(m, "wide");
    Assert.assertTrue(m.navx.dual());
    Assert.assertEquals(3, m.navx.second.getCount());
    m.navx.dualToggle();
    Assert.assertFalse(m.navx.dual());
  }

  @Test
  public void test() throws Exception {
    Main m = start();
    System.out.println("ANDROID " + Build.VERSION.SDK_INT + " " + m.root);
    snap(m, "system");
    m.prefs.edit().putBoolean("dyn", false).putInt("mode", 1).apply();
    m.colors();
    for (String n : new String[] {"Music", "Documents", "Pictures", "Download"})
      new File(m.root, n).mkdirs();
    int index = 0;
    for (String n :
        new String[] {
          "Matchday.pdf",
          "Design notes.txt",
          "Project.zip",
          "Voice memo.m4a",
          "Travel guide.pdf",
          "Highlights.mp4"
        }) {
      File sample = new File(m.root, n);
      try (RandomAccessFile data = new RandomAccessFile(sample, "rw")) {
        data.setLength(new int[] {652188, 3850, 5043110, 923311, 2100000, 19808143}[index]);
      }
      sample.setLastModified(System.currentTimeMillis() - 86400000L * index++);
    }
    m.render();
    snap(m, "home");
    m.prefs.edit().putInt("mode", 2).apply();
    m.colors();
    m.render();
    snap(m, "night");
    m.openDir(m.root);
    m.prefs.edit().putInt("mode", 2).apply();
    m.colors();
    m.render();
    snap(m, "browse");
    Assert.assertEquals(10, m.listView.getCount());
    m.go(2);
    snap(m, "star");
    m.go(3);
    snap(m, "bin");
    m.settings();
    Assert.assertTrue(m.dialog.isShowing());
    m.close();
    m.go(1);
    m.grid = true;
    m.render();
    snap(m, "grid");
    m.category = 3;
    m.go(4);
    snap(m, "category");
    Assert.assertTrue(m.categoryFolders());
    m.toggleCategoryFolders();
    snap(m, "categoryFlat");
    Assert.assertEquals(3, m.listView.getCount());
    m.search();
    m.query = "match";
    m.render();
    snap(m, "search");
    Assert.assertEquals(1, m.listView.getCount());
    File pdf = new File(m.root, "Matchday.pdf");
    java.util.List<File> items = java.util.Collections.singletonList(pdf);
    m.star(items);
    m.go(2);
    snap(m, "favorite");
    Assert.assertEquals(1, m.listView.getCount());
    m.remove(items, false);
    Assert.assertTrue(action(m.dialog.getWindow().getDecorView(), "Move to bin").performClick());
    waitJob(m);
    Assert.assertFalse(pdf.exists());
    m.go(3);
    snap(m, "deleted");
    Assert.assertEquals(1, m.listView.getCount());
    m.restore(java.util.Collections.singletonList((File) m.listView.getItemAtPosition(0)));
    waitJob(m);
    Assert.assertTrue(pdf.exists());
    m.openDir(m.root);

    m.openDir(new File(m.root, "Pictures"));
    m.transferTo(items, false, m.dir);
    waitJob(m);
    Assert.assertTrue(new File(m.dir, "Matchday.pdf").exists());
    m.openDir(m.root);
    m.grid = false;
    m.tabsSheet();
    action(m.dialog.getWindow().getDecorView(), "New tab").performClick();
    Assert.assertEquals(2, m.tabs.size());
    m.openDir(new File(m.root, "Pictures"));
    snap(m, "tabs");
    File note = new File(m.dir, "memo.txt");
    m.edit(note, true);
    android.content.Intent editor = Shadows.shadowOf(m).getNextStartedActivity();
    Assert.assertEquals(DocumentActivity.class.getName(), editor.getComponent().getClassName());
    org.robolectric.android.controller.ActivityController<DocumentActivity> screen =
        Robolectric.buildActivity(DocumentActivity.class, editor).setup();
    DocumentActivity a = screen.get();
    try {
      awaitEditor(a);
      a.edit.setText("First note");
      a.fullscreen(true);
      Assert.assertEquals(View.GONE, a.header.getVisibility());
      Assert.assertEquals(View.GONE, a.tools.getVisibility());
      a.back();
      Assert.assertEquals(View.VISIBLE, a.header.getVisibility());
      Assert.assertTrue(a.dirty);
      Assert.assertEquals("First note", a.edit.getText().toString());
      action(a.root, "Save").performClick();
      awaitEditor(a);
      Assert.assertFalse(a.dirty);
      Assert.assertEquals("First note", java.nio.file.Files.readString(note.toPath()));
    } finally {
      screen.pause().stop().destroy();
    }
    Assert.assertTrue(note.isFile());
    android.net.Uri u = Reader.grant(m, note);
    Assert.assertEquals("text/plain", m.getContentResolver().getType(u));
    try (InputStream stream = m.getContentResolver().openInputStream(u)) {
      Assert.assertNotNull(stream);
    }
    m.go(1);
    m.toggle(note);
    snap(m, "select");
    Assert.assertTrue(m.selected.contains(note));
    m.back();
    Assert.assertTrue(m.selected.isEmpty());
    m.prefs.edit().putInt("mode", 1).apply();
    m.colors();
    m.openDir(m.root);
    m.grid = true;
    m.render();
    snap(m, "lightgrid");
  }

  void idle() {
    Shadows.shadowOf(Looper.getMainLooper()).idleFor(350, TimeUnit.MILLISECONDS);
  }

  void waitFor(Main m, String label) throws Exception {
    for (int i = 0; i < 100; i++) {
      idle();
      if (m.dialog != null && action(m.dialog.getWindow().getDecorView(), label) != null) return;
      Thread.sleep(30);
    }
    Assert.fail("Not found " + label);
  }

  void click(Main m, String label) throws Exception {
    waitFor(m, label);
    Assert.assertTrue(action(m.dialog.getWindow().getDecorView(), label).performClick());
  }

  void swipePage(Main m, boolean right) {
    idle();
    long t = SystemClock.uptimeMillis();
    for (int action : new int[] {0, 2, 1}) {
      int delta = action == 0 ? 0 : action == 2 ? 90 : 180;
      MotionEvent e =
          MotionEvent.obtain(
              t, t + delta, action, m.dp(right ? 70 + delta : 300 - delta), m.dp(240), 0);
      m.dispatchTouchEvent(e);
      e.recycle();
    }
    idle();
  }

  @Test
  public void swipeDestinationsAndFloatingSelection() throws Exception {
    Main m = start();
    snap(m, "swipeHome");
    for (int target : new int[] {1, 6, 2, 3}) {
      swipePage(m, false);
      Assert.assertEquals(target, m.page);
      Assert.assertNull(m.dialog);
    }
    for (int target : new int[] {2, 6, 1, 0}) {
      swipePage(m, true);
      Assert.assertEquals(target, m.page);
      Assert.assertNull(m.dialog);
    }
    Assert.assertEquals(1, m.tabs.size());
    File file = new File(m.root, "Petal.png");
    file.createNewFile();
    m.category = 0;
    m.go(4);
    snap(m, "galleryNormal");
    Dock original = dock(m);
    int y = original.getTop();
    m.toggle(file);
    idle();
    Assert.assertSame(original, dock(m));
    Assert.assertTrue(original.picking);
    Assert.assertEquals("Copy", original.getChildAt(0).getContentDescription());
    Assert.assertEquals("Move to bin", original.getChildAt(3).getContentDescription());
    Assert.assertEquals(1, original.actionMix, .001f);
    Assert.assertEquals(y, original.getTop());
    snap(m, "gallerySelection");
    m.back();
    idle();
    Assert.assertSame(original, dock(m));
    Assert.assertFalse(original.picking);
    Assert.assertEquals(0, original.actionMix, .001f);
    m.go(3);
    Dock bin = dock(m);
    m.toggle(file);
    Assert.assertSame(bin, dock(m));
    Assert.assertEquals("Restore", bin.getChildAt(3).getContentDescription());
    bin.choose(0);
    Assert.assertTrue(m.selected.isEmpty());
  }

  @Test
  public void apkPermissionAndInstaller() throws Exception {
    Main m = start();
    File apk = new File(m.root, "Demo.APK");
    java.nio.file.Files.writeString(apk.toPath(), "intent test");
    Shadows.shadowOf(m.getPackageManager()).setCanRequestPackageInstalls(false);
    m.open(apk);
    android.content.Intent request = Shadows.shadowOf(m).getNextStartedActivity();
    Assert.assertEquals(android.content.Intent.ACTION_VIEW, request.getAction());
    Assert.assertEquals(Reader.APK_MIME, request.getType());
    Assert.assertEquals("content", request.getData().getScheme());
    Assert.assertEquals(
        android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION, request.getFlags() & 3);
    Shadows.shadowOf(m.getPackageManager()).setCanRequestPackageInstalls(true);
    m.open(apk);
    Assert.assertEquals(Reader.APK_MIME, Shadows.shadowOf(m).getNextStartedActivity().getType());
  }

  @Test
  public void navigationAndTransfers() throws Exception {
    Main m = start();
    m.prefs.edit().putBoolean("dyn", false).putInt("mode", 1).apply();
    m.colors();
    File docs = new File(m.root, "Documents"), downloads = new File(m.root, "Download");
    docs.mkdirs();
    downloads.mkdirs();
    File a = new File(docs, "Budget.csv"), b = new File(docs, "Meeting notes.txt");
    java.nio.file.Files.writeString(a.toPath(), "abc");
    java.nio.file.Files.writeString(b.toPath(), "second");
    new File(docs, "Receipts").mkdirs();
    new File(downloads, "Images").mkdirs();
    new File(downloads, "Archive.zip").createNewFile();
    new File(downloads, "Matchday.pdf").createNewFile();
    m.openDir(docs);
    snap(m, "single");
    m.navx.newTab(m.root);
    Assert.assertEquals(2, m.tabs.size());
    m.navx.switchTab(0);
    Assert.assertEquals(docs, m.dir);
    swipePage(m, false);
    Assert.assertEquals(6, m.page);
    Assert.assertEquals(2, m.tabs.size());
    swipePage(m, true);
    Assert.assertEquals(1, m.page);
    Assert.assertEquals(docs, m.dir);
    swipePage(m, true);
    Assert.assertEquals(0, m.page);
    Assert.assertNull(m.dialog);
    swipePage(m, true);
    click(m, "Starred");
    Assert.assertEquals(2, m.page);
    m.navx.closeTab(1);
    Assert.assertEquals(1, m.tabs.size());
    m.openDir(docs);
    m.navx.other = downloads;
    m.navx.dualToggle();
    snap(m, "split");
    Assert.assertEquals(3, m.listView.getCount());
    Assert.assertEquals(3, m.navx.second.getCount());
    m.navx.activateOther();
    Assert.assertEquals(downloads, m.dir);
    Assert.assertEquals(docs, m.navx.other);
    m.navx.chooseTransfer(java.util.List.of(a), downloads);
    click(m, "Copy here");
    waitJob(m);
    Assert.assertEquals(
        "abc", java.nio.file.Files.readString(new File(downloads, "Budget.csv").toPath()));
    m.navx.chooseTransfer(java.util.List.of(a), downloads);
    click(m, "Copy here");
    waitJob(m);
    Assert.assertTrue(new File(downloads, "Budget (1).csv").exists());
    m.navx.chooseTransfer(java.util.List.of(b), downloads);
    click(m, "Move here");
    waitJob(m);
    Assert.assertFalse(b.exists());
    Assert.assertTrue(new File(downloads, b.getName()).isFile());
    m.navx.dualToggle();
    m.navx.history(true);
    Assert.assertEquals(docs, m.dir);
    m.openDir(m.root);
    m.search();
    m.tools.types = 1 << 3;
    m.tools.minBytes = 4;
    m.render();
    snap(m, "filtered");
    Assert.assertEquals(1, m.listView.getCount());
    m.tools.recursive = false;
    m.render();
    snap(m, "local");
    Assert.assertTrue(m.listView == null || m.listView.getCount() == 0);
    m.go(1);
    m.tools.duplicates();
    waitFor(m, "Select extras");
    m.close();
    m.tools.rename(java.util.List.of(a, new File(downloads, "Budget.csv")), "Table");
    click(m, "Rename");
    waitJob(m);
    Assert.assertTrue(new File(docs, "Table 001.csv").isFile());
    Assert.assertTrue(new File(downloads, "Table 002.csv").isFile());
    m.options();
    click(m, "Undo rename");
    click(m, "Undo");
    waitJob(m);
    Assert.assertTrue(a.exists());
    Assert.assertFalse(new File(docs, "Table 001.csv").exists());
    m.openDir(docs);
    snap(m, "range");
    File first = (File) m.listView.getItemAtPosition(0),
        last = (File) m.listView.getItemAtPosition(m.listView.getCount() - 1);
    m.toggle(first);
    snap(m, "range_start");
    Assert.assertTrue(m.tools.range(last));
    Assert.assertTrue(m.selected.size() >= 2);
    m.back();
    m.settings();
    click(m, "Behaviour");
    click(m, "Show file extensions");
    Assert.assertFalse(m.navx.pref("extension", true));
    m.close();
  }

  Dock dock(Main m) {
    return (Dock) ((ViewGroup) m.footer.getChildAt(m.footer.getChildCount() - 1)).getChildAt(0);
  }

  @Test
  public void homeSurvivesNavigationAndRefreshesInPlace() throws Exception {
    Main m = start();
    for (int i = 0; i < 12; i++) {
      File file = new File(m.root, "item" + i + ".txt");
      file.createNewFile();
      file.setLastModified(1700000000000L + i * 1000);
      m.history.opened(file);
    }
    m.homeIndex.invalidate();
    m.render();
    snap(m, "homeWarm");
    Assert.assertEquals("12 files", m.homeCounts[3].getText().toString());
    Assert.assertEquals(6, m.homeRecent.getChildCount());
    Assert.assertEquals("item11.txt", ((FileCell) m.homeRecent.getChildAt(0)).file.getName());
    m.homeScroll.scrollTo(0, 90);
    int scroll = m.homeScroll.getScrollY();
    Assert.assertTrue(scroll > 0);
    View body = m.body, gauge = m.gauge, row = m.homeRecent.getChildAt(0);
    HomeIndex.Result index = m.displayedHome;
    m.go(1);
    m.go(2);
    m.go(0);
    Assert.assertSame(body, m.body);
    Assert.assertSame(gauge, m.gauge);
    Assert.assertSame(row, m.homeRecent.getChildAt(0));
    snap(m, "homeReturn");
    Assert.assertSame(index, m.displayedHome);
    Assert.assertEquals(scroll, m.homeScroll.getScrollY());
    m.job(
        () -> {
          File f = new File(m.root, "latest.txt");
          f.createNewFile();
          return "Added";
        },
        null);
    waitJob(m);
    snap(m, "homeWrite");
    Assert.assertSame(body, m.body);
    Assert.assertEquals("13 files", m.homeCounts[3].getText().toString());
    Assert.assertEquals("item11.txt", ((FileCell) m.homeRecent.getChildAt(0)).file.getName());
  }

  @Test
  public void homeScopeAndInFlightNavigation() throws Exception {
    Main m = start();
    File bin = new File(m.root, Disk.BIN);
    bin.mkdir();
    new File(bin, "discarded.jpg").createNewFile();
    new File(m.root, ".private.jpg").createNewFile();
    new File(m.root, "visible.jpg").createNewFile();
    m.history.opened(new File(m.root, "visible.jpg"));
    m.homeIndex.invalidate();
    m.render();
    m.go(1);
    snap(m, "homeOffstage");
    Assert.assertEquals(1, m.homeIndex.result.counts[0]);
    m.go(0);
    Assert.assertEquals("1 file", m.homeCounts[0].getText().toString());
    m.hidden = true;
    m.render();
    snap(m, "homeHidden");
    Assert.assertEquals(2, m.homeIndex.result.counts[0]);
    m.hidden = false;
    m.render();
    Assert.assertEquals(0, m.homeRecent.getChildCount());
    snap(m, "homeVisible");
    Assert.assertEquals("visible.jpg", ((FileCell) m.homeRecent.getChildAt(0)).file.getName());
  }

  void dragEvent(Dock bar, int action, float x) {
    MotionEvent e = MotionEvent.obtain(0, 16, action, x, bar.getHeight() / 2f, 0);
    bar.dispatchTouchEvent(e);
    e.recycle();
  }

  @Test
  public void dockDragAndCopy() throws Exception {
    Main m = start();
    File f = new File(m.root, "leaf.txt");
    Assert.assertTrue(f.createNewFile());
    snap(m, "dockStart");
    Dock bar = dock(m);
    Assert.assertTrue(bar.captions);
    Assert.assertTrue(bar.getWidth() < m.frame.getWidth());
    dragEvent(bar, MotionEvent.ACTION_DOWN, bar.anchor(0));
    dragEvent(bar, MotionEvent.ACTION_MOVE, bar.anchor(0) + .65f * (bar.anchor(1) - bar.anchor(0)));
    Assert.assertEquals(.65f, bar.slide, .02f);
    Assert.assertEquals(0, m.page);
    dragEvent(
        bar, MotionEvent.ACTION_CANCEL, bar.anchor(0) + .65f * (bar.anchor(1) - bar.anchor(0)));
    idle();
    Assert.assertEquals(0, m.page);
    Assert.assertEquals(0, bar.slide, .01f);
    dragEvent(bar, MotionEvent.ACTION_DOWN, bar.anchor(0));
    dragEvent(bar, MotionEvent.ACTION_MOVE, bar.anchor(1));
    dragEvent(bar, MotionEvent.ACTION_UP, bar.anchor(1));
    snap(m, "dockBrowse");
    Assert.assertEquals(1, m.page);
    bar = dock(m);
    String[] names = {"Home", "Copy", "Search", "New", "Select all", "More", "Bin"};
    for (int i = 0; i < names.length; i++)
      Assert.assertEquals(names[i], bar.getChildAt(i).getContentDescription());
    int epoch = m.epoch;
    bar.choose(1);
    Assert.assertTrue(m.selecting);
    Assert.assertFalse(action(m.footer, "Copy").isEnabled());
    m.back();
    Assert.assertFalse(m.selecting);
    dock(m).choose(1);
    m.toggle(f);
    Assert.assertTrue(action(m.footer, "Copy").isEnabled());
    action(m.footer, "Copy").performClick();
    Assert.assertTrue(m.selected.contains(f));
    Assert.assertSame(bar, dock(m));
    Assert.assertNotNull(action(m.dialog.getWindow().getDecorView(), "Copy here"));
    m.close();
    m.clearSelection();
    Assert.assertEquals(epoch, m.epoch);
    dock(m).choose(5);
    Assert.assertNull(action(m.dialog.getWindow().getDecorView(), "Tasks & clipboard"));
    m.close();
    dock(m).choose(6);
    Assert.assertEquals(3, m.page);
    Assert.assertTrue(f.exists());
  }

  @Test
  public void createAndBrowseZip() throws Exception {
    Main m = start();
    File file = new File(m.root, "Note.txt");
    java.nio.file.Files.writeString(file.toPath(), "local note");
    m.compress(java.util.List.of(file));
    click(m, "Create archive");
    waitJob(m);
    waitFor(m, "Note.txt");
    File zip = new File(m.root, "Note.txt.zip");
    Assert.assertTrue(zip.isFile());
    click(m, "Extract all");
    waitJob(m);
    Assert.assertNotEquals(m.root, m.dir);
    Assert.assertEquals(
        "local note", java.nio.file.Files.readString(new File(m.dir, "Note.txt").toPath()));
  }

  @Test
  public void backupAndRestoreThroughDocumentStreams() throws Exception {
    Main m = start();
    m.settings();
    click(m, "Data & Backup");
    snap(m, "backup");
    m.close();
    File source = new File(m.root, "Backup");
    m.drive.folder = source;
    File nested = new File(source, "Nested");
    Assert.assertTrue(nested.mkdirs());
    java.nio.file.Files.writeString(new File(nested, "hidden.txt").toPath(), "workspace data");
    File bin = new File(source, Disk.BIN);
    bin.mkdirs();
    new File(bin, "skip.txt").createNewFile();
    android.net.Uri uri = android.net.Uri.parse("content://test.provider/backup.zip");
    android.content.Intent result = new android.content.Intent().setData(uri);
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    Shadows.shadowOf(m.getContentResolver()).registerOutputStream(uri, bytes);
    m.onActivityResult(DriveBackup.BACKUP, Main.RESULT_OK, result);
    waitJob(m);
    Assert.assertTrue(bytes.size() > 0);
    Shadows.shadowOf(m.getContentResolver())
        .registerInputStream(uri, new ByteArrayInputStream(bytes.toByteArray()));
    m.drive.folder = m.root;
    m.onActivityResult(DriveBackup.RESTORE, Main.RESULT_OK, result);
    waitJob(m);
    Assert.assertEquals("Restored files", m.dir.getName());
    Assert.assertEquals(
        "workspace data",
        java.nio.file.Files.readString(new File(m.dir, "Nested/hidden.txt").toPath()));
    Assert.assertFalse(new File(m.dir, Disk.BIN).exists());
    Assert.assertTrue(new File(nested, "hidden.txt").exists());
  }

  @Test
  public void updatePolicyAndBarSizes() throws Exception {
    Main m = start();
    Assert.assertFalse(m.updates.checking);
    Assert.assertTrue(Updates.newer("v1.10.0", "1.9.9"));
    Assert.assertFalse(Updates.newer("v1.7.0", "1.7.0"));
    Assert.assertFalse(Updates.newer("v1.8.0-beta", "1.7.0"));
    m.prefs.edit().putString("mainLayout", "0,1").putString("browseLayout", "13")
        .putBoolean("showBrowseTools", true).apply();
    m.render();
    snap(m, "shortNav");
    Assert.assertEquals(2, dock(m).getChildCount());
    dock(m).choose(1);
    snap(m, "shortTools");
    Assert.assertEquals(1, dock(m).getChildCount());
    m.go(2);
    File one = new File(m.root, "A.txt");
    one.createNewFile();
    m.toggle(one);
    Assert.assertEquals(Dock.selectionOrder(m).length, dock(m).getChildCount());
    m.clearSelection();
    Assert.assertEquals(2, dock(m).getChildCount());
  }

  @Test
  public void settingsNavigationStaysInSheet() throws Exception {
    Main m = start();
    m.settings();
    android.app.Dialog sheet = m.dialog;
    int epoch = m.epoch;
    snap(m, "settings");
    click(m, "Navigation bars");
    click(m, "Label the current page");
    Assert.assertFalse(dock(m).captions);
    click(m, "Browse tools");
    click(m, "Use tools instead of tabs in Browse");
    snap(m, "navigation");
    click(m, "More");
    Assert.assertEquals(Dock.browse.length - 1, Dock.order(m, true).length);
    Assert.assertFalse(Dock.contains(Dock.order(m, true), 14));
    click(m, "History");
    Assert.assertEquals(9, Dock.order(m, true)[Dock.browse.length - 1]);
    click(m, "Reset to default");
    Assert.assertArrayEquals(Dock.browse, Dock.order(m, true));
    m.settingsUi.back();
    m.settingsUi.back();
    click(m, "Behaviour");
    click(m, "Show file extensions");
    Assert.assertSame(sheet, m.dialog);
    Assert.assertEquals(epoch, m.epoch);
    m.settingsUi.back();
    Assert.assertEquals(0, m.settingsUi.screen);
    m.close();
    idle();
    Assert.assertEquals(epoch + 1, m.epoch);
  }

  @Test
  public void fiveDestinationsAndAppearance() throws Exception {
    Main m = start();
    Assert.assertEquals(0, m.page);
    Assert.assertArrayEquals(new int[] {0, 1, 2, 3, 4}, dock(m).ids);
    Assert.assertEquals(5, dock(m).getChildCount());
    m.settings();
    android.app.Dialog sheet = m.dialog;
    int epoch = m.epoch;
    View home = m.body;
    click(m, "Look & Feel");
    click(m, "Dark");
    Assert.assertTrue(m.dark);
    Assert.assertSame(sheet, m.dialog);
    click(m, "Phone colours · Off");
    Assert.assertTrue(m.prefs.getBoolean("dyn", false));
    click(m, "Phone colours · On");
    Assert.assertFalse(m.prefs.getBoolean("dyn", true));
    Assert.assertSame(sheet, m.dialog);
    Assert.assertSame(home, m.body);
    Assert.assertEquals(epoch, m.epoch);
    snap(m, "appearance14");
    m.close();
    new File(m.root, "one.txt").createNewFile();
    dock(m).choose(1);
    snap(m, "browse_tools14");
    Assert.assertArrayEquals(new int[] {0, 13, 10, 6, 7, 14, 4}, dock(m).ids);
    Assert.assertEquals(1, m.page);
    m.options();
    Assert.assertNull(action(m.dialog.getWindow().getDecorView(), "Select all"));
    m.close();
    Dock unchanged = dock(m);
    int topBefore = m.listView.getTop();
    dock(m).choose(4);
    Assert.assertEquals(1, m.selected.size());
    snap(m, "selectedDock");
    Assert.assertSame(unchanged, dock(m));
    Assert.assertEquals(topBefore, m.listView.getTop());
    Assert.assertEquals(7, unchanged.getChildCount());
    Assert.assertEquals(0, m.footer.getTranslationY(), 0);
    Assert.assertEquals("Move to bin", unchanged.getChildAt(6).getContentDescription());
    unchanged.choose(6);
    Assert.assertNotNull(action(m.dialog.getWindow().getDecorView(), "Move to bin"));
    m.close();
    Assert.assertTrue(new File(m.root, "one.txt").exists());
    m.back();
    dock(m).choose(0);
    dock(m).choose(2);
    Assert.assertEquals(6, m.page);
    Assert.assertFalse(m.secure.unlocked);
    m.back();
    Assert.assertEquals(0, m.page);
  }

  @Test
  public void listDetailsOptInAndRestore() throws Exception {
    Main m = start();
    File file = new File(m.root, "Example.txt");
    java.nio.file.Files.writeString(file.toPath(),"Example");
    m.grid = false;
    m.openDir(m.root);
    snap(m,"listDefault");
    Assert.assertNull(action(m.header,"More options"));
    FileCell row = (FileCell) m.listView.getChildAt(0);
    String standard = row.detail.getText().toString();
    Assert.assertEquals(row.details,standard);
    FileCell tile = new FileCell(m,true,false).bind(file);
    String original = tile.detail.getText().toString();
    action(m.header,"List details").performClick();
    click(m,"Custom details");
    click(m,"Modified");
    click(m,"Type");
    idle();
    captureWindow(m.dialog.getWindow().getDecorView(),"listFields");
    Assert.assertEquals(m.size(7) + "  ·  TXT",row.detail.getText().toString());
    tile.updateMetadata();
    Assert.assertEquals(row.detail.getText().toString(),tile.detail.getText().toString());
    m.close();
    ListDetails previous = m.listDetails;
    m.listDetails = new ListDetails(m);
    FileCell restored = new FileCell(m,false,false).bind(file);
    Assert.assertEquals(row.detail.getText().toString(),restored.detail.getText().toString());
    m.listDetails.close();
    m.listDetails = previous;
    action(m.header,"List details").performClick();
    click(m,"Custom details");
    m.close();
    tile.updateMetadata();
    Assert.assertEquals(original,tile.detail.getText().toString());
    Assert.assertEquals(standard,row.detail.getText().toString());
    Assert.assertEquals(1,row.detail.getMaxLines());
  }

  @Test
  @Config(qualifiers = "w320dp-h640dp-420dpi", sdk = 37)
  public void listDetailsEmbeddedFieldsAndRecycling() throws Exception {
    Main m = start();
    File image = new File(m.root,"Sample.png");
    try (FileOutputStream out = new FileOutputStream(image)) {
      Bitmap.createBitmap(40,30,Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG,100,out);
    }
    File other = new File(m.root,"Test.bin");
    other.createNewFile();
    m.grid = false;
    m.openDir(m.root);
    snap(m,"listDetailsNarrow");
    action(m.header,"List details").performClick();
    click(m,"Custom details");
    click(m,"Dimensions");
    click(m,"Close");
    FileCell cell = (FileCell)m.listView.getChildAt(0);
    for (int i = 0; i < 80 && !cell.detail.getText().toString().contains("40 × 30"); i++) {
      idle();
      Thread.sleep(10);
    }
    Assert.assertTrue(cell.detail.getText().toString().contains("40 × 30"));
    cell.bind(other);
    Assert.assertFalse(cell.detail.getText().toString().contains("40 × 30"));
  }

  private android.widget.ScrollView scrollParent(View child) {
    for (ViewParent p = child.getParent(); p != null; p = p.getParent())
      if (p instanceof android.widget.ScrollView) return (android.widget.ScrollView)p;
    throw new AssertionError("Missing scroll container");
  }

  private void awaitSize(Main m, long bytes) throws Exception {
    for (int i = 0; i < 80 && !m.size(bytes).contentEquals(m.selectionBytes.getText()); i++) {
      idle();
      Thread.sleep(12);
    }
    idle();
    Assert.assertEquals(View.VISIBLE,m.selectionBytes.getVisibility());
    Assert.assertEquals(m.size(bytes),m.selectionBytes.getText().toString());
    Assert.assertEquals(1f,m.selectionBytes.getAlpha(),.01f);
  }

  @Test
  public void gridDetailsAndFolderTotals() throws Exception {
    Main m = start();
    File folder = new File(m.root,"Trips");
    File nested = new File(folder,"Movies");
    Assert.assertTrue(nested.mkdirs());
    java.nio.file.Files.write(new File(nested,"a.mp4").toPath(),new byte[2000]);
    java.nio.file.Files.write(new File(folder,"b.txt").toPath(),new byte[3500]);
    java.nio.file.Files.write(new File(m.root,"Example.txt").toPath(),new byte[1000]);
    m.prefs.edit().putBoolean("grid",true).apply();
    m.openDir(m.root);
    snap(m,"gridBefore");
    Assert.assertNull(action(m.header,"Dual panel"));
    View dual = action(m.sortRow,"Dual panel");
    ViewGroup bar = (ViewGroup)dual.getParent();
    Assert.assertEquals(bar.indexOfChild(m.layoutToggle)+1,bar.indexOfChild(dual));
    Assert.assertEquals(bar.indexOfChild(dual)+1,bar.indexOfChild(action(bar,"Refresh")));
    action(m.header,"Grid details").performClick();
    click(m,"Custom details");
    idle();
    captureWindow(m.dialog.getWindow().getDecorView(),"gridDetailsPreview");
    View control = action(m.dialog.getWindow().getDecorView(),"Custom details");
    android.widget.ScrollView settings = scrollParent(control);
    Assert.assertFalse(settings.isVerticalScrollBarEnabled());
    settings.fullScroll(View.FOCUS_DOWN);
    idle();
    Assert.assertTrue(settings.getScrollY() > 0);
    click(m,"Close");
    FileCell row = (FileCell)m.listView.getChildAt(0);
    Assert.assertTrue(row.tile);
    for (int i=0; i<80 && !row.detail.getText().toString().contains(m.size(5500)); i++) {
      idle();
      Thread.sleep(10);
    }
    Assert.assertTrue(row.detail.getText().toString(),row.detail.getText().toString().contains(m.size(5500)));
    snap(m,"gridWithDetails");
    m.changeLayout();
    snap(m,"listWithDetails");
    Assert.assertNotNull(action(m.header,"List details"));
    FileCell item = (FileCell)m.listView.getChildAt(0);
    Assert.assertTrue(item.detail.getText().toString().contains(m.size(5500)));
  }

  @Test
  public void selectionSizeIncludesFoldersAndCancelsOldTotals() throws Exception {
    Main m = start();
    File folder = new File(m.root,"Photos");
    Assert.assertTrue(folder.mkdir());
    File nested = new File(folder,"a.jpg"), other = new File(m.root,"note.txt");
    java.nio.file.Files.write(nested.toPath(),new byte[2000]);
    java.nio.file.Files.write(other.toPath(),new byte[3000]);
    m.openDir(m.root);
    snap(m,"sizeBefore");
    m.toggle(folder);
    awaitSize(m,2000);
    m.toggle(other);
    m.toggle(nested);
    for (int i=0; i<80 && !m.size(5000).contentEquals(m.selectionBytes.getText()); i++) {
      idle();
      Thread.sleep(12);
    }
    Assert.assertEquals(m.size(5000),m.selectionBytes.getText().toString());
    Assert.assertEquals("3 selected",m.selectionCount.getText().toString());
    snap(m,"selectionTotal");
    m.toggle(other);
    m.toggle(folder);
    idle();
    awaitSize(m,2000);
    m.clearSelection();
    Assert.assertEquals(View.GONE,m.selectionBytes.getVisibility());
    Assert.assertEquals(View.GONE,m.selectionBar.getVisibility());
  }

  @Test
  public void selectionDoesNotReloadOrLoseScroll() throws Exception {
    Main m = start();
    for (int i = 0; i < 90; i++) new File(m.root, "Note " + i + ".txt").createNewFile();
    m.openDir(m.root);
    snap(m, "selection_list");
    android.widget.GridView grid = m.listView;
    grid.scrollListBy(m.dp(288));
    idle();
    int first = grid.getFirstVisiblePosition();
    Assert.assertTrue(first > 0);
    int offset = grid.getChildAt(0).getTop();
    Assert.assertTrue(offset < 0);
    int generation = m.epoch;
    FileCell cell = (FileCell) grid.getChildAt(1);
    File a = cell.file;
    Assert.assertTrue(cell.image.performLongClick());
    idle();
    Assert.assertTrue(m.selected.contains(a));
    Assert.assertTrue(cell.isActivated());
    Assert.assertEquals("1 selected", m.selectionCount.getText().toString());
    FileCell next = (FileCell) grid.getChildAt(2);
    Assert.assertTrue(next.performClick());
    Assert.assertEquals("2 selected", m.selectionCount.getText().toString());
    Assert.assertTrue(grid.getChildAt(4).performLongClick());
    Assert.assertEquals(4, m.selected.size());
    m.tools.invert();
    Assert.assertEquals(86, m.selected.size());
    m.selectAll();
    Assert.assertEquals(90, m.selected.size());
    m.back();
    idle();
    Assert.assertFalse(m.selecting);
    Assert.assertSame(grid, m.listView);
    Assert.assertEquals(generation, m.epoch);
    Assert.assertEquals(first, grid.getFirstVisiblePosition());
    Assert.assertEquals(offset, grid.getChildAt(0).getTop());
    m.changeLayout();
    snap(m, "selection_tiles");
    Assert.assertSame(grid, m.listView);
    FileCell tile = (FileCell) grid.getChildAt(0);
    Assert.assertTrue(tile.tile);
    tile.performLongClick();
    FileCell other = (FileCell) grid.getChildAt(1);
    other.performClick();
    tile.performClick();
    Assert.assertTrue(action(m.footer, "Copy").performClick());
    Assert.assertTrue(m.selected.contains(other.file));
    Assert.assertNotNull(action(m.dialog.getWindow().getDecorView(), "Copy here"));
    Assert.assertEquals(generation, m.epoch);
  }

  @Test
  public void selectionPreservesSearchAndBothPanels() throws Exception {
    Main m = start();
    File right = new File(m.root, "Other");
    right.mkdirs();
    File a = new File(m.root, "Find me.txt"), b = new File(right, "Right.txt");
    a.createNewFile();
    b.createNewFile();
    m.navx.other = right;
    m.navx.split = true;
    m.openDir(m.root);
    snap(m, "selection_split");
    android.widget.GridView leftGrid = m.listView, rightGrid = m.navx.second;
    int generation = m.epoch;
    ((FileCell) rightGrid.getChildAt(0)).image.performLongClick();
    Assert.assertTrue(m.selected.contains(b));
    m.selectAll();
    Assert.assertEquals(java.util.Set.of(b), m.selected);
    m.tools.invert();
    Assert.assertTrue(m.selected.isEmpty());
    m.toggle(b);
    Assert.assertEquals("Send here", m.navx.activeActions.getChildAt(0).getContentDescription());
    m.toggle(a);
    idle();
    Assert.assertSame(leftGrid, m.listView);
    Assert.assertSame(rightGrid, m.navx.second);
    Assert.assertTrue(rightGrid.getChildAt(0).isActivated());
    m.back();
    Assert.assertEquals(generation, m.epoch);
    m.search();
    android.widget.EditText input = (android.widget.EditText) m.header.getChildAt(1);
    input.setText("Find");
    idle();
    snap(m, "selection_search");
    android.widget.GridView results = m.listView;
    Assert.assertEquals(1, results.getCount());
    generation = m.epoch;
    m.toggle(a);
    m.toggle(a);
    idle();
    Assert.assertSame(results, m.listView);
    Assert.assertSame(input, m.header.getChildAt(1));
    Assert.assertEquals("Find", input.getText().toString());
    Assert.assertEquals(generation, m.epoch);
  }

  @Test
  @Config(qualifiers = "w320dp-h640dp-420dpi", sdk = 37)
  public void narrowSearchFiltersKeepScope() throws Exception {
    Main m = start();
    m.prefs.edit().putInt("mode", 2).apply();
    m.colors();
    File docs = new File(m.root, "Travel");
    Assert.assertTrue(docs.mkdir());
    Assert.assertTrue(new File(docs, "Plan.txt").createNewFile());
    File local = new File(m.root, "Plan.txt");
    Assert.assertTrue(local.createNewFile());
    m.homeIndex.invalidate();
    m.search();
    idle();
    captureWindow(m.frame, "narrowStart37");
    android.widget.EditText input = (android.widget.EditText) m.header.getChildAt(1);
    input.setText("Plan");
    idle();
    snap(m, "nestedSearch37");
    Assert.assertEquals(2, m.listView.getCount());
    Assert.assertTrue(((FileCell) m.listView.getChildAt(1)).details.contains("Travel"));
    action(m.frame, "Search filters").performClick();
    waitFor(m, "Include subfolders");
    android.widget.Switch scope = (android.widget.Switch)
        action(m.dialog.getWindow().getDecorView(), "Include subfolders");
    Assert.assertTrue(scope.isChecked());
    scope.performClick();
    Assert.assertFalse(scope.isChecked());
    captureWindow(m.dialog.getWindow().getDecorView(), "narrowFilter37");
    View apply = action(m.dialog.getWindow().getDecorView(), "Apply");
    Rect bounds = new Rect();
    Assert.assertTrue(apply.getGlobalVisibleRect(bounds));
    Assert.assertEquals(apply.getHeight(), bounds.height());
    click(m, "Apply");
    snap(m, "nestedFilter37");
    Assert.assertEquals(1, m.listView.getCount());
    Assert.assertEquals(local, m.listView.getItemAtPosition(0));
    Assert.assertFalse(m.prefs.getBoolean("recursive", true));
    action(m.frame, "Search filters").performClick();
    click(m, "Reset");
    snap(m, "nestedReset37");
    Assert.assertEquals(2, m.listView.getCount());
    Assert.assertEquals("Plan", m.query);
  }

  @Test
  @Config(qualifiers = "w892dp-h412dp-land-420dpi", sdk = 37)
  public void landscapeSearchSortDismissKeepsOrder() throws Exception {
    Main m = start();
    m.search();
    idle();
    captureWindow(m.frame, "landscapeSearch37");
    action(m.frame, "Sort by").performClick();
    click(m, "Size");
    click(m, "Descending");
    captureWindow(m.dialog.getWindow().getDecorView(), "landscapeSort37");
    m.close();
    Assert.assertEquals(0, SearchControls.sortMode(m));
    Assert.assertNull(m.dialog);
  }

  @Test
  public void searchChipsCombineAndPreserveQuery() throws Exception {
    Main m = start();
    File image = new File(m.root, "Trip.jpg");
    File song = new File(m.root, "Trip.mp3");
    File folder = new File(m.root, "Trip folder");
    Assert.assertTrue(folder.mkdir());
    Assert.assertTrue(image.createNewFile());
    Assert.assertTrue(song.createNewFile());
    Assert.assertTrue(new File(m.root, "Trip.pdf").createNewFile());
    m.homeIndex.invalidate();
    m.search();
    android.widget.EditText input = (android.widget.EditText) m.header.getChildAt(1);
    input.setText("Trip");
    idle();
    snap(m, "searchInitial37");
    View images = action(m.frame, "Images");
    View audio = action(m.frame, "Audio");
    images.performClick();
    audio.performClick();
    snap(m, "searchCombined37");
    Assert.assertTrue(images.isSelected() && audio.isSelected());
    Assert.assertEquals(2, m.listView.getCount());
    images.performClick();
    snap(m, "searchAudio37");
    Assert.assertFalse(images.isSelected());
    Assert.assertEquals(1, m.listView.getCount());
    Assert.assertEquals(song, m.listView.getItemAtPosition(0));
    action(m.frame, "Search filters").performClick();
    idle();
    captureWindow(m.dialog.getWindow().getDecorView(), "filterSheet37");
    Assert.assertNull(action(m.dialog.getWindow().getDecorView(), "Images"));
    click(m, "7 days");
    click(m, "1 MB");
    Assert.assertEquals(0, m.tools.days);
    click(m, "Apply");
    snap(m, "searchNoMatch37");
    Assert.assertNull(m.listView);
    Assert.assertEquals(7, m.tools.days);
    Assert.assertEquals(1000000, m.tools.minBytes);
    action(m.frame, "Clear filters").performClick();
    snap(m, "searchReset37");
    Assert.assertEquals(1, m.listView.getCount());
    Assert.assertSame(input, m.header.getChildAt(1));
    Assert.assertEquals("Trip", m.query);
    audio.performClick();
    snap(m, "searchAll37");
    Assert.assertTrue(action(m.frame, "All").isSelected());
    Assert.assertEquals(4, m.listView.getCount());
    input.setText("");
    action(m.frame, "Folders").performClick();
    snap(m, "searchFolder37");
    Assert.assertEquals(1, m.listView.getCount());
    Assert.assertEquals(folder, m.listView.getItemAtPosition(0));
    action(m.frame, "All").performClick();
    Assert.assertEquals(0, m.tools.types);
    Assert.assertNotNull(action(m.body, "PDF documents"));
  }

  @Test
  public void searchOrderIsIndependentAndReversible() throws Exception {
    Main m = start();
    File first = new File(m.root, "Report A.txt");
    File second = new File(m.root, "Report B.pdf");
    java.nio.file.Files.writeString(first.toPath(), "longer");
    java.nio.file.Files.writeString(second.toPath(), "x");
    Assert.assertTrue(first.setLastModified(System.currentTimeMillis() - SearchIndex.DAY));
    m.homeIndex.invalidate();
    m.search();
    int folderOrder = m.sort;
    android.widget.EditText input = (android.widget.EditText) m.header.getChildAt(1);
    input.setText("Report");
    idle();
    snap(m, "searchReport37");
    String[] fields = {"Name", "Modified", "Size", "Type"};
    for (int i = 0; i < fields.length; i++) {
      for (boolean descending : new boolean[] {false, true}) {
        action(m.frame, "Sort by").performClick();
        click(m, fields[i]);
        click(m, descending ? "Descending" : "Ascending");
        if (i == 2 && descending) captureWindow(m.dialog.getWindow().getDecorView(), "sortSheet37");
        click(m, "Apply sort");
        snap(m, "searchSorted37");
        Assert.assertEquals(2, m.listView.getCount());
        Assert.assertEquals((i < 2) != descending ? first : second, m.listView.getItemAtPosition(0));
        Assert.assertSame(input, m.header.getChildAt(1));
        Assert.assertEquals(folderOrder, m.sort);
      }
    }
    m.back();
    m.search();
    Assert.assertEquals(7, SearchControls.sortMode(m));
    Assert.assertEquals(folderOrder, m.sort);
  }

  @Test
  public void animatedGifViewer() throws Exception {
    Main m = start();
    File gif = new File(m.root, "Animated.gif");
    // A looping two-frame black and white GIF.
    java.nio.file.Files.write(
        gif.toPath(),
        java.util.Base64.getDecoder()
            .decode(
                "R0lGODlhAQABAIAAAAAAAP///yH/C05FVFNDQVBFMi4wAwEAAAAh+QQACgAAACwAAAAAAQABAAACAkQBACH5BAAKAAAALAAAAAABAAEAAAICTAEAOw=="));
    m.open(gif);
    awaitPreview(m);
    PhotoSurface photo = ((MediaStage) m.dialog).photo;
    android.graphics.drawable.Animatable gifAnimation =
        (android.graphics.drawable.Animatable) photo.getDrawable();
    Assert.assertTrue(gifAnimation.isRunning());
    PhotoSurface.showImage(photo, new android.graphics.drawable.ColorDrawable(Color.BLACK));
    Assert.assertFalse(gifAnimation.isRunning());
    photo.display();
    Assert.assertTrue(gifAnimation.isRunning());
    m.close();
    idle();
    Assert.assertFalse(gifAnimation.isRunning());
  }

  @Test
  public void viewersAndZip() throws Exception {
    Main m = start();
    File a = new File(m.root, "Test.txt");
    java.nio.file.Files.writeString(a.toPath(), "abc");
    Assert.assertEquals(
        "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
        Tools.hashes(a, true)[0]);
    m.viewers.hex(a, 0);
    Assert.assertTrue(m.dialog.isShowing());
    m.close();
    File archive = new File(m.root, "Album.zip");
    Disk.zip(java.util.List.of(a), archive);
    m.open(archive);
    click(m, "Test.txt");
    click(m, "Extract");
    waitJob(m);
    Assert.assertEquals(
        "abc", java.nio.file.Files.readString(new File(m.root, "Test (1).txt").toPath()));
    File png = new File(m.root, "Sample.png");
    try (FileOutputStream out = new FileOutputStream(png)) {
      Bitmap.createBitmap(70, 50, Bitmap.Config.ARGB_8888)
          .compress(Bitmap.CompressFormat.PNG, 100, out);
    }
    m.open(png);
    awaitPreview(m);
    MediaStage stage = (MediaStage) m.dialog;
    click(m, "File actions");
    click(m, "All file actions");
    Assert.assertSame(stage, m.dialog);
    Assert.assertNotNull(action(stage.root, "Copy path"));
    stage.back();
    Assert.assertSame(stage, m.dialog);
    Assert.assertTrue(stage.title.getContentDescription().toString().contains("70 × 50"));
    stage.photo.scale(3, 200, 300);
    Assert.assertEquals(3f, stage.photo.zoom, .001f);
    stage.photo.scale(.25f, 200, 300);
    Assert.assertEquals(1f, stage.photo.zoom, .001f);
    stage.information();
    waitFor(m, "Technical");
    captureWindow(stage.root,"mediaDetails");
    Assert.assertFalse(stage.infoScroll.isVerticalScrollBarEnabled());
    Assert.assertEquals(View.VISIBLE, stage.info.getVisibility());
    stage.back();
    idle();
    Assert.assertEquals(View.GONE, stage.info.getVisibility());
    m.close();
    File pdf = new File(m.root, "Sample.pdf");
    StringBuilder document = new StringBuilder("%PDF-1.4\n"),
        xref = new StringBuilder("xref\n0 5\n0000000000 65535 f \n");
    int n = 0;
    for (String obj :
        new String[] {
          "<< /Type /Catalog /Pages 2 0 R >>",
          "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
          "<< /Type /Page /Parent 2 0 R /Resources << >> /MediaBox [0 0 500 700] /Contents 4 0 R"
              + " >>",
          "<< /Length 4 >>\nstream\nq Q\nendstream"
        }) {
      xref.append(String.format(java.util.Locale.ROOT, "%010d 00000 n \n", document.length()));
      document.append(++n).append(" 0 obj\n").append(obj).append("\nendobj\n");
    }
    int start = document.length();
    document
        .append(xref)
        .append("trailer\n<< /Size 5 /Root 1 0 R >>\nstartxref\n")
        .append(start)
        .append("\n%%EOF\n");
    java.nio.file.Files.writeString(pdf.toPath(), document.toString());
    // Robolectric 4.18.1 lacks the Android 17 FileDescriptor bridge for PdfRenderer.
    // Exercise the fallback to an external viewer for unavailable platform rendering.
    m.open(pdf);
    waitFor(m, "Open with another app");
    m.close();
  }

  boolean hasPreview(View v) {
    if (v instanceof PhotoSurface) return ((PhotoSurface) v).getDrawable() != null;
    if (v instanceof Builtins.Zoom) return ((Builtins.Zoom) v).getDrawable() != null;
    if (v instanceof ViewGroup) {
      ViewGroup g = (ViewGroup) v;
      for (int i = 0; i < g.getChildCount(); i++) if (hasPreview(g.getChildAt(i))) return true;
    }
    return false;
  }

  @Test
  public void databases() throws Exception {
    Main m = start();
    File dbFile = new File(m.root, "Test.db");
    try (android.database.sqlite.SQLiteDatabase db =
        android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(dbFile, null)) {
      db.execSQL("CREATE TABLE notes(title TEXT)");
      db.execSQL("INSERT INTO notes VALUES ('hello')");
    }
    m.open(dbFile);
    click(m, "notes");
    waitFor(m, "All tables");
    m.close();
  }

  void awaitPreview(Main m) throws Exception {
    for (int i = 0; i < 75; i++) {
      idle();
      if (hasPreview(m.dialog.getWindow().getDecorView())) return;
      Thread.sleep(35);
    }
    Assert.fail("No rendered bitmap");
  }

  static void compose() throws Exception {
    Bitmap preview = Bitmap.createBitmap(3320, 2300, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(preview);
    c.drawColor(0xffdad6e6);
    for (int i = 0; i < 3; i++) {
      Bitmap screen = BitmapFactory.decodeFile(panels[i] + ".png");
      c.drawBitmap(screen, 20 + i * 1100, 20, null);
    }
    try (OutputStream out = new FileOutputStream("Lilac-Files-Preview.png")) {
      preview.compress(Bitmap.CompressFormat.PNG, 100, out);
    }
  }

  @Test
  public void mediaTransferIndexesNestedFilesInBatches() throws Exception {
    Main m = start();
    File old = new File(m.root, "Old");
    File album = new File(m.root, "Pics/December photos");
    File nested = new File(album, "Day 1");
    Assert.assertTrue(nested.mkdirs());
    MediaUpdates media = new MediaUpdates();
    media.add(old, album);
    java.util.Set<String> expected = new java.util.HashSet<>();
    for (int i = 0; i < 140; i++) {
      String name = "image" + i + ".jpg";
      File photo = new File(nested, name);
      Assert.assertTrue(photo.createNewFile());
      expected.add(photo.getPath());
      expected.add(new File(old, "Day 1/" + name).getPath());
    }
    File copied = new File(m.root, "single (1).png");
    Assert.assertTrue(copied.createNewFile());
    media.add(null, copied);
    expected.add(copied.getPath());
    java.util.List<String> scanned = new java.util.ArrayList<>();
    media.batches(paths -> {
      Assert.assertTrue(paths.length <= 128);
      java.util.Collections.addAll(scanned, paths);
    });
    Assert.assertEquals(expected.size(), scanned.size());
    Assert.assertEquals(expected, new java.util.HashSet<>(scanned));
  }

  @Test
  public void mediaTransferOffersDestinationAndHandlesConflicts() throws Exception {
    Main m = start();
    File album = new File(m.root, "Pics/December photos");
    Assert.assertTrue(album.mkdirs());
    File src = new File(m.root, "Zoo.png");
    Assert.assertTrue(src.createNewFile());
    for (int i = 0; i < 45; i++) new File(album, "A" + i + ".png").createNewFile();
    m.go(1);
    m.transferTo(java.util.List.of(src), false, album);
    waitJob(m);
    Assert.assertEquals(m.root, m.dir);
    Assert.assertEquals("1 item copied", m.noticeText.getText().toString());
    Assert.assertTrue(m.noticeAction.isShown());
    m.transferTo(java.util.List.of(src), true, album);
    waitJob(m);
    Assert.assertEquals("1 item moved", m.noticeText.getText().toString());
    Assert.assertTrue(m.noticeAction.performClick());
    treeReady(m);
    Assert.assertEquals(album, m.dir);
    Assert.assertFalse(m.noticeBar.isShown());
    FileRows rows = (FileRows) m.listView.getAdapter();
    int target = rows.data.indexOf(new File(album, "Zoo (1).png"));
    Assert.assertTrue(target >= m.listView.getFirstVisiblePosition());
    Assert.assertTrue(target <= m.listView.getLastVisiblePosition());
    m.transferTo(java.util.List.of(new File(album, "Zoo.png")), true, album);
    waitJob(m);
    Assert.assertFalse(m.noticeAction.isShown());
  }

  @Test
  public void directTransfersKeepActiveFolder() throws Exception {
    Main m = start();
    File folder = new File(m.root, "Destination");
    Assert.assertTrue(folder.mkdir());
    File src = new File(m.root, "sample.txt");
    Assert.assertTrue(src.createNewFile());
    m.go(1);
    m.chooseDestination(java.util.List.of(src), false);
    click(m, "Destination");
    click(m, "Copy here");
    waitJob(m);
    Assert.assertEquals(m.root, m.dir);
    Assert.assertTrue(new File(folder, "sample.txt").exists());
    m.chooseDestination(java.util.List.of(src), true);
    click(m, "Destination");
    click(m, "Move here");
    waitJob(m);
    Assert.assertFalse(src.exists());
    Assert.assertTrue(new File(folder, "sample (1).txt").exists());
    m.prefs.edit().putString("browseLayout", "0,8,6,14").apply();
    Assert.assertArrayEquals(new int[] {0, 6, 14}, Dock.order(m, true));
  }

  @Test
  public void privateFilesStayPrivateUntilRecovery() throws Exception {
    Main m = start();
    File old = Folders.previous(m);
    Assert.assertFalse(old.exists());
    Assert.assertTrue(old.mkdirs());
    File box = new File(Folders.oldBin(m), "deleted");
    Assert.assertTrue(box.mkdirs());
    Assert.assertTrue(new File(box, "deleted.txt").createNewFile());
    File src = new File(old, "notes.txt");
    Assert.assertTrue(src.createNewFile());
    controller.pause();
    Storage.allowed = false;
    controller.resume();
    Assert.assertFalse(m.all);
    m.go(1);
    Assert.assertEquals(0, m.page);
    m.close();
    controller.pause();
    Storage.allowed = true;
    controller.resume();
    Assert.assertTrue(m.all);
    Assert.assertFalse(new File(m.root, "Recovered files").exists());
    m.settings();
    click(m, "Data & Backup");
    click(m, "Recover previous files");
    click(m, "Choose folder");
    click(m, "Recover here");
    waitJob(m);
    Assert.assertTrue(src.exists());
    Assert.assertTrue(new File(m.root, "Recovered files/notes.txt").exists());
    Assert.assertFalse(new File(m.root, "Recovered files/" + Disk.BIN).exists());
    m.settings();
    click(m, "Data & Backup");
    click(m, "Recover previous Bin");
    click(m, "Choose folder");
    click(m, "Recover here");
    waitJob(m);
    Assert.assertTrue(new File(m.root, "Recovered Bin/deleted.txt").exists());
  }

  @Test
  public void deletingPreservesGridCacheAndDock() throws Exception {
    Main m = start();
    for (int i = 0; i < 60; i++) new File(m.root, "Image" + i + ".jpg").createNewFile();
    m.openDir(m.root);
    snap(m, "beforeDelete");
    android.widget.GridView grid = m.listView;
    Dock bar = m.dock;
    grid.scrollListBy(m.dp(285));
    idle();
    int first = grid.getFirstVisiblePosition(), offset = grid.getChildAt(0).getTop();
    File item = (File) grid.getItemAtPosition(first + 2);
    Bitmap cached = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
    m.cache.put("kept", cached);
    int epoch = m.epoch;
    m.toggle(item);
    m.remove(java.util.List.of(item), false);
    Assert.assertTrue(action(m.dialog.getWindow().getDecorView(), "Move to bin").performClick());
    Assert.assertTrue(m.busy);
    Assert.assertEquals(View.VISIBLE, m.banner.bar.getVisibility());
    Assert.assertSame(grid, m.listView);
    Assert.assertSame(bar, m.dock);
    waitJob(m);
    Assert.assertEquals(epoch, m.epoch);
    Assert.assertSame(grid, m.listView);
    Assert.assertSame(bar, m.dock);
    Assert.assertEquals(59, grid.getCount());
    Assert.assertEquals(first, grid.getFirstVisiblePosition());
    Assert.assertEquals(offset, grid.getChildAt(0).getTop());
    Assert.assertSame(cached, m.cache.get("kept"));
    Assert.assertEquals(View.GONE, m.banner.bar.getVisibility());
    Assert.assertEquals("Moved to bin", m.banner.message.getText().toString());
    Assert.assertTrue(m.banner.getY() + m.banner.getHeight() <= m.footer.getTop());
  }

  @Test
  public void missingSourceDoesNotAbortBatchOrExposeUntrackedItems() throws Exception {
    Main m = start();
    m.remove(java.util.List.of(), false);
    Assert.assertNull(m.dialog);
    File missing = new File(m.root, "gone"),
        keep = new File(m.root, "keep"),
        file = new File(m.root, "move");
    missing.createNewFile();
    keep.createNewFile();
    file.createNewFile();
    m.go(1);
    snap(m, "mixedDelete");
    Assert.assertTrue(missing.delete());
    m.remove(java.util.List.of(missing, file, file), false);
    click(m, "Move to bin");
    waitJob(m);
    Assert.assertFalse(m.busy);
    Assert.assertTrue(keep.exists());
    Assert.assertFalse(file.exists());
    Assert.assertEquals(1, m.listView.getCount());
    Assert.assertTrue(m.banner.message.getText().toString().startsWith("1 of 2"));
    m.go(3);
    snap(m, "mixedBin");
    Assert.assertEquals(1, m.listView.getCount());
    File stored = (File) m.listView.getItemAtPosition(0);
    Assert.assertEquals(file.getPath(), m.prefs.getString("bin:" + stored.getParentFile(), null));
    m.remove(java.util.List.of(keep), true);
    click(m, "Delete permanently");
    waitJob(m);
    Assert.assertTrue(keep.exists());
    m.remove(java.util.List.of(stored), true);
    click(m, "Delete permanently");
    waitJob(m);
    Assert.assertFalse(stored.exists());
    Assert.assertNull(m.listView);
    Assert.assertFalse(m.prefs.contains("bin:" + stored.getParentFile()));
  }

  @Test
  public void rotationDuringBatchKeepsProgressAndBinRecords() throws Exception {
    Main m = start();
    java.util.ArrayList<File> files = new java.util.ArrayList<>();
    for (int i = 0; i < 135; i++) {
      File f = new File(m.root, "test" + i);
      f.createNewFile();
      files.add(f);
    }
    m.go(1);
    snap(m, "rotating");
    CountDownLatch latch = new CountDownLatch(1);
    Main.writes.submit(() -> latch.await(8, TimeUnit.SECONDS));
    try {
      m.startDeletion(files, false, false);
      controller.recreate();
      m = controller.get();
      Assert.assertTrue(m.busy);
      Assert.assertEquals(View.VISIBLE, m.banner.bar.getVisibility());
    } finally {
      latch.countDown();
    }
    waitJob(m);
    Assert.assertFalse(m.busy);
    m.go(3);
    snap(m, "rotatedBin");
    Assert.assertEquals(135, m.listView.getCount());
    m.selectAll();
    m.remove(new java.util.ArrayList<>(m.selected), true);
    click(m, "Delete permanently");
    waitJob(m);
    Assert.assertFalse(m.busy);
    Assert.assertNull(m.listView);
  }

  @Test
  public void deletingInSplitUpdatesBothPanels() throws Exception {
    Main m = start();
    File dir = new File(m.root, "Sample");
    dir.mkdir();
    File a = new File(dir, "first"), b = new File(dir, "second");
    a.createNewFile();
    b.createNewFile();
    m.navx.other = dir;
    m.navx.split = true;
    m.openDir(dir);
    snap(m, "deleteSplit");
    Assert.assertNotNull(m.navx.second);
    m.startDeletion(java.util.List.of(a), false, false);
    waitJob(m);
    Assert.assertEquals(1, m.listView.getCount());
    Assert.assertEquals(1, m.navx.second.getCount());
    m.startDeletion(java.util.List.of(b), false, false);
    waitJob(m);
    Assert.assertNull(m.listView);
    Assert.assertNull(m.navx.second);
  }

  @Test
  public void deleteFromPreviewPreservesGallery() throws Exception {
    Main m = start();
    File file = new File(m.root, "Preview.png");
    try (FileOutputStream out = new FileOutputStream(file)) {
      Bitmap.createBitmap(70, 50, Bitmap.Config.ARGB_8888)
          .compress(Bitmap.CompressFormat.PNG, 100, out);
    }
    java.nio.file.Files.copy(file.toPath(), new File(m.root, "Keep.png").toPath());
    m.category = 0;
    m.go(4);
    snap(m, "previewDelete");
    android.widget.GridView gallery = m.listView;
    Dock dock = m.dock;
    m.open(file);
    awaitPreview(m);
    click(m, "Move to bin");
    click(m, "Confirm move");
    waitJob(m);
    for (int i = 0;
        i < 80
            && m.dialog instanceof MediaStage
            && !((MediaStage) m.dialog).file.getName().equals("Keep.png");
        i++) {
      idle();
      Thread.sleep(20);
    }
    Assert.assertEquals("Keep.png", ((MediaStage) m.dialog).file.getName());
    Assert.assertSame(((MediaStage) m.dialog).root, m.banner.getParent());
    Assert.assertFalse(file.exists());
    Assert.assertSame(dock, m.dock);
    Assert.assertSame(gallery, m.listView);
    Assert.assertEquals(1, gallery.getCount());
  }

  void awaitSecure(Main m) throws Exception {
    m.scan.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();
  }

  @Test
  public void secureFiltersNestedFilesWithoutExposingPublicActions() throws Exception {
    Main m = start();
    File base = m.secure.folder();
    File folder = new File(base, "Folder");
    folder.mkdirs();
    new File(folder, "track.mp3").createNewFile();
    new File(base, "notes.txt").createNewFile();
    m.secure.unlocked = true;
    m.go(6);
    awaitSecure(m);
    action(m.body, "Audio").performClick();
    awaitSecure(m);
    Assert.assertEquals(1, m.secure.grid.getCount());
    Assert.assertNotNull(action(m.body, "track.mp3"));
    action(m.frame, "Grid view").performClick();
    awaitSecure(m);
    Assert.assertTrue(m.secure.grid.getNumColumns() > 1);
    m.back();
    awaitSecure(m);
    Assert.assertEquals(2, m.secure.grid.getCount());
    action(m.body, "notes.txt").performClick();
    Assert.assertTrue(m.dialog instanceof SecurePreview);
    m.secure.lock();
    Assert.assertNull(m.dialog);
    Assert.assertNull(m.secure.grid);
  }

  @Test
  public void secureMovePickerTransfersFolderAndFileWithoutPublishingPrivatePaths() throws Exception {
    Main m = start();
    Shadows.shadowOf(m.getSystemService(android.app.KeyguardManager.class)).setIsDeviceSecure(true);
    File album = new File(m.root, "Holiday");
    File photo = new File(album, "Nested/photo.jpg");
    Assert.assertTrue(photo.getParentFile().mkdirs());
    java.nio.file.Files.writeString(photo.toPath(), "photo");
    File note = new File(m.root, "note.txt");
    java.nio.file.Files.writeString(note.toPath(), "new");
    File base = m.secure.folder();
    base.mkdirs();
    File existing = new File(base, "note.txt");
    java.nio.file.Files.writeString(existing.toPath(), "old");
    m.go(1);
    m.chooseDestination(java.util.List.of(album, photo, note), true);
    waitFor(m, "New folder");
    click(m, "Move to Secure");
    click(m, "Move");
    waitJob(m);
    awaitSecure(m);
    File moved = new File(base, "Holiday");
    Assert.assertFalse(album.exists());
    Assert.assertFalse(note.exists());
    Assert.assertEquals("old", java.nio.file.Files.readString(existing.toPath()));
    Assert.assertEquals("new", java.nio.file.Files.readString(new File(base, "note (1).txt").toPath()));
    Assert.assertEquals("photo", java.nio.file.Files.readString(new File(moved, "Nested/photo.jpg").toPath()));
    Assert.assertFalse(m.valid(moved));
    MediaUpdates updates = new MediaUpdates();
    updates.add(album, moved);
    java.util.List<String> scanned = new java.util.ArrayList<>();
    updates.batches(false, paths -> scanned.addAll(java.util.Arrays.asList(paths)));
    Assert.assertEquals(java.util.List.of(photo.getPath()), scanned);
    m.go(6);
    Assert.assertNull(action(m.body, "Holiday"));
    m.secure.unlocked = true;
    m.render();
    awaitSecure(m);
    action(m.body, "Holiday").performClick();
    awaitSecure(m);
    action(m.body, "Nested").performClick();
    awaitSecure(m);
    Assert.assertNotNull(action(m.body, "photo.jpg"));
    m.back();
    awaitSecure(m);
    Assert.assertNotNull(action(m.body, "Nested"));
    m.secure.lock();
    Assert.assertNull(action(m.body, "Nested"));
  }

  @Test
  public void secureBrowseImportsSelectionAndLocksOnPause() throws Exception {
    Main m = start();
    Shadows.shadowOf(m.getSystemService(android.app.KeyguardManager.class)).setIsDeviceSecure(true);
    File note = new File(m.root, "My note.txt");
    File dir = new File(m.root, "My folder");
    Assert.assertTrue(dir.mkdir());
    Assert.assertTrue(note.createNewFile());
    m.go(6);
    m.secure.unlocked = true;
    m.render();
    awaitSecure(m);
    action(m.frame, "Browse files").performClick();
    click(m, "Select My folder");
    click(m, "Select My note.txt");
    click(m, "Move to Secure (2)");
    click(m, "Move");
    waitJob(m);
    awaitSecure(m);
    Assert.assertEquals(6, m.page);
    Assert.assertNotNull(action(m.body, "My folder"));
    Assert.assertNotNull(action(m.body, "My note.txt"));
    action(m.frame, "Browse files").performClick();
    controller.pause();
    Assert.assertFalse(m.secure.unlocked);
    Assert.assertNull(m.dialog);
    Assert.assertNull(action(m.body, "My note.txt"));
    controller.resume();
  }

  @Test
  public void securePhotoStaysPrivateAndClosesOnPause() throws Exception {
    Main m = start();
    File base = m.secure.folder();
    base.mkdirs();
    File photo = new File(base, "red.png");
    try (FileOutputStream out = new FileOutputStream(photo)) {
      Bitmap image = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888);
      image.eraseColor(Color.RED);
      image.compress(Bitmap.CompressFormat.PNG, 100, out);
    }
    m.go(6);
    new SecurePreview(m, photo).open();
    Assert.assertNull(m.dialog);
    m.secure.unlocked = true;
    m.render();
    awaitSecure(m);
    action(m.body, "red.png").performClick();

    idle();
    Assert.assertTrue(m.dialog instanceof SecurePreview);
    Assert.assertTrue((m.dialog.getWindow().getAttributes().flags
        & WindowManager.LayoutParams.FLAG_SECURE) != 0);
    Assert.assertFalse(new File(m.root, "red.png").exists());
    controller.pause();
    Assert.assertNull(m.dialog);
    Assert.assertFalse(m.secure.unlocked);
    controller.resume();
  }

  @Test
  public void secureRestorePreservesPathsAndExistingFiles() throws Exception {
    Main m = start();
    Shadows.shadowOf(m.getSystemService(android.app.KeyguardManager.class)).setIsDeviceSecure(true);
    File album = new File(m.root, "Album");
    File note = new File(album, "Notes/private.txt");
    Assert.assertTrue(note.getParentFile().mkdirs());
    java.nio.file.Files.writeString(note.toPath(), "private");
    File base = m.secure.folder();
    Assert.assertTrue(new File(base, "Album").mkdirs());
    m.secure.moveItems(java.util.List.of(album));
    File nested = new File(base, "Album (1)/Notes/private.txt");
    Assert.assertTrue(nested.exists());
    Assert.assertFalse(album.exists());
    m.go(6);
    m.secure.unlocked = true;
    m.render();
    awaitSecure(m);
    Assert.assertEquals(note, m.secure.original(nested));
    Assert.assertNull(m.secure.original(new File(base, "Album")));
    m.secure.open(nested);
    idle();
    Assert.assertTrue(m.dialog instanceof SecurePreview);
    click(m, "File options");
    click(m, "Restore to original location");
    click(m, "Restore");
    waitJob(m);
    Assert.assertFalse(nested.exists());
    Assert.assertEquals("private", java.nio.file.Files.readString(note.toPath()));
    File secured = new File(base, "Album (1)");
    m.secure.actions(secured);
    click(m, "Restore to original location");
    click(m, "Restore");
    waitJob(m);
    Assert.assertFalse(secured.exists());
    Assert.assertTrue(new File(m.root, "Album (1)/Notes").isDirectory());
    Assert.assertTrue(note.isFile());
    Assert.assertTrue(secured.mkdir());
    Assert.assertNull(m.secure.original(secured));
  }

  @Test
  public void secureLegacyMoveAndFailedRestoreKeepFilesSafe() throws Exception {
    Main m = start();
    File old = new File(m.secure.folder(), "legacy.txt");
    old.getParentFile().mkdirs();
    java.nio.file.Files.writeString(old.toPath(), "private");
    m.go(6);
    m.secure.unlocked = true;
    m.render();
    awaitSecure(m);
    Assert.assertThrows(IOException.class, () -> m.secure.export(old, new File(m.getFilesDir(), "bad"), true));
    Assert.assertTrue(old.exists());
    m.secure.actions(old);
    Assert.assertNull(action(m.dialog.getWindow().getDecorView(), "Restore to original location"));
    click(m, "Move to folder…");
    click(m, "Move here");
    waitJob(m);
    Assert.assertFalse(old.exists());
    Assert.assertEquals("private", java.nio.file.Files.readString(new File(m.dir, "legacy.txt").toPath()));
  }

  @Test
  public void secureMoveRejectsMissingLockAndUnsafeSelections() throws Exception {
    Main m = start();
    File source = new File(m.root, "keep.txt");
    source.createNewFile();
    android.app.KeyguardManager lock = m.getSystemService(android.app.KeyguardManager.class);
    Shadows.shadowOf(lock).setIsDeviceSecure(false);
    Assert.assertThrows(IOException.class, () -> m.secure.moveItems(java.util.List.of(source)));
    Shadows.shadowOf(lock).setIsDeviceSecure(true);
    Assert.assertThrows(IOException.class, () -> m.secure.moveItems(java.util.List.of(source, m.root)));
    Assert.assertThrows(IOException.class, () -> m.secure.moveItems(java.util.List.of(source, m.secure.folder())));
    Assert.assertTrue(source.exists());
  }

  @Test
  public void secureFolderCopyOutAndDeleteStaySeparate() throws Exception {
    Main m = start();
    File folder = new File(m.secure.folder(), "Album");
    File photo = new File(folder, "Trip/example.jpg");
    Assert.assertTrue(photo.getParentFile().mkdirs());
    java.nio.file.Files.writeString(photo.toPath(), "contents");
    m.go(6);
    m.secure.unlocked = true;
    m.render();
    awaitSecure(m);
    action(m.body, "Options for Album").performClick();
    click(m, "Copy to folder…");
    click(m, "Copy here");
    waitJob(m);
    awaitSecure(m);
    File exported = new File(m.dir, "Album/Trip/example.jpg");
    Assert.assertEquals("contents", java.nio.file.Files.readString(exported.toPath()));
    Assert.assertTrue(photo.isFile());
    action(m.body, "Options for Album").performClick();
    click(m, "Delete private copy");
    click(m, "Delete");
    waitJob(m);
    awaitSecure(m);
    Assert.assertFalse(folder.exists());
    Assert.assertTrue(exported.isFile());
    Assert.assertNotNull(action(m.frame, "Browse files"));
  }

  @Test
  public void secureDragCancelAndConfirm() throws Exception {
    Main m = start();
    Shadows.shadowOf(m.getSystemService(android.app.KeyguardManager.class)).setIsDeviceSecure(true);
    File a = new File(m.root, "a.txt"), b = new File(m.root, "b.txt");
    Assert.assertTrue(a.createNewFile() && b.createNewFile());
    m.go(1);
    DragMenu menu = new DragMenu(m, new Navigator.Drag(java.util.List.of(a, b)));
    View bar = ((ViewGroup) menu.panel.getChildAt(1)).getChildAt(2);
    DragMenu.Target secure = (DragMenu.Target) bar.getTag(R.id.drag_destination);
    secure.onDrop.run();
    m.close();
    Assert.assertTrue(a.exists() && b.exists());
    secure.onDrop.run();
    menu.finish();
    click(m, "Move");
    waitJob(m);
    awaitSecure(m);
    Assert.assertFalse(a.exists() || b.exists());
    Assert.assertEquals(2, m.secure.folder().listFiles().length);
  }

  @Test
  public void deletePrivateCopyAndKeepOriginal() throws Exception {
    Main m = start();
    File folder = m.secure.folder();
    folder.mkdirs();
    File file = new File(folder, "Private.txt"), original = new File(m.root, "Private.txt");
    file.createNewFile();
    original.createNewFile();
    m.secure.unlocked = true;
    m.go(6);
    awaitSecure(m);
    Assert.assertTrue(action(m.body, file.getName()).performLongClick());
    click(m, "Delete private copy");
    click(m, "Delete");
    waitJob(m);
    awaitSecure(m);
    Assert.assertFalse(file.exists());
    Assert.assertEquals("Private copy deleted", m.banner.message.getText().toString());
    Assert.assertTrue(original.isFile());
    Assert.assertNull(action(m.body, file.getName()));
    Assert.assertFalse(m.busy);
  }

  @Test
  public void homeDeleteUpdatesRecentRows() throws Exception {
    Main m = start();
    File file = new File(m.root, "Recent.txt");
    m.history.opened(file);
    file.createNewFile();
    m.homeIndex.invalidate();
    m.render();
    snap(m, "recentDelete");
    View home = m.body;
    m.remove(java.util.List.of(file), false);
    click(m, "Move to bin");
    waitJob(m);
    snap(m, "recentDeleted");
    Assert.assertSame(home, m.body);
    Assert.assertTrue(m.homeIndex.result.recent.isEmpty());
    Assert.assertTrue(m.homeRecent.getChildCount() > 0);
  }

  void finger(Main m, int action, View target) {
    int[] xy = new int[2];
    target.getLocationOnScreen(xy);
    long now = SystemClock.uptimeMillis();
    MotionEvent event =
        MotionEvent.obtain(
            now, now, action, xy[0] + target.getWidth() / 2f, xy[1] + target.getHeight() / 2f, 0);
    m.dispatchTouchEvent(event);
    event.recycle();
  }

  @Test
  public void transferStarsOpenNestedFoldersOnly() throws Exception {
    Main m = start();
    File star = new File(m.root, "Parent/Pinned");
    Assert.assertTrue(star.mkdirs());
    File file = new File(m.root, "note.txt");
    file.createNewFile();
    m.prefs.edit().putStringSet("stars", java.util.Set.of(star.getPath(), file.getPath(),
        new File(m.root, "gone").getPath())).apply();
    for (boolean cut : new boolean[] {true, false}) {
      m.chooseDestination(java.util.List.of(file), cut);
      m.scan.submit(() -> {}).get(5, TimeUnit.SECONDS);
      idle();
      View root = m.dialog.getWindow().getDecorView();
      Assert.assertNull(action(root, "Starred folder " + file));
      Assert.assertNotNull(action(root, "Starred folder " + star));
      captureWindow(root, "starred-destinations");
      click(m, "Starred folder " + star);
      Assert.assertEquals(star, Folders.activeModal.currentDir);
      Assert.assertTrue(file.exists());
      m.close();
      idle();
    }
  }

  @Test
  public void transferHoldAndReadOnlyPayload() throws Exception {
    Main m = start();
    File a = new File(m.root, "First.txt"), b = new File(m.root, "Second.png");
    a.createNewFile();
    b.createNewFile();
    m.openDir(m.root);
    m.scan.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();
    FileCell cell = (FileCell) m.listView.getChildAt(0);
    FileCell next = (FileCell) m.listView.getChildAt(1);
    m.toggle(cell.file);
    m.toggle(next.file);
    idle();
    finger(m, MotionEvent.ACTION_DOWN, cell);
    cell.performLongClick();
    Shadows.shadowOf(Looper.getMainLooper()).idleFor(RangeDrag.TRANSFER_DELAY - 30, TimeUnit.MILLISECONDS);
    Assert.assertSame(cell, m.rangeDrag.held);
    Assert.assertEquals(2, m.selected.size());
    finger(m, MotionEvent.ACTION_MOVE, next);
    Assert.assertNull(m.rangeDrag.held);
    finger(m, MotionEvent.ACTION_UP, next);
    Assert.assertTrue(m.selected.isEmpty());
    m.prefs.edit().putBoolean(RangeDrag.ENABLED, false).apply();
    finger(m, MotionEvent.ACTION_DOWN, cell);
    cell.performLongClick();
    Assert.assertNull(m.rangeDrag.held);
    finger(m, MotionEvent.ACTION_MOVE, next);
    finger(m, MotionEvent.ACTION_UP, next);
    Assert.assertEquals(2, m.selected.size());
    android.content.ClipData clip = Reader.dragClip(m, java.util.List.of(a, b));
    Assert.assertEquals(2, clip.getItemCount());
    Assert.assertTrue(clip.getDescription().hasMimeType("text/plain"));
    for (int i = 0; i < 2; i++) {
      android.net.Uri uri = clip.getItemAt(i).getUri();
      Assert.assertEquals("content", uri.getScheme());
      Assert.assertFalse(uri.toString().contains(m.root.getPath()));
      String grant = m.getSharedPreferences("links", 0).getString(uri.getLastPathSegment(), "");
      Assert.assertTrue(grant.contains(":r:"));
    }
  }

  @Test
  public void transferLyricTimingAndSave() throws Exception {
    Main m = start();
    MusicService s = new MusicService() {
      int position() { return 12456; }
    };
    s.song = new Song(new File(m.root, "Timing.mp3"));
    s.song.file.createNewFile();
    s.song.loaded = s.ready = true;
    s.duration = 120000;
    MusicService.current = s;
    LyricSync editor = new LyricSync(m, s);
    try {
      editor.open();
      editor.text.setText("Line one\n\nLine two");
      editor.text.setSelection(0);
      editor.stamp(0);
      Assert.assertEquals("[00:12.456]Line one\n\nLine two", editor.text.getText().toString());
      Assert.assertEquals(editor.text.getText().toString().indexOf("Line two"), editor.text.getSelectionStart());
      editor.text.setSelection(0);
      editor.stamp(-50);
      captureWindow(editor.dialog.getWindow().getDecorView(), "sync-lyrics");
      LyricSync.write(editor.output, editor.text.getText().toString(), false, 0, 0);
      Assert.assertEquals(java.util.List.of(12406), new Lyrics(Lyrics.sidecar(s.song.file)).times);
      editor.stamp(null);
      Assert.assertEquals("Line one\n\nLine two", editor.text.getText().toString());
      Assert.assertThrows(IOException.class,
          () -> LyricSync.write(editor.output, "more", false, 0, 0));
      Assert.assertEquals(0, s.song.file.length());
    } finally {
      editor.dialog.dismiss();
      MusicService.current = null;
    }
  }

  @Test
  public void rangeDragReversesAndPreservesEarlierSelections() throws Exception {
    Main m = start();
    for (int i = 0; i < 36; i++) new File(m.root, "Petal" + i + ".png").createNewFile();
    m.prefs.edit().putBoolean("catFolders:0",false).apply();
    m.category = 0;
    m.go(4);
    m.scan.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();
    android.widget.GridView grid = m.listView;
    FileCell start = (FileCell) grid.getChildAt(0),
        end = (FileCell) grid.getChildAt(5),
        middle = (FileCell) grid.getChildAt(2);
    File prior = ((FileCell) grid.getChildAt(4)).file;
    m.toggle(prior);
    idle();
    finger(m, MotionEvent.ACTION_DOWN, start);
    start.performLongClick();
    finger(m, MotionEvent.ACTION_MOVE, end);
    idle();
    Assert.assertEquals(6, m.selected.size());
    Assert.assertEquals(.81f, end.image.getScaleX(), .01f);
    finger(m, MotionEvent.ACTION_MOVE, middle);
    idle();
    Assert.assertEquals(4, m.selected.size());
    Assert.assertTrue(m.selected.contains(prior));
    Assert.assertEquals(1f, end.image.getScaleX(), .01f);
    finger(m, MotionEvent.ACTION_UP, middle);
    Assert.assertNull(m.rangeDrag.grid);
    Assert.assertSame(grid, m.listView);
    Assert.assertEquals(4, m.page);
    finger(m, MotionEvent.ACTION_DOWN, start);
    start.performLongClick();
    finger(m, MotionEvent.ACTION_MOVE, middle);
    finger(m, MotionEvent.ACTION_UP, middle);
    idle();
    Assert.assertEquals(java.util.Set.of(prior), m.selected);
    m.clearSelection();
    idle();
    Assert.assertEquals(View.INVISIBLE, start.mark.getVisibility());
    Assert.assertEquals(1f, start.image.getScaleX(), .01f);
  }

  @Test
  public void dockTucksAwayAndReturnsWithoutMovingContent() throws Exception {
    Main m = start();
    for (int i = 0; i < 65; i++) new File(m.root, "Note" + i + ".txt").createNewFile();
    m.openDir(m.root);
    m.scan.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();
    android.widget.GridView grid = m.listView;
    grid.scrollListBy(m.dp(260));
    idle();
    int height = grid.getHeight();
    Dock bar = m.dock;
    m.dockMotion.scroll(grid, m.dp(20));
    idle();
    Assert.assertTrue(m.footer.getTranslationY() >= m.footer.getHeight());
    m.dockMotion.scroll(grid, -m.dp(20));
    idle();
    Assert.assertEquals(0, m.footer.getTranslationY(), .1);
    m.dockMotion.scroll(grid, m.dp(20));
    idle();
    m.toggle((File) grid.getItemAtPosition(4));
    idle();
    Assert.assertEquals(0, m.footer.getTranslationY(), .1);
    m.dockMotion.scroll(grid, m.dp(20));
    idle();
    Assert.assertEquals(0, m.footer.getTranslationY(), .1);
    Assert.assertSame(bar, m.dock);
    Assert.assertEquals(height, grid.getHeight());
  }

  @Test
  public void homeHeaderSwipeOpensLocations() throws Exception {
    Main m = start();
    snap(m, "brandSwipe");
    android.widget.ImageView logo = (android.widget.ImageView) action(m.frame, "Locations");
    Assert.assertEquals(0, ((ViewGroup) m.brand).indexOfChild(logo));
    finger(m, MotionEvent.ACTION_DOWN, action(m.frame, "Search files"));
    finger(m, MotionEvent.ACTION_MOVE, logo);
    finger(m, MotionEvent.ACTION_UP, logo);
    waitFor(m, "Downloads");
    Assert.assertEquals(0, m.page);
    Assert.assertNotNull(action(m.dialog.getWindow().getDecorView(), "Starred"));
  }

  @Test
  public void largeFolderOpensAndDefaultToolsMigrate() throws Exception {
    Main m = start();
    m.prefs.edit().putString("browseLayout", "0,13,6,7,4,14").apply();
    File folder = new File(m.root, "Large");
    folder.mkdir();
    for (int i = 0; i < 3500; i++) new File(folder, "file-" + i + ".txt").createNewFile();
    m.openDir(folder);
    snap(m, "largeFolder");
    Assert.assertEquals(3500, m.listView.getCount());
    Assert.assertArrayEquals(Dock.browse, m.dock.ids);
    Assert.assertEquals(6, m.dock.ids[3]);
    Assert.assertEquals(4, m.dock.ids[6]);
  }

  @Test
  public void updateAssetMatchesReleaseAndDigest() throws Exception {
    String tag = "v1.11.0", name = "Lilac-Files-1.11.0.apk";
    org.json.JSONObject asset =
        new org.json.JSONObject()
            .put("name", name)
            .put(
                "browser_download_url",
                "https://github.com/" + Updates.REPO + "/releases/download/" + tag + "/" + name)
            .put("digest", "sha256:" + "c".repeat(64));
    org.json.JSONObject release =
        new org.json.JSONObject().put("assets", new org.json.JSONArray().put(asset));
    Assert.assertSame(asset, Updates.findApk(release, tag));
    Assert.assertNull(Updates.findApk(release, "v1.10.0"));
    asset.put("digest", "");
    Assert.assertNull(Updates.findApk(release, tag));
  }

  @Test
  public void duplicateReviewProtectsChangedFiles() throws Exception {
    Main m = start();
    File docs = new File(m.root, "Documents"), downloads = new File(m.root, "Download");
    docs.mkdirs();
    downloads.mkdirs();
    for (String name : new String[] {"Itinerary.pdf", "Meeting notes.txt", "Expenses.csv"}) {
      File a = new File(docs, name), b = new File(downloads, "Copy of " + name);
      try (RandomAccessFile f = new RandomAccessFile(a, "rw")) {
        f.setLength(name.startsWith("Itin") ? 1500000 : name.startsWith("Meet") ? 48000 : 9400);
      }
      java.nio.file.Files.copy(a.toPath(), b.toPath());
      a.setLastModified(System.currentTimeMillis() - 86400000L);
    }
    File changed = new File(downloads, "Copy of Itinerary.pdf");
    File other = new File(m.root, "Different.txt");
    java.nio.file.Files.writeString(other.toPath(), "unique");
    Duplicates dup = new Duplicates(m);
    dup.open();
    waitFor(m, "Select extras");
    Assert.assertEquals(3, dup.visible.size());
    dup.search.setText("itinerary");
    idle();
    Assert.assertEquals(1, dup.visible.size());
    click(m, "Select extras");
    Assert.assertEquals(1, dup.chosen.size());
    click(m, "Keep oldest");
    Assert.assertEquals(docs, dup.chosen.iterator().next().file.getParentFile());
    click(m, "Keep newest");
    Assert.assertEquals(changed, dup.chosen.iterator().next().file);
    dup.search.setText("");
    idle();
    click(m, "Select extras");
    idle();
    Assert.assertEquals(3, dup.chosen.size());
    View v = dup.dialog.getWindow().getDecorView();
    Bitmap image = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888);
    v.draw(new Canvas(image));
    try (FileOutputStream out = new FileOutputStream("duplicates.png")) {
      image.compress(Bitmap.CompressFormat.PNG, 100, out);
    }

    click(m, "Review · 3 · " + m.size(1557400L));
    Assert.assertTrue(dup.review);
    java.nio.file.Files.writeString(changed.toPath(), "updated");
    click(m, "Move to bin · 3 · " + m.size(1557400L));
    waitJob(m);
    Assert.assertTrue(changed.isFile());
    Assert.assertTrue(other.isFile());
    Assert.assertEquals(3, docs.list().length);
    Assert.assertEquals(1, downloads.list().length);
    Assert.assertEquals(2, m.bin(m.root).list().length);
  }

  @Test
  public void duplicateScanSkipsBinAndDoesNotTruncate() throws Exception {
    Main m = start();
    File bin = m.bin(m.root);
    bin.mkdir();
    java.nio.file.Files.writeString(new File(bin, "removed").toPath(), "xyz");
    for (int i = 0; i < 160; i++)
      java.nio.file.Files.writeString(new File(m.root, "item" + i).toPath(), "xyz");
    java.nio.file.Files.writeString(new File(m.root, "different").toPath(), "abc");
    DuplicateScan result = new DuplicateScan();
    result.scan(m.root, true, text -> {});
    Assert.assertEquals(1, result.groups.size());
    Assert.assertEquals(160, result.groups.get(0).files.size());
  }

  @Test
  public void indexedSearchFiltersAndCleaner() throws Exception {
    Main m = start();
    File download = new File(m.root, "Download");
    download.mkdirs();
    File old = new File(download, "April invoice.PDF");
    java.nio.file.Files.writeString(old.toPath(), "old");
    old.setLastModified(System.currentTimeMillis() - 100 * SearchIndex.DAY);
    new File(m.root, "invoice.pdf").createNewFile();
    new File(m.root, ".hidden.apk").createNewFile();
    try (RandomAccessFile f = new RandomAccessFile(new File(m.root, "installer.apk"), "rw")) {
      f.setLength(110000000);
    }
    HomeIndex.Result r = HomeIndex.collect(m.root, false);
    Assert.assertArrayEquals(new int[] {0, 1, 1, 1, 1}, r.index.counts);
    File cache = new File(m.getCacheDir(), "test-index");
    r.index.save(cache, m.root, false, false);
    Assert.assertNull(SearchIndex.read(cache, m.root, true));
    SearchIndex index = SearchIndex.read(cache, m.root, false).index;
    java.util.List<File> out = new java.util.ArrayList<>();
    index.search(
        m.root,
        m.root,
        true,
        "invoice ext:pdf in:down",
        1 << 3,
        0,
        0,
        0,
        out,
        new java.util.HashMap<>(),
        new java.util.HashSet<>(),
        0);
    Assert.assertEquals(java.util.List.of(old), out);
    out.clear();
    index.search(
        m.root,
        m.root,
        true,
        "invoice",
        0,
        0,
        7,
        0,
        out,
        new java.util.HashMap<>(),
        new java.util.HashSet<>(),
        0);
    Assert.assertEquals(1, out.size());
    m.homeIndex.invalidate();
    m.tools.insights();
    waitFor(m, "Old downloads");
    click(m, "Old downloads");
    for (int i = 0; i < 100 && m.listView == null; i++) {
      idle();
      Thread.sleep(20);
    }
    Assert.assertEquals(1, m.listView.getCount());
    Assert.assertEquals(old, m.listView.getItemAtPosition(0));
    Assert.assertTrue(old.setLastModified(System.currentTimeMillis()));
    m.startDeletion(java.util.List.of(old), false, false);
    waitJob(m);
    Assert.assertTrue(old.isFile());
  }

  @Test
  public void similarPhotosStartUnselectedAndGuarded() throws Exception {
    Main m = start();
    int n = 0;
    for (int color : new int[] {Color.RED, Color.rgb(248, 5, 3), Color.BLUE}) {
      Bitmap b = Bitmap.createBitmap(100, 80, Bitmap.Config.ARGB_8888);
      b.eraseColor(color);
      try (FileOutputStream os = new FileOutputStream(new File(m.root, "photo" + (++n) + ".png"))) {
        b.compress(Bitmap.CompressFormat.PNG, 100, os);
      }
    }
    Duplicates photos = new Duplicates(m, true, m.root);
    photos.open();
    photos.picker.scan.performClick();
    for (int i = 0; i < 100 && photos.result == null; i++) {
      idle();
      Thread.sleep(20);
    }
    Assert.assertEquals(1, photos.visible.size());
    Assert.assertEquals(2, photos.visible.get(0).files.size());
    Assert.assertTrue(photos.chosen.isEmpty());
    Assert.assertNotNull(action(photos.footer, "Mark extras"));
    DuplicateScan.Copy original = photos.visible.get(0).files.get(0),
        extra = photos.visible.get(0).files.get(1);
    DuplicateScan.Guard guard = new DuplicateScan.Guard(original, extra, true);
    guard.verify();
    java.nio.file.Files.writeString(original.file.toPath(), "changed");
    Assert.assertThrows(IOException.class, guard::verify);
  }

  private View pickerLabel(View v, String label) {
    if (v instanceof android.widget.TextView && label.contentEquals(((android.widget.TextView) v).getText())) return v;
    if (v instanceof ViewGroup) {
      ViewGroup group = (ViewGroup) v;
      for (int i = 0; i < group.getChildCount(); i++) {
        View child = pickerLabel(group.getChildAt(i), label);
        if (child != null) return child;
      }
    }
    return null;
  }

  private void awaitRows(android.widget.ListView list, int count) throws Exception {
    for (int n = 0; n < 100 && list.getCount() != count; n++) {
      Thread.sleep(10);
      idle();
    }
    Assert.assertEquals(count, list.getCount());
  }

  @Test
  public void filePickerConnectedSelectionAndRevocation() throws Exception {
    Main m = start();
    Robolectric.setupContentProvider(TestCloud.class, "test.picker");
    var tree = android.provider.DocumentsContract.buildTreeDocumentUri("test.picker", "root");
    var resolver = m.getContentResolver();
    resolver.takePersistableUriPermission(tree, 1);
    m.prefs.edit().putString("shortcutName:tree:" + tree, "Trip files").commit();
    var intent = new android.content.Intent(android.content.Intent.ACTION_GET_CONTENT)
        .setType("*/*").putExtra(android.content.Intent.EXTRA_ALLOW_MULTIPLE, true);
    var ctrl = Robolectric.buildActivity(FilePickerActivity.class, intent).setup();
    var activity = ctrl.get();
    View decor = activity.getWindow().getDecorView();
    pickerLabel(decor, "Trip files").performClick();
    var list = findListView(decor);
    awaitRows(list, 2);
    list.performItemClick(null, 1, 1);
    list.performItemClick(null, 0, 0);
    awaitRows(list, 1);
    list.performItemClick(null, 0, 0);
    activity.onBackPressed();
    awaitRows(list, 2);
    action(decor, "Done (2)").performClick();
    var result = Shadows.shadowOf(activity).getResultIntent();
    Assert.assertEquals(2, result.getClipData().getItemCount());
    var uri = result.getData();
    Assert.assertEquals("in.sawaransh.lilacfiles.read", uri.getAuthority());
    Assert.assertEquals("application/pdf", resolver.getType(uri));
    Assert.assertEquals("text/plain", resolver.getType(result.getClipData().getItemAt(1).getUri()));
    try (var c = resolver.query(uri, null, null, null, null)) {
      Assert.assertTrue(c.moveToNext());
      Assert.assertEquals("Itinerary.pdf", c.getString(0));
      Assert.assertEquals(12300, c.getLong(1));
    }
    try (var fd = resolver.openFileDescriptor(uri, "r")) {
      Assert.assertNotNull(fd);
    }
    Assert.assertThrows(java.io.FileNotFoundException.class, () -> resolver.openFileDescriptor(uri, "rw"));
    var doc = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, "root");
    var share = ConnectedTree.share(m, doc, false);
    var id = android.provider.DocumentsContract.getTreeDocumentId(share);
    var linked = new ConnectedTree(m);
    try (var rows = linked.query(id, new android.database.MatrixCursor(CloudFolder.COLUMNS), true)) {
      Assert.assertTrue(rows.moveToFirst());
      Assert.assertTrue(linked.contains(id, rows.getString(0)));
      Assert.assertFalse(linked.contains(id, "primary:Download"));
    }
    resolver.releasePersistableUriPermission(tree, 1);
    Assert.assertNull(resolver.getType(uri));
    Assert.assertThrows(java.io.FileNotFoundException.class, () -> linked.open(id, "r", null));
    ctrl.pause().stop().destroy();
  }

  @Test
  public void filePickerConnectedCreate() throws Exception {
    Main m = start();
    Robolectric.setupContentProvider(TestCloud.class, "test.create");
    var tree = android.provider.DocumentsContract.buildTreeDocumentUri("test.create", "root");
    m.getContentResolver().takePersistableUriPermission(tree, 3);
    m.prefs.edit().putString("tree:" + tree, "Writable").commit();
    var intent = new android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT)
        .setType("text/plain").putExtra(android.content.Intent.EXTRA_TITLE, "note.txt");
    var ctrl = Robolectric.buildActivity(FilePickerActivity.class, intent).setup();
    var activity = ctrl.get();
    View decor = activity.getWindow().getDecorView();
    pickerLabel(decor, "Writable").performClick();
    awaitRows(findListView(decor), 2);
    action(decor, "Save").performClick();
    for (int i = 0; i < 100 && !activity.isFinishing(); i++) {
      Thread.sleep(10);
      idle();
    }
    var result = Shadows.shadowOf(activity).getResultIntent();
    Assert.assertNotNull(result);
    Assert.assertEquals(3, result.getFlags() & 3);
    try (var fd = m.getContentResolver().openFileDescriptor(result.getData(), "rw")) {
      Assert.assertNotNull(fd);
    }
    ctrl.pause().stop().destroy();
  }

  public static final class TestCloud extends android.content.ContentProvider {
    public android.os.ParcelFileDescriptor openFile(android.net.Uri uri, String mode)
        throws java.io.FileNotFoundException {
      return android.os.ParcelFileDescriptor.open(new File(getContext().getCacheDir(), "sample"),
          android.os.ParcelFileDescriptor.MODE_CREATE | android.os.ParcelFileDescriptor.parseMode(mode));
    }

    public android.os.Bundle call(String method, String arg, android.os.Bundle extras) {
      if (!"android:createDocument".equals(method)) return null;
      android.os.Bundle out = new android.os.Bundle();
      android.net.Uri parent = extras.getParcelable("uri");
      out.putParcelable("uri", android.provider.DocumentsContract.buildDocumentUriUsingTree(parent, "created"));
      return out;
    }

    public boolean onCreate() {
      return true;
    }

    public String getType(android.net.Uri u) {
      return "text/plain";
    }

    public android.net.Uri insert(android.net.Uri u, android.content.ContentValues v) {
      return null;
    }

    public int update(android.net.Uri u, android.content.ContentValues v, String s, String[] a) {
      return 0;
    }

    public int delete(android.net.Uri u, String s, String[] a) {
      return 0;
    }

    public android.database.Cursor query(
        android.net.Uri uri, String[] cols, String selection, String[] args, String order) {
      android.database.MatrixCursor c = new android.database.MatrixCursor(CloudFolder.COLUMNS);
      String id = android.provider.DocumentsContract.getDocumentId(uri);
      String dir = android.provider.DocumentsContract.Document.MIME_TYPE_DIR;
      if ("children".equals(uri.getLastPathSegment())) {
        if (id.equals("long-list")) {
          for (int n = 100; n < 260; n++)
            c.addRow(new Object[] {"file" + n, "Note " + n + ".txt", "text/plain", 80, 0, 0});
        } else if (id.equals("root")) {
          c.addRow(new Object[] {"file", "Itinerary.pdf", "application/pdf", 12300, 0, 0});
          c.addRow(new Object[] {"nested", "Receipts", dir, null, 0, 0});
        } else c.addRow(new Object[] {"bill", "Train ticket.txt", "text/plain", 95, 0, 0});
      } else
        c.addRow(new Object[] {id, id.equals("root") ? "Road trip" : "Receipts", dir, null, 0, 0});
      return c;
    }
  }

  @Test
  public void folderSortPortrait() throws Exception {
    checkFolderSort();
  }

  @Test
  @Config(qualifiers = "w800dp-h412dp-land-420dpi", sdk = 37)
  public void folderSortLandscape() throws Exception {
    checkFolderSort();
  }

  void checkFolderSort() throws Exception {
    Main m = start();
    Robolectric.setupContentProvider(TestCloud.class, "test.sort");
    m.providers.browse(
        android.provider.DocumentsContract.buildTreeDocumentUri("test.sort", "root"));
    CloudFolder f = m.providers.current;
    f.job.get(5, TimeUnit.SECONDS);
    idle();
    CloudFolder.Doc small = new CloudFolder.Doc("small", "Trip.txt");
    small.size = 3;
    f.entries.add(small);
    f.entries.add(new CloudFolder.Doc("unknown", "List.csv"));
    f.search.setText("i");
    click(m, "Sort");
    idle();
    View panel = f.sortDialog.getWindow().getDecorView();
    action(panel, "Size").performClick();
    action(panel, "Ascending").performClick();
    action(panel, "Apply").performClick();
    idle();
    Assert.assertSame(f.dialog, m.dialog);
    Assert.assertEquals("i", f.search.getText().toString());
    Assert.assertEquals("Receipts", f.visible.get(0).name);
    Assert.assertSame(small, f.visible.get(1));
    Assert.assertEquals("List.csv", f.visible.get(3).name);
    Assert.assertEquals(6, new CloudFolder(m, f.tree).sort);
    Assert.assertTrue(f.status.getText().toString().contains("Smallest first"));
    click(m, "Sort");
    idle();
    panel = f.sortDialog.getWindow().getDecorView();
    Assert.assertTrue(action(panel, "Size").isSelected());
    action(panel, "Type").performClick();
    action(panel, "Descending").performClick();
    action(panel, "Apply").performClick();
    idle();
    Assert.assertSame(small, f.visible.get(1));
    Assert.assertEquals(7, f.sort);
    click(m, "Sort");
    idle();
    action(f.sortDialog.getWindow().getDecorView(), "Name").performClick();
    f.sortDialog.cancel();
    idle();
    Assert.assertEquals(7, f.sort);
    m.close();
  }

  @Test
  public void refreshKeepsConnectedFolderPosition() throws Exception {
    Main m = start();
    Robolectric.setupContentProvider(TestCloud.class, "test.scroll");
    m.providers.browse(
        android.provider.DocumentsContract.buildTreeDocumentUri("test.scroll", "long-list"));
    CloudFolder folder = m.providers.current;
    folder.job.get(5, TimeUnit.SECONDS);
    idle();
    Assert.assertEquals(160, folder.getCount());
    folder.grid.setSelectionFromTop(42, -17);
    idle();
    Assert.assertEquals(42, folder.grid.getFirstVisiblePosition());
    click(m, "Refresh");
    folder.job.get(5, TimeUnit.SECONDS);
    idle();
    Assert.assertEquals(42, folder.grid.getFirstVisiblePosition());
    Assert.assertEquals(-17, folder.grid.getChildAt(0).getTop());
  }

  @Test
  @Config(qualifiers = "w800dp-h412dp-land-420dpi", sdk = 37)
  public void connectedFolderOrderSurvivesRestart() throws Exception {
    Main m = start();
    Robolectric.setupContentProvider(TestCloud.class, "test.order");
    m.prefs.edit().putBoolean("sideExpanded", false).apply();
    for (int i = 0; i < 3; i++) {
      android.net.Uri uri =
          android.provider.DocumentsContract.buildTreeDocumentUri("test.order", "dir" + i);
      m.getContentResolver()
          .takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
      m.providers.remember(uri, "Folder " + i);
    }
    m.side.bind();
    idle();
    var grants = FolderOrder.grants(m);
    Assert.assertEquals(3, grants.size());
    String title = m.providers.title(grants.get(0).getUri());
    View row = action(m.side.links, title);
    Assert.assertNotNull(row);
    dragShortcut(row, 0, false);
    Assert.assertNotNull(m.dialog);
    Assert.assertTrue(action(m.side.links, title).isSelected());
    Assert.assertNull(action(m.side.links, "Home"));
    Assert.assertNotNull(action(m.dialog.getWindow().getDecorView(), "Save"));
    m.close();
    idle();
    Assert.assertFalse(action(m.side.links, title).isSelected());
    m.prefs.edit().putBoolean("sideExpanded", false).apply();
    m.side.bind();
    idle();
    row = action(m.side.links, title);
    View homeBeforeDrag = m.homeScroll;
    dragShortcut(row, 2, false);
    Assert.assertSame(homeBeforeDrag, m.homeScroll);
    Assert.assertTrue(m.side.expanded());
    Assert.assertNull(m.dialog);
    Assert.assertEquals(grants.get(0).getUri(), FolderOrder.grants(m).get(2).getUri());
    m = launchAgain();
    idle();
    row = action(m.side.links, title);
    Assert.assertTrue(
        row.getTop() > action(m.side.links, m.providers.title(grants.get(1).getUri())).getTop());
    dragShortcut(row, -1, true);
    Assert.assertEquals(grants.get(0).getUri(), FolderOrder.grants(m).get(2).getUri());
    m.navx.drawer();
    idle();
    row = action(m.dialog.getWindow().getDecorView(), title);
    dragShortcut(row, -2, false);
    Assert.assertEquals(grants.get(0).getUri(), FolderOrder.grants(m).get(0).getUri());
    Assert.assertTrue(m.dialog.isShowing());
    m.close();
    idle();
    m.providers.browse(grants.get(1).getUri());
    CloudFolder loading = m.providers.current;
    loading.switchTo(grants.get(0).getUri());
    loading.switchTo(grants.get(1).getUri());
    loading.job.get(5, TimeUnit.SECONDS);
    idle();
    View decor = m.dialog.getWindow().getDecorView();
    row = action(decor, title);
    Assert.assertNotNull(row);
    ViewGroup links = (ViewGroup) row.getParent();
    View active = links.getChildAt(links.indexOfChild(row) + 1);
    Assert.assertTrue(active.isSelected());
    CloudFolder folder = m.providers.current;
    folder.search.setText("ticket");
    var originalJob = folder.job;
    dragShortcut(row, 0, false);
    Assert.assertSame(folder.dialog, m.dialog);
    Assert.assertTrue(row.isSelected());
    Assert.assertFalse(active.isSelected());
    Assert.assertTrue(folder.editor.isShowing());
    folder.editor.cancel();
    idle();
    Assert.assertNull(folder.editor);
    Assert.assertSame(folder.dialog, m.dialog);
    Assert.assertSame(originalJob, folder.job);
    Assert.assertTrue(active.isSelected());
    Assert.assertEquals("ticket", folder.search.getText().toString());
    active.performClick();
    Assert.assertSame(originalJob, folder.job);
    dragShortcut(row, 0, false);
    View editor = folder.editor.getWindow().getDecorView();
    action(editor, "Terminal icon").performClick();
    action(editor, "Save").performClick();
    idle();
    Assert.assertSame(folder.dialog, m.dialog);
    Assert.assertSame(originalJob, folder.job);
    Assert.assertTrue(active.isSelected());
    Assert.assertEquals("ticket", folder.search.getText().toString());
    Assert.assertNull(folder.editor);
    row.performClick();
    Assert.assertSame(folder.dialog, m.dialog);
    Assert.assertTrue(row.isSelected());
    Assert.assertEquals(1, folder.visible.size());
    folder.job.get(5, TimeUnit.SECONDS);
    idle();
    Assert.assertEquals(grants.get(0).getUri(), folder.tree);
    Assert.assertSame(folder.dialog, m.dialog);
    Assert.assertSame(links, folder.panel.links);
    Assert.assertTrue(folder.grid.isEnabled());
    Assert.assertEquals("", folder.search.getText().toString());
    active.performClick();
    row.performClick();
    idle();
    Assert.assertEquals(grants.get(0).getUri(), folder.tree);
    Assert.assertTrue(row.isSelected());
    Assert.assertFalse(active.isSelected());
    m.close();
  }

  void dragShortcut(View row, int steps, boolean cancel) {
    long now = SystemClock.uptimeMillis();
    Assert.assertTrue(row.getHeight() > 0);
    row.dispatchTouchEvent(MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 20, 20, 0));
    Shadows.shadowOf(Looper.getMainLooper())
        .idleFor(ViewConfiguration.getLongPressTimeout() + 150, TimeUnit.MILLISECONDS);
    Assert.assertTrue(row.isSelected());
    ViewGroup siblings = (ViewGroup) row.getParent();
    for (int i = 0; i < siblings.getChildCount(); i++) {
      View sibling = siblings.getChildAt(i);
      if (sibling != row) Assert.assertFalse(sibling.isSelected());
    }
    float y = 20 + steps * row.getHeight();
    row.dispatchTouchEvent(MotionEvent.obtain(now, now + 800, MotionEvent.ACTION_MOVE, 20, y, 0));
    row.dispatchTouchEvent(
        MotionEvent.obtain(
            now, now + 820, cancel ? MotionEvent.ACTION_CANCEL : MotionEvent.ACTION_UP, 20, y, 0));
    idle();
  }

  @Test
  @Config(qualifiers = "w800dp-h412dp-land-420dpi", sdk = 37)
  public void mixedStorageDragLandscape() throws Exception {
    checkMixedStorageOrder();
  }

  @Test
  public void mixedStorageDragPortrait() throws Exception {
    checkMixedStorageOrder();
  }

  void checkMixedStorageOrder() throws Exception {
    Main m = start();
    File sd = java.nio.file.Files.createTempDirectory("card").toFile().getCanonicalFile();
    File usb = java.nio.file.Files.createTempDirectory("usb").toFile().getCanonicalFile();
    try {
      Volumes.Drive card = new Volumes.Drive(sd, "sd-id", "Card", false);
      Volumes.Drive stick = new Volumes.Drive(usb, "usb-id", "USB", false);
      var mounted = new java.util.LinkedHashMap<File, Volumes.Drive>();
      mounted.put(sd, card);
      mounted.put(usb, stick);
      android.net.Uri termux =
          android.provider.DocumentsContract.buildTreeDocumentUri("com.termux.documents", "home");
      m.getContentResolver()
          .takePersistableUriPermission(
              termux, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
      m.providers.remember(termux, "Termux");
      m.volumes.replace(mounted);
      m.providers.locations();
      click(m, "Pin Card");
      click(m, "Pin USB");
      idle();
      View sheet = m.dialog.getWindow().getDecorView();
      dragShortcut(action(sheet, "USB"), 1, false);
      Assert.assertTrue(action(sheet, "Card").getTop() < action(sheet, "Termux").getTop());
      Assert.assertTrue(action(sheet, "Termux").getTop() < action(sheet, "USB").getTop());
      Assert.assertNotNull(action(sheet, "Unpin USB"));
      dragShortcut(action(sheet, "Termux"), -1, true);
      Assert.assertEquals("drive:sd-id", FolderOrder.sources(m).get(0).key);
      m.volumes.replace(java.util.Map.of(sd, card));
      idle();
      sheet = m.dialog.getWindow().getDecorView();
      Assert.assertTrue(action(sheet, "Termux").getTop() < action(sheet, "USB").getTop());
      dragShortcut(action(sheet, "USB"), -2, false);
      m.close();
      m = launchAgain();
      m.volumes.replace(mounted);
      View shortcuts;
      if (m.side.wide()) {
        m.side.bind();
        shortcuts = m.side.links;
      } else {
        m.navx.drawer();
        shortcuts = m.dialog.getWindow().getDecorView();
      }
      idle();
      Assert.assertTrue(action(shortcuts, "USB").getTop() < action(shortcuts, "Card").getTop());
      dragShortcut(action(shortcuts, "Card"), 1, false);
      m.providers.locations();
      idle();
      sheet = m.dialog.getWindow().getDecorView();
      Assert.assertTrue(action(sheet, "USB").getTop() < action(sheet, "Termux").getTop());
      Assert.assertTrue(action(sheet, "Termux").getTop() < action(sheet, "Card").getTop());
    } finally {
      m.close();
      m.volumes.replace(java.util.Map.of());
      Disk.erase(sd);
      Disk.erase(usb);
    }
  }

  @Test
  public void shortcutNamesAndIconsDoNotChangeStorage() throws Exception {
    Main m = start();
    File card = java.nio.file.Files.createTempDirectory("volume").toFile().getCanonicalFile();
    try {
      Volumes.Drive d = new Volumes.Drive(card, "disk-test", "External", false);
      m.volumes.replace(java.util.Map.of(card, d));
      m.providers.locations();
      click(m, "Pin External");
      click(m, "Edit shortcut for External");
      editShortcut(m, "SanDisk", "USB icon");
      Shortcut drive = Shortcut.drive(m, d);
      Assert.assertEquals("SanDisk", drive.name());
      Assert.assertEquals(R.drawable.ic_usb, drive.icon());
      Assert.assertEquals("External", m.title(card));
      Assert.assertTrue(card.isDirectory());
      m.volumes.replace(java.util.Map.of());
      Assert.assertEquals("SanDisk", Shortcut.drive(m, m.volumes.shortcuts().get(0)).name());
      m.volumes.replace(java.util.Map.of(card, d));
      click(m, "Edit shortcut for SanDisk");
      click(m, "Reset");
      click(m, "Save");
      Assert.assertEquals("External", drive.name());
      Assert.assertEquals(R.drawable.ic_hard_drive, drive.icon());
    } finally {
      m.close();
      m.volumes.replace(java.util.Map.of());
      Disk.erase(card);
    }
    android.net.Uri tree =
        android.provider.DocumentsContract.buildTreeDocumentUri("test.cloud", "root");
    m.providers.remember(tree, "home");
    Shortcut.connected(m, tree).edit(false);
    editShortcut(m, "Termux", "Terminal icon");
    m.providers.remember(tree, "renamed by provider");
    Shortcut connected = Shortcut.connected(m, tree);
    Assert.assertEquals("Termux", connected.name());
    Assert.assertEquals(R.drawable.ic_terminal, connected.icon());
    Assert.assertEquals("renamed by provider", m.providers.title(tree));
    File work = new File(m.root, "work");
    Assert.assertTrue(work.mkdir());
    m.star(java.util.List.of(work));
    m.menu(work);
    click(m, "Edit shortcut");
    editShortcut(m, "Projects", "Folder icon");
    Assert.assertTrue(work.isDirectory());
    Assert.assertEquals("Projects", Shortcut.bookmark(m, work).name());
    File moved = new File(m.root, "archive");
    m.relink(work, moved);
    Assert.assertEquals("Projects", Shortcut.bookmark(m, moved).name());
    Assert.assertEquals("work", Shortcut.bookmark(m, work).name());
  }

  void editShortcut(Main m, String name, String symbol) throws Exception {
    waitFor(m, symbol);
    java.util.ArrayList<View> found = new java.util.ArrayList<>();
    m.dialog
        .getWindow()
        .getDecorView()
        .findViewsWithText(found, "Shortcut name", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
    ((android.widget.EditText) found.get(0)).setText(name);
    click(m, symbol);
    click(m, "Save");
    idle();
  }

  @Test
  public void connectedFolderNavigation() throws Exception {
    Main m = start();
    Robolectric.setupContentProvider(TestCloud.class, "test.cloud");
    android.net.Uri tree =
        android.provider.DocumentsContract.buildTreeDocumentUri("test.cloud", "root");
    m.providers.browse(tree);
    CloudFolder f = m.providers.current;
    f.job.get(5, TimeUnit.SECONDS);
    idle();
    Assert.assertEquals("Road trip", m.providers.title(tree));
    Assert.assertEquals(2, f.getCount());
    Assert.assertTrue(f.getItem(0).folder());
    f.search.setText("pdf");
    Assert.assertEquals(1, f.getCount());
    f.back();
    f.enter(f.getItem(0));
    f.job.get(5, TimeUnit.SECONDS);
    idle();
    Assert.assertEquals("Train ticket.txt", f.getItem(0).name);
    Bundle saved = new Bundle();
    f.save(saved);
    m.close();
    f = m.providers.current = new CloudFolder(m, tree);
    f.restore(saved);
    f.job.get(5, TimeUnit.SECONDS);
    idle();
    Assert.assertEquals("Train ticket.txt", f.getItem(0).name);
    f.back();
    f.job.get(5, TimeUnit.SECONDS);
    idle();
    Assert.assertEquals(2, f.getCount());
    Assert.assertSame(f.dialog, m.dialog);
    View v = f.dialog.getWindow().getDecorView();
    Bitmap image = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888);
    v.draw(new Canvas(image));
    try (FileOutputStream out = new FileOutputStream("connected.png")) {
      image.compress(Bitmap.CompressFormat.PNG, 100, out);
    }
  }

  void captureWindow(View view, String output) throws Exception {
    idle();
    Bitmap image = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
    view.draw(new Canvas(image));
    try (FileOutputStream out = new FileOutputStream(output + ".png")) {
      image.compress(Bitmap.CompressFormat.PNG, 100, out);
    }
  }

  @Test
  public void earlyPairsAreVerifiedAndReviewStaysStable() throws Exception {
    Main m = start();
    for (int i = 1; i <= 4; i++) {
      Bitmap b = Bitmap.createBitmap(300, 220, Bitmap.Config.ARGB_8888);
      Canvas canvas = new Canvas(b);
      canvas.drawColor(Color.rgb(211, 191, 246));
      Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
      ink.setColor(Color.rgb(255, 229, 175));
      canvas.drawCircle(209, 83, 36, ink);
      ink.setColor(Color.rgb(111, 85, 151));
      canvas.drawCircle(76, 289, 187, ink);
      ink.setColor(Color.rgb(62, 51, 102));
      canvas.drawCircle(271, 304, 160 + i, ink);
      try (FileOutputStream out = new FileOutputStream(new File(m.root, "Sunset " + i + ".png"))) {
        b.compress(Bitmap.CompressFormat.PNG, 100, out);
      }
    }
    DuplicateScan scan = new DuplicateScan();
    scan.similar = true;
    java.util.List<DuplicateScan.Match> pairs = new java.util.ArrayList<>();
    scan.publish =
        batch -> {
          if (pairs.isEmpty()) Assert.assertEquals(2, scan.count);
          for (DuplicateScan.Match pair : batch) {
            Assert.assertNotNull(pair.anchor.hash);
            Assert.assertNotNull(pair.next.hash);
          }
          pairs.addAll(batch);
        };
    scan.scan(m.root, false, text -> {});
    Assert.assertEquals(3, pairs.size());
    Duplicates ui = new Duplicates(m, true, m.root);
    ui.open();
    ui.picker.scan.performClick();
    ui.generation++;
    ui.job.cancel(true);
    ui.incoming.add(pairs.get(0));
    ui.applyMatches();
    Assert.assertEquals(1, ui.visible.size());
    DuplicateScan.Copy first = pairs.get(0).anchor;
    ui.toggle(first);
    ui.toggle(pairs.get(0).next);
    Assert.assertEquals(1, ui.chosen.size());
    ui.preview(first);
    for (int n = 0; n < 60 && ui.preview.controls.getChildCount() == 0; n++) {
      idle();
      Thread.sleep(15);
    }
    Assert.assertNotNull(action(ui.preview.controls, "Next photo"));
    ui.preview.view.next.run();
    Assert.assertEquals(1, ui.preview.index);
    ui.preview.dialog.dismiss();
    idle();
    click(m, "Review · 1 · " + m.size(first.size));
    ui.incoming.add(pairs.get(1));
    ui.applyMatches();
    Assert.assertEquals(2, ui.visible.get(0).files.size());
    click(m, "Move to bin · 1 · " + m.size(first.size));
    waitJob(m);
    Assert.assertFalse(first.file.exists());
    Assert.assertSame(ui.dialog, m.dialog);
    Assert.assertSame(ui.overlay, m.banner.getParent());
    Assert.assertTrue(ui.scanning);
    Assert.assertEquals(2, ui.visible.get(0).files.size());
    Assert.assertFalse(ui.visible.get(0).files.contains(first));
    ui.incoming.add(pairs.get(2));
    ui.finishScan("Scan complete · 4 photos checked");
    Assert.assertEquals(3, ui.visible.get(0).files.size());
    Assert.assertTrue(ui.chosen.isEmpty());
    m.banner.collapse();
    idle();
    captureWindow(ui.dialog.getWindow().getDecorView(), "similar14");
  }

  @Test
  public void batchBannerAndGridReflow() throws Exception {
    Main m = start();
    for (int i = 0; i < 28; i++) new File(m.root, "Document " + i + ".pdf").createNewFile();
    m.grid = true;
    m.go(1);
    snap(m, "grid14");
    android.widget.GridView g = m.listView;
    int epoch = m.epoch;
    m.gridMotion.resize(g, 4, 4, 0);
    idle();
    Assert.assertEquals(4, g.getNumColumns());
    Assert.assertEquals(epoch, m.epoch);
    Assert.assertSame(g, m.listView);
    java.util.List<File> files = new java.util.ArrayList<>();
    for (int i = 0; i < 12; i++) files.add((File) g.getItemAtPosition(i));
    CountDownLatch block = new CountDownLatch(1);
    Main.writes.submit(() -> block.await(8, TimeUnit.SECONDS));
    try {
      m.startDeletion(files, false, false);
      m.deletion.progress(5);
      idle();
      Assert.assertEquals("5 / 12", m.banner.count.getText().toString());
      Assert.assertEquals(5, m.banner.bar.getProgress());
      Assert.assertEquals(12, m.banner.bar.getMax());
      Assert.assertFalse(m.banner.bar.isIndeterminate());
      captureWindow(m.getWindow().getDecorView(), "batch14");
    } finally {
      block.countDown();
    }
    waitJob(m);
    Assert.assertEquals("12 / 12", m.banner.count.getText().toString());
    Assert.assertEquals(16, g.getCount());
    Assert.assertSame(g, m.listView);
    Assert.assertEquals(epoch, m.epoch);
  }

  @Test
  public void galleryRotationSnapsAndRequiresConfirmation() throws Exception {
    Assert.assertEquals(2f, PhotoSurface.angleDelta(179, -179), .001);
    Assert.assertEquals(-2f, PhotoSurface.angleDelta(-179, 179), .001);
    Assert.assertEquals(7, PhotoRotation.orientation(2, 1));
    Assert.assertEquals(1, PhotoRotation.orientation(6, -1));
    for (int i = 1; i <= 8; i++)
      Assert.assertEquals(i, PhotoRotation.orientation(PhotoRotation.orientation(i, 1), -1));
    Main m = start();
    File file = new File(m.root, "Turn.png");
    try (FileOutputStream out = new FileOutputStream(file)) {
      Bitmap.createBitmap(120, 60, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, out);
    }
    byte[] before = java.nio.file.Files.readAllBytes(file.toPath());
    m.open(file);
    awaitPreview(m);
    MediaStage stage = (MediaStage) m.dialog;
    float x = stage.root.getWidth() / 2f, y = stage.root.getHeight() / 2f;
    pinch(stage, x, y, 250, 310);
    Assert.assertNull(stage.menu);
    Assert.assertEquals(0, stage.photo.turn);
    pinch(stage, x, y, 250, 250, true);
    Assert.assertEquals(1, stage.photo.turn);
    Assert.assertNotNull(stage.menu);
    stage.back();
    idle();
    Assert.assertEquals(0, stage.photo.turn);
    Assert.assertArrayEquals(before, java.nio.file.Files.readAllBytes(file.toPath()));
    pinch(stage, x, y, 250, 250, true);
    action(stage.menu, "Save").performClick();
    for (int i = 0; i < 80 && stage.photo.saving; i++) {
      Thread.sleep(20);
      idle();
    }
    Assert.assertTrue(stage.photo.changed);
    Assert.assertEquals(0, stage.photo.turn);
    Assert.assertEquals(60, PhotoRotation.decode(file, 256).getWidth());
    m.close();
  }

  void pinch(Window.Callback m, float x, float y, float start, float end) {
    pinch(m, x, y, start, end, false);
  }

  void pinch(Window.Callback m, float x, float y, float start, float end, boolean twist) {
    long now = SystemClock.uptimeMillis();
    MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[2];
    MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[2];
    for (int i = 0; i < 2; i++) {
      props[i] = new MotionEvent.PointerProperties();
      props[i].id = i;
      props[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
      coords[i] = new MotionEvent.PointerCoords();
      coords[i].y = y;
      coords[i].pressure = 1;
    }
    int[] actions = {
      MotionEvent.ACTION_DOWN,
      MotionEvent.ACTION_POINTER_DOWN | 256,
      MotionEvent.ACTION_MOVE,
      MotionEvent.ACTION_POINTER_UP | 256,
      MotionEvent.ACTION_UP
    };
    for (int i = 0; i < actions.length; i++) {
      float span = i < 2 ? start : end;
      coords[0].x = x - span / 2;
      coords[1].x = x + span / 2;
      if (twist && i >= 2) {
        coords[0].x = coords[1].x = x;
        coords[0].y = y - span / 2;
        coords[1].y = y + span / 2;
      }
      MotionEvent event =
          MotionEvent.obtain(
              now,
              now + i * 28,
              actions[i],
              i == 0 || i == 4 ? 1 : 2,
              props,
              coords,
              0,
              0,
              1,
              1,
              0,
              0,
              InputDevice.SOURCE_TOUCHSCREEN,
              0);
      m.dispatchTouchEvent(event);
      event.recycle();
    }
    idle();
  }

  @Test
  public void termuxSharesFolderColumnsAndPinch() throws Exception {
    Main m = start();
    m.prefs.edit().putBoolean("grid", true).putInt("fileColumns", 3).apply();
    Robolectric.setupContentProvider(TestCloud.class, "com.termux.documents");
    m.providers.browse(android.provider.DocumentsContract.buildTreeDocumentUri(
        "com.termux.documents", "long-list"));
    CloudFolder f = m.providers.current;
    f.job.get(5, TimeUnit.SECONDS);
    idle();
    Assert.assertEquals(3, f.grid.getNumColumns());
    View item = f.grid.getChildAt(1);
    int[] pos = new int[2];
    item.getLocationOnScreen(pos);
    float x = pos[0] + item.getWidth()/2f, y = pos[1] + item.getHeight()/2f;
    pinch(f.dialog, x, y, m.dp(160), m.dp(114));
    Assert.assertEquals(4, f.grid.getNumColumns());
    Assert.assertEquals(4, m.gridMotion.columns(m.side.contentWidth()));
    Assert.assertEquals(4, m.prefs.getInt("fileColumns", 0));
    Assert.assertSame(f.dialog, m.dialog);
    Assert.assertEquals(1, f.path.size());
    m.prefs.edit().putBoolean("pinchGrid", false).apply();
    pinch(f.dialog, x, y, m.dp(114), m.dp(160));
    Assert.assertEquals(4, f.grid.getNumColumns());
  }

  @Test
  public void fileTypeSymbols() {
    String[][] groups = {
      {"notes.TXT", "server.log"},
      {"index.html", "style.CSS", "readme.md"},
      {"main.py", "run.sh", "Test.kt"},
      {"report.docx", "sheet.ods"},
      {"sample.conf", "package.json", ".bashrc", "AUTOSAVE"}
    };
    java.util.Set<Integer> icons = new java.util.HashSet<>();
    for (String[] group : groups) {
      int icon = FileIcons.symbol(new File(group[0]), 0);
      Assert.assertNotEquals(0, icon);
      Assert.assertTrue(icons.add(icon));
      for (String file : group) Assert.assertEquals(icon, FileIcons.symbol(new File(file), 0));
    }
    Assert.assertEquals(
        R.drawable.ic_picture_as_pdf_fill, FileIcons.symbol(new File("report.pdf"), 0));
    Assert.assertEquals(R.drawable.ic_android, FileIcons.symbol(new File("test.APK"), 0));
  }

  @Test
  public void archiveIconIsBoundToItsOwnFile() throws Exception {
    Main m = start();
    Assert.assertEquals(R.drawable.ic_android, m.symbols[5]);
    File app = new File(m.root, "sample.apk");
    Assert.assertTrue(app.createNewFile());
    android.content.pm.PackageInfo info = new android.content.pm.PackageInfo();
    info.packageName = m.getPackageName();
    info.applicationInfo = new android.content.pm.ApplicationInfo(m.getApplicationInfo());
    info.applicationInfo.icon = R.drawable.ic_terminal;
    Shadows.shadowOf(m.getPackageManager()).setPackageArchiveInfo(app.getPath(), info);
    FileCell cell = new FileCell(m, true, false).bind(app);
    m.thumbs.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();
    Assert.assertTrue(cell.image.getDrawable() instanceof android.graphics.drawable.BitmapDrawable);
    File broken = new File(m.root, "broken.apk");
    Assert.assertTrue(broken.createNewFile());
    cell.bind(broken);
    m.thumbs.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();
    Assert.assertNotNull(cell.image.getColorFilter());
    Assert.assertFalse(cell.image.getDrawable() instanceof android.graphics.drawable.BitmapDrawable);
  }

  @Test
  public void albumGridRemembersPinchIndependentlyOfPhotos() throws Exception {
    Main m = start();
    File album = new File(m.root, "DCIM/Camera");
    Assert.assertTrue(album.mkdirs());
    for (int i = 0; i < 12; i++) new File(album, "photo" + i + ".jpg").createNewFile();
    m.category = 0;
    m.prefs.edit().putInt("photoColumns", 2).apply();
    m.go(4);
    snap(m, "albumsBeforePinch");
    View first = m.listView.getChildAt(0);
    int[] pos = new int[2];
    first.getLocationOnScreen(pos);
    int resized = m.listView.getNumColumns() + 1;
    pinch(m, pos[0] + first.getWidth() / 2f, pos[1] + first.getHeight() / 2f,
        m.dp(160), m.dp(114));
    Assert.assertEquals(resized, m.listView.getNumColumns());
    m.openAlbum(album);
    snap(m, "insideResizedAlbum");
    Assert.assertEquals(2, m.listView.getNumColumns());
    m.gridMotion.resize(m.listView, 4, 0, 0);
    m.back();
    snap(m, "albumsAfterPinch");
    Assert.assertEquals(resized, m.listView.getNumColumns());
    m.openAlbum(album);
    snap(m, "photosAfterPinch");
    Assert.assertEquals(4, m.listView.getNumColumns());
  }

  @Test
  public void pinchKeepsGridAndDoesNotOpenFilesOrSwitchSections() throws Exception {
    Main m = start();
    m.prefs.edit().putBoolean("catFolders:0", false).apply();
    for (int i = 0; i < 36; i++) new File(m.root, "image" + i + ".jpg").createNewFile();
    m.category = 0;
    m.go(4);
    snap(m, "pinch14");
    android.widget.GridView grid = m.listView;
    int initial = grid.getNumColumns();
    View center = grid.getChildAt(1);
    int[] pos = new int[2];
    center.getLocationOnScreen(pos);
    float x = pos[0] + center.getWidth() / 2f, y = pos[1] + center.getHeight() / 2f;
    pinch(m, x, y, m.dp(160), m.dp(114));
    Assert.assertEquals(initial + 1, grid.getNumColumns());
    Assert.assertSame(grid, m.listView);
    Assert.assertEquals(4, m.page);
    Assert.assertTrue(m.selected.isEmpty());
    Assert.assertNull(m.dialog);
    Assert.assertEquals(initial + 1, m.prefs.getInt("photoColumns", -1));
    Assert.assertFalse(m.prefs.contains("fileColumns"));
  }

  @Test
  public void renamePreviewAndConflicts() throws Exception {
    Main m = start();
    File a = new File(m.root, "Beach 1.jpg"),
        b = new File(m.root, "Beach 2.jpg"),
        c = new File(m.root, "Summer 001.jpg");
    a.createNewFile();
    b.createNewFile();
    c.createNewFile();
    BatchRename editor = new BatchRename(m, java.util.List.of(a, b));
    Assert.assertThrows(IOException.class, () -> editor.plan(0, "Summer", "1"));
    Assert.assertThrows(IOException.class, () -> editor.plan(1, "2", "1"));
    Assert.assertThrows(IOException.class, () -> editor.plan(2, "../", ""));
    Assert.assertEquals("Trip 2.jpg", editor.plan(1, "Beach", "Trip").get(b).getName());
    Assert.assertEquals("A Beach 1 copy.jpg", editor.plan(2, "A ", " copy").get(a).getName());
    Assert.assertEquals("Travel 013.jpg", editor.plan(0, "Travel", "12").get(b).getName());
    editor.open("Holiday");
    waitFor(m, "Rename");
    captureWindow(m.dialog.getWindow().getDecorView(), "rename15");
    File collision = new File(m.root, "Holiday 002.jpg");
    collision.createNewFile();
    click(m, "Rename");
    waitJob(m);
    Assert.assertTrue(collision.exists() && a.exists() && b.exists());
    Assert.assertFalse(new File(m.root, "Holiday 001.jpg").exists());
  }

  @Test
  public void tagsFolderStyleAndBin() throws Exception {
    Main m = start();
    File dir = new File(m.root, "Sketches");
    dir.mkdirs();
    File f = new File(dir, "Draft.png");
    f.createNewFile();
    m.prefs.edit().putString("tag:" + f, "Sketch").apply();
    m.organize.edit(java.util.List.of(dir, f));
    click(m, "Save tags");
    Assert.assertTrue(m.organize.tags(dir).isEmpty());
    m.organize.apply(java.util.List.of(dir, f), java.util.Map.of("Design review", true));
    Assert.assertEquals(2, m.organize.tags(f).size());
    m.organize.folder(dir);
    click(m, "Rose");
    click(m, "Heart");
    captureWindow(m.dialog.getWindow().getDecorView(), "folder15");
    click(m, "Apply");
    int style = m.prefs.getInt("style:" + dir, 0);
    Assert.assertTrue(style > 0);
    m.organize.library();
    click(m, "Design review  ·  2");
    snap(m, "tagged15");
    Assert.assertEquals(2, m.listView.getCount());
    m.openDir(m.root);
    File dest = new File(m.root, "Portfolio");
    Disk.transfer(dir, dest, true);
    m.relink(dir, dest);
    Assert.assertTrue(m.organize.tags(new File(dest, f.getName())).contains("sketch"));
    Assert.assertTrue(m.organize.tags(f).isEmpty());
    m.remove(java.util.List.of(dest), false);
    click(m, "Move to bin");
    waitJob(m);
    Assert.assertFalse(m.organize.catalog().containsKey("Sketch"));
    m.go(3);
    snap(m, "bin15");
    File stored = (File) m.listView.getItemAtPosition(0);
    dest.mkdirs();
    m.restore(java.util.List.of(stored));
    waitJob(m);
    File restored = new File(m.root, "Portfolio (1)");
    Assert.assertTrue(restored.isDirectory());
    Assert.assertEquals(style, m.prefs.getInt("style:" + restored, 0));
    Assert.assertTrue(m.organize.tags(new File(restored, f.getName())).contains("Sketch"));
    Assert.assertFalse(m.prefs.contains("style:" + stored));
  }

  @Test
  public void supportAndUpdateControls() throws Exception {
    Main m = start();
    Assert.assertTrue(m.updates.prompts());
    Assert.assertFalse(m.updates.automatic());
    m.settingsUi.open();
    click(m, "Support");
    Assert.assertEquals(11, m.settingsUi.screen);
    captureWindow(m.dialog.getWindow().getDecorView(), "support151");
    click(m, "Donate with UPI");
    android.content.Intent pay = Shadows.shadowOf(m).getNextStartedActivity();
    Assert.assertEquals(android.content.Intent.ACTION_VIEW, pay.getAction());
    Assert.assertNull(pay.getPackage());
    Assert.assertEquals(
        "upi://pay?pa=mittal.sawaransh@okicici&pn=Sawaransh%20Mittal&aid=uGICAgKCEl92rQQ",
        pay.getDataString());
    click(m, "Copy UPI ID");
    Assert.assertEquals(
        pay.getData().getQueryParameter("pa"),
        m.getSystemService(android.content.ClipboardManager.class)
            .getPrimaryClip()
            .getItemAt(0)
            .getText()
            .toString());
    click(m, "GitHub Sponsors");
    android.content.Intent sponsor = Shadows.shadowOf(m).getNextStartedActivity();
    Assert.assertEquals(android.content.Intent.ACTION_VIEW, sponsor.getAction());
    Assert.assertEquals("https://github.com/sponsors/sawaransh", sponsor.getDataString());
    click(m, "Buy Me a Coffee");
    Assert.assertEquals(
        "https://buymeacoffee.com/sawaransh",
        Shadows.shadowOf(m).getNextStartedActivity().getDataString());
    m.settingsUi.back();
    click(m, "About & GitHub updates");
    captureWindow(m.dialog.getWindow().getDecorView(), "updates15");
    Assert.assertEquals(7, m.settingsUi.screen);
    int toggles = 0;
    for (int i = 0; i < m.settingsUi.box.getChildCount(); i++) {
      View v = m.settingsUi.box.getChildAt(i);
      if (v instanceof android.widget.Switch) {
        v.performClick();
        toggles++;
      }
    }
    Assert.assertEquals(2, toggles);
    Assert.assertTrue(m.updates.automatic());
    Assert.assertFalse(m.updates.prompts());
    m.close();
    idle();
    m.updates.asset = new org.json.JSONObject().put("size", 1024);
    m.updates.tag = "v1.16.0";
    m.updates.prompt();
    Assert.assertNull(m.dialog);
    m.prefs.edit().putBoolean("githubCheck", true).putBoolean("autoUpdate", false).apply();
    m.updates.prompt();
    click(m, "Review in Settings");
    Assert.assertEquals(7, m.settingsUi.screen);
    Assert.assertFalse(m.updates.downloading);
  }

  @Test
  public void tagEditorUpdatesInPlace() throws Exception {
    Main m = start();
    File f = new File(m.root, "Agenda.pdf");
    f.createNewFile();
    m.openDir(m.root);
    snap(m, "untagged15");
    android.widget.GridView original = m.listView;
    m.menu(f);
    click(m, "Tags");
    click(m, "Work");
    captureWindow(m.dialog.getWindow().getDecorView(), "tags15");
    click(m, "Save tags");
    idle();
    Assert.assertSame(original, m.listView);
    Assert.assertTrue(m.organize.tags(f).contains("work"));
    FileCell row = (FileCell) m.listView.getChildAt(0);
    Assert.assertTrue(row.detail.getText().toString().contains("#Work"));
    m.organize.edit(java.util.List.of(f));
    click(m, "Work");
    click(m, "Save tags");
    Assert.assertTrue(m.organize.tags(f).isEmpty());
    Assert.assertFalse(row.detail.getText().toString().contains("#Work"));
  }

  @Test
  public void updateIdentityChecks() throws Exception {
    android.content.pm.PackageInfo current = new android.content.pm.PackageInfo();
    android.content.pm.PackageInfo next = new android.content.pm.PackageInfo();
    current.packageName = next.packageName = "in.sawaransh.lilacfiles";
    current.versionName = next.versionName = "2.6.1";
    current.setLongVersionCode(78);
    next.setLongVersionCode(78);
    Assert.assertTrue(
        Assert.assertThrows(IOException.class, () -> Updates.verifyUpdate(current, next, "v2.6.1"))
            .getMessage()
            .contains("newer"));
    Assert.assertTrue(
        Assert.assertThrows(IOException.class, () -> Updates.verifyUpdate(current, next, "v2.6.2"))
            .getMessage()
            .contains("match"));
    next.versionName = "2.6.2";
    next.setLongVersionCode(79);
    Assert.assertTrue(
        Assert.assertThrows(IOException.class, () -> Updates.verifyUpdate(current, next, "v2.6.2"))
            .getMessage()
            .contains("certificate"));
    android.content.pm.Signature a = new android.content.pm.Signature("01");
    android.content.pm.Signature b = new android.content.pm.Signature("02");
    android.content.pm.Signature[] one = {a},
        other = {b},
        empty = {},
        both = {a, b},
        reversed = {b, a};
    Updates.verifySigners(one, one);
    Updates.verifySigners(both, reversed);
    Assert.assertThrows(IOException.class, () -> Updates.verifySigners(one, other));
    Assert.assertThrows(IOException.class, () -> Updates.verifySigners(empty, empty));
    Assert.assertThrows(IOException.class, () -> Updates.verifySigners(both, one));
  }

  @Test
  public void corruptedCachedUpdateCannotInstall() throws Exception {
    Main m = start();
    String tag = "v99.0.0", name = "Lilac-Files-99.0.0.apk";
    org.json.JSONObject asset =
        new org.json.JSONObject()
            .put("name", name)
            .put("size", 3)
            .put("digest", "sha256:" + "0".repeat(64))
            .put(
                "browser_download_url",
                "https://github.com/" + Updates.REPO + "/releases/download/" + tag + "/" + name);
    File cache = m.updates.staged(tag);
    java.nio.file.Files.writeString(cache.toPath(), "bad");
    m.prefs
        .edit()
        .putBoolean("githubCheck", false)
        .putBoolean("autoUpdate", true)
        .putString("lastRelease", tag)
        .putString("releaseAsset", asset.toString())
        .apply();
    m.updates.check(false);
    for (int i = 0; i < 50 && m.updates.downloading; i++) {
      Thread.sleep(20);
      idle();
    }
    Assert.assertTrue(m.updates.status.contains("Checksum mismatch"));
    Assert.assertNull(m.updates.verified);
    Assert.assertNull(m.updates.asset);
    Assert.assertFalse(m.prefs.contains("releaseAsset"));
    Assert.assertFalse(m.prefs.contains("lastCheck"));
    Assert.assertFalse(cache.exists());
    Assert.assertNull(m.dialog);
    Assert.assertNull(Shadows.shadowOf(m).getNextStartedActivity());
  }

  @Test
  public void feedbackDrafts() throws Exception {
    Main m = start();
    m.settingsUi.open();
    click(m, "Feedback");
    Preferences p = m.settingsUi;
    click(m, "Review on GitHub");
    Assert.assertNull(Shadows.shadowOf(m).getNextStartedActivity());
    ((android.widget.EditText) p.box.getChildAt(4)).setText("Zoom & crop");
    ((android.widget.EditText) p.box.getChildAt(6)).setText("Please add 2x + 3x");
    click(m, "Report a bug");
    captureWindow(m.dialog.getWindow().getDecorView(), "feedback152");
    ((android.widget.EditText) p.box.getChildAt(4)).setText("Crash");
    ((android.widget.EditText) p.box.getChildAt(6)).setText("App closed");
    ((android.widget.EditText) p.box.getChildAt(8)).setText("Tap +");
    click(m, "Review on GitHub");
    android.net.Uri u = Shadows.shadowOf(m).getNextStartedActivity().getData();
    Assert.assertEquals("/sawaransh/LilacFiles/issues/new", u.getPath());
    Assert.assertTrue(u.getQueryParameter("body").contains("Tap +"));
    Assert.assertTrue(u.getQueryParameter("body").contains("Android "));
    click(m, "Suggestion");
    click(m, "Review on GitHub");
    u = Shadows.shadowOf(m).getNextStartedActivity().getData();
    Assert.assertEquals("[Suggestion] Zoom & crop", u.getQueryParameter("title"));
    Assert.assertTrue(u.getQueryParameter("body").contains("2x + 3x"));
    Assert.assertFalse(u.getQueryParameter("body").contains("Crash"));
    click(m, "Copy draft");
    Assert.assertTrue(
        m.getSystemService(android.content.ClipboardManager.class)
            .getPrimaryClip()
            .getItemAt(0)
            .getText()
            .toString()
            .contains("Zoom & crop"));
    click(m, "Clear draft");
    Assert.assertEquals("", p.feedback.drafts.getString("idea.title"));
  }

  @Test
  public void photoBatchProtectsManualChoicesStarsAndArrivals() throws Exception {
    Main m = start();
    Duplicates ui = new Duplicates(m, true, m.root);
    ui.open();
    ui.picker.scan.performClick();
    ui.generation++;
    ui.job.cancel(true);
    DuplicateScan.Copy[] copies = new DuplicateScan.Copy[7];
    for (int i = 0; i < 7; i++) {
      File f = new File(m.root, (i < 4 ? "Beach " : "Garden ") + i + ".jpg");
      try (FileOutputStream out = new FileOutputStream(f)) {
        out.write(new byte[10 + i]);
      }
      f.setLastModified(1700000000000L + 10000L * i);
      copies[i] =
          new DuplicateScan.Copy(
              f,
              java.nio.file.Files.readAttributes(
                  f.toPath(), java.nio.file.attribute.BasicFileAttributes.class));
      copies[i].pixels = (i == 1 ? 48 : 12) * 1000000L;
    }
    m.prefs.edit().putStringSet("stars", java.util.Set.of(copies[0].file.getPath())).apply();
    ui.incoming.add(new DuplicateScan.Match(copies[0], copies[1]));
    ui.incoming.add(new DuplicateScan.Match(copies[0], copies[2]));
    ui.incoming.add(new DuplicateScan.Match(copies[4], copies[5]));
    ui.incoming.add(new DuplicateScan.Match(copies[4], copies[6]));
    ui.applyMatches();
    ui.search.setText("beach");
    click(m, "Mark extras");
    Assert.assertEquals(java.util.Set.of(copies[2]), ui.chosen);
    ui.incoming.add(new DuplicateScan.Match(copies[0], copies[3]));
    ui.applyMatches();
    Assert.assertFalse(ui.chosen.contains(copies[3]));
    ui.keepPhoto(copies[2]);
    ui.search.setText("");
    ui.rule = 2;
    click(m, "Mark extras");
    Assert.assertEquals(java.util.Set.of(copies[1], copies[3], copies[5], copies[6]), ui.chosen);
    ui.rule = 1;
    ui.selectPhotos();
    Assert.assertTrue(ui.chosen.contains(copies[4]));
    Assert.assertFalse(ui.chosen.contains(copies[6]));
    Assert.assertFalse(ui.chosen.contains(copies[0]));
    Assert.assertFalse(ui.chosen.contains(copies[2]));
    ui.rule = 3;
    Assert.assertSame(copies[3], ui.preferred(ui.visible.get(0)));
    click(m, "Clear selection");
    Assert.assertTrue(ui.chosen.isEmpty());
    Assert.assertTrue(ui.manual.isEmpty());
    for (DuplicateScan.Copy c : copies) Assert.assertTrue(c.file.exists());
  }

  @Test
  public void dockMovesSharedIconsAndResizesContinuously() throws Exception {
    Main m = start();
    snap(m, "motionStart");
    Dock d = m.dock;
    DockPose home = new DockPose(), browse = new DockPose();
    d.navigation(home, 0);
    d.toolbar(browse, false);
    float last = home.width;
    for (int i = 0; i <= 10; i++) {
      d.preview(i / 10f);
      d.compose();
      Assert.assertTrue(d.current.width >= last);
      last = d.current.width;
      for (int id : new int[] {0, 4}) {
        Assert.assertEquals(1, d.current.alpha[id], .001);
        Assert.assertEquals(
            DockPose.lerp(home.x[id], browse.x[id], d.toolMix), d.current.x[id], .01);
      }
      if (i > 0) Assert.assertEquals(d.current.focus, d.current.x[6], .01);
      if (i == 5) {
        Assert.assertEquals(0, d.current.label[0], .01);
        Assert.assertTrue(d.current.alpha[6] > .4f);
        captureWindow(d, "dockMid153");
      }
    }
    Assert.assertEquals(browse.width, last, .01);
    d.preview(0);
    d.compose();
    Assert.assertEquals(home.width, d.current.width, .01);
    DockPose swapped = new DockPose(), mid = new DockPose();
    d.toolbar(swapped, false);
    swapped.x[13] = browse.x[10];
    swapped.x[10] = browse.x[13];
    mid.blend(m, browse, swapped, .5f);
    Assert.assertEquals((browse.x[13] + browse.x[10]) / 2, mid.x[13], .01);
    Assert.assertEquals(1, mid.alpha[13], .01);
    Assert.assertTrue(mid.y[13] * mid.y[10] < 0);
  }

  @Test
  public void selectionDetailsIncludesNestedItemsOnce() throws Exception {
    Main m = start();
    File parent = new File(m.root, "Team"), nested = new File(parent, "Notes");
    Assert.assertTrue(nested.mkdirs());
    File file = new File(nested, "draft.txt"), hidden = new File(parent, ".settings");
    java.nio.file.Files.write(file.toPath(), new byte[21]);
    java.nio.file.Files.write(hidden.toPath(), new byte[10]);
    File bin = new File(parent, Disk.BIN);
    Assert.assertTrue(bin.mkdir());
    java.nio.file.Files.write(new File(bin, "old").toPath(), new byte[500]);
    java.util.List<File> selected = java.util.Arrays.asList(file, parent, nested, file);
    SelectionDetails.Total t = new SelectionDetails(selected, null).measure();
    Assert.assertEquals(31, t.bytes);
    Assert.assertEquals(2, t.files);
    Assert.assertEquals(2, t.folders);
    Assert.assertEquals(0, t.skipped);
    m.selected.addAll(selected);
    m.selectionOptions();
    click(m, "Details");
    m.scan.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();
    java.util.ArrayList<View> matches = new java.util.ArrayList<>();
    m.dialog
        .getWindow()
        .getDecorView()
        .findViewsWithText(matches, "31 bytes", View.FIND_VIEWS_WITH_TEXT);
    Assert.assertEquals(1, matches.size());
    m.close();
    Assert.assertEquals(3, m.selected.size());
  }

  @Test
  public void selectionDetailsSkipsLinksAndMissingFiles() throws Exception {
    Main m = start();
    File folder = new File(m.root, "Album");
    Assert.assertTrue(folder.mkdir());
    java.nio.file.Files.write(new File(folder, "readme").toPath(), new byte[42]);
    java.nio.file.Files.createSymbolicLink(new File(folder, "cycle").toPath(), folder.toPath());
    SelectionDetails.Total t =
        new SelectionDetails(java.util.List.of(folder, new File(m.root, "missing")), null)
            .measure();
    Assert.assertEquals(42, t.bytes);
    Assert.assertEquals(2, t.skipped);
    Assert.assertEquals(1, t.folders);
    Assert.assertEquals(1, t.files);
  }

  @Test
  public void multiPath() throws Exception {
    Main m = start();
    m.selected.add(new File("/b/one two"));
    m.selected.add(new File("/a/it's $3"));
    m.selectionOptions();
    click(m, "Copy path");
    Assert.assertEquals(
        "'/b/one two' '/a/it'\\''s $3'",
        m.getSystemService(android.content.ClipboardManager.class)
            .getPrimaryClip()
            .getItemAt(0)
            .getText()
            .toString());
  }

  @Test
  public void fileMetadataPhotoVideoAndPdf() throws Exception {
    Main m = start();
    File png = new File(m.root,"example.png");
    try (FileOutputStream out = new FileOutputStream(png)) {
      Bitmap.createBitmap(70,50,Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG,100,out);
    }
    Assert.assertEquals("70 × 50 px",FileMetadata.read(png).technical.get("Dimensions"));
    File video = new File(m.root,"test.mp4");
    byte[] data = new byte[]{0,0,0,1,0,0,0,0,84,101,115,116};
    for (String type : new String[]{"data","©cmt","ilst","meta","udta","moov"}) {
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      DataOutputStream box = new DataOutputStream(bytes);
      box.writeInt(8 + data.length + (type.equals("meta") ? 4 : 0));
      box.writeBytes(type);
      if (type.equals("meta")) box.writeInt(0);
      box.write(data);
      data = bytes.toByteArray();
    }
    try (DataOutputStream out = new DataOutputStream(new FileOutputStream(video))) {
      out.writeInt(12);
      out.writeBytes("ftypisom");
      out.write(data);
    }
    Assert.assertEquals("Test",FileMetadata.read(video).tags.get("Comment"));
    File pdf = new File(m.root,"doc.pdf");
    java.nio.file.Files.writeString(pdf.toPath(),"%PDF-1.4\n2 0 obj << /Author (Pat) /Title (Notes) >> endobj\ntrailer << /Info 2 0 R >>");
    Assert.assertEquals("Pat",FileMetadata.read(pdf).tags.get("Author"));
  }

  @Test
  public void fileMetadataAudioAndSheet() throws Exception {
    Main m = start();
    File f = new File(m.root,"Sample.mp3");
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    DataOutputStream tags = new DataOutputStream(bytes);
    TagWriter.text(tags,"TIT2","Café",4);
    TagWriter.text(tags,"TLAN","eng",4);
    TagWriter.text(tags,"TDOR","2002",4);
    TagWriter.text(tags,"TCON","Jazz",4);
    TagWriter.frame(tags,"COMM",new byte[]{3,101,110,103,0,78,111,116,101},4);
    try (DataOutputStream out = new DataOutputStream(new FileOutputStream(f))) {
      out.writeBytes("ID3");
      out.write(new byte[]{4,0,0});
      out.writeInt(TagWriter.sync(bytes.size()));
      bytes.writeTo(out);
    }
    FileMetadata data = FileMetadata.read(f);
    Assert.assertEquals("Café",data.tags.get("Title"));
    Assert.assertEquals("eng",data.tags.get("Language"));
    Assert.assertEquals("Note",data.tags.get("Comment"));
    Assert.assertEquals("2002",data.tags.get("Original date"));
    Assert.assertEquals("Jazz",data.tags.get("Genre"));
    SelectionDetails.show(m,java.util.Collections.singletonList(f));
    waitFor(m,"Embedded metadata");
    waitFor(m, "Close");
    captureWindow(m.dialog.getWindow().getDecorView(),"metadataSheet");
    Assert.assertFalse(scrollParent(action(m.dialog.getWindow().getDecorView(),"Embedded metadata"))
        .isVerticalScrollBarEnabled());
    click(m,"Embedded metadata");
    idle();
    click(m,"Embedded metadata");
    idle();
    Assert.assertNotNull(action(m.dialog.getWindow().getDecorView(),"Show in folder"));
    m.close();
    java.nio.file.Files.write(f.toPath(), new byte[]{73,68,51,4,0,0,127});
    Assert.assertTrue(FileMetadata.read(f).tags.isEmpty());
  }

  @Test
  public void fileMetadataDocumentsAndArchives() throws Exception {
    Main m = start();
    File f = new File(m.root,"test.docx");
    try (java.util.zip.ZipOutputStream out = new java.util.zip.ZipOutputStream(new FileOutputStream(f))) {
      out.setComment("Release");
      out.putNextEntry(new java.util.zip.ZipEntry("docProps/core.xml"));
      out.write(("<core xmlns:dc='urn:dc'><dc:title>Trip</dc:title>"
          + "<dc:creator>Author</dc:creator><dc:description>My notes</dc:description></core>").getBytes("UTF-8"));
      out.closeEntry();
    }
    FileMetadata data = FileMetadata.read(f);
    Assert.assertEquals("Release",data.tags.get("Comment"));
    Assert.assertEquals("Trip",data.tags.get("Title"));
    Assert.assertEquals("Author",data.tags.get("Author"));
    Assert.assertEquals("My notes",data.tags.get("Description"));
    Assert.assertEquals("1",data.technical.get("Entries"));
    File plain = new File(m.root,"empty.unknown");
    plain.createNewFile();
    m.showFileDetails(plain);
    waitFor(m,"Show in folder");
    Assert.assertNull(action(m.dialog.getWindow().getDecorView(),"Embedded metadata"));
  }

  @Test
  public void audioTags() throws Exception {
    Main m = start();
    File track = new File(m.getCacheDir(), "sample.mp3");
    byte[] text = "Café\nVerse two".getBytes("UTF-8");
    try (DataOutputStream out = new DataOutputStream(new FileOutputStream(track))) {
      out.writeBytes("ID3");
      out.write(new byte[] {4, 0, 0});
      out.writeInt(15 + text.length);
      out.writeBytes("USLT");
      out.writeInt(5 + text.length);
      out.writeShort(0);
      out.writeByte(3);
      out.writeBytes("eng");
      out.writeByte(0);
      out.write(text);
    }
    Assert.assertEquals("Café\nVerse two", AudioTags.lyrics(track));
    try (RandomAccessFile r = new RandomAccessFile(track, "rw")) {
      r.setLength(21);
    }
    Assert.assertNull(AudioTags.lyrics(track));
    ByteArrayOutputStream png = new ByteArrayOutputStream();
    Bitmap.createBitmap(2048, 2048, Bitmap.Config.ARGB_8888)
        .compress(Bitmap.CompressFormat.PNG, 100, png);
    Assert.assertEquals(1024, AudioTags.decode(png.toByteArray()).getWidth());
  }

  @Test
  public void externalViewerIdentityIsStableAndReadOnly() throws Exception {
    Main m = start();
    File one = new File(m.root, "Movies #1/été 100% + demo.mp4");
    File two = new File(m.root, "Videos/" + one.getName());
    one.getParentFile().mkdirs();
    two.getParentFile().mkdirs();
    java.nio.file.Files.write(one.toPath(), new byte[] {1, 2, 3});
    java.nio.file.Files.write(two.toPath(), new byte[] {4});
    android.net.Uri u = Reader.view(m, one);
    Assert.assertEquals(one.getAbsolutePath(), u.getPath());
    Assert.assertEquals(one.getName(), u.getLastPathSegment());
    Assert.assertEquals("content", u.getScheme());
    android.content.ContentResolver resolver = m.getContentResolver();
    try (android.database.Cursor c =
        resolver.query(u, new String[] {"_display_name", "_size", "_data"}, null, null, null)) {
      Assert.assertTrue(c.moveToFirst());
      Assert.assertEquals(one.getName(), c.getString(0));
      Assert.assertEquals(3, c.getInt(1));
      Assert.assertEquals(one.getAbsolutePath(), c.getString(2));
    }
    android.net.Uri fake = u.buildUpon().path(two.getAbsolutePath()).build();
    Assert.assertNull(resolver.getType(fake));
    Assert.assertNotEquals(u, Reader.view(m, two));
    Assert.assertNotEquals(Reader.grant(m, one), Reader.grant(m, one));
    Assert.assertFalse(Reader.grant(m, one).getPath().contains(one.getName()));
    Assert.assertThrows(FileNotFoundException.class, () -> resolver.openFileDescriptor(u, "rw"));
    m.getSharedPreferences("links", 0).edit().putString(u.toString(), "0:" + one.getPath()).apply();
    Assert.assertNull(resolver.getType(u));
    Assert.assertEquals(u, Reader.view(m, one));
    try (InputStream input = resolver.openInputStream(u)) {
      Assert.assertEquals(1, input.read());
    }
    m.external(one, false);
    android.content.Intent chooser = Shadows.shadowOf(m).getNextStartedActivity();
    android.content.Intent open = chooser.getParcelableExtra(android.content.Intent.EXTRA_INTENT);
    Assert.assertEquals(u, open.getData());
    Assert.assertEquals(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION, open.getFlags());
  }

  @Test
  public void mediaActionBarHasNoFullWidthBackdrop() {
    Main m = start();
    WindowInsets insets =
        new WindowInsets.Builder()
            .setInsetsIgnoringVisibility(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, 64))
            .build();
    for (int mode = 0; mode <= 4; mode++) {
      m.prefs.edit().putInt("mode", mode).apply();
      m.colors();
      for (String file : new String[] {"Photo.png", "Video.mp4"}) {
        MediaStage stage = new MediaStage(m, new File(m.root, file), null);
        stage.actions();
        stage.root.dispatchApplyWindowInsets(insets);
        ViewGroup base = (ViewGroup) stage.bottom.getChildAt(0);
        Assert.assertNull(stage.bottom.getBackground());
        Assert.assertNull(base.getBackground());
        Assert.assertNotNull(base.getChildAt(0).getBackground());
        Assert.assertEquals(64, stage.bottom.getPaddingBottom());
      }
    }
  }

  @Test
  public void oledMediaControlsAndSettings() throws Exception {
    Main m = start();
    for (int mode : new int[] {3, 4}) {
      m.prefs.edit().putInt("mode", mode).apply();
      m.colors();
      m.settings();
      idle();
      Assert.assertEquals(
          Color.BLACK,
          ((android.graphics.drawable.ColorDrawable) m.settingsUi.sc.getBackground()).getColor());
      m.close();
      idle();
      MediaStage s = new MediaStage(m, new File(m.root, "Video.mp4"), null);
      s.actions();
      android.widget.LinearLayout base = (android.widget.LinearLayout) s.bottom.getChildAt(0);
      Assert.assertNull(base.getBackground());
      Assert.assertNull(s.bottom.getBackground());
      android.widget.LinearLayout bar = (android.widget.LinearLayout) base.getChildAt(0);
      for (int color :
          new int[] {
            m.panel,
            m.raised,
            m.chip,
            m.onChip,
            m.music.tint(null),
            ((android.graphics.drawable.GradientDrawable) bar.getBackground())
                .getColor()
                .getDefaultColor(),
            ((android.graphics.drawable.GradientDrawable) base.getChildAt(2).getBackground())
                .getColor()
                .getDefaultColor()
          }) {
        Assert.assertEquals(Color.red(color), Color.green(color));
        Assert.assertEquals(Color.blue(color), Color.green(color));
      }
    }
  }

  @Test
  public void oledPalette() throws Exception {
    Main m = start();
    m.settings();
    click(m, "Look & Feel");
    m.prefs.edit().putBoolean("dyn", true).apply();
    click(m, "AMOLED · Monochrome");
    Assert.assertTrue(m.dark);
    Assert.assertEquals(Color.BLACK, m.bg);
    for (int[] set :
        new int[][] {
          m.tints,
          m.pastels,
          new int[] {m.fg, m.chip, m.accent, m.onAccent, m.panel, m.sub, m.onChip}
        })
      for (int c : set) {
        Assert.assertEquals(Color.red(c), Color.green(c));
        Assert.assertEquals(Color.blue(c), Color.green(c));
      }
    click(m, "AMOLED");
    Assert.assertEquals(Color.BLACK, m.bg);
    Assert.assertTrue(m.prefs.getBoolean("dyn", false));
    click(m, "Light");
    Assert.assertFalse(m.dark);
  }

  @Test
  public void cleanerIsOnlyDuplicateShortcutInDrawer() throws Exception {
    Main m = start();
    m.navx.drawer();
    waitFor(m, "Storage cleaner");
    Assert.assertNull(action(m.dialog.getWindow().getDecorView(), "Duplicate files"));
    click(m, "Storage cleaner");
    waitFor(m, "Refresh analysis");
    java.util.ArrayList<View> cards = new java.util.ArrayList<>();
    for (int i = 0; i < 100 && cards.isEmpty(); i++) {
      idle();
      m.dialog.getWindow().getDecorView().findViewsWithText(
          cards, "Duplicate files", View.FIND_VIEWS_WITH_TEXT);
      if (cards.isEmpty()) Thread.sleep(30);
    }
    Assert.assertFalse(cards.isEmpty());
  }

  @Test
  public void cleanerInsetsUseCurrentTheme() throws Exception {
    Main m = start();
    for (int mode : new int[] {2, 1, 3}) {
      m.prefs.edit().putInt("mode", mode).apply();
      m.colors();
      for (String entry : new String[] {"Exact duplicates", "Duplicate photos", "Similar photos"}) {
        m.tools.insights();
        click(m, entry);
        idle();
        Duplicates ui = m.comparing;
        View decor = ui.dialog.getWindow().getDecorView();
        Insets bars = Insets.of(0, m.dp(32), 0, m.dp(24));
        ui.overlay.dispatchApplyWindowInsets(
            new WindowInsets.Builder().setInsets(WindowInsets.Type.systemBars(), bars).build());
        int w = decor.getWidth(), h = decor.getHeight();
        decor.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        decor.layout(0, 0, w, h);
        Bitmap image = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        decor.draw(new Canvas(image));
        Assert.assertEquals(entry, m.bg, image.getPixel(w / 2, bars.top / 2));
        Assert.assertEquals(entry, m.bg, image.getPixel(w / 2, h - bars.bottom / 2));
        image.recycle();
        m.close();
        idle();
      }
    }
  }

  @Test
  public void scopedPhotoScan() throws Exception {
    Main m = start();
    for (String name : new String[] {"Camera", "Camera/Backup", "Camera2", "Trips", "Hidden", ""}) {
      File folder = new File(m.root, name);
      folder.mkdirs();
      Bitmap b = Bitmap.createBitmap(100, 80, Bitmap.Config.ARGB_8888);
      b.eraseColor(Color.RED);
      try (FileOutputStream out = new FileOutputStream(new File(folder, "one.png"))) {
        b.compress(Bitmap.CompressFormat.PNG, 100, out);
      }
    }
    m.tools.insights();
    click(m, "Similar photos");
    Duplicates ui = m.comparing;
    Assert.assertNull(ui.job);
    click(m, "Internal storage");
    Assert.assertFalse(ui.picker.scan.isEnabled());
    click(m, "Camera");
    click(m, "Trips");
    click(m, "Open Camera");
    click(m, "Backup");
    ui.back();
    waitFor(m, "Camera");
    captureWindow(ui.dialog.getWindow().getDecorView(), "folders16");
    click(m, "Scan photos");
    ui.job.get(10, TimeUnit.SECONDS);
    idle();
    Assert.assertEquals(2, ui.result.count);
    Assert.assertEquals(1, ui.visible.size());
    Assert.assertTrue(ui.location.getText().toString().contains("1 excluded"));
    click(m, "Scan again");
    Assert.assertNotNull(ui.picker);
    ui.back();
    Assert.assertNull(ui.picker);
    Assert.assertEquals(2, ui.result.count);
  }

  @Test
  public void binExpirationAndToggle() throws Exception {
    Main m = start();
    waitJob(m);
    String label = "Auto-delete Bin items after 30 days";
    Assert.assertTrue(m.prefs.getBoolean(BinCleanup.ENABLED, true));
    File first = new File(m.root, "old"), second = new File(m.root, "new");
    first.createNewFile();
    second.createNewFile();
    second.setLastModified(12345678);
    m.startDeletion(java.util.List.of(first, second), false, false);
    waitJob(m);
    File bin = m.bin(m.root);
    java.util.List<File> items = BinCleanup.items(m.prefs, bin);
    Assert.assertEquals(2, items.size());
    File old = items.get(0).getName().equals("old") ? items.get(0) : items.get(1);
    File recent = items.get(0).equals(old) ? items.get(1) : items.get(0);
    String time = BinCleanup.timeKey(old.getParentFile());
    String newTime = BinCleanup.timeKey(recent.getParentFile());
    long stamp = m.prefs.getLong(newTime, 0);
    Assert.assertTrue(stamp > 0);
    long now = System.currentTimeMillis();
    m.prefs.edit().putLong(time, now - BinCleanup.AGE + 1).apply();
    Assert.assertEquals(0, BinCleanup.expire(m.prefs, m.root, now, () -> true));
    m.settings();
    click(m, "Memory & Storage");
    click(m, label);
    Assert.assertFalse(m.prefs.getBoolean(BinCleanup.ENABLED, true));
    Assert.assertEquals(0, BinCleanup.expire(m.prefs, m.root, now + 1, () -> true));
    Assert.assertTrue(old.exists());
    click(m, label);
    waitJob(m);
    Assert.assertFalse(old.exists());
    Assert.assertFalse(m.prefs.contains(time));
    Assert.assertTrue(recent.exists());
    Assert.assertEquals(stamp, m.prefs.getLong(newTime, 0));
    m.close();
    m.restore(java.util.List.of(recent));
    waitJob(m);
    Assert.assertTrue(second.exists());
    Assert.assertFalse(m.prefs.contains(newTime));
  }

  @Test
  public void emptyBinAndPartialFailure() throws Exception {
    Main m = start();
    File first = new File(m.root, "one"), second = new File(m.root, "two");
    first.mkdirs();
    second.createNewFile();
    m.startDeletion(java.util.List.of(first, second), false, false);
    waitJob(m);
    File bin = m.bin(m.root);
    File orphan = new File(bin, "orphan");
    orphan.createNewFile();
    m.go(3);
    snap(m, "empty16");
    Assert.assertNull(action(m.frame, "Bin options"));
    action(m.frame, "Empty bin").performClick();
    waitFor(m, "Empty bin");
    m.close();
    java.util.List<File> items = BinCleanup.items(m.prefs, bin);
    Assert.assertEquals(2, items.size());
    action(m.frame, "Empty bin").performClick();
    waitFor(m, "Empty bin");
    File missing = items.get(0);
    File moved = new File(m.root, "external");
    Assert.assertTrue(missing.renameTo(moved));
    click(m, "Empty bin");
    waitJob(m);
    Assert.assertTrue(orphan.exists());
    Assert.assertTrue(moved.exists());
    Assert.assertTrue(m.prefs.contains(BinCleanup.timeKey(missing.getParentFile())));
    Assert.assertFalse(items.get(1).exists());
    Assert.assertFalse(m.prefs.contains(BinCleanup.timeKey(items.get(1).getParentFile())));
    Assert.assertTrue(m.banner.message.getText().toString().startsWith("1 of 2"));
  }

  @Test
  public void legacyBinMigrationAndSafeExpiry() throws Exception {
    Main m = start();
    waitJob(m);
    File bin = m.bin(m.root), box = new File(bin, "legacy");
    box.mkdirs();
    File file = new File(box, "photo.jpg");
    file.createNewFile();
    file.setLastModified(12345678);
    m.prefs.edit().putString("bin:" + box, new File(m.root, "photo.jpg").getPath()).apply();
    long now = System.currentTimeMillis();
    long moved = box.lastModified();
    Assert.assertEquals(0, BinCleanup.expire(m.prefs, m.root, now, () -> true));
    box.setLastModified(12345678);
    Assert.assertEquals(0, BinCleanup.expire(m.prefs, m.root, now, () -> true));
    Assert.assertEquals(moved, m.prefs.getLong(BinCleanup.timeKey(box), 0));
    File unrelated = new File(box, "unrelated");
    unrelated.createNewFile();
    Assert.assertEquals(1, BinCleanup.expire(m.prefs, m.root, moved + BinCleanup.AGE, () -> true));
    Assert.assertTrue(unrelated.exists());
    Assert.assertFalse(file.exists());
  }

  @Test
  public void lyricsAndMatching() throws Exception {
    Main m = start();
    File file = new File(m.root, "Example.mp3");
    File lrc = new File(m.root, "Example.lrc");
    java.nio.file.Files.writeString(
        lrc.toPath(),
        "[ti:Demo]\n[offset:120]\n[00:03.2][00:05.050]One\n[00:03.20]Uno\n[00:12]Two");
    Lyrics data = new Lyrics(Lyrics.sidecar(file));
    Assert.assertEquals(java.util.List.of(3080, 4930, 11880), data.times);
    Assert.assertEquals("One\nUno", data.lines.get(0));
    Assert.assertEquals(-1, data.index(3079));
    Assert.assertEquals(1, data.index(4930));
    Assert.assertEquals(2, data.index(15000));
    Song track = new Song(file);
    track.artist = "Lilac";
    org.json.JSONArray hits =
        new org.json.JSONArray(
            "[{trackName:'Example',artistName:'Other',duration:128,syncedLyrics:'wrong'},{trackName:'Example',artistName:'Lilac',duration:190,syncedLyrics:'wrong'},{trackName:'Example',artistName:'Lilac',duration:127,plainLyrics:'plain'},{trackName:'Example',artistName:'Lilac',duration:128,syncedLyrics:'[01:10]Line'}]");
    Assert.assertEquals("[01:10]Line", MusicLookup.match(hits, track, 128));
    Assert.assertNull(MusicLookup.match(hits, track, 30));
  }

  @Test
  public void mediaFillsResponsiveCards() throws Exception {
    checkMediaCards();
  }

  @Test
  @Config(qualifiers = "w1280dp-h800dp-land-320dpi", sdk = 37)
  public void mediaFillsTabletLandscapeCards() throws Exception {
    checkMediaCards();
  }

  void checkMediaCards() throws Exception {
    Main m = start();
    File photo = new File(m.root, "wide.png");
    Bitmap bitmap = Bitmap.createBitmap(1600, 900, Bitmap.Config.ARGB_8888);
    bitmap.eraseColor(Color.BLUE);
    try (FileOutputStream out = new FileOutputStream(photo)) {
      bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
    }
    for (int mode : new int[] {-1, 0, 1}) {
      m.page = mode < 0 ? 1 : 4;
      m.category = mode;
      FileCell tile = new FileCell(m, true, false).bind(photo);
      for (int width : new int[] {320, 680}) {
        tile.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), 0);
        tile.layout(0, 0, width, tile.getMeasuredHeight());
        m.thumbs.submit(() -> {}).get(5, TimeUnit.SECONDS);
        idle();
        Assert.assertEquals(width, tile.image.getWidth());
        Assert.assertEquals(Math.round(width * (mode == 1 ? 9f / 16 : .75f)), tile.image.getHeight());
        Assert.assertTrue(tile.getHeight() > tile.image.getHeight());
        Assert.assertEquals(android.widget.ImageView.ScaleType.CENTER_CROP, tile.image.getScaleType());
        Bitmap preview = ((android.graphics.drawable.BitmapDrawable) tile.image.getDrawable()).getBitmap();
        Assert.assertTrue(preview.getWidth() >= width);
        Assert.assertEquals(0, tile.image.getPaddingLeft());
      }
      tile.bind(m.root);
      Assert.assertEquals(m.dp(70), tile.image.getLayoutParams().width);
      Assert.assertNull(tile.image.getTag());
    }
    Assert.assertEquals(1024, PreviewFrame.target(2400, 1800).getWidth());
    android.util.Size target = PreviewFrame.target(640, 360);
    android.util.Size portrait = PreviewFrame.videoSize(1080, 1920, target);
    Assert.assertEquals(640, portrait.getWidth());
    Assert.assertTrue(portrait.getHeight() > 1100);
    Assert.assertEquals(target, PreviewFrame.videoSize(1920, 1080, target));
  }

  @Implements(android.media.MediaMetadataRetriever.class)
  public static class CoverReader extends org.robolectric.shadows.ShadowMediaMetadataRetriever {
    static byte[] picture;

    @Implementation
    protected byte[] getEmbeddedPicture() {
      return picture;
    }
  }

  @Test
  @Config(shadows = CoverReader.class)
  public void embeddedAudioThumbnail() throws Exception {
    Main m = start();
    File song = new File(m.root, "song.flac");
    Assert.assertTrue(song.createNewFile());
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    Bitmap.createBitmap(2048, 2048, Bitmap.Config.ARGB_8888)
        .compress(Bitmap.CompressFormat.PNG, 100, bytes);
    CoverReader.picture = bytes.toByteArray();
    FileCell cell = new FileCell(m, false, false).bind(song);
    m.thumbs.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();
    android.graphics.drawable.BitmapDrawable cover =
        (android.graphics.drawable.BitmapDrawable) cell.image.getDrawable();
    Assert.assertEquals(256, cover.getBitmap().getWidth());
    CoverReader.picture = null;
    FileCell tile = new FileCell(m, true, false).bind(song);
    Assert.assertSame(cover.getBitmap(),
        ((android.graphics.drawable.BitmapDrawable) tile.image.getDrawable()).getBitmap());
    File plain = new File(m.root, "plain.mp3");
    Assert.assertTrue(plain.createNewFile());
    cell.bind(plain);
    m.thumbs.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();
    Assert.assertNotNull(cell.image.getColorFilter());
    m.prefs.edit().putBoolean("thumb", false).apply();
    cell.bind(song);
    Assert.assertNull(cell.image.getTag());
    Assert.assertNotNull(cell.image.getColorFilter());
  }

  private static void assertLyricHighlight(LyricList list, int expected) {
    Assert.assertEquals(expected, list.active);
    for (int i = 0; i < list.getChildCount(); i++) {
      int pos = list.getFirstVisiblePosition() + i;
      Assert.assertEquals(
          pos == expected ? list.accent : list.m.sub,
          ((android.widget.TextView) list.getChildAt(i)).getCurrentTextColor());
    }
  }

  @Test
  public void playerSurface() throws Exception {
    Main m = start();
    idle();
    m.prefs.edit().putInt("mode", 2).apply();
    m.colors();
    m.render();
    MusicService s =
        new MusicService() {
          boolean enabled() {
            return false;
          }

          int position() {
            return 49000;
          }
        };
    s.song = new Song(new File(m.root, "music.mp3"));
    Song song = s.song;
    song.loaded = true;
    song.artist = "Lilac Sessions";
    song.album = "First Light";
    song.title = "A little closer";
    song.cover = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888);
    song.cover.eraseColor(Color.MAGENTA);
    song.lyrics =
        new Lyrics(
            "[00:03]Shadows in the kitchen\n"
                + "[00:14]Dust across the floor\n"
                + "[00:25]I can hear the morning\n"
                + "[00:35]Waiting at the door\n"
                + "[00:48]Come a little closer\n"
                + "[00:59]Let the day begin\n"
                + "[01:09]Open up the curtains\n"
                + "[01:19]Let the daylight in");
    song.source = "LRC file";
    s.duration = 186000;
    s.playing = true;
    MusicService.current = s;
    try {
      m.music.refresh();
      m.music.expand();
      idle();
      captureWindow(m.dialog.getWindow().getDecorView(), "player17");
      click(m, "Lyrics");
      idle();
      captureWindow(m.dialog.getWindow().getDecorView(), "lyrics17");
      Assert.assertTrue(m.music.showLyrics);
      Assert.assertEquals(4, m.music.player.lines.active);
      LyricList list = m.music.player.lines;
      int first = list.getFirstVisiblePosition();
      int last = list.getLastVisiblePosition();
      Assert.assertTrue(last > first);
      for (int tap : new int[] {first, last, last, first}) {
        list.performItemClick(list.getChildAt(tap - first), tap, tap);
        assertLyricHighlight(list, tap);
      }
      list.follow.run();
      assertLyricHighlight(list, 4);
      list.sync(0);
      assertLyricHighlight(list, -1);
      list.sync(49000);
      assertLyricHighlight(list, 4);
      click(m, "Artwork");
      idle();
      Assert.assertEquals(1f, m.music.player.stage.getAlpha(), .001f);
      Assert.assertEquals(1f, m.music.player.cover.getAlpha(), .001f);
      Assert.assertNull(m.music.player.cover.getColorFilter());
      Assert.assertSame(song.cover, ((android.graphics.drawable.BitmapDrawable)
          m.music.player.cover.getDrawable()).getBitmap());
      click(m, "Repeat");
      Assert.assertEquals(1, m.prefs.getInt("musicRepeat", -1));
      click(m, "Player options");
      click(m, "File information");
      waitFor(m,"File");
      click(m,"Close");
      idle();
      Assert.assertSame(m.music.player.owner,m.dialog);
      Assert.assertTrue(s.playing);
      click(m,"Player options");
      click(m, "Lyrics alignment, Right");
      Assert.assertEquals(android.view.Gravity.RIGHT, m.prefs.getInt("lyricGravity", -1));
      click(m, "Edit track");
      captureWindow(m.music.editor.owner.getWindow().getDecorView(), "editor17");
      m.music.editor.close();
      m.close();
      m.go(1);
      snap(m, "mini17");
      Assert.assertSame(m.footer, m.music.mini.getParent());
      m.music.expand();
      idle();
      MusicPlayer.Player expanded = m.music.player;
      click(m, "Minimize");
      if (Motion.enabled()) Assert.assertNotNull(expanded.collapse);
      idle();
      Assert.assertNull(m.music.player);
      Assert.assertTrue(m.music.mini.isShown());
      Assert.assertSame(song, MusicService.current.song);
      Assert.assertTrue(s.playing);
    } finally {
      MusicService.current = null;
    }
  }

  @Test
  public void metadataRoundTrip() throws Exception {
    Main m = start();
    for (String ext : new String[] {"mp3", "flac"}) {
      File f = new File(m.root, "Song." + ext);
      byte[] audio = new byte[4096];
      audio[0] = (byte) 255;
      audio[1] = (byte) 251;
      try (DataOutputStream output = new DataOutputStream(new FileOutputStream(f))) {
        if (ext.equals("flac")) {
          output.writeInt(0x664c6143);
          output.writeInt(0x80000022);
          output.write(new byte[34]);
        }
        output.write(audio);
      }
      Song initial = new Song(f);
      String words = "[00:01.20]A short line\n[00:03.30]第二行";
      TagWriter writer = new TagWriter("New title", "New artist", "New album", "Band", "Jazz", words, null);
      writer.save(initial);
      Assert.assertEquals(words, AudioTags.lyrics(f));
      Assert.assertThrows(IOException.class, () -> writer.save(initial));
      new TagWriter("Rename", "Another", "Album", null, null).save(new Song(f));
      Assert.assertEquals(words, AudioTags.lyrics(f));
      byte[] modified = java.nio.file.Files.readAllBytes(f.toPath());
      String tags = new String(modified, java.nio.charset.StandardCharsets.ISO_8859_1);
      Assert.assertTrue(tags.contains(ext.equals("mp3") ? "TPE2" : "ALBUMARTIST=Band"));
      Assert.assertTrue(tags.contains(ext.equals("mp3") ? "TCON" : "GENRE=Jazz"));
      new TagWriter(null, null, null, "", "", null, null).save(new Song(f));
      String cleared = new String(java.nio.file.Files.readAllBytes(f.toPath()),
          java.nio.charset.StandardCharsets.ISO_8859_1);
      Assert.assertFalse(cleared.contains(ext.equals("mp3") ? "TPE2" : "ALBUMARTIST="));
      Assert.assertFalse(cleared.contains(ext.equals("mp3") ? "TCON" : "GENRE="));
      Assert.assertEquals(words, AudioTags.lyrics(f));
      Assert.assertArrayEquals(
          audio,
          java.util.Arrays.copyOfRange(modified, modified.length - audio.length, modified.length));
    }
    File corrupt = new File(m.root, "bad.mp3");
    java.nio.file.Files.writeString(corrupt.toPath(), "ID3???");
    Assert.assertThrows(
        IOException.class,
        () -> new TagWriter("Not saved", "", "", null, null).save(new Song(corrupt)));
    Assert.assertEquals("ID3???", java.nio.file.Files.readString(corrupt.toPath()));
  }

  @Test
  public void playerPreferencesSurviveRecreation() throws Exception {
    Main m = start();
    m.prefs.edit().putInt("musicRepeat", 2).putBoolean("videoRepeat", false)
        .putInt("lyricGravity", android.view.Gravity.LEFT).putInt("lyricSize", 30).apply();
    org.robolectric.android.controller.ServiceController<MusicService> c =
        Robolectric.buildService(MusicService.class).create();
    try {
      Assert.assertEquals(2, c.get().repeat);
      LyricList list = new LyricList(m, c.get());
      for (String text : new String[] {"Hello", "[00:01]Hello"}) {
        list.display(new Lyrics(text), m.accent);
        android.widget.TextView line =
            (android.widget.TextView) list.getAdapter().getView(0, null, list);
        Assert.assertEquals(android.view.Gravity.LEFT,
            line.getGravity() & android.view.Gravity.HORIZONTAL_GRAVITY_MASK);
        Assert.assertEquals(30, list.fontSize());
      }
    } finally {
      c.destroy();
    }
  }

  @Test
  public void playbackNotification() throws Exception {
    Main m = start();
    org.robolectric.android.controller.ServiceController<MusicService> c =
        Robolectric.buildService(MusicService.class).create();
    MusicService s = c.get();
    try {
      s.song = new Song(new File(m.root, "test.mp3"));
      s.publish();
      Assert.assertNotNull(Shadows.shadowOf(s).getLastForegroundNotification());
      Assert.assertTrue(s.session.isActive());
      Assert.assertFalse(s.enabled());
      Assert.assertNotNull(m.music.mini);
      s.end();
      Assert.assertNull(m.music.mini);
    } finally {
      c.destroy();
    }
  }

  @Test
  public void backgroundTracksAndInterruption() throws Exception {
    Main m = start();
    File song = new File(m.root, "Alpha.mp3"), next = new File(m.root, "Beta.mp3");
    for (File file : java.util.List.of(song, next)) {
      file.createNewFile();
      org.robolectric.shadows.ShadowMediaPlayer.addMediaInfo(
          org.robolectric.shadows.util.DataSource.toDataSource(file.getPath()),
          new org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(180000, 10));
    }
    org.robolectric.android.controller.ServiceController<MusicService> c =
        Robolectric.buildService(MusicService.class).create();
    MusicService s = c.get();
    try {
      s.onStartCommand(new android.content.Intent().putExtra("path", song.getPath()), 0, 1);
      s.reading.get(3, TimeUnit.SECONDS);
      idle();
      Assert.assertTrue(s.playing);
      Assert.assertEquals(2, s.queue.size());
      m.music.expand();
      m.close();
      controller.pause();
      idle();
      Assert.assertTrue(s.playing);
      s.skip(1);
      idle();
      Assert.assertEquals(next, s.song.file);
      s.seek(42000);
      idle();
      Assert.assertTrue(s.position() >= 42000);
      s.unplug.onReceive(
          m, new android.content.Intent(android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY));
      Assert.assertFalse(s.playing);
      controller.resume();
      idle();
      Assert.assertNotNull(m.music.mini);
      s.end();
    } finally {
      c.destroy();
    }
  }

  @Test
  public void whatsappAudioIntents() throws Exception {
    Main m = start();
    android.net.Uri uri = android.net.Uri.parse("content://com.whatsapp.provider.media/item/1234");
    for (String mime :
        new String[] {
          "audio/mpeg", "audio/flac", "audio/x-flac", "application/flac", "application/octet-stream"
        }) {
      android.content.Intent view =
          new android.content.Intent(android.content.Intent.ACTION_VIEW)
              .setDataAndType(uri, mime)
              .setPackage(m.getPackageName())
              .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
      android.content.ComponentName resolved = view.resolveActivity(m.getPackageManager());
      Assert.assertEquals(mime, AttachmentPlayer.class.getName(), resolved.getClassName());
      android.content.pm.ActivityInfo info = m.getPackageManager().getActivityInfo(resolved, 0);
      Assert.assertEquals(android.content.pm.ActivityInfo.LAUNCH_SINGLE_TASK, info.launchMode);
      Assert.assertNotEquals(m.getPackageName(), info.taskAffinity);
      m.onNewIntent(view);
      android.content.Intent play = Shadows.shadowOf(m).getNextStartedService();
      Assert.assertEquals(uri, play.getData());
      Assert.assertEquals(MusicService.class.getName(), play.getComponent().getClassName());
      Assert.assertEquals(1, play.getFlags() & 1);
    }
    m.onNewIntent(
        new android.content.Intent(android.content.Intent.ACTION_SEND)
            .setType("audio/mpeg")
            .putExtra(android.content.Intent.EXTRA_STREAM, uri)
            .addFlags(1));
    Assert.assertEquals(uri, Shadows.shadowOf(m).getNextStartedService().getData());
    m.onNewIntent(new android.content.Intent(android.content.Intent.ACTION_VIEW, uri));
    m.onNewIntent(
        new android.content.Intent(
                android.content.Intent.ACTION_VIEW, android.net.Uri.parse("file:///private.mp3"))
            .addFlags(1));
    Assert.assertNull(Shadows.shadowOf(m).getNextStartedService());
  }

  @Test
  public void attachmentPlayback() throws Exception {
    Storage.allowed = false;
    android.net.Uri uri = android.net.Uri.parse("content://com.whatsapp.provider.media/item/456");
    android.content.Intent view =
        new android.content.Intent(android.content.Intent.ACTION_VIEW)
            .setDataAndType(uri, "audio/flac")
            .addFlags(1);
    controller = Robolectric.buildActivity(AttachmentPlayer.class, view).setup();
    Main m = controller.get();
    Assert.assertFalse(m.all);
    android.content.Intent play = Shadows.shadowOf(m).getNextStartedService();
    Assert.assertEquals(uri, play.getData());
    org.robolectric.shadows.ShadowMediaPlayer.addMediaInfo(
        org.robolectric.shadows.util.DataSource.toDataSource(m, uri),
        new org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(180000, 10));
    org.robolectric.android.controller.ServiceController<MusicService> c =
        Robolectric.buildService(MusicService.class).create();
    MusicService s = c.get();
    try {
      s.onStartCommand(play, 0, 1);
      idle();
      s.reading.get(3, TimeUnit.SECONDS);
      idle();
      Assert.assertTrue(s.playing);
      Assert.assertEquals(uri, s.song.uri);
      Assert.assertTrue(s.queue.isEmpty());
      Assert.assertNotNull(m.music.player);
      click(m, "Player options");
      waitFor(m, "Stop playback");
      Assert.assertNull(action(m.dialog.getWindow().getDecorView(), "Edit track"));
      m.close();
      idle();
      Assert.assertFalse(m.isFinishing());
      m.dialog.onBackPressed();
      idle();
      Assert.assertTrue(s.playing);
      Assert.assertTrue(m.isFinishing());
      s.end();
    } finally {
      c.destroy();
    }
  }

  @Test
  public void recentOnlyExplicitOpens() throws Exception {
    Main m = start();
    File a = new File(m.root, "a.txt"), b = new File(m.root, "b.txt");
    a.createNewFile();
    b.createNewFile();
    m.open(a);
    m.open(b);
    m.open(a);
    b.setLastModified(System.currentTimeMillis() + 10000);
    new File(m.root, "passive.gif").createNewFile();
    m.render();
    snap(m, "explicitRecent");
    Assert.assertEquals(2, m.homeRecent.getChildCount());
    Assert.assertEquals(a, ((FileCell) m.homeRecent.getChildAt(0)).file);
    m.category = -1;
    m.go(4);
    snap(m, "allRecent");
    Assert.assertEquals(2, m.listView.getCount());
    Assert.assertEquals(a, m.listView.getItemAtPosition(0));
    Assert.assertTrue(a.delete());
    Assert.assertEquals(b, new RecentFiles(m).read(m.volumes.roots(), false, 1).get(0).file);
  }

  @Test
  public void documentArchiveFolders() throws Exception {
    Main m = start();
    for (String name : new String[]{"Work", "Personal"}) {
      File folder = new File(m.root, name + "/Documents");
      Assert.assertTrue(folder.mkdirs());
      java.nio.file.Files.write(new File(folder,"notes.pdf").toPath(),new byte[1250]);
      java.nio.file.Files.write(new File(folder,"backup.zip").toPath(),new byte[8500]);
    }
    m.homeIndex.invalidate();
    for (int kind : new int[]{3, 4}) {
      m.category = kind;
      m.go(4);
      snap(m, "folders" + kind);
      Assert.assertTrue(m.categoryFolders());
      Assert.assertEquals(2, m.listView.getCount());
      AlbumRows albums = (AlbumRows) m.listView.getAdapter();
      View row = albums.getView(0, null, m.listView);
      Assert.assertEquals(Long.valueOf(kind == 3 ? 1250 : 8500),
          albums.folderBytes.get(albums.getItem(0).folder));
      Assert.assertTrue(row.getContentDescription().toString().contains(albums.getItem(0).folder.getParentFile().getName()));
      Assert.assertTrue(row.getContentDescription().toString().contains(kind == 3 ? "1 document" : "1 archive"));
      row.performClick();
      snap(m, "inside" + kind);
      Assert.assertEquals(1, m.listView.getCount());
      Assert.assertEquals(kind, Disk.fileKind((File) m.listView.getItemAtPosition(0)));
      m.onBackPressed();
      snap(m, "back" + kind);
      action(m.frame, "Show all files").performClick();
      snap(m, "flat" + kind);
      Assert.assertTrue(m.listView.getAdapter() instanceof FileRows);
      Assert.assertEquals(2, m.listView.getCount());
      m.go(0);
    }
    m.category = 3;
    m.go(4);
    Assert.assertFalse(m.categoryFolders());
  }

  @Test
  public void recentHomeSelection() throws Exception {
    Main m = start();
    for (int i = 0; i < 9; i++) {
      File f = new File(m.root, "recent" + i + ".txt");
      f.createNewFile();
      m.history.opened(f);
    }
    m.homeIndex.invalidate();
    m.render();
    m.homeIndex.worker.submit(() -> {}).get(5, TimeUnit.SECONDS);
    m.scan.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();
    m.homeScroll.fullScroll(View.FOCUS_DOWN);
    idle();
    Dock dock = m.dock;
    View first = m.homeRecent.getChildAt(0);
    int y = m.homeScroll.getScrollY();
    Assert.assertTrue(first.performLongClick());
    idle();
    Assert.assertNull(m.dialog);
    Assert.assertEquals(1, m.selected.size());
    Assert.assertSame(dock, m.dock);
    Assert.assertTrue(dock.picking);
    Assert.assertNotNull(action(dock, "Copy"));
    m.homeRecent.getChildAt(1).performClick();
    Assert.assertEquals(2, m.selected.size());
    Assert.assertNull(action(dock, "Select all"));
    action(m.selectionBar, "Select all").performClick();
    idle();
    Assert.assertEquals(6, m.selected.size());
    Assert.assertEquals(y, m.homeScroll.getScrollY());
    Assert.assertEquals("6 selected", m.selectionCount.getText().toString());
    Assert.assertSame(m.frame.getParent(), m.selectionBar.getParent());
    Assert.assertEquals(View.VISIBLE, m.recentHead.getVisibility());
    android.widget.FrameLayout.LayoutParams lp =
        (android.widget.FrameLayout.LayoutParams) m.selectionBar.getLayoutParams();
    Assert.assertEquals(m.frame.getPaddingTop() + m.dp(6), lp.topMargin);
    Assert.assertEquals(1f, m.selectionBar.getAlpha(), 0f);
    captureWindow(m.getWindow().getDecorView(), "selected173");
    m.back();
    Assert.assertFalse(m.selecting);
    Assert.assertFalse(dock.picking);
    first.performLongClick();
    m.go(1);
    m.go(0);
    idle();
    Assert.assertTrue(m.selected.isEmpty());
    Assert.assertSame(first, m.homeRecent.getChildAt(0));
    Assert.assertEquals(View.GONE, m.selectionBar.getVisibility());
    Assert.assertNull(first.getStateDescription());
  }

  @Test
  public void folderSortKeepsLayout() throws Exception {
    Main m = start();
    File a = new File(m.root, "A"), b = new File(m.root, "B");
    a.mkdirs();
    b.mkdirs();
    m.prefs
        .edit()
        .putBoolean("folderView", true)
        .putBoolean("grid", false)
        .putBoolean("grid:" + a, true)
        .putBoolean("grid:" + b, false)
        .putInt("sort:" + a, 2)
        .putInt("sort:" + b, 3)
        .apply();
    m.openDir(a);
    Assert.assertFalse(m.grid);
    Assert.assertEquals(2, m.sort);
    m.changeLayout();
    m.openDir(b);
    Assert.assertTrue(m.grid);
    Assert.assertEquals(3, m.sort);
    m.changeLayout();
    m.openDir(a);
    Assert.assertFalse(m.grid);
    Assert.assertEquals(2, m.sort);
    m.category = 0;
    m.go(4);
    Assert.assertTrue(m.grid);
    m.openDir(b);
    Assert.assertFalse(m.grid);
    Assert.assertEquals(3, m.sort);
  }

  @Test
  public void startPageDefaultIsHome() {
    Main m = start();
    Assert.assertEquals(0, m.page);
  }

  Main launchAgain() {
    controller.pause().stop().destroy();
    idle();
    return start();
  }

  @Test
  public void startPageHonoursFreshLaunchAndRotation() throws Exception {
    Main m = start();
    Assert.assertEquals("home", StartPage.key(m));
    File work = new File(m.root, "Work");
    Assert.assertTrue(work.mkdir());
    m.openDir(work);
    m.prefs.edit().putBoolean("start", true).apply();
    m = launchAgain();
    Assert.assertEquals(1, m.page);
    Assert.assertEquals(work, m.dir);
    m.settings();
    click(m, "General");
    click(m, "Start page");
    click(m, "Choose folder");
    click(m, "Up to Internal storage");
    click(m, "Work");
    click(m, "Use this folder");
    Assert.assertEquals(22, m.settingsUi.screen);
    Assert.assertEquals(work, StartPage.saved(m));
    m.close();
    m.openDir(m.root);
    controller.recreate();
    m = controller.get();
    Assert.assertEquals(m.root, m.dir);
    m = launchAgain();
    Assert.assertEquals(1, m.page);
    Assert.assertEquals(work, m.dir);
    Assert.assertTrue(work.delete());
    m = launchAgain();
    Assert.assertEquals(0, m.page);
    Assert.assertEquals("folder", StartPage.key(m));
    Assert.assertTrue(work.mkdir());
    m = launchAgain();
    Assert.assertEquals(work, m.dir);
    m.settings();
    click(m, "General");
    click(m, "Start page");
    click(m, "Starred");
    m = launchAgain();
    Assert.assertEquals(2, m.page);
    m.settings();
    click(m, "General");
    click(m, "Start page");
    click(m, "Images");
    m = launchAgain();
    Assert.assertEquals(4, m.page);
    Assert.assertEquals(0, m.category);
  }

  @Test
  public void startPageCanOpenConnectedFolderAndHandleRevokedAccess() throws Exception {
    Main m = start();
    Robolectric.setupContentProvider(TestCloud.class, "test.start");
    android.net.Uri uri =
        android.provider.DocumentsContract.buildTreeDocumentUri("test.start", "root");
    int read = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION;
    m.getContentResolver().takePersistableUriPermission(uri, read);
    m.providers.remember(uri, "Road trip");
    m.settings();
    click(m, "General");
    click(m, "Start page");
    click(m, "Road trip");
    Assert.assertEquals(uri, StartPage.apply(m));
    m = launchAgain();
    Assert.assertNotNull(m.providers.current);
    Assert.assertEquals(uri, m.providers.current.tree);
    m.getContentResolver().releasePersistableUriPermission(uri, read);
    m = launchAgain();
    Assert.assertNull(m.providers.current);
    Assert.assertEquals(0, m.page);
  }

  @Test
  public void startPagePathAndDriveValidation() throws Exception {
    Main m = start();
    File work = new File(m.root, "Work");
    Assert.assertTrue(work.mkdir());
    m.settings();
    click(m, "General");
    click(m, "Start page");
    click(m, "Choose folder");
    idle();
    java.util.ArrayList<View> found = new java.util.ArrayList<>();
    m.dialog
        .getWindow()
        .getDecorView()
        .findViewsWithText(found, "Folder path", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
    android.widget.EditText input = (android.widget.EditText) found.get(0);
    input.setText("/sdcard/../private");
    click(m, "Use this folder");
    Assert.assertNotNull(input.getError());
    Assert.assertEquals("home", StartPage.key(m));
    input.setText("/sdcard/Work");
    click(m, "Use this folder");
    Assert.assertEquals(work, StartPage.saved(m));
    File card = java.nio.file.Files.createTempDirectory("volume").toFile().getCanonicalFile();
    try {
      Volumes.Drive first = new Volumes.Drive(card, "sd1", "Test card", true);
      m.volumes.replace(java.util.Map.of(card, first));
      StartPage.select(m.settingsUi, card);
      Assert.assertEquals(card, StartPage.saved(m));
      m.volumes.replace(
          java.util.Map.of(card, new Volumes.Drive(card, "sd2", "Other card", false)));
      Assert.assertNull(StartPage.saved(m));
      m.volumes.replace(java.util.Map.of());
      Assert.assertNull(StartPage.saved(m));
      m.volumes.replace(java.util.Map.of(card, first));
      Assert.assertEquals(card, StartPage.saved(m));
    } finally {
      m.volumes.replace(java.util.Map.of());
      Disk.erase(card);
    }
  }

  @Test
  public void homeMetersFollowMountedDrives() throws Exception {
    Main m = start();
    Assert.assertTrue(m.driveMeters.isEmpty());
    File card = java.nio.file.Files.createTempDirectory("sd").toFile().getCanonicalFile();
    File usb = java.nio.file.Files.createTempDirectory("usb").toFile().getCanonicalFile();
    try {
      Volumes.Drive first = new Volumes.Drive(card, "sd", "SD card", false);
      Volumes.Drive second = new Volumes.Drive(usb, "usb", "USB drive", true);
      m.prefs.edit().putStringSet("volumePins", java.util.Set.of("usb", "offline")).apply();
      m.volumes.replace(java.util.Map.of(card, first, usb, second));
      idle();
      Assert.assertEquals(2, m.driveMeters.size());
      DriveMeter meter = m.driveMeters.get(0);
      Assert.assertEquals(second, meter.drive);
      Assert.assertSame(m.storageCard, meter.row.getParent());
      m.styleStorage();
      Assert.assertFalse(m.storageCard.isClickable());
      Assert.assertTrue(m.storageCard.getClipToOutline());
      Assert.assertNull(m.internalStorageRow.getBackground());
      Assert.assertNull(meter.row.getBackground());
      Assert.assertFalse(m.storageCard.getBackground() instanceof android.graphics.drawable.RippleDrawable);
      Assert.assertSame(m.storageCard, m.internalStorageRow.getParent());
      Assert.assertTrue(m.internalStorageRow.getForeground() instanceof android.graphics.drawable.RippleDrawable);
      for (DriveMeter drive : m.driveMeters) {
        Assert.assertTrue(drive.row.getForeground() instanceof android.graphics.drawable.RippleDrawable);
        Assert.assertNotSame(m.internalStorageRow.getForeground(), drive.row.getForeground());
      }
      meter.update(1000, 250);
      Assert.assertEquals(750, meter.gauge.getProgress());
      Assert.assertEquals(m.size(750) + " / " + m.size(1000), meter.amount.getText().toString());
      meter.update(0, 0);
      Assert.assertEquals("Unavailable", meter.amount.getText().toString());
      Assert.assertEquals(View.INVISIBLE, meter.gauge.getVisibility());
      meter.update(1000, 1200);
      Assert.assertEquals(0, meter.gauge.getProgress());
      Assert.assertTrue(meter.row.performClick());
      Assert.assertEquals(usb, m.dir);
      m.volumes.replace(java.util.Map.of(card, first));
      m.go(0);
      Assert.assertEquals(1, m.driveMeters.size());
      Assert.assertEquals(card, m.driveMeters.get(0).drive.root);
      m.volumes.replace(java.util.Map.of());
      Assert.assertTrue(m.driveMeters.isEmpty());
    } finally {
      m.volumes.replace(java.util.Map.of());
      Disk.erase(card);
      Disk.erase(usb);
    }
  }

  @Test
  public void storageMeterAndRoute() throws Exception {
    Main m = start();
    snap(m, "meter");
    Assert.assertEquals(m.size(m.root.getTotalSpace()) + " total", m.homeTotal.getText());
    m.updateStorage(1000, 250);
    Assert.assertEquals(750, m.gauge.getProgress());
    Assert.assertEquals(m.size(750), m.homeUsed.getText());
    Assert.assertEquals(m.size(250), m.homeFree.getText());
    m.updateStorage(0, 0);
    Assert.assertEquals(0, m.gauge.getProgress());
    m.internalStorageRow.performClick();
    Assert.assertEquals(1, m.page);
    Assert.assertEquals(m.root, m.dir);
  }

  @Test
  @Config(qualifiers = "w1280dp-h800dp-land-320dpi", sdk = 37)
  public void fixedDockMatchesRailAndUsesSoftAmoledHighlights() throws Exception {
    Main m = start();
    for (int mode : new int[] {1, 2, 3, 4}) {
      m.prefs.edit().putInt("mode", mode).putBoolean("floatingDock", false).apply();
      m.colors();
      m.go(2);
      idle();
      Assert.assertTrue(m.side.wide());
      Assert.assertEquals(m.panel, m.dockMotion.surface());
      Assert.assertEquals(mode >= 3 ? m.chip : m.accent, m.dockMotion.highlight);
      Assert.assertEquals(mode >= 3 ? m.accent : m.onAccent, m.dockMotion.onHighlight);
      snap(m, "fixedRail" + mode);
      m.dockMotion.fixed = 0;
      Assert.assertEquals(m.raised, m.dockMotion.surface());
    }
  }

  @Test
  public void fixedDockRespectsInsetsAndPersists() throws Exception {
    Main m = start();
    snap(m, "beforeFixed");
    Assert.assertEquals(0f, m.dockMotion.fixed, 0f);
    Dock original = m.dock;
    m.settings();
    click(m, "Navigation bars");
    click(m, "Floating navigation bar");
    idle();
    Assert.assertSame(original, m.dock);
    m.close();
    controller.recreate();
    m = controller.get();
    Assert.assertEquals(1f, m.dockMotion.fixed, 0f);
    for (int page : new int[] {0, 1, 2, 3, 6}) {
      m.go(page);
      snap(m, "fixed" + page);
      for (int width : new int[] {320, 360, 412, 768}) {
        for (int bottom : new int[] {24, 48}) {
          int w = m.dp(width), h = m.dp(800);
          m.frame.dispatchApplyWindowInsets(
              new WindowInsets.Builder()
                  .setInsets(
                      WindowInsets.Type.systemBars(), Insets.of(0, m.dp(32), 0, m.dp(bottom)))
                  .build());
          m.frame.measure(
              View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
              View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
          m.frame.layout(0, 0, w, h);
          Assert.assertEquals(w, m.dock.getWidth());
          Assert.assertEquals(0f, m.dock.getElevation(), 0f);
          Assert.assertEquals(h - m.dp(bottom), m.footer.getBottom());
          Assert.assertEquals(
              m.footer.getTop(),
              m.frame.getChildAt(m.frame.indexOfChild(m.footer) - 1).getBottom());
          for (int i = 0; i < m.dock.getChildCount(); i++) {
            View target = m.dock.getChildAt(i);
            Assert.assertTrue(target.getLeft() >= 0 && target.getRight() <= w);
            Assert.assertTrue(target.getHeight() >= m.dp(48));
          }
        }
      }
    }
    m.go(0);
    m.settings();
    click(m, "Navigation bars");
    click(m, "Floating navigation bar");
    idle();
    Assert.assertEquals(0f, m.dockMotion.fixed, 0f);
    Assert.assertEquals(m.dp(82), m.homeScroll.getPaddingBottom());
  }

  void awaitEditor(DocumentActivity a) throws Exception {
    a.io.submit(() -> {}).get(4, TimeUnit.SECONDS);
    idle();
  }

  @Test
  public void editorAcceptsTabKeysAndCommittedTabs() throws Exception {
    Main m = start();
    File f = new File(m.root, "indent.txt");
    java.nio.file.Files.writeString(f.toPath(), "one\ntwo");
    m.open(f);
    android.content.Intent intent = Shadows.shadowOf(m).getNextStartedActivity();
    org.robolectric.android.controller.ActivityController<DocumentActivity> screen =
        Robolectric.buildActivity(DocumentActivity.class, intent).setup();
    DocumentActivity a = screen.get();
    try {
      awaitEditor(a);
      a.edit.requestFocus();
      a.edit.setSelection(4);
      for (int action : new int[] {KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP})
        Assert.assertTrue(a.edit.dispatchKeyEvent(new KeyEvent(action, KeyEvent.KEYCODE_TAB)));
      Assert.assertEquals("one\n\ttwo", a.edit.getText().toString());
      Assert.assertEquals(5, a.edit.getSelectionStart());
      Assert.assertTrue(a.edit.hasFocus());
      Assert.assertTrue(a.dirty);
      android.view.inputmethod.InputConnection keyboard =
          a.edit.onCreateInputConnection(new android.view.inputmethod.EditorInfo());
      keyboard.commitText("\t", 1);
      Assert.assertEquals("one\n\t\ttwo", a.edit.getText().toString());
      keyboard.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB));
      keyboard.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_TAB));
      keyboard.performEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_NEXT);
      action(a.tools, "Insert tab").performClick();
      Assert.assertEquals("one\n\t\t\t\t\ttwo", a.edit.getText().toString());
      a.edit.setSelection(3, 0);
      a.edit.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB));
      Assert.assertEquals(1, a.edit.getSelectionStart());
      a.save();
      awaitEditor(a);
      Assert.assertEquals("\t\n\t\t\t\t\ttwo", java.nio.file.Files.readString(f.toPath()));
    } finally {
      screen.pause().stop().destroy();
    }
  }

  @Test
  public void editorProtectsChangesAndSupportsFind() throws Exception {
    Main m = start();
    File f = new File(m.root, "sample.txt");
    java.nio.file.Files.writeString(f.toPath(), "\ufeffalpha\r\nbeta");
    m.open(f);
    Assert.assertNull(m.dialog);
    android.content.Intent intent = Shadows.shadowOf(m).getNextStartedActivity();
    org.robolectric.android.controller.ActivityController<DocumentActivity> screen =
        Robolectric.buildActivity(DocumentActivity.class, intent).setup();
    DocumentActivity a = screen.get();
    try {
      awaitEditor(a);
      Assert.assertTrue(a.bom);
      a.query.setText("beta");
      a.search(false);
      Assert.assertEquals(7, a.edit.getSelectionStart());
      a.edit.append("!");
      Assert.assertTrue(a.dirty);
      a.save();
      awaitEditor(a);
      Assert.assertEquals("\ufeffalpha\r\nbeta!", java.nio.file.Files.readString(f.toPath()));
      java.nio.file.Files.writeString(f.toPath(), "other app");
      a.edit.append(" draft");
      a.save();
      awaitEditor(a);
      Assert.assertTrue(a.dirty);
      Assert.assertTrue(a.edit.isEnabled());
      Assert.assertEquals("other app", java.nio.file.Files.readString(f.toPath()));
      a.back();
      Assert.assertTrue(
          org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog().isShowing());
    } finally {
      screen.pause().stop().destroy();
    }
  }

  @Test
  public void defaultViewerAndGenericAttachments() throws Exception {
    Main m = start();
    for (String mime :
        new String[] {
          "image/jpeg",
          "video/mp4",
          "text/plain",
          "application/pdf",
          "application/zip",
          "application/json",
          "application/octet-stream"
        }) {
      android.content.Intent view =
          new android.content.Intent(android.content.Intent.ACTION_VIEW)
              .setDataAndType(android.net.Uri.parse("content://chat.provider/item/123"), mime)
              .setPackage(m.getPackageName())
              .addFlags(1);
      Assert.assertEquals(
          AttachmentPlayer.class.getName(),
          view.resolveActivity(m.getPackageManager()).getClassName());
    }
    Assert.assertEquals(
        "application/pdf",
        AttachmentPlayer.detect(
            "application/octet-stream",
            "unknown",
            new ByteArrayInputStream("%PDF-1.7".getBytes())));
    Assert.assertTrue(
        AttachmentPlayer.audio(
            AttachmentPlayer.detect(
                "application/octet-stream", "123", new ByteArrayInputStream("fLaC".getBytes()))));
    Assert.assertEquals(
        "image/*",
        AttachmentPlayer.detect(
            "application/octet-stream",
            "unknown",
            new ByteArrayInputStream(new byte[] {-1, -40, -1})));
    Assert.assertThrows(
        IOException.class,
        () ->
            DocumentActivity.read(new ByteArrayInputStream(new byte[DocumentActivity.LIMIT + 1])));
  }

  @Test
  public void customHomePreviewAndRestore() throws Exception {
    Main m = start();
    m.settings();
    click(m, "Home layout");
    click(m, "Reorder Quick access");
    click(m, "Storage tools");
    click(m, "Storage");
    m.settingsUi.back();
    click(m, "Recent files visibility");
    click(m, "Starred visibility");
    click(m, "Preview");
    idle();
    Assert.assertTrue(m.previewHome);
    Assert.assertNull(action(m.frame, "Storage"));
    Assert.assertNotNull(action(m.frame, "Clean up"));
    Assert.assertNull(action(m.frame, "All recent files"));
    Assert.assertNotNull(action(m.frame, "All starred files"));
    Assert.assertEquals(HomeLayout.QUICK, new HomeLayout(m).order.get(3).intValue());
    m.back();
    idle();
    Assert.assertEquals(14, m.settingsUi.screen);
    click(m, "Restore default layout");
    m.close();
    idle();
    Assert.assertNotNull(action(m.frame, "Storage"));
    Assert.assertNotNull(action(m.frame, "All recent files"));
    Assert.assertNull(action(m.frame, "All starred files"));
  }

  @Test
  public void homeReturnsAndFloatingSearch() throws Exception {
    Main m = start();
    snap(m, "homeBeforeSearch");
    android.graphics.drawable.GradientDrawable fade =
        (android.graphics.drawable.GradientDrawable) m.footer.getBackground();
    Assert.assertEquals(0, Color.alpha(fade.getColors()[0]));
    m.internalStorageRow.performClick();
    Assert.assertEquals(1, m.page);
    m.back();
    for (int i = 0; i < 6; i++) {
      m.category = i;
      m.go(4);
      m.back();
    }
    idle();
    Assert.assertEquals(0, m.page);
    Assert.assertEquals(1f, m.homeScroll.getAlpha(), .001);
    Assert.assertEquals(0f, m.homeScroll.getTranslationX(), .001);
    Assert.assertNull(m.homeScroll.getClipBounds());
    action(m.frame, "Search files").performClick();
    idle();
    Assert.assertTrue(m.header instanceof SearchBar);
    action(m.frame, "PDF documents").performClick();
    idle();
    Assert.assertEquals("ext:pdf", m.query);
    m.back();
    idle();
    Assert.assertEquals(0, m.page);
    Assert.assertEquals(1f, action(m.frame, "Search files").getAlpha(), .001);
  }

  @Test
  public void quickAccessIconsPersistWithoutChangingTheFolder() throws Exception {
    Main m = start();
    int layout = new HomeLayout(m).key();
    int mask = QuickAccess.mask(m);
    View downloads = action(m.body, "Downloads");
    Assert.assertTrue(downloads.performLongClick());
    idle();
    PickerPanel picker = (PickerPanel) org.robolectric.shadows.ShadowDialog.getLatestDialog();
    action(picker.box, "Code icon").performClick();
    action(picker.box, "Save").performClick();
    idle();
    Assert.assertEquals(R.drawable.ic_code, QuickAccess.icon(m, 1));
    Assert.assertNotEquals(layout, new HomeLayout(m).key());
    Assert.assertEquals(mask, QuickAccess.mask(m));
    m.render();
    idle();
    m.settings();
    click(m, "Home layout");
    click(m, "Quick access");
    action(m.settingsUi.box, "Downloads").performLongClick();
    picker = (PickerPanel) org.robolectric.shadows.ShadowDialog.getLatestDialog();
    Assert.assertTrue(action(picker.box, "Code icon").isSelected());
    action(picker.box, "Videos icon").performClick();
    action(picker.box, "Cancel").performClick();
    Assert.assertEquals(R.drawable.ic_code, QuickAccess.icon(m, 1));
    action(m.settingsUi.box, "Downloads").performLongClick();
    picker = (PickerPanel) org.robolectric.shadows.ShadowDialog.getLatestDialog();
    action(picker.box, "Default icon").performClick();
    action(picker.box, "Save").performClick();
    Assert.assertEquals(QuickAccess.icons[1], QuickAccess.icon(m, 1));
    Assert.assertEquals(mask, QuickAccess.mask(m));
    m.close();
  }

  @Test
  public void quickAccessAndLockSettings() throws Exception {
    Main m = start();
    m.settings();
    Assert.assertNull(action(m.settingsUi.box, "Secure Folder"));
    click(m, "Privacy & Security");
    click(m, "Secure Folder");
    Assert.assertEquals(13, m.settingsUi.screen);
    Assert.assertEquals(0, m.page);
    Assert.assertFalse(m.secure.unlocked);
    m.settingsUi.back();
    m.settingsUi.back();
    click(m, "Home layout");
    click(m, "Quick access");
    click(m, "Import");
    click(m, "Camera");
    Assert.assertEquals(10, QuickAccess.mask(m));
    m.close();
    idle();
    Assert.assertNotNull(action(m.frame, "Camera"));
    Assert.assertNull(action(m.frame, "Import"));
    Assert.assertNotNull(action(m.frame, "Downloads"));
    m.settings();
    click(m, "Behaviour");
    Assert.assertNull(action(m.settingsUi.box, "Vibrate on selection"));
  }

  private static ByteArrayInputStream officeZip(String... entries) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(out)) {
      for (int i = 0; i < entries.length; i += 2) {
        zip.putNextEntry(new java.util.zip.ZipEntry(entries[i]));
        zip.write(entries[i + 1].getBytes(java.nio.charset.StandardCharsets.UTF_8));
        zip.closeEntry();
      }
    }
    return new ByteArrayInputStream(out.toByteArray());
  }

  @Test
  public void officeLayoutUsesWorkbookOrderAndEscapesCellText() throws Exception {
    File cache = RuntimeEnvironment.getApplication().getCacheDir();
    try (OfficeLayout layout = new OfficeLayout(cache, officeZip(
        "xl/workbook.xml",
        "<workbook xmlns:r='urn:test/relationships'><sheets><sheet name='Costs' r:id='r2'/></sheets></workbook>",
        "xl/_rels/workbook.xml.rels",
        "<Relationships><Relationship Id='r2' Target='worksheets/sheet2.xml'/></Relationships>",
        "xl/worksheets/sheet2.xml",
        "<worksheet><sheetData><row r='1'><c r='A1' t='inlineStr'><is><t>&lt;script&gt;</t></is></c></row></sheetData><mergeCells><mergeCell ref='A1:B1'/></mergeCells></worksheet>"))) {
      Assert.assertEquals("Costs", layout.titles.get(0));
      String html = layout.render(0);
      Assert.assertTrue(html.contains("colspan=2"));
      Assert.assertTrue(html.contains("&lt;script&gt;"));
      Assert.assertFalse(html.contains("<script>"));
    }
  }

  @Test
  public void officeWordLayoutKeepsTablesAndEmphasis() throws Exception {
    File cache = RuntimeEnvironment.getApplication().getCacheDir();
    try (OfficeLayout layout = new OfficeLayout(cache, officeZip("word/document.xml",
        "<document><body><tbl><tr><tc><p><r><rPr><b/></rPr><t>Budget</t></r></p></tc></tr></tbl></body></document>"))) {
      String html = layout.render(0);
      Assert.assertTrue(html.contains("<table"));
      Assert.assertTrue(html.contains("font-weight:bold"));
      Assert.assertTrue(html.contains("Budget"));
    }
  }

  @Test
  public void officeSheetsPreserveGapsAndQuotedValues() throws Exception {
    var sections = OfficePreview.sections(officeZip(
        "xl/sharedStrings.xml", "<sst><si><t>A,\"B\"</t></si></sst>",
        "xl/worksheets/sheet1.xml",
        "<sheet><row r='2'><c r='B2' t='s'><v>0</v></c><c r='D2'><v>42</v></c></row></sheet>"));
    Assert.assertEquals("\r\n,\"A,\"\"B\"\"\",,\"42\"\r\n", sections.get(0).csv);
    Assert.assertEquals("Hello world", OfficePreview.read(officeZip(
        "content.xml", "<doc><p>Hello <span>world</span></p></doc>")));
  }

  @Test
  public void officeSlidesKeepSeparateSections() throws Exception {
    var slides = OfficePreview.sections(officeZip(
        "ppt/slides/slide10.xml", "<slide><p><t>Ten</t></p></slide>",
        "ppt/slides/slide2.xml", "<slide><p><t>Two</t></p></slide>"));
    Assert.assertEquals("Two", slides.get(0).text);
    Assert.assertEquals(2, slides.size());
    Assert.assertEquals("Ten", slides.get(1).text);
  }

  @Test
  public void previewOfficeText() throws Exception {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(out)) {
      zip.putNextEntry(new java.util.zip.ZipEntry("word/document.xml"));
      zip.write(
          "<w:document xmlns:w='test'><w:p><w:t>One</w:t></w:p><w:p><w:t>Two</w:t></w:p></w:document>"
              .getBytes());
      zip.closeEntry();
    }
    Assert.assertEquals(
        "One\nTwo", OfficePreview.read(new ByteArrayInputStream(out.toByteArray())));
  }

  @Test
  public void openingSharedTextDoesNotRequireStorageAccess() throws Exception {
    Storage.allowed = false;
    android.net.Uri uri = android.net.Uri.parse("content://chat/document/a.txt");
    android.content.Intent intent =
        new android.content.Intent(android.content.Intent.ACTION_VIEW)
            .setDataAndType(uri, "text/plain")
            .addFlags(1);
    controller = Robolectric.buildActivity(AttachmentPlayer.class, intent).setup();
    Main m = controller.get();
    Assert.assertFalse(m.all);
    android.content.Intent next = null;
    for (int i = 0; i < 30 && next == null; i++) {
      Thread.sleep(15);
      idle();
      next = Shadows.shadowOf(m).getNextStartedActivity();
    }
    Assert.assertNotNull(next);
    Assert.assertEquals(uri, next.getData());
    Assert.assertNull(next.getStringExtra("path"));
    Shadows.shadowOf(m.getContentResolver())
        .registerInputStream(uri, new ByteArrayInputStream("shared attachment".getBytes()));
    org.robolectric.android.controller.ActivityController<DocumentActivity> screen =
        Robolectric.buildActivity(DocumentActivity.class, next).setup();
    try {
      DocumentActivity a = screen.get();
      awaitEditor(a);
      Assert.assertEquals("shared attachment", a.edit.getText().toString());
      a.edit.append(" changed");
      a.save();
      Assert.assertEquals(
          android.content.Intent.ACTION_CREATE_DOCUMENT,
          Shadows.shadowOf(a).getNextStartedActivity().getAction());
    } finally {
      screen.pause().stop().destroy();
    }
  }

  @Test
  public void viewerChoicesStayLocalAndPersist() throws Exception {
    Main m = start();
    for (int i = 0; i < 6; i++) {
      for (String ext : Viewers.samples[i])
        Assert.assertEquals(i, Viewers.type(new File("f." + ext)));
    }
    Assert.assertEquals(-1, Viewers.type(new File("test.apk")));
    m.settings();
    click(m, "Behaviour");
    click(m, "Swipe to seek");
    Assert.assertFalse(m.navx.pref("videoSeek", true));
    Assert.assertTrue(m.navx.pref("videoVolume", true));
    m.close();
    m.settings();
    click(m, "General");
    click(m, "Default apps");
    click(m, "Text files");
    click(m, "Always ask");
    m.close();
    idle();
    controller.recreate();
    m = controller.get();
    Assert.assertEquals("ask", Viewers.current(m, 4));
    File file = new File(m.root, "hello.txt");
    java.nio.file.Files.writeString(file.toPath(), "hello");
    m.open(file);
    click(m, "Lilac Editor");
    android.content.Intent editor = Shadows.shadowOf(m).getNextStartedActivity();
    Assert.assertEquals(DocumentActivity.class.getName(), editor.getComponent().getClassName());
    Assert.assertEquals(file.getPath(), editor.getStringExtra("path"));
    m.prefs.edit().putString(Viewers.key(4), "missing.viewer").apply();
    m.open(file);
    waitFor(m, "Choose another app");
  }

  @Test
  public void photoCopiesAreVerifiedAndBatchCanBeUndone() throws Exception {
    Main m = start();
    File camera = new File(m.root, "DCIM/Camera");
    camera.mkdirs();
    File first = new File(camera, "first.jpg");
    File second = new File(m.root, "edited.jpg");
    File third = new File(m.root, "copy.jpg");
    File fourth = new File(m.root, "unique.jpg");
    byte[] data = new byte[9500];
    java.nio.file.Files.write(first.toPath(), data);
    java.nio.file.Files.write(second.toPath(), data);
    java.nio.file.Files.write(third.toPath(), data);
    data[9000] = 1;
    java.nio.file.Files.write(fourth.toPath(), data);
    java.nio.file.Files.write(new File(m.root, "ignore.txt").toPath(), data);
    Duplicates.photos(m, m.root);
    Duplicates ui = m.comparing;
    Assert.assertEquals(1, ui.photoFilter);
    ui.rule = 1; // Camera first, independent of filesystem timestamps.
    ui.picker.scan.performClick();
    ui.job.get(5, TimeUnit.SECONDS);
    idle();
    Assert.assertEquals(4, ui.result.count);
    Assert.assertEquals(1, ui.visible.size());
    DuplicateScan.Group group = ui.visible.get(0);
    Assert.assertEquals(3, group.files.size());
    Assert.assertEquals(first, ui.preferred(group).file);
    ui.selectPhotos();
    Assert.assertEquals(2, ui.chosen.size());
    click(m, "Review · 2 · " + m.size(19000));
    m.prefs.edit().putStringSet("stars", java.util.Set.of(third.getPath())).apply();
    ui.move();
    waitJob(m);
    Assert.assertTrue(first.exists() && third.exists() && fourth.exists());
    Assert.assertFalse(second.exists());
    Assert.assertEquals(1, ui.lastBatch.size());
    click(m, "Undo last batch · 1");
    waitJob(m);
    Assert.assertTrue(second.exists());
    Assert.assertEquals(9500, second.length());
  }

  @Test
  public void browseSessionAudioReturnKeepsRowsAndAnchor() throws Exception {
    Main m = start();
    File music = new File(m.root, "Music");
    music.mkdirs();
    for (int i = 0; i < 292; i++) new File(music, "song" + i + ".mp3").createNewFile();
    m.homeIndex.invalidate();
    m.category = 2;
    m.go(4);
    treeReady(m);
    android.widget.GridView grid = m.listView;
    FileRows rows = (FileRows) grid.getAdapter();
    Assert.assertEquals(292, rows.getCount());
    grid.setSelectionFromTop(130, -12);
    idle();
    int offset = grid.getChildAt(0).getTop();
    int anchor = grid.getFirstVisiblePosition();
    Assert.assertTrue(anchor > 0);
    for (int i = 0; i < 3; i++) {
      controller.pause().stop();
      m.onTrimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN);
      controller.restart().start().resume();
      Assert.assertSame(grid, m.listView);
      treeReady(m);
      Assert.assertSame(rows, m.listView.getAdapter());
      Assert.assertEquals(0, rows.revision);
      Assert.assertEquals(anchor, grid.getFirstVisiblePosition());
      Assert.assertEquals(offset, grid.getChildAt(0).getTop());
    }
    controller.pause();
    File removed = rows.getItem(anchor + 1);
    Assert.assertTrue(removed.delete());
    controller.resume();
    treeReady(m);
    treeReady(m);
    Assert.assertSame(grid, m.listView);
    Assert.assertEquals(291, rows.getCount());
    Assert.assertFalse(rows.data.contains(removed));
  }

  @Test
  public void browseSessionLargeFolderReusesMetadata() throws Exception {
    Main m = start();
    File folder = new File(m.root, "BrowseCache");
    Assert.assertTrue(folder.mkdir());
    for (int i = 0; i < 3500; i++) new File(folder, "item" + i + ".txt").createNewFile();
    m.openDir(folder);
    treeReady(m);
    android.widget.GridView grid = m.listView;
    Assert.assertEquals(3500, grid.getCount());
    FileRows rows = (FileRows) grid.getAdapter();
    File first = rows.getItem(0);
    FileCell cell = (FileCell) rows.getView(0, null, grid);
    for (int i = 1; i < rows.getCount(); i += 20) rows.getView(i, cell, grid);
    rows.getView(0, cell, grid);
    Assert.assertEquals(first, cell.file);
    Assert.assertSame(rows, grid.getAdapter());
    Assert.assertEquals(0, rows.revision);
  }

  @Test
  public void browseSessionDisplacedPreviewRetriesWhileVisible() throws Exception {
    Main m = start();
    m.page = 4;
    m.category = 0;
    File photo = new File(m.root, "visible.png");
    try (OutputStream out = new FileOutputStream(photo)) {
      Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
          .compress(Bitmap.CompressFormat.PNG, 100, out);
    }
    android.widget.ImageView view = new android.widget.ImageView(m);
    m.put(m.body, view, 64, 48, 0);
    CountDownLatch gate = new CountDownLatch(1);
    m.thumbs.submit(() -> gate.await(5, TimeUnit.SECONDS));
    Future<?> requested;
    try {
      requested = m.thumb(view, photo, 0, photo.lastModified(), photo.length());
      for (int i = 0; i < 70; i++) m.thumbs.execute(() -> {});
    } finally {
      gate.countDown();
    }
    for (int i = 0; i < 50 && !requested.isDone(); i++) {
      Thread.sleep(10);
      idle();
    }
    requested.get(2, TimeUnit.SECONDS);
    idle();
    Assert.assertTrue(view.getDrawable() instanceof android.graphics.drawable.BitmapDrawable);
  }

  @Test
  public void browseSessionFastScrollNeverDropsVisibleRows() throws Exception {
    Main m = start();
    m.page = 4;
    m.category = 0;
    Bitmap source = Bitmap.createBitmap(320, 240, Bitmap.Config.ARGB_8888);
    source.eraseColor(Color.GREEN);
    File still = new File(m.root, "pinned.webp");
    try (OutputStream out = new FileOutputStream(still)) {
      Assert.assertTrue(source.compress(Bitmap.CompressFormat.WEBP_LOSSLESS, 100, out));
    }
    java.util.concurrent.CountDownLatch gate = new java.util.concurrent.CountDownLatch(1);
    m.thumbs.submit(() -> gate.await(5, TimeUnit.SECONDS));
    FileCell pinned = new FileCell(m, false, false).bind(still);
    FileCell moving = new FileCell(m, false, false);
    try {
      for (int i = 0; i < 200; i++) moving.bind(new File(m.root, i + ".jpg"));
      moving.bind(still);
      Assert.assertTrue(m.thumbs.getQueue().size() <= 2);
    } finally {
      gate.countDown();
    }
    m.thumbs.submit(() -> {}).get(5, TimeUnit.SECONDS);
    m.cache.evictAll();
    idle();
    Assert.assertNull(pinned.image.getColorFilter());
    Assert.assertTrue(pinned.image.getDrawable() instanceof android.graphics.drawable.BitmapDrawable);
    moving.bind(new File(m.root, "other.txt"));
    moving.bind(still);
    // No UI loop or worker wait. Previously the generic file icon appeared at this point.
    Assert.assertNull(moving.image.getColorFilter());
    Bitmap mini = ((android.graphics.drawable.BitmapDrawable) moving.image.getDrawable()).getBitmap();
    Assert.assertTrue(mini.getWidth() <= 48);
    Assert.assertTrue(Color.green(mini.getPixel(0, 0)) > 200);
    moving.bind(new File(m.root, "other.txt"));
    m.thumbs.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();
    Assert.assertNotNull(moving.image.getColorFilter());
  }

  @Test
  public void browseSessionPrefetchFollowsDirection() throws Exception {
    Main m = start();
    m.page = 4;
    m.category = 0;
    m.grid = false;
    Bitmap source = Bitmap.createBitmap(240, 200, Bitmap.Config.ARGB_8888);
    source.eraseColor(Color.BLUE);
    java.util.List<File> files = new java.util.ArrayList<>();
    for (int i = 0; i < 32; i++) {
      File file = new File(m.root, "photo" + i + ".jpg");
      try (OutputStream out = new FileOutputStream(file)) {
        source.compress(Bitmap.CompressFormat.JPEG, 90, out);
      }
      files.add(file);
    }
    FileRows rows = new FileRows(m, files, false, 0);
    android.widget.GridView grid = new android.widget.GridView(m);
    grid.setAdapter(rows);
    grid.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY));
    grid.layout(0, 0, 800, 600);
    for (int direction : new int[]{1, -1}) {
      rows.prefetch(grid, 12, 4, direction);
      File target = files.get(direction == 1 ? 16 : 11);
      String key = Main.previewKey(target, 0, target.lastModified(), target.length(),
          PreviewFrame.target(m.dp(64), m.dp(48)));
      for (int i = 0; i < 100 && m.cache.get(key) == null; i++) Thread.sleep(10);
      Assert.assertNotNull(m.cache.get(key));
    }
  }

  @Test
  public void browseSessionReusesEvictedPreview() throws Exception {
    Main m = start();
    m.page = 1;
    File photo = new File(m.root, "sample.png");
    Bitmap source = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
    source.eraseColor(Color.RED);
    try (OutputStream out = new FileOutputStream(photo)) {
      source.compress(Bitmap.CompressFormat.PNG, 100, out);
    }
    android.widget.ImageView image = new android.widget.ImageView(m);
    image.setLayoutParams(new ViewGroup.LayoutParams(64, 64));
    long time = photo.lastModified(), length = photo.length();
    m.thumb(image, photo, 0, time, length).get(5, TimeUnit.SECONDS);
    idle();
    String key = (String) image.getTag();
    Assert.assertNotNull(m.cache.get(key));
    m.onTrimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN);
    Assert.assertNotNull(m.cache.get(key));
    for (int i = 0; i < 100 && m.previews.get(key) == null; i++) Thread.sleep(10);
    Assert.assertNotNull(m.previews.get(key));
    m.cache.evictAll();
    Assert.assertTrue(photo.delete());
    m.thumb(image, photo, 0, time, length).get(5, TimeUnit.SECONDS);
    idle();
    Assert.assertNotNull(m.cache.get(key));
    m.thumb(image, photo, 0, time + 1, length).get(5, TimeUnit.SECONDS);
    Assert.assertNull(m.cache.get((String) image.getTag()));
  }

  @Test
  public void moduleMotionStorageNavigationAndRefresh() throws Exception {
    Main m = start();
    File dir = new File(m.root, "Recordings");
    Assert.assertTrue(dir.mkdir());
    java.nio.file.Files.writeString(new File(dir, "clip.txt").toPath(), "example");
    m.homeIndex.invalidate();
    m.homeIndex.request(m);
    m.homeIndex.worker.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();
    StorageAnalyzer storage = new StorageAnalyzer(m);
    storage.open();
    waitFor(m, "Explore all ▸");
    View usage = action(storage.screen.content, "Folder usage");
    action(storage.body, "Explore all ▸").performClick();
    storage.calculation.get(5, TimeUnit.SECONDS);
    idle();
    Assert.assertTrue(usage.isSelected());
    Assert.assertSame(usage, action(storage.screen.content, "Folder usage"));
    View folder = null;
    for (int i = 0; i < storage.body.getChildCount(); i++) {
      View child = storage.body.getChildAt(i);
      if (child.isClickable()) folder = child;
    }
    Assert.assertNotNull(folder);
    folder.performClick();
    storage.calculation.get(5, TimeUnit.SECONDS);
    idle();
    Assert.assertEquals(dir, storage.folderCursor);
    storage.screen.handleBack();
    storage.screen.handleBack();
    storage.calculation.get(5, TimeUnit.SECONDS);
    idle();
    Assert.assertFalse(usage.isSelected());
    Assert.assertNotNull(action(storage.body, "Explore all ▸"));
    View hero = storage.body.getChildAt(0);
    action(storage.screen.root, "Refresh analysis").performClick();
    Assert.assertSame(hero, storage.body.getChildAt(0));
    Assert.assertEquals(View.VISIBLE, storage.progress.getVisibility());
    m.close();
    idle();
  }

  @Test
  @Config(qualifiers = "w800dp-h412dp-land-420dpi", sdk = 37)
  public void moduleMotionAppFiltersAndRapidBack() throws Exception {
    Main m = start();
    AppManager apps = new AppManager(m);
    apps.loaded = true;
    apps.allApps.add(new AppManager.AppEntry(m.getApplicationInfo(), "Example", 100, false, 0));
    apps.open(false);
    idle();
    View system = action(apps.listPage, "System");
    system.performClick();
    Assert.assertEquals(View.VISIBLE, apps.emptyState.getVisibility());
    action(apps.listPage, "All apps").performClick();
    action(apps.listPage, "Installed").performClick();
    idle();
    Assert.assertSame(system, action(apps.listPage, "System"));
    Assert.assertEquals(1, apps.getCount());
    apps.sortBtn.performClick();
    Assert.assertTrue(apps.sortBySize);
    apps.getView(0, null, apps.listView).performClick();
    apps.screen.handleBack();
    idle();
    Assert.assertNull(apps.activeDetail);
    Assert.assertEquals(View.VISIBLE, apps.listPage.getVisibility());
    Assert.assertEquals(View.GONE, apps.detailPage.getVisibility());
    Assert.assertEquals(1f, apps.listPage.getAlpha(), .001f);
    Assert.assertEquals(0f, apps.listPage.getTranslationX(), .001f);
    m.close();
  }

  @Test
  public void browseSessionToolbox() throws Exception {
    Main m = start();
    m.go(7);
    snap(m, "toolbox263");
    Assert.assertNull(action(m.frame, "Duplicate finder"));
    Assert.assertNull(action(m.frame, "Similar photos"));
    Assert.assertNull(action(m.frame, "Manage & audit"));
    Assert.assertNotNull(action(m.frame, "Storage analyzer"));
    View network = action(m.frame, "Network & sharing");
    Assert.assertTrue(network.getHeight() >= m.dp(88));
    network.performClick();
    idle();
    Assert.assertTrue(WorkspaceScreen.isWorkspaceDialog(m.dialog));
    java.util.ArrayList<View> labels = new java.util.ArrayList<>();
    m.dialog.getWindow().getDecorView().findViewsWithText(labels, "Remote Drives", View.FIND_VIEWS_WITH_TEXT);
    Assert.assertTrue(labels.stream().anyMatch(View::isClickable));
  }

  @Test
  @Config(qualifiers = "w800dp-h412dp-land-420dpi", sdk = 37)
  public void browseSessionPhotoFoldersLandscape() throws Exception {
    Main m = start();
    for (int i = 0; i < 12; i++) new File(m.root, "Trip" + i).mkdirs();
    Duplicates.photos(m, m.root);
    PhotoFolders picker = m.comparing.picker;
    picker.task.get(5, TimeUnit.SECONDS);
    idle();
    picker.filter.setText("trip11");
    Assert.assertEquals(1, picker.getCount());
    Assert.assertTrue(picker.list.getHeight() > m.dp(60));
    captureWindow(m.dialog.getWindow().getDecorView(), "photoFolders263");
  }

  @Test
  public void returnFromViewerPreservesLargeFolderAndDetectsEdits() throws Exception {
    Main m = start();
    File dir = new File(m.root, "Viewer return");
    Assert.assertTrue(dir.mkdir());
    for (int i = 0; i < 600; i++) new File(dir, "entry" + i + ".txt").createNewFile();
    m.openDir(dir);
    treeReady(m);
    for (boolean grid : new boolean[] {false, true}) {
      if (m.grid != grid) m.changeLayout();
      idle();
      android.widget.GridView list = m.listView;
      list.setSelectionFromTop(40 * list.getNumColumns(), -11);
      idle();
      int first = list.getFirstVisiblePosition();
      int top = list.getChildAt(0).getTop();
      FileRows rows = (FileRows) list.getAdapter();
      int revision = rows.revision;
      int generation = m.epoch;
      File item = rows.getItem(first);
      m.open(item);
      controller.pause().stop().restart().start().resume();
      treeReady(m);
      Assert.assertSame(list, m.listView);
      Assert.assertSame(rows, list.getAdapter());
      Assert.assertEquals(generation, m.epoch);
      Assert.assertEquals(revision, rows.revision);
      Assert.assertEquals(first, list.getFirstVisiblePosition());
      Assert.assertEquals(top, list.getChildAt(0).getTop());

      controller.pause();
      java.nio.file.Files.writeString(item.toPath(), "edited " + grid);
      controller.resume();
      treeReady(m);
      treeReady(m);
      Assert.assertSame(list, m.listView);
      Assert.assertTrue(rows.revision > revision);
      Assert.assertEquals(item, rows.getItem(list.getFirstVisiblePosition()));
    }
  }

  @Test
  public void refreshKeepsVisibleFileAndOffset() throws Exception {
    Main m = start();
    File dir = new File(m.root, "Refresh");
    dir.mkdirs();
    for (int i = 0; i < 150; i++) new File(dir, "item" + i + ".txt").createNewFile();
    m.openDir(dir);
    treeReady(m);
    for (boolean tiles : new boolean[] {false, true}) {
      if (m.grid != tiles) m.changeLayout();
      idle();
      android.widget.GridView grid = m.listView;
      int columns = grid.getNumColumns();
      grid.setSelectionFromTop(18 * columns, -13);
      idle();
      int first = grid.getFirstVisiblePosition();
      Assert.assertTrue(first > 0);
      int y = grid.getChildAt(0).getTop();
      File anchor = (File) grid.getItemAtPosition(first);
      for (int i = 0; i < columns * 4; i++) new File(dir, "AAA" + tiles + i).createNewFile();
      Assert.assertTrue(action(m.frame, "Refresh").performClick());
      treeReady(m);
      Assert.assertSame(grid, m.listView);
      Assert.assertEquals(first + columns * 4, grid.getFirstVisiblePosition());
      Assert.assertEquals(anchor, grid.getItemAtPosition(grid.getFirstVisiblePosition()));
      Assert.assertEquals(y, grid.getChildAt(0).getTop());
      m.refreshFiles();
      m.refreshFiles();
      treeReady(m);
      Assert.assertEquals(anchor, grid.getItemAtPosition(grid.getFirstVisiblePosition()));
      Assert.assertEquals(y, grid.getChildAt(0).getTop());
    }
  }

  @Test
  @Config(qualifiers = "w1280dp-h800dp-land-320dpi", sdk = 37)
  public void refreshKeepsIndependentSplitPositions() throws Exception {
    Main m = start();
    File left = new File(m.root, "left"), right = new File(m.root, "right");
    left.mkdirs();
    right.mkdirs();
    for (int i = 0; i < 130; i++) {
      new File(left, "l" + i).createNewFile();
      new File(right, "r" + i).createNewFile();
    }
    m.navx.other = right;
    m.openDir(left);
    treeReady(m);
    m.listView.setSelectionFromTop(42, -12);
    m.navx.second.setSelectionFromTop(72, -18);
    idle();
    Object a = m.listView.getItemAtPosition(m.listView.getFirstVisiblePosition());
    Object b = m.navx.second.getItemAtPosition(m.navx.second.getFirstVisiblePosition());
    for (int n = 0; n < 22; n++) new File(right, "a" + n).createNewFile();
    m.refreshFiles();
    treeReady(m);
    Assert.assertEquals(a, m.listView.getItemAtPosition(m.listView.getFirstVisiblePosition()));
    Assert.assertEquals(
        b, m.navx.second.getItemAtPosition(m.navx.second.getFirstVisiblePosition()));
    Assert.assertEquals(-12, m.listView.getChildAt(0).getTop());
    Assert.assertEquals(-18, m.navx.second.getChildAt(0).getTop());
  }

  @Test
  public void fastScrollReachesBothEndsAndIgnoresShortLists() throws Exception {
    Main m = start();
    for (int i = 0; i < 145; i++) new File(m.root, "item" + i + ".pdf").createNewFile();
    m.go(1);
    snap(m, "scrollStart");
    FastScroll bar = ((FastScroll.Grid) m.listView).bar;
    Assert.assertTrue(bar.shown);
    for (boolean down : new boolean[] {true, false}) {
      long time = SystemClock.uptimeMillis();
      for (int a : new int[] {0, 2, 1}) {
        float y = a == 0 ? bar.y : down ? m.listView.getHeight() : 0;
        MotionEvent e =
            MotionEvent.obtain(time, time + 10, a, m.listView.getWidth() - m.dp(12), y, 0);
        Assert.assertTrue(m.listView.dispatchTouchEvent(e));
        if (a == 2) {
          Assert.assertEquals(down ? 144 : 0, bar.target);
        }
        e.recycle();
      }
      idle();
      snap(m, "scrollEnd");
      Assert.assertNull(m.fastDragging);
      Assert.assertSame(bar.view, m.listView);
      if (down) Assert.assertEquals(144, m.listView.getLastVisiblePosition());
      else Assert.assertEquals(0, m.listView.getFirstVisiblePosition());
    }
    m.prefs.edit().putBoolean("fastScroll", false).apply();
    m.refresh();
    snap(m, "scrollDisabled");
    Assert.assertFalse(((FastScroll.Grid) m.listView).bar.shown);
  }

  @Test
  public void foregroundOnlyTransfersPauseAndCancelBeforeWriting() throws Exception {
    Main m = start();
    java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
    Main.writes.submit(
        () -> {
          go.await(4, TimeUnit.SECONDS);
          return null;
        });
    File source = new File(m.root, "sample.bin");
    source.createNewFile();
    File destination = new File(m.root, "to");
    destination.mkdir();
    m.transferTo(java.util.List.of(source), false, destination);
    Background.Task t = Background.transfer();
    Assert.assertNotNull(t);
    Assert.assertFalse(t.background);
    t.visibility(true);
    go.countDown();
    Assert.assertTrue(t.away);
    t.pause();
    t.visibility(false);
    Assert.assertTrue(t.paused);
    t.cancel();
    waitJob(m);
    Assert.assertTrue(source.exists());
    Assert.assertFalse(new File(destination, source.getName()).exists());
    Assert.assertNull(Background.transfer());
    m.transferTo(java.util.List.of(source), false, destination);
    waitJob(m);
    Assert.assertTrue(new File(destination, source.getName()).exists());
    Assert.assertFalse(m.busy);
  }

  @Test
  public void editorRequiresSpecificMediaSupport() throws Exception {
    android.content.IntentFilter generic =
        new android.content.IntentFilter(android.content.Intent.ACTION_EDIT, "*/*");
    android.content.IntentFilter image =
        new android.content.IntentFilter(android.content.Intent.ACTION_EDIT, "image/*");
    android.content.IntentFilter video =
        new android.content.IntentFilter(android.content.Intent.ACTION_EDIT, "video/mp4");
    Assert.assertFalse(MediaEditors.accepts(generic, "image/png"));
    Assert.assertFalse(MediaEditors.accepts(generic, "video/mp4"));
    Assert.assertTrue(MediaEditors.accepts(image, "image/png"));
    Assert.assertFalse(MediaEditors.accepts(image, "video/mp4"));
    Assert.assertTrue(MediaEditors.accepts(video, "video/mp4"));
    Assert.assertFalse(MediaEditors.accepts(video, "video/webm"));
    Assert.assertFalse(MediaEditors.accepts(null, "video/mp4"));
    Main m = start();
    File local = new File(m.root, "unindexed.mp4");
    Assert.assertTrue(local.createNewFile());
    android.net.Uri uri = MediaEditors.source(m, local, "video/mp4");
    Assert.assertEquals(m.getPackageName() + ".read", uri.getAuthority());
    android.content.Intent request = MediaEditors.edit(uri, "video/mp4");
    Assert.assertEquals(android.content.Intent.ACTION_EDIT, request.getAction());
    Assert.assertEquals(uri, request.getData());
    Assert.assertEquals("video/mp4", request.getType());
    Assert.assertEquals(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION, request.getFlags());
  }

  void checkSeekFeedback() throws Exception {
    Main m = start();
    File clip = new File(m.root, "Clip.mp4");
    Assert.assertTrue(clip.createNewFile());
    m.open(clip);
    MediaStage stage = (MediaStage) m.dialog;
    idle();
    stage.notifyUser("01:23");
    idle();
    Assert.assertEquals(View.VISIBLE, stage.notice.getVisibility());
    Assert.assertTrue(stage.notice.getHeight() > 0);
    Assert.assertTrue(
        stage.notice.getY() + stage.notice.getHeight() < stage.movie.transport.getY());
    Assert.assertTrue(stage.notice.getY() > 0);
    click(m, "Edit a copy");
    idle();
    Assert.assertNotNull(stage.menu);
    stage.back();
    Assert.assertNull(stage.menu);
    Assert.assertSame(stage, m.dialog);
  }

  @Test
  public void seekNoticeClearsPlaybackControls() throws Exception {
    checkSeekFeedback();
  }

  @Test
  @Config(qualifiers = "w892dp-h412dp-land-420dpi", sdk = 37)
  public void landscapeMenusUseTheEndEdge() throws Exception {
    Main m = start();
    android.widget.LinearLayout sheet = m.sheet("File options");
    idle();
    assertEndPanel((View) sheet.getParent());
    m.close();
    File clip = new File(m.root, "Sample.mp4");
    Assert.assertTrue(clip.createNewFile());
    m.open(clip);
    MediaStage stage = (MediaStage) m.dialog;
    idle();
    click(m, "File actions");
    idle();
    assertEndPanel(stage.sidePanel);
    click(m, "All file actions");
    idle();
    Assert.assertNotNull(action(stage.menu, "Tags"));
    stage.back();
    idle();
    Assert.assertNull(stage.menu);
    Assert.assertSame(stage, m.dialog);
  }

  void assertEndPanel(View panel) {
    Assert.assertNotNull(panel);
    View parent = (View) panel.getParent();
    Assert.assertTrue(panel.getLeft() > 0);
    Assert.assertEquals(parent.getWidth(), panel.getRight());
    Assert.assertEquals(parent.getHeight(), panel.getHeight());
  }

  @Test
  public void portraitMenusStillOpenFromBottom() {
    Main m = start();
    View sheet = (View) m.sheet("Options").getParent();
    idle();
    Assert.assertTrue(sheet.getTop() > 0);
    Assert.assertEquals(((View) sheet.getParent()).getHeight(), sheet.getBottom());
  }

  @Test
  @Config(qualifiers = "w892dp-h412dp-land-420dpi", sdk = 37)
  public void landscapeDocumentMenuDispatchesActions() throws Exception {
    Main m = start();
    File file = new File(m.root, "example.txt");
    java.nio.file.Files.writeString(file.toPath(), "A sample document");
    m.open(file);
    var screen =
        Robolectric.buildActivity(
                DocumentActivity.class, Shadows.shadowOf(m).getNextStartedActivity())
            .setup();
    try {
      DocumentActivity editor = screen.get();
      awaitEditor(editor);
      editor.menu();
      idle();
      android.app.Dialog dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog();
      java.util.ArrayList<View> matches = new java.util.ArrayList<>();
      dialog
          .getWindow()
          .getDecorView()
          .findViewsWithText(matches, "Select all", View.FIND_VIEWS_WITH_TEXT);
      Assert.assertEquals(1, matches.size());
      View select = matches.get(0);
      Assert.assertTrue(select.isClickable());
      assertEndPanel((View) select.getParent().getParent());
      select.performClick();
      idle();
      Assert.assertFalse(dialog.isShowing());
      Assert.assertEquals(editor.edit.length(), editor.edit.getSelectionEnd());
      Assert.assertEquals(0, editor.edit.getSelectionStart());
    } finally {
      screen.pause().stop().destroy();
    }
  }

  @Test
  @Config(qualifiers = "w892dp-h412dp-land-420dpi", sdk = 37)
  public void landscapeSeekNoticeClearsPlaybackControls() throws Exception {
    checkSeekFeedback();
  }

  @Test
  public void videoRateSentToBackgroundService() throws Exception {
    Main m = start();
    File clip = new File(m.root, "Rate.mp4");
    Assert.assertTrue(clip.createNewFile());
    m.open(clip);
    Movie movie = ((MediaStage) m.dialog).movie;
    movie.rate = 1.75f;
    movie.playAsBackgroundAudio();
    android.content.Intent intent = Shadows.shadowOf(m).getNextStartedService();
    Assert.assertEquals(1.75f, intent.getFloatExtra("videoRate", 1f), 0f);
    var owner = Robolectric.buildService(MusicService.class).create();
    try {
      MusicService audio = owner.get();
      audio.onStartCommand(intent, 0, 1);
      Assert.assertEquals(1.75f, audio.rate, 0f);
      audio.load(new File(m.root, "Other.mp3"));
      Assert.assertEquals(1f, audio.rate, 0f);
    } finally {
      owner.destroy();
    }
  }

  @Test
  public void sidebarDragDrawer() throws Exception {
    checkSidebarDrag();
  }

  @Test
  @Config(qualifiers = "w892dp-h412dp-land-420dpi", sdk = 37)
  public void sidebarDragRail() throws Exception {
    checkSidebarDrag();
  }

  View sidebarForDrag(Main m) {
    if (m.side.wide()) m.side.bind();
    else m.navx.drawer();
    idle();
    return m.side.wide() ? m.side.links : m.dialog.getWindow().getDecorView();
  }

  void checkSidebarDrag() throws Exception {
    Main m = start();
    m.prefs.edit().putInt(SidebarLayout.VISIBLE, 63).putBoolean("sideExpanded", true)
        .putInt(SidebarLayout.QUICK_MASK, 11).putInt(SidebarLayout.CAT_MASK, 7).apply();
    File alpha = new File(m.root, "Alpha"), beta = new File(m.root, "Beta");
    Assert.assertTrue(alpha.mkdir());
    Assert.assertTrue(beta.mkdir());
    m.star(java.util.List.of(alpha, beta));
    idle();
    View sidebar = sidebarForDrag(m);
    String manage = m.side.wide() ? "Manage storage" : "Other storage & cloud";
    dragShortcut(action(sidebar, manage), -1, false);
    dragShortcut(action(sidebar, "Alpha"), 1, false);
    dragShortcut(action(sidebar, "Import"), 2, false);
    dragShortcut(action(sidebar, "Images"), 1, false);
    dragShortcut(action(sidebar, "Toolbox"), 1, false);
    dragShortcut(action(sidebar, "Recent files"), 1, true);
    Assert.assertEquals(0, m.page);
    Assert.assertEquals(java.util.List.of(1, 3, 2, 0, 4, 5, 6), new SidebarLayout(m).quickOrder());
    Assert.assertEquals(0, (int) new SidebarLayout(m).libraryOrder().get(0));
    java.util.ArrayList<View> headers = new java.util.ArrayList<>();
    sidebar.findViewsWithText(headers, "Quick access", View.FIND_VIEWS_WITH_TEXT);
    dragShortcut(headers.get(0), 5, false);
    m.close();
    m = launchAgain();
    sidebar = sidebarForDrag(m);
    Assert.assertTrue(action(sidebar, manage).getTop() < action(sidebar, "Internal storage").getTop());
    Assert.assertTrue(action(sidebar, "Beta").getTop() < action(sidebar, "Alpha").getTop());
    Assert.assertTrue(action(sidebar, "Camera").getTop() < action(sidebar, "Import").getTop());
    Assert.assertTrue(action(sidebar, "Videos").getTop() < action(sidebar, "Images").getTop());
    Assert.assertTrue(action(sidebar, "Images").getTop() < action(sidebar, "Downloads").getTop());
    Assert.assertTrue(action(sidebar, "Storage cleaner").getTop() < action(sidebar, "Toolbox").getTop());
    m.close();
  }

  @Test
  public void backgroundAudioReturnsToSameVideo() throws Exception {
    Main m = start();
    File video = new File(m.root, "Background.mp4");
    Assert.assertTrue(video.createNewFile());
    for (int mode = 0; mode < 3; mode++) {
      var controller = Robolectric.buildService(MusicService.class).create();
      MusicService s = controller.get();
      try {
        s.song = new Song(video);
        s.pendingStartAt = 17890;
        s.rate = 1.75f;
        s.want = true;
        s.publish();
        idle();
        View mini = action(m.music.mini, "Return to video");
        Assert.assertNotNull(mini);
        if (mode == 0) mini.performClick();
        else if (mode == 1) {
          m.music.expand();
          action(m.music.player.page, "Return to video").performClick();
        } else m.open(video);
        idle();
        Assert.assertNull(MusicService.current);
        Assert.assertNull(m.music.mini);
        Movie movie = ((MediaStage) m.dialog).movie;
        Assert.assertEquals(17890, movie.savedPosition);
        Assert.assertEquals(1.75f, movie.rate, 0f);
        Assert.assertEquals("1.75×", movie.speed.getText().toString());
        Assert.assertTrue(movie.savedPlaying);
        m.close();
        idle();
      } finally {
        controller.destroy();
      }
    }
  }

  @Test
  public void rotationPreservesVideoBeforeSurfaceLoss() throws Exception {
    Main m = start();
    File clip = new File(m.root, "Rotation.mp4");
    Assert.assertTrue(clip.createNewFile());
    m.open(clip);
    Movie movie = ((MediaStage) m.dialog).movie;
    movie.player = new android.media.MediaPlayer();
    movie.video.seekTo(42750);
    movie.video.start();
    controller.pause();
    movie.video.seekTo(0);
    Bundle state = new Bundle();
    controller.saveInstanceState(state);
    Assert.assertEquals(42750, state.getInt("resumeAt"));
    Assert.assertTrue(state.getBoolean("autoplay"));
    controller.resume();
    movie.video.pause();
    movie.pendingSeek = 18750;
    movie.player.release();
    controller.recreate();
    Movie restored = ((MediaStage) controller.get().dialog).movie;
    Assert.assertEquals(18750, restored.savedPosition);
    Assert.assertFalse(restored.savedPlaying);
    controller.recreate();
    restored = ((MediaStage) controller.get().dialog).movie;
    Assert.assertEquals(18750, restored.savedPosition);
    Assert.assertFalse(restored.savedPlaying);
  }

  @Test
  public void videoSettingsWorkInsideThePlayerAndPersist() throws Exception {
    Main m = start();
    File clip = new File(m.root, "Sample.mp4");
    Assert.assertTrue(clip.createNewFile());
    m.open(clip);
    MediaStage stage = (MediaStage) m.dialog;
    click(m, "Video settings");
    Assert.assertNotNull(stage.menu);
    Assert.assertEquals(-10000, VideoSettings.skip(m, true));
    click(m, "Skip interval, 15 s");
    click(m, "Full-width swipe, 30 s");
    click(m, "Hide controls after, Never");
    click(m, "Swap sides");
    click(m, "Swipe for brightness");
    click(m, "Enable gestures");
    Assert.assertFalse(VideoSettings.enabled(m, "videoVolume"));
    Assert.assertFalse(VideoSettings.enabled(m, "videoDouble"));
    stage.back();
    Assert.assertNull(stage.menu);
    Assert.assertSame(stage, m.dialog);
    click(m, "Video settings");
    controller.recreate();
    m = controller.get();
    Assert.assertNotNull(((MediaStage) m.dialog).videoOptions);
    m.close();
    idle();
    controller.recreate();
    m = controller.get();
    Assert.assertFalse(VideoSettings.enabled(m, "videoSeek"));
    m.settings();
    click(m, "Behaviour");
    click(m, "Enable gestures");
    Assert.assertFalse(VideoSettings.brightness(m, true));
    Assert.assertTrue(VideoSettings.brightness(m, false));
    Assert.assertTrue(VideoSettings.enabled(m, "videoVolume"));
    Assert.assertFalse(VideoSettings.enabled(m, "videoLight"));
    Assert.assertEquals(15000, VideoSettings.skip(m, false));
    Assert.assertEquals(30, m.prefs.getInt("videoRange", 0));
    Assert.assertEquals(0, m.prefs.getInt("videoHide", -1));
  }

  @Test
  public void officeFilesUseSpecificMimeAndReadOnlyGrants() throws Exception {
    Main m = start();
    for (String ext : Documents.office.keySet()) {
      String name = "Report." + ext.toUpperCase(java.util.Locale.ROOT);
      File f = new File(m.root, name);
      Assert.assertEquals(5, Viewers.type(f));
      Assert.assertEquals(3, Disk.fileKind(f));
      String mime = Reader.mime(f);
      Assert.assertNotEquals("application/octet-stream", mime);
      Assert.assertEquals(mime, AttachmentPlayer.detect("application/zip", name, null));
      Assert.assertEquals(mime, AttachmentPlayer.detect(null, name, null));
      Assert.assertTrue(f.createNewFile());
      android.net.Uri uri = Reader.grant(m, f);
      android.content.Intent intent = Documents.view(uri, mime);
      Assert.assertEquals(android.content.Intent.ACTION_VIEW, intent.getAction());
      Assert.assertEquals(uri, intent.getData());
      Assert.assertEquals(uri, intent.getClipData().getItemAt(0).getUri());
      Assert.assertEquals(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION, intent.getFlags());
    }
    Assert.assertFalse(
        Documents.launch(m, android.net.Uri.parse("file:///a.pptx"), "application/zip", null));
  }

  @Test
  public void officeFallbackWorksFromFoldersAndArchivesWithoutViewer() throws Exception {
    Main m = start();
    Assert.assertEquals("auto", Viewers.current(m, 5));
    File ppt = new File(m.root, "Demo.PPTX");
    java.nio.file.Files.writeString(ppt.toPath(), "damaged");
    m.open(ppt);
    android.content.Intent next = Shadows.shadowOf(m).getNextStartedActivity();
    Assert.assertTrue(next.getBooleanExtra("preview", false));
    Assert.assertEquals(ppt.getPath(), next.getStringExtra("path"));
    org.robolectric.android.controller.ActivityController<DocumentActivity> screen =
        Robolectric.buildActivity(DocumentActivity.class, next).setup();
    try {
      DocumentActivity a = screen.get();
      a.io.submit(() -> {}).get(5, TimeUnit.SECONDS);
      idle();
      a.openWith();
      Assert.assertNull(Shadows.shadowOf(a).getNextStartedActivity());
      Assert.assertNotNull(a.preview);
    } finally {
      screen.pause().stop().destroy();
    }
    m.prefs.edit().putString(Viewers.key(5), "missing.app").apply();
    File xls = new File(m.root, "Legacy.xls");
    Assert.assertTrue(xls.createNewFile());
    m.open(xls);
    waitFor(m, "Change default");
    Assert.assertNotNull(action(m.dialog.getWindow().getDecorView(), "Lilac Office"));
    m.close();
    File sheet = new File(m.root, "Budget.xlsx");
    java.nio.file.Files.writeString(sheet.toPath(), "spreadsheet");
    File archive = new File(m.root, "Reports.zip");
    Disk.zip(java.util.List.of(sheet), archive);
    m.open(archive);
    click(m, "Budget.xlsx");
    click(m, "Extract and open");
    waitJob(m);
    click(m, "Lilac Office");
    Assert.assertEquals(
        new File(m.root, "Budget (1).xlsx").getPath(),
        Shadows.shadowOf(m).getNextStartedActivity().getStringExtra("path"));
  }

  @Test
  public void sharedOfficeDocumentUsesTheGrantAndNeverLoops() throws Exception {
    Storage.allowed = false;
    android.net.Uri uri = android.net.Uri.parse("content://chat/docs/Budget.xlsx");
    android.content.Intent source =
        new android.content.Intent(android.content.Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/octet-stream")
            .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
    controller = Robolectric.buildActivity(AttachmentPlayer.class, source).setup();
    Main m = controller.get();
    android.content.Intent next = null;
    for (int i = 0; i < 30 && next == null; i++) {
      Thread.sleep(15);
      idle();
      next = Shadows.shadowOf(m).getNextStartedActivity();
    }
    Assert.assertNotNull(next);
    Assert.assertEquals(
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", next.getType());
    Assert.assertEquals(uri, next.getData());
    Assert.assertNull(next.getStringExtra("path"));
    Shadows.shadowOf(m.getContentResolver())
        .registerInputStream(uri, new ByteArrayInputStream(new byte[] {0, 1, 2}));
    org.robolectric.android.controller.ActivityController<DocumentActivity> screen =
        Robolectric.buildActivity(DocumentActivity.class, next).setup();
    try {
      DocumentActivity a = screen.get();
      a.io.submit(() -> {}).get(5, TimeUnit.SECONDS);
      idle();
      Assert.assertNotNull(a.preview);
      Assert.assertNotNull(action(a.root, "Save a copy"));
      Assert.assertTrue(action(a.root, "Open with").performClick());
      Assert.assertNull(Shadows.shadowOf(a).getNextStartedActivity());
    } finally {
      screen.pause().stop().destroy();
    }
  }

  void treeReady(Main m) throws Exception {
    for (int i = 0; i < 8; i++) {
      m.scan.submit(() -> {}).get(5, TimeUnit.SECONDS);
      idle();
      for (Future<?> task : new java.util.ArrayList<>(m.tree.probes.values()))
        task.get(5, TimeUnit.SECONDS);
      idle();
      if (m.tree.pending.isEmpty() && m.tree.probes.isEmpty()) return;
    }
    Assert.fail("Tree did not settle");
  }

  @Test
  @Config(qualifiers = "w800dp-h412dp-land-420dpi", sdk = 37)
  public void treePreferenceIndependentOfDualPane() throws Exception {
    Main m = start();
    m.openDir(m.root);
    treeReady(m);
    Assert.assertTrue(m.tree.enabled());
    m.settings();
    click(m, "Behaviour");
    click(m, "Split folder tree");
    m.close();
    idle();
    Assert.assertFalse(m.tree.enabled());
    Assert.assertNull(m.tree.list);
    Assert.assertEquals(m.side.contentWidth(), m.tree.fileWidth());
    Assert.assertTrue(m.navx.pref("autoDual", true));
    m.navx.dualToggle();
    Assert.assertTrue(m.navx.dual());
    m.navx.dualToggle();
    Assert.assertNull(m.tree.list);
    controller.recreate();
    m = controller.get();
    m.openDir(m.root);
    Assert.assertNull(m.tree.list);
    m.settings();
    click(m, "Behaviour");
    click(m, "Split folder tree");
    m.close();
    idle();
    treeReady(m);
    Assert.assertNotNull(m.tree.list);
  }

  @Test
  @Config(qualifiers = "w800dp-h412dp-land-420dpi", sdk = 37)
  public void landscapeTreeFollowsExternalStoragePreference() throws Exception {
    Main m = start();
    File card = java.nio.file.Files.createTempDirectory("volume").toFile().getCanonicalFile();
    try {
      Assert.assertTrue(new File(card, "Camera/2026").mkdirs());
      Assert.assertTrue(new File(card, "Empty").mkdir());
      m.volumes.replace(
          java.util.Map.of(card, new Volumes.Drive(card, "SD-test", "Test SD", false)));
      m.openDir(card);
      treeReady(m);
      Assert.assertEquals(card, m.tree.root);
      Assert.assertNotNull(action(m.tree.list, "Expand Camera"));
      Assert.assertNull(action(m.tree.list, "Expand Empty"));
      m.settings();
      click(m, "Behaviour");
      click(m, "Split folder tree");
      m.close();
      idle();
      Assert.assertNull(m.tree.list);
      Assert.assertEquals(card, m.dir);
      m.openDir(m.root);
      Assert.assertNull(m.tree.list);
      m.openDir(card);
      Assert.assertNull(m.tree.list);
    } finally {
      m.volumes.replace(java.util.Map.of());
      Disk.erase(card);
    }
  }

  @Test
  @Config(qualifiers = "w800dp-h412dp-land-420dpi", sdk = 37)
  public void landscapeProviderActionsKeepTheCloudFolderOpen() throws Exception {
    Main m = start();
    Robolectric.setupContentProvider(TestCloud.class, "test.documents");
    m.providers.browse(
        android.provider.DocumentsContract.buildTreeDocumentUri("test.documents", "root"));
    CloudFolder f = m.providers.current;
    f.job.get(5, TimeUnit.SECONDS);
    idle();
    View anchor = action(f.dialog.getWindow().getDecorView(), "Options for Receipts");
    Assert.assertNotNull(anchor);
    anchor.performClick();
    idle();
    android.app.Dialog dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog();
    java.util.ArrayList<View> matches = new java.util.ArrayList<>();
    dialog
        .getWindow()
        .getDecorView()
        .findViewsWithText(matches, "Open folder", View.FIND_VIEWS_WITH_TEXT);
    Assert.assertEquals(1, matches.size());
    assertEndPanel((View) matches.get(0).getParent().getParent());
    matches.get(0).performClick();
    idle();
    Assert.assertSame(f.dialog, m.dialog);
    Assert.assertEquals("Receipts", f.here().name);
    m.close();
  }

  @Test
  @Config(qualifiers = "w800dp-h412dp-land-420dpi", sdk = 37)
  public void treeOnlyOffersExpandableBranches() throws Exception {
    Main m = start();
    File leaf = new File(m.root, "A-leaf");
    Assert.assertTrue(leaf.mkdir());
    Assert.assertTrue(new File(leaf, "note.txt").createNewFile());
    Assert.assertTrue(new File(leaf, Disk.BIN).mkdir());
    Assert.assertTrue(new File(leaf, ".secret").mkdir());
    m.openDir(m.root);
    treeReady(m);
    Assert.assertNotNull(action(m.tree.list, "Open A-leaf"));
    Assert.assertNull(action(m.tree.list, "Expand A-leaf"));
    Assert.assertEquals(Boolean.FALSE, m.tree.branches.get(leaf));
    m.navx.hidden();
    treeReady(m);
    Assert.assertNotNull(action(m.tree.list, "Expand A-leaf"));
    m.navx.hidden();
    treeReady(m);
    Assert.assertNull(action(m.tree.list, "Expand A-leaf"));
    File added = new File(leaf, "Child");
    Assert.assertTrue(added.mkdir());
    m.refreshFiles();
    treeReady(m);
    Assert.assertTrue(action(m.tree.list, "Expand A-leaf").performClick());
    treeReady(m);
    Assert.assertTrue(m.tree.rows.contains(added));
    Assert.assertTrue(added.delete());
    m.tree.prune(java.util.Collections.singleton(added));
    treeReady(m);
    Assert.assertNull(action(m.tree.list, "Collapse A-leaf"));
  }

  @Test
  @Config(qualifiers = "w800dp-h412dp-land-420dpi", sdk = 37)
  public void landscapeTreeSeparatesExpansionAndNavigation() throws Exception {
    Main m = start();
    File parent = new File(m.root, "Design");
    File child = new File(parent, "Drafts");
    File hidden = new File(parent, ".internal");
    File text = new File(child, "Note.txt");
    Assert.assertTrue(child.mkdirs());
    Assert.assertTrue(hidden.mkdir());
    Assert.assertTrue(text.createNewFile());
    Assert.assertTrue(new File(parent, Disk.BIN).mkdir());
    m.openDir(m.root);
    treeReady(m);
    Assert.assertNotNull(m.tree.list);
    Assert.assertTrue(m.tree.list.getPaddingBottom() > 0);
    Assert.assertTrue(m.tree.rows.contains(parent));
    Assert.assertFalse(m.tree.rows.contains(child));
    Assert.assertTrue(action(m.tree.list, "Expand Design").performClick());
    treeReady(m);
    Assert.assertEquals(m.root, m.dir);
    Assert.assertTrue(m.tree.rows.contains(child));
    Assert.assertFalse(m.tree.rows.contains(hidden));
    Assert.assertFalse(m.tree.rows.contains(new File(parent, Disk.BIN)));
    Assert.assertNull(action(m.tree.list, "Expand Drafts"));
    Assert.assertTrue(action(m.tree.list, "Open Drafts").performClick());
    treeReady(m);
    Assert.assertEquals(child, m.dir);
    Assert.assertTrue(action(m.tree.list, "Open Drafts").isSelected());
    Assert.assertEquals(text, m.listView.getItemAtPosition(0));
    Assert.assertFalse(m.tree.rows.contains(text));
    m.tree.toggle(parent);
    Assert.assertFalse(m.tree.rows.contains(child));
    Assert.assertEquals(child, m.dir);
    m.navx.hidden();
    treeReady(m);
    Assert.assertTrue(m.tree.rows.contains(hidden));
    Assert.assertFalse(m.tree.rows.contains(new File(parent, Disk.BIN)));
    m.navx.dualToggle();
    treeReady(m);
    Assert.assertNull(m.tree.list);
    Assert.assertTrue(m.navx.dual());
    m.navx.dualToggle();
    treeReady(m);
    Assert.assertTrue(m.tree.rows.contains(child));
    m.tree.prune(java.util.Collections.singleton(hidden));
    Assert.assertFalse(m.tree.rows.contains(hidden));
  }

  @Test
  @Config(qualifiers = "w1280dp-h800dp-land-320dpi", sdk = 37)
  public void tabletTreeAndSettingsShareSidebarBounds() throws Exception {
    Main m = start();
    File path = new File(m.root, "Archive/2026/December");
    Assert.assertTrue(path.mkdirs());
    m.openDir(path);
    Assert.assertTrue(m.navx.dual());
    Assert.assertNull(m.tree.list);
    m.navx.dualToggle();
    treeReady(m);
    Assert.assertTrue(m.tree.rows.contains(path));
    Assert.assertTrue(m.tree.rows.contains(path.getParentFile()));
    Assert.assertTrue(m.tree.list.getWidth() < m.body.getWidth());
    m.settings();
    idle();
    Preferences settings = m.settingsUi;
    Assert.assertNotNull(settings.panel);
    Assert.assertEquals(settings.panel.rail.getRight(), settings.sc.getLeft());
    Assert.assertEquals(settings.panel.host.getRight(), settings.sc.getRight());
    Assert.assertEquals(settings.panel.host.getHeight(), settings.sc.getHeight());
    int before = settings.sc.getWidth();
    click(m, "Collapse side panel");
    idle();
    Assert.assertTrue(settings.sc.getWidth() > before);
    click(m, "Behaviour");
    Assert.assertEquals(10, settings.screen);
    settings.back();
    idle();
    Assert.assertEquals(0, settings.screen);
    click(m, "Home");
    idle();
    Assert.assertNull(m.dialog);
    Assert.assertEquals(0, m.page);
    Assert.assertTrue(m.side.wide());
    Assert.assertNull(m.tree.list);
  }

  @Test
  public void portraitKeepsFileListAndFullscreenSettings() throws Exception {
    Main m = start();
    m.openDir(m.root);
    Assert.assertNull(m.tree.list);
    m.settings();
    idle();
    Assert.assertNull(m.settingsUi.panel);
    Assert.assertNotNull(m.settingsUi.sc);
    android.widget.ScrollView screen = m.settingsUi.sc;
    View host = (View) screen.getParent();
    Assert.assertTrue(screen.getHeight() > 0);
    Assert.assertEquals(host.getHeight(), screen.getHeight());
    Assert.assertEquals(host.getWidth(), screen.getWidth());
    Assert.assertEquals(0, screen.getTop());
    click(m, "Behaviour");
    Assert.assertEquals(10, m.settingsUi.screen);
  }

  @Test
  @Config(qualifiers = "w892dp-h412dp-land-420dpi", sdk = 37)
  public void widePanelResizesWithoutChangingLocation() throws Exception {
    Main m = start();
    File file = new File(m.root, "Draft.txt");
    Assert.assertTrue(file.createNewFile());
    idle();
    Assert.assertTrue(m.side.wide());
    Assert.assertTrue(action(m.side.rail, "Internal storage").performClick());
    snap(m, "wideBrowse");
    Assert.assertEquals(1, m.page);
    m.toggle(file);
    int width = m.frame.getWidth();
    Assert.assertTrue(action(m.side.rail, "Collapse side panel").performClick());
    idle();
    Assert.assertTrue(m.frame.getWidth() > width);
    Assert.assertTrue(m.selected.contains(file));
    Assert.assertEquals(m.root, m.dir);
    controller.recreate();
    m = controller.get();
    idle();
    Assert.assertFalse(m.side.expanded());
    Assert.assertTrue(m.selected.contains(file));
    Assert.assertTrue(action(m.side.rail, "Expand side panel").performClick());
    Assert.assertNull(action(m.side.rail, "Images"));
    m.prefs.edit().putInt(SidebarLayout.VISIBLE, SidebarLayout.DEFAULT_VISIBLE | (1 << SidebarLayout.CATEGORIES)).apply();
    m.side.bind();
    Assert.assertTrue(action(m.side.rail, "Images").performClick());
    Assert.assertEquals(4, m.page);
    Assert.assertTrue(m.selected.isEmpty());
    Assert.assertNull(action(m.side.scroll, "Settings"));
    Assert.assertTrue(action(m.side.rail, "Settings").performClick());
    click(m, "General");
    click(m, "Default apps");
    controller.recreate();
    m = controller.get();
    waitFor(m, "Office documents");
    Assert.assertEquals(19, m.settingsUi.screen);
  }

  @Test
  @Config(qualifiers = "w720dp-h1024dp-320dpi", sdk = 37)
  public void tabletPanelWorksFromProvider() throws Exception {
    Main m = start();
    Assert.assertTrue(m.side.wide());
    Robolectric.setupContentProvider(TestCloud.class, "test.documents");
    android.net.Uri tree =
        android.provider.DocumentsContract.buildTreeDocumentUri("test.documents", "root");
    m.providers.browse(tree);
    CloudFolder f = m.providers.current;
    f.job.get(5, TimeUnit.SECONDS);
    idle();
    View panel = f.dialog.getWindow().getDecorView();
    Assert.assertTrue(action(panel, "Collapse side panel").performClick());
    Assert.assertEquals(2, f.getCount());
    Assert.assertTrue(action(panel, "Home").performClick());
    Assert.assertNull(m.dialog);
    Assert.assertEquals(0, m.page);
  }

  @Test
  public void moveFromCardAndUndoWithoutOverwriting() throws Exception {
    Main m = start();
    File card = java.nio.file.Files.createTempDirectory("volume").toFile().getCanonicalFile();
    try {
      File file = new File(card, "Card.txt");
      File existing = new File(m.root, "Card.txt");
      File moved = new File(m.root, "Card (1).txt");
      java.nio.file.Files.writeString(file.toPath(), "test");
      java.nio.file.Files.writeString(existing.toPath(), "keep");
      m.volumes.replace(java.util.Map.of(card, new Volumes.Drive(card, "sd", "SD", false)));
      m.go(1);
      m.transferTo(java.util.List.of(file), true, m.root);
      waitJob(m);
      Assert.assertFalse(file.exists());
      Assert.assertEquals("test", java.nio.file.Files.readString(moved.toPath()));
      m.options();
      click(m, "Undo move");
      click(m, "Undo");
      waitJob(m);
      Assert.assertFalse(moved.exists());
      Assert.assertEquals("test", java.nio.file.Files.readString(file.toPath()));
      Assert.assertEquals("keep", java.nio.file.Files.readString(existing.toPath()));
      m.volumes.replace(java.util.Map.of(card, new Volumes.Drive(card, "sd", "SD", true)));
      m.transferTo(java.util.List.of(file), true, m.root);
      click(m, "Copy here");
      waitJob(m);
      Assert.assertTrue(file.exists() && moved.exists());
    } finally {
      m.volumes.replace(java.util.Map.of());
      Disk.erase(card);
    }
  }

  @Test
  public void externalLocationsBoundSearchBinAndReconnect() throws Exception {
    Main m = start();
    Assert.assertFalse(m.side.wide());
    File card = java.nio.file.Files.createTempDirectory("volume").toFile().getCanonicalFile();
    try {
      File folder = new File(card, "Notes");
      Assert.assertTrue(folder.mkdir());
      File file = new File(folder, "Journal.txt");
      java.nio.file.Files.writeString(file.toPath(), "test");
      Volumes.Drive drive = new Volumes.Drive(card, "SD-test", "Test SD", false);
      Assert.assertFalse(m.valid(file));
      m.volumes.replace(java.util.Map.of(card, drive));
      Assert.assertTrue(m.valid(file));
      Assert.assertFalse(m.valid(new File(card.getPath() + "-other")));
      Assert.assertFalse(m.valid(new File(card, "../private")));
      Assert.assertFalse(m.valid(new File(card, Disk.BIN + "/hidden")));
      Assert.assertTrue(m.volumes.atRoot(card));
      m.providers.locations();
      click(m, "Pin Test SD");
      Assert.assertTrue(m.volumes.pins().contains("SD-test"));
      m.close();
      m.volumes.path(folder.getPath());
      Assert.assertEquals(folder, m.dir);
      Assert.assertEquals("Test SD/Notes", m.volumes.relative(folder));
      m.prev = 1;
      m.query = "Journal";
      m.go(5);
      snap(m, "externalSearch");
      Assert.assertEquals(1, m.listView.getCount());
      Assert.assertEquals(file, m.listView.getItemAtPosition(0));
      m.back();
      m.transferTo(java.util.List.of(file), false, m.root);
      waitJob(m);
      Assert.assertEquals(
          "test", java.nio.file.Files.readString(new File(m.root, file.getName()).toPath()));
      m.startDeletion(java.util.List.of(file), false, false);
      waitJob(m);
      Assert.assertFalse(file.exists());
      java.util.List<File> items = m.binItems();
      Assert.assertEquals(1, items.size());
      Assert.assertTrue(Disk.inside(m.bin(card), items.get(0)));
      m.restore(items);
      waitJob(m);
      Assert.assertTrue(file.exists());
      m.openDir(folder);
      m.back();
      Assert.assertEquals(card, m.dir);
      m.back();
      Assert.assertEquals(0, m.page);
      m.openDir(folder);
      m.volumes.replace(java.util.Map.of());
      Assert.assertEquals(m.root, m.dir);
      Assert.assertFalse(m.valid(file));
      Assert.assertNull(m.volumes.shortcuts().get(0).root);
      m.volumes.replace(java.util.Map.of(card, drive));
      Assert.assertEquals(card, m.volumes.shortcuts().get(0).root);
      m.volumes.path("/sdcard");
      Assert.assertEquals(m.root, m.dir);
    } finally {
      m.volumes.replace(java.util.Map.of());
      Disk.erase(card);
    }
  }

  @Test
  public void termuxUsesTerminalShortcutAndPlainStorageFolders() throws Exception {
    Main m = start();
    Robolectric.setupContentProvider(TestCloud.class, "com.termux.documents");
    android.net.Uri tree =
        android.provider.DocumentsContract.buildTreeDocumentUri("com.termux.documents", "root");
    m.providers.remember(tree, "home");
    Shortcut shortcut = Shortcut.connected(m, tree);
    Assert.assertEquals(R.drawable.ic_terminal, shortcut.icon());
    shortcut.edit(false);
    editShortcut(m, "Shell", "Folder icon");
    Assert.assertEquals(R.drawable.ic_folder_open, Shortcut.connected(m, tree).icon());
    android.net.Uri other =
        android.provider.DocumentsContract.buildTreeDocumentUri("test.cloud", "root");
    m.providers.remember(other, "Termux");
    Assert.assertEquals(R.drawable.ic_folder_shared, Shortcut.connected(m, other).icon());
    m.providers.browse(tree);
    CloudFolder f = m.providers.current;
    f.job.get(5, TimeUnit.SECONDS);
    idle();
    Assert.assertEquals(2, f.getCount());
    for (boolean tiles : new boolean[] {false, true}) {
      f.tiles = tiles;
      for (int i = 0; i < f.getCount(); i++) {
        ViewGroup row = (ViewGroup) f.getView(i, null, f.grid);
        View image = tiles ? ((ViewGroup) row.getChildAt(0)).getChildAt(0) : row.getChildAt(0);
        if (f.getItem(i).folder()) {
          Assert.assertNull(image.getBackground());
          Assert.assertEquals(m.dp(3), image.getPaddingLeft());
          Assert.assertEquals(m.dp(tiles ? 70 : 48), image.getLayoutParams().width);
        } else Assert.assertNotNull(image.getBackground());
      }
    }
  }

  private android.content.Intent stockRequest(Main m, java.util.concurrent.Callable<Void> start) throws Exception {
    var pm = Shadows.shadowOf(m.getPackageManager());
    String stock = "com.android.documentsui";
    var picker = new android.content.ComponentName(stock, stock + ".Picker");
    pm.addActivityIfNotPresent(picker);
    var filter = new android.content.IntentFilter(android.content.Intent.ACTION_OPEN_DOCUMENT_TREE);
    filter.addCategory(android.content.Intent.CATEGORY_DEFAULT);
    pm.addIntentFilterForActivity(picker, filter);
    start.call();
    android.content.Intent safIntent = null;
    for (int i = 0; i < 100 && safIntent == null; i++) {
      Thread.sleep(10);
      idle();
      safIntent = Shadows.shadowOf(m).getNextStartedActivity();
    }
    Assert.assertNotNull(safIntent);
    Assert.assertEquals(stock, safIntent.getPackage());
    return safIntent;
  }

  @Test
  public void filePickerBackKeepsStorageOpenAndAllowsRetry() throws Exception {
    Main m = start();
    m.providers.locations();
    var sheet = m.dialog;
    stockRequest(m, () -> { click(m, "Connect folder"); return null; });
    m.back();
    Assert.assertFalse(m.isFinishing());
    m.onActivityResult(71, android.app.Activity.RESULT_CANCELED, null);
    idle();
    Assert.assertSame(sheet, m.dialog);
    Assert.assertTrue(sheet.isShowing());
    Assert.assertFalse(m.providers.awaitingFolder());
    stockRequest(m, () -> { click(m, "Connect folder"); return null; });
    var saved = new android.os.Bundle();
    m.onSaveInstanceState(saved);
    m.close();
    m.providers.restorePickerState(saved);
    m.onActivityResult(71, android.app.Activity.RESULT_CANCELED, null);
    Assert.assertNotNull(action(m.dialog.getWindow().getDecorView(), "Connect folder"));
    Assert.assertFalse(m.isFinishing());
  }

  @Test
  public void dragHoverDoesNotEnterFolderAndDropRequiresConfirmation() throws Exception {
    Main m = start();
    File targetDir = new File(m.root, "Target");
    Assert.assertTrue(targetDir.mkdirs());
    File doc = new File(m.root, "report.txt");
    java.nio.file.Files.writeString(doc.toPath(), "hello");

    m.openDir(m.root);
    snap(m, "dragSource");
    m.listView.measure(
        View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY));
    m.listView.layout(0, 0, 1080, 1600);

    View targetCell = null;
    for (int i = 0; i < m.listView.getChildCount(); i++) {
      View c = m.listView.getChildAt(i);
      if (c instanceof FileCell && targetDir.equals(((FileCell) c).file)) {
        targetCell = c;
        break;
      }
    }
    Assert.assertNotNull(targetCell);

    Navigator.Drag batch = new Navigator.Drag(java.util.List.of(doc));
    DragMenu menu = new DragMenu(m, batch);
    m.navx.menu = menu;

    DragMenu.Target target = (DragMenu.Target) targetCell.getTag(R.id.drag_destination);
    Assert.assertNotNull(target);
    Assert.assertNull(target.navigate); // No auto-enter on hover!

    menu.hover(targetCell, target);
    Shadows.shadowOf(Looper.getMainLooper()).idleFor(1000, TimeUnit.MILLISECONDS);
    // Still inside m.root after hovering > 650ms
    Assert.assertEquals(m.root, m.dir);

    menu.clear();
    m.navx.dropTransfer(batch.files, targetDir);
    menu.finish();
    idle();
    Assert.assertFalse(m.busy);
    Assert.assertTrue(doc.exists());
    View stale = action(m.dropPanel, "Confirm");
    action(m.dropPanel, "Cancel").performClick();
    Assert.assertNull(m.dropPanel);
    stale.performClick();
    Assert.assertFalse(m.busy);
    m.navx.dropTransfer(batch.files, targetDir);
    action(m.dropPanel, "Confirm").performClick();
    Assert.assertTrue(m.banner.running);
    Assert.assertTrue(m.banner.transferMode);
    Assert.assertEquals(View.VISIBLE, m.banner.bar.getVisibility());
    waitJob(m);
    Assert.assertFalse(doc.exists());
    Assert.assertTrue(new File(targetDir, "report.txt").isFile());
    Assert.assertTrue(m.arrivals.contains(new File(targetDir, "report.txt")));
    Assert.assertEquals("Show folder", m.noticeAction.getText().toString());
  }

  @Test
  public void dropSameFolderAndCopyConflict() throws Exception {
    Main m = start();
    File a = new File(m.root, "alpha.txt"), b = new File(m.root, "beta.txt");
    File target = new File(m.root, "Other");
    Assert.assertTrue(target.mkdirs());
    File existing = new File(target, a.getName());
    for (File f : java.util.List.of(a,b,existing)) java.nio.file.Files.writeString(f.toPath(), f.getPath());
    m.navx.dropTransfer(java.util.List.of(a,b), m.root);
    Assert.assertNull(m.dropPanel);
    Assert.assertFalse(m.busy);
    m.navx.dropTransfer(java.util.List.of(a,b), target);
    action(m.dropPanel, "Move, switch to copy").performClick();
    action(m.dropPanel, "Confirm").performClick();
    waitJob(m);
    Assert.assertTrue(a.exists() && b.exists());
    Assert.assertEquals(existing.getPath(), java.nio.file.Files.readString(existing.toPath()));
    Assert.assertEquals(3, target.list().length);
    Assert.assertEquals(2, m.arrivals.size());
    Assert.assertFalse(m.arrivals.contains(existing));
  }

  @Test
  public void dropSettingsAndDiscord() throws Exception {
    Main m = start();
    m.settingsUi.open();
    for (int page : new int[]{0,11,12}) {
      if (page != 0) m.settingsUi.show(page);
      click(m,"Join Discord");
      Assert.assertEquals("https://discord.gg/Cpq9hnkN78",
          Shadows.shadowOf(m).getNextStartedActivity().getDataString());
    }
    m.settingsUi.show(10);
    Assert.assertEquals(750, m.rangeDrag.delay());
    click(m,"Shorter hold");
    Assert.assertEquals(500, new RangeDrag(m).delay());
    click(m,"Longer hold");
    Assert.assertEquals(750, m.rangeDrag.delay());
    click(m,"Drag files and folders");
    Assert.assertFalse(m.prefs.getBoolean(RangeDrag.ENABLED,true));
  }

  @Test
  public void deleteBannerDisplaysBeautifiedProgressForDeleteAndTransfer() throws Exception {
    Main m = start();
    File a = new File(m.root, "one.txt");
    File b = new File(m.root, "two.txt");
    java.nio.file.Files.writeString(a.toPath(), "1");
    java.nio.file.Files.writeString(b.toPath(), "2");

    Deletion del = new Deletion(m, java.util.List.of(a, b), false, false);
    m.deletion = del;
    m.banner.progress(del, 1);
    Assert.assertTrue(m.banner.running);
    Assert.assertFalse(m.banner.transferMode);
    Assert.assertEquals(View.VISIBLE, m.banner.iconBadge.getVisibility());
    Assert.assertEquals(View.VISIBLE, m.banner.bar.getVisibility());
    Assert.assertEquals("1 / 2", m.banner.count.getText().toString());
    Assert.assertEquals("50% complete", m.banner.detail.getText().toString());

    del.failures = 0;
    m.banner.complete(del, 2);
    Assert.assertFalse(m.banner.running);
    Assert.assertEquals("Moved to bin", m.banner.message.getText().toString());
    Assert.assertEquals(View.VISIBLE, m.banner.end.getVisibility());
  }

  @Test
  public void mediaCategoryFoldersDefaultOnAndSwitchBetweenAlbumsAndFlatFiles() throws Exception {
    Main m = start();
    File cam = new File(m.root, "DCIM/Camera");
    File shots = new File(m.root, "Pictures/Screenshots");
    File music = new File(m.root, "Music/Favorites");
    Assert.assertTrue(cam.mkdirs());
    Assert.assertTrue(shots.mkdirs());
    Assert.assertTrue(music.mkdirs());
    java.nio.file.Files.writeString(new File(cam, "a.jpg").toPath(), "img1");
    java.nio.file.Files.writeString(new File(cam, "b.jpg").toPath(), "img2");
    java.nio.file.Files.writeString(new File(shots, "s.png").toPath(), "img3");
    java.nio.file.Files.writeString(new File(music, "t.mp3").toPath(), "aud1");

    // 1. Images category defaults to Folders ON -> Grid view shows gallery album cards
    m.category = 0;
    m.go(4);
    m.homeIndex.worker.submit(() -> {}).get(5, TimeUnit.SECONDS);
    m.scan.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();
    Assert.assertTrue(m.categoryFolders());
    Assert.assertTrue(m.listView.getAdapter() instanceof AlbumRows);
    Assert.assertEquals(2, m.listView.getCount());
    View firstGridItem = m.listView.getAdapter().getView(0, null, m.listView);
    Assert.assertEquals(AlbumRows.ID_ALBUM_CARD, firstGridItem.getId());
    Assert.assertTrue(firstGridItem.getTag() instanceof File);

    // 2. Switching to List view shows normal folder rows
    m.changeLayout();
    idle();
    Assert.assertFalse(m.grid);
    View firstListItem = m.listView.getAdapter().getView(0, null, m.listView);
    Assert.assertEquals(AlbumRows.ID_FOLDER_ROW, firstListItem.getId());
    Assert.assertTrue(firstListItem.getTag() instanceof File);

    // 3. Tapping the top-right folder toggle turns Folders OFF -> flat FileRows
    View folderToggle = action(m.frame, "Show all files");
    Assert.assertNotNull(folderToggle);
    folderToggle.performClick();
    m.scan.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();
    Assert.assertFalse(m.categoryFolders());
    Assert.assertTrue(m.listView.getAdapter() instanceof FileRows);
    Assert.assertEquals(3, m.listView.getCount());

    // 4. Audio category independently defaults to Folders ON
    m.category = 2;
    m.go(4);
    m.scan.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();
    Assert.assertTrue(m.categoryFolders());
    Assert.assertTrue(m.listView.getAdapter() instanceof AlbumRows);
    Assert.assertEquals(1, m.listView.getCount());

    // 5. Opening an album stays inside Gallery mode with borderless unlabelled thumbnails
    m.category = 0;
    m.prefs.edit().putBoolean("catFolders:0", true).putBoolean("mediaGrid", true).apply();
    m.go(4);
    m.scan.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();
    m.openAlbum(cam);
    m.scan.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();
    Assert.assertEquals(4, m.page);
    Assert.assertEquals(cam, m.albumDir);
    Assert.assertTrue(m.listView.getAdapter() instanceof FileRows);
    Assert.assertEquals(2, m.listView.getCount());
    FileCell galleryItem = (FileCell) m.listView.getAdapter().getView(0, null, m.listView);
    Assert.assertEquals(View.GONE, galleryItem.name.getParent() instanceof View ? ((View) galleryItem.name.getParent()).getVisibility() : View.VISIBLE);
    galleryItem.measure(
        View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
    galleryItem.layout(0, 0, galleryItem.getMeasuredWidth(), galleryItem.getMeasuredHeight());
    int photoItemHeight = galleryItem.getMeasuredHeight();

    // Unselected thumbnail inside album has 0dp inner outline while outer corner has 20dp outline
    android.graphics.Outline imgOut = new android.graphics.Outline();
    galleryItem.image.getOutlineProvider().getOutline(galleryItem.image, imgOut);
    Assert.assertEquals(0f, imgOut.getRadius(), 0.01f);
    android.graphics.Outline cellOut = new android.graphics.Outline();
    galleryItem.getOutlineProvider().getOutline(galleryItem, cellOut);
    Assert.assertEquals((float) m.dp(20), cellOut.getRadius(), 0.5f);

    // Selecting rounds the inner thumbnail preview cleanly
    m.toggle(galleryItem.file);
    galleryItem.updateSelection(false);
    android.graphics.Outline selOut = new android.graphics.Outline();
    galleryItem.image.getOutlineProvider().getOutline(galleryItem.image, selOut);
    Assert.assertEquals((float) m.dp(14), selOut.getRadius(), 0.5f);
    m.clearSelection();

    // Videos section matches Photos aspect ratio
    m.category = 1;
    FileCell videoTile = new FileCell(m, true, false);
    videoTile.setGalleryCorners(true, false, false, false, false);
    videoTile.measure(
        View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
    Assert.assertEquals(photoItemHeight, videoTile.getMeasuredHeight());
    m.category = 0;

    // Back returns to Albums grid instead of jumping out
    m.back();
    m.scan.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();
    Assert.assertEquals(4, m.page);
    Assert.assertNull(m.albumDir);
    Assert.assertTrue(m.listView.getAdapter() instanceof AlbumRows);

    // 6. WhatsApp clutter classification keeps main WhatsApp Images, collapses Sent/Private/.statuses/Stickers/.thumbnails
    Assert.assertFalse(AlbumRows.isClutter(new File(m.root, "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images"), m.root));
    Assert.assertFalse(AlbumRows.isClutter(new File(m.root, "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Video"), m.root));
    Assert.assertTrue(AlbumRows.isClutter(new File(m.root, "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/Sent"), m.root));
    Assert.assertTrue(AlbumRows.isClutter(new File(m.root, "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/Private"), m.root));
    Assert.assertTrue(AlbumRows.isClutter(new File(m.root, "Android/media/com.whatsapp/WhatsApp/Media/.Statuses"), m.root));
    Assert.assertTrue(AlbumRows.isClutter(new File(m.root, "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Stickers"), m.root));
    Assert.assertTrue(AlbumRows.isClutter(new File(m.root, "DCIM/.thumbnails"), m.root));
    Assert.assertTrue(AlbumRows.isClutter(new File(m.root, "Pictures/.motodragimage"), m.root));
    Assert.assertTrue(AlbumRows.isClutter(new File(m.root, "Android/data/com.example/files"), m.root));

    // 7. Inline collapsible clutter item sits inside scrollable AlbumRows (not behind dock)
    File statuses = new File(m.root, "Android/media/com.whatsapp/WhatsApp/Media/.Statuses");
    Assert.assertTrue(statuses.mkdirs());
    java.nio.file.Files.writeString(new File(statuses, "st.jpg").toPath(), "st1");
    m.homeIndex.invalidate();
    m.go(4);
    m.homeIndex.worker.submit(() -> {}).get(5, TimeUnit.SECONDS);
    m.scan.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();
    Assert.assertEquals(1, m.body.getChildCount()); // Only GridView inside body; no fixed footer behind dock
    Assert.assertEquals(3, m.listView.getCount()); // 2 main albums + 1 inline collapsible clutter card
    View toggleCard = m.listView.getAdapter().getView(2, null, m.listView);
    Assert.assertEquals(AlbumRows.ID_CLUTTER_CARD, toggleCard.getId());
    toggleCard.performClick();
    idle();
    Assert.assertTrue(m.showClutterAlbums);
    Assert.assertEquals(4, m.listView.getCount()); // 2 main + 1 toggle + 1 expanded clutter album (.Statuses)
  }

  @Test
  public void hueAndMirrorPreserveNeutralColoursAndStrides() {
    Assert.assertArrayEquals(new ColorMatrix().getArray(), MediaEditors.hue(0).getArray(), 0f);
    float[] matrix = MediaEditors.hue(.5f).getArray();
    for (int i : new int[]{0, 5, 10})
      Assert.assertEquals(1f, matrix[i] + matrix[i+1] + matrix[i+2], .001f);
    java.nio.ByteBuffer u = java.nio.ByteBuffer.allocate(4), v = java.nio.ByteBuffer.allocate(4);
    u.put(0, (byte)128).put(2, (byte)138);
    v.put(0, (byte)128).put(2, (byte)108);
    java.nio.ByteBuffer a = java.nio.ByteBuffer.allocate(2), b = java.nio.ByteBuffer.allocate(2);
    new VideoTransform(true, false, .5f).chroma1to1(u,v,a,b,4,2,2,1,0,0,2,1);
    Assert.assertEquals(108, a.get(0) & 255);
    Assert.assertEquals(118, b.get(0) & 255);
    Assert.assertEquals(128, a.get(1) & 255);
    Assert.assertEquals(128, b.get(1) & 255);
  }

  private void checkBrushPalette(View editor) {
    action(editor, "Mosaic brush").performClick();
    action(editor, "Brush color").performClick();
    idle();
    PickerPanel picker = (PickerPanel) org.robolectric.shadows.ShadowDialog.getLatestDialog();
    Assert.assertTrue(action(picker.box, "Orange").isSelected());
    View first = (View) action(picker.box, "Orange").getParent();
    View middle = (View) action(picker.box, "Red").getParent();
    View last = (View) action(picker.box, "Blue").getParent();
    Assert.assertTrue(middle.getTop() > first.getBottom());
    Assert.assertEquals(middle.getTop() - first.getBottom(), last.getTop() - middle.getBottom());
    action(picker.box, "Pink").performClick();
    idle();
    Assert.assertFalse(picker.isShowing());
    Assert.assertEquals("Pink", action(editor, "Brush color").getStateDescription());
    action(editor, "Brush color").performClick();
    picker = (PickerPanel) org.robolectric.shadows.ShadowDialog.getLatestDialog();
    Assert.assertTrue(action(picker.box, "Pink").isSelected());
    action(picker.box, "Blue").performClick();
    idle();
    Assert.assertEquals("Blue", action(editor, "Brush color").getStateDescription());
  }

  @Test
  public void photoAndVideoEditorsOpenAndSwitchTabsWithoutCrashing() throws Exception {
    Main m = start();
    File img = new File(m.root, "sample.png");
    Bitmap bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
    bmp.eraseColor(Color.MAGENTA);
    try (FileOutputStream out = new FileOutputStream(img)) {
      bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
    }
    bmp.recycle();

    // Open image in MediaStage and tap the paint brush ("Edit") button
    m.open(img, null);
    idle();
    Assert.assertTrue(m.dialog instanceof MediaStage);
    MediaStage stage = (MediaStage) m.dialog;
    View brushBtn = action(stage.root, "Edit");
    Assert.assertNotNull(brushBtn);
    brushBtn.performClick();
    for (int i = 0; i < 40 && org.robolectric.shadows.ShadowDialog.getLatestDialog() == stage; i++) {
      Thread.sleep(25);
      idle();
    }
    android.app.Dialog photoDialog = org.robolectric.shadows.ShadowDialog.getLatestDialog();
    Assert.assertNotNull(photoDialog);
    Assert.assertNotSame(stage, photoDialog);
    Assert.assertTrue(photoDialog.isShowing());
    View decor = photoDialog.getWindow().getDecorView();
    decor.measure(
        View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(2260, View.MeasureSpec.EXACTLY));
    decor.layout(0, 0, 1080, 2260);
    Bitmap canvasBmp = Bitmap.createBitmap(1080, 2260, Bitmap.Config.ARGB_8888);
    decor.draw(new Canvas(canvasBmp));
    for (String tabName : new String[] {"Draw", "Adjust", "Filters", "More", "Crop"}) {
      View t = action(decor, tabName);
      Assert.assertNotNull(tabName, t);
      t.performClick();
      if (tabName.equals("Draw")) checkBrushPalette(decor);
      if (tabName.equals("Adjust")) Assert.assertNotNull(action(decor, "Hue"));
      if (tabName.equals("More")) Assert.assertNull(action(decor, "Overwrite"));
      idle();
      decor.measure(
          View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
          View.MeasureSpec.makeMeasureSpec(2260, View.MeasureSpec.EXACTLY));
      decor.layout(0, 0, 1080, 2260);
      decor.draw(new Canvas(canvasBmp));
    }
    Assert.assertNull(action(decor, "Save options"));
    Assert.assertNotNull(action(decor, "Flip H"));
    Assert.assertNotNull(action(decor, "Flip V"));
    action(decor, "Reset all").performClick();
    idle();
    photoDialog.dismiss();
    stage.dismiss();

    File vid = new File(m.root, "sample.mp4");
    java.nio.file.Files.writeString(vid.toPath(), "fake-mp4");
    VideoEditor.open(m, vid);
    m.images.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();
    android.app.Dialog videoDialog = org.robolectric.shadows.ShadowDialog.getLatestDialog();
    Assert.assertNotNull(videoDialog);
    Assert.assertTrue(videoDialog.isShowing());
    View vDecor = videoDialog.getWindow().getDecorView();
    vDecor.measure(
        View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(2260, View.MeasureSpec.EXACTLY));
    vDecor.layout(0, 0, 1080, 2260);
    vDecor.draw(new Canvas(canvasBmp));
    action(vDecor, "Crop").performClick();
    Assert.assertNotNull(action(vDecor, "Flip H"));
    Assert.assertNull(action(vDecor, "Save options"));
    action(vDecor, "Flip V").performClick();
    action(vDecor, "Reset all").performClick();
    action(vDecor, "Draw").performClick();
    checkBrushPalette(vDecor);
    action(vDecor, "Adjust").performClick();
    Assert.assertNotNull(action(vDecor, "Hue"));
    action(vDecor, "More").performClick();
    Assert.assertNull(action(vDecor, "Overwrite"));
    videoDialog.dismiss();
    canvasBmp.recycle();
  }

  private static View findInstance(View root, Class<?> cls) {
    if (cls.isInstance(root)) return root;
    if (root instanceof ViewGroup) {
      ViewGroup g = (ViewGroup) root;
      for (int i = 0; i < g.getChildCount(); i++) {
        View found = findInstance(g.getChildAt(i), cls);
        if (found != null) return found;
      }
    }
    return null;
  }

  @Test
  public void editorBoundsMosaicPinchZoomCropTabAlignmentAndDiscardPrompt() throws Exception {
    Main m = start();
    // Create a wide 200x80 split black/white image so top/bottom letterbox areas exist on portrait canvas
    File img = new File(m.root, "split.png");
    Bitmap bmp = Bitmap.createBitmap(200, 80, Bitmap.Config.ARGB_8888);
    Canvas bc = new Canvas(bmp);
    Paint bp = new Paint();
    bp.setColor(Color.BLACK);
    bc.drawRect(0, 0, 100, 80, bp);
    bp.setColor(Color.WHITE);
    bc.drawRect(100, 0, 200, 80, bp);
    try (FileOutputStream out = new FileOutputStream(img)) {
      bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
    }
    bmp.recycle();

    PhotoEditor.open(m, img);
    for (int i = 0; i < 40 && org.robolectric.shadows.ShadowDialog.getLatestDialog() == null; i++) {
      Thread.sleep(25);
      idle();
    }
    android.app.Dialog photoDialog = org.robolectric.shadows.ShadowDialog.getLatestDialog();
    Assert.assertNotNull(photoDialog);
    View decor = photoDialog.getWindow().getDecorView();
    decor.measure(
        View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(2260, View.MeasureSpec.EXACTLY));
    decor.layout(0, 0, 1080, 2260);
    Bitmap renderBmp = Bitmap.createBitmap(1080, 2260, Bitmap.Config.ARGB_8888);
    decor.draw(new Canvas(renderBmp));

    PhotoEditor.EditorCanvas canvas =
        (PhotoEditor.EditorCanvas) findInstance(decor, PhotoEditor.EditorCanvas.class);
    Assert.assertNotNull(canvas);

    // 1. Out-of-bounds drawing rejected outside imageRect
    action(decor, "Draw").performClick();
    idle();
    decor.measure(
        View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(2260, View.MeasureSpec.EXACTLY));
    decor.layout(0, 0, 1080, 2260);
    decor.draw(new Canvas(renderBmp));
    Assert.assertTrue(canvas.imageRect.top > 40f);
    long now = SystemClock.uptimeMillis();
    MotionEvent oobDown = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 50f, 10f, 0);
    Assert.assertFalse(canvas.dispatchTouchEvent(oobDown));
    oobDown.recycle();
    // Clean editor still closes immediately on Back when no changes were made
    Assert.assertFalse(action(decor, "Undo").isEnabled());

    // 2. Pinch-to-zoom while drawing zooms smoothly without leaving a stray stroke
    float baseWidth = canvas.imageRect.width();
    float cx = canvas.imageRect.centerX(), cy = canvas.imageRect.centerY();
    MotionEvent.PointerProperties[] props = {
      new MotionEvent.PointerProperties(), new MotionEvent.PointerProperties()
    };
    props[0].id = 0;
    props[0].toolType = MotionEvent.TOOL_TYPE_FINGER;
    props[1].id = 1;
    props[1].toolType = MotionEvent.TOOL_TYPE_FINGER;
    MotionEvent.PointerCoords[] cStart = {
      new MotionEvent.PointerCoords(), new MotionEvent.PointerCoords()
    };
    cStart[0].x = cx - 60f;
    cStart[0].y = cy;
    cStart[1].x = cx + 60f;
    cStart[1].y = cy;
    MotionEvent p1 =
        MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 1, props, cStart, 0, 0, 1, 1, 0, 0, 0, 0);
    MotionEvent p2 =
        MotionEvent.obtain(
            now,
            now + 5,
            MotionEvent.ACTION_POINTER_DOWN | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            2,
            props,
            cStart,
            0,
            0,
            1,
            1,
            0,
            0,
            0,
            0);
    MotionEvent.PointerCoords[] cZoom = {
      new MotionEvent.PointerCoords(), new MotionEvent.PointerCoords()
    };
    cZoom[0].x = cx - 150f;
    cZoom[0].y = cy;
    cZoom[1].x = cx + 150f;
    cZoom[1].y = cy;
    MotionEvent p3 =
        MotionEvent.obtain(
            now, now + 20, MotionEvent.ACTION_MOVE, 2, props, cZoom, 0, 0, 1, 1, 0, 0, 0, 0);
    MotionEvent p4 =
        MotionEvent.obtain(
            now, now + 30, MotionEvent.ACTION_UP, 1, props, cZoom, 0, 0, 1, 1, 0, 0, 0, 0);
    canvas.dispatchTouchEvent(p1);
    canvas.dispatchTouchEvent(p2);
    canvas.dispatchTouchEvent(p3);
    canvas.dispatchTouchEvent(p4);
    p1.recycle();
    p2.recycle();
    p3.recycle();
    p4.recycle();
    decor.draw(new Canvas(renderBmp));
    Assert.assertTrue(canvas.imageRect.width() > baseWidth * 2.0f);
    Assert.assertFalse(action(decor, "Undo").isEnabled()); // Accidental pre-pinch dot discarded!

    // 3. Mosaic brush pixelates across the black/white boundary and enables Undo
    View mosaicBtn = action(decor, "Mosaic brush");
    Assert.assertNotNull(mosaicBtn);
    mosaicBtn.performClick();
    float drawY = canvas.imageRect.centerY();
    MotionEvent md =
        MotionEvent.obtain(now, now + 40, MotionEvent.ACTION_DOWN, canvas.imageRect.centerX() - 40f, drawY, 0);
    MotionEvent mm =
        MotionEvent.obtain(now, now + 50, MotionEvent.ACTION_MOVE, canvas.imageRect.centerX() + 40f, drawY, 0);
    MotionEvent mu =
        MotionEvent.obtain(now, now + 60, MotionEvent.ACTION_UP, canvas.imageRect.centerX() + 40f, drawY, 0);
    Assert.assertTrue(canvas.dispatchTouchEvent(md));
    Assert.assertTrue(canvas.dispatchTouchEvent(mm));
    Assert.assertTrue(canvas.dispatchTouchEvent(mu));
    md.recycle();
    mm.recycle();
    mu.recycle();
    Assert.assertTrue(action(decor, "Undo").isEnabled());

    // 4. Pressing Back with unsaved changes opens confirmation popup with Cancel & Discard changes
    photoDialog.onBackPressed();
    idle();
    Assert.assertTrue(photoDialog.isShowing());
    android.app.Dialog confirm = org.robolectric.shadows.ShadowDialog.getLatestDialog();
    Assert.assertNotSame(photoDialog, confirm);
    Assert.assertTrue(confirm.isShowing());
    View confirmDecor = confirm.getWindow().getDecorView();
    View cancelBtn = action(confirmDecor, "Cancel");
    View discardBtn = action(confirmDecor, "Discard changes");
    Assert.assertNotNull(cancelBtn);
    Assert.assertNotNull(discardBtn);
    // Cancel stays in editor
    cancelBtn.performClick();
    idle();
    Assert.assertFalse(confirm.isShowing());
    Assert.assertTrue(photoDialog.isShowing());

    // Save Copy exports the mosaic stroke cleanly
    action(decor, "Save Copy").performClick();
    waitJob(m);
    File saved = new File(m.root, "split edited.png");
    Assert.assertTrue(saved.isFile());

    // Re-open, make an edit, and verify Discard changes exits the editor
    android.app.Dialog beforeOpen = org.robolectric.shadows.ShadowDialog.getLatestDialog();
    PhotoEditor.open(m, img);
    for (int i = 0; i < 40 && (org.robolectric.shadows.ShadowDialog.getLatestDialog() == beforeOpen
        || !org.robolectric.shadows.ShadowDialog.getLatestDialog().isShowing()); i++) {
      Thread.sleep(25);
      idle();
    }
    android.app.Dialog photoDialog2 = org.robolectric.shadows.ShadowDialog.getLatestDialog();
    View decor2 = photoDialog2.getWindow().getDecorView();
    action(decor2, "Rotate").performClick();
    photoDialog2.onBackPressed();
    idle();
    android.app.Dialog confirm2 = org.robolectric.shadows.ShadowDialog.getLatestDialog();
    action(confirm2.getWindow().getDecorView(), "Discard changes").performClick();
    idle();
    Assert.assertFalse(photoDialog2.isShowing());

    // 5. Video Editor: Crop tab is never clipped to negative X on narrow screens & out-of-bounds draw is blocked
    File vid = new File(m.root, "clip.mp4");
    java.nio.file.Files.writeString(vid.toPath(), "fake-mp4");
    VideoEditor.open(m, vid);
    m.images.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();
    android.app.Dialog videoDialog = org.robolectric.shadows.ShadowDialog.getLatestDialog();
    Assert.assertTrue(videoDialog.isShowing());
    View vDecor = videoDialog.getWindow().getDecorView();
    // Measure on narrow 720px portrait width where 7 tabs overflow HorizontalScrollView
    vDecor.measure(
        View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY));
    vDecor.layout(0, 0, 720, 1600);
    View cropTab = action(vDecor, "Crop");
    Assert.assertNotNull(cropTab);
    View tabRowParent = (View) cropTab.getParent();
    Assert.assertTrue("tabRow left must not be negative", tabRowParent.getLeft() >= 0);
    Assert.assertTrue("Crop tab must be aligned inside scroll start", cropTab.getLeft() >= 0);

    action(vDecor, "Draw").performClick();
    vDecor.measure(
        View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY));
    vDecor.layout(0, 0, 720, 1600);
    Assert.assertNotNull(action(vDecor, "Mosaic brush"));
    VideoEditor.OverlayCanvas vOverlay =
        (VideoEditor.OverlayCanvas) findInstance(vDecor, VideoEditor.OverlayCanvas.class);
    Assert.assertNotNull(vOverlay);
    vOverlay.updateBounds();
    Assert.assertTrue(vOverlay.mediaRect.top > 20f);
    MotionEvent vOob = MotionEvent.obtain(now, now + 80, MotionEvent.ACTION_DOWN, 20f, 5f, 0);
    Assert.assertFalse(vOverlay.dispatchTouchEvent(vOob));
    vOob.recycle();

    videoDialog.dismiss();
    renderBmp.recycle();
  }

  @Test
  public void filePickerRestoresOverrideAfterCancellation() throws Exception {
    Main m = start();
    RootAccess.Runner original = RootAccess.runner;
    var calls = new java.util.concurrent.CopyOnWriteArrayList<String>();
    try {
      RootAccess.runner = script -> {
        calls.add(script);
        return new RootAccess.CmdResult(0, "uid=0(root)", "");
      };
      String pkg = "com.android.documentsui";
      stockRequest(m, () -> {
        m.getPackageManager().setApplicationEnabledSetting(pkg,
            android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER, 0);
        Assert.assertTrue(RootAccess.isDocumentsUiDisabled(m));
        m.providers.connect(null);
        return null;
      });
      Assert.assertTrue(calls.contains("pm enable --user 0 " + pkg));
      m.providers.result(71, android.app.Activity.RESULT_CANCELED, null);
      for (int i = 0; i < 100 && m.prefs.contains("restoreDocumentsUiPackage"); i++)
        Thread.sleep(10);
      Assert.assertTrue(calls.contains("pm disable-user --user 0 " + pkg));
      Assert.assertFalse(m.prefs.contains("restoreDocumentsUiPackage"));
    } finally {
      RootAccess.runner = original;
    }
  }

  @Test
  public void termuxUsesFolderGrantInsteadOfPrivatePath() throws Exception {
    Main m = start();
    m.volumes.path("/data/data/com.termux/files/home");
    android.content.Intent request = stockRequest(m, () -> { click(m, "Choose folder"); return null; });
    Assert.assertEquals(android.content.Intent.ACTION_OPEN_DOCUMENT_TREE, request.getAction());
    Assert.assertTrue(
        (request.getFlags() & android.content.Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) != 0);
    Assert.assertFalse(m.valid(new File("/data/data/com.termux/files/home")));
  }

  @Test
  public void mediaAllFileActionsClearsMenuClipBounds() throws Exception {
    Main m = start();
    File clip = new File(m.root, "Sample.mp4");
    Assert.assertTrue(clip.createNewFile());
    m.open(clip);
    MediaStage stage = (MediaStage) m.dialog;
    idle();
    click(m, "File actions");
    Shadows.shadowOf(Looper.getMainLooper()).idleFor(300, TimeUnit.MILLISECONDS);
    android.widget.ScrollView panel = (android.widget.ScrollView) stage.menu.getChildAt(0);
    Assert.assertNull(panel.getClipBounds());
    int beforeH = panel.getHeight();
    click(m, "All file actions");
    Shadows.shadowOf(Looper.getMainLooper()).idleFor(300, TimeUnit.MILLISECONDS);
    Assert.assertNull(panel.getClipBounds());
    Assert.assertTrue(panel.getClipToOutline());
    Assert.assertTrue(panel.getHeight() >= beforeH);
    Assert.assertTrue(panel.getBottom() <= stage.bottom.getTop());
    Assert.assertNotNull(action(stage.menu, "Copy path"));
    Assert.assertNotNull(action(stage.menu, "Details"));
  }

  @Test
  public void folderCompareKeepsWorkspaceWhenPickingOrCancelingFolders() throws Exception {
    Main m = start();
    File alpha = new File(m.root, "Alpha");
    File beta = new File(m.root, "Beta");
    Assert.assertTrue(alpha.mkdirs());
    Assert.assertTrue(beta.mkdirs());
    java.nio.file.Files.writeString(new File(alpha, "shared.txt").toPath(), "v1");
    java.nio.file.Files.writeString(new File(beta, "shared.txt").toPath(), "v2");
    java.nio.file.Files.writeString(new File(alpha, "only_a.txt").toPath(), "a");

    // Launch from Toolbox tab to verify we never drop back to Home or lose the Compare workspace.
    m.go(7);
    Modules.launchTool(m, Modules.COMPARE);
    idle();
    android.app.Dialog workspaceDialog = m.dialog;
    Assert.assertNotNull(workspaceDialog);
    Assert.assertTrue(WorkspaceScreen.isWorkspaceDialog(workspaceDialog));

    // Pick Folder 1 via overlay folder picker
    click(m, "Choose Folder 1");
    m.scan.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();
    Assert.assertNotSame(workspaceDialog, m.dialog);
    click(m, "Alpha");
    m.scan.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();
    click(m, "Select");
    idle();
    Assert.assertSame(workspaceDialog, m.dialog);
    Assert.assertTrue(workspaceDialog.isShowing());

    // Open Folder 2 picker and cancel — workspace must remain active
    click(m, "Choose Folder 2");
    m.scan.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();
    m.dialog.dismiss();
    idle();
    Assert.assertSame(workspaceDialog, m.dialog);
    Assert.assertTrue(workspaceDialog.isShowing());

    // Pick Folder 2 and verify comparison results render inside the workspace
    click(m, "Choose Folder 2");
    m.scan.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();
    click(m, "Beta");
    m.scan.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();
    click(m, "Select");
    m.images.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();
    Assert.assertSame(workspaceDialog, m.dialog);
    java.util.ArrayList<View> matches = new java.util.ArrayList<>();
    workspaceDialog
        .getWindow()
        .getDecorView()
        .findViewsWithText(matches, "shared.txt", View.FIND_VIEWS_WITH_TEXT);
    Assert.assertFalse(matches.isEmpty());
    m.close();
  }

  @Test
  public void selectionMoreUsesFloatingPopupAndExpandsAllActions() throws Exception {
    Main m = start();
    File doc = new File(m.root, "Notes.txt");
    java.nio.file.Files.writeString(doc.toPath(), "hello");
    m.openDir(m.root);
    m.scan.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();
    m.toggle(doc);
    idle();

    m.selectionOptions();
    Shadows.shadowOf(Looper.getMainLooper()).idleFor(300, TimeUnit.MILLISECONDS);
    Assert.assertNotNull(m.dialog);
    ViewGroup overlay =
        (ViewGroup) ((ViewGroup) m.dialog.getWindow().getDecorView()).findViewById(android.R.id.content);
    android.widget.FrameLayout host = (android.widget.FrameLayout) overlay.getChildAt(0);
    android.widget.ScrollView popup = (android.widget.ScrollView) host.getChildAt(0);
    Assert.assertTrue(popup.getClipToOutline());
    Assert.assertNull(popup.getClipBounds());
    Assert.assertTrue(popup.getWidth() <= m.dp(250));
    int compactHeight = popup.getHeight();
    Assert.assertNotNull(action(popup, "Rename"));
    Assert.assertNotNull(action(popup, "All file actions"));

    click(m, "All file actions");
    Shadows.shadowOf(Looper.getMainLooper()).idleFor(300, TimeUnit.MILLISECONDS);
    Assert.assertNull(popup.getClipBounds());
    Assert.assertTrue(popup.getHeight() > compactHeight);
    Assert.assertNotNull(action(popup, "Hex viewer"));
    Assert.assertNotNull(action(popup, "Checksums"));
    m.close();
  }

  @Test
  public void browseFabKeepsCreationActionsAndMovesCompareToOptions() throws Exception {
    Main m = start();
    File projects = new File(m.root, "Projects");
    Assert.assertTrue(projects.mkdirs());
    m.openDir(projects);
    m.scan.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();

    Assert.assertNotNull(m.browseFab.fab);
    Assert.assertEquals(View.VISIBLE, m.browseFab.fab.getVisibility());
    m.browseFab.toggle();
    idle();
    Assert.assertTrue(m.browseFab.isOpen());
    Assert.assertNotNull(m.browseFab.menuCol);
    Assert.assertTrue(m.browseFab.menuCol.getChildCount() >= 4);

    Assert.assertNull(action(m.browseFab.menuCol, "New tab here"));
    Assert.assertNull(action(m.browseFab.menuCol, "Compare folder"));
    Assert.assertNotNull(action(m.browseFab.menuCol, "Import files"));
    m.browseFab.close(false);
    m.options();
    idle();
    View options = m.dialog.getWindow().getDecorView();
    for (String label : new String[] {"Select files", "Duplicate photos", "Go to folder",
        "Bookmark this folder", "New tab", "Manage tabs", "Find duplicates",
        "Compare similar photos", "Import files"})
      Assert.assertNull(label, action(options, label));
    View compareAction = action(options, "Compare folder");
    Assert.assertNotNull(compareAction);
    compareAction.performClick();
    idle();
    Assert.assertFalse(m.browseFab.isOpen());
    Assert.assertTrue(WorkspaceScreen.isWorkspaceDialog(m.dialog));
    m.close();
  }

  @Test
  public void folderPickerKeepsConstantHeightAcrossSubfolderNavigation() throws Exception {
    Main m = start();
    File big = new File(m.root, "Many");
    Assert.assertTrue(big.mkdirs());
    for (int i = 0; i < 14; i++) {
      File sub = new File(big, "Folder_" + i);
      Assert.assertTrue(sub.mkdirs());
    }
    File leaf = new File(big, "Folder_0/EmptyLeaf");
    Assert.assertTrue(leaf.mkdirs());

    Folders.choose(m, m.root, "Move to", "Move here", picked -> {});
    m.scan.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();
    Assert.assertNotNull(Folders.activeModal);
    int initialHeight = Folders.activeModal.modalPanel.getHeight();
    Assert.assertTrue(initialHeight > 0);

    // Navigate into folder with 14 subfolders (+ filter bar)
    click(m, "Many");
    m.scan.submit(() -> {}).get(5, TimeUnit.SECONDS);
    Shadows.shadowOf(Looper.getMainLooper()).idleFor(250, TimeUnit.MILLISECONDS);
    Assert.assertEquals(initialHeight, Folders.activeModal.modalPanel.getHeight());

    // Navigate into folder with 1 subfolder
    click(m, "Folder_0");
    m.scan.submit(() -> {}).get(5, TimeUnit.SECONDS);
    Shadows.shadowOf(Looper.getMainLooper()).idleFor(250, TimeUnit.MILLISECONDS);
    Assert.assertEquals(initialHeight, Folders.activeModal.modalPanel.getHeight());

    // Navigate into empty leaf folder (0 subfolders)
    click(m, "EmptyLeaf");
    m.scan.submit(() -> {}).get(5, TimeUnit.SECONDS);
    Shadows.shadowOf(Looper.getMainLooper()).idleFor(250, TimeUnit.MILLISECONDS);
    Assert.assertEquals(initialHeight, Folders.activeModal.modalPanel.getHeight());
    m.close();
  }

  @Test
  public void folderCompareSurvivesRotationAndReturnsFromOpenedFiles() throws Exception {
    Main m = start();
    File alpha = new File(m.root, "Alpha");
    File beta = new File(m.root, "Beta");
    Assert.assertTrue(alpha.mkdirs());
    Assert.assertTrue(beta.mkdirs());
    File onlyText = new File(alpha, "readme.txt");
    File onlyVideo = new File(beta, "clip.mp4");
    java.nio.file.Files.writeString(onlyText.toPath(), "notes");
    Assert.assertTrue(onlyVideo.createNewFile());

    FolderCompare.run(m, alpha, beta);
    m.images.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();
    Assert.assertNotNull(m.activeCompare);
    Assert.assertEquals(2, m.activeCompare.getCount());

    // 1. Opening a text file starts DocumentActivity while keeping Compare Folders alive underneath
    click(m, "readme.txt");
    idle();
    android.content.Intent docIntent = Shadows.shadowOf(m).getNextStartedActivity();
    Assert.assertNotNull(docIntent);
    Assert.assertTrue(WorkspaceScreen.isWorkspaceDialog(m.dialog));

    // 2. Opening a media file opens MediaStage, and backing out returns to Compare Folders results
    click(m, "clip.mp4");
    idle();
    Assert.assertTrue(m.dialog instanceof MediaStage);
    ((MediaStage) m.dialog).back();
    Shadows.shadowOf(Looper.getMainLooper()).idleFor(350, TimeUnit.MILLISECONDS);
    Assert.assertNotNull(m.activeCompare);
    Assert.assertTrue(WorkspaceScreen.isWorkspaceDialog(m.dialog));
    Assert.assertEquals(2, m.activeCompare.getCount());

    // 3. Screen rotation / configuration recreation preserves Compare Folders and its results
    controller.recreate();
    m = controller.get();
    idle();
    Assert.assertNotNull(m.activeCompare);
    Assert.assertTrue(WorkspaceScreen.isWorkspaceDialog(m.dialog));
    Assert.assertEquals(alpha, m.activeCompare.left);
    Assert.assertEquals(beta, m.activeCompare.right);
    Assert.assertEquals(2, m.activeCompare.getCount());
    m.close();
  }

  @Test
  @Config(qualifiers = "w892dp-h412dp-land-420dpi", sdk = 37)
  public void landscapeFolderCompareUsesTwoPaneSplitLayout() throws Exception {
    Main m = start();
    File alpha = new File(m.root, "Alpha");
    File beta = new File(m.root, "Beta");
    Assert.assertTrue(alpha.mkdirs());
    Assert.assertTrue(beta.mkdirs());
    java.nio.file.Files.writeString(new File(alpha, "item.txt").toPath(), "hello");

    FolderCompare.run(m, alpha, beta);
    m.images.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();
    Assert.assertNotNull(m.activeCompare);
    Assert.assertTrue(SideSheet.landscape(m));
    Assert.assertTrue(m.activeCompare.listView.getLeft() > 0 || ((View) m.activeCompare.listView.getParent()).getLeft() > m.dp(180));
    m.close();
  }

  @Test
  @org.robolectric.annotation.Config(qualifiers = "w840dp-h390dp-land")
  public void selectionBarLandscapeOnlyShowsMissingActions() throws Exception {
    Main m = start();
    m.prefs.edit().putString("selectionLayout", "7,15,17,24,4,14").apply();
    File file = new File(m.root, "Select.txt");
    Assert.assertTrue(file.createNewFile());
    m.openDir(m.root);
    idle();
    m.toggle(file);
    idle();
    for (String name : new String[] {"Move", "Star", "Select all", "Invert"}) {
      Assert.assertNotNull(name, action(m.dock, name));
      Assert.assertNull(name, action(m.selectionBar, name));
    }
    Assert.assertNull(action(m.selectionBar, "Star selection"));
    m.clearSelection();
    m.prefs.edit().remove("selectionLayout").apply();
    m.render();
    m.toggle(file);
    idle();
    Assert.assertNotNull(action(m.selectionBar, "Select all"));
    Assert.assertNull(action(m.dock, "Select all"));
  }

  @Test
  public void selectionBarBookmarksAndCustomFallbacks() throws Exception {
    Main m = start();
    Assert.assertNull(action(m.brand, "Settings"));
    File dir = new File(m.root, "Projects");
    Assert.assertTrue(dir.mkdir());
    File f = new File(dir, "Report.txt");
    Assert.assertTrue(f.createNewFile());
    m.openDir(dir);
    m.scan.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();
    Assert.assertTrue(action(m.dock, "Starred").performLongClick());
    Assert.assertTrue(m.stars().contains(dir.getPath()));
    m.toggle(f);
    idle();
    Assert.assertNull(action(m.selectionBar, "Star selection"));
    Assert.assertNull(action(m.selectionBar, "Move"));
    Assert.assertNotNull(action(m.dock, "Move"));
    action(m.dock, "Star").performClick();
    Assert.assertTrue(m.stars().contains(f.getPath()));
    Assert.assertFalse(m.selecting);
    m.prefs.edit().putString("mainLayout", "0,1,4").putString("selectionLayout", "7,13,14").apply();
    m.render();
    idle();
    m.options();
    click(m, "Remove folder bookmark");
    Assert.assertFalse(m.stars().contains(dir.getPath()));
    m.toggle(f);
    idle();
    Assert.assertNotNull(action(m.dock, "Select all"));
    Assert.assertNull(action(m.rangeRow, "Select all"));
    m.selectionOptions();
    idle();
    View menu = m.dialog.getWindow().getDecorView();
    Assert.assertNotNull(action(menu, "Remove star"));
    Assert.assertNotNull(action(menu, "Move to…"));
    m.close();
  }

  @Test
  public void selectionBarExcludesArchiveByDefaultAndAllowsCustomization() throws Exception {
    Main m = start();
    File f = new File(m.root, "Report.txt");
    java.nio.file.Files.writeString(f.toPath(), "data");
    m.openDir(m.root);
    m.scan.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();
    m.toggle(f);
    idle();

    Assert.assertFalse(Dock.contains(Dock.selectionOrder(m), 23));
    Assert.assertEquals(6, dock(m).getChildCount());
    m.clearSelection();

    // Customize Selection bar in Settings -> Navigation bars -> Selection bar
    m.settings();
    click(m, "Navigation bars");
    click(m, "Selection bar");
    click(m, "Create archive");
    Assert.assertTrue(Dock.contains(Dock.selectionOrder(m), 23));
    m.close();

    m.toggle(f);
    idle();
    Assert.assertEquals(7, dock(m).getChildCount());
  }

  @Test
  public void filePickerHandlesOpenCreateAndTreeDocuments() throws Exception {
    Main m = start();
    File apk = new File(m.root, "MorpheTarget.apk");
    java.nio.file.Files.write(apk.toPath(), new byte[] {1, 2, 3, 4});

    // 1. ACTION_OPEN_DOCUMENT (e.g., Morphe selecting an APK)
    android.content.Intent openIntent =
        new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(android.content.Intent.CATEGORY_OPENABLE)
            .setType("application/vnd.android.package-archive");
    var openCtrl = Robolectric.buildActivity(FilePickerActivity.class, openIntent).setup();
    FilePickerActivity openAct = openCtrl.get();
    idle();
    android.widget.ListView lv = findListView(openAct.getWindow().getDecorView());
    Assert.assertNotNull(lv);
    int apkIdx = -1;
    for (int i = 0; i < lv.getCount(); i++) {
      if (apk.equals(lv.getItemAtPosition(i))) apkIdx = i;
    }
    Assert.assertTrue(apkIdx >= 0);
    lv.performItemClick(lv.getAdapter().getView(apkIdx, null, lv), apkIdx, apkIdx);
    idle();
    Assert.assertEquals(android.app.Activity.RESULT_OK, Shadows.shadowOf(openAct).getResultCode());
    android.net.Uri openUri = Shadows.shadowOf(openAct).getResultIntent().getData();
    Assert.assertNotNull(openUri);
    try (android.database.Cursor c =
        m.getContentResolver()
            .query(
                openUri,
                new String[] {
                  android.provider.OpenableColumns.DISPLAY_NAME,
                  android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE
                },
                (android.os.Bundle) null,
                null)) {
      Assert.assertTrue(c != null && c.moveToFirst());
      Assert.assertEquals("MorpheTarget.apk", c.getString(0));
      Assert.assertEquals(Reader.APK_MIME, c.getString(1));
    }
    openCtrl.pause().stop().destroy();

    // 2. ACTION_CREATE_DOCUMENT (saving/writing a file via content:// output stream)
    android.content.Intent createIntent =
        new android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(android.content.Intent.CATEGORY_OPENABLE)
            .setType("application/vnd.android.package-archive")
            .putExtra(android.content.Intent.EXTRA_TITLE, "Patched.apk");
    var createCtrl = Robolectric.buildActivity(FilePickerActivity.class, createIntent).setup();
    FilePickerActivity createAct = createCtrl.get();
    idle();
    View saveBtn = action(createAct.getWindow().getDecorView(), "Save");
    if (saveBtn == null) {
      java.util.ArrayList<View> btns = new java.util.ArrayList<>();
      createAct
          .getWindow()
          .getDecorView()
          .findViewsWithText(btns, "Save", View.FIND_VIEWS_WITH_TEXT);
      saveBtn = btns.get(0);
    }
    saveBtn.performClick();
    idle();
    Assert.assertEquals(android.app.Activity.RESULT_OK, Shadows.shadowOf(createAct).getResultCode());
    android.net.Uri createUri = Shadows.shadowOf(createAct).getResultIntent().getData();
    Assert.assertNotNull(createUri);
    try (OutputStream out = m.getContentResolver().openOutputStream(createUri)) {
      out.write(new byte[] {9, 8, 7});
    }
    Assert.assertArrayEquals(
        new byte[] {9, 8, 7}, java.nio.file.Files.readAllBytes(new File(m.root, "Patched.apk").toPath()));
    createCtrl.pause().stop().destroy();

    // 3. ACTION_OPEN_DOCUMENT_TREE
    android.content.Intent treeIntent =
        new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT_TREE);
    var treeCtrl = Robolectric.buildActivity(FilePickerActivity.class, treeIntent).setup();
    FilePickerActivity treeAct = treeCtrl.get();
    idle();
    View useBtn = action(treeAct.getWindow().getDecorView(), "Use this folder");
    Assert.assertNotNull(useBtn);
    useBtn.performClick();
    idle();
    Assert.assertEquals(android.app.Activity.RESULT_OK, Shadows.shadowOf(treeAct).getResultCode());
    android.net.Uri treeUri = Shadows.shadowOf(treeAct).getResultIntent().getData();
    Assert.assertNotNull(treeUri);
    Assert.assertEquals(LilacDocumentsProvider.AUTHORITY, treeUri.getAuthority());
    treeCtrl.pause().stop().destroy();
  }

  private android.widget.ListView findListView(View v) {
    if (v instanceof android.widget.ListView) return (android.widget.ListView) v;
    if (v instanceof ViewGroup) {
      ViewGroup g = (ViewGroup) v;
      for (int i = 0; i < g.getChildCount(); i++) {
        android.widget.ListView found = findListView(g.getChildAt(i));
        if (found != null) return found;
      }
    }
    return null;
  }

  @Test
  public void rootAccessAndBrowserHandleRestrictedAndroidData() throws Exception {
    Main m = start();
    File androidData = new File(m.root, "Android/data");
    Assert.assertTrue(RootAccess.isRestrictedAndroidDir(m.root, androidData));
    Assert.assertTrue(RootAccess.isRestrictedAndroidDir(m.root, new File(m.root, "Android/obb/pkg")));
    Assert.assertFalse(RootAccess.isRestrictedAndroidDir(m.root, new File(m.root, "Documents")));

    RootAccess.Runner orig = RootAccess.runner;
    java.util.List<String> executed = new java.util.ArrayList<>();
    try {
      RootAccess.runner =
          script -> {
            executed.add(script);
            if ("id".equals(script)) return new RootAccess.CmdResult(0, "uid=0(root)\n", "");
            return new RootAccess.CmdResult(
                0, "D\t4096\t1700000000\tcom.example.app\nF\t128\t1700000000\tconfig.json\n", "");
          };
      m.openDir(m.root);
      idle();
      m.restrictedLocationMessage(androidData, "Permission denied");
      idle();

      // Verify SAF fallback button launches ACTION_OPEN_DOCUMENT_TREE
      View safBtn = action(m.body, "Open with Android picker");
      Assert.assertNotNull(safBtn);
      android.content.Intent safIntent = stockRequest(m, () -> { safBtn.performClick(); return null; });
      m.providers.result(71, android.app.Activity.RESULT_CANCELED, null);
      Assert.assertEquals(android.content.Intent.ACTION_OPEN_DOCUMENT_TREE, safIntent.getAction());

      // Verify Shizuku button is present
      Assert.assertNotNull(action(m.body, "Open with Shizuku"));

      // Verify Root (su) button requests root and opens RootBrowser with entries
      View rootBtn = action(m.body, "Open with Root (su)");
      Assert.assertNotNull(rootBtn);
      rootBtn.performClick();
      m.scan.submit(() -> {}).get(5, TimeUnit.SECONDS);
      idle();
      m.scan.submit(() -> {}).get(5, TimeUnit.SECONDS);
      idle();
      Assert.assertTrue(m.prefs.getBoolean("rootAccess", false));
      Assert.assertTrue(WorkspaceScreen.isWorkspaceDialog(m.dialog));
      java.util.ArrayList<View> found = new java.util.ArrayList<>();
      m.dialog
          .getWindow()
          .getDecorView()
          .findViewsWithText(found, "com.example.app", View.FIND_VIEWS_WITH_TEXT);
      Assert.assertFalse(found.isEmpty());

      // Verify DocumentsUI override command executes cleanly
      Assert.assertTrue(RootAccess.setDocumentsUiOverride(m, true));
      Assert.assertTrue(
          executed.stream().anyMatch(cmd -> cmd.contains("pm disable-user --user 0 com.google.android.documentsui")));
      Assert.assertTrue(RootAccess.setDocumentsUiOverride(m, false));
      Assert.assertTrue(
          executed.stream().anyMatch(cmd -> cmd.contains("pm enable --user 0 com.google.android.documentsui")));
      m.close();
    } finally {
      RootAccess.runner = orig;
    }
  }

  @Test
  public void coldStartRecoversDamagedSummaryWithoutProbingStorageOnMainThread() throws Exception {
    Main m = start();
    Thread main = Thread.currentThread();
    File base = new File(m.root, "fresh") {
      @Override
      public long lastModified() {
        Assert.assertNotSame(main, Thread.currentThread());
        return super.lastModified();
      }
    };
    Assert.assertTrue(base.mkdirs());
    java.nio.file.Files.writeString(new File(base, "report.pdf").toPath(), "pdf");
    File summary = new File(m.getFilesDir(), "home-v1");
    java.nio.file.Files.writeString(summary.toPath(), "truncated");
    m.root = base;
    HomeIndex index = new HomeIndex();
    try {
      index.hydrate(m);
      Assert.assertNull(index.result);
      Assert.assertFalse(index.isInitialScanInFlight(base, false));
      index.request(m);
      index.worker.submit(() -> {}).get(5, TimeUnit.SECONDS);
      HomeIndex.Result restored = HomeIndex.readSummary(summary, base, false);
      Assert.assertNotNull(restored);
      Assert.assertEquals(1, restored.counts[3]);
      Assert.assertFalse(restored.limited);
    } finally {
      index.invalidate();
      index.worker.shutdownNow();
    }
  }

  @Test
  public void coldStartHydratesHomeImmediatelyOnFirstFrame() throws Exception {
    Main firstRun = start();
    File dcimSub = new File(firstRun.root, "DCIM/Camera/Vacation");
    Assert.assertTrue(dcimSub.mkdirs());
    File photo = new File(dcimSub, "sunset.jpg");
    java.nio.file.Files.writeString(photo.toPath(), "jpegdata");
    File doc = new File(firstRun.root, "report.pdf");
    java.nio.file.Files.writeString(doc.toPath(), "pdfdata");

    // Verify bounded NIO quickPreview peeks into immediate subfolders too
    HomeIndex.Result preview = HomeIndex.quickPreview(firstRun.root, false);
    Assert.assertNotNull(preview);
    Assert.assertEquals(1, preview.counts[0]);

    firstRun.homeIndex.invalidate();
    firstRun.render();
    firstRun.homeIndex.worker.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();
    Assert.assertEquals("1 file", firstRun.homeCounts[0].getText().toString());
    Assert.assertEquals("1 file", firstRun.homeCounts[3].getText().toString());

    // Simulate cold process restart: destroy old Main and launch a fresh Main without idling worker
    controller.pause().stop().destroy();
    controller = Robolectric.buildActivity(Main.class).setup();
    Main cold = controller.get();
    // Frame 1 (before HomeIndex.worker even executes): Home must ALREADY be hydrated!
    Assert.assertNotNull(cold.displayedHome);
    Assert.assertEquals("1 file", cold.homeCounts[0].getText().toString());
    Assert.assertEquals("1 file", cold.homeCounts[3].getText().toString());
    cold.scan.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();
    Assert.assertFalse(cold.homeRecent.getChildAt(0) instanceof FileCell);
  }

  @Test
  public void folderPickerSeparatesStoragesAboveSelectedFolderTree() throws Exception {
    Main m = start();
    File sdRoot = new File(m.getCacheDir(), "fake_sdcard").getCanonicalFile();
    Assert.assertTrue(sdRoot.mkdirs());
    File internalMedia = new File(m.root, "Android/media");
    Assert.assertTrue(internalMedia.mkdirs());
    File sdMusic = new File(sdRoot, "Music");
    Assert.assertTrue(sdMusic.mkdirs());

    java.util.Map<File, Volumes.Drive> drives = new java.util.LinkedHashMap<>();
    drives.put(sdRoot, new Volumes.Drive(sdRoot, "ABCD-1234", "SD card", false));
    m.volumes.mounted = java.util.Collections.unmodifiableMap(drives);

    Folders.choose(m, internalMedia, "Folder 1", "Select Folder 1", picked -> {});
    m.scan.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();
    Assert.assertNotNull(Folders.activeModal);
    int initialHeight = Folders.activeModal.modalPanel.getHeight();
    android.widget.LinearLayout crumbHost = Folders.activeModal.crumbHost;
    // Expect storage row (0), gap (1), and selected storage folder breadcrumb row (2)
    Assert.assertEquals(3, crumbHost.getChildCount());
    View storageRow = crumbHost.getChildAt(0);
    View treeRow = crumbHost.getChildAt(2);

    View internalStoragePill = action(storageRow, "Internal storage");
    View sdCardPill = action(storageRow, "SD card");
    Assert.assertNotNull(internalStoragePill);
    Assert.assertNotNull(sdCardPill);
    Assert.assertTrue(internalStoragePill.isSelected());
    Assert.assertFalse(sdCardPill.isSelected());
    // Folder path items must NOT appear in the top storage switcher row
    Assert.assertNull(action(storageRow, "Android"));
    Assert.assertNull(action(storageRow, "media"));

    // Bottom folder tree row must show Internal storage > Android > media, WITHOUT SD card
    Assert.assertNotNull(action(treeRow, "Internal storage"));
    Assert.assertNotNull(action(treeRow, "Android"));
    Assert.assertNotNull(action(treeRow, "media"));
    Assert.assertNull(action(treeRow, "SD card"));

    // Switch storage to SD card via top row
    sdCardPill.performClick();
    m.scan.submit(() -> {}).get(5, TimeUnit.SECONDS);
    idle();
    Assert.assertEquals(initialHeight, Folders.activeModal.modalPanel.getHeight());
    View storageRowAfter = crumbHost.getChildAt(0);
    View treeRowAfter = crumbHost.getChildAt(2);
    Assert.assertTrue(action(storageRowAfter, "SD card").isSelected());
    Assert.assertFalse(action(storageRowAfter, "Internal storage").isSelected());
    Assert.assertNotNull(action(treeRowAfter, "SD card"));
    Assert.assertNull(action(treeRowAfter, "Internal storage"));
    m.close();
  }

  @Test
  public void brazilianPortugueseLocaleSelectionAndTranslations() throws Exception {
    java.util.Locale prevDefault = java.util.Locale.getDefault();
    try {
      Main m = start();
      m.settings();
      click(m, "General");
      click(m, "Language");
      View ptOption = action(m.dialog.getWindow().getDecorView(), "Português (Brasil)");
      Assert.assertNotNull(ptOption);
      m.close();

      m.prefs.edit().putString(Locales.PREF, "pt-BR").apply();
      android.content.Context ptCtx = Locales.apply(m);
      Assert.assertEquals("Configurações", ptCtx.getString(R.string.settings));
      Assert.assertEquals("Armazenamento interno", ptCtx.getString(R.string.internal_storage));
      Assert.assertEquals("Arquivos recentes", ptCtx.getString(R.string.recent_files));
      Assert.assertEquals("Favoritos", ptCtx.getString(R.string.starred));
      Assert.assertEquals("Lixeira", ptCtx.getString(R.string.bin));
      Assert.assertEquals("Adicionar à tela inicial", ptCtx.getString(R.string.add_to_home_screen));
    } finally {
      if (controller != null) {
        controller.get().prefs.edit().putString(Locales.PREF, "").apply();
      }
      java.util.Locale.setDefault(prevDefault);
    }
  }

  @Test
  public void pinFilesAndFoldersToHomeScreenAndOpenPinnedShortcuts() throws Exception {
    Main m = start();
    android.content.pm.ShortcutManager sm =
        m.getSystemService(android.content.pm.ShortcutManager.class);
    Shadows.shadowOf(sm).setIsRequestPinShortcutSupported(true);

    File projects = new File(m.root, "Projects");
    Assert.assertTrue(projects.mkdirs());
    File notes = new File(projects, "todo.txt");
    java.nio.file.Files.writeString(notes.toPath(), "ship release");

    m.openDir(m.root);
    snap(m, "pinBrowse");
    m.toggle(projects);
    idle();
    m.selectionOptions();
    idle();
    View pinBtn = action(m.dialog.getWindow().getDecorView(), "Add to home screen");
    Assert.assertNotNull(pinBtn);
    pinBtn.performClick();
    idle();

    java.util.List<android.content.pm.ShortcutInfo> pinned = sm.getPinnedShortcuts();
    Assert.assertEquals(1, pinned.size());
    Assert.assertEquals("Projects", pinned.get(0).getShortLabel().toString());
    android.content.Intent launchFolder = pinned.get(0).getIntent();
    Assert.assertEquals(HomeShortcuts.ACTION_OPEN, launchFolder.getAction());

    // Cold start via pinned folder shortcut lands straight inside Projects on page 1
    controller.pause().stop().destroy();
    controller = Robolectric.buildActivity(Main.class, launchFolder).setup();
    Main fromShortcut = controller.get();
    Assert.assertEquals(1, fromShortcut.page);
    Assert.assertEquals(projects, fromShortcut.dir);

    // Renaming a pinned folder updates the pinned shortcut target path & label
    File renamed = new File(fromShortcut.root, "Projects2027");
    Assert.assertTrue(projects.renameTo(renamed));
    fromShortcut.relink(projects, renamed);
    android.content.pm.ShortcutInfo updated =
        fromShortcut
            .getSystemService(android.content.pm.ShortcutManager.class)
            .getPinnedShortcuts()
            .get(0);
    Assert.assertEquals("Projects2027", updated.getShortLabel().toString());
    Assert.assertEquals(
        renamed.getAbsolutePath(), updated.getIntent().getStringExtra(HomeShortcuts.EXTRA_PATH));
  }

  @Test
  public void filePickerShowsMediaThumbnailsAndKeepsZeroTranslationAcrossRemoteFolders()
      throws Exception {
    Main m = start();
    File pic = new File(m.root, "Sunset.png");
    Bitmap sample = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888);
    sample.eraseColor(Color.MAGENTA);
    try (FileOutputStream out = new FileOutputStream(pic)) {
      sample.compress(Bitmap.CompressFormat.PNG, 100, out);
    }

    // Verify LilacDocumentsProvider exposes FLAG_SUPPORTS_THUMBNAIL and serves thumbnail stream
    android.net.Uri docUri = LilacDocumentsProvider.documentUri(pic);
    try (android.database.Cursor c =
        m.getContentResolver()
            .query(
                docUri,
                new String[] {android.provider.DocumentsContract.Document.COLUMN_FLAGS},
                (android.os.Bundle) null,
                null)) {
      Assert.assertTrue(c != null && c.moveToFirst());
      Assert.assertTrue(
          (c.getInt(0) & android.provider.DocumentsContract.Document.FLAG_SUPPORTS_THUMBNAIL) != 0);
    }
    Bitmap providerThumb =
        android.provider.DocumentsContract.getDocumentThumbnail(
            m.getContentResolver(), docUri, new android.graphics.Point(64, 64), null);
    Assert.assertNotNull("Expected LilacDocumentsProvider thumbnail", providerThumb);

    Robolectric.setupContentProvider(TestCloud.class, "test.filen");
    android.net.Uri tree =
        android.provider.DocumentsContract.buildTreeDocumentUri("test.filen", "root");
    m.getContentResolver().takePersistableUriPermission(tree, 1);
    m.prefs.edit().putString("shortcutName:tree:" + tree, "Filen").commit();

    android.content.Intent intent =
        new android.content.Intent(android.content.Intent.ACTION_GET_CONTENT).setType("*/*");
    var ctrl = Robolectric.buildActivity(FilePickerActivity.class, intent).setup();
    FilePickerActivity picker = ctrl.get();
    try {
      View decor = picker.getWindow().getDecorView();
      android.widget.ListView list = findListView(decor);
      Assert.assertNotNull(list);
      int picIdx = -1;
      for (int i = 0; i < list.getCount(); i++) {
        if (pic.equals(list.getItemAtPosition(i))) picIdx = i;
      }
      Assert.assertTrue(picIdx >= 0);

      // Force row bind and wait for async thumbnail decode
      View row = list.getAdapter().getView(picIdx, null, list);
      for (int attempt = 0; attempt < 100 && picker.thumbCache.size() == 0; attempt++) {
        Thread.sleep(15);
        idle();
      }
      Assert.assertTrue("Expected media thumbnail in picker cache", picker.thumbCache.size() > 0);
      View boundRow = list.getAdapter().getView(picIdx, row, list);
      android.widget.ImageView thumbIcon =
          (android.widget.ImageView) ((ViewGroup) boundRow).getChildAt(0);
      Assert.assertEquals(
          android.widget.ImageView.ScaleType.CENTER_CROP, thumbIcon.getScaleType());
      Assert.assertTrue(
          thumbIcon.getDrawable() instanceof android.graphics.drawable.BitmapDrawable);

      // Switch to remote folder, drill into nested subfolder (triggers navDir=1 + async refresh),
      // then switch back to Internal — listView.getTranslationX() must finish at 0f, never stuck!
      pickerLabel(decor, "Filen").performClick();
      awaitRows(list, 2);
      list.performItemClick(null, 0, 0);
      awaitRows(list, 1);
      Shadows.shadowOf(Looper.getMainLooper()).idleFor(400, TimeUnit.MILLISECONDS);
      Assert.assertEquals(0f, list.getTranslationX(), 0.01f);

      pickerLabel(decor, "Internal").performClick();
      Shadows.shadowOf(Looper.getMainLooper()).idleFor(400, TimeUnit.MILLISECONDS);
      Assert.assertEquals(0f, list.getTranslationX(), 0.01f);
    } finally {
      ctrl.pause().stop().destroy();
    }
  }

  @Test
  @Config(qualifiers = "w720dp-h1024dp-320dpi", sdk = 37)
  public void sidebarSettingsCustomizeOrderVisibilityToolsExclusionAndBookmarks() throws Exception {
    Main m = start();
    Assert.assertTrue(m.side.wide());

    File codeDir = new File(m.root, "Codebase");
    File musicDir = new File(m.root, "Albums");
    Assert.assertTrue(codeDir.mkdirs() && musicDir.mkdirs());
    m.star(java.util.List.of(codeDir, musicDir));
    idle();

    // Starred folders appear in SidePanel automatically
    Assert.assertNotNull(action(m.side.links, "Codebase"));
    Assert.assertNotNull(action(m.side.links, "Albums"));

    // Open Settings and verify Sidebar sits below Home layout and above Navigation bars
    m.settings();
    idle();
    View homeLayoutRow = null, sidebarRow = null, navBarsRow = null;
    java.util.ArrayList<View> matches = new java.util.ArrayList<>();
    m.settingsUi.box.findViewsWithText(matches, "Home layout", View.FIND_VIEWS_WITH_TEXT);
    homeLayoutRow = matches.get(0);
    matches.clear();
    m.settingsUi.box.findViewsWithText(matches, "Sidebar", View.FIND_VIEWS_WITH_TEXT);
    Assert.assertFalse("Sidebar setting missing", matches.isEmpty());
    sidebarRow = matches.get(0);
    matches.clear();
    m.settingsUi.box.findViewsWithText(matches, "Navigation bars", View.FIND_VIEWS_WITH_TEXT);
    navBarsRow = matches.get(0);

    int[] pHome = new int[2], pSide = new int[2], pNav = new int[2];
    homeLayoutRow.getLocationInWindow(pHome);
    sidebarRow.getLocationInWindow(pSide);
    navBarsRow.getLocationInWindow(pNav);
    Assert.assertTrue(pHome[1] < pSide[1] && pSide[1] < pNav[1]);

    // Enter Sidebar customization (page 27)
    click(m, "Sidebar");
    Assert.assertEquals(27, m.settingsUi.screen);

    // 1. Hide Tools completely — Tools items disappear, while Settings button stays visible!
    action(m.settingsUi.box, "Tools visibility").performClick();
    idle();
    Assert.assertNull(action(m.side.links, "Storage cleaner"));
    Assert.assertNull(action(m.side.links, "Toolbox"));
    Assert.assertNotNull("Settings must remain when Tools is hidden", action(m.side.rail, "Settings"));

    // 2. Re-enable Tools, drill into Tools (page 33), and hide only "Storage cleaner"
    action(m.settingsUi.box, "Tools visibility").performClick();
    action(m.settingsUi.box, "Tools").performClick();
    Assert.assertEquals(33, m.settingsUi.screen);
    action(m.settingsUi.box, "Storage cleaner").performClick();
    idle();
    Assert.assertNull(action(m.side.links, "Storage cleaner"));
    Assert.assertNotNull(action(m.side.links, "Toolbox"));
    m.settingsUi.back();
    Assert.assertEquals(27, m.settingsUi.screen);

    // 3. Drill into Starred folders (page 29) and customize folder bookmark icon + name
    action(m.settingsUi.box, "Starred folders").performClick();
    Assert.assertEquals(29, m.settingsUi.screen);
    action(m.settingsUi.box, "Customize Codebase").performClick();
    idle();
    android.app.Dialog picker = org.robolectric.shadows.ShadowDialog.getLatestDialog();
    Assert.assertNotNull(picker);
    View pickerDecor = picker.getWindow().getDecorView();
    android.widget.EditText nameField =
        (android.widget.EditText) action(pickerDecor, "Shortcut name");
    nameField.setText("Dev Workspace");
    action(pickerDecor, "Code icon").performClick();
    action(pickerDecor, "Save").performClick();
    idle();

    Assert.assertEquals(R.drawable.ic_code, Shortcut.bookmark(m, codeDir).icon());
    Assert.assertNotNull(action(m.side.links, "Dev Workspace"));

    // 4. Portrait drawer also respects the exact same SidebarLayout (no Storage cleaner, has Dev Workspace & Settings)
    m.close();
    idle();
    m.navx.drawer();
    idle();
    View drawerDecor = m.dialog.getWindow().getDecorView();
    Assert.assertNotNull(action(drawerDecor, "Dev Workspace"));
    Assert.assertNull(action(drawerDecor, "Storage cleaner"));
    Assert.assertNotNull(action(drawerDecor, "Toolbox"));
    Assert.assertNull(action(drawerDecor, "Home"));
    Assert.assertNull(action(drawerDecor, "Customize sidebar"));
    Assert.assertNull(action(drawerDecor, "Close"));
    Assert.assertNotNull(action(drawerDecor, "Settings"));
    m.close();
  }

  @Test
  public void portraitAndLandscapeGridColumnsStaySeparateAndAdaptToFloatingWindows()
      throws Exception {
    Main m = start();
    m.prefs.edit().putBoolean("autoDual", false).putBoolean("splitTree", false).apply();
    for (int i = 0; i < 20; i++) new File(m.root, "Item-" + i + ".txt").createNewFile();
    m.grid = true;
    m.prefs.edit().putBoolean("grid", true).apply();
    m.go(1);
    idle();

    // 1. Portrait window saves to fileColumns (3)
    Assert.assertFalse(m.gridMotion.landscapeWindow());
    m.gridMotion.resize(m.listView, 3, 0, 0);
    Assert.assertEquals(3, m.prefs.getInt("fileColumns", 0));
    Assert.assertFalse(m.prefs.contains("fileColumnsLand"));

    // 2. Simulate external monitor / DeX fullscreen & wide landscape window (1280x800dp)
    android.content.res.Configuration cfg = m.getResources().getConfiguration();
    int origW = cfg.screenWidthDp, origH = cfg.screenHeightDp;
    try {
      cfg.screenWidthDp = 1280;
      cfg.screenHeightDp = 800;
      Assert.assertTrue(GridMotion.isLandscapeWindow(cfg));
      m.configureGrid(m.listView);
      m.gridMotion.resize(m.listView, 6, 0, 0);
      idle();
      Assert.assertEquals(6, m.listView.getNumColumns());
      Assert.assertEquals(6, m.prefs.getInt("fileColumnsLand", 0));
      // Portrait preference remains untouched at 3!
      Assert.assertEquals(3, m.prefs.getInt("fileColumns", 0));

      // 3. Tall floating window on external display (480x820dp) -> uses Portrait preference (3)
      cfg.screenWidthDp = 480;
      cfg.screenHeightDp = 820;
      Assert.assertFalse(GridMotion.isLandscapeWindow(cfg));
      m.configureGrid(m.listView);
      idle();
      Assert.assertEquals(3, m.listView.getNumColumns());

      // 4. Narrow floating window (450x350dp: width > height, but too narrow for landscape columns)
      // -> automatically falls back to Portrait preference (3)
      cfg.screenWidthDp = 450;
      cfg.screenHeightDp = 350;
      Assert.assertFalse(GridMotion.isLandscapeWindow(cfg));
      m.configureGrid(m.listView);
      idle();
      Assert.assertEquals(3, m.listView.getNumColumns());

      // 5. Wide floating window (920x620dp) -> uses Landscape preference (6)
      cfg.screenWidthDp = 920;
      cfg.screenHeightDp = 620;
      Assert.assertTrue(GridMotion.isLandscapeWindow(cfg));
      m.configureGrid(m.listView);
      idle();
      Assert.assertEquals(6, m.listView.getNumColumns());
    } finally {
      cfg.screenWidthDp = origW;
      cfg.screenHeightDp = origH;
    }

    // 6. Settings -> Behaviour -> Grid columns steppers adjust Portrait & Landscape independently
    m.settings();
    click(m, "Behaviour");
    action(m.settingsUi.box, "More Portrait grid columns").performClick();
    Assert.assertEquals(4, m.prefs.getInt("fileColumns", 0));
    Assert.assertEquals(6, m.prefs.getInt("fileColumnsLand", 0));
    action(m.settingsUi.box, "More Landscape grid columns").performClick();
    Assert.assertEquals(7, m.prefs.getInt("fileColumnsLand", 0));
    m.close();
  }
}
