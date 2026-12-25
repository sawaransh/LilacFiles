package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.*;
import android.widget.*;

/** Reveal the real input and its shadow from the tapped search button without remeasuring text. */
final class SearchBar extends LinearLayout {
  final Main m;
  final Drawable lens;
  final Rect area = new Rect();
  float progress = 1, sourceX, sourceY;

  SearchBar(Main m) {
    super(m);
    this.m = m;
    setGravity(Gravity.CENTER_VERTICAL);
    setOrientation(HORIZONTAL);
    m.pad(this, 5, 4);
    setBackground(m.shape(m.panel, 32));
    lens = m.getDrawable(ic_search).mutate();
    lens.setTint(m.fg);
    setOutlineProvider(
        new ViewOutlineProvider() {
          @Override
          public void getOutline(View v, Outline o) {
            o.setRoundRect(area, area.height() / 2f);
          }
        });
    setClipToOutline(true);
    setElevation(m.dp(4));
  }

  @Override
  protected void onLayout(boolean changed, int l, int t, int r, int b) {
    super.onLayout(changed, l, t, r, b);
    reveal(progress, sourceX, sourceY);
  }

  void reveal(float t, float x, float y) {
    progress = t;
    sourceX = x;
    sourceY = y;
    if (getWidth() == 0) return;
    float start = Math.min(getWidth() - m.dp(20), Math.max(m.dp(20), x - getLeft()));
    float k = 1 - t;
    int margin = Math.round(k * (getHeight() / 2f - m.dp(20)));
    area.set(
        Math.round(k * (start - m.dp(20))),
        margin,
        Math.round(k * (start + m.dp(20)) + t * getWidth()),
        getHeight() - margin);
    setTranslationY(k * (y - getTop() - getHeight() / 2f));
    invalidateOutline();
    invalidate();
  }

  @Override
  protected void dispatchDraw(Canvas c) {
    if (progress == 1) {
      super.dispatchDraw(c);
      return;
    }
    float visible = Math.max(0, Math.min(1, (progress - .45f) / .55f));
    if (visible > 0) {
      int save = c.saveLayerAlpha(0, 0, getWidth(), getHeight(), Math.round(255 * visible));
      super.dispatchDraw(c);
      c.restoreToCount(save);
    }
    int cx =
        getLayoutDirection() == LAYOUT_DIRECTION_RTL
            ? area.right - area.height() / 2
            : area.left + area.height() / 2;
    int cy = getHeight() / 2, r = m.dp(11);
    lens.setBounds(cx - r, cy - r, cx + r, cy + r);
    lens.setAlpha(Math.round(255 * (1 - visible)));
    lens.draw(c);
  }

  static void suggestions(Main m, java.io.File scope) {
    ScrollView sc = m.put(m.body, new ScrollView(m), MATCH, 0, 1);
    sc.setVerticalScrollBarEnabled(false);
    LinearLayout box = m.col();
    sc.addView(box);
    m.pad(box, 3, 6);
    m.gap(box, 10);
    m.hint(box, "Quick searches");
    LinearLayout group = m.add(box, m.col());
    group.setBackground(m.shape(m.panel, 22));
    group.setClipToOutline(true);
    choice(
        m,
        group,
        ic_schedule,
        "Last 7 days",
        () -> {
          m.tools.days = 7;
          m.searchChoices.refresh();
        });
    choice(
        m,
        group,
        ic_picture_as_pdf,
        "PDF documents",
        () -> {
          EditText field = (EditText) m.header.getChildAt(1);
          field.setText("ext:pdf");
          field.setSelection(field.length());
        });
    choice(
        m,
        group,
        ic_storage,
        "100 MB or larger",
        () -> {
          m.tools.minBytes = 100000000;
          m.searchChoices.refresh();
        });
    if (Modules.installed(m, Modules.SEARCH)) {
      choice(
          m,
          group,
          ic_find_in_page,
          "Search text inside documents",
          () -> new SmartSearch(m).open(scope, m.query));
    }
    m.hint(
        box,
        (m.tools.recursive ? "Searching in " : "Only in ")
            + m.title(scope)
            + (m.tools.recursive ? " and its subfolders." : ".")
            + "\nTry in:camera or tag:work.");
  }

  static void choice(Main m, LinearLayout box, int icon, String label, Runnable action) {
    if (box.getChildCount() > 0) {
      View separator = m.put(box, new View(m), MATCH, 1, 0);
      separator.setBackground(m.shape(m.bg, 0));
      ((LinearLayout.LayoutParams) separator.getLayoutParams()).setMarginStart(m.dp(56));
    }
    LinearLayout card = m.add(box, m.row());
    m.touch(card, 0, 0, action);
    m.pad(card, 16, 13);
    m.put(card, m.icon(icon, m.accent), 24, 24, 0);
    m.gap(card, 16);
    m.put(card, m.label(label, 15, m.fg, true), 0, WRAP, 1);
    m.put(card, m.icon(ic_chevron_right, m.sub), 19, 19, 0);
    card.setContentDescription(label);
    Motion.press(card, .98f);
  }
}
