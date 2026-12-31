package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.content.ClipData;
import android.content.ComponentName;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Polished universal file inspector & fallback preview screen.
 * Identifies files by magic bytes / internal structure, warns on extension mismatches,
 * and provides safe built-in fallbacks (detected viewer, readable strings preview, hex viewer,
 * archive browser, checksums, and external app handoff).
 */
final class UniversalInspector {
  static void show(Main m, File f) {
    if (f == null || !m.valid(f) || !f.isFile()) {
      m.toast("File unavailable");
      return;
    }
    WorkspaceScreen ws = new WorkspaceScreen(m, f.getName(), null);
    ws.addHeaderAction(ic_share, "Share", () -> m.external(f, true));

    ScrollView sc = m.put(ws.content, new ScrollView(m), MATCH, 0, 1);
    LinearLayout body = m.col();
    body.setPadding(m.dp(16), m.dp(10), m.dp(16), m.dp(28));
    sc.addView(body);

    // 1. Summary card
    LinearLayout summary = m.add(body, m.col());
    summary.setBackground(m.shape(m.panel, 24));
    m.pad(summary, 18, 16);

    TextView formatTitle = m.add(summary, m.label("Analyzing signature…", 18, m.fg, true));
    m.gap(summary, 4);
    TextView formatMeta = m.add(summary, m.label("", 13, m.accent, true));
    m.gap(summary, 10);

    String curExt = Disk.ext(f);
    String basicInfo =
        "Size: "
            + m.size(f.length())
            + " ("
            + Locales.formatNumber(m, f.length())
            + " B)\nModified: "
            + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                .format(new Date(f.lastModified()))
            + "\nExtension: "
            + (curExt.isEmpty() ? "(none)" : "." + curExt);
    m.add(summary, m.label(basicInfo, 13, m.sub, false));

    m.gap(summary, 10);
    m.add(summary, m.one("Magic header (first 16 bytes)", 11, m.sub, true));
    m.gap(summary, 3);
    TextView magicTv = m.add(summary, m.label("…", 12, m.fg, false));
    magicTv.setTypeface(Typeface.MONOSPACE);
    magicTv.setTextIsSelectable(true);

    // Mismatch alert container
    LinearLayout mismatchCard = m.add(body, m.col());
    mismatchCard.setVisibility(View.GONE);

    // 2. Actions group
    m.gap(body, 16);
    m.add(body, m.one("Actions & inspection", 13, m.sub, true));
    m.gap(body, 8);
    LinearLayout actionsBox = m.add(body, m.col());

    // 3. Inline strings / text preview card
    m.gap(body, 16);
    LinearLayout stringsBox = m.add(body, m.col());
    stringsBox.setBackground(m.shape(m.panel, 22));
    m.pad(stringsBox, 16, 14);
    stringsBox.setVisibility(View.GONE);
    m.add(stringsBox, m.one("Readable text / strings preview", 13, m.accent, true));
    m.gap(stringsBox, 8);
    TextView stringsTv = m.add(stringsBox, m.label("", 12, m.fg, false));
    stringsTv.setTypeface(Typeface.MONOSPACE);
    stringsTv.setTextIsSelectable(true);

    m.images.submit(
        () -> {
          FileTypeDetector.Result det;
          try {
            det = FileTypeDetector.detect(f);
          } catch (IOException e) {
            det =
                new FileTypeDetector.Result(
                    "Unreadable file", "application/octet-stream", curExt, true);
          }
          final FileTypeDetector.Result res = det;
          final String headerHex = FileTypeDetector.hexHeader(f, 16);
          final boolean isZip =
              "application/zip".equals(res.mime)
                  || res.extension.matches("zip|apk|apks|docx|xlsx|pptx|odt|ods|odp|epub|cbz");
          final boolean canPreviewDetected = m.viewers.canOpenExtension(res.extension, f);

          m.ui.post(
              () -> {
                if (m.dialog != ws.dialog) return;
                formatTitle.setText(res.label);
                formatMeta.setText(
                    res.mime
                        + (res.extension.isEmpty() ? "" : "  ·  ." + res.extension));
                magicTv.setText(headerHex);

                if ((!res.extensionMatches || curExt.isEmpty()) && !res.extension.isEmpty()) {
                  mismatchCard.removeAllViews();
                  mismatchCard.setVisibility(View.VISIBLE);
                  LinearLayout.LayoutParams lp =
                      (LinearLayout.LayoutParams) mismatchCard.getLayoutParams();
                  lp.topMargin = m.dp(12);
                  mismatchCard.setLayoutParams(lp);
                  mismatchCard.setBackground(m.shape(m.chip, 20));
                  m.pad(mismatchCard, 16, 12);
                  m.add(
                      mismatchCard,
                      m.label(
                          curExt.isEmpty()
                              ? "Missing extension — file signature matches ." + res.extension
                              : "Extension mismatch — named ."
                                  + curExt
                                  + ", but internal header is ."
                                  + res.extension,
                          13,
                          m.fg,
                          true));
                  File parent = f.getParentFile();
                  if (parent != null && parent.canWrite()) {
                    m.gap(mismatchCard, 8);
                    String base =
                        curExt.isEmpty()
                            ? f.getName()
                            : f.getName().substring(0, f.getName().lastIndexOf('.'));
                    String newName = base + "." + res.extension;
                    m.add(
                        mismatchCard,
                        m.pill(
                            ic_edit,
                            "Rename to " + newName,
                            m.accent,
                            m.onAccent,
                            () -> {
                              try {
                                File target = Disk.unique(parent, newName);
                                Disk.check(f.renameTo(target), "Could not rename file");
                                ws.close();
                                m.toast("Renamed to " + target.getName());
                                if (parent.equals(m.dir)) m.openDir(parent);
                                m.open(target);
                              } catch (Exception ex) {
                                m.toast(m.error(ex));
                              }
                            }));
                  }
                }

                actionsBox.removeAllViews();
                java.util.List<ActionItem> items = new java.util.ArrayList<>();
                if (canPreviewDetected) {
                  items.add(
                      new ActionItem(
                          ic_visibility,
                          "Preview as " + res.label,
                          () -> {
                            ws.close();
                            m.viewers.openAs(f, res.extension, null);
                          }));
                }
                items.add(
                    new ActionItem(
                        ic_open_in_new,
                        "Open with external app…",
                        () -> launchExternalWithMime(m, f, res.mime)));
                if (f.length() <= DocumentActivity.LIMIT && FileTypeDetector.isLikelyText(f)) {
                  items.add(
                      new ActionItem(
                          ic_edit,
                          "Open in Lilac text editor",
                          () -> {
                            ws.close();
                            m.edit(f, false);
                          }));
                }
                items.add(
                    new ActionItem(
                        ic_article_fill,
                        "Extract readable strings",
                        () -> loadReadableStrings(m, ws, f, stringsBox, stringsTv)));
                items.add(
                    new ActionItem(
                        ic_code,
                        "Inspect raw bytes (Hex viewer)",
                        () -> {
                          ws.close();
                          m.viewers.hex(f, 0);
                        }));
                if (isZip) {
                  items.add(
                      new ActionItem(
                          ic_folder_zip,
                          "Browse ZIP container entries",
                          () -> {
                            ws.close();
                            m.viewers.archive(f, "");
                          }));
                }
                items.add(
                    new ActionItem(
                        ic_fingerprint,
                        "Compute MD5 & SHA-256 checksums",
                        () -> {
                          ws.close();
                          m.tools.hash(f);
                        }));

                for (int i = 0; i < items.size(); i++) {
                  ActionItem it = items.get(i);
                  LinearLayout row = m.add(actionsBox, m.row());
                  row.setMinimumHeight(m.dp(54));
                  m.pad(row, 16, 10);
                  float top = m.dp(i == 0 ? 22 : 6);
                  float bot = m.dp(i == items.size() - 1 ? 22 : 6);
                  GradientDrawable bg = m.shape(m.panel, 0);
                  bg.setCornerRadii(new float[] {top, top, top, top, bot, bot, bot, bot});
                  row.setBackground(
                      new RippleDrawable(ColorStateList.valueOf(m.chip), bg, null));
                  if (i > 0) {
                    LinearLayout.LayoutParams rlp =
                        (LinearLayout.LayoutParams) row.getLayoutParams();
                    rlp.topMargin = m.dp(3);
                    row.setLayoutParams(rlp);
                  }
                  ImageView iv = m.put(row, m.icon(it.icon, m.accent), 22, 22, 0);
                  m.gap(row, 14);
                  m.put(row, m.one(it.title, 15, m.fg, true), 0, WRAP, 1);
                  m.put(row, m.icon(ic_chevron_right, m.sub), 18, 18, 0);
                  row.setOnClickListener(v -> it.run.run());
                }
              });
        });
  }

