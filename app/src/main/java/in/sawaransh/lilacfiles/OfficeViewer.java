package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.DocumentActivity.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.io.*;
import java.util.ArrayList;
import java.util.List;

final class OfficeViewer {
  private final DocumentActivity a;
  private final FrameLayout stage;
  private final ProgressBar progress;
  private final TextView message;
  private final boolean dark;
  private LinearLayout findBar;
  private EditText findInput;
  private TextView findCount;
  private OfficeLayout layout;
  private WebView web;
  private HorizontalScrollView tabScroll;
  private LinearLayout tabStrip;
  private final List<TextView> tabPills = new ArrayList<>();
  private TextView counter;
  private ImageButton previous, next, zoomBtn;
  private int index;
  private float lastAspect = -1f;
  private boolean fitSheetOverview;
  private boolean headerActionsAdded;
  private long multiTouchUntil;
  private boolean loading, closed;

  OfficeViewer(DocumentActivity a) {
    this.a = a;
    this.dark = Color.luminance(a.bg) < 0.45f;

    findBar = a.row();
    findBar.setBackgroundColor(a.panel);
    findBar.setVisibility(View.GONE);
    findInput = a.add(findBar, new EditText(a), 0, 44, 1);
    findInput.setSingleLine();
    findInput.setHint("Find in document…");
    findInput.setTextColor(a.fg);
    findInput.setHintTextColor(a.sub);
    findInput.setTextSize(15);
    findInput.setBackground(null);
    findInput.setPadding(a.dp(10), 0, a.dp(8), 0);
    findCount = a.add(findBar, new TextView(a), WRAP, WRAP, 0);
    findCount.setTextColor(a.sub);
    findCount.setTextSize(12.5f);
    findCount.setPadding(a.dp(4), 0, a.dp(6), 0);
    a.button(findBar, ic_arrow_upward, "Previous match", () -> stepFind(false));
    a.button(findBar, ic_arrow_drop_down, "Next match", () -> stepFind(true));
    a.button(findBar, ic_close, "Close find", this::toggleFind);

    findInput.addTextChangedListener(
        new TextWatcher() {
          @Override
          public void beforeTextChanged(CharSequence s, int st, int c, int af) {}

          @Override
          public void onTextChanged(CharSequence s, int st, int b, int c) {}

          @Override
          public void afterTextChanged(Editable s) {
            runFind(s.toString());
          }
        });
    findInput.setOnEditorActionListener(
        (v, act, ev) -> {
          stepFind(true);
          return true;
        });

    stage = a.add(a.root, new FrameLayout(a), MATCH, 0, 1);
    stage.setBackgroundColor(a.bg);
    message = new TextView(a);
    message.setGravity(Gravity.CENTER);
    message.setTextColor(a.fg);
    message.setPadding(a.dp(24), 0, a.dp(24), 0);
    stage.addView(message);
    progress = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
    progress.setIndeterminate(true);
    progress.setIndeterminateTintList(ColorStateList.valueOf(a.accent));
    stage.addView(progress, new FrameLayout.LayoutParams(MATCH, a.dp(4), Gravity.TOP));
  }

  void open() {
    String extHint =
        a.file != null
            ? Disk.ext(a.file)
            : (a.name == null ? "" : Disk.ext(new File(a.name)));
    a.io.execute(
        () -> {
          try (InputStream in =
              a.uri == null
                  ? new FileInputStream(a.file)
                  : a.getContentResolver().openInputStream(a.uri)) {
            layout = new OfficeLayout(a.getCacheDir(), in, extHint, dark);
            a.post(this::ready);
          } catch (Exception | OutOfMemoryError e) {
            a.post(() -> failed(e.getMessage()));
          }
        });
  }

  private void toggleFind() {
    if (web == null) return;
    boolean show = findBar.getVisibility() != View.VISIBLE;
    findBar.setVisibility(show ? View.VISIBLE : View.GONE);
    WindowInsetsController ic = a.getWindow().getInsetsController();
    if (show) {
      findInput.requestFocus();
      findInput.selectAll();
      if (ic != null) ic.show(WindowInsets.Type.ime());
      runFind(findInput.getText().toString());
    } else {
      web.clearMatches();
      findCount.setText("");
      if (ic != null) ic.hide(WindowInsets.Type.ime());
    }
  }

