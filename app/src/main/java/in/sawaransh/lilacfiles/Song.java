package in.sawaransh.lilacfiles;

import android.content.Context;
import android.database.Cursor;
import android.graphics.*;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.provider.OpenableColumns;
import java.io.*;

final class Song {
  final File file;
  final Uri uri;
  final long size, modified;
  String title, artist = "", album = "", albumArtist = "", genre = "", raw = "", source = "";
  Bitmap cover;
  Lyrics lyrics = new Lyrics(null);
  boolean loaded, online, searching;

  Song(File file) {
    this.file = file;
    uri = null;
    size = file.length();
    modified = file.lastModified();
    title = file.getName().replaceFirst("\\.[^.]+$", "");
  }

  Song(Uri attachment) {
    uri = attachment;
    file = null;
    size = modified = 0;
    title = "Audio attachment";
  }

  static String tag(MediaMetadataRetriever reader, int key, String fallback) {
    String text = reader.extractMetadata(key);
    return text == null || text.trim().isEmpty() ? fallback : text.trim();
  }

  void read(Context context) {
    if (uri != null) {
      try (Cursor row =
          context
              .getContentResolver()
              .query(uri, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
        if (row != null && row.moveToFirst()) {
          String name = row.getString(0);
          if (name != null && !name.trim().isEmpty()) title = name.replaceFirst("\\.[^.]+$", "");
        }
      } catch (RuntimeException ignored) {
      }
    }
    try (MediaMetadataRetriever reader = new MediaMetadataRetriever()) {
      if (uri == null) reader.setDataSource(file.getPath());
      else reader.setDataSource(context, uri);
      title = tag(reader, MediaMetadataRetriever.METADATA_KEY_TITLE, title);
      artist = tag(reader, MediaMetadataRetriever.METADATA_KEY_ARTIST, "");
      album = tag(reader, MediaMetadataRetriever.METADATA_KEY_ALBUM, "");
      albumArtist = tag(reader, MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST, "");
      genre = tag(reader, MediaMetadataRetriever.METADATA_KEY_GENRE, "");
      byte[] picture = reader.getEmbeddedPicture();
      if (picture != null) cover = AudioTags.decode(picture);
      if (cover == null
          && reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) != null) {
        cover =
            reader.getScaledFrameAtTime(
                -1, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 320, 320);
      }
    } catch (IOException | RuntimeException ignored) {
    }

    String local = uri == null ? Lyrics.sidecar(file) : null;
    String embedded = uri == null ? AudioTags.lyrics(file) : AudioTags.sharedLyrics(context, uri);
    raw = embedded == null ? "" : embedded;
    source = local != null ? "LRC file" : raw.isEmpty() ? "" : "Embedded";
    lyrics = new Lyrics(local != null ? local : raw);
    loaded = true;
  }

  String subtitle() {
    if (uri != null && artist.isEmpty() && album.isEmpty()) return "Shared audio";
    return artist.isEmpty()
        ? album.isEmpty() ? Disk.ext(file).toUpperCase(java.util.Locale.ROOT) : album
        : album.isEmpty() ? artist : artist + "  ·  " + album;
  }
}
