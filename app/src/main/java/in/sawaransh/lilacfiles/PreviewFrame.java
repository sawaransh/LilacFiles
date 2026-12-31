package in.sawaransh.lilacfiles;

import android.graphics.*;
import android.media.MediaMetadataRetriever;
import android.media.ThumbnailUtils;
import android.util.Size;
import android.view.*;
import android.widget.*;
import java.io.*;

/** A common header height keeps media and ordinary folders aligned in mixed grids. */
final class PreviewFrame extends FrameLayout {
  private final Main m;
  private final boolean videoGallery;

  PreviewFrame(Main m, boolean videoGallery) {
    super(m);
    this.m = m;
    this.videoGallery = videoGallery;
  }

  @Override
  protected void onMeasure(int width, int height) {
    int w = MeasureSpec.getSize(width);
    int h = Math.max(m.dp(64), Math.round(w * (videoGallery ? 9f / 16 : .75f)));
    super.onMeasure(width, MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
  }

  static void fit(ImageView image, boolean fill, int iconSize) {
    fit(image, fill, false, iconSize);
  }

  static void fit(ImageView image, boolean fill, boolean unboxedFolder, int iconSize) {
    FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) image.getLayoutParams();
    int size = fill ? Main.MATCH : iconSize;
    int topOffset = fill ? 0 : Math.round(iconSize * (unboxedFolder ? 0.11f : 0.05f));
    if (params.width != size || params.height != size || params.topMargin != topOffset) {
      params.width = params.height = size;
      params.topMargin = topOffset;
      image.setLayoutParams(params);
    }
  }

  // Bound memory even on tablets with the grid zoomed all the way in.
  static Size target(int w, int h) {
    if (w <= 0 || h <= 0) return new Size(256, 256);
    float ratio = Math.min(1f, 1024f / Math.max(w, h));
    return new Size(Math.max(1, Math.round(w * ratio)), Math.max(1, Math.round(h * ratio)));
  }

  static Bitmap photo(File file, Size target) throws IOException {
    try {
      return decodePhoto(file, target);
    } catch (IOException | IllegalArgumentException failed) {
      String ext = Disk.ext(file);
      if ((!ext.equals("webp") && !ext.equals("gif")) || !file.isFile()) throw failed;
      // Some animated WebP decoders reject a crop or resize. Request just the first
      // frame at a bounded sample size instead of leaving the file icon in place.
      BitmapFactory.Options opts = new BitmapFactory.Options();
      opts.inJustDecodeBounds = true;
      try (InputStream input = new FileInputStream(file)) {
        BitmapFactory.decodeStream(input, null, opts);
      }
      if (opts.outWidth <= 0 || opts.outHeight <= 0) throw failed;
      opts.inSampleSize = 1;
      while ((opts.outWidth / opts.inSampleSize > target.getWidth() * 2
          && opts.outHeight / opts.inSampleSize > target.getHeight() * 2)
          || Math.max(opts.outWidth, opts.outHeight) / opts.inSampleSize > 2048)
        opts.inSampleSize *= 2;
      opts.inJustDecodeBounds = false;
      Bitmap bitmap;
      try (InputStream input = new FileInputStream(file)) {
        bitmap = BitmapFactory.decodeStream(input, null, opts);
      }
      if (bitmap == null) {
        ImageFormats.Decoded fallbackDec =
            ImageFormats.decode(file, Math.max(256, Math.max(target.getWidth(), target.getHeight()) * 2));
        if (fallbackDec != null) bitmap = fallbackDec.bitmap;
      }
      if (bitmap == null) throw failed;
      return bitmap;
    }
  }

  private static Bitmap decodePhoto(File file, Size target) throws IOException {
    return ImageDecoder.decodeBitmap(
        ImageDecoder.createSource(file),
        (decoder, info, source) -> {
          decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
          Size original = info.getSize();
          int w = original.getWidth(), h = original.getHeight();
          float scale =
              Math.min(1f, Math.max((float) target.getWidth() / w, (float) target.getHeight() / h));
          // Crop during decoding so a panorama never occupies the cache at full width.
          int width = Math.max(1, Math.round(w * scale)),
              height = Math.max(1, Math.round(h * scale));
          decoder.setTargetSize(width, height);
          int x = Math.max(0, (width - target.getWidth()) / 2);
          int y = Math.max(0, (height - target.getHeight()) / 2);
          decoder.setCrop(
              new Rect(
                  x,
                  y,
                  Math.min(width, x + target.getWidth()),
                  Math.min(height, y + target.getHeight())));
        });
  }

  static Bitmap video(File file, Size target) throws IOException {
    // Fit the short side too, especially for portrait clips in wide video cards.
    try (MediaMetadataRetriever reader = new MediaMetadataRetriever()) {
      reader.setDataSource(file.getPath());
      int w =
          Integer.parseInt(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
      int h =
          Integer.parseInt(
              reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
      String rotation = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
      if ("90".equals(rotation) || "270".equals(rotation)) {
        int swap = w;
        w = h;
        h = swap;
      }
      if (w > 0 && h > 0) {
        Size frame = videoSize(w, h, target);
        Bitmap bitmap =
            reader.getScaledFrameAtTime(
                -1,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                frame.getWidth(),
                frame.getHeight());
        if (bitmap != null) {
          int width = Math.min(bitmap.getWidth(), target.getWidth());
          int height = Math.min(bitmap.getHeight(), target.getHeight());
          return Bitmap.createBitmap(
              bitmap,
              (bitmap.getWidth() - width) / 2,
              (bitmap.getHeight() - height) / 2,
              width,
              height);
        }
      }
    } catch (IOException | RuntimeException ignored) {
      // Some formats only expose a system thumbnail.
    }
    int edge = Math.max(target.getWidth(), target.getHeight());
    return ThumbnailUtils.createVideoThumbnail(file, new Size(edge, edge), null);
  }

  static Size videoSize(int w, int h, Size target) {
    float scale = Math.max((float) target.getWidth() / w, (float) target.getHeight() / h);
    scale = Math.min(scale, Math.min(1f, 2048f / Math.max(w, h)));
    return new Size(Math.max(1, Math.round(w * scale)), Math.max(1, Math.round(h * scale)));
  }
}
