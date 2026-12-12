package com.fasai.auraflow;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A character Claude designed from the wearer's description (see CharacterDesigner): simple shapes
 * on a 24 × 24 grid plus a few motions per state. Drawn by CharacterView like the built-in ones.
 */
class CustomCharacter {
    static class Part {
        String id, kind, role;
        boolean fill;
        float[] n;
        Path path;
        float cx, cy; // centre, for scaling and blinking
    }

    static class Motion {
        String part, type;
        float amount, speed, px, py;
        boolean hasPivot;
    }

    final String id, name, tagline, json;
    final List<Part> parts = new ArrayList<>();
    final Map<Style.Phase, List<Motion>> motions = new EnumMap<>(Style.Phase.class);
    final Map<Style.Phase, String> extras = new EnumMap<>(Style.Phase.class);

    CustomCharacter(JSONObject o) throws Exception {
        json = o.toString();
        id = o.optString("id", "");
        name = o.optString("name", "Custom");
        tagline = o.optString("tagline", "");
        JSONArray ps = o.getJSONArray("parts");
        for (int i = 0; i < ps.length() && parts.size() < 30; i++) {
            Part p = parsePart(ps.getJSONObject(i));
            if (p != null) parts.add(p);
        }
        if (parts.isEmpty()) throw new Exception("no drawable parts");
        motions.put(Style.Phase.LISTEN, parseMotions(o.optJSONArray("listen")));
        motions.put(Style.Phase.TRANSCRIBE, parseMotions(o.optJSONArray("transcribe")));
        motions.put(Style.Phase.THINK, parseMotions(o.optJSONArray("think")));
        extras.put(Style.Phase.TRANSCRIBE, o.optString("transcribe_extra", "none"));
        extras.put(Style.Phase.THINK, o.optString("think_extra", "none"));
    }

    static float clamp(float v) { return Math.max(-2f, Math.min(26f, v)); }

    static Part parsePart(JSONObject o) {
        try {
            Part p = new Part();
            p.id = o.optString("id");
            p.kind = o.getString("kind");
            p.role = o.optString("role", "none");
            p.fill = "fill".equals(o.optString("style"));
            JSONArray a = o.optJSONArray("nums");
            p.n = new float[a == null ? 0 : a.length()];
            for (int i = 0; i < p.n.length; i++) p.n[i] = clamp((float) a.getDouble(i));
            switch (p.kind) {
                case "circle": need(p, 3); p.cx = p.n[0]; p.cy = p.n[1]; break;
                case "ellipse": need(p, 4); p.cx = p.n[0]; p.cy = p.n[1]; break;
                case "line": need(p, 4); p.cx = (p.n[0] + p.n[2]) / 2; p.cy = (p.n[1] + p.n[3]) / 2; break;
                case "rect": need(p, 4); p.cx = p.n[0] + p.n[2] / 2; p.cy = p.n[1] + p.n[3] / 2; break;
                case "path":
                    p.path = parsePath(o.optString("d"));
                    RectF b = new RectF();
                    p.path.computeBounds(b, true);
                    p.cx = b.centerX(); p.cy = b.centerY();
                    break;
                default: return null;
            }
            return p;
        } catch (Exception e) {
            return null; // skip a malformed part rather than lose the character
        }
    }

    static void need(Part p, int count) throws Exception { if (p.n.length < count) throw new Exception("too few numbers"); }

    static List<Motion> parseMotions(JSONArray a) {
        List<Motion> out = new ArrayList<>();
        for (int i = 0; a != null && i < a.length() && out.size() < 4; i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            Motion m = new Motion();
            m.part = o.optString("part", "*");
            m.type = o.optString("type");
            m.amount = (float) o.optDouble("amount", 0);
            m.speed = (float) Math.max(0.1, Math.min(5, o.optDouble("speed", 1)));
            JSONArray pv = o.optJSONArray("pivot");
            if (pv != null && pv.length() >= 2) { m.hasPivot = true; m.px = (float) pv.optDouble(0); m.py = (float) pv.optDouble(1); }
            out.add(m);
        }
        return out;
    }

    private static final Pattern TOKEN = Pattern.compile("[MmLlHhVvQqCcZz]|-?\\d*\\.?\\d+(?:[eE][-+]?\\d+)?");

