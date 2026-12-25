package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.content.*;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.*;

/** Path metadata lives in Lilac's private preferences. No sidecar files or EXIF edits. */
final class Organize {
  final Main m;
  int revision;
  static final int[] ICONS = {
    ic_folder_fill,
    ic_folder_special_fill,
    ic_photo_library,
    ic_music_note,
    ic_description_fill,
    ic_home,
    ic_favorite_fill,
    ic_archive_fill,
    ic_movie_fill,
    ic_code,
    ic_download,
    ic_cloud,
    ic_lock_fill,
    ic_android,
    ic_terminal,
    ic_book_2
  };
  static final String[] NAMES = {
    "Folder",
    "Starred",
    "Photos",
    "Music",
    "Documents",
    "Home",
    "Heart",
    "Archive",
    "Videos",
    "Code",
    "Downloads",
    "Cloud",
    "Private",
    "Apps",
    "Terminal",
    "Books"
  };
  static final String[] COLORS = {
    "Default", "Blue", "Rose", "Gold", "Mint", "Lilac", "Peach", "Slate"
  };

  Organize(Main m) {
    this.m = m;
  }

  void ensureMigrated() {
    if (m.prefs == null || m.prefs.getBoolean("styleV2", false)) return;
    SharedPreferences.Editor ed = m.prefs.edit();
    for (Map.Entry<String, ?> e : m.prefs.getAll().entrySet()) {
      if (e.getKey().startsWith("style:") && e.getValue() instanceof Integer) {
        int old = (Integer) e.getValue();
        int color = old / 8, icon = old % 8;
        if (color >= 0 && color < COLORS.length && icon >= 0 && icon < 8) {
          ed.putInt(e.getKey(), color * ICONS.length + icon);
        }
      }
    }
    ed.putBoolean("styleV2", true).apply();
  }

  static void relocate(SharedPreferences prefs, Map<File, File> changes) {
    if (changes.isEmpty()) return;
    SharedPreferences.Editor edit = prefs.edit();
    for (Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
      String key = entry.getKey();
      if (!key.startsWith("shortcutName:/")
          && !key.startsWith("shortcutIcon:/")
          && !key.startsWith("tags:")
          && !key.startsWith("tag:")
          && !key.startsWith("style:")) continue;
      int split = key.indexOf(':') + 1;
      String old = key.substring(split);
      for (File f = new File(old); f != null; f = f.getParentFile()) {
        if (!changes.containsKey(f)) continue;
        edit.remove(key);
        File dest = changes.get(f);
        if (dest != null) {
          String to = key.substring(0, split) + dest + old.substring(f.getPath().length());
          Object value = entry.getValue();
          if (value instanceof String) edit.putString(to, (String) value);
          else if (value instanceof Integer) edit.putInt(to, (Integer) value);
          else if (value instanceof Set<?>)
            edit.putStringSet(to, prefs.getStringSet(key, Collections.emptySet()));
        }
        break;
      }
    }
    edit.apply();
  }

  Set<String> tags(File file) {
    Set<String> result = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    result.addAll(m.prefs.getStringSet("tags:" + file, Collections.emptySet()));
    String old = m.prefs.getString("tag:" + file, "").trim();
    if (!old.isEmpty()) result.add(old);
    return result;
  }

  Map<String, Integer> catalog() {
    return catalog(false);
  }

  Map<String, Integer> catalog(boolean scoped) {
    Map<String, Integer> names = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    Set<String> paths = new HashSet<>();
    for (String k : m.prefs.getAll().keySet()) {
      if (!k.startsWith("tag:") && !k.startsWith("tags:")) continue;
      String path = k.substring(k.indexOf(':') + 1);
      if (scoped && m.page == 1 && !path.startsWith(m.dir + "/")) continue;
      File base = scoped && m.page == 1 ? m.dir : m.root;
      if (!path.startsWith(base + "/") || path.contains("/" + Disk.BIN + "/") || !paths.add(path))
        continue;
      if (!m.hidden && path.substring(base.getPath().length()).contains("/.")) continue;
      for (String name : tags(new File(path))) names.merge(name, 1, Integer::sum);
    }
    return names;
  }

  SearchIndex index(File base, boolean hidden, String name) {
    SearchIndex index = new SearchIndex();
    Set<File> seen = new HashSet<>();
    for (String k : m.prefs.getAll().keySet()) {
      if (Thread.currentThread().isInterrupted()) break;
      if (!k.startsWith("tag:") && !k.startsWith("tags:")) continue;
      File f = new File(k.substring(k.indexOf(':') + 1));
      if (!seen.add(f) || !f.getPath().startsWith(base + "/") || !tags(f).contains(name)) continue;
      String relative = f.getPath().substring(base.getPath().length() + 1);
      if (!hidden && ("/" + relative).contains("/.")) continue;
      if (!m.valid(f) || !f.exists()) continue;
      boolean dir = f.isDirectory();
      index.add(
          new SearchIndex.Item(
              relative, dir ? 0 : f.length(), f.lastModified(), dir ? -1 : Disk.fileKind(f)));
    }
    return index;
  }

