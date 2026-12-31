package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import android.view.inputmethod.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** Private screen. Only Main supplies local paths. Incoming attachments always use read grants. */
public final class DocumentActivity extends Activity {
  @Override
  protected void attachBaseContext(Context base) {
    super.attachBaseContext(Locales.apply(base));
  }

  static final int LIMIT = 2 * 1024 * 1024;
  static final int MATCH = -1, WRAP = -2;
  final ExecutorService io = Executors.newSingleThreadExecutor();
  LinearLayout root, header, tools, find;
  TextView title, status;
  EditText edit, query;
  int bg, fg, sub, panel, accent, chip;
  File file;
  Uri uri;
  String name, type, saved = "", rootPath;
  boolean fresh, saving, bom, dirty, closeAfterSave, fullscreen;
  byte[] original;
  AttachmentView preview;

  static Intent screen(Main m) {
    return new Intent(m, DocumentActivity.class)
        .putExtra("palette", new int[] {m.bg, m.fg, m.sub, m.panel, m.accent, m.chip});
  }

  static boolean textFile(File f) {
    String name = f.getName().toLowerCase(Locale.ROOT);
    if (name.matches("makefile|dockerfile|rakefile|gradlew|\\.(bashrc|zshrc|profile|gitignore|gitattributes|editorconfig|npmrc)")
        || name.startsWith(".env")) return true;
    return Disk.ext(f)
        .matches(
            "txt|text|md|mdx|markdown|json|jsonc|csv|tsv|xml|log|nfo|html|htm|xhtml|css|scss|sass|less"
                + "|js|jsx|mjs|cjs|kt|kts|py|pyw|java|cpp|cc|cxx|c|h|hpp|cs|yaml|yml|ini|toml|gradle"
                + "|sh|bash|zsh|fish|ps1|bat|cmd|sql|ts|tsx|srt|vtt|properties|lrc|conf|cfg|config|env|plist"
                + "|rs|go|rb|php|swift|dart|lua|pl|r|scala|vue|svelte|groovy|asm|tex|bib|svg");
  }

  int dp(int n) {
    return Math.round(n * getResources().getDisplayMetrics().density);
  }

  <T extends View> T add(LinearLayout parent, T view, int w, int h, float weight) {
    parent.addView(
        view, new LinearLayout.LayoutParams(w > 0 ? dp(w) : w, h > 0 ? dp(h) : h, weight));
    return view;
  }

  LinearLayout row() {
    LinearLayout r = add(root, new LinearLayout(this), MATCH, WRAP, 0);
    r.setGravity(Gravity.CENTER_VERTICAL);
    r.setPadding(dp(6), dp(4), dp(6), dp(4));
    return r;
  }

  TextView text(LinearLayout parent, String value, int size, int color) {
    TextView v = add(parent, new TextView(this), 0, WRAP, 1);
    v.setText(value);
    v.setTextColor(color);
    v.setTextSize(size);
    v.setPadding(dp(8), 0, dp(8), 0);
    return v;
  }

  ImageButton button(LinearLayout parent, int icon, String desc, Runnable run) {
    ImageButton v = add(parent, new ImageButton(this), 48, 48, 0);
    v.setImageResource(icon);
    v.setColorFilter(fg);
    v.setContentDescription(desc);
    v.setTooltipText(desc);
    v.setBackground(
        new RippleDrawable(android.content.res.ColorStateList.valueOf(chip), null, null));
    v.setOnClickListener(x -> run.run());
    return v;
  }

  void note(String msg) {
    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
  }

  void post(Runnable run) {
    runOnUiThread(
        () -> {
          if (!isDestroyed() && !isFinishing()) run.run();
        });
  }

