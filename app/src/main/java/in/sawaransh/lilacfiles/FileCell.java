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
  private ValueAnimator highlight;
  private java.util.concurrent.Future<?> thumbnail;
  private int fill;
  private boolean picking, checked, folder;
  File file;
  String details;
  int metadataRevision, listRevision;

  FileCell(Main m, boolean tile, boolean secondary) {
    super(m);
    this.m = m;
    this.tile = tile;
    this.secondary = secondary;
    selectable = m.page != 0 && m.navx.pref("iconSelect", true);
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
    if (tile) {
      if (gallery) m.pad(this, 3, 3);
      FrameLayout top =
          m.put(
              this,
              new FrameLayout(m) {
                @Override
                protected void onMeasure(int width, int height) {
                  if (gallery && MeasureSpec.getSize(width) > 0)
                    height =
                        MeasureSpec.makeMeasureSpec(
                            Math.min(m.dp(220), MeasureSpec.getSize(width)), MeasureSpec.EXACTLY);
                  super.onMeasure(width, height);
                }
              },
              MATCH,
              gallery ? WRAP : 72,
              0);
      top.addView(
          image,
          new FrameLayout.LayoutParams(
              gallery ? MATCH : m.dp(70), gallery ? MATCH : m.dp(70), Gravity.CENTER));
      top.addView(
          mark, new FrameLayout.LayoutParams(m.dp(26), m.dp(26), Gravity.TOP | Gravity.END));
      mark.setBackground(m.shape(m.panel, 13));
    } else m.put(this, image, 48, 48, 0);
    m.gap(this, gallery ? 4 : tile ? 8 : 13);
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
      m.pad(desc, 4, 3);
    }
    if (tile) {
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
    if (selectable && !gallery) {
      image.setOnClickListener(v -> m.toggle(file));
      image.setOnLongClickListener(v -> performLongClick());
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

  FileCell bind(File f) {
    return bind(f, null);
  }

  FileCell bind(File f, HomeIndex.Entry metadata) {
    if (f.equals(file)) {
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
    if (!tile)
      details +=
          "   ·   "
              + DateUtils.formatDateTime(
                  m, modified, DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_ABBREV_MONTH);
    if (thumbnail != null) thumbnail.cancel(false);
    image.animate().cancel();
    image.setAlpha(1f);
    image.setTag(null);
    image.setClipToOutline(false);
    image.setScaleType(ImageView.ScaleType.FIT_CENTER);
    image.setImageResource(
        folder
            ? ic_folder_fill
            : Disk.ext(f).equals("pdf") ? ic_picture_as_pdf_fill : m.symbols[k]);
    image.setColorFilter(folder ? m.accent : m.tints[k]);
    image.setBackground(
        folder ? null : m.shape(m.pastels[k], m.navx.pref("round", true) ? (tile ? 22 : 16) : 1));
    int inset = folder ? 3 : tile ? 16 : 11;
    if (k == 5) {
      image.clearColorFilter();
      image.setBackground(null);
      inset = tile ? 5 : 2;
    }
    m.pad(image, inset, inset);
    updateMetadata();
    if (m.navx.pref("thumb", true) && (k == 0 || k == 1) && m.page != 3)
      thumbnail = m.thumb(image, f, k == 1, modified, length);
    if (selectable && m.page == 1) {
      if (!tile || m.navx.dual()) m.navx.drag(image, f);
      setOnDragListener(null);
      if (folder) m.navx.drop(this, f);
    }
    picking = !m.selecting; // Force a complete reset when a recycled view changes files.
    updateSelection(false);
    return this;
  }

  void updateMetadata() {
    metadataRevision = m.organize.revision;
    if (folder) m.organize.styleImage(image, m.prefs.getInt("style:" + file, 0), tile);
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
    if (selectable && !(tile && m.gallery())) image.setContentDescription(action);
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
}
