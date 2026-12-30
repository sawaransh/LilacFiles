package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Constant-size, balanced folder browser popup with pinned breadcrumbs & bottom actions
 * and smooth directional cross-slide transitions. Used across Compare Folders, Move, Copy, etc.
 */
final class Folders {
  static Folders activeModal;

  final Main m;
  final String title, action;
  final boolean allowRoot;
  final Consumer<File> accept;
  final Dialog owner;
  private Runnable moveToSecure;
  private Set<File> imports;
  private LinearLayout importButton;
  final Dialog parentWorkspace;
  final BiConsumer<LinearLayout, File> header;

  // Modal constant-size views
  LinearLayout modalPanel, crumbHost, newFolderBox, footerHost;
  FrameLayout listStage;
  EditText newFolderInput;

  // Embedded Settings mode container
  final LinearLayout embeddedSheet;

  final Deque<File> backStack = new ArrayDeque<>();
  File currentDir;
  int generation;

  static void choose(Main m, String title, String action, Consumer<File> accept) {
    choose(m, null, title, action, true, accept);
  }

  static void choose(
      Main m, String title, String action, boolean allowRoot, Consumer<File> accept) {
    choose(m, null, title, action, allowRoot, accept);
  }

  static void choose(
      Main m, File initialDir, String title, String action, Consumer<File> accept) {
    choose(m, initialDir, title, action, true, accept);
  }

  static void choose(
      Main m,
      File initialDir,
      String title,
      String action,
      boolean allowRoot,
      Consumer<File> accept) {
    choose(m, initialDir, title, action, allowRoot, accept, null);
  }

  static void choose(Main m, File initialDir, String title, String action, boolean allowRoot,
      Consumer<File> accept, Runnable secure) {
    if (!m.all) {
      m.accessInfo();
      return;
    }
    File start =
        initialDir != null && m.valid(initialDir) && initialDir.isDirectory()
            ? initialDir
            : m.valid(m.dir) && m.dir.isDirectory() ? m.dir : m.root;
    new Folders(m, title, action, allowRoot, accept, secure).navigateTo(start, 0, false);
  }

  static void importToSecure(Main m) {
    if (!m.secure.unlocked || m.page != 6) return;
    choose(m, m.root, "Browse files", "Move to Secure", true, null, null);
  }

  private Folders(Main m, String title, String action, boolean allowRoot, Consumer<File> accept,
      Runnable secure) {
    moveToSecure = secure;
    if (accept == null) imports = new LinkedHashSet<>();
    this.allowRoot = allowRoot;
    this.title = title;
    this.m = m;
    this.action = action;
    this.accept = accept;
    header = null;
    embeddedSheet = null;
    if (WorkspaceScreen.isWorkspaceDialog(m.dialog) && m.dialog.isShowing()) {
      parentWorkspace = m.dialog;
    } else {
      parentWorkspace = null;
      m.close();
    }
    owner = buildConstantModalDialog(title);
    activeModal = this;
  }

  // Embedded picker for Settings -> Start page keeps Settings open.
  Folders(Preferences ui, BiConsumer<LinearLayout, File> header) {
    m = ui.m;
    this.header = header;
    embeddedSheet = m.add(ui.box, m.col());
    owner = m.dialog;
    parentWorkspace = null;
    allowRoot = true;
    title = action = null;
    accept = null;
  }

  private Dialog buildConstantModalDialog(String heading) {
    boolean fromEnd = SideSheet.landscape(m);
    View shade = new View(m);
    modalPanel = m.col();
    modalPanel.setClickable(true);
    modalPanel.setClipToOutline(true);

    Dialog pickerDialog =
        new Dialog(m, android.R.style.Theme_Material_Light_NoActionBar) {
          @Override
          public void cancel() {
            m.hideKeyboard();
            if (!Motion.enabled() || !modalPanel.isLaidOut()) {
              super.cancel();
              return;
            }
            shade.animate().alpha(0f).setDuration(175).setInterpolator(Motion.EASE).start();
            if (fromEnd) {
              SideSheet.exit(modalPanel, this::dismiss);
              return;
            }
            modalPanel
                .animate()
                .translationY(modalPanel.getHeight())
                .setDuration(180)
                .setInterpolator(Motion.EASE)
                .withEndAction(this::dismiss)
                .start();
          }

          @Override
          public void onBackPressed() {
            handleModalBack();
          }
        };

    m.dialog = pickerDialog;
    Window w = pickerDialog.getWindow();
    w.setBackgroundDrawable(new ColorDrawable(0));
    w.setGravity(Gravity.BOTTOM);
    w.setWindowAnimations(0);
    w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
    w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);

    FrameLayout scrim = new FrameLayout(m);
    shade.setBackgroundColor(m.amoled() ? 0x72000000 : 0x620e0917);
    scrim.addView(shade, new FrameLayout.LayoutParams(MATCH, MATCH));
    if (Motion.enabled()) shade.setAlpha(0f);
    scrim.setOnClickListener(v -> pickerDialog.cancel());

