package com.fasai.auraflow;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;

/**
 * Line-drawn, animated characters for the status pill. Everything is drawn on a 24×24 grid and
 * scaled. While listening, the drawing reacts to the microphone level (0..1).
 */
class CharacterView extends View {
    interface Level { float get(); }

    String character = "";
    CustomCharacter custom; // set when the character was designed from a description
    Style.Phase phase = Style.Phase.LISTEN;
    Level level = () -> 0f;
    int ink = 0xFFFFFFFF, paper = 0xFF000000;

    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private float u, t, lv;

    CharacterView(Context c) {
        super(c);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
        fill.setStyle(Paint.Style.FILL);
    }

    void set(String character, Style.Phase phase, int ink, int paper) {
        this.character = character;
        this.custom = character.startsWith(Style.CUSTOM) ? Style.custom(getContext(), character) : null;
        this.phase = phase == null ? Style.Phase.LISTEN : phase;
        this.ink = ink;
        this.paper = paper;
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        u = Math.min(getWidth(), getHeight()) / 24f;
        t = SystemClock.uptimeMillis() / 1000f;
        float target = phase == Style.Phase.LISTEN ? Math.max(0f, Math.min(1f, level.get())) : 0f;
        lv += (target - lv) * 0.35f; // smooth so it doesn't flicker
        line.setColor(ink);
        line.setStrokeWidth(1.7f * u);
        fill.setColor(ink);
        c.save();
        c.translate((getWidth() - 24 * u) / 2, (getHeight() - 24 * u) / 2);
        switch (character) {
            case "Cat": cat(c); break;
            case "Robot": robot(c); break;
            case "Bunny": bunny(c); break;
            case "Conductor": conductor(c); break;
            case "Sound bars": bars(c); break;
            case "Moon": moon(c); break;
            default:
                if (custom != null) {
                    c.save();
                    c.scale(u, u);
                    Paint l = new Paint(line);
                    l.setStrokeWidth(1.7f);
                    custom.draw(c, phase, t, lv, l, fill);
                    c.restore();
                    String extra = custom.extras.get(phase);
                    if (extra != null) customExtra(c, extra);
                }
                break;
        }
        c.restore();
        postInvalidateOnAnimation();
    }

    // ---- characters ----

    private void cat(Canvas c) {
        float twitch = phase == Style.Phase.LISTEN ? lv * 1.2f : 0;
        // ears
        path.reset();
        path.moveTo(x(6.2f), y(9.5f)); path.lineTo(x(6.5f - twitch), y(3.5f - twitch)); path.lineTo(x(10.5f), y(6.6f));
        path.moveTo(x(17.8f), y(9.5f)); path.lineTo(x(17.5f + twitch), y(3.5f - twitch)); path.lineTo(x(13.5f), y(6.6f));
        c.drawPath(path, line);
        c.drawCircle(x(12), y(13.5f), 7 * u, line);
        eyes(c, 9.4f, 14.6f, 12.3f);
        // whiskers
        c.drawLine(x(3.5f), y(14.5f), x(7f), y(15f), line);
        c.drawLine(x(20.5f), y(14.5f), x(17f), y(15f), line);
        mouth(c, 12, 16.6f);
        extras(c, 19.5f);
    }

    private void robot(Canvas c) {
        c.drawRoundRect(new RectF(x(5), y(8), x(19), y(20)), 2.2f * u, 2.2f * u, line);
        c.drawLine(x(12), y(8), x(12), y(5), line);
        boolean blink = phase == Style.Phase.THINK && ((int) (t * 3)) % 2 == 0;
        if (blink) c.drawCircle(x(12), y(3.6f), 1.5f * u, fill); else c.drawCircle(x(12), y(3.6f), 1.2f * u, line);
        // square eyes, looking around while thinking
        float look = phase == Style.Phase.THINK ? (float) Math.sin(t * 2.5) * 1.2f : 0;
        c.drawRect(x(8.3f + look), y(11.2f), x(10.3f + look), y(13.2f), fill);
        c.drawRect(x(13.7f + look), y(11.2f), x(15.7f + look), y(13.2f), fill);
        if (phase == Style.Phase.LISTEN) {
            for (int i = 0; i < 3; i++) {
                float h = 0.4f + lv * (1.4f + (float) Math.sin(t * 14 + i * 2) * 0.6f);
                c.drawLine(x(9.5f + i * 2.5f), y(16.5f - h), x(9.5f + i * 2.5f), y(16.5f + h), line);
            }
        } else {
            c.drawLine(x(9), y(16.5f), x(15), y(16.5f), line);
        }
        if (phase == Style.Phase.TRANSCRIBE) { // scanning line
            float sy = 9.5f + (float) ((t * 6) % 9.5);
            Paint thin = new Paint(line);
            thin.setStrokeWidth(0.9f * u);
            c.drawLine(x(6.2f), y(sy), x(17.8f), y(sy), thin);
        }
    }