  void library() {
    LinearLayout b = m.sheet("File tags");
    Map<String, Integer> counts = catalog(true);
    if (counts.isEmpty())
      m.hint(
          b,
          "Open a file or folder’s options and choose Tags. You can also tag several selected items"
              + " at once.");
    for (Map.Entry<String, Integer> e : counts.entrySet()) {
      String name = e.getKey();
      m.option(
          b,
          ic_tag_outline,
          name + "  ·  " + e.getValue(),
          () -> {
            m.tools.types = 0;
            m.tools.minBytes = 0;
            m.tools.days = m.tools.preset = 0;
            m.tools.recursive = true;
            if (m.page != 5) m.prev = m.page;
            m.query = "tag:" + name;
            m.go(5);
          });
    }
  }

  EditText input(LinearLayout parent, String hint, String value) {
    EditText field = m.put(parent, new EditText(m), 0, 48, 1);
    field.setSingleLine();
    field.setHint(hint);
    field.setText(value);
    field.setHintTextColor(m.sub);
    field.setTextColor(m.fg);
    field.setTextSize(15);
    field.setBackground(m.shape(m.raised, 18));
    m.pad(field, 14, 0);
    return field;
  }

  void apply(List<File> files, Map<String, Boolean> changes) {
    SharedPreferences.Editor editor = m.prefs.edit();
    for (File file : files) {
      Set<String> values = tags(file);
      for (Map.Entry<String, Boolean> e : changes.entrySet()) {
        if (e.getValue()) values.add(e.getKey());
        else values.remove(e.getKey());
      }
      editor.remove("tag:" + file);
      if (values.isEmpty()) editor.remove("tags:" + file);
      else editor.putStringSet("tags:" + file, values);
    }
    editor.apply();
  }

  void edit(List<File> files) {
    editor(m.sheet("Tags"), new ArrayList<>(files), m::close);
  }

  void media(File file) {
    android.app.Dialog dialog =
        new android.app.Dialog(m, android.R.style.Theme_Material_Dialog_NoActionBar);
    ScrollView sc = new ScrollView(m);
    LinearLayout b = m.col();
    m.pad(b, 20, 20);
    b.setBackground(m.shape(m.bg, 26));
    m.add(b, m.label("Tags", 20, m.fg, true));
    sc.addView(b);
    dialog.setContentView(sc);
    dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
    dialog.getWindow().setGravity(Gravity.BOTTOM);
    editor(b, Collections.singletonList(file), dialog::dismiss);
    dialog.show();
    dialog.getWindow().setLayout(MATCH, WRAP);
  }

  void editor(LinearLayout b, List<File> files, Runnable close) {
    m.hint(
        b,
        files.size() == 1
            ? files.get(0).getName()
            : files.size() + " items · Mixed tags stay unchanged until you tap them.");
    LinearLayout add = m.add(b, m.row());
    EditText input = input(add, "New tag", "");
    m.gap(add, 6);
    input.setFilters(
        new android.text.InputFilter[] {new android.text.InputFilter.LengthFilter(40)});
    Map<String, Boolean> changes = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    Map<String, Integer> counts = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    for (File file : files) for (String tag : tags(file)) counts.merge(tag, 1, Integer::sum);
    Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    names.addAll(counts.keySet());
    names.addAll(catalog().keySet());
    if (names.isEmpty()) Collections.addAll(names, "Work", "Personal", "To review");
    m.gap(b, 10);
    LinearLayout list = m.col();
    Runnable display =
        new Runnable() {
          public void run() {
            list.removeAllViews();
            for (String name : names) {
              int n = counts.getOrDefault(name, 0);
              boolean mixed = !changes.containsKey(name) && n > 0 && n < files.size();
              boolean active = changes.getOrDefault(name, n == files.size());
              m.optionRow(
                  list,
                  active ? ic_check_circle_fill : mixed ? ic_new_label : ic_radio_button_unchecked,
                  name + (mixed ? "  ·  " + n + " of " + files.size() : ""),
                  () -> {
                    changes.put(name, !active);
                    run();
                  });
            }
          }
        };
    display.run();
    Runnable create =
        () -> {
          String name = input.getText().toString().trim();
          if (name.isEmpty()) {
            input.setError("Enter a tag");
            return;
          }
          names.add(name);
          changes.put(name, true);
          input.setText("");
          display.run();
        };
    m.tonalButton(add, ic_add, "Add tag", create, true);
    input.setOnEditorActionListener(
        (v, a, e) -> {
          create.run();
          return true;
        });
    m.add(
        b,
        m.pill(
            ic_check,
            "Save tags",
            m.accent,
            m.onAccent,
            () -> {
              if (!input.getText().toString().trim().isEmpty()) create.run();
              if (m.busy) {
                m.toast("Another operation is running");
                return;
              }
              close.run();
              if (changes.isEmpty()) return;
              if (files.size() > 100) {
                m.job(
                    () -> {
                      apply(files, changes);
                      return "Tags saved";
                    },
                    () -> {
                      m.updateFooter(false);
                      changed();
                    });
                return;
              }
              apply(files, changes);
              if (m.selecting) m.clearSelection();
              changed();
              if (m.dialog instanceof MediaStage) ((MediaStage) m.dialog).notifyUser("Tags saved");
              else m.toast("Tags saved");
            }));
    m.add(b, list);
  }

