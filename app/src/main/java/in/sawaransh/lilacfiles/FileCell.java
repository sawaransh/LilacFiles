package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.*;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.*;
import android.widget.*;
import java.io.File;

/**
 * A recyclable file row or tile. Selection never replaces the thumbnail or changes row geometry.
 * Inside an album (`galleryGrid`), inner thumbnail tiles stay razor-sharp edge-to-edge while only
 * the album grid's outer corners are clipped; selecting an item smoothly insets and rounds the
 * photo inside an accent-tinted frame with a high-contrast badge.
 */
final class FileCell extends LinearLayout {
  final Main m;
  final boolean tile, secondary, selectable, secure;
  final ImageView image, mark;
  final TextView name, detail;
  private final int baseRadiusDp;
  private final GradientDrawable surface;
  private final GradientDrawable rippleMask;
  private final LinearLayout desc;
  private final View iconGap;
  private ValueAnimator highlight;
  private ValueAnimator radiusAnim;
  private java.util.concurrent.Future<?> thumbnail;
  private int fill;
  private int previewKind = -1;
  private long previewModified, previewLength;
  private boolean picking, checked, folder;
  private boolean galleryGrid;
  private boolean cornerTL, cornerTR, cornerBR, cornerBL;
  private float imageRadiusPx;
  File file;
  String details;
  int metadataRevision, listRevision, detailVersion;
  Runnable loadDetails;
  String detailKey;
  java.util.concurrent.Future<?> detailJob;
  private boolean custom;
  private final View detailGap;

