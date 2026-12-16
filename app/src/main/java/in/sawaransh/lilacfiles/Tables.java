package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.Dialog;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.widget.*;
import java.io.File;
import java.util.*;

final class Tables {
  private final Main m;

  Tables(Main activity) {
    m = activity;
  }

  void browse(File file, String table, int offset) {
    LinearLayout b = m.sheet(table == null ? file.getName() : table);
    Dialog owner = m.dialog;
    if (table != null) m.option(b, ic_arrow_back, "All tables", () -> browse(file, null, 0));
    else m.option(b, ic_open_in_new, "Open with another app", () -> m.external(file, false));
    TextView status = m.add(b, m.label("Reading…", 14, m.sub, false));
    m.pad(status, 10, 10);
    m.images.submit(
        () -> {
          try {
            Disk.safe(file);
            ArrayList<String> items = new ArrayList<>();
            try (SQLiteDatabase db =
                SQLiteDatabase.openDatabase(
                    file.getPath(),
                    null,
                    SQLiteDatabase.OPEN_READONLY | SQLiteDatabase.NO_LOCALIZED_COLLATORS,
                    (unused) -> {})) {
              if (table == null) {
                try (Cursor c =
                    db.rawQuery(
                        "SELECT name FROM sqlite_master WHERE type='table' ORDER BY name LIMIT 151",
                        null)) {
                  while (c.moveToNext()) items.add(c.getString(0));
                }
              } else {
                String name = "\"" + table.replace("\"", "\"\"") + "\"";
                try (Cursor c =
                    db.rawQuery("SELECT * FROM " + name + " LIMIT 21 OFFSET " + offset, null)) {
                  while (c.moveToNext()) {
                    StringBuilder row = new StringBuilder();
                    for (int i = 0; i < Math.min(40, c.getColumnCount()); i++) {
                      String value =
                          c.isNull(i)
                              ? "NULL"
                              : c.getType(i) == Cursor.FIELD_TYPE_BLOB
                                  ? "[binary]"
                                  : c.getString(i);
                      row.append(c.getColumnName(i))
                          .append("   ")
                          .append(value.length() > 240 ? value.substring(0, 240) + "…" : value)
                          .append("\n");
                    }
                    if (c.getColumnCount() > 40) row.append("…");
                    items.add(row.toString());
                  }
                }
              }
            }
            m.ui.post(
                () -> {
                  if (owner != m.dialog) return;
                  if (table == null) {
                    status.setText(
                        "Read only  ·  "
                            + (items.size() > 150 ? "First 150 tables" : items.size() + " tables"));
                    for (String name : items.subList(0, Math.min(items.size(), 150)))
                      m.option(b, ic_table_chart, name, () -> browse(file, name, 0));
                  } else {
                    status.setText("Read only  ·  Page " + (1 + offset / 20));
                    if (offset > 0)
                      m.option(
                          b,
                          ic_chevron_left,
                          "Previous page",
                          () -> browse(file, table, offset - 20));
                    if (items.isEmpty()) m.hint(b, "No rows");
                    int n = offset;
                    for (String row : items.subList(0, Math.min(20, items.size()))) {
                      m.hint(b, "Row " + (++n));
                      TextView v = m.add(b, m.label(row, 14, m.fg, false));
                      v.setTextIsSelectable(true);
                      v.setBackground(m.shape(m.raised, 15));
                      m.pad(v, 14, 12);
                    }
                    if (items.size() > 20)
                      m.option(
                          b, ic_chevron_right, "Next page", () -> browse(file, table, offset + 20));
                  }
                });
          } catch (Exception e) {
            m.ui.post(
                () -> {
                  if (m.dialog == owner)
                    status.setText(
                        "Unable to read this database. It may be encrypted, damaged or"
                            + " unsupported.");
                });
          }
        });
  }
}
