package in.sawaransh.lilacfiles;

import android.graphics.*;
import android.graphics.drawable.*;
import android.os.SystemClock;
import android.view.View;
import android.widget.SeekBar;

/** A locally drawn sleeve for tracks without a cover. */
final class PlaybackArt extends Drawable {
  final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  final Drawable flower;
  final Shader sleeve, vinyl;
  final Main m;

  PlaybackArt(Main m) {
    this.m = m;
    flower = m.getDrawable(R.drawable.mark).mutate();
    flower.setTint(m.onAccent);
    flower.setBounds(-162, -162, 162, 162);
    sleeve =
        new LinearGradient(
            0,
            0,
            860,
            1000,
            new int[] {m.blend(m.accent, m.bg, .08f), m.chip, m.blend(m.accent, m.bg, .45f)},
            null,
            Shader.TileMode.CLAMP);
    vinyl =
        new SweepGradient(
            0,
            0,
            new int[] {
              0xff141319, 0xff35333d, 0xff16151a, 0xff16151a, 0xff39363e, 0xff111014, 0xff141319
            },
            null);
  }

  public void draw(Canvas c) {
    Rect b = getBounds();
    c.save();
    c.translate(b.left, b.top);
    c.scale(b.width() / 1000f, b.height() / 1000f);
    paint.setStyle(Paint.Style.FILL);
    paint.setShader(sleeve);
    c.drawRect(0, 0, 1000, 1000, paint);
    c.translate(500, 500);
    paint.setShader(null);
    paint.setColor(0x31000000);
    c.drawCircle(0, 19, 435, paint);
    paint.setShader(vinyl);
    c.drawCircle(0, 0, 432, paint);
    paint.setShader(null);
    paint.setStyle(Paint.Style.STROKE);
    paint.setStrokeWidth(2);
    for (int r = 190; r < 428; r += 9) {
      paint.setColor(r % 5 == 0 ? 0x43ffffff : 0x15ffffff);
      c.drawCircle(0, 0, r, paint);
    }
    paint.setStyle(Paint.Style.FILL);
    paint.setColor(m.accent);
    c.drawCircle(0, 0, 169, paint);
    flower.draw(c);
    c.restore();
  }

  public void setAlpha(int alpha) {
    paint.setAlpha(alpha);
  }

  public void setColorFilter(ColorFilter filter) {
    paint.setColorFilter(filter);
  }

  public int getOpacity() {
    return PixelFormat.OPAQUE;
  }

  static final class Wave extends SeekBar {
    final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Path path = new Path();
    final float dp;
    final MusicService service;
    int color, rest;

    Wave(Main m, MusicService service) {
      super(m);
      this.service = service;
      dp = m.getResources().getDisplayMetrics().density;
      setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
      setBackground(null);
      p.setStrokeCap(Paint.Cap.ROUND);
      p.setStrokeJoin(Paint.Join.ROUND);
    }

    protected synchronized void onDraw(Canvas canvas) {
      float left = getPaddingLeft(), right = getWidth() - getPaddingRight(), y = getHeight() / 2f;
      float cursor = left + (right - left) * getProgress() / Math.max(1, getMax());
      p.setStyle(Paint.Style.STROKE);
      p.setStrokeWidth(dp * 4);
      p.setColor(rest);
      if (cursor + 9 * dp < right) canvas.drawLine(cursor + 9 * dp, y, right, y, p);
      p.setColor(color);
      boolean animate = service.playing && !isPressed() && Motion.enabled();
      double phase = animate ? SystemClock.uptimeMillis() * .004 : 0;
      path.rewind();
      path.moveTo(left, y);
      for (float x = left; x < cursor - 8 * dp; x += dp) {
        float envelope =
            Math.min(1, Math.min((x - left) / (dp * 15), (cursor - x - 8 * dp) / (dp * 15)));
        float offset =
            animate ? (float) Math.sin((x - left) / (dp * 3.7) - phase) * dp * 3.8f * envelope : 0;
        path.lineTo(x, y + offset);
      }
      canvas.drawPath(path, p);
      p.setStrokeWidth(dp * (isPressed() ? 8 : 5));
      canvas.drawLine(cursor, y - 10 * dp, cursor, y + 10 * dp, p);
      if (animate && isShown() && getWindowVisibility() == View.VISIBLE) postInvalidateDelayed(32);
    }
  }
}