    Rect bounds = m.getWindowManager().getCurrentWindowMetrics().getBounds();
    int winW =
        bounds.width() > 0 ? bounds.width() : m.getResources().getDisplayMetrics().widthPixels;
    int winH =
        bounds.height() > 0 ? bounds.height() : m.getResources().getDisplayMetrics().heightPixels;

    if (fromEnd) {
      modalPanel.setPadding(m.dp(16), m.dp(12), m.dp(16), m.dp(12));
      SideSheet.attach(m, scrim, modalPanel, m.panel);
    } else {
      GradientDrawable surface = m.shape(m.panel, 0);
      float r = m.dp(28);
      surface.setCornerRadii(new float[] {r, r, r, r, 0, 0, 0, 0});
      modalPanel.setBackground(surface);
      modalPanel.setElevation(m.dp(10));

      int panelW = Math.min(m.dp(540), winW);
      int fixedH = Math.max(m.dp(380), Math.min(m.dp(580), Math.round(winH * 0.68f)));
      FrameLayout.LayoutParams lp =
          new FrameLayout.LayoutParams(
              panelW, fixedH, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
      scrim.addView(modalPanel, lp);

      scrim.setOnApplyWindowInsetsListener(
          (v, i) -> {
            Insets a =
                i.getInsets(
                    WindowInsets.Type.systemBars()
                        | WindowInsets.Type.ime()
                        | WindowInsets.Type.displayCutout());
            int maxAvail = Math.max(m.dp(260), winH - a.top - m.dp(32));
            int desiredH = Math.min(fixedH + a.bottom, maxAvail);
            if (lp.height != desiredH) {
              lp.height = desiredH;
              modalPanel.setLayoutParams(lp);
            }
            modalPanel.setPadding(a.left, 0, a.right, a.bottom);
            return i;
          });

      LinearLayout grip = m.put(modalPanel, m.row(), MATCH, 24, 0);
      grip.setGravity(Gravity.CENTER);
      m.put(grip, new View(m), 36, 4, 0).setBackground(m.shape(m.blend(m.panel, m.sub, .42f), 2));
      dragFixedPanel(grip, modalPanel, shade, pickerDialog);
    }

    // Zone 1: Fixed Top Header + Breadcrumbs + Optional Inline New Folder
    LinearLayout topZone = m.add(modalPanel, m.col());
    m.pad(topZone, fromEnd ? 0 : 16, 0);

    LinearLayout headerRow = m.add(topZone, m.row());
    headerRow.setGravity(Gravity.CENTER_VERTICAL);
    m.pad(headerRow, 4, 2);
    TextView headingTv = m.put(headerRow, m.one(heading, 20, m.fg, true), 0, WRAP, 1);
    headingTv.setEllipsize(TextUtils.TruncateAt.MIDDLE);
    if (moveToSecure != null)
      m.tonalButton(headerRow, ic_lock_fill, "Move to Secure", () -> {
        closePickerOnly();
        moveToSecure.run();
      }, true);
    if (imports == null)
      m.button(headerRow, ic_create_new_folder, "New folder", this::toggleNewFolderBar)
          .setColorFilter(m.fg);
    if (m.secure.unlocked) w.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    m.button(headerRow, ic_close, "Close", pickerDialog::cancel);

    crumbHost = m.add(topZone, m.col());
    m.pad(crumbHost, 0, 2);

    newFolderBox = m.add(topZone, m.col());
    newFolderBox.setVisibility(View.GONE);
    buildInlineNewFolderRow(newFolderBox);

    m.gap(topZone, 4);

    // Zone 2: Constant-Height Flexible Middle Stage (never changes outer sheet size)
    listStage = m.put(modalPanel, new FrameLayout(m), MATCH, 0, 1);
    listStage.setClipChildren(true);

    // Zone 3: Pinned Bottom Action Bar
    footerHost = m.add(modalPanel, m.row());
    footerHost.setGravity(Gravity.CENTER_VERTICAL);
    m.pad(footerHost, fromEnd ? 0 : 16, 12);

    if (Build.VERSION.SDK_INT >= 33) {
      pickerDialog
          .getOnBackInvokedDispatcher()
          .registerOnBackInvokedCallback(
              android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::handleModalBack);
    }

    pickerDialog.setContentView(scrim);
    w.setLayout(MATCH, MATCH);
    w.setDecorFitsSystemWindows(false);
    pickerDialog.setOnDismissListener(
        closed -> {
          if (activeModal == this) activeModal = null;
          if (m.dialog == closed) {
            m.dialog =
                parentWorkspace != null && parentWorkspace.isShowing() ? parentWorkspace : null;
          }
        });
    pickerDialog.show();
    if (Motion.enabled())
      shade.animate().alpha(1f).setDuration(185).setInterpolator(Motion.EASE).start();
    m.systemBars(w);
    if (!fromEnd) {
      modalPanel.addOnLayoutChangeListener(
          new View.OnLayoutChangeListener() {
            public void onLayoutChange(
                View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
              v.removeOnLayoutChangeListener(this);
              Motion.enter(modalPanel, 0, modalPanel.getHeight());
            }
          });
    }
    return pickerDialog;
  }

