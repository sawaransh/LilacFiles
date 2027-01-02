package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import java.util.*;

final class Preferences {
  final Main m;
  LinearLayout box;
  ScrollView sc;
  Dialog owner;
  int screen = -1;
  boolean refreshOnClose;
  final int[] scrollPositions = new int[36];
  int viewerType;

  final Feedback feedback;

  Preferences(Main m) {
    feedback = new Feedback(m);
    this.m = m;
  }

  private String appTitle() {
    try {
      return "Lilac Files "
          + m.getPackageManager().getPackageInfo(m.getPackageName(), 0).versionName;
    } catch (android.content.pm.PackageManager.NameNotFoundException e) {
      return "Lilac Files";
    }
  }

  SidePanel panel;

  private LinearLayout settingsScreen(boolean landscape) {
    m.close();
    ScrollView content = new ScrollView(m);
    FrameLayout host = new FrameLayout(m);
    host.setBackgroundColor(m.bg);
    host.addView(content, new FrameLayout.LayoutParams(MATCH, MATCH));
    if (landscape) {
      panel = new SidePanel(m);
      panel.settings = true;
      panel.attach(host, content, null);
      panel.bind();
    }
    LinearLayout body = m.col();
    content.addView(body);
    content.setAccessibilityPaneTitle("Settings");
    content.setOnApplyWindowInsetsListener(
        (v, insets) -> {
          Insets safe =
              insets.getInsets(
                  WindowInsets.Type.systemBars()
                      | WindowInsets.Type.displayCutout()
                      | WindowInsets.Type.ime());
          boolean rtl = v.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
          int pad = m.dp(m.side.contentWidth() > 760 ? 32 : 18);
          v.setPadding(
              pad + (landscape && m.side.wide() && !rtl ? 0 : safe.left),
              safe.top + m.dp(6),
              pad + (landscape && m.side.wide() && rtl ? 0 : safe.right),
              safe.bottom + m.dp(16));
          return insets;
        });
    Dialog dialog =
        new Dialog(m, android.R.style.Theme_Material_Light_NoActionBar) {
          @Override
          public void cancel() {
            if (!Motion.enabled() || !content.isLaidOut()) {
              super.cancel();
              return;
            }
            content
                .animate()
                .translationY(landscape ? 0 : content.getHeight())
                .translationX(
                    !landscape
                        ? 0
                        : content.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL
                            ? -content.getWidth()
                            : content.getWidth())
                .setDuration(190)
                .setInterpolator(Motion.EASE)
                .withEndAction(
                    () -> {
                      if (m.dialog == this) m.close();
                    })
                .start();
          }
        };
    m.dialog = dialog;
    dialog.setContentView(host);
    Window window = dialog.getWindow();
    window.setBackgroundDrawable(new ColorDrawable(m.bg));
    window.setLayout(MATCH, MATCH);
    window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
    window.setDecorFitsSystemWindows(false);
    window.setWindowAnimations(0);
    window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    content.addOnLayoutChangeListener(
        new View.OnLayoutChangeListener() {
          public void onLayoutChange(
              View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
            v.removeOnLayoutChangeListener(this);
            Motion.enter(
                v,
                !landscape
                    ? 0
                    : v.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? -(r - l) : r - l,
                landscape ? 0 : b - t);
          }
        });
    dialog.show();
    m.systemBars(window);
    return body;
  }

  void open() {
    panel = null;
    android.content.res.Configuration config = m.getResources().getConfiguration();
    box = settingsScreen(config.screenWidthDp > config.screenHeightDp);
    owner = m.dialog;
    sc = (ScrollView) box.getParent();
    sc.setFillViewport(true);
    sc.setVerticalScrollBarEnabled(false);
    screen = -1;
    Arrays.fill(scrollPositions, 0);
    if (android.os.Build.VERSION.SDK_INT >= 34)
      Motion.predictive(owner.getOnBackInvokedDispatcher(), () -> box, this::back);
    else if (android.os.Build.VERSION.SDK_INT >= 33)
      owner
          .getOnBackInvokedDispatcher()
          .registerOnBackInvokedCallback(
              android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::back);
    else
      owner.setOnKeyListener(
          (dialog, key, event) -> {
            if (key != KeyEvent.KEYCODE_BACK) return false;
            if (event.getAction() == KeyEvent.ACTION_UP) back();
            return true;
          });
    owner.setOnDismissListener(
        d -> {
          if (m.dialog == d) m.dialog = null;
          if (owner == d) {
            box = null;
            sc = null;
            panel = null;
            owner = null;
            if (refreshOnClose && !m.isFinishing() && !m.isDestroyed()) m.refresh();
            refreshOnClose = false;
          }
        });
    show(0);
  }

  void back() {
    if (screen == 0) owner.cancel();
    else
      show(
          screen >= 28 && screen <= 34
              ? 27
              : screen == 25
                  ? 2
                  : screen == 23
                      ? 22
                      : screen == 22
                          ? 2
                          : screen == 21
                              ? 19
                              : screen >= 15 && screen <= 18
                                  ? 14
                                  : screen == 13
                                      ? 3
                                      : screen == 8 || screen == 9 || screen == 26 ? 5 : 0);
  }

  void group(String title) {
    group(title, null);
  }

  void group(String title, String info) {
    m.gap(box, 16);
    if (info == null || info.isEmpty()) {
      TextView text = m.add(box, m.label(title, 16, m.accent, true));
      m.pad(text, 10, 5);
    } else {
      LinearLayout row = m.add(box, m.row());
      row.setGravity(Gravity.CENTER_VERTICAL);
      TextView text = m.put(row, m.label(title, 16, m.accent, true), 0, WRAP, 1);
      m.pad(text, 10, 5);
      ImageView infoBtn = m.put(row, m.icon(ic_info, m.sub), 34, 34, 0);
      m.pad(infoBtn, 7, 7);
      infoBtn.setContentDescription("About " + title);
      m.touch(infoBtn, 0, 17, () -> showInfoPopup(title, info));
    }
    m.gap(box, 7);
  }

