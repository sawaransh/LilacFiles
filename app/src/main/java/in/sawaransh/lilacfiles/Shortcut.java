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
    "Default", "Terminal", "USB", "Storage", "Folder", "Cloud", "Photos", "Music"
  };
  private static final int[] ICONS = {
    0, ic_terminal, ic_usb, ic_storage, ic_folder_open, ic_cloud, ic_photo, ic_music_note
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
    TextView caption = m.add(box, m.label("", 14, m.sub, true));
    m.pad(caption, 10, 6);
    int[] selected = {choice()};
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
          if (selected[0] != 0) edit.putString("shortcutIcon:" + key, SYMBOLS[selected[0]]);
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