  private void runFind(String q) {
    if (web == null) return;
    String term = q.trim();
    if (term.isEmpty()) {
      web.clearMatches();
      findCount.setText("");
      return;
    }
    web.findAllAsync(term);
  }

  private void stepFind(boolean forward) {
    if (web != null && !findInput.getText().toString().trim().isEmpty()) {
      web.findNext(forward);
    }
  }

  private void resetOrToggleZoom() {
    if (web == null || layout == null || loading) return;
    if (layout.kind(index) == LegacyOffice.KIND_SHEET) {
      // First reset any active pinch zoom; otherwise toggle overview fit vs 100% cells
      boolean zoomedOut = false;
      for (int i = 0; i < 12 && web.zoomOut(); i++) zoomedOut = true;
      if (!zoomedOut) {
        fitSheetOverview = !fitSheetOverview;
        a.note(fitSheetOverview ? "Fit sheet width" : "Actual cell size");
        reloadCurrent();
      }
    } else {
      boolean changed = false;
      for (int i = 0; i < 12 && web.zoomOut(); i++) changed = true;
      if (!changed) reloadCurrent();
    }
  }

  private void addHeaderButtons() {
    if (headerActionsAdded || a.header == null) return;
    headerActionsAdded = true;
    int insertAt = Math.min(2, a.header.getChildCount());

    ImageButton findBtn = makeHeaderButton(ic_search, "Find in document", this::toggleFind);
    a.header.addView(findBtn, insertAt);

    zoomBtn =
        makeHeaderButton(
            ic_crop_free,
            layout.kind(0) == LegacyOffice.KIND_SHEET ? "Toggle fit / 100%" : "Reset zoom",
            this::resetOrToggleZoom);
    a.header.addView(zoomBtn, insertAt + 1);
  }

  private ImageButton makeHeaderButton(int icon, String desc, Runnable run) {
    ImageButton v = new ImageButton(a);
    v.setLayoutParams(new LinearLayout.LayoutParams(a.dp(44), a.dp(44)));
    v.setImageResource(icon);
    v.setColorFilter(a.fg);
    v.setContentDescription(desc);
    v.setTooltipText(desc);
    v.setBackground(new RippleDrawable(ColorStateList.valueOf(a.chip), null, null));
    v.setOnClickListener(x -> run.run());
    return v;
  }

  private float currentStageAspect() {
    int w = stage.getWidth(), h = stage.getHeight();
    if (w <= 0 || h <= 0) {
      android.util.DisplayMetrics dm = a.getResources().getDisplayMetrics();
      w = dm.widthPixels;
      h = Math.max(1, dm.heightPixels - a.dp(120));
    }
    return w / (float) Math.max(1, h);
  }

  private void ready() {
    if (closed) return;
    try {
      addHeaderButtons();
      web = new WebView(a);
      WebSettings settings = web.getSettings();
      settings.setJavaScriptEnabled(false);
      settings.setAllowContentAccess(false);
      settings.setAllowFileAccess(false);
      settings.setBlockNetworkLoads(true);
      settings.setSupportZoom(true);
      settings.setBuiltInZoomControls(true);
      settings.setDisplayZoomControls(false);
      settings.setUseWideViewPort(true);
      settings.setLoadWithOverviewMode(layout.kind(0) == LegacyOffice.KIND_SLIDE);
      settings.setTextZoom(100);
      web.setBackgroundColor(a.bg);
      web.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
      web.setFindListener(
          (activeMatchOrdinal, numberOfMatches, isDoneCounting) -> {
            if (!isDoneCounting) return;
            if (numberOfMatches == 0) findCount.setText("0");
            else findCount.setText((activeMatchOrdinal + 1) + "/" + numberOfMatches);
          });
      web.setWebViewClient(
          new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
              return true;
            }

            @Override
            public void onPageFinished(WebView v, String url) {
              if (closed) return;
              progress.setVisibility(View.GONE);
              loading = false;
              controls();
              Motion.fade(web);
              if (findBar.getVisibility() == View.VISIBLE) {
                String q = findInput.getText().toString().trim();
                if (!q.isEmpty()) web.findAllAsync(q);
              }
            }
          });

