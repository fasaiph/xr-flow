package com.fasai.auraflow;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

/**
 * "Create your own" character: describe a look → pick one of the designs Claude draws. The result is
 * saved with the characters and becomes the pill's character. The agent's name is set separately.
 */
public class CreateActivity extends Activity {
    static final String[] SUGGESTIONS = {
            "A sleepy frog who conducts an orchestra", "A cozy astronaut cat",
            "A tiny cloud wearing headphones", "A robot DJ with a disco-ball head",
    };

    Ui ui;
    FrameLayout stage;
    TextView stepLabel;
    int step = 1;
    String description = "";
    final JSONObject[] options = new JSONObject[CharacterDesigner.TAKES.length];
    final boolean[] failed = new boolean[CharacterDesigner.TAKES.length];
    int chosen = -1, round;
    LinearLayout grid;
    TextView nextButton;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ui = new Ui(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);
        root.setPadding(ui.dp(32), ui.dp(28), ui.dp(32), 0);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = ui.text("‹", 34, Ui.TEXT, Ui.REGULAR);
        back.setPadding(0, 0, ui.dp(16), ui.dp(4));
        back.setOnClickListener(v -> back());
        header.addView(back);
        header.addView(ui.title("Create a character"), new LinearLayout.LayoutParams(0, -2, 1));
        stepLabel = ui.text("", 14, Ui.SECONDARY, Ui.MEDIUM);
        header.addView(stepLabel);
        root.addView(header);