    /** SVG path data with M, L, H, V, Q, C and Z (absolute or relative). Anything else is skipped. */
    static Path parsePath(String d) {
        Path path = new Path();
        List<String> t = new ArrayList<>();
        Matcher m = TOKEN.matcher(d);
        while (m.find()) t.add(m.group());
        float x = 0, y = 0, sx = 0, sy = 0;
        char cmd = 'M';
        int i = 0;
        while (i < t.size()) {
            String tok = t.get(i);
            if (Character.isLetter(tok.charAt(0))) { cmd = tok.charAt(0); i++; if (cmd == 'Z' || cmd == 'z') { path.close(); x = sx; y = sy; } continue; }
            boolean rel = Character.isLowerCase(cmd);
            try {
                switch (Character.toUpperCase(cmd)) {
                    case 'M': {
                        float nx = f(t, i) + (rel ? x : 0), ny = f(t, i + 1) + (rel ? y : 0); i += 2;
                        path.moveTo(nx, ny); x = sx = nx; y = sy = ny;
                        cmd = rel ? 'l' : 'L'; // further pairs are line-tos
                        break;
                    }
                    case 'L': { float nx = f(t, i) + (rel ? x : 0), ny = f(t, i + 1) + (rel ? y : 0); i += 2; path.lineTo(nx, ny); x = nx; y = ny; break; }
                    case 'H': { float nx = f(t, i) + (rel ? x : 0); i += 1; path.lineTo(nx, y); x = nx; break; }
                    case 'V': { float ny = f(t, i) + (rel ? y : 0); i += 1; path.lineTo(x, ny); y = ny; break; }
                    case 'Q': {
                        float ax = f(t, i) + (rel ? x : 0), ay = f(t, i + 1) + (rel ? y : 0), nx = f(t, i + 2) + (rel ? x : 0), ny = f(t, i + 3) + (rel ? y : 0);
                        i += 4; path.quadTo(ax, ay, nx, ny); x = nx; y = ny; break;
                    }
                    case 'C': {
                        float ax = f(t, i) + (rel ? x : 0), ay = f(t, i + 1) + (rel ? y : 0), bx = f(t, i + 2) + (rel ? x : 0), by = f(t, i + 3) + (rel ? y : 0);
                        float nx = f(t, i + 4) + (rel ? x : 0), ny = f(t, i + 5) + (rel ? y : 0);
                        i += 6; path.cubicTo(ax, ay, bx, by, nx, ny); x = nx; y = ny; break;
                    }
                    default: i++; break;
                }
            } catch (IndexOutOfBoundsException | NumberFormatException e) {
                break;
            }
        }
        return path;
    }

    private static float f(List<String> t, int i) { return clamp(Float.parseFloat(t.get(i))); }

    // ---- drawing ----

    /** Draws on a 24 × 24 grid; the caller has scaled the canvas so one unit = one grid step. */
    void draw(Canvas c, Style.Phase phase, float t, float level, Paint line, Paint fill) {
        List<Motion> ms = motions.get(phase);
        boolean blink = (t % 3.4f) < 0.13f;
        c.save();
        for (Motion m : ms) if (m.part.equals("*")) apply(c, m, t, level, phase, 12, 12);
        for (Part p : parts) {
            c.save();
            for (Motion m : ms) if (m.part.equals(p.id)) apply(c, m, t, level, phase, p.cx, p.cy);
            if ("eye".equals(p.role) && blink) c.scale(1f, 0.15f, p.cx, p.cy);
            if ("mouth".equals(p.role) && phase == Style.Phase.LISTEN && !hasMotion(ms, p.id, "voice_open"))
                c.scale(1f, 0.6f + level * 1.8f, p.cx, p.cy); // every mouth talks along a little
            drawPart(c, p, p.fill ? fill : line);
            c.restore();
        }
        c.restore();
    }

    static boolean hasMotion(List<Motion> ms, String part, String type) {
        for (Motion m : ms) if (m.part.equals(part) && m.type.equals(type)) return true;
        return false;
    }

    void apply(Canvas c, Motion m, float t, float level, Style.Phase phase, float cx, float cy) {
        float px = m.hasPivot ? m.px : cx, py = m.hasPivot ? m.py : cy;
        float wave = (float) Math.sin(t * m.speed * 2 * Math.PI);
        float a = m.amount;
        switch (m.type) {
            case "bob": c.translate(0, wave * Math.min(a, 2.5f)); break;
            case "sway": c.translate(wave * Math.min(a, 2.5f), 0); break;
            case "rotate": c.rotate(wave * Math.min(a, 30f), px, py); break;
            case "pulse": { float s = 1 + wave * Math.min(a, 0.35f); c.scale(s, s, px, py); break; }
            case "voice_open": if (phase == Style.Phase.LISTEN) c.scale(1f, 0.5f + level * 2.2f, px, py); break;
            case "voice_scale": if (phase == Style.Phase.LISTEN) { float s = 1 + level * Math.min(a, 0.4f) * 2; c.scale(s, s, px, py); } break;
            case "look_around": c.translate(wave * Math.min(a, 2f), (float) Math.cos(t * m.speed * 3) * Math.min(a, 2f) * 0.3f); break;
            case "spin": c.rotate((t * m.speed * 360) % 360, px, py); break;
            default: break;
        }
    }

    static void drawPart(Canvas c, Part p, Paint paint) {
        float[] n = p.n;
        switch (p.kind) {
            case "circle": c.drawCircle(n[0], n[1], Math.max(0.2f, n[2]), paint); break;
            case "ellipse": c.drawOval(new RectF(n[0] - n[2], n[1] - n[3], n[0] + n[2], n[1] + n[3]), paint); break;
            case "line": c.drawLine(n[0], n[1], n[2], n[3], paint); break;
            case "rect": { float r = n.length > 4 ? n[4] : 0; c.drawRoundRect(new RectF(n[0], n[1], n[0] + n[2], n[1] + n[3]), r, r, paint); break; }
            case "path": c.drawPath(p.path, paint); break;
            default: break;
        }
    }
}