  void showInfoPopup(String title, String info) {
    Dialog d = new Dialog(m, android.R.style.Theme_Material_Light_NoActionBar);
    Window w = d.getWindow();
    if (w != null) {
      w.setBackgroundDrawable(new ColorDrawable(0x66000000));
      w.setGravity(Gravity.CENTER);
    }
    FrameLayout root = new FrameLayout(m);
    root.setOnClickListener(v -> d.dismiss());

    LinearLayout card = m.col();
    card.setBackground(m.shape(m.panel, 28));
    card.setElevation(m.dp(10));
    card.setClickable(true);
    m.pad(card, 22, 20);

    LinearLayout head = m.add(card, m.row());
    head.setGravity(Gravity.CENTER_VERTICAL);
    m.put(head, m.icon(ic_info, m.accent), 22, 22, 0);
    m.gap(head, 10);
    m.put(head, m.one(title, 18, m.fg, true), 0, WRAP, 1);

    m.gap(card, 12);
    TextView body = m.add(card, m.label(info, 14, m.sub, false));
    body.setLineSpacing(m.dp(3), 1f);

    m.gap(card, 18);
    LinearLayout actions = m.add(card, m.row());
    actions.setGravity(Gravity.END);
    m.put(actions, m.pill(0, "Got it", m.accent, m.onAccent, d::dismiss), WRAP, WRAP, 0);

    FrameLayout.LayoutParams lp =
        new FrameLayout.LayoutParams(
            Math.min(m.dp(340), m.getResources().getDisplayMetrics().widthPixels - m.dp(48)),
            WRAP,
            Gravity.CENTER);
    root.addView(card, lp);
    d.setContentView(root);
    d.show();
    if (Motion.enabled()) Motion.enter(card, 0, m.dp(12));
  }

  LinearLayout item(int symbol, String name, int position, Runnable run) {
    LinearLayout row = m.put(box, m.row(), MATCH, 54, 0);
    m.pad(row, 15, 0);
    m.put(row, m.icon(symbol, m.fg), 22, 22, 0);
    m.gap(row, 13);
    m.put(row, m.one(name, 15, m.fg, false), 0, WRAP, 1);
    float t = m.dp((position & 1) > 0 ? 27 : 8), b = m.dp((position & 2) > 0 ? 27 : 8);
    GradientDrawable bg = m.shape(m.blend(m.bg, m.fg, m.dark ? .105f : .067f), 0);
    bg.setCornerRadii(new float[] {t, t, t, t, b, b, b, b});
    row.setBackground(
        new RippleDrawable(
            android.content.res.ColorStateList.valueOf(m.amoled() ? 0x24ffffff : 0x307e79bd),
            bg,
            null));
    Motion.press(row, .975f);
    row.setOnClickListener(v -> run.run());
    m.gap(box, 4);
    return row;
  }

  void link(int icon, String label, int pos, int page) {
    LinearLayout item = item(icon, label, pos, () -> show(page));
    m.put(item, m.icon(ic_chevron_right, m.sub), 18, 18, 0);
  }

  void done(Runnable r) {
    m.close();
    r.run();
  }

  private static final String UPI_ID = "mittal.sawaransh@okicici";
  private static final Uri UPI =
      Uri.parse("upi://pay?pa=" + UPI_ID + "&pn=Sawaransh%20Mittal&aid=uGICAgKCEl92rQQ");
  private static final Uri SPONSORS = Uri.parse("https://github.com/sponsors/sawaransh");
  private static final Uri COFFEE = Uri.parse("https://buymeacoffee.com/sawaransh");

  private void openSupport(Uri uri, TextView notice) {
    notice.setVisibility(View.GONE);
    try {
      m.startActivity(new Intent(Intent.ACTION_VIEW, uri));
    } catch (ActivityNotFoundException | SecurityException e) {
      notice.setText(
          uri.equals(UPI)
              ? "Couldn’t open a UPI app. Copy the ID below or scan the code using another phone."
              : "Couldn’t open this link. Check your browser settings.");
      notice.setVisibility(View.VISIBLE);
    }
  }

  private void supportLink(int icon, String title, int position, Uri uri, TextView notice) {
    LinearLayout link = item(icon, title, position, () -> openSupport(uri, notice));
    m.put(link, m.icon(ic_open_in_new, m.sub), 18, 18, 0);
  }

  private static final Uri DISCORD = Uri.parse("https://discord.gg/Cpq9hnkN78");

  private void openDiscord() {
    try {
      m.startActivity(new Intent(Intent.ACTION_VIEW, DISCORD));
    } catch (ActivityNotFoundException | SecurityException unavailable) {
      m.toast("Couldn’t open Discord. Check your browser settings.");
    }
  }

  void discord() {
    LinearLayout link = item(ic_discord, "Join Discord", 0, this::openDiscord);
    m.put(link, m.icon(ic_open_in_new, m.sub), 18, 18, 0);
  }

  private void support() {
    TextView notice = m.label("", 14, m.accent, true);
    notice.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    notice.setVisibility(View.GONE);
    supportLink(ic_favorite_fill, "GitHub Sponsors", 1, SPONSORS, notice);
    supportLink(ic_coffee, "Buy Me a Coffee", 2, COFFEE, notice);
    notice.setGravity(Gravity.CENTER);
    m.pad(notice, 8, 8);
    m.add(box, notice);
    m.gap(box, 8);

    LinearLayout card = m.add(box, m.col());
    card.setGravity(Gravity.CENTER);
    m.pad(card, 16, 16);
    card.setBackground(m.shape(m.panel, 26));
    m.add(card, m.pill(ic_heart_outline, "Donate with UPI", m.accent, m.onAccent,
        () -> openSupport(UPI, notice)));
    m.gap(card, 16);
    ImageView qr = m.put(card, new ImageView(m), 192, 192, 0);
    qr.setImageResource(R.drawable.support_qr);
    qr.setContentDescription("Scan to pay Sawaransh Mittal with UPI");
    m.gap(card, 8);
    m.add(card, m.label("Sawaransh Mittal", 16, m.fg, true)).setGravity(Gravity.CENTER);
    m.gap(card, 3);
    TextView id = m.add(card, m.label(UPI_ID, 14, m.sub, false));
    id.setGravity(Gravity.CENTER);
    id.setTextIsSelectable(true);
    m.gap(card, 8);
    m.put(
        card,
        m.pill(
            ic_content_copy,
            "Copy UPI ID",
            m.chip,
            m.onChip,
            () -> {
              m.getSystemService(ClipboardManager.class)
                  .setPrimaryClip(ClipData.newPlainText("UPI ID", UPI_ID));
              if (android.os.Build.VERSION.SDK_INT < 33) m.toast("UPI ID copied");
            }),
        WRAP,
        WRAP,
        0);
  }

