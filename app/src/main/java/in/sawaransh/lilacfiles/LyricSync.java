package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.*;
import android.graphics.*;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Locale;
import java.util.regex.Matcher;

/** Local LRC editing. Keep the original song pinned even if the queue advances. */
final class LyricSync implements Runnable {
  final Main m;
  final MusicService service;
  final Song song;
  final Dialog dialog;
  final File output;
  final String original;
  EditText text;
  TextView clock;
  SeekBar seek;
  ImageView play;
  boolean seeking, saving;

  LyricSync(Main m, MusicService service) {
    this.m = m;
    this.service = service;
    song = service.song;
    original = "LRC file".equals(song.source) ? song.lyrics.raw : song.raw;
    String name = song.file.getName().replaceFirst("\\.[^.]+$", "");
    File lower = new File(song.file.getParentFile(), name + ".lrc");
    File upper = new File(song.file.getParentFile(), name + ".LRC");
    output = !lower.exists() && upper.isFile() ? upper : lower;
    dialog = new Dialog(m, android.R.style.Theme_Material_Light_NoActionBar) {
      @Override public void onBackPressed() { close(); }
    };
  }

  static String time(int ms) {
    return String.format(Locale.ROOT, "%02d:%02d.%03d", ms / 60000, ms / 1000 % 60, ms % 1000);
  }

