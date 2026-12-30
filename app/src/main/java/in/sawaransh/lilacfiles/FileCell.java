package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.*;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.*;
import android.widget.*;
import java.io.File;

/**
 * A recyclable file row or tile. Selection never replaces the thumbnail or changes row geometry.
 */
final class FileCell extends LinearLayout {
  final Main m;
  final boolean tile, secondary, selectable;
  final ImageView image, mark;
  final TextView name, detail;
  private final GradientDrawable surface;
  private final View iconGap;
  private ValueAnimator highlight;
  private java.util.concurrent.Future<?> thumbnail;
  private int fill;
  private int previewKind = -1;
  private long previewModified, previewLength;
  private boolean picking, checked, folder;
  File file;
  String details;
  int metadataRevision, listRevision;

  FileCell(Main m, boolean tile, boolean secondary) {
    super(m);
    this.m = m;
    this.tile = tile;
    this.secondary = secondary;
    selectable = m.page != 0;
    setOrientation(tile ? VERTICAL : HORIZONTAL);
    setGravity(tile ? Gravity.CENTER : Gravity.CENTER_VERTICAL);
    m.pad(this, tile ? 6 : 12, tile ? 10 : 8);
    int radius = m.page == 0 ? 24 : tile ? 22 : 16;
    surface = m.shape(m.panel, radius);
    setBackground(surface);
    setForeground(
        new RippleDrawable(
            ColorStateList.valueOf(m.dark ? 0x26ffffff : 0x18000000),
            null,
            m.shape(Color.WHITE, radius)));

    image = new ImageView(m);
    mark = new ImageView(m);
    boolean gallery = tile && m.gallery();
    image.addOnLayoutChangeListener(
        (v, l, t, r, b, ol, ot, or, ob) -> {
          if (previewKind >= 0 && (r - l != or - ol || b - t != ob - ot)) requestPreview();
        });
    if (tile) {
      setClipToOutline(true);
      m.pad(this, 0, 0);
      PreviewFrame top = m.add(this, new PreviewFrame(m, gallery && m.category == 1));
      top.addView(image, new FrameLayout.LayoutParams(m.dp(70), m.dp(70), Gravity.CENTER));
      FrameLayout.LayoutParams badge =
          new FrameLayout.LayoutParams(m.dp(26), m.dp(26), Gravity.TOP | Gravity.END);
      badge.topMargin = m.dp(6);
      badge.setMarginEnd(m.dp(6));
      top.addView(mark, badge);
      mark.setBackground(m.shape(m.panel, 13));
    } else m.put(this, image, 44, 44, 0);
    iconGap =
        m.put(
            this,
            new View(m),
            tile ? 0 : 11,
            tile ? (gallery ? 4 : 4) : 0,
            0);
    LinearLayout desc = tile ? m.add(this, m.col()) : m.put(this, m.col(), 0, WRAP, 1);
    name = m.add(desc, m.one("", tile ? 13 : 16, m.fg, true));
    name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
    if (tile) name.setAutoSizeTextTypeUniformWithConfiguration(11, 13, 1, 2);
    if (!tile && m.navx.pref("fullName", false)) {
      name.setSingleLine(false);
      name.setMaxLines(4);
      name.setEllipsize(TextUtils.TruncateAt.END);
    }
    m.gap(desc, 4);
    detail = m.add(desc, m.one("", 12, m.sub, false));
    if (gallery) {
      detail.setVisibility(GONE);
      if (m.page == 4 && m.albumDir != null) {
        desc.setVisibility(GONE);
        iconGap.setVisibility(GONE);
      }
    }
    if (tile) {
      desc.setPadding(m.dp(6), 0, m.dp(6), m.dp(8));
      name.setGravity(Gravity.CENTER);
      detail.setGravity(Gravity.CENTER);
    } else {
      m.put(this, mark, 48, 48, 0);
      m.pad(mark, 11, 11);
      m.touch(
          mark,
          0,
          24,
          () -> {
            if (m.selecting) m.toggle(file);
            else m.menu(file);
          });
    }
    mark.setOnLongClickListener(selectable ? v -> performLongClick() : null);
    if (selectable && !gallery && (!tile || m.navx.dual())) {
      image.setOnClickListener(v -> performClick());
      image.setOnLongClickListener(v -> performLongClick());
    } else {
      image.setClickable(false);
      image.setLongClickable(false);
    }
    setOnClickListener(
        v -> {
          if (m.selecting) m.toggle(file);
          else if (m.page == 3) m.menu(file);
          else if (!folder) m.open(file, image);
          else if (secondary) {
            m.navx.other = file;
            m.refresh();
          } else m.openDir(file);
        });
    setOnLongClickListener(
        v -> {
          if (m.page == 0) m.toggle(file);
          else if (!m.rangeDrag.begin(this) && (!m.selecting || !m.tools.range(file)))
            m.toggle(file);
          return true;
        });
  }

