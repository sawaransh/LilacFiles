package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;
import static in.sawaransh.lilacfiles.R.string.*;

import android.content.Intent;
import android.os.Bundle;
import android.view.*;
import android.widget.*;

/** Launcher-only introduction. Opening an attachment or a pinned folder never starts a tour. */
final class QuickTour {
  private static final String SEEN = "quickTourSeen";
  private static final String STEP = "quickTourStep";
  private static final String REPLAY = "quickTourReplay";
  private static final int[] TITLES = {guide_browse, guide_tools, guide_access};
  private final Main m;
  final WorkspaceScreen screen;
  private final boolean replay, wide;
  private LinearLayout pair;
  private final ScrollView scroll;
  private final LinearLayout body, footer;
  private final View[] segments = new View[TITLES.length];
  private final TextView skip;
  private int step = -1;
  private boolean finished;

  static void launch(Main m, Bundle state) {
    if (m instanceof AttachmentPlayer || m.dialog != null || m.busy) return;
    if (state != null) {
      if (state.containsKey(STEP)) new QuickTour(m, state.getBoolean(REPLAY), state.getInt(STEP));
      return;
    }
    Intent intent = m.getIntent();
    if (intent == null || !Intent.ACTION_MAIN.equals(intent.getAction())
        || intent.getData() != null || m.prefs.getBoolean(SEEN, false)) return;
    // Respect existing installations without scanning preferences or touching storage.
    if (m.prefs.contains("tabs" + m.root) || m.prefs.contains("lastCheck")) {
      m.prefs.edit().putBoolean(SEEN, true).apply();
      return;
    }
    new QuickTour(m, false, 0);
  }

  static void replay(Main m) {
    new QuickTour(m, true, 0);
  }

  void save(Bundle state) {
    if (!finished && m.dialog == screen.dialog) {
      state.putInt(STEP, step);
      state.putBoolean(REPLAY, replay);
    }
  }

