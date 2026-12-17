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
  boolean visible = true, closing;
  final Runnable hideNotice;
  static final int WHITE = 0xffffffff, SOFT = 0xffdedbe9;

  MediaStage(Main m, File f, ImageView from) {
    super(m, android.R.style.Theme_Material_NoActionBar);
    this.m = m;
    file = original = f;
    source = from;
    Window w = getWindow();
    w.setWindowAnimations(0);
    w.setDecorFitsSystemWindows(false);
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
    m.touch(title, 0xee1e2026, 22, this::information);
    m.gap(top, 8);
    topButton(ic_tag_outline, "Tags", this::tag);
    m.gap(top, 5);
    ImageView more = topButton(ic_more_vert, "File actions", () -> {});
    more.setOnClickListener(this::fileActions);
    notice = m.one("Loading…", 15, WHITE, true);
    m.pad(notice, 19, 12);
    notice.setBackground(m.shape(0xdb24232e, 25));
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
          bottom.setBackground(
              new GradientDrawable(
                  GradientDrawable.Orientation.BOTTOM_TOP, new int[] {0xee121218, 0x60121218, 0}));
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
    button.setBackground(m.shape(0xee1e2026, 22));
    return button;
  }

  void tag() {
    String key = "tag:" + file;
    EditText field = new EditText(m);
    field.setText(m.prefs.getString(key, ""));
    field.setSingleLine();
    field.setHint("Tag name");
    field.setPadding(m.dp(22), m.dp(16), m.dp(22), m.dp(16));
    new android.app.AlertDialog.Builder(
            m,
            m.dark
                ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert)
        .setTitle("File tag")
        .setView(field)
        .setNegativeButton("Cancel", null)
        .setPositiveButton(
            "Save",
            (d, i) -> {
              String value = field.getText().toString().trim();
              m.prefs.edit().putString(key, value).apply();
              notifyUser(value.isEmpty() ? "Tag removed" : "Tag saved");
            })
        .show();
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
    base.setBackgroundColor(0xcc121218);
    base.setGravity(Gravity.CENTER);
    m.pad(base, 0, 7);
    LinearLayout bar = m.put(base, m.row(), WRAP, 60, 0);
    m.pad(bar, 6, 0);
    bar.setBackground(m.shape(0xff084987, 31));
    bar.setElevation(m.dp(5));
    icon(bar, ic_share, "Share", () -> m.external(file, true));
    icon(bar, ic_lock_fill, "Copy to Secure", () -> m.secure.copy(file));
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
            "Edit a copy",
            () -> {
              try {
                android.net.Uri uri = Reader.grant(m, file);
                android.content.Intent intent =
                    new android.content.Intent(android.content.Intent.ACTION_EDIT)
                        .setDataAndType(uri, Reader.mime(file))
                        .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
                m.startActivity(android.content.Intent.createChooser(intent, "Edit a copy"));
              } catch (Exception e) {
                m.toast("No compatible editor available");
              }
            });
    edit.setBackground(m.shape(0xff533e5b, 19));
    edit.setColorFilter(0xffffdafa);
    edit.getLayoutParams().height = m.dp(54);
    edit.getLayoutParams().width = m.dp(54);
  }

  void fileActions(View anchor) {
    if (menu != null) return;
    if (movie != null) root.removeCallbacks(movie.hide);
    menu = new FrameLayout(m);
    menu.setOnClickListener(v -> hideMenu());
    LinearLayout items = m.col();
    m.pad(items, 6, 6);
    ScrollView panel = new ScrollView(m);
    panel.setBackground(m.shape(m.panel, 23));
    panel.setClipToOutline(true);
    panel.setElevation(m.dp(12));
    panel.addView(items);
    int[] pos = new int[2];
    anchor.getLocationInWindow(pos);
    FrameLayout.LayoutParams params =
        new FrameLayout.LayoutParams(
            Math.min(root.getWidth() - m.dp(24), m.dp(236)), WRAP, Gravity.END | Gravity.TOP);
    params.topMargin = pos[1] + anchor.getHeight();
    params.bottomMargin = m.dp(32);
    boolean rtl = anchor.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
    params.setMarginEnd(rtl ? pos[0] : root.getWidth() - pos[0] - anchor.getWidth());
    menu.addView(panel, params);
    root.addView(menu, new FrameLayout.LayoutParams(MATCH, MATCH));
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
          items.removeAllViews();
          m.optionRow(items, ic_close, "Close actions", this::hideMenu);
          m.populateMenu(items, target);
          panel.scrollTo(0, 0);
          Motion.fade(items);
        });
    panel.addOnLayoutChangeListener(
        new View.OnLayoutChangeListener() {
          public void onLayoutChange(
              View v, int l, int t, int r, int b, int a, int c, int d, int e) {
            v.removeOnLayoutChangeListener(this);
            if (!Motion.enabled()) return;
            int w = v.getWidth(), h = v.getHeight(), start = m.dp(42);
            Rect small = new Rect(rtl ? 0 : w - start, 0, rtl ? start : w, start);
            v.setClipBounds(small);
            android.animation.ObjectAnimator reveal =
                android.animation.ObjectAnimator.ofObject(
                    v,
                    "clipBounds",
                    new android.animation.RectEvaluator(),
                    small,
                    new Rect(0, 0, w, h));
            reveal.setInterpolator(Motion.EASE);
            reveal.setDuration(210);
            reveal.start();
          }
        });
  }

  boolean deleting;
  LinearLayout banner;
  TextView bannerText;
  ImageView completion;
  final Runnable collapse = this::collapseBanner;

  void collapseBanner() {
    if (banner == null) return;
    LinearLayout old = banner;
    banner = null;
    old.animate()
        .alpha(0)
        .scaleX(.65f)
        .scaleY(.65f)
        .translationY(-m.dp(40))
        .setDuration(Motion.enabled() ? 185 : 0)
        .withEndAction(() -> root.removeView(old))
        .start();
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
              showBanner();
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

  void showBanner() {
    root.removeCallbacks(collapse);
    if (banner != null) root.removeView(banner);
    banner = m.row();
    banner.setBackground(m.shape(m.chip, 28));
    m.pad(banner, 18, 10);
    banner.setElevation(m.dp(6));
    m.put(banner, m.icon(ic_delete, m.onChip), 24, 24, 0);
    m.gap(banner, 12);
    bannerText = m.put(banner, m.label("Moving to bin…", 15, m.onChip, true), 0, WRAP, 1);
    bannerText.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    completion = m.put(banner, m.icon(ic_check, m.onChip), 24, 24, 0);
    completion.setVisibility(View.INVISIBLE);
    FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP);
    lp.setMargins(m.dp(10), top.getPaddingTop(), m.dp(10), 0);
    root.addView(banner, lp);
    banner.setClickable(true);
    if (Motion.enabled()) {
      banner.setScaleX(.32f);
      banner.setScaleY(.45f);
      banner.setAlpha(0);
      banner.setTranslationY(-m.dp(45));
      banner
          .animate()
          .scaleX(1)
          .scaleY(1)
          .translationY(0)
          .alpha(1)
          .setInterpolator(Motion.EASE)
          .setDuration(285)
          .start();
    }
  }

  void deleted(Deletion task) {
    deleting = false;
    if (task.failures > 0 || !task.removed.contains(file)) {
      bannerText.setText(
          "Move failed · " + (task.reason == null ? "File unavailable" : task.reason));
      root.postDelayed(collapse, 2600);
      return;
    }
    if (photo == null || photo.files.size() < 2) {
      finish();
      return;
    }
    bannerText.setText("Moved to bin\n1 of 1");
    completion.setVisibility(View.VISIBLE);
    Motion.enter(completion, 0, m.dp(8));
    root.postDelayed(collapse, 1600);
    photo.advanceAfterDelete();
  }

  void hideMenu() {
    root.removeView(menu);
    menu = null;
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

  void controls(boolean show) {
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
    root.removeCallbacks(collapse);
    if (photo != null) photo.release();
    if (movie != null) movie.release();
    if (m.dialog == this) m.dialog = null;
    super.onStop();
  }
}