  void open() {
    if (!song.loaded) {
      m.toast("Wait for track details to load");
      return;
    }
    LinearLayout page = m.col();
    page.setBackgroundColor(m.bg);
    page.setOnApplyWindowInsetsListener((view, insets) -> {
      Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime()
          | WindowInsets.Type.displayCutout());
      view.setPadding(i.left, i.top, i.right, i.bottom);
      return insets;
    });
    LinearLayout header = m.add(page, m.row());
    m.pad(header, 8, 4);
    m.button(header, ic_close, "Close sync editor", this::close);
    m.put(header, m.one("Sync lyrics", 19, m.fg, true), 0, WRAP, 1);
    m.put(header, m.pill(ic_check, "Save", m.accent, m.onAccent, this::save), WRAP, WRAP, 0);
    LinearLayout content = m.put(page, m.col(), MATCH, 0, 1);
    m.pad(content, 14, 4);
    m.add(content, m.one(song.title, 15, m.fg, true));
    m.hint(content, "Place the cursor on a line. Stamp sets its time and steps to the next line.");
    text = m.put(content, new EditText(m), MATCH, 0, 1);
    text.setGravity(Gravity.TOP | Gravity.START);
    text.setTextSize(16);
    text.setTextColor(m.fg);
    text.setHintTextColor(m.sub);
    text.setHint("Type or paste lyrics, one line at a time");
    text.setBackground(m.shape(m.raised, 18));
    m.pad(text, 14, 12);
    text.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
    text.setText(original);
    text.setSelection(0);
    clock = m.add(content, m.one("", 14, m.accent, true));
    clock.setGravity(Gravity.CENTER);
    clock.setTypeface(Typeface.MONOSPACE);
    seek = m.put(content, new SeekBar(m), MATCH, 36, 0);
    seek.setContentDescription("Track position");
    seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      public void onStartTrackingTouch(SeekBar b) { seeking = true; }
      public void onProgressChanged(SeekBar b, int n, boolean user) {
        if (user && current()) {
          clock.setText(time(n) + " / " + time(service.duration));
          if (!seeking) service.seek(n);
        }
      }
      public void onStopTrackingTouch(SeekBar b) {
        seeking = false;
        if (current()) service.seek(b.getProgress());
      }
    });
    LinearLayout controls = m.add(content, m.row());
    controls.setGravity(Gravity.CENTER);
    m.button(controls, ic_replay_10, "Back 10 seconds", () -> skip(-10000));
    play = m.button(controls, ic_play_arrow, "Play", () -> { if (current()) service.toggle(); });
    m.button(controls, ic_forward_10, "Forward 10 seconds", () -> skip(10000));
    m.put(controls, m.pill(ic_schedule, "Stamp", m.accent, m.onAccent, () -> stamp(0)), WRAP, WRAP, 0);
    LinearLayout adjust = m.add(content, m.row());
    for (int delta : new int[] {-50, 50, 0}) {
      TextView button = m.put(adjust, m.one(delta == 0 ? "Clear time" :
          delta < 0 ? "−50 ms" : "+50 ms", 13, m.fg, true), 0, 44, 1);
      button.setGravity(Gravity.CENTER);
      m.touch(button, m.chip, 18, () -> stamp(delta == 0 ? null : delta));
      if (delta != 0) m.gap(adjust, 5);
    }
    dialog.setContentView(page);
    dialog.getWindow().setDecorFitsSystemWindows(false);
    dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
    dialog.setOnDismissListener(d -> m.ui.removeCallbacks(this));
    dialog.show();
    m.systemBars(dialog.getWindow());
    run();
  }

  boolean current() {
    return MusicService.current == service && service.song == song && service.ready && !service.closing;
  }

  public void run() {
    if (!dialog.isShowing() || m.isDestroyed()) return;
    boolean active = current();
    play.setEnabled(active);
    seek.setEnabled(active);
    play.setImageResource(active && service.playing ? ic_pause : ic_play_arrow);
    play.setContentDescription(active && service.playing ? "Pause" : "Play");
    if (!active) clock.setText("Playback unavailable for this track");
    else if (!seeking) {
      seek.setMax(service.duration);
      seek.setProgress(service.position());
      clock.setText(time(seek.getProgress()) + " / " + time(service.duration));
    }
    m.ui.postDelayed(this, active && service.playing && !m.paused ? 60 : 300);
  }

  void skip(int delta) {
    if (current()) service.seek(service.position() + delta);
  }

  void stamp(Integer delta) {
    if (saving) return;
    int ms = current() ? service.position() : -1;
    if (delta != null && delta == 0 && ms < 0) {
      m.toast("Play this track to set a timestamp");
      return;
    }
    Editable buffer = text.getText();
    String all = buffer.toString();
    int cursor = Math.max(0, text.getSelectionStart());
    int start = all.lastIndexOf('\n', cursor - 1) + 1;
    int end = all.indexOf('\n', start);
    String line = all.substring(start, end < 0 ? all.length() : end);
    Matcher tag = Lyrics.TIME.matcher(line);
    boolean has = tag.lookingAt();
    int length = has ? tag.end() : 0;
    if (delta == null || delta != 0) {
      if (!has) { m.toast("Select a timestamped line first"); return; }
      ms = new Lyrics(tag.group() + "x").times.get(0) + (delta == null ? 0 : delta);
    } else {
      if (tag.replaceAll("").trim().isEmpty() || line.trim().matches("\\[[A-Za-z]+:.*\\]")) {
        m.toast("Select a line of lyrics"); return;
      }
      Matcher offset = Lyrics.OFFSET.matcher(all);
      if (offset.find()) ms += Integer.parseInt(offset.group(1));
    }
    if (ms >= 60000000) { m.toast("Timestamp exceeds LRC range"); return; }
    String mark = delta == null ? "" : "[" + time(Math.max(0, ms)) + "]";

    buffer.replace(start, start + length, mark);
    int next = start + mark.length();
    if (delta != null && delta == 0 && end >= 0) {
      next = end + 1 + mark.length() - length;
      while (next < buffer.length() && Character.isWhitespace(buffer.charAt(next))) next++;
    }
    text.requestFocus();
    text.setSelection(next);
    text.bringPointIntoView(next);
  }

  void close() {
    if (saving) return;
    if (original.contentEquals(text.getText())) dialog.dismiss();
    else new AlertDialog.Builder(m).setTitle("Discard lyric changes?")
        .setNegativeButton("Keep editing", null)
        .setPositiveButton("Discard", (d, w) -> dialog.dismiss()).show();
  }

  void save() {
    if (saving) return;
    String value = text.getText().toString();
    if (value.getBytes(StandardCharsets.UTF_8).length > Lyrics.LIMIT || new Lyrics(value).lines.isEmpty()) {
      m.toast("Enter lyrics up to 64 KB"); return;
    }
    boolean exists = output.exists();
    long modified = output.lastModified(), size = output.length();
    new AlertDialog.Builder(m).setTitle(exists ? "Replace lyrics file?" : "Save lyrics file?")
        .setMessage(output.getName() + "\nThe audio file stays unchanged.")
        .setNegativeButton("Cancel", null)
        .setPositiveButton(exists ? "Replace" : "Save", (d, w) -> {
          saving = true;
          text.setEnabled(false);
          Main.writes.submit(() -> {
            try {
              write(output, value, exists, modified, size);
              m.ui.post(() -> {
                if (service.song == song) {
                  service.cancelLookups();
                  song.lyrics = new Lyrics(value);
                  song.source = "LRC file";
                  MusicService.notifyViews();
                }
                if (m.isDestroyed()) return;
                dialog.dismiss();
                m.toast("Saved " + output.getName());
              });
            } catch (IOException | RuntimeException error) {
              m.ui.post(() -> {
                if (m.isDestroyed()) return;
                saving = false;
                text.setEnabled(true);
                m.toast("Could not save lyrics. Check folder access and try again.");
              });
            }
          });
        }).show();
  }

  static void write(File dest, String value, boolean exists, long modified, long size) throws IOException {
    Disk.safe(dest);
    File tmp = File.createTempFile(".lilac-lyrics-", ".tmp", dest.getParentFile());
    try {
      Files.write(tmp.toPath(), value.getBytes(StandardCharsets.UTF_8));
      Disk.check(dest.exists() == exists && (!exists || (dest.isFile()
          && dest.lastModified() == modified && dest.length() == size)), "Lyrics changed");
      if (exists) Files.move(tmp.toPath(), dest.toPath(), StandardCopyOption.ATOMIC_MOVE,
          StandardCopyOption.REPLACE_EXISTING);
      else Files.move(tmp.toPath(), dest.toPath());
    } finally {
      tmp.delete();
    }
  }
}