  private QuickTour(Main m, boolean replay, int initial) {
    this.m = m;
    this.replay = replay;
    screen = new WorkspaceScreen(m, "Lilac Files", this::back);
    m.tour = this;
    screen.onDismissed = () -> {
      if (m.tour == this) m.tour = null;
      if (finished && replay && m.dialog == null && !m.isDestroyed() && !m.isFinishing())
        m.settings();
    };
    skip = m.put(screen.header, m.one(m.getString(guide_skip), 15, m.accent, true), WRAP, 48, 0);
    m.pad(skip, 16, 0);
    skip.setGravity(Gravity.CENTER);
    skip.setContentDescription(m.getString(guide_skip));
    m.touch(skip, 0, 24, this::finish);

    int width = m.getResources().getConfiguration().screenWidthDp;
    wide = width >= 640 && width > m.getResources().getConfiguration().screenHeightDp;
    int inset = Math.max(18, (width - (wide ? 900 : 540)) / 2);
    m.pad(screen.content, inset, 0);
    LinearLayout progress = m.add(screen.content, m.row());
    m.pad(progress, 0, 8);
    for (int i = 0; i < segments.length; i++) {
      if (i > 0) m.gap(progress, 6);
      segments[i] = m.put(progress, new View(m), 0, 5, 1);
      segments[i].setBackground(m.shape(m.accent, 3));
    }

    scroll = m.put(screen.content, new ScrollView(m) {
      float x, y;
      boolean single;
      @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
          x = e.getX();
          y = e.getY();
          single = true;
        }
        if (e.getPointerCount() > 1) single = false;
        boolean handled = super.onTouchEvent(e);
        if (single && e.getActionMasked() == MotionEvent.ACTION_UP) {
          float dx = x - e.getX();
          if (Math.abs(dx) > Math.max(m.dp(52), 1.6f * Math.abs(y - e.getY()))) {
            if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) dx = -dx;
            show(step + (dx > 0 ? 1 : -1));
          }
        }
        return handled;
      }
    }, MATCH, 0, 1);
    scroll.setFillViewport(true);
    body = m.col();
    body.setGravity(Gravity.CENTER_VERTICAL);
    m.pad(body, 0, wide ? 4 : 14);
    scroll.addView(body);
    footer = m.add(screen.content, wide ? m.row() : m.col());
    footer.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
    m.pad(footer, 0, wide ? 6 : 12);
    show(initial);
  }

  private void back() {
    if (step == 0) finish();
    else show(step - 1);
  }

  void finish() {
    if (finished || m.dialog != screen.dialog) return;
    finished = true;
    m.prefs.edit().putBoolean(SEEN, true).apply();
    screen.close();
  }

  private void show(int next) {
    if (finished || next < 0 || next >= TITLES.length) return;
    int direction = Integer.compare(next, step);
    step = next;
    for (int i = 0; i < segments.length; i++) {
      View bar = segments[i];
      bar.animate().cancel();
      float alpha = i <= step ? 1f : .18f;
      if (Motion.enabled()) bar.animate().alpha(alpha).setDuration(180).start();
      else bar.setAlpha(alpha);
    }
    body.removeAllViews();
    pair = null;
    footer.removeAllViews();
    skip.setVisibility(step == 2 ? View.GONE : View.VISIBLE);
    LinearLayout heading = wide ? m.add(body, m.row()) : body;
    TextView count = m.label(m.getString(guide_step, step + 1, TITLES.length), 14, m.accent, true);
    if (!wide) {
      m.add(heading, count);
      m.gap(heading, 6);
    }
    TextView title = m.label(m.getString(TITLES[step]), wide ? 22 : 28, m.fg, true);
    if (wide) {
      m.put(heading, title, 0, WRAP, 1);
      m.put(heading, count, WRAP, WRAP, 0);
    } else m.add(heading, title);
    title.setAccessibilityHeading(true);
    scroll.setAccessibilityPaneTitle(title.getText());
    if (!wide) m.gap(body, 14);
    if (step == 0) {
      card(ic_tab, guide_tabs, guide_tabs_detail);
      card(ic_search, guide_search, guide_search_detail);
      card(mark, guide_sidebar, guide_sidebar_detail);
    } else if (step == 1) {
      card(ic_storage, guide_clean, guide_clean_detail);
      card(ic_lock_fill, guide_secure, guide_secure_detail);
      card(ic_folder_data, guide_backup, guide_backup_detail);
      card(ic_toolbox, guide_toolbox, guide_toolbox_detail);
    } else if (m.all) {
      card(ic_check_circle_fill, guide_connected, guide_connected_detail);
    } else {
      card(ic_storage, guide_all, guide_all_detail);
      card(ic_folder_shared, guide_folder, guide_folder_detail);
    }
    if (step < 2) {
      int target = step + 1;
      button(m.pill(ic_arrow_forward, m.getString(guide_next), m.accent, m.onAccent,
          () -> show(target)));
    } else if (m.all) {
      button(m.pill(ic_check_circle_fill, m.getString(guide_done), m.accent, m.onAccent, this::finish));
    } else {
      button(m.pill(ic_settings, m.getString(guide_action), m.accent, m.onAccent, m::permission));
      button(m.pill(0, m.getString(guide_later), 0, m.accent, this::finish));
    }
    scroll.scrollTo(0, 0);
    if (body.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL) direction *= -1;
    Motion.enter(body, direction * m.dp(26), 0);
    if (Motion.enabled()) {
      body.setAlpha(.45f);
      body.animate().alpha(1).setDuration(190).setInterpolator(Motion.EASE).start();
    }
  }

  private void button(View v) {
    if (wide) {
      if (footer.getChildCount() > 0) m.gap(footer, 10);
      m.put(footer, v, WRAP, WRAP, 0);
    } else m.add(footer, v);
  }

  private void card(int icon, int label, int detail) {
    LinearLayout row = m.row();
    if (pair == null) {
      m.gap(body, 8);
      if (wide) pair = m.add(body, m.row());
    }
    if (wide) {
      if (pair.getChildCount() > 0) m.gap(pair, 10);
      m.put(pair, row, 0, WRAP, 1);
      pair.setGravity(Gravity.TOP);
      if (pair.getChildCount() > 1) pair = null;
    } else m.add(body, row);
    row.setGravity(Gravity.TOP);
    row.setBackground(m.shape(m.panel, 24));
    m.pad(row, wide ? 12 : 16, wide ? 10 : 15);
    ImageView glyph = m.put(row, m.icon(icon, m.onChip), 42, 42, 0);
    glyph.setBackground(m.shape(m.chip, 21));
    m.pad(glyph, 10, 10);
    m.gap(row, wide ? 10 : 14);
    LinearLayout text = m.put(row, m.col(), 0, WRAP, 1);
    m.add(text, m.label(m.getString(label), 16, m.fg, true));
    m.gap(text, 4);
    m.add(text, m.label(m.getString(detail), 14, m.sub, false)).setLineSpacing(m.dp(2), 1);
  }
}