  void changed() {
    revision++;
    for (ViewGroup list : new ViewGroup[] {m.listView, m.navx.second, m.homeRecent}) {
      if (list == null) continue;
      for (int i = 0; i < list.getChildCount(); i++) {
        View row = list.getChildAt(i);
        if (row instanceof FileCell) ((FileCell) row).updateMetadata();
      }
    }
    if (m.page == 5 && m.query.trim().toLowerCase(Locale.ROOT).startsWith("tag:")) m.load();
  }

  void styleImage(ImageView icon, int style, boolean tile) {
    ensureMigrated();
    int index = style % ICONS.length, color = style / ICONS.length;
    if (index < 0 || color >= COLORS.length || color < 0) return;
    icon.setImageResource(ICONS[index]);
    icon.setColorFilter(color == 0 ? m.accent : m.tints[color - 1]);
    if (index != 0) {
      icon.setBackground(m.shape(color == 0 ? m.chip : m.pastels[color - 1], tile ? 22 : 14));
      m.pad(icon, tile ? 15 : 10, tile ? 15 : 10);
    } else {
      icon.setBackground(null);
      m.pad(icon, 2, 2);
    }
  }

  void folder(File folder) {
    ensureMigrated();
    LinearLayout b = m.sheet("Customize folder");
    int saved = m.prefs.getInt("style:" + folder, 0);
    int[] choice = {saved / ICONS.length, saved % ICONS.length};
    LinearLayout card = m.add(b, m.row());
    card.setBackground(m.shape(m.raised, 23));
    m.pad(card, 16, 12);
    ImageView image = m.put(card, new ImageView(m), 64, 64, 0);
    m.gap(card, 14);
    m.put(card, m.one(folder.getName(), 18, m.fg, true), 0, WRAP, 1);
    LinearLayout options = m.add(b, m.col());
    Runnable preview =
        new Runnable() {
          public void run() {
            styleImage(image, choice[0] * ICONS.length + choice[1], true);
            Motion.fade(image);
            options.removeAllViews();
            for (int j = 0; j < 2; j++) {
              int section = j;
              int rows = section == 0 ? COLORS.length / 4 : ICONS.length / 4;
              m.hint(options, section == 0 ? "Color" : "Icon");
              for (int row = 0; row < rows; row++) {
                LinearLayout line = m.add(options, m.row());
                for (int col = 0; col < 4; col++) {
                  int n = row * 4 + col;
                  if (col > 0) m.gap(line, 6);
                  boolean active = choice[section] == n;
                  int bg =
                      section == 0
                          ? (n == 0 ? m.chip : m.pastels[n - 1])
                          : active ? m.chip : m.raised;
                  int ink =
                      section == 0
                          ? (n == 0 ? m.onChip : m.tints[n - 1])
                          : active ? m.onChip : m.fg;
                  ImageView v =
                      m.put(
                          line,
                          m.icon(
                              section == 0 ? (active ? ic_check : ic_folder_fill) : ICONS[n], ink),
                          0,
                          48,
                          1);
                  v.setContentDescription(section == 0 ? COLORS[n] : NAMES[n]);
                  v.setSelected(active);
                  m.touch(
                      v,
                      bg,
                      18,
                      () -> {
                        choice[section] = n;
                        run();
                      });
                  m.pad(v, 12, 12);
                }
                m.gap(options, 6);
              }
            }
          }
        };
    preview.run();
    m.gap(b, 10);
    LinearLayout bar = m.add(b, m.row());
    m.put(
        bar,
        m.pill(
            0,
            "Reset",
            m.raised,
            m.fg,
            () -> {
              choice[0] = choice[1] = 0;
              preview.run();
            }),
        0,
        WRAP,
        1);
    m.gap(bar, 8);
    m.put(
        bar,
        m.pill(
            ic_check,
            "Apply",
            m.accent,
            m.onAccent,
            () -> {
              if (m.busy) {
                m.toast("Another operation is running");
                return;
              }
              int style = choice[0] * ICONS.length + choice[1];
              SharedPreferences.Editor e = m.prefs.edit();
              if (style == 0) e.remove("style:" + folder);
              else e.putInt("style:" + folder, style);
              e.apply();
              m.close();
              if (m.selecting) m.clearSelection();
              changed();
            }),
        0,
        WRAP,
        1);
  }
}
