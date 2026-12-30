package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.content.SharedPreferences;
import android.net.Uri;
import android.text.InputFilter;
import android.view.*;
import android.widget.*;
import java.io.File;

/** Display preferences are separate from drive identities, provider metadata and file paths. */
final class Shortcut {
  private static final String[] SYMBOLS = {
    "Default", "Terminal", "USB", "Storage", "Folder", "Cloud", "Photos", "Music",
    "Videos", "Code", "Documents", "Downloads", "Archive", "Books", "Apps", "Starred"
  };
  private static final int[] ICONS = {
    0, ic_terminal, ic_usb, ic_storage, ic_folder_open, ic_cloud, ic_photo, ic_music_note,
    ic_movie_fill, ic_code, ic_description_fill, ic_download, ic_archive_fill, ic_book_2, ic_android, ic_star_fill
  };
  final Main m;
  final String key, original;
  final int defaultIcon;

  private Shortcut(Main m, String key, String original, int defaultIcon) {
    this.m = m;
    this.key = key;
    this.original = original;
    this.defaultIcon = defaultIcon;
  }

  static Shortcut quick(Main m, int id) {
    return new Shortcut(m, "quick:" + QuickAccess.paths[id], QuickAccess.labels[id], QuickAccess.icons[id]);
  }

  private Runnable iconGrid(LinearLayout box, int[] selected) {
    TextView caption = m.add(box, m.label("", 14, m.sub, true));
    m.pad(caption, 10, 6);
    ImageView[] buttons = new ImageView[SYMBOLS.length];
    Runnable update =
        () -> {
          caption.setText("Icon · " + SYMBOLS[selected[0]]);
          for (int i = 0; i < buttons.length; i++) {
            boolean active = i == selected[0];
            buttons[i].setSelected(active);
            buttons[i].setColorFilter(active ? m.onChip : m.sub);
            buttons[i].setBackground(m.shape(active ? m.chip : m.raised, 18));
          }
        };
    for (int i = 0; i < buttons.length; i += 4) {
      LinearLayout line = m.add(box, m.row());
      for (int j = i; j < i + 4; j++) {
        int index = j;
        if (j > i) m.gap(line, 6);
        ImageView button = buttons[j] = m.put(line, m.icon(icon(j), m.fg), 0, 52, 1);
        m.pad(button, 13, 13);
        button.setContentDescription(SYMBOLS[j] + " icon");
        button.setTooltipText(SYMBOLS[j]);
        button.setOnClickListener(
            v -> {
              selected[0] = index;
              update.run();
            });
        Motion.press(button, .94f);
      }
      m.gap(box, 6);
    }
    update.run();
    return update;
  }

  void editIcon(Runnable changed) {
    PickerPanel picker = new PickerPanel(m, original + " icon");
    int[] selected = {choice()};
    iconGrid(picker.box, selected);
    m.gap(picker.box, 8);
    LinearLayout actions = m.add(picker.box, m.row());
    m.put(actions, m.pill(0, "Cancel", m.raised, m.fg, picker::dismiss), 0, WRAP, 1);
    m.gap(actions, 8);
    m.put(actions, m.pill(ic_check, "Save", m.accent, m.onAccent, () -> {
      SharedPreferences.Editor edit = m.prefs.edit();
      saveIcon(edit, selected[0]);
      edit.apply();
      picker.dismiss();
      changed.run();
    }), 0, WRAP, 1);
    picker.show();
  }

  void editInline(Runnable changed) {
    PickerPanel picker = new PickerPanel(m, "Customize bookmark");
    m.hint(picker.box, "Original folder: “" + original + "”");
    EditText input = m.add(picker.box, new EditText(m));
    input.setSingleLine();
    input.setHint("Bookmark name");
    input.setContentDescription("Shortcut name");
    input.setFilters(
        new InputFilter[] {new InputFilter.LengthFilter(Math.max(80, original.length()))});
    input.setText(name());
    input.setSelectAllOnFocus(true);
    input.setTextColor(m.fg);
    input.setHintTextColor(m.sub);
    input.setBackground(m.shape(m.raised, 18));
    m.pad(input, 14, 12);
    m.gap(picker.box, 10);
    int[] selected = {choice()};
    Runnable update = iconGrid(picker.box, selected);
    m.gap(picker.box, 10);
    LinearLayout actions = m.add(picker.box, m.row());
    m.put(
        actions,
        m.pill(
            0,
            "Reset",
            m.raised,
            m.fg,
            () -> {
              input.setText(original);
              selected[0] = 0;
              update.run();
            }),
        WRAP,
        WRAP,
        0);
    m.gap(actions, 8);
    m.put(actions, m.pill(0, "Cancel", m.raised, m.fg, picker::dismiss), WRAP, WRAP, 0);
    m.gap(actions, 8);
    Runnable save =
        () -> {
          String value = input.getText().toString().trim();
          if (value.isEmpty()) {
            input.setError("Enter a name");
            return;
          }
          SharedPreferences.Editor edit = m.prefs.edit();
          clear(edit);
          if (!value.equals(original)) edit.putString("shortcutName:" + key, value);
          saveIcon(edit, selected[0]);
          edit.apply();
          m.providers.revision++;
          m.homeOptions = 0;
          picker.dismiss();
          if (changed != null) changed.run();
        };
    m.put(actions, m.pill(ic_check, "Save", m.accent, m.onAccent, save), 0, WRAP, 1);
    picker.show();
  }

