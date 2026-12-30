package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.Dialog;
import android.graphics.ImageDecoder;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.concurrent.Future;

/** No external intents, media history, public URIs or shared thumbnail cache. */
final class SecurePreview extends Dialog {
  private final Main m;
  private final File file;
  private final FrameLayout stage;
  private VideoView video;
  private ImageView photo;
  private Future<?> decode;

  SecurePreview(Main m, File file) {
    super(m, android.R.style.Theme_Material_NoActionBar);
    this.m = m;
    this.file = file;
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    LinearLayout page = m.col();
    page.setBackgroundColor(m.bg);
    page.setOnApplyWindowInsetsListener((v, insets) -> {
      android.graphics.Insets bars = insets.getInsets(
          WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
      v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
      return insets;
    });
    LinearLayout header = m.add(page, m.row());
    m.pad(header, 8, 4);
    m.button(header, ic_arrow_back, "Back", this::dismiss);
    m.put(header, m.one(file.getName(), 16, m.fg, true), 0, WRAP, 1);
    m.button(header, ic_lock_fill, "Lock now", m.secure::lock);
    stage = m.put(page, new FrameLayout(m), MATCH, 0, 1);
    setContentView(page);
    getWindow().setDecorFitsSystemWindows(false);
    setOnDismissListener(d -> {
      if (m.dialog == this) m.dialog = null;
    });
  }

  void open() {
    if (!m.secure.unlocked || m.page != 6 || !m.secure.privateEntry(file)) return;
    m.dialog = this;
    show();
    if (Disk.fileKind(file) == 1) {
      video = new VideoView(m);
      video.setSecure(true);
      stage.addView(video, new FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER));
      video.setMediaController(new MediaController(m));
      video.setOnErrorListener((player, what, extra) -> {
        failed();
        return true;
      });
      video.setVideoPath(file.getAbsolutePath());
      video.start();
    } else {
      photo = new ImageView(m);
      photo.setScaleType(ImageView.ScaleType.FIT_CENTER);
      stage.addView(photo, new FrameLayout.LayoutParams(MATCH, MATCH));
      decode = m.images.submit(() -> {
        try {
          Drawable image = ImageDecoder.decodeDrawable(ImageDecoder.createSource(file),
              (decoder, info, src) -> {
                int edge = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
                decoder.setTargetSampleSize(Math.max(1, (edge + 2559) / 2560));
              });
          m.ui.post(() -> {
            if (!isShowing() || m.dialog != this || !m.secure.unlocked) return;
            photo.setImageDrawable(image);
            if (image instanceof Animatable) ((Animatable) image).start();
            Motion.fade(photo);
          });
        } catch (IOException | RuntimeException | OutOfMemoryError unavailable) {
          m.ui.post(this::failed);
        }
      });
    }
  }

  private void failed() {
    if (!isShowing() || m.dialog != this) return;
    dismiss();
    m.toast("Unable to preview this file");
  }

  @Override protected void onStop() {
    if (decode != null) decode.cancel(true);
    if (photo != null) {
      if (photo.getDrawable() instanceof Animatable) ((Animatable) photo.getDrawable()).stop();
      photo.setImageDrawable(null);
    }
    if (video != null) video.stopPlayback();
    super.onStop();
  }
}
