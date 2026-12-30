package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.Dialog;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.Collections;

final class MediaStage extends Dialog {
  final Main m;
  final FrameLayout root;
  final LinearLayout top, bottom, info;
  final TextView title, details, notice;
  ImageView heart;
  final ImageView source;
  final File original;
  File file;
  PhotoSurface photo;
  Movie movie;
  FrameLayout menu;
  View sidePanel;
  ScrollView videoOptions;
  android.animation.Animator menuReveal;
  boolean visible = true, closing;
  final Runnable hideNotice;
  static final int WHITE = 0xffffffff;
  final boolean oled;

  int tone(int normal, int neutral) {
    return oled ? neutral : normal;
  }

  MediaStage(Main m, File f, ImageView from) {
    super(m, android.R.style.Theme_Material_NoActionBar);
    this.m = m;
    oled = m.amoled();
    file = original = f;
    source = from;
    Window w = getWindow();
    w.setWindowAnimations(0);
    w.setDecorFitsSystemWindows(false);
    w.setNavigationBarContrastEnforced(false);
    w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
    w.setLayout(MATCH, MATCH);
    w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
    root = new FrameLayout(m);
    root.setBackgroundColor(m.navx.pref("wideMedia", true) ? Color.BLACK : m.bg);
    top = m.row();
    bottom = m.col();
    info = m.col();
    topButton(ic_arrow_back, "Back", this::back);
    m.gap(top, 6);
    LinearLayout heading = m.put(top, m.row(), 0, 40, 1);
    title = m.put(heading, m.one(f.getName(), 14, WHITE, true), WRAP, 40, 0);
    title.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
    m.pad(title, 11, 0);
    m.touch(title, tone(0xee1e2026, 0xf51b1b1b), 22, this::information);
    m.gap(top, 8);
    int kind = Disk.fileKind(f);
    if (kind == 1) {
      topButton(ic_settings, "Video settings", () -> VideoSettings.show(this));
      m.gap(top, 5);
    }
    topButton(ic_tag_outline, "Tags", this::tag);
    m.gap(top, 5);
    ImageView more = topButton(ic_more_vert, "File actions", () -> {});
    more.setOnClickListener(this::fileActions);
    notice = m.one("Loading…", 15, WHITE, true);
    m.pad(notice, 19, 12);
    notice.setBackground(m.shape(tone(0xdb24232e, 0xe6212121), 25));
    hideNotice = () -> notice.setVisibility(View.GONE);
    info.setBackground(m.shape(m.panel, 28));
    m.pad(info, 20, 12);
    LinearLayout h = m.add(info, m.row());
    m.put(h, m.one("File information", 19, m.fg, true), 0, WRAP, 1);
    m.button(h, ic_close, "Close information", this::back);
    details = m.add(info, m.label("", 15, m.fg, false));
    details.setLineSpacing(m.dp(4), 1);
    details.setMaxLines(7);
    details.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
    m.gap(info, 14);
    LinearLayout actions = m.add(info, m.row());
    m.put(
        actions,
        m.pill(ic_content_copy, "Copy", m.raised, m.onChip, () -> transfer(false)),
        0,
        WRAP,
        1);
    m.gap(actions, 8);
    m.put(
        actions,
        m.pill(ic_drive_file_move, "Move", m.chip, m.onChip, () -> transfer(true)),
        0,
        WRAP,
        1);
    info.setVisibility(View.GONE);
    info.setClickable(true);
    root.addView(notice, new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER));
    if (Disk.fileKind(f) == 1) {
      // Keep transient feedback above the transport, even when the controls auto-hide.
      notice.addOnLayoutChangeListener(
          (v, l, t, r, b, oldL, oldT, oldR, oldB) -> v.setTranslationY(-m.dp(36) - (b - t) / 2f));
    }
    root.addView(top, new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP));
    root.addView(bottom, new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM));
    root.addView(
        info,
        new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
    root.setOnApplyWindowInsetsListener(
        (v, i) -> {
          Insets a =
              i.getInsetsIgnoringVisibility(
                  WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
          top.setPadding(a.left + m.dp(6), a.top + m.dp(4), a.right + m.dp(6), m.dp(32));
          bottom.setPadding(a.left, 0, a.right, a.bottom);
          FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) info.getLayoutParams();
          lp.setMargins(a.left + m.dp(10), a.top, a.right + m.dp(10), a.bottom + m.dp(10));
          info.setLayoutParams(lp);
          return i;
        });
    setContentView(root);
  }

  void launch() {
    m.close();
    m.dialog = this;
    show();
    getWindow()
        .getInsetsController()
        .setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
    if (android.os.Build.VERSION.SDK_INT >= 33)
      getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0, this::back);
    if (Disk.kind(file) == 0) photo = new PhotoSurface(this);
    else movie = new Movie(this);
    root.post(
        () -> {
          if (visible) {
            Motion.enter(top, 0, -top.getHeight());
            Motion.enter(bottom, 0, bottom.getHeight());
          }
        });
  }

  ImageView topButton(int id, String text, Runnable run) {
    ImageView button = icon(top, id, text, run);
    button.getLayoutParams().width = m.dp(40);
    button.getLayoutParams().height = m.dp(40);
    m.pad(button, 9, 9);
    button.setBackground(m.shape(tone(0xee1e2026, 0xf51b1b1b), 22));
    return button;
  }

  void tag() {
    m.organize.media(file);
  }

  void updateHeart() {
    if (heart == null) return;
    boolean favorite = m.stars().contains(file.getPath());
    heart.setImageResource(favorite ? ic_favorite_fill : ic_heart_outline);
    heart.setContentDescription(favorite ? "Remove star" : "Star");
    heart.setTooltipText(heart.getContentDescription());
  }

  void actions() {
    LinearLayout base = m.add(bottom, m.row());
    base.setGravity(Gravity.CENTER);
    m.pad(base, 0, 7);
    LinearLayout bar = m.put(base, m.row(), WRAP, 60, 0);
    m.pad(bar, 6, 0);
    bar.setBackground(m.shape(tone(0xff084987, 0xff262626), 31));
    bar.setElevation(m.dp(5));
    icon(bar, ic_share, "Share", () -> m.external(file, true));
    icon(bar, ic_lock_fill, "Move to Secure", () -> m.secure.move(java.util.List.of(file)));
    heart =
        icon(
            bar,
            ic_heart_outline,
            "Star",
            () -> {
              m.star(Collections.singletonList(file));
              updateHeart();
            });
    updateHeart();
    icon(bar, ic_delete, "Move to bin", this::confirmDelete);
    m.gap(base, 9);
    ImageView edit =
        icon(
            base,
            ic_brush,
            "Edit",
            () -> {
              int k = Disk.fileKind(file);
              if (k == 0) {
                PhotoEditor.open(m, file);
              } else if (k == 1) {
                if (movie != null) movie.video.pause();
                VideoEditor.open(m, file);
              } else {
                MediaEditors.show(this);
              }
            });
    edit.setBackground(m.shape(tone(0xff533e5b, 0xff383838), 19));
    edit.setColorFilter(tone(0xffffdafa, 0xffeeeeee));
    edit.getLayoutParams().height = m.dp(54);
    edit.getLayoutParams().width = m.dp(54);
  }

  LinearLayout actionPanel(String heading, String closeLabel) {
    if (movie != null) root.removeCallbacks(movie.hide);
    hideNotice.run();
    FrameLayout overlay = new FrameLayout(m);
    menu = overlay;
    overlay.setBackgroundColor(0x78000000);
    overlay.setOnClickListener(v -> hideMenu());
    LinearLayout panel = m.col();
    panel.setClickable(true);
    panel.setBackground(m.shape(m.bg, 28));
    panel.setClipToOutline(true);
    m.pad(panel, 14, 10);
    LinearLayout title = m.add(panel, m.row());
    m.pad(title, 8, 0);
    m.put(title, m.label(heading, 20, m.fg, true), 0, WRAP, 1);
    m.button(title, ic_close, closeLabel, this::hideMenu);
    ScrollView scroll = m.add(panel, new ScrollView(m));
    LinearLayout body = m.col();
    scroll.addView(body);
    if (SideSheet.landscape(m)) {
      sidePanel = panel;
      SideSheet.attach(m, overlay, panel, m.panel);
      // The viewer keeps white system icons over its dark canvas, even in the light theme.
      if (!m.dark) {
        GradientDrawable statusShade =
            new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM, new int[] {0xa8000000, 0x8c000000, 0});
        overlay.setOnApplyWindowInsetsListener(
            (v, insets) -> {
              int top = insets.getInsets(WindowInsets.Type.statusBars()).top;
              statusShade.setSize(MATCH, top == 0 ? 0 : top + m.dp(8));
              v.setForeground(statusShade);
              v.setForegroundGravity(Gravity.TOP | Gravity.FILL_HORIZONTAL);
              return insets;
            });
      }
      root.addView(overlay, new FrameLayout.LayoutParams(MATCH, MATCH));
      overlay.requestApplyInsets();
      return body;
    }
    FrameLayout.LayoutParams params =
        new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
    overlay.addView(panel, params);
    overlay.setOnApplyWindowInsetsListener(
        (v, i) -> {
          Insets bars =
              i.getInsetsIgnoringVisibility(
                  WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
          int gap = m.dp(12);
          int width = m.getWindowManager().getCurrentWindowMetrics().getBounds().width();
          int extra = Math.max(0, (width - bars.left - bars.right - m.dp(480)) / 2);
          v.setPadding(
              bars.left + gap + extra, bars.top + gap, bars.right + gap + extra, bars.bottom + gap);
          return i;
        });
    root.addView(overlay, new FrameLayout.LayoutParams(MATCH, MATCH));
    overlay.requestApplyInsets();
    Motion.enter(panel, 0, m.dp(22));
    return body;
  }

  void fileActions(View anchor) {
    if (menu != null) return;
    if (SideSheet.landscape(m)) {
      LinearLayout items = actionPanel("File actions", "Close actions");
      fileItems(items, (ScrollView) items.getParent(), true);
      return;
    }
    if (movie != null) root.removeCallbacks(movie.hide);
    menu = new FrameLayout(m);
    menu.setOnClickListener(v -> hideMenu());
    LinearLayout items = m.col();
    m.pad(items, 6, 6);
    ScrollView panel = new ScrollView(m);
    panel.setBackground(m.shape(m.panel, 23));
    panel.setClipToOutline(true);
    panel.setElevation(m.dp(12));
    panel.setScrollbarFadingEnabled(false);
    panel.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
    panel.setVerticalFadingEdgeEnabled(true);
    panel.setFadingEdgeLength(m.dp(24));
    panel.addView(items);
    int[] pos = new int[2];
    anchor.getLocationInWindow(pos);
    FrameLayout.LayoutParams params =
        new FrameLayout.LayoutParams(
            Math.min(root.getWidth() - m.dp(24), m.dp(236)), WRAP, Gravity.END | Gravity.TOP);
    params.topMargin = pos[1] + anchor.getHeight();
    params.bottomMargin =
        Math.max(
            m.dp(32), (bottom.getVisibility() == View.VISIBLE ? bottom.getHeight() : 0) + m.dp(12));
    boolean rtl = anchor.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
    params.setMarginEnd(rtl ? pos[0] : root.getWidth() - pos[0] - anchor.getWidth());
    menu.addView(panel, params);
    root.addView(menu, new FrameLayout.LayoutParams(MATCH, MATCH));
    fileItems(items, panel, false);
    Motion.animatePopupOpen(
        panel,
        m.dp(42),
        m.dp(23),
        false,
        rtl,
        anim -> menuReveal = anim);
  }

  void fileItems(LinearLayout items, ScrollView panel, boolean hasHeader) {
    File target = file;
    if (movie != null) {
      m.option(items, ic_rotate_right, "Rotate playback", () -> {});
      items
          .getChildAt(0)
          .setOnClickListener(
              v -> {
                hideMenu();
                movie.rotate();
              });
    }
    if (photo != null) m.option(items, ic_rotate_right, "Rotate", photo::rotate);
    if (photo != null)
      items
          .getChildAt(0)
          .setOnClickListener(
              v -> {
                hideMenu();
                photo.rotate();
              });
    m.option(items, ic_info, "File information", () -> {});
    items
        .getChildAt(items.getChildCount() - 1)
        .setOnClickListener(
            v -> {
              hideMenu();
              information();
            });
    m.option(items, ic_edit, "Rename", () -> m.renameFile(target));
    m.option(
        items,
        ic_content_copy,
        "Copy to…",
        () -> m.chooseDestination(Collections.singletonList(target), false));
    m.option(
        items,
        ic_drive_file_move,
        "Move to…",
        () -> m.chooseDestination(Collections.singletonList(target), true));
    m.optionRow(
        items,
        ic_delete,
        "Move to bin",
        () -> {
          hideMenu();
          confirmDelete();
        });
    m.optionRow(
        items,
        ic_more_horiz,
        "All file actions",
        () -> {
          int oldH = panel.getHeight();
          if (menuReveal != null) {
            menuReveal.cancel();
            menuReveal = null;
          }
          panel.setClipBounds(null);
          panel.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
          items.removeAllViews();
          if (!hasHeader) m.optionRow(items, ic_close, "Close actions", this::hideMenu);
          m.populateMenu(items, target);
          panel.scrollTo(0, 0);
          if (hasHeader) Motion.fade(items);
          else Motion.animatePopupExpand(panel, items, oldH, m.dp(23), false, anim -> menuReveal = anim);
        });
  }

  boolean deleting;

  private Runnable cancelRotation;

  void confirmRotation(PhotoSurface.Picture picture, int steps) {
    if (closing || menu != null || deleting) return;
    menu = new FrameLayout(m);
    menu.setOnClickListener(v -> hideMenu());
    cancelRotation = () -> photo.undoTwist(steps);
    LinearLayout panel = m.col();
    panel.setClickable(true);
    panel.setBackground(m.shape(m.panel, 26));
    m.pad(panel, 18, 16);
    TextView title = m.add(panel, m.label("Save rotation to original?", 17, m.fg, true));
    if ("image/png".equals(picture.type))
      m.add(panel, m.label("PNG metadata may be removed.", 13, m.sub, false));
    m.gap(panel, 12);
    LinearLayout actions = m.add(panel, m.row());
    m.put(actions, m.pill(0, "Cancel", m.raised, m.fg, this::hideMenu), 0, WRAP, 1);
    m.gap(actions, 8);
    m.put(actions, m.pill(0, "Save", m.accent, m.onAccent, () -> {
      if (photo.saving || closing) return;
      cancelRotation = null;
      title.setText("Saving rotation…");
      actions.setVisibility(View.GONE);
      menu.setOnClickListener(null);
      photo.saveRotation(picture, this::hideMenu);
    }), 0, WRAP, 1);
    FrameLayout.LayoutParams layout = new FrameLayout.LayoutParams(
        Math.min(m.dp(360), root.getWidth() - m.dp(24)), WRAP, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
    layout.bottomMargin = m.dp(16) + bottom.getPaddingBottom();
    menu.addView(panel, layout);
    root.addView(menu, new FrameLayout.LayoutParams(MATCH, MATCH));
    Motion.enter(panel, 0, m.dp(12));
  }

  void confirmDelete() {
    if (m.busy
        || deleting
        || menu != null
        || closing
        || photo != null && (!photo.ready() || photo.waiting != null)) return;
    File target = file;
    menu = new FrameLayout(m);
    menu.setBackgroundColor(0x85000000);
    menu.setOnClickListener(v -> hideMenu());
    LinearLayout panel = m.col();
    panel.setClickable(true);
    panel.setBackground(m.shape(m.panel, 28));
    m.pad(panel, 22, 22);
    m.add(panel, m.label("Move to bin?", 21, m.fg, true));
    m.gap(panel, 10);
    m.add(panel, m.one(target.getName(), 14, m.sub, false));
    m.gap(panel, 20);
    LinearLayout actions = m.add(panel, m.row());
    m.put(actions, m.pill(0, "Cancel", m.raised, m.fg, this::hideMenu), 0, WRAP, 1);
    m.gap(actions, 8);
    LinearLayout yes =
        m.pill(
            0,
            "Move to bin",
            m.accent,
            m.onAccent,
            () -> {
              hideMenu();
              if (m.busy || !target.equals(file) || closing) return;
              deleting = true;
              if (photo != null) {
                photo.pending = 0;
                if (photo.motion != null) photo.motion.cancel();
                photo.reset();
              }

              m.startDeletion(Collections.singletonList(target), false, false);
            });
    yes.setContentDescription("Confirm move");
    m.put(actions, yes, 0, WRAP, 1);
    menu.addView(
        panel,
        new FrameLayout.LayoutParams(
            Math.min(m.dp(350), Math.max(m.dp(240), root.getWidth() - m.dp(32))),
            WRAP,
            Gravity.CENTER));
    root.addView(menu, new FrameLayout.LayoutParams(MATCH, MATCH));
    Motion.enter(panel, 0, m.dp(12));
  }

  void deleted(Deletion task) {
    deleting = false;
    if (task.failures > 0 || !task.removed.contains(file)) return;
    if (photo == null || photo.files.size() < 2) finish();
    else photo.advanceAfterDelete();
  }

  void hideMenu() {
    if (cancelRotation != null) {
      cancelRotation.run();
      cancelRotation = null;
    }
    if (menuReveal != null) {
      menuReveal.cancel();
      menuReveal = null;
    }
    videoOptions = null;
    FrameLayout closingMenu = menu;
    menu = null;
    if (sidePanel != null) {
      View panel = sidePanel;
      sidePanel = null;
      closingMenu.setOnClickListener(null);
      closingMenu.animate().alpha(0).setDuration(180).start();
      SideSheet.exit(panel, () -> root.removeView(closingMenu));
    } else root.removeView(closingMenu);
    if (movie != null) movie.scheduleHide();
  }

  void transfer(boolean move) {
    m.close();
    m.chooseDestination(Collections.singletonList(file), move);
  }

  ImageView icon(LinearLayout bar, int id, String label, Runnable action) {
    ImageView v = m.button(bar, id, label, action);
    v.setColorFilter(WHITE);
    return v;
  }

  void update(File f, String summary, String format) {
    file = f;
    title.setText(f.getName());
    title.setContentDescription(f.getName() + ", " + summary);
    updateHeart();
    details.setText(
        f.getName()
            + "\n"
            + format
            + "  ·  "
            + m.size(f.length())
            + "\n"
            + java.text.DateFormat.getDateTimeInstance()
                .format(new java.util.Date(f.lastModified()))
            + "\n"
            + f.getParent());
    hideNotice.run();
  }

  void notifyUser(String s) {
    notice.removeCallbacks(hideNotice);
    notice.setText(s);
    notice.setVisibility(View.VISIBLE);
    notice.postDelayed(hideNotice, 950);
  }

  void information() {
    if (details.length() == 0) return;
    controls(false);
    info.setVisibility(View.VISIBLE);
    info.post(() -> Motion.enter(info, 0, info.getHeight()));
  }

  void toggle() {
    if (info.getVisibility() == View.VISIBLE) back();
    else controls(!visible);
  }

  private final java.util.Map<View, Integer> pipChrome = new java.util.HashMap<>();

  void pipMode(boolean pinned) {
    if (movie == null) return;
    movie.video.mode(pinned);
    if (pinned) {
      root.removeCallbacks(movie.hide);
      for (int i = 0; i < root.getChildCount(); i++) {
        View child = root.getChildAt(i);
        if (child == movie.video) continue;
        pipChrome.put(child, child.getVisibility());
        child.setVisibility(View.GONE);
      }
    } else {
      pipChrome.forEach(View::setVisibility);
      pipChrome.clear();
      controls(visible);
    }
  }

  void controls(boolean show) {
    if (m.isInPictureInPictureMode()) return;
    visible = show;
    WindowInsetsController bars = getWindow().getInsetsController();
    if (show) bars.show(WindowInsets.Type.systemBars());
    else bars.hide(WindowInsets.Type.systemBars());
    for (View v : new View[] {top, bottom}) {
      v.animate().cancel();
      v.animate()
          .translationY(show ? 0 : v == top ? -v.getHeight() : v.getHeight())
          .setDuration(210)
          .setInterpolator(Motion.EASE)
          .start();
    }
    if (movie != null) {
      movie.transport.setVisibility(show ? View.VISIBLE : View.GONE);
      movie.scheduleHide();
    }
  }

  @Override
  public void onBackPressed() {
    back();
  }

  void back() {
    if (photo != null && photo.saving) return;
    if (menu != null) {
      hideMenu();
      return;
    }
    if (info.getVisibility() == View.VISIBLE) {
      info.animate()
          .translationY(info.getHeight() + m.dp(64))
          .setDuration(175)
          .setInterpolator(Motion.EASE)
          .withEndAction(() -> info.setVisibility(View.GONE))
          .start();
      controls(true);
      return;
    }
    if (closing) return;
    closing = true;
    if (photo != null) photo.exit();
    else {
      controls(false);
      root.postDelayed(this::finish, Motion.enabled() ? 185 : 0);
    }
  }

  void finish() {
    if (m.dialog == this) m.close();
  }

  void failed(File f) {
    if (m.dialog != this) return;
    LinearLayout box = m.sheet("Preview unavailable");
    m.hint(box, "Try opening this file with another app.");
    m.viewers.external(box, f);
  }

  @Override
  protected void onStop() {

    if (photo != null) {
      photo.release();
      if (photo.changed && !m.isFinishing() && !m.isDestroyed()) m.refreshFiles();
    }
    if (movie != null) movie.release();
    if (m.dialog == this) m.dialog = null;
    super.onStop();
  }
}