  private void saveIcon(SharedPreferences.Editor edit, int index) {
    if (index == 0) edit.remove("shortcutIcon:" + key);
    else edit.putString("shortcutIcon:" + key, SYMBOLS[index]);
  }

  static Shortcut drive(Main m, Volumes.Drive d) {
    return new Shortcut(m, "drive:" + d.id, d.name, ic_hard_drive);
  }

  static Shortcut connected(Main m, Uri tree) {
    int icon = "com.termux.documents".equals(tree.getAuthority()) ? ic_terminal : ic_folder_shared;
    return new Shortcut(m, "tree:" + tree, m.providers.title(tree), icon);
  }

  static Shortcut bookmark(Main m, File f) {
    return new Shortcut(m, f.getPath(), m.title(f), ic_folder_special_fill);
  }

  String name() {
    return m.prefs.getString("shortcutName:" + key, original);
  }

  int choice() {
    return choice(m.prefs, key);
  }

  private static int choice(SharedPreferences prefs, String key) {
    String symbol = prefs.getString("shortcutIcon:" + key, "");
    for (int i = 1; i < SYMBOLS.length; i++) if (SYMBOLS[i].equals(symbol)) return i;
    return 0;
  }

  static int connectedIcon(SharedPreferences prefs, Uri tree) {
    int index = choice(prefs, "tree:" + tree);
    return index != 0 ? ICONS[index] : "com.termux.documents".equals(tree.getAuthority())
        ? ic_terminal : ic_folder_shared;
  }

  int icon() {
    return icon(choice());
  }

  int icon(int index) {
    return index == 0 ? defaultIcon : ICONS[index];
  }

  void clear(SharedPreferences.Editor edit) {
    edit.remove("shortcutName:" + key).remove("shortcutIcon:" + key);
  }

  void bind(View row, boolean manage) {
    row.setOnLongClickListener(
        v -> {
          edit(manage);
          return true;
        });
    if (manage)
      m.button((LinearLayout) row, ic_edit, "Edit shortcut for " + name(), () -> edit(true));
  }

  void edit(boolean manage) {
    edit(manage, null);
  }

  void edit(boolean manage, CloudFolder folder) {
    LinearLayout box = m.sheet("Edit shortcut", false, folder);
    m.hint(box, "Only the shortcut changes. The original name stays “" + original + "”.");
    EditText input = m.add(box, new EditText(m));
    input.setSingleLine();
    input.setHint("Shortcut name");
    input.setContentDescription("Shortcut name");
    input.setFilters(
        new InputFilter[] {new InputFilter.LengthFilter(Math.max(80, original.length()))});
    input.setText(name());
    input.setSelectAllOnFocus(true);
    input.setTextColor(m.fg);
    input.setHintTextColor(m.sub);
    input.setBackground(m.shape(m.raised, 18));
    m.pad(input, 16, 14);
    m.gap(box, 14);
    int[] selected = {choice()};
    Runnable update = iconGrid(box, selected);
    m.gap(box, 10);
    LinearLayout actions = m.add(box, m.row());
    m.put(
        actions,
        m.pill(
            0,
            "Reset",
            m.raised,
            m.fg,
            () -> {
              input.setText(original);
              selected[0] = 0;
              update.run();
            }),
        WRAP,
        WRAP,
        0);
    m.gap(actions, 8);
    Runnable save =
        () -> {
          String value = input.getText().toString().trim();
          if (value.isEmpty()) {
            input.setError("Enter a name");
            return;
          }
          SharedPreferences.Editor edit = m.prefs.edit();
          clear(edit);
          if (!value.equals(original)) edit.putString("shortcutName:" + key, value);
          saveIcon(edit, selected[0]);
          edit.apply();
          m.providers.revision++;
          if (folder != null) {
            folder.panel.updateShortcut(this);
            m.side.updateShortcut(this);
            m.refreshConnectedRows();
            if (folder.editor != null) folder.editor.cancel();
            return;
          }
          m.hideKeyboard();
          m.close();
          if (m.page == 0) m.render();
          else m.side.bind();
          if (manage) m.providers.locations();
        };
    m.put(actions, m.pill(ic_check, "Save", m.accent, m.onAccent, save), 0, WRAP, 1);
    input.setImeOptions(
        android.view.inputmethod.EditorInfo.IME_ACTION_DONE
            | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
    input.setOnEditorActionListener(
        (v, a, e) -> {
          save.run();
          return true;
        });
  }
}