  private void dragFixedPanel(View grip, View sheetView, View shade, Dialog dlg) {
    grip.setOnTouchListener(
        new View.OnTouchListener() {
          float start;
          long down;

          public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
              case MotionEvent.ACTION_DOWN:
                v.getParent().requestDisallowInterceptTouchEvent(true);
                shade.animate().cancel();
                sheetView.animate().cancel();
                start = e.getRawY() - sheetView.getTranslationY();
                down = e.getEventTime();
                break;
              case MotionEvent.ACTION_MOVE:
                sheetView.setTranslationY(Math.max(0, e.getRawY() - start));
                shade.setAlpha(
                    Math.max(0, 1 - sheetView.getTranslationY() / Math.max(1, sheetView.getHeight())));
                break;
              case MotionEvent.ACTION_CANCEL:
              case MotionEvent.ACTION_UP:
                boolean dismiss =
                    e.getActionMasked() == MotionEvent.ACTION_UP
                        && (sheetView.getTranslationY() > Math.min(m.dp(88), sheetView.getHeight() * .28f)
                            || sheetView.getTranslationY() > m.dp(28)
                                && sheetView.getTranslationY() * 1000
                                    > m.dp(800) * (e.getEventTime() - down));
                shade
                    .animate()
                    .alpha(dismiss ? 0f : 1f)
                    .setDuration(165)
                    .setInterpolator(Motion.EASE)
                    .start();
                sheetView
                    .animate()
                    .translationY(dismiss ? sheetView.getHeight() + m.dp(20) : 0f)
                    .setDuration(165)
                    .setInterpolator(Motion.EASE)
                    .withEndAction(
                        () -> {
                          if (dismiss) dlg.dismiss();
                        })
                    .start();
                break;
            }
            return true;
          }
        });
  }

  private void handleModalBack() {
    if (newFolderBox != null && newFolderBox.getVisibility() == View.VISIBLE) {
      newFolderBox.setVisibility(View.GONE);
      m.hideKeyboard();
      return;
    }
    while (!backStack.isEmpty()) {
      File prev = backStack.pop();
      if (m.valid(prev) && prev.isDirectory() && !prev.equals(currentDir)) {
        navigateTo(prev, -1, false);
        return;
      }
    }
    if (owner != null) owner.cancel();
  }

  private void buildInlineNewFolderRow(LinearLayout box) {
    m.gap(box, 6);
    LinearLayout row = m.add(box, m.row());
    row.setGravity(Gravity.CENTER_VERTICAL);
    newFolderInput = m.put(row, new EditText(m), 0, 42, 1);
    newFolderInput.setSingleLine(true);
    newFolderInput.setHint("Folder name");
    newFolderInput.setTextColor(m.fg);
    newFolderInput.setHintTextColor(m.sub);
    newFolderInput.setTextSize(14);
    newFolderInput.setBackground(m.shape(m.raised, 14));
    m.pad(newFolderInput, 14, 0);
    newFolderInput.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
    m.gap(row, 8);
    Runnable submit =
        () -> {
          if (currentDir == null) return;
          String raw = newFolderInput.getText().toString().trim();
          if (raw.isEmpty()) {
            newFolderInput.setError("Enter a name");
            return;
          }
          try {
            Disk.check(m.valid(currentDir) && currentDir.isDirectory(), "Folder unavailable");
            File next = Disk.child(currentDir, raw);
            Disk.check(next.mkdir(), "Cannot create folder");
            newFolderBox.setVisibility(View.GONE);
            m.hideKeyboard();
            navigateTo(next, 1, true);
          } catch (IOException e) {
            m.toast(e.getMessage());
          }
        };
    LinearLayout createPill = m.row();
    createPill.setGravity(Gravity.CENTER);
    m.pad(createPill, 14, 10);
    createPill.setMinimumHeight(m.dp(42));
    m.put(createPill, m.one("Create", 13, m.onChip, true), WRAP, WRAP, 0);
    m.touch(createPill, m.chip, 14, submit);
    m.put(row, createPill, WRAP, WRAP, 0);
    newFolderInput.setOnEditorActionListener(
        (v, a, e) -> {
          submit.run();
          return true;
        });
  }

  private void toggleNewFolderBar() {
    if (newFolderBox == null) return;
    boolean show = newFolderBox.getVisibility() != View.VISIBLE;
    newFolderBox.setVisibility(show ? View.VISIBLE : View.GONE);
    if (show) {
      newFolderInput.setText("New folder");
      newFolderInput.setSelection(0, newFolderInput.getText().length());
      newFolderInput.requestFocus();
      newFolderInput.post(
          () -> m.getSystemService(InputMethodManager.class).showSoftInput(newFolderInput, 0));
    } else {
      m.hideKeyboard();
    }
  }

  private void closePickerOnly() {
    m.hideKeyboard();
    if (parentWorkspace != null && owner != null) {
      owner.dismiss();
      if (parentWorkspace.isShowing()) m.dialog = parentWorkspace;
    } else {
      m.close();
    }
  }

  void show(File folder) {
    navigateTo(folder, 0, false);
  }

  void navigateTo(File folder, int navDir, boolean recordBack) {
    if (embeddedSheet != null) {
      showEmbedded(folder);
      return;
    }
    if (!m.valid(folder) || !folder.isDirectory()) {
      m.toast("Folder unavailable");
      return;
    }
    if (recordBack && currentDir != null && !currentDir.equals(folder)) {
      backStack.push(currentDir);
    }
    currentDir = folder;
    int id = ++generation;
    File root = m.volumes.rootFor(folder);

    breadcrumbs(m, crumbHost, folder, root, (target, direction) -> navigateTo(target, direction, true));
    updateModalFooter(folder, root);

    // If completely empty on initial launch, show a calm subtle placeholder without resizing
    if (listStage.getChildCount() == 0) {
      TextView placeholder = m.one("Loading…", 14, m.sub, false);
      placeholder.setGravity(Gravity.CENTER);
      listStage.addView(placeholder, new FrameLayout.LayoutParams(MATCH, MATCH));
    }

    boolean hidden = m.hidden;
    boolean transfer = "Copy here".equals(action) || "Move here".equals(action);
    m.scan.submit(
        () -> {
          ArrayList<File> children = new ArrayList<>();
          boolean failed = false;
          try {
            for (File f : Disk.list(folder))
              if ((hidden || !f.isHidden()) && (f.isDirectory() || imports != null && f.isFile())
                  && m.valid(f)) children.add(f);
            children.sort(Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
            if (imports != null) {
              Set<File> dirs = new HashSet<>();
              for (File child : children) if (child.isDirectory()) dirs.add(child);
              children.sort(Comparator.comparing(f -> !dirs.contains(f)));
              m.ui.post(() -> {
                if (owner == m.dialog && generation == id) importList(children, dirs, navDir);
              });
              return;
            }
          } catch (IOException | SecurityException ex) {
            failed = true;
          }
          List<File> stars = new ArrayList<>();
          if (transfer) {
            for (String path : m.orderedStars()) {
              File star = new File(path);
              if (!star.equals(folder) && m.valid(star) && star.isDirectory()) stars.add(star);
            }
          }
          final boolean unreadable = failed;
          m.ui.post(
              () -> {
                if (owner != m.dialog || generation != id) return;
                swapModalFolderList(folder, children, stars, unreadable, navDir);
              });
        });
  }

  static void breadcrumbs(
      Main m, LinearLayout crumbHost, File folder, File root, BiConsumer<File, Integer> navigate) {
    crumbHost.removeAllViews();
    List<File> drives = m.volumes.roots();

    // Row 1 (above): Storage selector pills when multiple storages (e.g. Internal + SD card) exist
    if (drives.size() > 1) {
      HorizontalScrollView storageScroll =
          m.put(crumbHost, new HorizontalScrollView(m), MATCH, WRAP, 0);
      storageScroll.setHorizontalScrollBarEnabled(false);
      LinearLayout storageStrip = m.row();
      storageStrip.setGravity(Gravity.CENTER_VERTICAL);
      storageScroll.addView(storageStrip);

      int currentDriveIdx = Math.max(0, drives.indexOf(root));
      for (int i = 0; i < drives.size(); i++) {
        File drive = drives.get(i);
        int targetIdx = i;
        Volumes.Drive volume = m.volumes.mounted.get(drive);
        Shortcut shortcut = volume != null ? Shortcut.drive(m, volume) : null;
        int ic = shortcut == null ? ic_storage : shortcut.icon();
        String label = shortcut == null ? m.title(drive) : shortcut.name();
        boolean selectedStorage = drive.equals(root);
        addStorageChip(
            m,
            storageStrip,
            ic,
            label,
            selectedStorage,
            () -> {
              if (!drive.equals(folder)) {
                int dir = selectedStorage ? -1 : (targetIdx > currentDriveIdx ? 1 : -1);
                navigate.accept(drive, dir);
              }
            });
        if (i + 1 < drives.size()) m.gap(storageStrip, 6);
      }
      m.gap(crumbHost, 6);
    }

    // Row 2 (below): Folder breadcrumb tree strictly for the currently selected storage
    HorizontalScrollView hScroll = m.put(crumbHost, new HorizontalScrollView(m), MATCH, WRAP, 0);
    hScroll.setHorizontalScrollBarEnabled(false);
    LinearLayout strip = m.row();
    strip.setGravity(Gravity.CENTER_VERTICAL);
    hScroll.addView(strip);

    Volumes.Drive activeVolume = m.volumes.mounted.get(root);
    Shortcut activeShortcut = activeVolume != null ? Shortcut.drive(m, activeVolume) : null;
    int rootIcon =
        drives.size() > 1
            ? ic_folder_open
            : (activeShortcut == null ? ic_storage : activeShortcut.icon());
    String rootLabel = activeShortcut == null ? m.title(root) : activeShortcut.name();
    boolean atStorageRoot = folder.equals(root);
    addCrumbChip(
        m,
        strip,
        rootIcon,
        rootLabel,
        atStorageRoot,
        () -> {
          if (!atStorageRoot) navigate.accept(root, -1);
        });

    if (!atStorageRoot) {
      ArrayList<File> chain = new ArrayList<>();
      for (File cur = folder; cur != null && !cur.equals(root); cur = cur.getParentFile()) {
        chain.add(cur);
      }
      Collections.reverse(chain);
      for (File step : chain) {
        m.gap(strip, 4);
        m.put(strip, m.icon(ic_chevron_right, m.sub), 15, 15, 0);
        m.gap(strip, 4);
        boolean active = step.equals(folder);
        addCrumbChip(
            m,
            strip,
            0,
            step.getName(),
            active,
            () -> {
              if (!active) navigate.accept(step, -1);
            });
      }
      hScroll.post(() -> hScroll.fullScroll(View.FOCUS_RIGHT));
    }
  }

  private static void addStorageChip(
      Main m,
      LinearLayout strip,
      int iconRes,
      String label,
      boolean selectedStorage,
      Runnable click) {
    LinearLayout chip = m.row();
    chip.setGravity(Gravity.CENTER_VERTICAL);
    m.pad(chip, 12, 5);
    chip.setMinimumHeight(m.dp(30));
    int bg = selectedStorage ? m.accent : m.raised;
    int ink = selectedStorage ? m.onAccent : m.fg;
    int iconColor = selectedStorage ? m.onAccent : m.accent;
    if (iconRes != 0) {
      m.put(chip, m.icon(iconRes, iconColor), 15, 15, 0);
      m.gap(chip, 6);
    }
    m.put(chip, m.one(label, 12, ink, selectedStorage), WRAP, WRAP, 0);
    chip.setContentDescription(label);
    chip.setSelected(selectedStorage);
    m.touch(chip, bg, 15, click);
    m.put(strip, chip, WRAP, WRAP, 0);
  }

  private static void addCrumbChip(
      Main m, LinearLayout strip, int iconRes, String label, boolean active, Runnable click) {
    LinearLayout chip = m.row();
    chip.setGravity(Gravity.CENTER_VERTICAL);
    m.pad(chip, 11, 5);
    chip.setMinimumHeight(m.dp(30));
    int bg = active ? m.chip : m.raised;
    int ink = active ? m.onChip : m.sub;
    if (iconRes != 0) {
      m.put(chip, m.icon(iconRes, active ? m.onChip : m.accent), 15, 15, 0);
      m.gap(chip, 5);
    }
    m.put(chip, m.one(label, 12.5f < 13 ? 12 : 13, ink, active), WRAP, WRAP, 0);
    chip.setContentDescription(label);
    m.touch(chip, bg, 15, click);
    m.put(strip, chip, WRAP, WRAP, 0);
  }

  private void updateModalFooter(File folder, File root) {
    footerHost.removeAllViews();
    if (!folder.equals(root)) {
      File parent = folder.getParentFile();
      LinearLayout upBtn =
          m.pill(
              ic_arrow_back,
              "Back",
              m.raised,
              m.fg,
              () -> navigateTo(parent, -1, false));
      upBtn.setContentDescription("Up to " + m.title(parent));
      m.put(footerHost, upBtn, WRAP, WRAP, 0);
      m.gap(footerHost, 10);
    }
    if (imports != null) {
      importButton = m.pill(ic_lock_fill, action, m.accent, m.onAccent, () -> {
        if (imports.isEmpty() || !m.secure.unlocked) return;
        closePickerOnly();
        m.secure.move(new ArrayList<>(imports));
      });
      m.put(footerHost, importButton, 0, WRAP, 1);
      updateImportCount();
      return;
    }
    if (!folder.equals(root) || allowRoot) {
      LinearLayout confirmBtn =
          m.pill(
              ic_check,
              action,
              m.accent,
              m.onAccent,
              () -> {
                if (!m.all || !m.valid(folder) || !folder.isDirectory()) {
                  m.toast("Folder unavailable");
                  return;
                }
                closePickerOnly();
                accept.accept(folder);
              });
      confirmBtn.setContentDescription(action);
      m.put(footerHost, confirmBtn, 0, WRAP, 1);
    }
  }

  private void updateImportCount() {
    importButton.setEnabled(!imports.isEmpty());
    importButton.setAlpha(imports.isEmpty() ? .45f : 1f);
    TextView label = (TextView) importButton.getChildAt(importButton.getChildCount() - 1);
    label.setText(imports.isEmpty() ? action : "Move to Secure (" + imports.size() + ")");
  }

  private void importList(List<File> files, Set<File> dirs, int direction) {
    listStage.removeAllViews();
    if (files.isEmpty()) {
      TextView empty = m.label("Empty folder", 15, m.sub, false);
      empty.setGravity(Gravity.CENTER);
      listStage.addView(empty);
      return;
    }
    ListView list = new ListView(m);
    list.setDivider(null);
    list.setAdapter(new BaseAdapter() {
      public int getCount() { return files.size(); }
      public File getItem(int i) { return files.get(i); }
      public long getItemId(int i) { return i; }

      public View getView(int i, View reuse, ViewGroup parent) {
        File f = getItem(i);
        boolean dir = dirs.contains(f);
        LinearLayout row = (LinearLayout) reuse;
        if (row == null) {
          row = m.row();
          m.pad(row, 18, 3);
          m.put(row, m.icon(ic_folder_fill, m.accent), 24, 24, 0);
          m.put(row, m.one("", 15, m.fg, false), 0, WRAP, 1);
          m.put(row, new CheckBox(m), 48, 48, 0);
        }
        ((ImageView) row.getChildAt(0)).setImageResource(dir ? ic_folder_fill : ic_article_fill);
        TextView title = (TextView) row.getChildAt(1);
        m.pad(title, 12, 0);
        title.setText(f.getName());
        CheckBox check = (CheckBox) row.getChildAt(2);
        check.setButtonTintList(ColorStateList.valueOf(m.accent));
        check.setContentDescription("Select " + f.getName());
        check.setChecked(imports.contains(f));
        check.setOnClickListener(v -> {
          if (check.isChecked()) imports.add(f);
          else imports.remove(f);
          updateImportCount();
        });
        m.touch(row, 0, 18, () -> {
          if (dir) navigateTo(f, 1, true);
          else check.performClick();
        });
        return row;
      }
    });
    listStage.addView(list, new FrameLayout.LayoutParams(MATCH, MATCH));
    Motion.enter(list, direction * m.dp(22), 0);
  }

  private void swapModalFolderList(
      File folder, List<File> children, List<File> stars, boolean unreadable, int navDir) {
    ScrollView nextScroll = new ScrollView(m);
    nextScroll.setFillViewport(true);
    nextScroll.setVerticalScrollBarEnabled(false);
    nextScroll.setClipToPadding(false);
    boolean fromEnd = SideSheet.landscape(m);
    nextScroll.setPadding(fromEnd ? 0 : m.dp(16), m.dp(4), fromEnd ? 0 : m.dp(16), m.dp(8));

    LinearLayout content = m.col();
    nextScroll.addView(content, new FrameLayout.LayoutParams(MATCH, WRAP));

    if (!stars.isEmpty()) {
      m.hint(content, "Starred folders");
      HorizontalScrollView strip = m.put(content, new HorizontalScrollView(m), MATCH, WRAP, 0);
      strip.setHorizontalScrollBarEnabled(false);
      LinearLayout shortcuts = m.row();
      strip.addView(shortcuts);
      for (File star : stars) {
        LinearLayout chip = m.pill(ic_star, m.title(star), m.chip, m.onChip,
            () -> navigateTo(star, 1, true));
        chip.setContentDescription("Starred folder " + star);
        chip.setTooltipText(star.getPath());
        m.put(shortcuts, chip, WRAP, WRAP, 0);
        m.gap(shortcuts, 8);
      }
      m.gap(content, 8);
    }
    if (unreadable) {
      centerEmptyMessage(content, "Cannot read this folder");
    } else if (children.isEmpty()) {
      centerEmptyMessage(content, "No subfolders");
    } else {
      if (children.size() > 8) {
        LinearLayout filterBar = m.put(content, m.row(), MATCH, 40, 0);
        filterBar.setBackground(m.shape(m.raised, 20));
        m.pad(filterBar, 14, 0);
        m.put(filterBar, m.icon(ic_search, m.sub), 17, 17, 0);
        m.gap(filterBar, 8);
        EditText filterIn = m.put(filterBar, new EditText(m), 0, 40, 1);
        filterIn.setSingleLine(true);
        filterIn.setBackground(null);
        filterIn.setHint("Filter folders…");
        filterIn.setTextSize(14);
        filterIn.setTextColor(m.fg);
        filterIn.setHintTextColor(m.sub);
        ImageView clearBtn = m.put(filterBar, m.icon(ic_close, m.sub), 30, 30, 0);
        m.pad(clearBtn, 6, 6);
        clearBtn.setVisibility(View.GONE);
        m.touch(clearBtn, 0, 15, () -> filterIn.setText(""));
        m.gap(content, 8);

        LinearLayout rowsBox = m.add(content, m.col());
        populateSubfolderCard(rowsBox, children, 0);

        filterIn.addTextChangedListener(
            new TextWatcher() {
              public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

              public void onTextChanged(CharSequence s, int a, int b, int c) {}

              public void afterTextChanged(Editable e) {
                String q = e.toString().trim().toLowerCase(Locale.ROOT);
                clearBtn.setVisibility(q.isEmpty() ? View.GONE : View.VISIBLE);
                if (q.isEmpty()) {
                  populateSubfolderCard(rowsBox, children, 0);
                } else {
                  List<File> filtered = new ArrayList<>();
                  for (File c : children) {
                    if (c.getName().toLowerCase(Locale.ROOT).contains(q)) filtered.add(c);
                  }
                  populateSubfolderCard(rowsBox, filtered, 0);
                }
              }
            });
      } else {
        LinearLayout rowsBox = m.add(content, m.col());
        populateSubfolderCard(rowsBox, children, 0);
      }
    }

    int oldCount = listStage.getChildCount();
    List<View> outgoing = new ArrayList<>(oldCount);
    for (int i = 0; i < oldCount; i++) outgoing.add(listStage.getChildAt(i));

    listStage.addView(nextScroll, new FrameLayout.LayoutParams(MATCH, MATCH));

    if (!Motion.enabled() || navDir == 0 || outgoing.isEmpty()) {
      for (View old : outgoing) listStage.removeView(old);
      return;
    }

    int rtlSign = modalPanel.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? -1 : 1;
    float shift = m.dp(26) * navDir * rtlSign;
    for (View old : outgoing) {
      old.animate().cancel();
      old.animate()
          .translationX(-shift)
          .alpha(0f)
          .setDuration(175)
          .setInterpolator(Motion.EASE)
          .withEndAction(() -> listStage.removeView(old))
          .start();
    }
    nextScroll.setTranslationX(shift);
    nextScroll.setAlpha(0f);
    nextScroll
        .animate()
        .translationX(0f)
        .alpha(1f)
        .setDuration(195)
        .setInterpolator(Motion.EASE)
        .start();
  }

  private void centerEmptyMessage(LinearLayout parent, String msg) {
    parent.setGravity(Gravity.CENTER);
    LinearLayout box = m.put(parent, m.col(), MATCH, 0, 1);
    box.setGravity(Gravity.CENTER);
    ImageView ic = m.put(box, m.icon(ic_folder_open, m.sub), 32, 32, 0);
    ic.setAlpha(0.55f);
    m.gap(box, 8);
    m.put(box, m.one(msg, 14, m.sub, false), WRAP, WRAP, 0);
  }

  private void populateSubfolderCard(LinearLayout list, List<File> children, int start) {
    list.removeAllViews();
    if (children.isEmpty()) {
      TextView empty = m.add(list, m.one("No matching folders", 14, m.sub, false));
      m.pad(empty, 12, 14);
      return;
    }
    LinearLayout card = m.add(list, m.col());
    card.setBackground(m.shape(m.raised, 20));
    card.setClipToOutline(true);

    if (start > 0) {
      folderRow(
          card,
          ic_arrow_back,
          "Previous folders",
          false,
          () -> populateSubfolderCard(list, children, start - 50));
      addDivider(card);
    }
    int end = Math.min(start + 50, children.size());
    for (int i = start; i < end; i++) {
      File child = children.get(i);
      folderRow(card, ic_folder_open, child.getName(), true, () -> navigateTo(child, 1, true));
      if (i + 1 < end || end < children.size()) addDivider(card);
    }
    if (end < children.size()) {
      folderRow(
          card,
          ic_arrow_forward,
          "More folders",
          false,
          () -> populateSubfolderCard(list, children, start + 50));
    }
  }

  private void addDivider(LinearLayout parent) {
    View div = new View(m);
    div.setBackgroundColor(m.blend(m.raised, m.line, .5f));
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, 1);
    lp.setMarginStart(m.dp(48));
    parent.addView(div, lp);
  }

  private void folderRow(
      LinearLayout group, int icon, String label, boolean chevron, Runnable click) {
    LinearLayout row = m.add(group, m.row());
    row.setGravity(Gravity.CENTER_VERTICAL);
    m.pad(row, 14, 12);
    row.setMinimumHeight(m.dp(48));
    m.put(row, m.icon(icon, m.accent), 21, 21, 0);
    m.gap(row, 13);
    m.put(row, m.one(label, 15, m.fg, false), 0, WRAP, 1);
    if (chevron) {
      m.gap(row, 8);
      m.put(row, m.icon(ic_chevron_right, m.sub), 17, 17, 0);
    }
    row.setContentDescription(label);
    row.setBackground(
        new RippleDrawable(
            ColorStateList.valueOf(m.dark ? 0x26ffffff : 0x16000000),
            null,
            new ColorDrawable(Color.WHITE)));
    row.setOnClickListener(v -> click.run());
  }

  // Embedded mode used inside Settings -> Start page
  private void showEmbedded(File folder) {
    int id = ++generation;
    currentDir = folder;
    embeddedSheet.removeAllViews();
    View ancestor = (View) embeddedSheet.getParent().getParent();
    if (ancestor != null) ancestor.scrollTo(0, 0);
    if (!m.valid(folder)) {
      m.hint(embeddedSheet, "Folder unavailable");
      return;
    }
    File root = m.volumes.rootFor(folder);
    header.accept(embeddedSheet, folder);
    if (!folder.equals(root)) {
      File parent = folder.getParentFile();
      m.optionRow(
          embeddedSheet,
          ic_arrow_upward,
          "Up to " + m.title(parent),
          () -> showEmbedded(parent));
    }
    for (File drive : m.volumes.roots()) {
      if (!drive.equals(root)) {
        Volumes.Drive volume = m.volumes.mounted.get(drive);
        Shortcut shortcut = volume != null ? Shortcut.drive(m, volume) : null;
        m.optionRow(
            embeddedSheet,
            shortcut == null ? ic_storage : shortcut.icon(),
            shortcut == null ? m.title(drive) : shortcut.name(),
            () -> showEmbedded(drive));
      }
    }
    m.gap(embeddedSheet, 6);
    LinearLayout listHost = m.add(embeddedSheet, m.col());
    boolean hidden = m.hidden;
    m.scan.submit(
        () -> {
          ArrayList<File> children = new ArrayList<>();
          try {
            for (File f : Disk.list(folder))
              if (f.isDirectory() && (hidden || !f.isHidden()) && m.valid(f)) children.add(f);
            children.sort(Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
          } catch (IOException | SecurityException ex) {
            m.ui.post(
                () -> {
                  if (owner == m.dialog && generation == id) {
                    listHost.removeAllViews();
                    m.hint(listHost, "Cannot read this folder");
                  }
                });
            return;
          }
          m.ui.post(
              () -> {
                if (owner == m.dialog && generation == id) {
                  populateEmbeddedList(listHost, children, 0);
                }
              });
        });
  }

  private void populateEmbeddedList(LinearLayout list, List<File> children, int start) {
    list.removeAllViews();
    if (children.isEmpty()) {
      m.hint(list, "No subfolders");
      return;
    }
    LinearLayout card = m.add(list, m.col());
    card.setBackground(m.shape(m.raised, 20));
    card.setClipToOutline(true);
    if (start > 0) {
      folderRow(
          card,
          ic_arrow_back,
          "Previous folders",
          false,
          () -> populateEmbeddedList(list, children, start - 50));
      addDivider(card);
    }
    int end = Math.min(start + 50, children.size());
    for (int i = start; i < end; i++) {
      File child = children.get(i);
      folderRow(card, ic_folder_open, child.getName(), true, () -> showEmbedded(child));
      if (i + 1 < end || end < children.size()) addDivider(card);
    }
    if (end < children.size()) {
      folderRow(
          card,
          ic_arrow_forward,
          "More folders",
          false,
          () -> populateEmbeddedList(list, children, start + 50));
    }
  }

  static File previous(Main m) {
    return new File(m.getFilesDir(), "Workspace");
  }

  static boolean hasPreviousFiles(Main m) {
    String[] names = previous(m).list();
    if (names != null) for (String name : names) if (!name.equals(Disk.BIN)) return true;
    return false;
  }

  static File oldBin(Main m) {
    return new File(previous(m), Disk.BIN);
  }

  static boolean hasPreviousBin(Main m) {
    String[] names = oldBin(m).list();
    return names != null && names.length > 0;
  }

  static void recoverBin(Main m) {
    m.confirm(
        "Recover deleted files?",
        "Copy the contents of the previous Bin into shared storage. Other apps may see these files."
            + " Private originals stay in place.",
        "Choose folder",
        () ->
            choose(
                m,
                "Recover deleted files",
                "Recover here",
                dest -> {
                  File[] result = new File[1];
                  m.job(
                      () -> {
                        File target = result[0] = Disk.unique(dest, "Recovered Bin");
                        Disk.check(target.mkdir(), "Cannot create folder");
                        for (File box : Disk.list(oldBin(m).getCanonicalFile())) {
                          Disk.safe(box);
                          if (box.isDirectory())
                            for (File file : Disk.list(box))
                              Disk.transfer(file, Disk.unique(target, file.getName()), false);
                        }
                        return "Recovered deleted files";
                      },
                      () -> m.openDir(result[0]));
                }));
  }

  static void recover(Main m) {
    m.confirm(
        "Recover previous files?",
        "Copy files from earlier versions, including hidden files, into a new folder in shared"
            + " storage. Other apps may see the copies. Private originals stay in place. Bin items"
            + " are excluded.",
        "Choose folder",
        () ->
            choose(
                m,
                "Recover to",
                "Recover here",
                dest ->
                    m.job(
                        () -> {
                          File target = Disk.unique(dest, "Recovered files");
                          Disk.transfer(previous(m).getCanonicalFile(), target, false);
                          return "Copied to " + target.getName();
                        },
                        () -> m.openDir(dest))));
  }
}