  @Override
  protected void onCreate(Bundle state) {
    super.onCreate(state);
    Intent intent = getIntent();
    int[] palette = intent.getIntArrayExtra("palette");
    if (palette == null
        || palette.length < 6
        || (intent.getData() == null && intent.getStringExtra("path") == null)) {
      note("Document unavailable");
      finish();
      return;
    }
    bg = palette[0];
    fg = palette[1];
    sub = palette[2];
    panel = palette[3];
    accent = palette[4];
    chip = palette[5];
    uri = intent.getData();
    rootPath = intent.getStringExtra("rootPath");
    if (uri == null) {
      file = new File(intent.getStringExtra("path"));
      name = file.getName();
      fresh = intent.getBooleanExtra("new", false);
    } else {
      type = intent.getType();
      name = intent.getStringExtra("name");
      if (name == null) name = "Attachment";
      type = Documents.type(name, type);
    }
    root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    root.setBackgroundColor(bg);
    getWindow().setDecorFitsSystemWindows(false);
    root.setOnApplyWindowInsetsListener(
        (v, i) -> {
          Insets a =
              i.getInsets(
                  WindowInsets.Type.systemBars()
                      | WindowInsets.Type.displayCutout()
                      | WindowInsets.Type.ime());
          v.setPadding(a.left, a.top, a.right, a.bottom);
          return i;
        });
    setContentView(root);
    int light =
        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
    getWindow().setNavigationBarContrastEnforced(false);
    root.post(
        () ->
            getWindow()
                .getInsetsController()
                .setSystemBarsAppearance(Color.luminance(bg) > .5 ? light : 0, light));
    if (Build.VERSION.SDK_INT >= 33)
      getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0, this::back);
    header = row();
    button(header, ic_arrow_back, "Back", this::back);
    title = text(header, name, 18, fg);
    title.setSingleLine();
    title.setEllipsize(TextUtils.TruncateAt.MIDDLE);
    title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    if (file != null && intent.getBooleanExtra("preview", false)) {
      type = Reader.mime(file);
      preview = new AttachmentView(this);
      if (textFile(file) && file.length() <= LIMIT) {
        button(header, ic_edit, "Edit source", this::switchToEditor);
      }
      button(header, ic_open_in_new, "Open with", this::openWith);
      preview.details();
      return;
    }
    if (uri != null) {
      button(header, ic_download, "Save a copy", this::export);
      String ext = Disk.ext(new File(name));
      boolean visualFirst =
          OfficeLayout.supports(new File(name))
              || OfficeLayout.supportsMime(type)
              || ext.matches("svg|svgz|md|markdown")
              || "image/svg+xml".equals(type);
      if (!visualFirst || intent.getBooleanExtra("forceEdit", false)) {
        if (intent.getBooleanExtra("forceEdit", false)
            || type.startsWith("text/")
            || type.matches("application/(json|xml|javascript|x-yaml)")
            || textFile(new File(name))) {
          setupEditor();
          return;
        }
      }
      if (visualFirst && textFile(new File(name))) {
        button(header, ic_edit, "Edit copy", this::switchToEditor);
      }
      preview = new AttachmentView(this);
      preview.open();
      return;
    }
    setupEditor();
  }

  void switchToEditor() {
    if (preview != null) {
      preview.close();
      preview = null;
    }
    Intent next = new Intent(getIntent());
    next.putExtra("preview", false);
    next.putExtra("forceEdit", true);
    startActivity(next);
    finish();
  }

  void openWith() {
    try {
      Uri source = uri == null ? Reader.view(this, file) : uri;
      if (!Documents.launch(this, source, type, null))
        note("No compatible app found for this file");
    } catch (Exception e) {
      note("Could not open in another app");
    }
  }

  private boolean handleTab(KeyEvent event) {
    if (event.getKeyCode() != KeyEvent.KEYCODE_TAB || !event.hasNoModifiers()) return false;
    if (event.getAction() == KeyEvent.ACTION_UP) return true;
    return event.getAction() == KeyEvent.ACTION_DOWN && insertTab();
  }

  private boolean insertTab() {
    if (edit == null || !edit.isEnabled()) return false;
    int start = edit.getSelectionStart(), end = edit.getSelectionEnd();
    if (start < 0 || end < 0) return false;
    edit.requestFocus();
    edit.beginBatchEdit();
    try {
      Editable text = edit.getText();
      BaseInputConnection.removeComposingSpans(text);
      int left = Math.min(start, end);
      text.replace(left, Math.max(start, end), "\t");
      edit.setSelection(left + 1);
    } finally {
      edit.endBatchEdit();
    }
    return true;
  }

  void setupEditor() {
    if (file != null) button(header, ic_file_save, "Save", this::save).setColorFilter(accent);
    button(header, ic_search, "Find", this::toggleFind);
    if (file != null) button(header, ic_more_vert, "More", this::menu);
    find = row();
    find.setVisibility(View.GONE);
    query = add(find, new EditText(this), 0, 48, 1);
    query.setSingleLine();
    query.setHint("Find in file");
    query.setTextColor(fg);
    query.setHintTextColor(sub);
    query.setOnEditorActionListener(
        (v, a, e) -> {
          search(false);
          return true;
        });
    button(find, ic_arrow_drop_down, "Next match", () -> search(false));
    button(find, ic_arrow_upward, "Previous match", () -> search(true));
    button(find, ic_close, "Close find", this::toggleFind);
    edit = add(root, new EditText(this) {
      @Override public InputConnection onCreateInputConnection(EditorInfo info) {
        InputConnection base = super.onCreateInputConnection(info);
        if (base == null) return null;
        // Intercept before Android routes Tab to focus navigation. Literal commits
        // continue through the normal input connection (including composing text).
        return new InputConnectionWrapper(base, false) {
          @Override public boolean sendKeyEvent(KeyEvent event) {
            return handleTab(event) || super.sendKeyEvent(event);
          }

          @Override public boolean performEditorAction(int action) {
            if (action == EditorInfo.IME_ACTION_NEXT) return insertTab();
            return super.performEditorAction(action);
          }
        };
      }
    }, MATCH, 0, 1);
    edit.setSaveEnabled(false);
    edit.setGravity(Gravity.TOP | Gravity.START);
    edit.setBackgroundColor(panel);
    edit.setTextColor(fg);
    edit.setHintTextColor(sub);
    edit.setHighlightColor(chip);
    edit.setPadding(dp(18), dp(16), dp(18), dp(16));
    edit.setTextSize(16);
    edit.setTypeface(Typeface.MONOSPACE);
    edit.setLineSpacing(dp(3), 1);
    edit.setInputType(
        InputType.TYPE_CLASS_TEXT
            | InputType.TYPE_TEXT_FLAG_MULTI_LINE
            | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
    edit.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
    edit.setOnKeyListener((view, key, event) -> handleTab(event));
    edit.setVerticalScrollBarEnabled(true);
    edit.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
    edit.setEnabled(false);
    edit.setHint("Opening…");
    tools = row();
    status = text(tools, "", 13, sub);
    TextView tab = add(tools, new TextView(this), 48, 48, 0);
    tab.setText("Tab");
    tab.setContentDescription("Insert tab");
    tab.setGravity(Gravity.CENTER);
    tab.setTextColor(accent);
    tab.setBackgroundResource(android.R.drawable.list_selector_background);
    tab.setOnClickListener(v -> insertTab());
    button(tools, ic_undo, "Undo", () -> edit.onTextContextMenuItem(android.R.id.undo));
    button(tools, ic_redo, "Redo", () -> edit.onTextContextMenuItem(android.R.id.redo));
    if (uri != null) button(tools, ic_more_vert, "More", this::menu);
    io.execute(
        () -> {
          try {
            byte[] bytes;
            if (fresh) {
              Disk.check(!file.exists(), "Name already taken");
              bytes = new byte[0];
            } else if (file != null) bytes = readLocal(file);
            else
              try (InputStream in = getContentResolver().openInputStream(uri)) {
                bytes = read(in);
              }
            String raw =
                StandardCharsets.UTF_8
                    .newDecoder()
                    .decode(java.nio.ByteBuffer.wrap(bytes))
                    .toString();
            Disk.check(raw.indexOf(0) < 0, "Binary file. Choose a text document.");
            post(() -> loaded(bytes, raw));
          } catch (Exception e) {
            post(
                () -> {
                  edit.setHint(
                      e instanceof java.nio.charset.CharacterCodingException
                          ? "This file is not UTF-8 text."
                          : e.getMessage() == null ? "Unable to read file" : e.getMessage());
                  tools.setVisibility(View.GONE);
                });
          }
        });
  }

  static byte[] read(InputStream in) throws IOException {
    Disk.check(in != null, "File unavailable");
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    byte[] buf = new byte[32768];
    int n;
    while ((n = in.read(buf)) != -1) {
      Disk.check(out.size() + n <= LIMIT, "Text files up to 2 MB are supported");
      out.write(buf, 0, n);
    }
    return out.toByteArray();
  }

  static byte[] readLocal(File f) throws IOException {
    Disk.safe(f);
    Disk.check(f.isFile(), "File unavailable");
    try (InputStream in = new FileInputStream(f)) {
      return read(in);
    }
  }

  void loaded(byte[] bytes, String raw) {
    original = bytes;
    bom = raw.startsWith("\ufeff");
    saved = bom ? raw.substring(1) : raw;
    edit.setText(saved);
    edit.setEnabled(true);
    edit.setHint("Start writing…");
    edit.setSelection(0);
    edit.addTextChangedListener(
        new TextWatcher() {
          public void beforeTextChanged(CharSequence t, int a, int b, int c) {}

          public void onTextChanged(CharSequence t, int a, int b, int c) {}

          public void afterTextChanged(Editable t) {
            update();
          }
        });
    update();
    if (fresh) {
      edit.requestFocus();
      edit.post(() -> getWindow().getInsetsController().show(WindowInsets.Type.ime()));
    }
  }

  void update() {
    Editable value = edit.getText();
    dirty = !TextUtils.equals(saved, value);
    status.setText(
        (dirty ? "Edited · " : uri != null ? "Copy · " : "") + value.length() + " characters");
    title.setText((dirty ? "• " : "") + name);
  }

  void toggleFind() {
    boolean on = find.getVisibility() != View.VISIBLE;
    find.setVisibility(on ? View.VISIBLE : View.GONE);
    if (on) {
      query.requestFocus();
      query.selectAll();
      getWindow().getInsetsController().show(WindowInsets.Type.ime());
    } else edit.requestFocus();
  }

  void search(boolean previous) {
    String token = query.getText().toString(), body = edit.getText().toString();
    if (token.isEmpty()) return;
    int pos =
        previous
            ? body.lastIndexOf(token, edit.getSelectionStart() - 1)
            : body.indexOf(token, edit.getSelectionEnd());
    if (pos < 0) pos = previous ? body.lastIndexOf(token) : body.indexOf(token);
    if (pos < 0) {
      note("No matches");
      return;
    }
    edit.requestFocus();
    edit.setSelection(pos, pos + token.length());
    edit.bringPointIntoView(pos);
  }

  void fullscreen(boolean enabled) {
    fullscreen = enabled;
    if (enabled && find.getVisibility() == View.VISIBLE) toggleFind();
    header.setVisibility(enabled ? View.GONE : View.VISIBLE);
    tools.setVisibility(enabled ? View.GONE : View.VISIBLE);
    WindowInsetsController bars = getWindow().getInsetsController();
    if (enabled) {
      bars.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
      bars.hide(WindowInsets.Type.systemBars());
      note("Press Back to show editing controls");
    } else bars.show(WindowInsets.Type.systemBars());
  }

  void replaceDialog() {
    LinearLayout box = new LinearLayout(this);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(dp(20), dp(10), dp(20), 0);
    EditText from = new EditText(this);
    from.setHint("Find text");
    from.setSingleLine();
    EditText to = new EditText(this);
    to.setHint("Replace with");
    to.setSingleLine();
    box.addView(from);
    box.addView(to);
    new AlertDialog.Builder(this)
        .setTitle("Find & replace all")
        .setView(box)
        .setNegativeButton("Cancel", null)
        .setPositiveButton(
            "Replace all",
            (d, w) -> {
              String a = from.getText().toString();
              String b = to.getText().toString();
              if (a.isEmpty()) return;
              String cur = edit.getText().toString();
              int count = 0, idx = 0;
              while ((idx = cur.indexOf(a, idx)) >= 0) {
                count++;
                idx += a.length();
              }
              if (count == 0) {
                note("No matches found");
                return;
              }
              edit.setText(cur.replace(a, b));
              note("Replaced " + count + " occurrence(s)");
            })
        .show();
  }

  void formatJson() {
    String raw = edit.getText().toString().trim();
    try {
      String formatted;
      if (raw.startsWith("{")) formatted = new org.json.JSONObject(raw).toString(2);
      else if (raw.startsWith("[")) formatted = new org.json.JSONArray(raw).toString(2);
      else {
        note("Content is not a JSON object or array");
        return;
      }
      edit.setText(formatted);
      note("Formatted JSON");
    } catch (org.json.JSONException e) {
      note("Invalid JSON: " + e.getMessage());
    }
  }

  void previewCode() {
    String content = edit.getText().toString();
    String ext = name == null ? "" : Disk.ext(new File(name));
    boolean isHtml = ext.equals("html") || ext.equals("htm") || content.trim().toLowerCase(Locale.ROOT).startsWith("<!doctype html");
    boolean dark = (bg & 0x00FFFFFF) < 0x404040;
    String html = isHtml ? content : ExtraViewers.markdownToHtml(content, dark);
    android.webkit.WebView web = new android.webkit.WebView(this);
    web.getSettings().setJavaScriptEnabled(false);
    web.getSettings().setAllowFileAccess(false);
    web.setBackgroundColor(bg);
    web.loadDataWithBaseURL(null, html, "text/html", "utf-8", null);
    new AlertDialog.Builder(this)
        .setTitle(name == null ? "Preview" : name)
        .setView(web)
        .setPositiveButton("Close", null)
        .show();
  }

  void menu() {
    View anchor =
        uri == null
            ? header.getChildAt(header.getChildCount() - 1)
            : tools.getChildAt(tools.getChildCount() - 1);
    PopupMenu menu = new PopupMenu(this, anchor);
    menu.getMenu()
        .add(0, 1, 0, "Save a copy")
        .setOnMenuItemClickListener(
            i -> {
              export();
              return true;
            });
    menu.getMenu()
        .add(0, 2, 0, "Full screen")
        .setOnMenuItemClickListener(
            i -> {
              fullscreen(true);
              return true;
            });
    menu.getMenu()
        .add(0, 3, 0, "Word wrap")
        .setCheckable(true)
        .setChecked(!edit.isHorizontallyScrollable())
        .setOnMenuItemClickListener(
            i -> {
              edit.setHorizontallyScrolling(i.isChecked());
              return true;
            });
    menu.getMenu()
        .add(0, 10, 0, "Find & replace")
        .setOnMenuItemClickListener(
            i -> {
              replaceDialog();
              return true;
            });
    menu.getMenu()
        .add(0, 11, 0, "Format JSON")
        .setOnMenuItemClickListener(
            i -> {
              formatJson();
              return true;
            });
    menu.getMenu()
        .add(0, 12, 0, "Live preview (Markdown / HTML)")
        .setOnMenuItemClickListener(
            i -> {
              previewCode();
              return true;
            });
    menu.getMenu()
        .add(0, 4, 0, "Select all")
        .setOnMenuItemClickListener(
            i -> {
              edit.requestFocus();
              edit.selectAll();
              return true;
            });
    SideSheet.overflow(this, anchor, menu, "Editor options", panel, fg, chip);
  }

  static void writeLocal(File target, byte[] before, byte[] after, boolean create)
      throws IOException {
    Disk.safe(target);
    if (create) {
      Disk.write(new ByteArrayInputStream(after), target, LIMIT);
      return;
    }
    File tmp = Disk.child(target.getParentFile(), ".lilac-" + UUID.randomUUID());
    Disk.write(new ByteArrayInputStream(after), tmp, LIMIT);
    try {
      Disk.check(
          Arrays.equals(readLocal(target), before),
          "File changed elsewhere. Save a copy to keep your edits.");
      Files.move(
          tmp.toPath(),
          target.toPath(),
          StandardCopyOption.ATOMIC_MOVE,
          StandardCopyOption.REPLACE_EXISTING);
    } finally {
      tmp.delete();
    }
  }

  @Override
  public boolean onKeyShortcut(int key, KeyEvent event) {
    if (edit != null && event.isCtrlPressed()) {
      if (key == KeyEvent.KEYCODE_S) {
        save();
        return true;
      }
      if (key == KeyEvent.KEYCODE_F) {
        toggleFind();
        return true;
      }
    }
    return super.onKeyShortcut(key, event);
  }

  void save() {
    if (uri != null) export();
    else write(null);
  }

  void export() {
    if (saving || file != null && original == null) return;
    try {
      startActivityForResult(
          new Intent(Intent.ACTION_CREATE_DOCUMENT)
              .addCategory(Intent.CATEGORY_OPENABLE)
              .setType(edit != null ? "text/plain" : type)
              .putExtra(Intent.EXTRA_TITLE, name),
          7);
    } catch (ActivityNotFoundException e) {
      closeAfterSave = false;
      note("No document picker available");
    }
  }

  @Override
  protected void onActivityResult(int code, int result, Intent data) {
    super.onActivityResult(code, result, data);
    if (code == 7 && result == RESULT_OK && data != null && data.getData() != null)
      write(data.getData());
    else closeAfterSave = false;
  }

  void write(Uri destination) {
    if (saving || edit != null && original == null && destination == null) return;
    String value = original == null ? null : edit.getText().toString();
    saving = true;
    if (edit != null) edit.setEnabled(false);
    io.execute(
        () -> {
          try {
            byte[] bytes =
                value == null
                    ? null
                    : ((bom ? "\ufeff" : "") + value).getBytes(StandardCharsets.UTF_8);
            Disk.check(
                bytes == null || bytes.length <= LIMIT, "Text files up to 2 MB are supported");
            if (destination == null) {
              writeLocal(file, original, bytes, fresh);
              if (rootPath != null) {
                RootAccess.init(this);
                Disk.check(
                    RootAccess.copyIn(file, rootPath),
                    "Could not write back to " + rootPath);
              }
            } else {
              Disk.check(
                  "content".equals(destination.getScheme()) && !destination.equals(uri),
                  "Choose a different destination");
              try (OutputStream out = getContentResolver().openOutputStream(destination, "wt")) {
                if (bytes != null) out.write(bytes);
                else
                  try (InputStream in = getContentResolver().openInputStream(uri)) {
                    Disk.pump(in, out, Long.MAX_VALUE);
                  }
              }
            }
            post(
                () -> {
                  saving = false;
                  if (value != null) {
                    if (destination == null) {
                      original = bytes;
                      fresh = false;
                      getIntent().putExtra("new", false);
                    }
                    if (destination == null || uri != null) saved = value;
                    edit.setEnabled(true);
                    update();
                  }
                  note(destination == null ? "Saved" : "Copy saved");
                  if (closeAfterSave) finish();
                });
          } catch (Exception e) {
            post(
                () -> {
                  saving = closeAfterSave = false;
                  if (original != null) edit.setEnabled(true);
                  note(e.getMessage() == null ? "Save failed" : e.getMessage());
                });
          }
        });
  }

  @Override
  public void onBackPressed() {
    back();
  }

  void back() {
    if (fullscreen) {
      fullscreen(false);
      return;
    }
    if (saving) {
      note("Saving…");
      return;
    }
    if (find != null && find.getVisibility() == View.VISIBLE) {
      toggleFind();
      return;
    }
    if (!dirty) {
      finish();
      return;
    }
    new AlertDialog.Builder(this)
        .setTitle("Save changes?")
        .setMessage(name)
        .setPositiveButton(
            uri == null ? "Save" : "Save a copy",
            (d, w) -> {
              closeAfterSave = true;
              save();
            })
        .setNegativeButton("Discard", (d, w) -> finish())
        .setNeutralButton("Keep editing", null)
        .show();
  }

  @Override
  public void onPictureInPictureModeChanged(
      boolean pinned, android.content.res.Configuration config) {
    super.onPictureInPictureModeChanged(pinned, config);
    if (preview == null || preview.video == null) return;
    if (pinned) preview.controls.hide();
    header.setVisibility(pinned ? View.GONE : View.VISIBLE);
    preview.video.mode(pinned);
    root.requestApplyInsets();
  }

  @Override
  protected void onStop() {
    if (preview != null) preview.pause();
    super.onStop();
  }

  @Override
  protected void onDestroy() {
    if (preview != null) preview.close();
    if (preview != null || saving) io.shutdown();
    else io.shutdownNow();
    super.onDestroy();
  }
}
