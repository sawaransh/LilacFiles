package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.Dialog;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import in.sawaransh.lilacfiles.DuplicateScan.Copy;
import java.util.ArrayList;
import java.util.concurrent.Future;

/** Bounded preview. A comparison uses a snapshot so arrivals never change the current image. */
final class PhotoPreview {
  final Main m;
  final Duplicates review;
  final Dialog dialog;
  final Builtins.Zoom view;
  final TextView title, detail;
  final ProgressBar progress;
  final LinearLayout controls;
  final ArrayList<Copy> copies = new ArrayList<>();
  int index, generation;
  Future<?> job;

  static void open(Main m, String name, ImageDecoder.Source source) {
    PhotoPreview preview = new PhotoPreview(m, null);
    preview.title.setText(name);
    preview.load(source, 0);
  }

  PhotoPreview(Main m, Duplicates review) {
    this.m = m;
    this.review = review;
    dialog = new Dialog(m, android.R.style.Theme_Material_NoActionBar);
    LinearLayout body = m.col();
    body.setBackgroundColor(Color.BLACK);
    body.setOnApplyWindowInsetsListener(
        (v, i) -> {
          Insets a =
              i.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
          v.setPadding(a.left, a.top, a.right, a.bottom);
          return i;
        });
    LinearLayout h = m.add(body, m.row());
    m.button(h, ic_arrow_back, "Back", dialog::dismiss).setColorFilter(Color.WHITE);
    title = m.put(h, m.one("", 16, Color.WHITE, true), 0, WRAP, 1);
    view = m.viewers.new Zoom();
    m.button(h, ic_rotate_right, "Rotate", view::rotate).setColorFilter(Color.WHITE);
    progress =
        m.put(
            body, new ProgressBar(m, null, android.R.attr.progressBarStyleHorizontal), MATCH, 3, 0);
    progress.setIndeterminate(true);
    m.put(body, view, MATCH, 0, 1);
    detail = m.add(body, m.one("", 14, Color.WHITE, false));
    detail.setGravity(Gravity.CENTER);
    controls = m.add(body, m.row());
    if (review == null) detail.setVisibility(View.GONE);
    else {
      m.pad(controls, 16, 12);
      controls.setMinimumHeight(m.dp(72));
      view.next = () -> show(index + 1, 1);
      view.prev = () -> show(index - 1, -1);
    }
    dialog.setContentView(body);
    dialog.setOnDismissListener(
        d -> {
          generation++;
          if (job != null) job.cancel(true);
          PhotoSurface.showImage(view, null);
          if (review != null && review.preview == this) {
            review.preview = null;
            review.applyMatches();
          }
        });
    dialog.show();
  }

  void show(int at, int direction) {
    if (at < 0 || at >= copies.size()) return;
    index = at;
    Copy c = copies.get(at);
    title.setText(c.file.getName());
    detail.setText(
        (at + 1)
            + " / "
            + copies.size()
            + "  ·  "
            + m.size(c.size)
            + "  ·  "
            + review.relative(c.file.getParentFile()));
    controls.removeAllViews();
    load(ImageDecoder.createSource(c.file), direction);
  }

  void actions() {
    if (review == null) return;
    controls.removeAllViews();
    Copy c = copies.get(index);
    boolean marked = review.chosen.contains(c);
    ImageView prev = m.button(controls, ic_chevron_left, "Previous photo", view.prev);
    prev.setEnabled(index > 0);
    prev.setColorFilter(index > 0 ? Color.WHITE : Color.DKGRAY);
    if (review.review) {
      TextView state =
          m.put(
              controls,
              m.one(marked ? "Marked for Bin" : "Keep", 15, Color.WHITE, true),
              0,
              WRAP,
              1);
      state.setGravity(Gravity.CENTER);
    } else {
      m.put(
          controls,
          m.pill(
              marked ? ic_undo : ic_delete,
              marked ? "Unmark" : review.similar ? "Mark" : "Mark for Bin",
              m.chip,
              m.onChip,
              () -> {
                review.toggle(c);
                actions();
              }),
          0,
          WRAP,
          1);
    }
    if (review.similar && !review.review) {
      m.gap(controls, 6);
      m.put(
          controls,
          m.pill(
              0,
              "Keep this",
              m.accent,
              m.onAccent,
              () -> {
                review.keepPhoto(c);
                dialog.dismiss();
              }),
          0,
          WRAP,
          1);
    }
    ImageView next = m.button(controls, ic_chevron_right, "Next photo", view.next);
    next.setEnabled(index + 1 < copies.size());
    next.setColorFilter(next.isEnabled() ? Color.WHITE : Color.DKGRAY);
  }

  void load(ImageDecoder.Source source, int direction) {
    if (job != null) job.cancel(true);
    int id = ++generation;
    progress.setVisibility(View.VISIBLE);
    view.reset();
    view.setAlpha(.42f);
    job =
        m.images.submit(
            () -> {
              try {
                android.graphics.drawable.Drawable image =
                    ImageDecoder.decodeDrawable(
                        source,
                        (decoder, info, src) -> {
                          int max = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
                          decoder.setTargetSampleSize(Math.max(1, (max + 2399) / 2400));
                        });
                m.ui.post(
                    () -> {
                      if (id != generation || !dialog.isShowing()) return;
                      progress.setVisibility(View.INVISIBLE);
                      PhotoSurface.showImage(view, image);
                      view.animate().cancel();
                      view.setTranslationX(Motion.enabled() ? m.dp(40 * direction) : 0);
                      view.animate()
                          .alpha(1)
                          .translationX(0)
                          .setDuration(Motion.enabled() ? 175 : 0)
                          .setInterpolator(Motion.EASE)
                          .start();
                      actions();
                    });
              } catch (Exception | OutOfMemoryError e) {
                m.ui.post(
                    () -> {
                      if (id == generation && dialog.isShowing()) {
                        dialog.dismiss();
                        m.toast("Preview unavailable");
                      }
                    });
              }
            });
  }
}
