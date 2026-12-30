package in.sawaransh.lilacfiles;

import android.graphics.*;
import android.media.MediaPlayer;
import android.view.*;
import java.io.IOException;

/** Texture-backed video so preview colour and mirror transforms affect the actual frames. */
final class EditorPreview extends TextureView implements TextureView.SurfaceTextureListener {
  private final Main m;
  private final String path;
  private final MediaPlayer.OnPreparedListener prepared;
  private MediaPlayer player;
  private boolean ready, closed;
  private int position;

  EditorPreview(Main m, String path, MediaPlayer.OnPreparedListener prepared) {
    super(m);
    this.m = m;
    this.path = path;
    this.prepared = prepared;
    setSurfaceTextureListener(this);
  }

  @Override public void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height) {
    if (closed) return;
    Surface surface = new Surface(texture);
    try {
      MediaPlayer p = player = new MediaPlayer();
      p.setSurface(surface);
      p.setDataSource(path);
      p.setOnErrorListener((mp, what, extra) -> {
        if (player == mp) failed();
        return true;
      });
      p.setOnPreparedListener(mp -> {
        if (player != mp || closed) return;
        ready = true;
        requestLayout();
        prepared.onPrepared(mp);
        mp.seekTo(position);
      });
      p.prepareAsync();
    } catch (IOException | RuntimeException e) {
      failed();
    } finally {
      surface.release();
    }
  }

  private void failed() {
    release();
    m.toast("Video preview unavailable");
  }

  @Override protected void onMeasure(int w, int h) {
    if (!ready) {
      super.onMeasure(w, h);
      return;
    }
    int width = Math.max(1, player.getVideoWidth()), height = Math.max(1, player.getVideoHeight());
    float scale = Math.min(MeasureSpec.getSize(w) / (float) width, MeasureSpec.getSize(h) / (float) height);
    setMeasuredDimension(Math.round(width * scale), Math.round(height * scale));
  }

  public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
    if (ready) position = getCurrentPosition();
    release();
    return true;
  }
  public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int w, int h) {}
  public void onSurfaceTextureUpdated(SurfaceTexture texture) {}

  boolean ready() { return ready; }
  int getCurrentPosition() { return ready ? player.getCurrentPosition() : position; }
  boolean isPlaying() { return ready && player.isPlaying(); }
  void start() { if (ready) player.start(); }
  void pause() { if (ready) player.pause(); }
  void seekTo(int ms) {
    position = ms;
    if (ready) player.seekTo(ms);
  }
  void stopPlayback() {
    closed = true;
    release();
  }
  private void release() {
    ready = false;
    if (player != null) player.release();
    player = null;
  }
}