  private void cancelThumbnail() {
    if (thumbnail != null && thumbnail.cancel(false) && thumbnail instanceof Runnable)
      m.thumbs.remove((Runnable) thumbnail);
    thumbnail = null;
  }

  private void requestPreview() {
    cancelThumbnail();
    thumbnail = m.thumb(image, file, previewKind, previewModified, previewLength);
  }

  java.util.function.BooleanSupplier changeCheck() {
    File bound = file;
    long modified = previewModified, length = previewLength;
    boolean directory = folder;
    return () -> {
      if (bound == null) return true;
      try {
        java.nio.file.attribute.BasicFileAttributes attrs =
            java.nio.file.Files.readAttributes(bound.toPath(), java.nio.file.attribute.BasicFileAttributes.class);
        return attrs.lastModifiedTime().toMillis() != modified
            || attrs.isDirectory() != directory
            || (!directory && attrs.size() != length);
      } catch (java.io.IOException | SecurityException unavailable) {
        return true;
      }
    };
  }

  FileCell bind(File f) {
    return bind(f, null);
  }

  FileCell bind(File f, HomeIndex.Entry metadata) {
    if (f.equals(file)) {
      if (previewKind >= 0 && thumbnail != null && thumbnail.isCancelled()) requestPreview();
      if (metadataRevision != m.organize.revision) updateMetadata();
      updateSelection(false);
      return this;
    }
    animate().cancel();
    setAlpha(1);
    setTranslationX(0);
    setTranslationY(0);
    setScaleX(1);
    setScaleY(1);
    file = f;
    int k = metadata == null ? Disk.kind(f) : metadata.kind;
    folder = k < 0;
    String shown = f.getName();
    if (!folder && !m.navx.pref("extension", true) && shown.lastIndexOf('.') > 0)
      shown = shown.substring(0, shown.lastIndexOf('.'));
    name.setText(shown);
    long modified = metadata == null ? f.lastModified() : metadata.time,
        length = metadata != null ? metadata.size : folder ? 0 : f.length();
    details = folder ? "Folder" : m.size(length);
    if (!tile) {
      String date =
          DateUtils.formatDateTime(
              m, modified, DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_ABBREV_MONTH);
      if (m.page == 5 && f.getParentFile() != null) {
        // Distinguish same-named hits without adding another line to each result.
        if (SearchControls.sortMode(m) % 4 == 1) details = date;
        details += "  ·  " + m.volumes.relative(f.getParentFile());
        detail.setEllipsize(TextUtils.TruncateAt.MIDDLE);
      } else details += "   ·   " + date;
    }
    cancelThumbnail();
    image.animate().cancel();
    image.setAlpha(1f);
    image.setTag(null);
    image.setClipToOutline(false);
    image.setScaleType(ImageView.ScaleType.FIT_CENTER);
    image.setImageResource(folder ? ic_folder_fill : FileIcons.symbol(f, m.symbols[k]));
    image.setColorFilter(folder ? m.accent : m.tints[k]);
    previewKind = k >= 0 && k <= 2 && m.page != 3 ? k : -1;
    previewModified = modified;
    previewLength = length;
    boolean unboxedFolder =
        folder && m.prefs.getInt("style:" + f, 0) % Organize.ICONS.length == 0;
    if (tile) {
      PreviewFrame.fit(image, previewKind >= 0, unboxedFolder, m.dp(unboxedFolder ? 72 : 68));
    } else {
      int width = m.dp(previewKind >= 0 ? 64 : 44);
      int height = m.dp(previewKind >= 0 ? 48 : 44);
      ViewGroup.LayoutParams lp = image.getLayoutParams();
      if (lp.width != width || lp.height != height) {
        lp.width = width;
        lp.height = height;
        image.requestLayout();
      }
      int gapW = m.dp(unboxedFolder ? 8 : 11);
      if (iconGap.getLayoutParams().width != gapW) {
        iconGap.getLayoutParams().width = gapW;
        iconGap.requestLayout();
      }
    }
    image.setBackground(
        tile && previewKind >= 0
            ? m.shape(m.pastels[k], 18)
            : folder
                ? null
                : m.shape(m.pastels[k], tile ? 22 : 14));
    if (tile && previewKind >= 0) {
      image.setClipToOutline(!(m.page == 4 && m.albumDir != null));
    }
    int inset = folder ? 2 : tile ? 15 : 10;
    m.pad(image, inset, inset);
    updateMetadata();
    if (previewKind >= 0 && (!tile || image.getWidth() > 0 || k == 2)) requestPreview();
    if (k == 5 && m.page != 3)
      thumbnail = FileIcons.apk(m, image, f, modified, length);
    setTag(R.id.drag_destination, null);
    if (selectable && m.page != 3 && folder) m.navx.drop(this, f);
    picking = !m.selecting; // Force a complete reset when a recycled view changes files.
    updateSelection(false);
    return this;
  }

