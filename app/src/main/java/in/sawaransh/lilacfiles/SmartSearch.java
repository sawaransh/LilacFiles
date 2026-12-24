package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.Dialog;
import android.text.InputType;
import android.widget.*;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.*;

/** UI sheet for Smart Search: document content search, custom date range, and magic-byte check. */
final class SmartSearch {
  final Main m;

  SmartSearch(Main m) {
    this.m = m;
  }

  void open(File scope) {
    File target = scope != null && scope.isDirectory() ? scope : m.root;
    LinearLayout box = m.sheet("Smart Search");
    m.hint(
        box,
        "Search inside text files, code, and Office documents (.docx/.xlsx/.pptx), or filter by"
            + " custom date range.\nFolder: "
            + m.title(target));

    EditText query = field(box, "Text to find inside documents (optional)");
    EditText from = field(box, "From date (YYYY-MM-DD, optional)");
    EditText to = field(box, "To date (YYYY-MM-DD, optional)");

    m.gap(box, 10);
    m.add(
        box,
        m.pill(
            ic_search,
            "Search",
            m.accent,
            m.onAccent,
            () -> {
              long fromMs = parseDate(from.getText().toString().trim(), false);
              long toMs = parseDate(to.getText().toString().trim(), true);
              if (fromMs == -1) {
                from.setError("Use YYYY-MM-DD");
                return;
              }
              if (toMs == -1) {
                to.setError("Use YYYY-MM-DD");
                return;
              }
              runSearch(target, query.getText().toString().trim(), fromMs, toMs);
            }));
    m.gap(box, 6);
    m.hint(
        box,
        "On-device OCR and semantic embeddings are planned as an optional download module so"
            + " Lilac stays lightweight.");
  }

  private void runSearch(File scope, String query, long fromMs, long toMs) {
    LinearLayout box = m.sheet("Results: " + (query.isEmpty() ? "Date filter" : query));
    Dialog owner = m.dialog;
    TextView status = m.add(box, m.label("Scanning files on device…", 14, m.sub, false));
    m.images.submit(
        () -> {
          List<ContentSearch.Hit> hits = ContentSearch.search(scope, query, fromMs, toMs, true);
          m.ui.post(
              () -> {
                if (m.dialog != owner) return;
                box.removeView(status);
                if (hits.isEmpty()) {
                  m.hint(box, "No matching files found.");
                  return;
                }
                m.hint(
                    box,
                    hits.size()
                        + (hits.size() >= ContentSearch.MAX_MATCHES ? "+" : "")
                        + " match(es)");
                for (ContentSearch.Hit h : hits) {
                  m.option(
                      box,
                      ic_article_fill,
                      h.file.getName(),
                      () -> m.open(h.file));
                  m.hint(box, h.snippet);
                }
              });
        });
  }

  static void detectType(Main m, File f) {
    LinearLayout box = m.sheet("Detect true file type");
    Dialog owner = m.dialog;
    TextView status = m.add(box, m.label("Inspecting file header…", 14, m.sub, false));
    m.images.submit(
        () -> {
          try {
            FileTypeDetector.Result r = FileTypeDetector.detect(f);
            m.ui.post(
                () -> {
                  if (m.dialog != owner) return;
                  box.removeView(status);
                  m.add(box, m.one(r.label, 17, m.fg, true));
                  m.hint(box, "MIME: " + r.mime + "\nExpected extension: ." + r.extension);
                  if (!r.extensionMatches) {
                    m.hint(
                        box,
                        "Warning: This file's extension (."
                            + Disk.ext(f)
                            + ") does not match its actual content header.");
                  } else {
                    m.hint(box, "Extension matches the detected file header.");
                  }
                });
          } catch (Exception e) {
            m.ui.post(
                () -> {
                  if (m.dialog == owner) status.setText(m.error(e));
                });
          }
        });
  }

  private EditText field(LinearLayout box, String hint) {
    EditText e = new EditText(m);
    e.setHint(hint);
    e.setTextColor(m.fg);
    e.setHintTextColor(m.sub);
    e.setSingleLine(true);
    e.setInputType(InputType.TYPE_CLASS_TEXT);
    m.add(box, e);
    return e;
  }

  private static long parseDate(String s, boolean endOfDay) {
    if (s.isEmpty()) return 0;
    try {
      SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
      fmt.setLenient(false);
      Date d = fmt.parse(s);
      if (d == null) return -1;
      return endOfDay ? d.getTime() + 86400000L - 1 : d.getTime();
    } catch (Exception e) {
      return -1;
    }
  }
}