      installSlideSwipeDetector();

      // Always MATCH_PARENT x MATCH_PARENT so pinch-to-zoom expands across the entire screen!
      stage.addView(web, 0, new FrameLayout.LayoutParams(MATCH, MATCH));
      stage.addOnLayoutChangeListener(
          (v, l, t, r, b, ol, ot, or, ob) -> {
            if (closed || loading || layout == null) return;
            if (layout.kind(index) != LegacyOffice.KIND_SLIDE) return;
            float aspect = currentStageAspect();
            if (lastAspect > 0 && Math.abs(aspect - lastAspect) > 0.12f) {
              lastAspect = aspect;
              reloadCurrent();
            }
          });

      message.setVisibility(View.GONE);
      if (layout.titles.size() > 1) {
        buildSectionNavigator();
      }
      show(0, true);
    } catch (RuntimeException e) {
      failed(e.getMessage());
    }
  }

  private void installSlideSwipeDetector() {
    GestureDetector swipe =
        new GestureDetector(
            a,
            new GestureDetector.SimpleOnGestureListener() {
              @Override
              public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (closed
                    || loading
                    || e1 == null
                    || e2 == null
                    || layout == null
                    || layout.titles.size() <= 1
                    || layout.kind(index) != LegacyOffice.KIND_SLIDE
                    || SystemClock.uptimeMillis() < multiTouchUntil) return false;
                float dx = e2.getX() - e1.getX();
                float dy = e2.getY() - e1.getY();
                if (Math.abs(dx) > a.dp(72)
                    && Math.abs(dx) > Math.abs(dy) * 1.6f
                    && Math.abs(vx) > a.dp(240)) {
                  if (dx < 0 && !web.canScrollHorizontally(1) && index + 1 < layout.titles.size()) {
                    show(index + 1, false);
                    return true;
                  }
                  if (dx > 0 && !web.canScrollHorizontally(-1) && index > 0) {
                    show(index - 1, false);
                    return true;
                  }
                }
                return false;
              }
            });
    web.setOnTouchListener(
        (v, ev) -> {
          if (ev.getPointerCount() > 1) {
            multiTouchUntil = SystemClock.uptimeMillis() + 400;
          }
          swipe.onTouchEvent(ev);
          // Return false so Chromium's native pinch-zoom, kinetic pan, and text selection run natively!
          return false;
        });
  }

  private void buildSectionNavigator() {
    LinearLayout nav = a.add(a.root, new LinearLayout(a), MATCH, WRAP, 0);
    nav.setOrientation(LinearLayout.HORIZONTAL);
    nav.setGravity(Gravity.CENTER_VERTICAL);
    nav.setBackgroundColor(a.panel);
    nav.setPadding(a.dp(6), a.dp(6), a.dp(6), a.dp(6));

    previous = a.button(nav, ic_chevron_left, "Previous", () -> show(index - 1, false));

    tabScroll = new HorizontalScrollView(a);
    tabScroll.setHorizontalScrollBarEnabled(false);
    tabScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
    nav.addView(tabScroll, new LinearLayout.LayoutParams(0, WRAP, 1));

    tabStrip = new LinearLayout(a);
    tabStrip.setOrientation(LinearLayout.HORIZONTAL);
    tabStrip.setGravity(Gravity.CENTER_VERTICAL);
    tabStrip.setPadding(a.dp(4), 0, a.dp(4), 0);
    tabScroll.addView(tabStrip);

    tabPills.clear();
    boolean compactSlides =
        layout.kind(0) == LegacyOffice.KIND_SLIDE && layout.titles.size() > 8;
    for (int i = 0; i < layout.titles.size(); i++) {
      final int target = i;
      String rawTitle = layout.titles.get(i);
      String labelText =
          compactSlides && rawTitle.equals("Slide " + (i + 1)) ? String.valueOf(i + 1) : rawTitle;
      TextView pill = new TextView(a);
      pill.setText(labelText);
      pill.setSingleLine();
      pill.setEllipsize(TextUtils.TruncateAt.END);
      pill.setMaxWidth(a.dp(150));
      pill.setMinWidth(a.dp(36));
      pill.setGravity(Gravity.CENTER);
      pill.setTextSize(13);
      pill.setPadding(a.dp(12), a.dp(7), a.dp(12), a.dp(7));
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
      lp.setMargins(a.dp(3), 0, a.dp(3), 0);
      pill.setLayoutParams(lp);
      pill.setOnClickListener(v -> show(target, false));
      tabStrip.addView(pill);
      tabPills.add(pill);
    }

    counter = a.add(nav, new TextView(a), WRAP, WRAP, 0);
    counter.setTextSize(12);
    counter.setTextColor(a.sub);
    counter.setPadding(a.dp(6), 0, a.dp(2), 0);

    next = a.button(nav, ic_chevron_right, "Next", () -> show(index + 1, false));
    Motion.enter(nav, 0, a.dp(10));
  }

  private void styleTabPill(TextView pill, boolean selected) {
    GradientDrawable shape = new GradientDrawable();
    shape.setCornerRadius(a.dp(16));
    shape.setColor(selected ? a.accent : a.chip);
    pill.setBackground(shape);
    int onAccent = Color.luminance(a.accent) > 0.45f ? 0xFF1A1523 : Color.WHITE;
    pill.setTextColor(selected ? onAccent : a.fg);
    pill.setTypeface(
        Typeface.create(selected ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
  }

  private void controls() {
    if (previous == null || layout == null) return;
    previous.setEnabled(!loading && index > 0);
    next.setEnabled(!loading && index + 1 < layout.titles.size());
    previous.setAlpha(index > 0 ? 1f : .35f);
    next.setAlpha(index + 1 < layout.titles.size() ? 1f : .35f);
    if (counter != null) {
      counter.setText((index + 1) + "/" + layout.titles.size());
    }
    for (int i = 0; i < tabPills.size(); i++) {
      styleTabPill(tabPills.get(i), i == index);
    }
    if (tabScroll != null && index >= 0 && index < tabPills.size()) {
      TextView active = tabPills.get(index);
      tabScroll.post(
          () -> {
            int cx = active.getLeft() + active.getWidth() / 2 - tabScroll.getWidth() / 2;
            tabScroll.smoothScrollTo(Math.max(0, cx), 0);
          });
    }
  }

  private void reloadCurrent() {
    show(index, true);
  }

  private void show(int target, boolean force) {
    if (loading || closed || layout == null || target < 0 || target >= layout.titles.size()) return;
    if (!force && target == index && web.getUrl() != null) return;
    loading = true;
    progress.setVisibility(View.VISIBLE);
    controls();
    final float aspect = lastAspect = currentStageAspect();
    final int k = layout.kind(target);
    web.getSettings()
        .setLoadWithOverviewMode(
            k == LegacyOffice.KIND_SLIDE || (k == LegacyOffice.KIND_SHEET && fitSheetOverview));

    a.io.execute(
        () -> {
          try {
            String page = layout.render(target, aspect, dark);
            a.post(
                () -> {
                  if (closed) return;
                  int direction = force ? 0 : Integer.compare(target, index);
                  index = target;
                  controls();
                  message.setVisibility(View.GONE);
                  web.setVisibility(View.VISIBLE);
                  web.loadDataWithBaseURL(null, page, "text/html", "UTF-8", null);
                  if (direction != 0) Motion.enter(web, direction * a.dp(20), 0);
                });
          } catch (Exception | OutOfMemoryError e) {
            a.post(
                () -> {
                  index = target;
                  failed(e.getMessage());
                });
          }
        });
  }

  private void failed(String detail) {
    if (closed) return;
    loading = false;
    controls();
    progress.setVisibility(View.GONE);
    if (web != null) web.setVisibility(View.GONE);
    String extra = detail == null || detail.isEmpty() ? "" : "\n\n" + detail;
    message.setText(
        "Unable to render this document or section. Use Open with to try another viewer." + extra);
    message.setVisibility(View.VISIBLE);
    Motion.fade(message);
  }

  void close() {
    closed = true;
    if (web != null) {
      stage.removeView(web);
      web.destroy();
    }
    a.io.execute(
        () -> {
          if (layout != null)
            try {
              layout.close();
            } catch (IOException ignored) {
            }
        });
  }
}