    private void bunny(Canvas c) {
        float wiggle = phase == Style.Phase.LISTEN ? lv * 12 : (float) Math.sin(t * 2) * 4;
        c.save(); c.rotate(-8 - wiggle, x(9), y(10)); c.drawOval(new RectF(x(7.3f), y(1.5f), x(10.7f), y(10.5f)), line); c.restore();
        c.save(); c.rotate(8 + wiggle, x(15), y(10)); c.drawOval(new RectF(x(13.3f), y(1.5f), x(16.7f), y(10.5f)), line); c.restore();
        c.drawCircle(x(12), y(15.5f), 6.3f * u, line);
        eyes(c, 9.6f, 14.4f, 14.3f);
        c.drawCircle(x(12), y(16.6f), 0.7f * u, fill); // nose
        mouth(c, 12, 18.6f);
        extras(c, 20f);
    }

    private void conductor(Canvas c) {
        c.drawCircle(x(9), y(5), 2.2f * u, line);              // head
        c.drawLine(x(9), y(7.2f), x(9), y(15.5f), line);        // body
        c.drawLine(x(9), y(15.5f), x(6.5f), y(21.5f), line);    // legs
        c.drawLine(x(9), y(15.5f), x(11.5f), y(21.5f), line);
        c.drawLine(x(9), y(10), x(5.5f), y(13), line);          // left arm
        float speed = phase == Style.Phase.LISTEN ? 4 + lv * 10 : phase == Style.Phase.TRANSCRIBE ? 9 : 1.5f;
        float swing = phase == Style.Phase.THINK ? 0.15f : 0.55f + lv * 0.3f;
        double a = -0.6 + Math.sin(t * speed) * swing;           // right arm angle
        float hx = 9 + (float) Math.cos(a) * 5, hy = 10 + (float) Math.sin(a) * 5;
        c.drawLine(x(9), y(10), x(hx), y(hy), line);
        Paint baton = new Paint(line);
        baton.setStrokeWidth(1.1f * u);
        c.drawLine(x(hx), y(hy), x(hx + (float) Math.cos(a - 0.5) * 5), y(hy + (float) Math.sin(a - 0.5) * 5), baton);
        if (phase != Style.Phase.LISTEN) { // a note floating up
            float p = (float) ((t * 0.8) % 1.0);
            float nx = 18.5f, ny = 18 - p * 12;
            c.drawCircle(x(nx), y(ny), 1.2f * u, fill);
            c.drawLine(x(nx + 1.1f), y(ny), x(nx + 1.1f), y(ny - 4), line);
        }
    }

    private void bars(Canvas c) {
        for (int i = 0; i < 5; i++) {
            float h;
            if (phase == Style.Phase.LISTEN) h = 1 + lv * (6 + 2.5f * (float) Math.sin(t * 13 + i * 1.7));
            else if (phase == Style.Phase.TRANSCRIBE) h = 2 + 4 * (0.5f + 0.5f * (float) Math.sin(t * 6 - i * 0.9));
            else h = 1 + 1.2f * (0.5f + 0.5f * (float) Math.sin(t * 4 - i * 1.3));
            float bx = 4 + i * 4;
            Paint thick = new Paint(line);
            thick.setStrokeWidth(2.4f * u);
            c.drawLine(x(bx), y(12 - h), x(bx), y(12 + h), thick);
        }
    }

    private void moon(Canvas c) {
        float r = 6.5f;
        if (phase == Style.Phase.LISTEN) { // glow that grows with your voice
            Paint ring = new Paint(line);
            ring.setStrokeWidth(0.9f * u);
            c.drawCircle(x(12), y(12), (r + 1.5f + lv * 3) * u, ring);
        }
        c.drawCircle(x(12), y(12), r * u, fill);
        float shift = phase == Style.Phase.TRANSCRIBE ? (float) Math.sin(t * 1.8) * 9 : phase == Style.Phase.THINK ? 4.5f : 3.5f;
        Paint shadow = new Paint(fill);
        shadow.setColor(paper);
        c.drawCircle(x(12 + shift), y(12 - 1), (r - 0.3f) * u, shadow);
        c.drawCircle(x(12), y(12), r * u, line);
        if (phase == Style.Phase.THINK) { // twinkling stars
            for (int i = 0; i < 3; i++) {
                float a = (float) (0.5 + 0.5 * Math.sin(t * 4 + i * 2.1));
                float sx = new float[]{3.5f, 20.5f, 19f}[i], sy = new float[]{5f, 6.5f, 19.5f}[i];
                star(c, sx, sy, 0.6f + a * 1.1f);
            }
        }
    }

