package in.sawaransh.lilacfiles;

import android.graphics.*;
import android.media.MediaMetadataRetriever;
import java.io.*;

final class Song {
  final File file;
  final long size, modified;
  String title, artist = "", album = "", raw = "", source = "";
  Bitmap cover;
  Lyrics lyrics = new Lyrics(null);
  boolean loaded, online, searching;

  Song(File file) {
    this.file = file;
    size = file.length();
    modified = file.lastModified();
    title = file.getName().replaceFirst("\\.[^.]+$", "");
  }

  static String tag(MediaMetadataRetriever reader, int key, String fallback) {
    String text = reader.extractMetadata(key);
    return text == null || text.trim().isEmpty() ? fallback : text.trim();
  }

  void read() {
    try (MediaMetadataRetriever reader = new MediaMetadataRetriever()) {
      reader.setDataSource(file.getPath());
      title = tag(reader, MediaMetadataRetriever.METADATA_KEY_TITLE, title);
      artist = tag(reader, MediaMetadataRetriever.METADATA_KEY_ARTIST, "");
      album = tag(reader, MediaMetadataRetriever.METADATA_KEY_ALBUM, "");
    } catch (IOException | RuntimeException ignored) {
    }
    cover = AudioTags.cover(file);
    String local = Lyrics.sidecar(file);
    String embedded = AudioTags.lyrics(file);
    raw = embedded == null ? "" : embedded;
    source = local != null ? "LRC file" : raw.isEmpty() ? "" : "Embedded";
    lyrics = new Lyrics(local != null ? local : raw);
    loaded = true;
  }

  String subtitle() {
    return artist.isEmpty()
        ? album.isEmpty() ? Disk.ext(file).toUpperCase(java.util.Locale.ROOT) : album
        : album.isEmpty() ? artist : artist + "  ·  " + album;
  }
}
