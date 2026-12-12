package com.fasai.auraflow;

import android.content.SharedPreferences;
import android.graphics.Color;

/** Pill colours (one per state) and the animated characters drawn by CharacterView. */
class Style {
    enum Phase { LISTEN, TRANSCRIBE, THINK }

    /** Name, colour. Bright on purpose: the Aura's display is additive, so dark colours vanish. */
    static final Object[][] COLORS = {
            {"Violet", Color.rgb(170, 130, 255)}, {"Pink", Color.rgb(255, 80, 120)},
            {"Sky", Color.rgb(90, 190, 255)}, {"Mint", Color.rgb(90, 230, 170)},
            {"Sun", Color.rgb(255, 205, 70)}, {"Coral", Color.rgb(255, 130, 90)},
            {"White", Color.rgb(245, 245, 255)},
    };

    static final String[] PHASE_NAMES = {"Listening", "Transcribing", "Thinking (agent)"};
    static final int[] DEFAULT_COLORS = {Color.rgb(255, 80, 120), Color.rgb(120, 200, 255), Color.rgb(170, 130, 255)};

    static final String[] CHARACTERS = {"Cat", "Robot", "Bunny", "Conductor", "Sound bars", "Moon"};

    static String key(Phase p) { return "pill_color_" + p.name().toLowerCase(); }

    static int color(SharedPreferences prefs, Phase p) { return prefs.getInt(key(p), DEFAULT_COLORS[p.ordinal()]); }

    /** Characters designed from a description are stored as JSON and chosen as "custom:<id>". */
    static final String CUSTOM = "custom:";
    private static final java.util.Map<String, CustomCharacter> cache = new java.util.HashMap<>();

    /** The chosen character, or "" for the classic text symbols. */
    static String character(SharedPreferences p) {
        String name = p.getString("character", "");
        for (String c : CHARACTERS) if (c.equals(name)) return c;
        if (name.startsWith(CUSTOM) && customs(p).containsKey(name)) return name;
        return "";
    }

    /** Saved designed characters, by "custom:<id>", newest first. */
    static java.util.LinkedHashMap<String, org.json.JSONObject> customs(SharedPreferences p) {
        java.util.LinkedHashMap<String, org.json.JSONObject> out = new java.util.LinkedHashMap<>();
        try {
            org.json.JSONArray a = new org.json.JSONArray(p.getString("custom_characters", "[]"));
            for (int i = 0; i < a.length(); i++) out.put(CUSTOM + a.getJSONObject(i).getString("id"), a.getJSONObject(i));
        } catch (Exception ignored) {}
        return out;
    }

    static void saveCustom(SharedPreferences p, org.json.JSONObject character) {
        try {
            org.json.JSONArray a = new org.json.JSONArray(p.getString("custom_characters", "[]")), out = new org.json.JSONArray();
            out.put(character);
            for (int i = 0; i < a.length() && out.length() < 12; i++)
                if (!a.getJSONObject(i).optString("id").equals(character.optString("id"))) out.put(a.getJSONObject(i));
            p.edit().putString("custom_characters", out.toString()).apply();
        } catch (Exception ignored) {}
    }

    static void deleteCustom(SharedPreferences p, String key) {
        try {
            org.json.JSONArray a = new org.json.JSONArray(p.getString("custom_characters", "[]")), out = new org.json.JSONArray();
            for (int i = 0; i < a.length(); i++) if (!(CUSTOM + a.getJSONObject(i).optString("id")).equals(key)) out.put(a.getJSONObject(i));
            SharedPreferences.Editor e = p.edit().putString("custom_characters", out.toString());
            if (key.equals(p.getString("character", ""))) e.putString("character", "");
            e.apply();
        } catch (Exception ignored) {}
    }

    static CustomCharacter custom(android.content.Context ctx, String key) {
        synchronized (cache) {
            if (cache.containsKey(key)) return cache.get(key);
            org.json.JSONObject o = customs(ctx.getSharedPreferences("auraflow", android.content.Context.MODE_PRIVATE)).get(key);
            CustomCharacter c = null;
            try { if (o != null) c = new CustomCharacter(o); } catch (Exception ignored) {}
            if (c != null) cache.put(key, c);
            return c;
        }
    }

    /** Lets a design be drawn before it is saved (the options in CreateActivity). */
    static void saveDraft(android.content.Context ctx, String key, org.json.JSONObject o) {
        synchronized (cache) {
            if (!cache.containsKey(key)) try { cache.put(key, new CustomCharacter(o)); } catch (Exception ignored) {}
        }
    }

    static void forget(String key) { synchronized (cache) { cache.remove(key); } }

    /** Renames a created agent (its name is also its "Hey <name>"). */
    static void rename(SharedPreferences p, String key, String name) {
        org.json.JSONObject o = customs(p).get(key);
        if (o == null) return;
        try { o.put("name", name); } catch (Exception ignored) {}
        try {
            org.json.JSONArray a = new org.json.JSONArray(p.getString("custom_characters", "[]")), out = new org.json.JSONArray();
            for (int i = 0; i < a.length(); i++) out.put(key.equals(CUSTOM + a.getJSONObject(i).optString("id")) ? o : a.getJSONObject(i));
            p.edit().putString("custom_characters", out.toString()).apply();
        } catch (Exception ignored) {}
        forget(key);
    }

    /** Display name for a built-in or designed character. */
    static String displayName(SharedPreferences p, String key) {
        if (!key.startsWith(CUSTOM)) return key;
        org.json.JSONObject o = customs(p).get(key);
        return o == null ? "" : o.optString("name");
    }

    /** Black ink on light pills, white on the rest. */
    static int textOn(int bg) {
        double lum = 0.299 * Color.red(bg) + 0.587 * Color.green(bg) + 0.114 * Color.blue(bg);
        return lum > 190 ? Color.BLACK : Color.WHITE;
    }
}