  FileCell(Main m, boolean tile, boolean secondary) {
    super(m);
    this.m = m;
    this.tile = tile;
    this.secondary = secondary;
    secure = m.page == 6;
    selectable = !secure && m.page != 0;
    setOrientation(tile ? VERTICAL : HORIZONTAL);
    setGravity(tile ? Gravity.CENTER : Gravity.CENTER_VERTICAL);
    m.pad(this, tile ? 6 : 12, tile ? 10 : 8);
    baseRadiusDp = m.page == 0 ? 24 : tile ? 22 : 16;
    surface = m.shape(m.panel, baseRadiusDp);
    rippleMask = m.shape(Color.WHITE, baseRadiusDp);
    setBackground(surface);
    setForeground(
        new RippleDrawable(
            ColorStateList.valueOf(m.dark ? 0x26ffffff : 0x18000000), null, rippleMask));

    image = new ImageView(m);
    mark = new ImageView(m);
    boolean gallery = tile && m.gallery();
    image.addOnLayoutChangeListener(
        (v, l, t, r, b, ol, ot, or, ob) -> {
          if (previewKind >= 0 && (r - l != or - ol || b - t != ob - ot)) requestPreview();
        });
    image.setOutlineProvider(
        new ViewOutlineProvider() {
          @Override
          public void getOutline(View view, Outline outline) {
            int w = view.getWidth(), h = view.getHeight();
            if (w <= 0 || h <= 0) return;
            if (galleryGrid) {
              if (imageRadiusPx <= 0.5f) outline.setRect(0, 0, w, h);
              else outline.setRoundRect(0, 0, w, h, imageRadiusPx);
              return;
            }
            Drawable bg = view.getBackground();
            if (bg != null) bg.getOutline(outline);
            else outline.setRect(0, 0, w, h);
          }
        });

    if (tile) {
      setOutlineProvider(
          new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
              int w = view.getWidth(), h = view.getHeight();
              if (w <= 0 || h <= 0) return;
              if (!galleryGrid) {
                outline.setRoundRect(0, 0, w, h, m.dp(baseRadiusDp));
                return;
              }
              if (!cornerTL && !cornerTR && !cornerBR && !cornerBL) {
                outline.setRect(0, 0, w, h);
                return;
              }
              int ir = m.dp(20);
              int l = (cornerTL || cornerBL) ? 0 : -ir;
              int t = (cornerTL || cornerTR) ? 0 : -ir;
              int r = (cornerTR || cornerBR) ? w : w + ir;
              int b = (cornerBL || cornerBR) ? h : h + ir;
              outline.setRoundRect(l, t, r, b, ir);
            }
          });
      setClipToOutline(true);
      m.pad(this, 0, 0);
      // Match video tile aspect ratio identically with photos.
      PreviewFrame top = m.add(this, new PreviewFrame(m, false));
      top.addView(image, new FrameLayout.LayoutParams(m.dp(70), m.dp(70), Gravity.CENTER));
      FrameLayout.LayoutParams badge =
          new FrameLayout.LayoutParams(m.dp(26), m.dp(26), Gravity.TOP | Gravity.END);
      badge.topMargin = m.dp(7);
      badge.setMarginEnd(m.dp(7));
      top.addView(mark, badge);
      mark.setBackground(m.shape(m.panel, 13));
    } else {
      m.put(this, image, 44, 44, 0);
    }

    iconGap = m.put(this, new View(m), tile ? 0 : 11, tile ? 4 : 0, 0);
    desc = tile ? m.add(this, m.col()) : m.put(this, m.col(), 0, WRAP, 1);
    name = m.add(desc, m.one("", tile ? 13 : 16, m.fg, true));
    name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
    if (tile) name.setAutoSizeTextTypeUniformWithConfiguration(11, 13, 1, 2);
    if (!tile && m.navx.pref("fullName", false)) {
      name.setSingleLine(false);
      name.setMaxLines(4);
      name.setEllipsize(TextUtils.TruncateAt.END);
    }
    detailGap = m.put(desc, new Space(m), 4, 4, 0);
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
    if (secure) {
      setOnClickListener(v -> m.secure.open(file));
      setOnLongClickListener(v -> {
        m.secure.actions(file);
        return true;
      });
      if (!tile) mark.setOnClickListener(v -> m.secure.actions(file));
      return;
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
    thumbnail = secure ? m.secure.thumbnail(image, file, previewKind)
        : m.thumb(image, file, previewKind, previewModified, previewLength);
  }

  java.util.function.BooleanSupplier changeCheck() {
    File bound = file;
    long modified = previewModified, length = previewLength;
    boolean directory = folder;
    return () -> {
      if (bound == null) return true;
      try {
        java.nio.file.attribute.BasicFileAttributes attrs =
            java.nio.file.Files.readAttributes(
                bound.toPath(), java.nio.file.attribute.BasicFileAttributes.class);
        return attrs.lastModifiedTime().toMillis() != modified
            || attrs.isDirectory() != directory
            || (!directory && attrs.size() != length);
      } catch (java.io.IOException | SecurityException unavailable) {
        return true;
      }
    };
  }

  HomeIndex.Entry recentEntry;

  FileCell bind(File f) {
    return bind(f, null);
  }

  FileCell bind(File f, HomeIndex.Entry metadata) {
    if (f.equals(file)) {
      if (previewKind >= 0 && thumbnail != null && thumbnail.isCancelled()) requestPreview();
      if (metadataRevision != m.organize.revision || detailVersion != m.listDetails.version) updateMetadata();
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
    if (secure) setContentDescription(f.getName());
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
        if (SearchControls.sortMode(m) % 4 == 1) details = date;
        details += "  ·  " + m.volumes.relative(f.getParentFile());
        detail.setEllipsize(TextUtils.TruncateAt.MIDDLE);
      } else details += "   ·   " + date;
    }
    cancelThumbnail();
    image.animate().cancel();
    image.setAlpha(1f);
    image.setTag(null);
    image.setClipToOutline(galleryGrid);
    image.setScaleType(ImageView.ScaleType.FIT_CENTER);
    image.setImageResource(folder ? ic_folder_fill : FileIcons.symbol(f, m.symbols[k]));
    image.setColorFilter(folder ? m.accent : m.tints[k]);
    boolean canPreview =
        k >= 0
            && (k <= 2
                || DocumentThumbs.supports(f));
    previewKind = canPreview ? k : -1;
    previewModified = modified;
    previewLength = length;
    boolean unboxedFolder =
        folder && m.prefs.getInt("style:" + f, 0) % Organize.ICONS.length == 0;
    if (tile) {
      PreviewFrame.fit(image, previewKind >= 0, unboxedFolder, m.dp(unboxedFolder ? 72 : 68));
    } else {
      boolean wideThumb = previewKind == 0 || previewKind == 1;
      int width = m.dp(wideThumb ? 64 : previewKind >= 0 ? 48 : 44);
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
            ? m.shape(m.pastels[k], galleryGrid ? 0 : 18)
            : folder
                ? null
                : m.shape(m.pastels[k], tile ? (galleryGrid ? 0 : 22) : 14));
    if (previewKind >= 0) {
      image.setClipToOutline(true);
    }
    int inset = folder ? 2 : tile ? 15 : 10;
    m.pad(image, inset, inset);
    updateMetadata();
    if (previewKind >= 0 && (!tile || image.getWidth() > 0 || k >= 2)) requestPreview();
    if (!secure && k == 5) thumbnail = FileIcons.apk(m, image, f, modified, length);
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
    detailVersion = m.listDetails.version;
    stopDetails();
    if (m.listDetails.active(this)) {
      custom = true;
      if (tile) {
        desc.setVisibility(VISIBLE);
        iconGap.setVisibility(VISIBLE);
      }
      String tagText = tags.isEmpty() ? "" : "#" + String.join("  #", tags);
      detail.setTextColor(tags.isEmpty() || !m.listDetails.showTags() ? m.sub : m.accent);
      m.listDetails.bind(this, folder, previewModified, previewLength, tagText);
      return;
    }
    if (custom) {
      custom = false;
      if (galleryGrid) {
        desc.setVisibility(GONE);
        iconGap.setVisibility(GONE);
      }
      detail.setSingleLine(true);
      detail.setHorizontallyScrolling(false);
      detail.setEllipsize(m.page == 5 ? TextUtils.TruncateAt.MIDDLE : TextUtils.TruncateAt.END);
      detailGap.setVisibility(VISIBLE);
    }
    detail.setVisibility(tags.isEmpty() && tile && m.gallery() ? GONE : VISIBLE);
    detail.setText(
        tags.isEmpty()
            ? details
            : "#" + String.join("  #", tags) + (tile ? "" : "  ·  " + details));
    detail.setTextColor(tags.isEmpty() ? m.sub : m.accent);
  }

  void customLine(String line) {
    detail.setSingleLine(false);
    int lines = m.listDetails.tileLines();
    if (tile) detail.setLines(Math.max(1,lines));
    else detail.setMaxLines(3);
    detail.setEllipsize(TextUtils.TruncateAt.END);
    detail.setText(line);
    detailGap.setVisibility((tile ? lines == 0 : line.isEmpty()) ? GONE : VISIBLE);
    detail.setVisibility(detailGap.getVisibility());
  }

  private void stopDetails() {
    if (loadDetails != null) removeCallbacks(loadDetails);
    if (detailJob != null) detailJob.cancel(true);
    if (detailKey != null) {
      detail.animate().cancel();
      detail.setAlpha(1);
    }
    loadDetails = null;
    detailJob = null;
    detailKey = null;
  }

  @Override
  protected void onAttachedToWindow() {
    super.onAttachedToWindow();
    if (file != null && (detailVersion != m.listDetails.version || loadDetails != null))
      updateMetadata();
  }

  @Override
  protected void onDetachedFromWindow() {
    if (detailKey != null) {
      stopDetails();
      detailVersion = -1;
    }
    super.onDetachedFromWindow();
  }

  private android.graphics.Paint arrivalPaint;

  @Override
  protected void dispatchDraw(android.graphics.Canvas canvas) {
    super.dispatchDraw(canvas);
    if (file == null || !m.arrivals.contains(file)) return;
    if (arrivalPaint == null) arrivalPaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
    float x = getWidth() - m.dp(tile && picking ? 47 : 14);
    float y = m.dp(tile && picking ? 19 : 12);
    arrivalPaint.setColor(m.accent);
    for (int radius = 10; radius >= 6; radius -= 2) {
      arrivalPaint.setAlpha(22);
      canvas.drawCircle(x,y,m.dp(radius),arrivalPaint);
    }
    arrivalPaint.setColor(m.panel);
    canvas.drawCircle(x,y,m.dp(5),arrivalPaint);
    arrivalPaint.setColor(m.accent);
    canvas.drawCircle(x,y,m.dp(4),arrivalPaint);
  }

  private void styleTileMark(boolean activePicking, boolean activePicked) {
    if (!tile) return;
    if (!activePicking) return;
    if (galleryGrid) {
      if (activePicked) {
        GradientDrawable badgeBg = m.shape(m.accent, 13);
        badgeBg.setStroke(Math.max(1, m.dp(1.5f)), m.panel);
        mark.setBackground(badgeBg);
        int p = m.dp(5);
        mark.setPadding(p, p, p, p);
        mark.setImageResource(ic_check);
        mark.setColorFilter(m.onAccent);
      } else {
        GradientDrawable ringBg = m.shape(0x4a000000, 13);
        ringBg.setStroke(Math.max(1, m.dp(1.6f)), 0xddffffff);
        mark.setBackground(ringBg);
        mark.setPadding(0, 0, 0, 0);
        mark.setImageDrawable(null);
      }
    } else {
      mark.setBackground(m.shape(m.panel, 13));
      mark.setPadding(0, 0, 0, 0);
      mark.setImageResource(activePicked ? ic_check_circle_fill : ic_radio_button_unchecked);
      mark.setColorFilter(activePicked ? m.accent : m.sub);
    }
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
      if (tile) {
        styleTileMark(picking, picked);
      } else {
        mark.setImageResource(
            !picking ? ic_more_vert : picked ? ic_check_circle_fill : ic_radio_button_unchecked);
        mark.setColorFilter(picked ? m.accent : m.sub);
        mark.setContentDescription(picking ? action : "Options for " + file.getName());
      }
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
    float factor = picked ? (tile ? (galleryGrid ? .85f : .81f) : .9f) : 1f;
    if (moving) {
      image
          .animate()
          .scaleX(factor)
          .scaleY(factor)
          .setDuration(picked ? 155 : 185)
          .setInterpolator(Motion.EASE)
          .start();
    } else {
      image.setScaleX(factor);
      image.setScaleY(factor);
    }

    if (galleryGrid) {
      if (radiusAnim != null) radiusAnim.cancel();
      float targetR = picked ? m.dp(14) : 0f;
      if (moving && Math.abs(imageRadiusPx - targetR) > 0.5f) {
        radiusAnim = ValueAnimator.ofFloat(imageRadiusPx, targetR);
        radiusAnim.setDuration(picked ? 155 : 185);
        radiusAnim.setInterpolator(Motion.EASE);
        radiusAnim.addUpdateListener(
            a -> {
              imageRadiusPx = (float) a.getAnimatedValue();
              image.invalidateOutline();
            });
        radiusAnim.start();
      } else {
        imageRadiusPx = targetR;
        image.invalidateOutline();
      }
    }

    if (highlight != null) highlight.cancel();
    int target = picked ? (tile ? m.blend(m.panel, m.accent, .38f) : m.chip) : m.panel;
    if (moving && fill != target) {
      highlight = ValueAnimator.ofArgb(fill, target);
      highlight.setInterpolator(Motion.EASE);
      highlight.setDuration(145);
      highlight.addUpdateListener(a -> surface.setColor(fill = (int) a.getAnimatedValue()));
      highlight.start();
    } else {
      surface.setColor(fill = target);
    }
  }

  void setGalleryCorners(boolean insideAlbum, boolean tl, boolean tr, boolean br, boolean bl) {
    boolean changed =
        galleryGrid != insideAlbum
            || cornerTL != tl
            || cornerTR != tr
            || cornerBR != br
            || cornerBL != bl;
    galleryGrid = insideAlbum;
    cornerTL = tl;
    cornerTR = tr;
    cornerBR = br;
    cornerBL = bl;
    if (insideAlbum) {
      desc.setVisibility(custom ? VISIBLE : GONE);
      iconGap.setVisibility(desc.getVisibility());
      surface.setCornerRadius(0);
      rippleMask.setCornerRadius(0);
      if (!checked) imageRadiusPx = 0f;
    } else if (tile) {
      desc.setVisibility(VISIBLE);
      iconGap.setVisibility(VISIBLE);
      surface.setCornerRadius(m.dp(baseRadiusDp));
      rippleMask.setCornerRadius(m.dp(baseRadiusDp));
    }
    if (changed) {
      invalidateOutline();
      image.invalidateOutline();
    }
  }
}