        stage = new FrameLayout(this);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, 0, 1);
        sp.topMargin = ui.dp(20);
        root.addView(stage, sp);
        setContentView(root);
        describe();
    }

    @Override public void onBackPressed() { back(); }

    void back() {
        if (step == 2) describe();
        else finish();
    }

    void show(View page, int n) {
        step = n;
        stepLabel.setText("Step " + n + " of 2");
        stage.removeAllViews();
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        page.setPadding(0, 0, 0, ui.dp(40));
        scroll.addView(page);
        stage.addView(scroll);
    }

    // ---------------- 1. describe ----------------

    void describe() {
        LinearLayout page = column();
        page.addView(ui.text("What should it look like?", 24, Ui.TEXT, Ui.MEDIUM));
        TextView hint = ui.text("Type it, or hold both volume buttons and say it.", 15, Ui.SECONDARY, Ui.REGULAR);
        hint.setPadding(0, ui.dp(8), 0, ui.dp(18));
        page.addView(hint);

        EditText field = new EditText(this);
        field.setText(description);
        field.setHint("A sleepy frog who conducts an orchestra");
        field.setHintTextColor(Ui.SECONDARY);
        field.setTextColor(Ui.TEXT);
        field.setTypeface(Ui.REGULAR);
        field.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        field.setMinLines(3);
        field.setGravity(Gravity.TOP | Gravity.START);
        field.setPadding(ui.dp(20), ui.dp(18), ui.dp(20), ui.dp(18));
        field.setBackground(ui.rounded(Ui.GLASS, 20));
        page.addView(field);

        page.addView(ui.caption("Or try one of these"));
        LinearLayout row = null;
        for (int i = 0; i < SUGGESTIONS.length; i++) {
            if (i % 2 == 0) { row = new LinearLayout(this); page.addView(spaced(row, i == 0 ? 0 : 10)); }
            String s = SUGGESTIONS[i];
            TextView chip = ui.text(s, 15, Ui.TEXT, Ui.REGULAR);
            chip.setPadding(ui.dp(18), ui.dp(14), ui.dp(18), ui.dp(14));
            chip.setBackground(ui.rounded(Ui.GLASS, 16));
            chip.setOnClickListener(v -> { field.setText(s); field.setSelection(s.length()); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            if (i % 2 == 0) lp.rightMargin = ui.dp(10);
            row.addView(chip, lp);
        }

        TextView go = primary("Create");
        go.setOnClickListener(v -> {
            String d = field.getText().toString().trim();
            if (d.isEmpty()) { toast("Describe it first"); return; }
            if (prefs().getString("anthropic_key", null) == null) { toast("Add a Claude key first (Settings)"); return; }
            description = d;
            pick(true);
        });
        page.addView(spaced(go, 26));
        show(page, 1);
    }

    // ---------------- 2. pick ----------------

    void pick(boolean fresh) {
        if (fresh) {
            round++;
            int mine = round;
            java.util.Arrays.fill(options, null);
            java.util.Arrays.fill(failed, false);
            chosen = -1;
            CharacterDesigner.design(prefs().getString("anthropic_key", ""), Claude.DEFAULT_MODEL, description,
                    (i, option) -> runOnUiThread(() -> {
                        if (mine != round) return; // an older round finished late
                        options[i] = option;
                        failed[i] = option == null;
                        if (step == 2) renderGrid();
                    }));
        }
        LinearLayout page = column();
        page.addView(ui.text("Pick your favourite", 24, Ui.TEXT, Ui.MEDIUM));
        TextView quote = ui.text("“" + description + "”", 15, Ui.SECONDARY, Ui.REGULAR);
        quote.setPadding(0, ui.dp(8), 0, ui.dp(18));
        page.addView(quote);
        grid = column();
        page.addView(grid);
        TextView note = ui.footnote("Each design acts out listening, transcribing and thinking.");
        note.setPadding(ui.dp(4), ui.dp(12), 0, 0);
        page.addView(note);

        LinearLayout buttons = new LinearLayout(this);
        TextView again = secondary("Try again");
        again.setOnClickListener(v -> pick(true));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.rightMargin = ui.dp(10);
        buttons.addView(again, lp);
        nextButton = primary("Use this one");
        nextButton.setOnClickListener(v -> { if (chosen >= 0 && options[chosen] != null) save(); });
        buttons.addView(nextButton, new LinearLayout.LayoutParams(0, -2, 1));
        page.addView(spaced(buttons, 22));
        show(page, 2);
        renderGrid();
    }

    void renderGrid() {
        grid.removeAllViews();
        LinearLayout row = null;
        for (int i = 0; i < options.length; i++) {
            if (i % 2 == 0) { row = new LinearLayout(this); grid.addView(spaced(row, i == 0 ? 0 : 12)); }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            if (i % 2 == 0) lp.rightMargin = ui.dp(12);
            row.addView(card(i), lp);
        }
        nextButton.setAlpha(chosen >= 0 ? 1f : 0.4f);
    }

    View card(int i) {
        LinearLayout card = column();
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(ui.dp(16), ui.dp(18), ui.dp(16), ui.dp(18));
        android.graphics.drawable.GradientDrawable bg = ui.rounded(i == chosen ? Ui.GLASS_PRESSED : Ui.GLASS, 22);
        if (i == chosen) bg.setStroke(ui.dp(2), Ui.ACCENT);
        card.setBackground(bg);

        JSONObject o = options[i];
        if (o != null) {
            String key = Style.CUSTOM + o.optString("id");
            Style.saveDraft(this, key, o);
            card.addView(livePill(key, 112), new LinearLayout.LayoutParams(ui.dp(112), ui.dp(112)));
            card.addView(centred(ui.text(CharacterDesigner.TAKE_LABELS[i], 16, i == chosen ? Ui.TEXT : Ui.SECONDARY, Ui.MEDIUM), 12));
            card.setOnClickListener(v -> { chosen = i; renderGrid(); });
        } else {
            CharacterView sketching = new CharacterView(this);
            sketching.set(failed[i] ? "Moon" : "Sound bars", Style.Phase.TRANSCRIBE, Ui.SECONDARY, Ui.GLASS);
            card.addView(sketching, new LinearLayout.LayoutParams(ui.dp(112), ui.dp(112)));
            card.addView(centred(ui.text(failed[i] ? "Couldn't draw this one" : "Sketching…", 18, Ui.SECONDARY, Ui.MEDIUM), 12));
            card.addView(centred(ui.text(failed[i] ? "Try again for a new set" : CharacterDesigner.TAKE_LABELS[i], 14, Ui.SECONDARY, Ui.REGULAR), 4));
        }
        return card;
    }

    // ---------------- save ----------------

    /** Saves the chosen design with the characters and selects it. The agent's name is left alone. */
    void save() {
        JSONObject o = options[chosen];
        String key = Style.CUSTOM + o.optString("id");
        String label = description.replaceAll("^(?i)(a|an|the)\\s+", "");
        label = Character.toUpperCase(label.charAt(0)) + label.substring(1);
        if (label.length() > 28) label = label.substring(0, 27).trim() + "…";
        try { o.put("name", label); } catch (Exception ignored) {}
        SharedPreferences p = prefs();
        Style.saveCustom(p, o);
        Style.forget(key);
        p.edit().putString("character", key).putString("last_tab", "Agent").apply();
        FlowService svc = FlowService.instance;
        if (svc != null) svc.main.post(svc::previewPill);
        finish();
    }

    // ---------------- helpers ----------------

    /** A character on a pill-coloured tile that cycles listening → transcribing → thinking. */
    View livePill(String key, int sizeDp) {
        CharacterView face = new CharacterView(this) {
            final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas canvas) {
                Style.Phase ph = Style.Phase.values()[(int) (SystemClock.uptimeMillis() / 2600) % 3];
                int col = Style.color(prefs(), ph);
                bg.setColor(col);
                float r = getWidth() * 0.24f;
                canvas.drawRoundRect(new RectF(0, 0, getWidth(), getHeight()), r, r, bg);
                phase = ph;
                ink = Style.textOn(col);
                paper = col;
                canvas.save();
                canvas.scale(0.72f, 0.72f, getWidth() / 2f, getHeight() / 2f);
                super.onDraw(canvas);
                canvas.restore();
            }
        };
        face.level = MainActivity::fakeVoice;
        face.set(key, Style.Phase.LISTEN, Color.WHITE, Color.BLACK);
        return face;
    }

    TextView centred(TextView t, int topDp) {
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, ui.dp(topDp), 0, 0);
        t.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        return t;
    }

    TextView primary(String label) {
        TextView t = ui.text(label, 17, Color.rgb(24, 18, 44), Ui.MEDIUM);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, ui.dp(16), 0, ui.dp(16));
        t.setBackground(ui.glow(18));
        t.setClickable(true);
        return t;
    }

    TextView secondary(String label) {
        TextView t = ui.text(label, 17, Ui.TEXT, Ui.MEDIUM);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, ui.dp(16), 0, ui.dp(16));
        t.setBackground(ui.rounded(Ui.GLASS, 18));
        t.setClickable(true);
        return t;
    }

    LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    View spaced(View v, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = ui.dp(topDp);
        v.setLayoutParams(lp);
        return v;
    }

    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    SharedPreferences prefs() { return getSharedPreferences("auraflow", MODE_PRIVATE); }
}
