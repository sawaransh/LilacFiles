package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.Dialog;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.io.*;

final class SongEditor {
  final Main m;
  final MusicService service;
  final Song track;
  Dialog owner;
  LinearLayout box, save;
  EditText title, artist, album, albumArtist, genre, lyrics;
  Bitmap selected;
  ImageView cover;
  boolean imageChanged, loading;

  SongEditor(Main m, MusicService service) {
    this.m = m;
    this.service = service;
    track = service.song;
  }

  EditText field(String name, String value, boolean multi) {
    m.hint(box, name);
    EditText input = m.add(box, new EditText(m));
    input.setHint(name);
    input.setTextColor(m.fg);
    input.setHintTextColor(m.sub);
    input.setTextSize(16);
    input.setBackground(m.shape(m.raised, 18));
    m.pad(input, 16, 14);
    input.setSingleLine(!multi);
    if (multi) input.setMinLines(4);
    input.setFilters(
        new InputFilter[] {
          new InputFilter.LengthFilter(Math.max(value.length(), multi ? 65536 : 1024))
        });
    input.setText(value);
    return input;
  }

  void open() {
    if (!track.loaded) {
      m.toast("Track details are still loading");
      return;
    }
    if (!Disk.ext(track.file).matches("mp3|flac|ogg|opus")) {
      m.toast("Editing is available for MP3, FLAC, OGG, and OPUS");
      return;
    }
    owner = new Dialog(m, android.R.style.Theme_Material_Light_NoActionBar);
    LinearLayout layout = m.col();
    layout.setBackgroundColor(m.bg);
    layout.setOnApplyWindowInsetsListener(
        (v, w) -> {
          Insets i =
              w.getInsets(
                  WindowInsets.Type.systemBars()
                      | WindowInsets.Type.ime()
                      | WindowInsets.Type.displayCutout());
          v.setPadding(i.left, i.top, i.right, i.bottom);
          return w;
        });
    LinearLayout head = m.add(layout, m.row());
    m.pad(head, 10, 6);
    m.button(head, ic_close, "Cancel", this::close);
    m.put(head, m.one("Edit track", 20, m.fg, true), 0, WRAP, 1);
    save = m.put(head, m.pill(ic_check, "Save", m.accent, m.onAccent, this::save), WRAP, WRAP, 0);
    ScrollView scroll = m.put(layout, new ScrollView(m), MATCH, 0, 1);
    box = m.col();
    m.pad(box, 18, 14);
    scroll.addView(box);
    m.hint(box, "Save updates the tags inside " + track.file.getName() + ".");
    LinearLayout art = m.add(box, m.row());
    cover = m.put(art, m.icon(ic_music_note_fill, m.accent), 88, 88, 0);
    cover.setBackground(m.shape(m.chip, 18));
    cover.setClipToOutline(true);
    select(track.cover);
    imageChanged = track.online;
    m.gap(art, 10);
    m.put(
        art,
        m.pill(
            0,
            "Choose cover",
            m.chip,
            m.onChip,
            () -> {
              try {
                m.startActivityForResult(
                    new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("image/*"),
                    117);
              } catch (ActivityNotFoundException e) {
                m.toast("Image picker unavailable");
              }
            }),
        0,
        WRAP,
        1);
    m.button(art, ic_delete, "Clear artwork", () -> select(null));
    title = field("Title", track.title, false);
    artist = field("Artist", track.artist, false);
    album = field("Album", track.album, false);
    albumArtist = field("Album Artist", track.albumArtist, false);
    genre = field("Genre", track.genre, false);
    lyrics =
        field(
            "Embedded lyrics", track.source.equals("LRCLIB") ? track.lyrics.raw : track.raw, true);
    m.hint(
        box,
        track.source.equals("LRC file")
            ? "The separate LRC file takes priority during playback. This changes only the embedded"
                + " lyrics."
            : "Paste plain lyrics or timed LRC lines here. Replacing lyrics or artwork replaces all"
                + " tags of that kind.");
    owner.setContentView(layout);
    owner.getWindow().setDecorFitsSystemWindows(false);
    owner.getWindow().setLayout(MATCH, MATCH);
    owner.setOnDismissListener(
        d -> {
          if (m.music.editor == this) m.music.editor = null;
        });
    owner.show();
    m.systemBars(owner.getWindow());
    Motion.enter(layout, 0, m.dp(18));
  }

  void close() {
    if (owner != null) owner.dismiss();
  }

  void select(Bitmap bitmap) {
    selected = bitmap;
    imageChanged = true;
    if (bitmap == null) {
      cover.setImageResource(ic_music_note_fill);
      cover.setColorFilter(m.accent);
      m.pad(cover, 20, 20);
    } else {
      m.pad(cover, 0, 0);
      cover.clearColorFilter();
      cover.setImageBitmap(bitmap);
    }
  }

  void image(Uri uri) {
    loading = true;
    m.images.submit(
        () -> {
          Bitmap decoded = null;
          try (InputStream in = m.getContentResolver().openInputStream(uri);
              ByteArrayOutputStream b = new ByteArrayOutputStream()) {
            Disk.pump(in, b, 16 * 1024 * 1024);
            decoded = AudioTags.decode(b.toByteArray());
          } catch (Exception ignored) {
          }
          Bitmap result = decoded;
          m.ui.post(
              () -> {
                loading = false;
                if (!owner.isShowing()) return;
                if (result == null) m.toast("Choose a readable image under 16 MB");
                else select(result);
              });
        });
  }

  void save() {
    if (loading) {
      m.toast("Please wait for the cover");
      return;
    }
    String t = title.getText().toString().trim(),
        a = artist.getText().toString().trim(),
        record = album.getText().toString().trim(),
        credit = albumArtist.getText().toString().trim(),
        category = genre.getText().toString().trim(),
        words = lyrics.getText().toString();
    if (t.isEmpty()) {
      title.setError("Enter a title");
      return;
    }
    if (m.busy) {
      m.toast("Another operation is running");
      return;
    }
    Bitmap art = selected;
    boolean replace = imageChanged;
    save.setEnabled(false);
    loading = true;
    Main.writes.submit(
        () -> {
          try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            if (replace && art != null)
              Disk.check(
                  art.compress(Bitmap.CompressFormat.JPEG, 92, bytes), "Cannot encode cover");
            new TagWriter(
                    t.equals(track.title) ? null : t,
                    a.equals(track.artist) ? null : a,
                    record.equals(track.album) ? null : record,
                    credit.equals(track.albumArtist) ? null : credit,
                    category.equals(track.genre) ? null : category,
                    words.equals(track.raw) ? null : words,
                    replace ? bytes.toByteArray() : null)
                .save(track);
            try {
              android.media.MediaScannerConnection.scanFile(
                  m.getApplicationContext(), new String[] {track.file.getPath()}, null, null);
            } catch (RuntimeException ignored) {
            }
            m.ui.post(
                () -> {
                  if (service == MusicService.current && track.file.equals(service.song.file)) {
                    service.cancelLookups();
                    service.inspect();
                  }
                  if (!m.isDestroyed()) {
                    close();
                    m.toast("Track saved");
                  }
                });
          } catch (Exception e) {
            m.ui.post(
                () -> {
                  if (!m.isDestroyed()) {
                    loading = false;
                    save.setEnabled(true);
                    m.toast(m.error(e));
                  }
                });
          }
        });
  }
}
