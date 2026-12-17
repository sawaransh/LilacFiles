package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.Dialog;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.util.concurrent.Future;

/** Read-only, bounded preview shared by connected folders and the similarity review. */
final class PhotoPreview {
  static void open(Main m, String name, ImageDecoder.Source source) {
    Dialog dialog = new Dialog(m, android.R.style.Theme_Material_NoActionBar);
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
    m.put(h, m.one(name, 16, Color.WHITE, true), 0, WRAP, 1);
    Builtins.Zoom view = m.viewers.new Zoom();
    m.button(h, ic_rotate_right, "Rotate", view::rotate).setColorFilter(Color.WHITE);
    ProgressBar progress =
        m.put(
            body, new ProgressBar(m, null, android.R.attr.progressBarStyleHorizontal), MATCH, 3, 0);
    progress.setIndeterminate(true);
    m.put(body, view, MATCH, 0, 1);
    dialog.setContentView(body);
    dialog.show();
    Future<?> job =
        m.images.submit(
            () -> {
              try {
                Bitmap bitmap =
                    ImageDecoder.decodeBitmap(
                        source,
                        (decoder, info, src) -> {
                          int max = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
                          decoder.setTargetSampleSize(Math.max(1, (max + 2399) / 2400));
                        });
                m.ui.post(
                    () -> {
                      if (!dialog.isShowing()) return;
                      progress.setVisibility(View.GONE);
                      view.setImageBitmap(bitmap);
                      Motion.fade(view);
                    });
              } catch (Exception | OutOfMemoryError e) {
                m.ui.post(
                    () -> {
                      if (dialog.isShowing()) {
                        dialog.dismiss();
                        m.toast("Preview unavailable");
                      }
                    });
              }
            });
    dialog.setOnDismissListener(
        d -> {
          job.cancel(true);
          view.setImageDrawable(null);
        });
  }
}