  void updateMetadata() {
    metadataRevision = m.organize.revision;
    if (folder) {
      int style = m.prefs.getInt("style:" + file, 0);
      m.organize.styleImage(image, style, tile);
      boolean unboxed = style % Organize.ICONS.length == 0;
      if (tile) {
        PreviewFrame.fit(image, false, unboxed, m.dp(unboxed ? 72 : 68));
      } else {
        int gapW = m.dp(unboxed ? 8 : 11);
        if (iconGap.getLayoutParams().width != gapW) {
          iconGap.getLayoutParams().width = gapW;
          iconGap.requestLayout();
        }
      }
    }
    java.util.Set<String> tags = m.organize.tags(file);
    detail.setVisibility(tags.isEmpty() && tile && m.gallery() ? GONE : VISIBLE);
    detail.setText(
        tags.isEmpty()
            ? details
            : "#" + String.join("  #", tags) + (tile ? "" : "  ·  " + details));
    detail.setTextColor(tags.isEmpty() ? m.sub : m.accent);
  }

  void updateSelection(boolean animate) {
    boolean picked = m.selected.contains(file);
    if (picking == m.selecting && checked == picked) return;
    picking = m.selecting;
    checked = picked;
    setActivated(picked);
    setStateDescription(picking ? (picked ? "Selected" : "Not selected") : null);
    String action = (picked ? "Deselect " : "Select ") + file.getName();
    if (selectable && !(tile && m.gallery()))
      image.setContentDescription(picking ? action : file.getName());
    boolean moving = animate && Motion.enabled();
    mark.animate().cancel();
    if (tile && !picking && moving) {
      mark.animate()
          .scaleX(.65f)
          .scaleY(.65f)
          .alpha(0)
          .setDuration(120)
          .setInterpolator(Motion.EASE)
          .withEndAction(
              () -> {
                if (!picking) mark.setVisibility(INVISIBLE);
              })
          .start();
    } else {
      mark.setAlpha(1f);
      mark.setVisibility(tile && !picking ? INVISIBLE : VISIBLE);
      mark.setImageResource(
          !picking ? ic_more_vert : picked ? ic_check_circle_fill : ic_radio_button_unchecked);
      mark.setColorFilter(picked ? m.accent : m.sub);
      if (!tile) mark.setContentDescription(picking ? action : "Options for " + file.getName());
      if (moving) {
        mark.setScaleX(picked ? .58f : .82f);
        mark.setScaleY(mark.getScaleX());
        mark.animate()
            .scaleX(1)
            .scaleY(1)
            .setDuration(190)
            .setInterpolator(new android.view.animation.OvershootInterpolator(1.3f))
            .start();
      } else {
        mark.setScaleX(1);
        mark.setScaleY(1);
      }
    }
    image.animate().cancel();
    float factor = picked ? (tile ? .81f : .9f) : 1f;
    if (moving) {
      image
          .animate()
          .scaleX(factor)
          .scaleY(factor)
          .setDuration(picked ? 150 : 185)
          .setInterpolator(Motion.EASE)
          .start();
    } else {
      image.setScaleX(factor);
      image.setScaleY(factor);
    }
    if (highlight != null) highlight.cancel();
    int target = picked ? (tile ? m.blend(m.panel, m.accent, .42f) : m.chip) : m.panel;
    if (moving && fill != target) {

      highlight = ValueAnimator.ofArgb(fill, target);
      highlight.setInterpolator(Motion.EASE);
      highlight.setDuration(145);
      highlight.addUpdateListener(a -> surface.setColor(fill = (int) a.getAnimatedValue()));
      highlight.start();
    } else surface.setColor(fill = target);
  }

  void setGalleryCorners(boolean tl, boolean tr, boolean br, boolean bl) {
    float r = m.dp(20);
    surface.setCornerRadii(
        new float[] {
          tl ? r : 0, tl ? r : 0,
          tr ? r : 0, tr ? r : 0,
          br ? r : 0, br ? r : 0,
          bl ? r : 0, bl ? r : 0
        });
    invalidateOutline();
  }
}
