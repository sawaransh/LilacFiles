package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.Dialog;
import android.graphics.*;
import android.media.audiofx.Equalizer;
import android.widget.*;
import java.io.*;
import java.util.*;

/**
 * Zero-dependency Media Studio: music sleep timer, hardware AudioEffect equalizer,
 * and image format conversion / rotate / flip / resize.
 */
final class MediaStudio {
  private static Equalizer equalizer;
  private static int eqSessionId = -1;
  private static long sleepUntilMillis;
  private static Runnable pendingSleep;

  static void sleepTimerSheet(Main m, MusicService s) {
    LinearLayout b = m.sheet("Sleep timer");
    if (sleepUntilMillis > System.currentTimeMillis()) {
      long minsLeft = Math.max(1, (sleepUntilMillis - System.currentTimeMillis() + 59999) / 60000);
      m.hint(b, "Playback will pause in about " + minsLeft + " minute(s).");
      m.option(
          b,
          ic_close,
          "Cancel timer",
          () -> {
            cancelSleep(s);
            m.toast("Sleep timer cancelled");
          });
    } else {
      m.hint(b, "Pause music automatically after:");
    }
    for (int mins : new int[] {10, 15, 30, 45, 60}) {
      m.option(
          b,
          ic_schedule,
          mins + " minutes",
          () -> {
            scheduleSleep(s, mins);
            m.toast("Sleep timer set for " + mins + " min");
          });
    }
  }

  static void scheduleSleep(MusicService s, int minutes) {
    cancelSleep(s);
    long delay = minutes * 60_000L;
    sleepUntilMillis = System.currentTimeMillis() + delay;
    pendingSleep =
        () -> {
          sleepUntilMillis = 0;
          pendingSleep = null;
          if (MusicService.current != null) MusicService.current.pause();
        };
    s.ui.postDelayed(pendingSleep, delay);
  }

  static void cancelSleep(MusicService s) {
    if (pendingSleep != null && s != null) s.ui.removeCallbacks(pendingSleep);
    pendingSleep = null;
    sleepUntilMillis = 0;
  }

