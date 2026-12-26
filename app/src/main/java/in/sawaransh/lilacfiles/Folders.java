package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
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

/** A folder choice belongs to one operation and never changes the active tab or closes a workspace. */
final class Folders {
  final Main m;
  final String title, action;
  final boolean allowRoot;
  final Consumer<File> accept;
  final LinearLayout sheet;
  final Dialog owner;
  final Dialog parentWorkspace;
  final BiConsumer<LinearLayout, File> header;
  int generation;
  String filterText = "";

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
    if (!m.all) {
      m.accessInfo();
      return;
    }
    File start =
        initialDir != null && m.valid(initialDir) && initialDir.isDirectory()
            ? initialDir
            : m.valid(m.dir) && m.dir.isDirectory() ? m.dir : m.root;
    new Folders(m, title, action, allowRoot, accept).show(start);
  }

  private Folders(Main m, String title, String action, boolean allowRoot, Consumer<File> accept) {
    this.allowRoot = allowRoot;
    this.title = title;
    this.m = m;
    this.action = action;
    this.accept = accept;
    header = null;
    if (WorkspaceScreen.isWorkspaceDialog(m.dialog) && m.dialog.isShowing()) {
      parentWorkspace = m.dialog;
      LinearLayout hostSheet = openOverlaySheet(title);
      sheet = m.add(hostSheet, m.col());
      owner = m.dialog;
    } else {
      parentWorkspace = null;
      sheet = m.add(m.sheet(title), m.col());
      owner = m.dialog;
    }
  }

  // An embedded picker keeps Settings open and lets the caller render its own confirmation.
  Folders(Preferences ui, BiConsumer<LinearLayout, File> header) {
    m = ui.m;
    this.header = header;
    sheet = m.add(ui.box, m.col());
    owner = m.dialog;
    parentWorkspace = null;
    allowRoot = true;
    title = action = null;
    accept = null;
  }

  private LinearLayout openOverlaySheet(String heading) {
    boolean fromEnd = SideSheet.landscape(m);
    ScrollView sc = new ScrollView(m);
    sc.setVerticalScrollBarEnabled(false);
    View shade = new View(m);
    Dialog pickerDialog =
        new Dialog(m, android.R.style.Theme_Material_Light_NoActionBar) {
          @Override
          public void cancel() {
            m.hideKeyboard();
            if (!Motion.enabled()) {
              super.cancel();
              return;
            }
            shade.animate().alpha(0).setDuration(170).setInterpolator(Motion.EASE).start();
            if (fromEnd) {
              SideSheet.exit(sc, this::dismiss);
              return;
            }
            sc.animate()
                .translationY(sc.getHeight())
                .setDuration(170)
                .setInterpolator(Motion.EASE)
                .withEndAction(this::dismiss)
                .start();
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
    shade.setBackgroundColor(m.amoled() ? 0x72000000 : 0x660e0917);
    scrim.addView(shade, new FrameLayout.LayoutParams(MATCH, MATCH));
    if (Motion.enabled()) shade.setAlpha(0f);
    scrim.setOnClickListener(v -> pickerDialog.cancel());

    LinearLayout b = m.col();
    b.setPadding(m.dp(16), m.dp(fromEnd ? 14 : 4), m.dp(16), m.dp(16));
    sc.addView(b);
    if (fromEnd) {
      SideSheet.attach(m, scrim, sc, m.panel);
    } else {
      GradientDrawable surface = m.shape(m.panel, 0);
      float r = m.dp(28);
      surface.setCornerRadii(new float[] {r, r, r, r, 0, 0, 0, 0});
      sc.setBackground(surface);
      sc.setElevation(m.dp(10));
      sc.setClipToOutline(true);
      sc.setClickable(true);
      FrameLayout.LayoutParams lp =
          new FrameLayout.LayoutParams(
              Math.min(m.dp(540), m.getResources().getDisplayMetrics().widthPixels),
              WRAP,
              Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
      lp.topMargin = m.dp(48);
      scrim.addView(sc, lp);
      scrim.setOnApplyWindowInsetsListener(
          (v, i) -> {
            Insets a =
                i.getInsets(
                    WindowInsets.Type.systemBars()
                        | WindowInsets.Type.ime()
                        | WindowInsets.Type.displayCutout());
            v.setPadding(0, a.top, 0, 0);
            sc.setPadding(a.left, 0, a.right, a.bottom);
            return i;
          });
      LinearLayout grip = m.put(b, m.row(), MATCH, 22, 0);
      grip.setGravity(Gravity.CENTER);
      m.put(grip, new View(m), 34, 4, 0).setBackground(m.shape(m.blend(m.panel, m.sub, .42f), 2));
      m.dragSheet(grip, sc, shade, pickerDialog);
    }
    LinearLayout h = m.add(b, m.row());
    m.pad(h, 4, 0);
    TextView name = m.put(h, m.one(heading, 19, m.fg, true), 0, WRAP, 1);
    name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
    m.button(h, ic_close, "Close", pickerDialog::cancel);
    m.gap(b, 6);

    pickerDialog.setContentView(scrim);
    w.setLayout(MATCH, MATCH);
    w.setDecorFitsSystemWindows(false);
    pickerDialog.setOnDismissListener(
        closed -> {
          if (m.dialog == closed) {
            m.dialog =
                parentWorkspace != null && parentWorkspace.isShowing() ? parentWorkspace : null;
          }
        });
    pickerDialog.show();
    if (Motion.enabled())
      shade.animate().alpha(1f).setDuration(180).setInterpolator(Motion.EASE).start();
    m.systemBars(w);
    if (!fromEnd) {
      sc.addOnLayoutChangeListener(
          new View.OnLayoutChangeListener() {
            public void onLayoutChange(
                View v, int l, int t, int r, int bot, int ol, int ot, int or, int ob) {
              v.removeOnLayoutChangeListener(this);
              Motion.enter(sc, 0, sc.getHeight());
            }
          });
    }
    return b;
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
    int id = ++generation;
    filterText = "";
    sheet.removeAllViews();
    View ancestor = (View) sheet.getParent().getParent();
    if (ancestor != null) ancestor.scrollTo(0, 0);
    if (!m.valid(folder)) {
      m.hint(sheet, "Folder unavailable");
      return;
    }
    File root = m.volumes.rootFor(folder);
    if (header != null) {
      header.accept(sheet, folder);
      renderBreadcrumbsAndVolumes(folder, root, true);
    } else {
      renderCompactHeaderCard(folder, root);
      renderBreadcrumbsAndVolumes(folder, root, false);
    }

    m.gap(sheet, 8);
    LinearLayout listHost = m.add(sheet, m.col());
    TextView loading = m.add(listHost, m.one("Loading folders…", 13, m.sub, false));
    m.pad(loading, 10, 10);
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
                if (owner == m.dialog && generation == id) renderFolderBrowser(listHost, children);
              });
        });
  }

  private void renderCompactHeaderCard(File folder, File root) {
    LinearLayout card = m.add(sheet, m.col());
    card.setBackground(m.shape(m.raised, 18));
    m.pad(card, 12, 10);

    LinearLayout bar = m.add(card, m.row());
    bar.setGravity(Gravity.CENTER_VERTICAL);

    if (!folder.equals(root)) {
      File parent = folder.getParentFile();
      ImageView up = m.put(bar, m.icon(ic_arrow_upward, m.onChip), 34, 34, 0);
      m.pad(up, 8, 8);
      String upDesc = "Up to " + m.title(parent);
      up.setContentDescription(upDesc);
      up.setTooltipText(upDesc);
      m.touch(up, m.chip, 17, () -> show(parent));
      Motion.press(up, .92f);
      m.gap(bar, 10);
    } else {
      ImageView rootIcon = m.put(bar, m.icon(ic_folder_fill, m.accent), 32, 32, 0);
      m.pad(rootIcon, 6, 6);
      rootIcon.setBackground(m.shape(m.chip, 11));
      m.gap(bar, 10);
    }

    LinearLayout info = m.put(bar, m.col(), 0, WRAP, 1);
    m.add(info, m.one(m.title(folder), 15, m.fg, true));
    String subPath =
        folder.equals(root)
            ? "Storage root"
            : m.title(root) + " / " + root.toPath().relativize(folder.toPath());
    TextView pathTv = m.add(info, m.one(subPath, 11, m.sub, false));
    pathTv.setEllipsize(TextUtils.TruncateAt.START);

    LinearLayout newFolderBox = m.col();
    newFolderBox.setVisibility(View.GONE);

    ImageView addBtn = m.put(bar, m.icon(ic_create_new_folder, m.fg), 36, 36, 0);
    m.pad(addBtn, 8, 8);
    addBtn.setContentDescription("New folder");
    addBtn.setTooltipText("New folder");

    if (!folder.equals(root) || allowRoot) {
      m.gap(bar, 6);
      LinearLayout confirmPill = m.row();
      confirmPill.setGravity(Gravity.CENTER);
      m.pad(confirmPill, 13, 8);
      confirmPill.setMinimumHeight(m.dp(36));
      m.put(confirmPill, m.icon(ic_check, m.onAccent), 16, 16, 0);
      m.gap(confirmPill, 5);
      m.put(confirmPill, m.one(action, 13, m.onAccent, true), WRAP, WRAP, 0);
      confirmPill.setContentDescription(action);
      m.touch(
          confirmPill,
          m.accent,
          18,
          () -> {
            if (!m.all || !m.valid(folder) || !folder.isDirectory()) {
              m.toast("Folder unavailable");
              return;
            }
            closePickerOnly();
            accept.accept(folder);
          });
      Motion.press(confirmPill, .95f);
      m.put(bar, confirmPill, WRAP, WRAP, 0);
    }

    // Inline new-folder creator so the user never loses the picker context
    m.add(card, newFolderBox);
    m.gap(newFolderBox, 8);
    LinearLayout inputRow = m.add(newFolderBox, m.row());
    inputRow.setGravity(Gravity.CENTER_VERTICAL);
    EditText nameIn = m.put(inputRow, new EditText(m), 0, 38, 1);
    nameIn.setSingleLine(true);
    nameIn.setHint("New folder name");
    nameIn.setTextColor(m.fg);
    nameIn.setHintTextColor(m.sub);
    nameIn.setTextSize(14);
    nameIn.setBackground(m.shape(m.panel, 12));
    m.pad(nameIn, 12, 0);
    nameIn.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
    m.gap(inputRow, 6);
    Runnable createNow =
        () -> {
          String raw = nameIn.getText().toString().trim();
          if (raw.isEmpty()) {
            nameIn.setError("Enter a name");
            return;
          }
          try {
            Disk.check(m.valid(folder) && folder.isDirectory(), "Folder unavailable");
            File next = Disk.child(folder, raw);
            Disk.check(next.mkdir(), "Cannot create folder");
            m.hideKeyboard();
            show(next);
          } catch (IOException e) {
            m.toast(e.getMessage());
          }
        };
    LinearLayout createBtn = m.row();
    createBtn.setGravity(Gravity.CENTER);
    m.pad(createBtn, 12, 8);
    createBtn.setMinimumHeight(m.dp(38));
    m.put(createBtn, m.one("Create", 13, m.onChip, true), WRAP, WRAP, 0);
    m.touch(createBtn, m.chip, 12, createNow);
    m.put(inputRow, createBtn, WRAP, WRAP, 0);
    nameIn.setOnEditorActionListener(
        (v, a, e) -> {
          createNow.run();
          return true;
        });

    m.touch(
        addBtn,
        0,
        18,
        () -> {
          boolean open = newFolderBox.getVisibility() != View.VISIBLE;
          newFolderBox.setVisibility(open ? View.VISIBLE : View.GONE);
          if (open) {
            nameIn.setText("New folder");
            nameIn.setSelection(0, nameIn.getText().length());
            nameIn.requestFocus();
            nameIn.post(
                () -> m.getSystemService(InputMethodManager.class).showSoftInput(nameIn, 0));
          } else {
            m.hideKeyboard();
          }
        });
  }

  private void renderBreadcrumbsAndVolumes(File folder, File root, boolean includeExplicitUpChip) {
    List<File> drives = m.volumes.roots();
    boolean hasAncestors = !folder.equals(root);
    if (!hasAncestors && drives.size() <= 1) return;

    m.gap(sheet, 6);
    HorizontalScrollView hScroll = m.add(sheet, new HorizontalScrollView(m));
    hScroll.setHorizontalScrollBarEnabled(false);
    LinearLayout strip = m.row();
    hScroll.addView(strip);

    if (includeExplicitUpChip && hasAncestors) {
      File parent = folder.getParentFile();
      addNavChip(strip, ic_arrow_upward, "Up to " + m.title(parent), false, () -> show(parent));
      m.gap(strip, 6);
    }

    // Mounted storage roots
    for (int i = 0; i < drives.size(); i++) {
      File drive = drives.get(i);
      Volumes.Drive volume = m.volumes.mounted.get(drive);
      Shortcut shortcut = volume != null ? Shortcut.drive(m, volume) : null;
      int ic = shortcut == null ? ic_storage : shortcut.icon();
      String label = shortcut == null ? m.title(drive) : shortcut.name();
      boolean activeRoot = drive.equals(root) && folder.equals(root);
      addNavChip(strip, ic, label, activeRoot, () -> show(drive));
      if (i + 1 < drives.size() || hasAncestors) m.gap(strip, 6);
    }

    // Breadcrumb trail for quick jump to any ancestor
    if (hasAncestors) {
      ArrayList<File> chain = new ArrayList<>();
      for (File cur = folder; cur != null && !cur.equals(root); cur = cur.getParentFile()) {
        chain.add(cur);
      }
      Collections.reverse(chain);
      for (int i = 0; i < chain.size(); i++) {
        File step = chain.get(i);
        boolean current = step.equals(folder);
        addNavChip(strip, 0, step.getName(), current, () -> {
          if (!current) show(step);
        });
        if (i + 1 < chain.size()) m.gap(strip, 6);
      }
      hScroll.post(() -> hScroll.fullScroll(View.FOCUS_RIGHT));
    }
  }

  private void addNavChip(
      LinearLayout strip, int iconRes, String label, boolean active, Runnable click) {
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
    m.put(chip, m.one(label, 12, ink, active), WRAP, WRAP, 0);
    chip.setContentDescription(label);
    m.touch(chip, bg, 15, click);
    m.put(strip, chip, WRAP, WRAP, 0);
  }

  private void renderFolderBrowser(LinearLayout listHost, List<File> children) {
    listHost.removeAllViews();
    if (children.size() > 6) {
      LinearLayout filterBar = m.put(listHost, m.row(), MATCH, 38, 0);
      filterBar.setBackground(m.shape(m.raised, 19));
      m.pad(filterBar, 12, 0);
      m.put(filterBar, m.icon(ic_search, m.sub), 16, 16, 0);
      m.gap(filterBar, 8);
      EditText filterIn = m.put(filterBar, new EditText(m), 0, 38, 1);
      filterIn.setSingleLine(true);
      filterIn.setBackground(null);
      filterIn.setHint("Filter " + children.size() + " subfolders…");
      filterIn.setTextSize(13.5f);
      filterIn.setTextColor(m.fg);
      filterIn.setHintTextColor(m.sub);
      ImageView clearBtn = m.put(filterBar, m.icon(ic_close, m.sub), 28, 28, 0);
      m.pad(clearBtn, 6, 6);
      clearBtn.setVisibility(View.GONE);
      m.touch(clearBtn, 0, 14, () -> filterIn.setText(""));
      m.gap(listHost, 6);

      LinearLayout rowsBox = m.add(listHost, m.col());
      page(rowsBox, children, 0);

      filterIn.addTextChangedListener(
          new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

            public void onTextChanged(CharSequence s, int a, int b, int c) {}

            public void afterTextChanged(Editable e) {
              filterText = e.toString().trim().toLowerCase(Locale.ROOT);
              clearBtn.setVisibility(filterText.isEmpty() ? View.GONE : View.VISIBLE);
              if (filterText.isEmpty()) {
                page(rowsBox, children, 0);
              } else {
                List<File> filtered = new ArrayList<>();
                for (File c : children) {
                  if (c.getName().toLowerCase(Locale.ROOT).contains(filterText)) filtered.add(c);
                }
                page(rowsBox, filtered, 0);
              }
            }
          });
      return;
    }
    LinearLayout rowsBox = m.add(listHost, m.col());
    page(rowsBox, children, 0);
  }

  void page(LinearLayout list, List<File> children, int start) {
    list.removeAllViews();
    if (children.isEmpty()) {
      TextView empty =
          m.add(
              list,
              m.one(
                  filterText.isEmpty() ? "No subfolders in this location" : "No matching subfolders",
                  13,
                  m.sub,
                  false));
      m.pad(empty, 12, 10);
      return;
    }

    LinearLayout card = m.add(list, m.col());
    card.setBackground(m.shape(m.raised, 18));
    card.setClipToOutline(true);

    if (start > 0) {
      compactRow(card, ic_arrow_back, "Previous folders", false, () -> page(list, children, start - 40));
      addDivider(card);
    }
    int end = Math.min(start + 40, children.size());
    for (int i = start; i < end; i++) {
      File child = children.get(i);
      compactRow(card, ic_folder_open, child.getName(), true, () -> show(child));
      if (i + 1 < end || end < children.size()) addDivider(card);
    }
    if (end < children.size()) {
      compactRow(card, ic_arrow_forward, "More folders", false, () -> page(list, children, start + 40));
    }
  }

  private void addDivider(LinearLayout parent) {
    View div = new View(m);
    div.setBackgroundColor(m.blend(m.raised, m.line, .55f));
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, 1);
    lp.setMarginStart(m.dp(42));
    parent.addView(div, lp);
  }

  private void compactRow(
      LinearLayout group, int icon, String label, boolean chevron, Runnable click) {
    LinearLayout row = m.add(group, m.row());
    row.setGravity(Gravity.CENTER_VERTICAL);
    m.pad(row, 12, 10);
    row.setMinimumHeight(m.dp(42));
    m.put(row, m.icon(icon, m.accent), 19, 19, 0);
    m.gap(row, 11);
    m.put(row, m.one(label, 14, m.fg, false), 0, WRAP, 1);
    if (chevron) {
      m.gap(row, 6);
      m.put(row, m.icon(ic_chevron_right, m.sub), 16, 16, 0);
    }
    row.setContentDescription(label);
    row.setBackground(
        new RippleDrawable(
            ColorStateList.valueOf(m.dark ? 0x26ffffff : 0x16000000),
            null,
            new ColorDrawable(Color.WHITE)));
    row.setOnClickListener(v -> click.run());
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