  private static final class ActionItem {
    final int icon;
    final String title;
    final Runnable run;

    ActionItem(int icon, String title, Runnable run) {
      this.icon = icon;
      this.title = title;
      this.run = run;
    }
  }

  static void launchExternalWithMime(Main m, File f, String detectedMime) {
    try {
      Uri u = Reader.view(m, f);
      String mime =
          detectedMime == null || detectedMime.isEmpty() ? Reader.mime(f) : detectedMime;
      Intent i =
          new Intent(Intent.ACTION_VIEW)
              .setDataAndType(u, mime)
              .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
      i.setClipData(ClipData.newRawUri("File", u));
      if (!Documents.available(m, i) && !"*/*".equals(mime)) {
        i.setDataAndType(u, "*/*");
      }
      if (!Documents.available(m, i)) {
        m.toast("No installed external app handles this format");
        return;
      }
      m.startActivity(
          Intent.createChooser(i, "Open with")
              .putExtra(
                  Intent.EXTRA_EXCLUDE_COMPONENTS,
                  new ComponentName[] {new ComponentName(m, AttachmentPlayer.class)}));
    } catch (Exception e) {
      m.toast(m.error(e));
    }
  }

  private static void loadReadableStrings(
      Main m, WorkspaceScreen ws, File f, LinearLayout box, TextView tv) {
    box.setVisibility(View.VISIBLE);
    tv.setText("Scanning strings…");
    m.images.submit(
        () -> {
          StringBuilder out = new StringBuilder();
          try (InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[65536];
            int n = in.read(buf);
            if (n > 0 && FileTypeDetector.isLikelyText(f)) {
              out.append(new String(buf, 0, Math.min(n, 16384), StandardCharsets.UTF_8));
            } else if (n > 0) {
              StringBuilder run = new StringBuilder();
              for (int i = 0; i < n && out.length() < 12000; i++) {
                int b = buf[i] & 0xFF;
                if (b >= 32 && b < 127 || b == '\t') {
                  run.append((char) b);
                } else {
                  if (run.length() >= 4) out.append(run).append('\n');
                  run.setLength(0);
                }
              }
              if (run.length() >= 4 && out.length() < 12000) out.append(run);
            }
          } catch (IOException ignored) {
          }
          String res =
              out.length() == 0
                  ? "(No printable ASCII/UTF-8 strings in first 64 KB)"
                  : out.toString();
          m.ui.post(
              () -> {
                if (m.dialog == ws.dialog) tv.setText(res);
              });
        });
  }
}