  static void equalizerSheet(Main m, MusicService s) {
    if (s == null || s.player == null) {
      m.toast("Start playing a track first");
      return;
    }
    int session;
    try {
      session = s.player.getAudioSessionId();
    } catch (RuntimeException e) {
      m.toast("Audio session unavailable");
      return;
    }
    Equalizer eq;
    try {
      if (equalizer == null || eqSessionId != session) {
        releaseEqualizer();
        equalizer = new Equalizer(0, session);
        eqSessionId = session;
      }
      eq = equalizer;
    } catch (RuntimeException e) {
      m.toast("Equalizer unavailable on this device");
      return;
    }

    LinearLayout b = m.sheet("Audio equalizer");
    boolean[] eqOn = {eq.getEnabled()};
    LinearLayout toggleRow = m.add(b, m.row());
    m.pad(toggleRow, 14, 12);
    m.put(toggleRow, m.one("Enable equalizer", 15, m.fg, true), 0, WRAP, 1);
    Switch enabled = m.put(toggleRow, new Switch(m), WRAP, WRAP, 0);
    enabled.setClickable(false);
    enabled.setFocusable(false);
    enabled.setChecked(eqOn[0]);
    enabled.setThumbTintList(
        android.content.res.ColorStateList.valueOf(eqOn[0] ? m.accent : m.sub));
    enabled.setTrackTintList(android.content.res.ColorStateList.valueOf(m.chip));
    m.touch(
        toggleRow,
        m.raised,
        18,
        () -> {
          eqOn[0] = !eqOn[0];
          enabled.setChecked(eqOn[0]);
          enabled.setThumbTintList(
              android.content.res.ColorStateList.valueOf(eqOn[0] ? m.accent : m.sub));
          try {
            eq.setEnabled(eqOn[0]);
          } catch (RuntimeException ignored) {
          }
        });
    m.gap(b, 10);

    short[] range = eq.getBandLevelRange();
    short minLevel = range[0], maxLevel = range[1];
    short bands = eq.getNumberOfBands();
    List<SeekBar> sliders = new ArrayList<>();

    // Built-in presets
    short presets = eq.getNumberOfPresets();
    if (presets > 0) {
      HorizontalScrollView hsv = new HorizontalScrollView(m);
      hsv.setHorizontalScrollBarEnabled(false);
      LinearLayout row = m.row();
      for (short p = 0; p < Math.min(presets, 6); p++) {
        final short idx = p;
        String name = eq.getPresetName(p);
        m.put(
            row,
            m.pill(
                0,
                name,
                m.chip,
                m.onChip,
                () -> {
                  try {
                    eq.setEnabled(true);
                    eqOn[0] = true;
                    enabled.setChecked(true);
                    enabled.setThumbTintList(
                        android.content.res.ColorStateList.valueOf(m.accent));
                    eq.usePreset(idx);
                    for (short i = 0; i < bands && i < sliders.size(); i++) {
                      sliders.get(i).setProgress(eq.getBandLevel(i) - minLevel);
                    }
                  } catch (RuntimeException ignored) {
                  }
                }),
            WRAP,
            WRAP,
            0);
        m.gap(row, 6);
      }
      hsv.addView(row);
      m.add(b, hsv);
      m.gap(b, 8);
    }

    for (short i = 0; i < bands; i++) {
      final short band = i;
      int hz = eq.getCenterFreq(band) / 1000;
      String label = hz >= 1000 ? (hz / 1000) + " kHz" : hz + " Hz";
      m.add(b, m.label(label, 12, m.sub, true));
      SeekBar sb = new SeekBar(m);
      sb.setMax(maxLevel - minLevel);
      sb.setProgress(eq.getBandLevel(band) - minLevel);
      sb.setOnSeekBarChangeListener(
          new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
              if (!fromUser) return;
              try {
                eq.setBandLevel(band, (short) (minLevel + progress));
              } catch (RuntimeException ignored) {
              }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {}
          });
      sliders.add(sb);
      m.add(b, sb);
    }
  }

  static void releaseEqualizer() {
    if (equalizer != null) {
      try {
        equalizer.release();
      } catch (RuntimeException ignored) {
      }
      equalizer = null;
      eqSessionId = -1;
    }
  }

  static void imageTools(Main m, File image) {
    LinearLayout b = m.sheet("Image tools");
    String ext = Disk.ext(image).toLowerCase(Locale.ROOT);
    m.hint(b, image.getName() + "\nSaves a new copy next to the original file.");
    m.option(b, ic_edit, "Open photo editor", () -> PhotoEditor.open(m, image));
    if (!"png".equals(ext))
      m.option(b, ic_image_fill, "Convert to PNG", () -> convert(m, image, "png", Bitmap.CompressFormat.PNG, 100));
    if (!"jpg".equals(ext) && !"jpeg".equals(ext))
      m.option(b, ic_image_fill, "Convert to JPEG (90%)", () -> convert(m, image, "jpg", Bitmap.CompressFormat.JPEG, 90));
    if (!"webp".equals(ext))
      m.option(b, ic_image_fill, "Convert to WebP (85%)", () -> convert(m, image, "webp", Bitmap.CompressFormat.WEBP_LOSSY, 85));
    m.option(b, ic_swap_horiz, "Rotate 90° clockwise", () -> transform(m, image, 90, false, 1f));
    m.option(b, ic_swap_horiz, "Flip horizontally", () -> transform(m, image, 0, true, 1f));
    m.option(b, ic_tune, "Resize to 50%", () -> transform(m, image, 0, false, 0.5f));
  }

  static void convert(Main m, File src, String ext, Bitmap.CompressFormat fmt, int quality) {
    Conversions.export(m, src, ext, dest -> {
      Bitmap bmp;
      try {
        bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(src), (decoder, info, source) -> {
          long pixels = (long)info.getSize().getWidth() * info.getSize().getHeight();
          if (pixels > Math.min(24000000L, Runtime.getRuntime().maxMemory()/12))
            throw new IllegalArgumentException("Image too large. Try Open with.");
          decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
        });
      } catch (IOException | RuntimeException unsupported) {
        ImageFormats.Decoded dec = ImageFormats.decode(src, 4096);
        if (dec == null || dec.bitmap == null) throw unsupported;
        bmp = dec.bitmap;
      }
      try (OutputStream out = new FileOutputStream(dest)) {
        Disk.check(bmp.compress(fmt, quality, out), "Compression failed");
      } finally {
        bmp.recycle();
      }
    });
  }

  private static void transform(Main m, File src, float degrees, boolean flipX, float scale) {
    File folder = src.getParentFile();
    m.transfer(
        "Editing image",
        () -> {
          Bitmap bmp = PhotoRotation.decode(src, Integer.MAX_VALUE);
          Disk.check(bmp != null, "Unable to decode image");
          Matrix mat = new Matrix();
          if (flipX) mat.postScale(-1f, 1f);
          if (degrees != 0) mat.postRotate(degrees);
          if (scale != 1f) mat.postScale(scale, scale);
          Bitmap outBmp = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), mat, true);
          String ext = Disk.ext(src);
          Bitmap.CompressFormat fmt =
              ext.equals("png")
                  ? Bitmap.CompressFormat.PNG
                  : ext.equals("webp") ? Bitmap.CompressFormat.WEBP_LOSSY : Bitmap.CompressFormat.JPEG;
          String outExt = ext.equals("png") ? "png" : ext.equals("webp") ? "webp" : "jpg";
          File dest = Disk.unique(folder, stripExt(src.getName()) + " edited." + outExt);
          try (OutputStream out = new FileOutputStream(dest)) {
            Disk.check(outBmp.compress(fmt, 92, out), "Unable to save image");
          } finally {
            if (outBmp != bmp) outBmp.recycle();
            bmp.recycle();
          }
          return "Created " + dest.getName();
        },
        () -> m.reveal(folder));
  }

  private static String stripExt(String name) {
    int dot = name.lastIndexOf('.');
    return dot > 0 ? name.substring(0, dot) : name;
  }
}
