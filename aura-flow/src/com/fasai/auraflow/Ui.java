package com.fasai.auraflow;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * XR Flow's small design kit. On the Aura's additive display black is see-through, so a
 * dark-grey fill reads as frosted glass; the only accent is the icon's glow (sun → pink → violet).
 */
final class Ui {
    static final int TEXT = Color.rgb(246, 244, 255);
    static final int SECONDARY = Color.rgb(160, 156, 182);
    static final int GLASS = Color.rgb(30, 28, 40);
    static final int GLASS_PRESSED = Color.rgb(44, 41, 58);
    static final int HAIRLINE = Color.rgb(52, 49, 66);
    static final int SUN = Color.rgb(255, 226, 122), PINK = Color.rgb(255, 143, 184), VIOLET = Color.rgb(124, 92, 255);
    static final int ACCENT = Color.rgb(201, 184, 255); // lilac for checkmarks and small accents
    static final int GOOD = Color.rgb(120, 225, 165), WARN = Color.rgb(255, 196, 110);

    static final Typeface REGULAR = Typeface.create("sans-serif", Typeface.NORMAL);
    static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    final Context c;
    Ui(Context c) { this.c = c; }

    int dp(float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    TextView text(String s, float sp, int color, Typeface face) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(face);
        return t;
    }

    TextView title(String s) { TextView t = text(s, 34, TEXT, MEDIUM); t.setLetterSpacing(-0.01f); return t; }

    /** Small caption above a group, sentence case. */
    TextView caption(String s) {
        TextView t = text(s, 14, SECONDARY, MEDIUM);
        t.setPadding(dp(18), dp(26), dp(18), dp(8));
        return t;
    }

    /** Small explanation below a group. */
    TextView footnote(String s) {
        TextView t = text(s, 13, SECONDARY, REGULAR);
        t.setLineSpacing(0, 1.2f);
        t.setPadding(dp(18), dp(8), dp(18), 0);
        return t;
    }

    GradientDrawable rounded(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    GradientDrawable glow(float radiusDp) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{SUN, PINK, VIOLET});
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    /** A glass group: rows stacked with hairline dividers inside one rounded surface. */
    LinearLayout group(View... rows) {
        LinearLayout g = new LinearLayout(c);
        g.setOrientation(LinearLayout.VERTICAL);
        g.setBackground(rounded(GLASS, 20));
        g.setClipToOutline(true);
        for (View r : rows) addToGroup(g, r);
        return g;
    }

    void addToGroup(LinearLayout g, View row) {
        if (g.getChildCount() > 0) {
            View line = new View(c);
            line.setBackgroundColor(HAIRLINE);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, dp(0.6f)));
            lp.leftMargin = dp(18);
            g.addView(line, lp);
        }
        g.addView(row);
    }

    /** A list row: title, optional detail under it, and an optional trailing view. */
    LinearLayout row(String title, String detail, View trailing) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(dp(58));
        r.setPadding(dp(18), dp(12), dp(16), dp(12));
        LinearLayout texts = new LinearLayout(c);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(text(title, 17, TEXT, REGULAR));
        if (detail != null) {
            TextView d = text(detail, 13, SECONDARY, REGULAR);
            d.setPadding(0, dp(4), 0, 0);
            d.setTag("detail");
            texts.addView(d);
        }
        r.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        if (trailing != null) r.addView(trailing);
        return r;
    }

    /** Makes a row respond to presses with a subtle glass highlight. */
    <T extends View> T pressable(T v, View.OnClickListener l) {
        v.setClickable(true);
        v.setOnClickListener(l);
        v.setOnTouchListener((view, e) -> {
            int a = e.getActionMasked();
            if (a == android.view.MotionEvent.ACTION_DOWN || a == android.view.MotionEvent.ACTION_HOVER_ENTER) view.setBackgroundColor(GLASS_PRESSED);
            else if (a == android.view.MotionEvent.ACTION_UP || a == android.view.MotionEvent.ACTION_CANCEL || a == android.view.MotionEvent.ACTION_HOVER_EXIT) view.setBackgroundColor(Color.TRANSPARENT);
            return false;
        });
        return v;
    }

    TextView check(boolean on) {
        TextView t = text(on ? "✓" : "", 19, ACCENT, MEDIUM);
        t.setGravity(Gravity.CENTER);
        t.setMinWidth(dp(28));
        return t;
    }

    TextView chevronDetail(String s) {
        TextView t = text(s, 15, SECONDARY, REGULAR);
        t.setPadding(dp(8), 0, 0, 0);
        return t;
    }

    /** A pill-shaped switch; the track glows when on. */
    static class Toggle extends View {
        boolean on;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Toggle(Context c, boolean on) { super(c); this.on = on; }
        @Override protected void onMeasure(int w, int h) {
            float d = getResources().getDisplayMetrics().density;
            setMeasuredDimension(Math.round(52 * d), Math.round(32 * d));
        }
        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight(), r = h / 2;
            RectF track = new RectF(0, 0, w, h);
            if (on) p.setShader(new LinearGradient(0, 0, w, h, new int[]{SUN, PINK, VIOLET}, null, Shader.TileMode.CLAMP));
            else { p.setShader(null); p.setColor(Color.rgb(64, 61, 80)); }
            canvas.drawRoundRect(track, r, r, p);
            p.setShader(null);
            p.setColor(Color.WHITE);
            float inset = h * 0.1f, knob = r - inset;
            canvas.drawCircle(on ? w - r : r, r, knob, p);
        }
    }

    /** Segmented control: a glass track with the selected segment lit. */
    LinearLayout segmented(String[] labels, String selected, java.util.function.Consumer<String> onPick) {
        LinearLayout track = new LinearLayout(c);
        track.setOrientation(LinearLayout.HORIZONTAL);
        track.setBackground(rounded(GLASS, 16));
        track.setPadding(dp(4), dp(4), dp(4), dp(4));
        for (String l : labels) {
            boolean on = l.equals(selected);
            TextView seg = text(l, 15, on ? Color.rgb(24, 18, 44) : SECONDARY, MEDIUM);
            seg.setGravity(Gravity.CENTER);
            seg.setPadding(dp(18), dp(10), dp(18), dp(10));
            if (on) seg.setBackground(glow(12));
            seg.setClickable(true);
            seg.setOnClickListener(v -> onPick.accept(l));
            track.addView(seg, new LinearLayout.LayoutParams(0, -2, 1));
        }
        return track;
    }

    /** Circular colour swatch; the selected one gets a white ring. */
    View swatch(int color, boolean on) {
        View v = new View(c) {
            final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas canvas) {
                float cx = getWidth() / 2f, cy = getHeight() / 2f, r = Math.min(cx, cy);
                if (on) {
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(dp(2));
                    p.setColor(TEXT);
                    canvas.drawCircle(cx, cy, r - dp(1), p);
                }
                p.setStyle(Paint.Style.FILL);
                p.setColor(color);
                canvas.drawCircle(cx, cy, on ? r - dp(5) : r - dp(3), p);
            }
        };
        return v;
    }

    View space(float dpHeight) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(dpHeight)));
        return v;
    }
}
