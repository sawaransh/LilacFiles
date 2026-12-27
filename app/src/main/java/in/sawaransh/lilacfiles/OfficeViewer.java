package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.DocumentActivity.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.graphics.Color;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.io.*;

final class OfficeViewer {
  private final DocumentActivity a;
  private final FrameLayout stage;
  private final ProgressBar progress;
  private final TextView message;
  private OfficeLayout layout;
  private WebView web;
  private TextView title;
  private ImageButton previous, next;
  private int index;
  private boolean loading, closed;

  OfficeViewer(DocumentActivity a) {
    this.a = a;
    stage = a.add(a.root, new FrameLayout(a), MATCH, 0, 1);
    stage.setBackgroundColor(a.panel);
    message = new TextView(a);
    message.setGravity(Gravity.CENTER);
    message.setTextColor(a.fg);
    message.setPadding(a.dp(24), 0, a.dp(24), 0);
    stage.addView(message);
    progress = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
    progress.setIndeterminate(true);
    progress.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(a.accent));
    stage.addView(progress, new FrameLayout.LayoutParams(MATCH, a.dp(4), Gravity.TOP));
  }

  void open() {
    a.io.execute(
        () -> {
          try (InputStream in =
              a.uri == null
                  ? new FileInputStream(a.file)
                  : a.getContentResolver().openInputStream(a.uri)) {
            layout = new OfficeLayout(a.getCacheDir(), in);
            a.post(this::ready);
          } catch (Exception | OutOfMemoryError e) {
            a.post(this::failed);
          }
        });
  }

  private void ready() {
    if (closed) return;
    try {
      web = new WebView(a);
      WebSettings settings = web.getSettings();
      settings.setJavaScriptEnabled(false);
      settings.setAllowContentAccess(false);
      settings.setAllowFileAccess(false);
      settings.setBlockNetworkLoads(true);
      settings.setBuiltInZoomControls(true);
      settings.setDisplayZoomControls(false);
      settings.setUseWideViewPort(true);
      settings.setLoadWithOverviewMode(true);
      settings.setTextZoom(100);
      web.setBackgroundColor(Color.WHITE);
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
            }
          });
      stage.addView(web, 0, new FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER));
      if (layout.slideAspect() > 0) {
        stage.setBackgroundColor(a.bg);
        stage.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> fitSlide());
        fitSlide();
      }
      message.setVisibility(View.GONE);
      if (layout.titles.size() > 1) {
        LinearLayout bar = a.row();
        previous = a.button(bar, ic_chevron_left, "Previous section", () -> show(index - 1));
        title = a.text(bar, "", 15, a.accent);
        title.setGravity(Gravity.CENTER);
        title.setSingleLine();
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        next = a.button(bar, ic_chevron_right, "Next section", () -> show(index + 1));
        Motion.enter(bar, 0, a.dp(10));
      }
      show(0);
    } catch (RuntimeException e) {
      failed();
    }
  }

  private void fitSlide() {
    if (closed || stage.getWidth() == 0 || stage.getHeight() == 0) return;
    float aspect = layout.slideAspect();
    int width = Math.min(stage.getWidth(), Math.round(stage.getHeight() * aspect));
    int height = Math.min(stage.getHeight(), Math.round(width / aspect));
    FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) web.getLayoutParams();
    if (params.width == width && params.height == height) return;
    params.width = width;
    params.height = height;
    web.setLayoutParams(params);
  }

  private void controls() {
    if (title == null) return;
    title.setText(
        layout.titles.get(index) + "   ·   " + (index + 1) + " / " + layout.titles.size());
    previous.setEnabled(!loading && index > 0);
    next.setEnabled(!loading && index + 1 < layout.titles.size());
    previous.setAlpha(index > 0 ? 1f : .35f);
    next.setAlpha(index + 1 < layout.titles.size() ? 1f : .35f);
  }

  private void show(int target) {
    if (loading || closed || target < 0 || target >= layout.titles.size()) return;
    loading = true;
    progress.setVisibility(View.VISIBLE);
    controls();
    a.io.execute(
        () -> {
          try {
            String page = layout.render(target);
            a.post(
                () -> {
                  if (closed) return;
                  int direction = Integer.compare(target, index);
                  index = target;
                  message.setVisibility(View.GONE);
                  web.setVisibility(View.VISIBLE);
                  web.loadDataWithBaseURL(null, page, "text/html", "UTF-8", null);
                  Motion.enter(web, direction * a.dp(20), 0);
                });
          } catch (Exception | OutOfMemoryError e) {
            a.post(
                () -> {
                  index = target;
                  failed();
                });
          }
        });
  }

  private void failed() {
    if (closed) return;
    loading = false;
    controls();
    progress.setVisibility(View.GONE);
    if (web != null) web.setVisibility(View.GONE);
    message.setText(
        "Unable to render this document or section. Use Open with to try another viewer.");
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