  void updateSwitch(String key, String label, boolean def) {
    Switch toggle = m.put(box, new Switch(m), MATCH, 56, 0);
    toggle.setText(label);
    toggle.setTextSize(16);
    toggle.setTextColor(m.fg);
    m.pad(toggle, 13, 0);
    int[][] states = {{android.R.attr.state_checked}, {}};
    toggle.setTrackTintList(
        new android.content.res.ColorStateList(states, new int[] {m.accent, m.line}));
    toggle.setThumbTintList(
        new android.content.res.ColorStateList(states, new int[] {m.onAccent, m.sub}));
    toggle.setChecked(m.prefs.getBoolean(key, def));
    toggle.setOnCheckedChangeListener(
        (v, on) -> {
          m.prefs.edit().putBoolean(key, on).apply();
          if (on) m.updates.check(false);
        });
  }

  void show(int page) {
    int previous = screen;
    if (previous == 23 && page != 23)
      m.getSystemService(android.view.inputmethod.InputMethodManager.class)
          .hideSoftInputFromWindow(box.getWindowToken(), 0);
    if (previous >= 0) scrollPositions[previous] = sc.getScrollY();
    screen = page;
    box.removeAllViews();
    sc.setBackgroundColor(m.bg);
    if (page == 0) {
      LinearLayout brand = m.add(box, m.col());
      FrameLayout headerStack = m.put(brand, new FrameLayout(m), MATCH, WRAP, 0);
      LinearLayout wordmark = m.row();
      headerStack.addView(wordmark, new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER_VERTICAL));
      boolean inline =
          panel != null
              && m.getResources().getConfiguration().screenWidthDp >= 800
              && m.getResources().getConfiguration().fontScale <= 1.15f;
      if (panel == null) m.put(wordmark, m.icon(mark, m.accent), 52, 52, 0);
      else m.gap(wordmark, 10);
      m.put(
          wordmark, m.one(panel == null ? "Lilac Files" : "Settings", 23, m.fg, true), 0, WRAP, 1);
      if (!inline) m.gap(brand, 12);
      LinearLayout links = inline ? wordmark : m.add(brand, m.row());
      m.put(
          links,
          m.pill(ic_heart_outline, "Support", m.chip, m.onChip, () -> show(11)),
          inline ? WRAP : 0,
          WRAP,
          inline ? 0 : 1);
      m.gap(links, 8);
      m.put(
          links,
          m.pill(ic_edit, "Feedback", m.chip, m.onChip, () -> show(12)),
          inline ? WRAP : 0,
          WRAP,
          inline ? 0 : 1);
      if (inline) m.gap(wordmark, 6);
      ImageView searchBtn = m.button(wordmark, ic_search, m.getString(R.string.search_settings), () -> {});
      m.button(wordmark, ic_close, "Close", owner::cancel);

      // Exact same SearchBar morph-reveal animation as the Home search bar
      SearchBar searchWrap = new SearchBar(m);
      searchWrap.setVisibility(View.GONE);
      headerStack.addView(
          searchWrap, new FrameLayout.LayoutParams(MATCH, m.dp(50), Gravity.CENTER_VERTICAL));
      ImageView collapseBtn = m.button(searchWrap, ic_arrow_back, "Back", () -> {});
      EditText searchInput = m.put(searchWrap, new EditText(m), 0, 48, 1);
      searchInput.setSingleLine(true);
      searchInput.setHint(m.getString(R.string.search_settings));
      searchInput.setTextColor(m.fg);
      searchInput.setHintTextColor(m.sub);
      searchInput.setTextSize(16);
      searchInput.setBackground(null);
      ImageView clearBtn = m.button(searchWrap, ic_close, "Clear search", () -> searchInput.setText(""));
      clearBtn.setVisibility(View.GONE);

      LinearLayout searchResults = m.add(box, m.col());
      searchResults.setVisibility(View.GONE);
      LinearLayout sectionsBox = m.add(box, m.col());

      final float[] anchor = {0f, 0f};
      final android.animation.ValueAnimator[] activeAnim = {null};

      searchBtn.setOnClickListener(
          v -> {
            if (searchWrap.getVisibility() == View.VISIBLE) {
              searchInput.requestFocus();
              return;
            }
            if (activeAnim[0] != null) activeAnim[0].cancel();
            int[] at = new int[2], base = new int[2];
            searchBtn.getLocationInWindow(at);
            headerStack.getLocationInWindow(base);
            anchor[0] = at[0] - base[0] + searchBtn.getWidth() / 2f;
            anchor[1] = at[1] - base[1] + searchBtn.getHeight() / 2f;

            searchWrap.setVisibility(View.VISIBLE);
            if (Motion.enabled()) {
              searchBtn.setAlpha(0f);
              searchWrap.reveal(0f, anchor[0], anchor[1]);
              android.animation.ValueAnimator anim = android.animation.ValueAnimator.ofFloat(0f, 1f);
              activeAnim[0] = anim;
              anim.setDuration(300);
              anim.setInterpolator(Motion.EASE);
              anim.addUpdateListener(
                  a -> {
                    float t = (float) a.getAnimatedValue();
                    searchWrap.reveal(t, anchor[0], anchor[1]);
                    wordmark.setAlpha(Math.max(0f, 1f - t * 1.95f));
                  });
              anim.addListener(
                  new android.animation.AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(android.animation.Animator animation) {
                      wordmark.setVisibility(View.INVISIBLE);
                      wordmark.setAlpha(1f);
                      searchBtn.setAlpha(1f);
                      activeAnim[0] = null;
                    }
                  });
              anim.start();
            } else {
              wordmark.setVisibility(View.INVISIBLE);
              searchWrap.reveal(1f, anchor[0], anchor[1]);
            }
            searchInput.requestFocus();
            android.view.inputmethod.InputMethodManager imm =
                m.getSystemService(android.view.inputmethod.InputMethodManager.class);
            if (imm != null) imm.showSoftInput(searchInput, 0);
          });
      collapseBtn.setOnClickListener(
          v -> {
            if (activeAnim[0] != null) activeAnim[0].cancel();
            searchInput.setText("");
            android.view.inputmethod.InputMethodManager imm =
                m.getSystemService(android.view.inputmethod.InputMethodManager.class);
            if (imm != null) imm.hideSoftInputFromWindow(searchInput.getWindowToken(), 0);
            searchResults.setVisibility(View.GONE);
            sectionsBox.setVisibility(View.VISIBLE);
            wordmark.setVisibility(View.VISIBLE);
            if (Motion.enabled()) {
              searchBtn.setAlpha(0f);
              wordmark.setAlpha(0f);
              android.animation.ValueAnimator anim = android.animation.ValueAnimator.ofFloat(0f, 1f);
              activeAnim[0] = anim;
              anim.setDuration(300);
              anim.setInterpolator(Motion.EASE);
              anim.addUpdateListener(
                  a -> {
                    float t = (float) a.getAnimatedValue();
                    searchWrap.reveal(1f - t, anchor[0], anchor[1]);
                    wordmark.setAlpha(Math.max(0f, (t - 0.23f) / 0.77f));
                  });
              anim.addListener(
                  new android.animation.AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(android.animation.Animator animation) {
                      searchWrap.setVisibility(View.GONE);
                      searchWrap.reveal(1f, anchor[0], anchor[1]);
                      wordmark.setAlpha(1f);
                      searchBtn.setAlpha(1f);
                      activeAnim[0] = null;
                    }
                  });
              anim.start();
            } else {
              searchWrap.setVisibility(View.GONE);
              wordmark.setAlpha(1f);
            }
          });

      LinearLayout prevBox = box;
      box = sectionsBox;
      group(m.getString(R.string.group_appearance));
      link(ic_palette, m.getString(R.string.look_and_feel), 1, 4);
      link(ic_grid_view, m.getString(R.string.home_layout), 0, 14);
      link(ic_left_panel_open, m.getString(R.string.sidebar), 0, 27);
      link(ic_swipe, m.getString(R.string.navigation_bars), 2, 5);

      group(m.getString(R.string.group_files));
      link(ic_settings, m.getString(R.string.general), 1, 2);
      link(ic_tune, m.getString(R.string.behaviour), 0, 10);
      link(ic_storage, m.getString(R.string.memory_storage), 2, 6);

      group(m.getString(R.string.group_privacy));
      link(ic_fingerprint, m.getString(R.string.privacy_security), 1, 3);
      link(ic_download, m.getString(R.string.background_activity), 0, 20);
      link(ic_folder_data, m.getString(R.string.data_backup), 2, 1);

      group(Updates.STORE ? m.getString(R.string.group_about) : m.getString(R.string.about_updates));
      item(ic_swipe, m.getString(R.string.guide_title), 1, () -> QuickTour.replay(m));
      discord();
      link(
          ic_info,
          Updates.STORE
              ? m.getString(R.string.group_about)
              : m.getString(R.string.about_github_updates),
          2,
          7);
      box = prevBox;

      searchInput.addTextChangedListener(
          new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

            public void onTextChanged(CharSequence s, int a, int b, int c) {}

            public void afterTextChanged(android.text.Editable e) {
              String q = e.toString().trim().toLowerCase(Locale.ROOT);
              clearBtn.setVisibility(q.isEmpty() ? View.GONE : View.VISIBLE);
              if (q.isEmpty()) {
                searchResults.setVisibility(View.GONE);
                sectionsBox.setVisibility(View.VISIBLE);
                return;
              }
              sectionsBox.setVisibility(View.GONE);
              searchResults.setVisibility(View.VISIBLE);
              renderSearchResults(searchResults, q);
            }
          });
    } else {
      LinearLayout h = m.add(box, m.row());
      m.button(h, ic_arrow_back, m.getString(R.string.settings), this::back);
      m.put(
          h,
          m.one(
              new String[] {
                    "",
                    m.getString(R.string.data_backup),
                    m.getString(R.string.general),
                    m.getString(R.string.privacy_security),
                    m.getString(R.string.look_and_feel),
                    m.getString(R.string.navigation_bars),
                    m.getString(R.string.memory_storage),
                    m.getString(R.string.group_about),
                    m.getString(R.string.main_navigation),
                    m.getString(R.string.browse_tools),
                    m.getString(R.string.behaviour),
                    m.getString(R.string.support_lilac),
                    m.getString(R.string.feedback),
                    m.getString(R.string.secure_folder),
                    m.getString(R.string.home_layout),
                    m.getString(R.string.quick_access),
                    m.getString(R.string.categories),
                    m.getString(R.string.storage_tools),
                    m.getString(R.string.recent_files),
                    m.getString(R.string.default_apps),
                    m.getString(R.string.background_activity),
                    Viewers.names[viewerType],
                    "Start page",
                    "Choose start folder",
                    m.getString(R.string.advanced),
                    m.getString(R.string.language),
                    m.getString(R.string.selection_bar),
                    m.getString(R.string.sidebar),
                    SidebarLayout.subPageTitle(28),
                    SidebarLayout.subPageTitle(29),
                    SidebarLayout.subPageTitle(30),
                    SidebarLayout.subPageTitle(31),
                    SidebarLayout.subPageTitle(32),
                    SidebarLayout.subPageTitle(33),
                    SidebarLayout.subPageTitle(34)
                  }
                  [page],
              20,
              m.fg,
              true),
          0,
          WRAP,
          1);
      if (page == 14 && m.all)
        m.put(h, m.pill(0, "Preview", m.chip, m.onChip, m::previewLayout), WRAP, WRAP, 0);
      if (page == 27 && m.all && panel == null)
        m.put(
            h,
            m.pill(
                0,
                "Preview",
                m.chip,
                m.onChip,
                () -> {
                  m.close();
                  m.navx.drawer();
                }),
            WRAP,
            WRAP,
            0);
      m.button(h, ic_close, "Close", owner::cancel);
      m.gap(box, 12);
      switch (page) {
        case 1:
          group(
              "Google Drive",
              "Choose Drive and your account in the Android file picker. If Drive is missing,"
                  + " install it and sign in first.");
          item(ic_cloud, "Back up a folder", 1, () -> done(() -> m.drive.choose(true)));
          item(ic_history, "Restore a ZIP backup", 0, () -> done(() -> m.drive.choose(false)));
          item(
              ic_download,
              "Import files from Drive",
              2,
              () -> done(() -> Folders.choose(m, "Import to", "Import here", m::pick)));
          boolean oldFiles = Folders.hasPreviousFiles(m), oldBin = Folders.hasPreviousBin(m);
          if (oldFiles || oldBin) {
            group("Previous files");
            if (oldFiles)
              item(
                  ic_folder_open,
                  "Recover previous files",
                  oldBin ? 1 : 3,
                  () -> done(() -> Folders.recover(m)));
            if (oldBin)
              item(
                  ic_delete,
                  "Recover previous Bin",
                  oldFiles ? 2 : 3,
                  () -> done(() -> Folders.recoverBin(m)));
          }
          group(
              "Other providers",
              "To back up a file, choose Save a copy to… from its menu. Export important files"
                  + " before uninstalling Lilac.");
          item(ic_cloud, "Other storage & cloud", 3, m.providers::locations);
          break;
        case 22:
          StartPage.choices(this);
          break;
        case 23:
          StartPage.picker(this);
          break;
        case 24:
          Modules.settings(this);
          break;
        case 25:
          Locales.picker(this);
          break;
        case 2:
          group("Preferences");
          link(ic_open_in_browser, m.getString(R.string.language), 1, 25);
          link(ic_home, "Start page", 0, 22);
          link(ic_apps, m.getString(R.string.default_apps), 2, 19);
          group(
              "System file picker",
              "Lets other apps offer Lilac Files for OPEN_DOCUMENT, CREATE_DOCUMENT,"
                  + " OPEN_DOCUMENT_TREE, GET_CONTENT, and PICK intents.");
          filePickerToggle(box);
          m.gap(box, 6);
          documentsUiOverrideToggle(box);
          group(
              "Opening files",
              "Language: "
                  + Locales.label(m, Locales.savedTag(m))
                  + ". To make Lilac Files your default viewer, open an attachment in another app"
                  + " and tap Always.");
          item(
              ic_open_in_new,
              "Manage Android apps",
              3,
              () -> {
                try {
                  m.startActivity(
                      new Intent(android.provider.Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS));
                } catch (ActivityNotFoundException | SecurityException e) {
                  m.toast("Open Apps in Android settings");
                }
              });
          break;
        case 3:
          link(ic_lock_fill, "Secure Folder", 1, 13);
          item(
              ic_visibility,
              "Hidden files · " + (m.hidden ? "On" : "Off"),
              0,
              () -> {
                m.hidden = !m.hidden;
                m.prefs.edit().putBoolean("hidden", m.hidden).apply();
                refreshOnClose = true;
                show(3);
              });
          boolean rootOn = m.prefs.getBoolean("rootAccess", false);
          item(
              ic_terminal,
              "Root access (su) · " + (rootOn ? "On" : "Off"),
              0,
              () -> {
                if (rootOn) {
                  m.prefs.edit().putBoolean("rootAccess", false).apply();
                  RootAccess.closeSession();
                  show(3);
                } else {
                  m.toast("Requesting root access…");
                  m.scan.submit(
                      () -> {
                        boolean ok = RootAccess.requestRoot();
                        m.ui.post(
                            () -> {
                              if (ok) {
                                m.prefs.edit().putBoolean("rootAccess", true).apply();
                                m.toast("Root access enabled");
                              } else {
                                m.toast("Root access denied or unavailable");
                              }
                              if (m.dialog == owner) show(3);
                            });
                      });
                }
              });
          boolean shizukuOn = m.prefs.getBoolean("shizukuAccess", false);
          item(
              ic_enhanced_encryption,
              "Shizuku access · " + (shizukuOn ? "On" : "Off"),
              2,
              () -> {
                if (shizukuOn) {
                  m.prefs.edit().putBoolean("shizukuAccess", false).apply();
                  show(3);
                } else {
                  m.scan.submit(
                      () -> {
                        boolean ready = RootAccess.ensureShizuku(m);
                        m.ui.post(
                            () -> {
                              if (ready) {
                                m.prefs.edit().putBoolean("shizukuAccess", true).apply();
                                m.toast("Shizuku access enabled");
                              } else if (ShizukuBridge.isRunning(m)) {
                                m.toast("Grant permission in Shizuku, then tap again");
                              } else {
                                m.toast("Start Shizuku first");
                              }
                              if (m.dialog == owner) show(3);
                            });
                      });
                }
              });
          m.hint(
              box,
              "Secure moves items out of shared storage and locks when you leave."
                  + " Copy them out before uninstalling Lilac.");
          break;
        case 4:
          group("Theme");
          String[] modes = {"System", "Light", "Dark", "AMOLED", "AMOLED · Monochrome"};
          for (int i = 0; i < modes.length; i++) {
            int n = i;
            item(
                m.prefs.getInt("mode", 0) == i ? ic_check_circle_fill : ic_radio_button_unchecked,
                modes[i],
                i == 0 ? 1 : i == modes.length - 1 ? 2 : 0,
                () -> {
                  m.prefs.edit().putInt("mode", n).apply();
                  recolor();
                });
          }
          group("Colours");
          if (m.prefs.getInt("mode", 0) == 4)
            m.hint(box, "Monochrome pauses phone and accent colours until you switch themes.");
          else {
            boolean dyn = m.navx.pref("dyn", false);
            item(
                ic_palette,
                "Phone colours · " + (dyn ? "On" : "Off"),
                3,
                () -> {
                  m.prefs.edit().putBoolean("dyn", !dyn).apply();
                  recolor();
                });
            if (!dyn) {
              m.gap(box, 8);
              m.hint(box, "Accent colour");
              int currentAccent =
                  Math.max(
                      0,
                      Math.min(
                          Main.ACCENT_NAMES.length - 1, m.prefs.getInt("accentColor", 0)));
              for (int r = 0; r < 2; r++) {
                LinearLayout row = m.add(box, m.row());
                for (int c = 0; c < 4; c++) {
                  final int idx = r * 4 + c;
                  if (c > 0) m.gap(row, 6);
                  boolean active = idx == currentAccent;
                  int swatch = m.dark ? Main.ACCENTS_DARK[idx] : Main.ACCENTS_LIGHT[idx];
                  int ink =
                      m.amoled()
                          ? 0xff161616
                          : m.dark ? Main.ON_ACCENTS_DARK[idx] : Color.WHITE;
                  LinearLayout chip = m.put(row, m.row(), 0, 44, 1);
                  chip.setGravity(Gravity.CENTER);
                  if (active) {
                    m.put(chip, m.icon(ic_check, ink), 16, 16, 0);
                    m.gap(chip, 4);
                  }
                  m.put(
                      chip,
                      m.one(Main.ACCENT_NAMES[idx], 12, active ? ink : m.fg, true),
                      WRAP,
                      WRAP,
                      0);
                  m.touch(
                      chip,
                      active ? swatch : m.blend(m.panel, swatch, m.dark ? .28f : .22f),
                      18,
                      () -> {
                        m.prefs.edit().putInt("accentColor", idx).apply();
                        recolor();
                      });
                }
                m.gap(box, 6);
              }
            }
          }
          m.navx.toggle(box, "wideMedia", "Black media background", true);
          break;
        case 5:
          group("Bottom bar");
          m.navx.toggle(box, "floatingDock", "Floating navigation bar", true);
          m.navx.toggle(box, "dockLabels", "Label the current page", true);
          m.navx.toggle(box, "dockSwipe", "Slide between sections", true);
          group("Arrange buttons");
          link(ic_home, "Main navigation", 1, 8);
          link(ic_tune, m.getString(R.string.browse_tools), 0, 9);
          link(ic_check_box, "Selection bar", 2, 26);
          group("Folder navigation");
          m.navx.toggle(box, "tabs", "Show tab bar", true);
          m.navx.toggle(box, "closeTab", "Show tab close buttons", true);
          m.navx.toggle(box, "crumbs", "Show breadcrumbs", true);
          break;
        case 13:
          m.secure.settings(this);
          break;
        case 14:
          new HomeLayout(m).editor(this);
          break;
        case 15:
        case 16:
        case 17:
        case 18:
          new HomeLayout(m).choices(this, page);
          break;
        case 6:
          item(
              ic_storage,
              m.all ? "Internal storage" : "Connect phone storage",
              1,
              () -> done(() -> m.openDir(m.root)));
          item(ic_tune, "Manage storage permission", 2, () -> done(m::permission));
          group(
              "Bin",
              "Each item has its own 30 days from when it was moved. Turning auto-delete back on"
                  + " permanently deletes overdue items.");
          m.navx.toggle(box, BinCleanup.ENABLED, "Auto-delete Bin items after 30 days", true);
          m.navx.toggle(
              box, "permanentDeleteDefault", "Default to permanent delete (skip Bin)", false);
          group("Thumbnails");
          item(
              ic_delete,
              "Clear memory cache · " + m.size(m.cache.size()),
              3,
              () -> {
                m.cache.evictAll();
                show(6);
              });

          break;
        case 7:
          m.hint(box, appTitle() + " · Android file manager");
          group("What’s new in this version");
          m.hint(
              box,
              "Full-screen workspaces for App Manager, Network & sharing, Folder comparison, and"
                  + " readers; reorganized Settings with instant search and 8 accent colours;"
                  + " custom Starred order, 16 folder icons, permanent delete toggle, and instant"
                  + " cold-start loading.");
          if (Updates.STORE) {
            m.hint(box, "Manage updates through F-Droid.");
          } else {
            group(
                "GitHub updates",
                "Either switch enables a daily check when you open Lilac. Auto-update downloads"
                    + " releases directly from GitHub, bypassing any checks by your app repository. Android asks before installation.");
            updateSwitch("githubCheck", "Update prompts", true);
            updateSwitch("autoUpdate", "Auto-update", false);
            m.updates.controls(this);
            item(ic_open_in_new, "View release on GitHub", 2, m.updates::releases);
          }
          m.hint(box, "Material Symbols Rounded · Apache 2.0");
          break;
        case 11:
          support();
          group("Other ways to help");
          item(ic_star, "Star the project on GitHub", 1, () -> m.updates.browse(""));
          discord();
          item(ic_edit, "Share feedback", 2, () -> show(12));
          break;
        case 12:
          feedback.show(this, appTitle());
          break;
        case 19:
          Viewers.settings(this);
          break;
        case 20:
          Background.settings(this);
          break;
        case 21:
          Viewers.options(this);
          break;
        case 10:
          m.navx.preferences(box);
          group("Lilac Videos");
          VideoSettings.draw(m, box, box);
          break;
        case 26:
          new BarEditor(this, 2).show();
          break;
        case 27:
          new SidebarLayout(m).editor(this);
          break;
        case 28:
        case 29:
        case 30:
        case 31:
        case 32:
        case 33:
        case 34:
          new SidebarLayout(m).subPage(this, page);
          break;
        default:
          configure(page == 9);
      }
    }
    int restore = scrollPositions[page];
    sc.scrollTo(0, restore);
    if (restore > 0) {
      ScrollView sheet = sc;
      sheet
          .getViewTreeObserver()
          .addOnPreDrawListener(
              new ViewTreeObserver.OnPreDrawListener() {
                public boolean onPreDraw() {
                  sheet.getViewTreeObserver().removeOnPreDrawListener(this);
                  if (screen == page && sc == sheet) sheet.scrollTo(0, restore);
                  return true;
                }
              });
    }
    if (previous >= 0 && previous != page && Motion.enabled()) {
      int side = page > previous ? 1 : -1;
      if (sc.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL) side = -side;
      box.animate().cancel();
      box.setTranslationX(m.dp(24 * side));
      box.setAlpha(.3f);
      box.animate().alpha(1).translationX(0).setDuration(210).setInterpolator(Motion.EASE).start();
    }
  }

  private static final class SearchEntry {
    final int icon, page;
    final String title, section, keywords;

    SearchEntry(int icon, String title, String section, String keywords, int page) {
      this.icon = icon;
      this.title = title;
      this.section = section;
      this.keywords = (title + " " + section + " " + keywords).toLowerCase(Locale.ROOT);
      this.page = page;
    }
  }

  private static final List<SearchEntry> SEARCH_INDEX =
      Arrays.asList(
          new SearchEntry(ic_home, "Start page", "General", "startup last folder launch", 22),
          new SearchEntry(ic_tune, "Browse tools", "Navigation bars", "toolbar folder actions", 9),
          new SearchEntry(ic_discord, "Join Discord", "Community", "chat server support invite feedback", -2),
          new SearchEntry(ic_schedule, "Drag and drop", "Behaviour", "delay hold time gesture selection files", 10),
          new SearchEntry(ic_swipe, "Quick tour", "About", "welcome onboarding setup getting started permissions", -1),
          new SearchEntry(ic_palette, "Theme (System, Light, Dark, AMOLED)", "Look & Feel", "monochrome black night mode", 4),
          new SearchEntry(ic_palette, "Accent colour & Phone colours", "Look & Feel", "dynamic material you lilac ocean emerald rose amber coral indigo teal", 4),
          new SearchEntry(ic_movie_fill, "Black media background", "Look & Feel", "video photo surround", 4),
          new SearchEntry(ic_grid_view, "Home layout & sections", "Home layout", "reorder starred categories quick access recent files count", 14),
          new SearchEntry(ic_star_fill, "Order starred items on Home", "Home layout", "favourites bookmarks custom order", 14),
          new SearchEntry(ic_left_panel_open, "Sidebar sections, order & visibility", "Sidebar", "side bar side panel locations drawer storage library tools categories quick access", 27),
          new SearchEntry(ic_folder_special_fill, "Sidebar starred folder bookmarks & icons", "Sidebar", "bookmarks desktop folder category icons photos videos music code", 29),
          new SearchEntry(ic_toolbox, "Sidebar tools & independent Settings button", "Sidebar", "hide tools toolbox cleaner compare network app manager file tags", 33),
          new SearchEntry(ic_swipe, "Floating navigation bar & dock", "Navigation bars", "bottom bar fixed labels slide between sections", 5),
          new SearchEntry(ic_tune, "Arrange navigation & browse buttons", "Navigation bars", "customize dock toolbar", 5),
          new SearchEntry(ic_tab, "Tabs & breadcrumbs", "Navigation bars", "folder path close tab bar", 5),
          new SearchEntry(ic_open_in_browser, "Language & locale", "General", "translation english hindi spanish french german system", 25),
          new SearchEntry(ic_apps, "Default apps & built-in viewers", "General", "pdf reader music video player text editor", 19),
          new SearchEntry(ic_folder_open, "System file picker", "General", "default file selector chooser get content pick", 2),
          new SearchEntry(ic_open_in_new, "Opening files & Android defaults", "General", "manage system apps", 2),
          new SearchEntry(ic_tune, "Fast scroll, sorting & thumbnails", "Behaviour", "remember sort per folder rounded extensions wrap long names", 10),
          new SearchEntry(ic_vertical_split, "Landscape folder tree & dual panel", "Behaviour", "split screen wide tablet", 10),
          new SearchEntry(ic_grid_on, "Portrait & landscape grid columns", "Behaviour", "pinch resize columns dex external display floating window aspect ratio", 10),
          new SearchEntry(ic_grid_on, "Pinch to resize grids & pull down", "Behaviour", "gestures hidden files", 10),
          new SearchEntry(ic_movie_fill, "Lilac Videos settings", "Behaviour", "gestures brightness volume skip double tap", 10),
          new SearchEntry(ic_storage, "Storage permission & memory cache", "Memory & Storage", "all files access clear thumbnails", 6),
          new SearchEntry(ic_delete, "Auto-delete Bin after 30 days", "Memory & Storage", "trash cleanup recycle", 6),
          new SearchEntry(ic_delete_forever, "Permanent delete (skip Bin)", "Memory & Storage", "erase forever toggle", 6),
          new SearchEntry(ic_lock_fill, "Secure Folder", "Privacy & Security", "biometric fingerprint pin lock private", 13),
          new SearchEntry(ic_visibility, "Show hidden files", "Privacy & Security", "dotfiles", 3),
          new SearchEntry(ic_download, "Background file transfers & notifications", "Background activity", "keep music playing photo scans", 20),
          new SearchEntry(ic_folder_data, "Google Drive backup & restore", "Data & Backup", "zip export import cloud connected folders", 1),
          new SearchEntry(ic_info, "About & updates", "About", "version github auto update changelog", 7),
          new SearchEntry(ic_heart_outline, "Support Lilac Files", "Support", "donate upi github sponsors buy me a coffee", 11),
          new SearchEntry(ic_edit, "Send feedback or report a bug", "Feedback", "github issue suggestion", 12));

  private void renderSearchResults(LinearLayout holder, String query) {
    holder.removeAllViews();
    m.gap(holder, 12);
    String[] terms = query.split("\\s+");
    List<SearchEntry> matches = new ArrayList<>();
    outer:
    for (SearchEntry entry : SEARCH_INDEX) {
      for (String t : terms) {
        if (!entry.keywords.contains(t)) continue outer;
      }
      matches.add(entry);
    }
    if (matches.isEmpty()) {
      m.hint(holder, m.getString(R.string.no_settings_match));
      return;
    }
    for (int i = 0; i < matches.size(); i++) {
      SearchEntry e = matches.get(i);
      int pos = matches.size() == 1 ? 3 : i == 0 ? 1 : i == matches.size() - 1 ? 2 : 0;
      LinearLayout row = m.put(holder, m.row(), MATCH, 58, 0);
      m.pad(row, 15, 0);
      m.put(row, m.icon(e.icon, m.accent), 22, 22, 0);
      m.gap(row, 13);
      LinearLayout text = m.put(row, m.col(), 0, WRAP, 1);
      m.add(text, m.one(e.title, 15, m.fg, true));
      m.add(text, m.one(e.section, 12, m.sub, false));
      m.put(row, m.icon(ic_chevron_right, m.sub), 18, 18, 0);

      float t = m.dp((pos & 1) > 0 ? 27 : 8), b = m.dp((pos & 2) > 0 ? 27 : 8);
      GradientDrawable bg = m.shape(m.blend(m.bg, m.fg, m.dark ? .105f : .067f), 0);
      bg.setCornerRadii(new float[] {t, t, t, t, b, b, b, b});
      row.setBackground(
          new RippleDrawable(
              android.content.res.ColorStateList.valueOf(m.amoled() ? 0x24ffffff : 0x307e79bd),
              bg,
              null));
      Motion.press(row, .975f);
      row.setOnClickListener(
          v -> {
            m.hideKeyboard();
            if (e.page == -2) openDiscord();
            else if (e.page == -1) QuickTour.replay(m);
            else show(e.page);
          });
      m.gap(holder, 4);
    }
  }

  void configure(boolean tools) {
    new BarEditor(this, tools).show();
  }

  int[] palette() {
    return new int[] {
      m.bg, m.panel, m.raised, m.fg, m.sub, m.accent, m.chip, m.onChip, m.onAccent, m.line
    };
  }

  void recolor() {
    int[] old = palette(), past = m.pastels, tints = m.tints;
    int oldBg = m.bg;
    boolean animate = Motion.enabled() && m.frame != null && m.frame.isLaidOut();
    if (animate) {
      android.transition.Fade fade = new android.transition.Fade();
      fade.setDuration(240);
      fade.setInterpolator(Motion.EASE);
      android.transition.TransitionManager.beginDelayedTransition(m.frame, fade);
      if (sc != null && sc.getParent() instanceof ViewGroup) {
        android.transition.TransitionManager.beginDelayedTransition((ViewGroup) sc.getParent(), fade);
      }
    }
    m.colors();
    m.side.bind();
    if (panel != null) panel.bind();
    if (sc != null && sc.getParent() instanceof View)
      ((View) sc.getParent()).setBackgroundColor(m.bg);
    owner.getWindow().setBackgroundDrawable(new ColorDrawable(m.bg));
    m.systemBars(owner.getWindow());
    Map<Integer, Integer> colors = new HashMap<>();
    int[] now = palette();
    for (int i = 0; i < old.length; i++) colors.put(old[i], now[i]);
    for (int i = 0; i < past.length; i++) {
      colors.put(past[i], m.pastels[i]);
      colors.put(tints[i], m.tints[i]);
    }
    colors.put(old[1], m.panel);
    tint(m.frame, colors);
    if (m.page == 0) {
      m.homeTheme = m.homePalette();
      if (m.storageCard != null) m.styleStorage();
    }
    if (animate && oldBg != m.bg) {
      android.animation.ValueAnimator bgAnim = android.animation.ValueAnimator.ofArgb(oldBg, m.bg);
      bgAnim.setDuration(240);
      bgAnim.setInterpolator(Motion.EASE);
      bgAnim.addUpdateListener(
          a -> {
            int c = (int) a.getAnimatedValue();
            m.frame.setBackgroundColor(c);
            if (m.frame.getParent() instanceof View) ((View) m.frame.getParent()).setBackgroundColor(c);
            if (sc != null && sc.getParent() instanceof View)
              ((View) sc.getParent()).setBackgroundColor(c);
          });
      bgAnim.start();
    } else {
      m.frame.setBackgroundColor(m.bg);
    }
    m.updateFooter(false);
    show(4);
  }

  private void filePickerToggle(LinearLayout host) {
    ComponentName comp = new ComponentName(m, FilePickerActivity.class);
    PackageManager pm = m.getPackageManager();
    int state = pm.getComponentEnabledSetting(comp);
    boolean enabled =
        state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            || state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT;
    LinearLayout row = m.add(host, m.row());
    row.setBackground(m.shape(m.panel, 22));
    m.pad(row, 16, 13);
    row.setGravity(Gravity.CENTER_VERTICAL);
    m.put(row, m.icon(ic_folder_open, m.accent), 24, 24, 0);
    m.gap(row, 14);
    LinearLayout texts = m.put(row, m.col(), 0, WRAP, 1);
    m.add(texts, m.one("Use as system file picker", 15, m.fg, true));
    m.add(texts, m.one("Offer Lilac in file choosers", 12, m.sub, false));
    Switch sw = new Switch(m);
    sw.setChecked(enabled);
    int[][] states = {{android.R.attr.state_checked}, {}};
    sw.setTrackTintList(new android.content.res.ColorStateList(states, new int[] {m.accent, m.line}));
    sw.setThumbTintList(new android.content.res.ColorStateList(states, new int[] {m.onAccent, m.sub}));
    sw.setOnCheckedChangeListener(
        (b, on) -> {
          pm.setComponentEnabledSetting(
              comp,
              on
                  ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                  : PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
              PackageManager.DONT_KILL_APP);
          m.prefs.edit().putBoolean("systemFilePicker", on).apply();
          m.toast(on ? "Enabled as file picker" : "Disabled as file picker");
        });
    m.put(row, sw, WRAP, WRAP, 0);
    m.touch(row, m.panel, 22, () -> sw.setChecked(!sw.isChecked()));
  }

  private void documentsUiOverrideToggle(LinearLayout host) {
    boolean overridden = RootAccess.isDocumentsUiDisabled(m);
    LinearLayout row = m.add(host, m.row());
    row.setBackground(m.shape(m.panel, 22));
    m.pad(row, 16, 13);
    row.setGravity(Gravity.CENTER_VERTICAL);
    m.put(row, m.icon(ic_terminal, m.accent), 24, 24, 0);
    m.gap(row, 14);
    LinearLayout texts = m.put(row, m.col(), 0, WRAP, 1);
    m.add(texts, m.one("Override Android DocumentsUI", 15, m.fg, true));
    m.add(
        texts,
        m.one(
            overridden
                ? "Active · Stock picker disabled via Root/Shizuku"
                : "Requires Root or Shizuku · Reversible anytime",
            12,
            m.sub,
            false));
    Switch sw = new Switch(m);
    sw.setChecked(overridden);
    int[][] states = {{android.R.attr.state_checked}, {}};
    sw.setTrackTintList(new android.content.res.ColorStateList(states, new int[] {m.accent, m.line}));
    sw.setThumbTintList(
        new android.content.res.ColorStateList(states, new int[] {m.onAccent, m.sub}));
    sw.setOnClickListener(
        v -> {
          boolean wantOverride = sw.isChecked();
          sw.setEnabled(false);
          m.scan.submit(
              () -> {
                boolean ok = false;
                try {
                  if (RootAccess.ensureAny(m)) {
                    ok = RootAccess.setDocumentsUiOverride(m, wantOverride);
                  }
                } catch (Exception ignored) {
                }
                boolean applied = ok;
                m.ui.post(
                    () -> {
                      sw.setEnabled(true);
                      if (applied) {
                        m.toast(
                            wantOverride
                                ? "DocumentsUI overridden — Lilac Files is now the default picker"
                                : "Restored default Android DocumentsUI");
                        if (m.dialog == owner) show(2);
                      } else {
                        sw.setChecked(!wantOverride);
                        m.toast(
                            ShizukuBridge.isRunning(m)
                                ? "Grant permission in Shizuku, then tap again"
                                : "Needs Root (su) or running Shizuku permission");
                      }
                    });
              });
        });
    m.put(row, sw, WRAP, WRAP, 0);
    m.touch(row, m.panel, 22, sw::performClick);
  }

  void tint(View v, Map<Integer, Integer> colors) {
    Drawable d = v.getBackground();
    if (d instanceof InsetDrawable) d = ((InsetDrawable) d).getDrawable();
    if (d instanceof RippleDrawable) d = ((RippleDrawable) d).getDrawable(0);
    if (d instanceof GradientDrawable) {
      GradientDrawable g = (GradientDrawable) d;
      if (g.getColor() != null) {
        Integer next = colors.get(g.getColor().getDefaultColor());
        if (next != null) g.setColor(next);
      }
    }
    if (d instanceof ColorDrawable) {
      ColorDrawable g = (ColorDrawable) d;
      Integer next = colors.get(g.getColor());
      if (next != null) g.setColor(next);
    }
    if (v instanceof TextView) {
      TextView t = (TextView) v;
      Integer next = colors.get(t.getCurrentTextColor());
      if (next != null) t.setTextColor(next);
    }
    if (v instanceof ImageView) {
      ImageView image = (ImageView) v;
      ColorFilter f = image.getColorFilter();
      if (f instanceof PorterDuffColorFilter) {
        for (int old : colors.keySet())
          if (f.equals(new PorterDuffColorFilter(old, PorterDuff.Mode.SRC_ATOP))) {
            image.setColorFilter(colors.get(old));
            break;
          }
      }
    }
    if (v instanceof ViewGroup) {
      ViewGroup g = (ViewGroup) v;
      for (int i = 0; i < g.getChildCount(); i++) tint(g.getChildAt(i), colors);
    }
    v.invalidate();
  }
}