    // ---- shared bits ----

    private void eyes(Canvas c, float lx, float rx, float ey) {
        boolean blink = (t % 3.2f) < 0.13f;
        float dx = phase == Style.Phase.THINK ? (float) Math.sin(t * 2.2) * 0.8f : 0;
        float dy = phase == Style.Phase.TRANSCRIBE ? 0.7f : 0;
        if (blink) {
            c.drawLine(x(lx - 1), y(ey), x(lx + 1), y(ey), line);
            c.drawLine(x(rx - 1), y(ey), x(rx + 1), y(ey), line);
        } else {
            c.drawCircle(x(lx + dx), y(ey + dy), 1.05f * u, fill);
            c.drawCircle(x(rx + dx), y(ey + dy), 1.05f * u, fill);
        }
    }

    /** Opens with the mic level while listening; a small smile otherwise. */
    private void mouth(Canvas c, float mx, float my) {
        if (phase == Style.Phase.LISTEN && lv > 0.05f) {
            float h = 0.4f + lv * 2.2f;
            c.drawOval(new RectF(x(mx - 1.3f), y(my - h / 2), x(mx + 1.3f), y(my + h / 2)), line);
        } else {
            path.reset();
            path.moveTo(x(mx - 1.6f), y(my - 0.4f));
            path.quadTo(x(mx - 0.8f), y(my + 0.8f), x(mx), y(my - 0.1f));
            path.quadTo(x(mx + 0.8f), y(my + 0.8f), x(mx + 1.6f), y(my - 0.4f));
            c.drawPath(path, line);
        }
    }

    /** A pencil while transcribing, thought dots while thinking. */
    private void extras(Canvas c, float baseY) {
        if (phase == Style.Phase.TRANSCRIBE) {
            float wx = (float) Math.sin(t * 9) * 1.2f;
            c.drawLine(x(18.5f + wx), y(baseY + 2.5f), x(22f + wx), y(baseY - 1.5f), line);
        } else if (phase == Style.Phase.THINK) {
            int n = (int) (t * 2.5) % 4;
            for (int i = 0; i < n; i++) c.drawCircle(x(17.5f + i * 2.2f), y(4.2f - i * 0.6f), (0.6f + i * 0.2f) * u, fill);
        }
    }

    /** The props a designed character can ask for, drawn in the top-right corner. */
    private void customExtra(Canvas c, String kind) {
        switch (kind) {
            case "pencil": {
                float wx = (float) Math.sin(t * 9) * 1.2f;
                c.drawLine(x(18.5f + wx), y(22f), x(22f + wx), y(18f), line);
                break;
            }
            case "dots": {
                int n = (int) (t * 2.5) % 4;
                for (int i = 0; i < n; i++) c.drawCircle(x(17.5f + i * 2.2f), y(4.2f - i * 0.6f), (0.6f + i * 0.2f) * u, fill);
                break;
            }
            case "note": {
                float p = (float) ((t * 0.8) % 1.0), ny = 20 - p * 16;
                c.drawCircle(x(20.5f), y(ny), 1.1f * u, fill);
                c.drawLine(x(21.5f), y(ny), x(21.5f), y(ny - 3.5f), line);
                break;
            }
            case "stars":
                for (int i = 0; i < 2; i++) star(c, i == 0 ? 3f : 21f, i == 0 ? 4f : 6f, 0.6f + 1.1f * (float) (0.5 + 0.5 * Math.sin(t * 4 + i * 2.1)));
                break;
            default: break;
        }
    }

    private void star(Canvas c, float sx, float sy, float r) {
        c.drawLine(x(sx - r), y(sy), x(sx + r), y(sy), line);
        c.drawLine(x(sx), y(sy - r), x(sx), y(sy + r), line);
    }

    private float x(float v) { return v * u; }
    private float y(float v) { return v * u; }
}
