package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.content.*;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;

final class Feedback {
  final Main m;
  final Bundle drafts = new Bundle();
  static final Uri NEW = Uri.parse("https://github.com/" + Updates.REPO + "/issues/new");

  Feedback(Main m) {
    this.m = m;
  }

  EditText field(LinearLayout parent, String key, String label, String hint, int lines, int max) {
    TextView title = m.add(parent, m.label(label, 14, m.onChip, true));
    m.pad(title, 10, 9);
    EditText input = m.add(parent, new EditText(m));
    input.setInputType(
        InputType.TYPE_CLASS_TEXT
            | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            | (lines == 1 ? 0 : InputType.TYPE_TEXT_FLAG_MULTI_LINE));
    input.setMinLines(lines);
    input.setId(View.generateViewId());
    title.setLabelFor(input.getId());
    input.setFilters(new InputFilter[] {new InputFilter.LengthFilter(max)});
    input.setHint(hint);
    input.setTextSize(15);
    input.setTextColor(m.fg);
    input.setHintTextColor(m.sub);
    input.setBackground(m.shape(m.panel, 18));
    m.pad(input, 14, 13);
    input.setMinimumHeight(m.dp(48));
    input.setGravity(Gravity.TOP | Gravity.START);
    input.setText(drafts.getString(key, ""));
    input.addTextChangedListener(
        new TextWatcher() {
          public void beforeTextChanged(CharSequence t, int s, int c, int a) {}

          public void onTextChanged(CharSequence t, int s, int b, int c) {}

          public void afterTextChanged(Editable text) {
            drafts.putString(key, text.toString());
          }
        });
    return input;
  }

  void copy(String text, TextView notice) {
    m.getSystemService(android.content.ClipboardManager.class)
        .setPrimaryClip(ClipData.newPlainText("Lilac Files feedback", text));
    notice.setText("Draft copied. You can paste it into a GitHub issue.");
  }

  void show(Preferences p, String version) {
    LinearLayout box = p.box;
    boolean bug = drafts.getBoolean("bug");
    LinearLayout tabs = m.add(box, m.row());
    for (int i = 0; i < 2; i++) {
      boolean report = i == 1, active = report == bug;
      if (report) m.gap(tabs, 6);
      TextView tab =
          m.put(
              tabs,
              m.label(
                  report ? "Report a bug" : "Suggestion", 15, active ? m.onAccent : m.onChip, true),
              0,
              48,
              1);
      tab.setGravity(Gravity.CENTER);
      tab.setSelected(active);
      tab.setContentDescription(tab.getText());
      m.touch(
          tab,
          active ? m.accent : m.chip,
          24,
          () -> {
            if (active) return;
            drafts.putBoolean("bug", report);
            p.show(12);
            Motion.fade(box);
          });
    }
    String key = bug ? "bug." : "idea.";
    EditText title =
        field(
            box,
            key + "title",
            "Title",
            bug ? "What went wrong?" : "Your idea in a few words",
            1,
            100);
    EditText detail =
        field(
            box,
            key + "details",
            bug ? "What happened?" : "What would you like to change?",
            bug
                ? "Describe what you saw and what you expected."
                : "How would this help you use Lilac Files?",
            3,
            800);
    EditText steps =
        bug
            ? field(
                box,
                key + "steps",
                "Steps to reproduce (optional)",
                "What did you tap before it happened?",
                2,
                500)
            : null;
    String info = version + " · Android " + Build.VERSION.RELEASE;
    if (bug) m.hint(box, "Included with this report · " + info);
    m.hint(
        box,
        "GitHub issues are public. Leave out personal details and file paths. Sign in to review,"
            + " attach screenshots and submit on GitHub.");
    TextView notice = m.label("", 14, m.onChip, true);
    Runnable[] actions = new Runnable[2];
    for (int i = 0; i < 2; i++) {
      boolean copyOnly = i == 1;
      actions[i] =
          () -> {
            String subject = title.getText().toString().trim(),
                description = detail.getText().toString().trim();
            if (!copyOnly && (subject.isEmpty() || description.isEmpty())) {
              EditText missing = subject.isEmpty() ? title : detail;
              missing.requestFocus();
              missing.setError(subject.isEmpty() ? "Enter a title" : "Add some details");
              return;
            }
            String heading = (bug ? "[Bug] " : "[Suggestion] ") + subject;
            String body =
                (bug ? "### What happened and what I expected" : "### Suggestion")
                    + "\n"
                    + description;
            if (bug) {
              String reproduce = steps.getText().toString().trim();
              if (!reproduce.isEmpty()) body += "\n\n### Steps to reproduce\n" + reproduce;
              body += "\n\n### Versions\n" + info;
            }
            if (copyOnly) {
              copy(heading + "\n\n" + body, notice);
              return;
            }
            Uri uri =
                NEW.buildUpon()
                    .appendQueryParameter("title", heading)
                    .appendQueryParameter("body", body)
                    .build();
            if (uri.toString().length() > 1900) {
              copy(body, notice);
              notice.setText("Long draft copied. Paste it into the issue description on GitHub.");
              uri = NEW.buildUpon().appendQueryParameter("title", heading).build();
              m.toast("Long draft copied · Paste into the GitHub description");
            }
            try {
              m.startActivity(new Intent(Intent.ACTION_VIEW, uri));
            } catch (ActivityNotFoundException | SecurityException error) {
              notice.setText(
                  "Couldn’t open GitHub. Copy your draft and visit github.com/"
                      + Updates.REPO
                      + "/issues/new.");
            }
          };
    }
    m.add(box, m.pill(ic_open_in_new, "Review on GitHub", m.accent, m.onAccent, actions[0]));
    m.add(box, notice);
    p.item(ic_content_copy, "Copy draft", 1, actions[1]);
    p.discord();
    p.item(ic_search, "Browse existing issues", 0, () -> m.updates.browse("/issues"));
    p.item(
        ic_close,
        "Clear draft",
        2,
        () -> {
          title.setText("");
          detail.setText("");
          if (steps != null) steps.setText("");
          notice.setText("");
        });
  }
}
