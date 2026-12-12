package com.fasai.auraflow;

import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Words the transcriber should spell our way (sent as gpt-live-transcribe "keywords"), and the
 * agent's name, which turns "Hey <name>, ..." into an agent request.
 */
final class Vocabulary {
    static final String DEFAULT_AGENT = "Claude";
    static final int MAX_KEYWORDS = 60;

    /** XREAL Aura, Android XR and app vocabulary. */
    static final String[] XR_WORDS = {
            "XREAL", "XREAL Aura", "Project Aura", "XREAL One", "XREAL One Pro", "XREAL Eye", "XREAL Beam Pro",
            "X1S", "Android XR", "Gemini", "XR Flow", "Agent for XR",
            "auto spatialization", "spatialization", "spatial computing", "spatial panel", "spatial audio",
            "Home Space", "Full Space", "passthrough", "optical see-through", "electrochromic dimming",
            "6DoF", "3DoF", "field of view", "FOV", "hand tracking", "pinch", "puck", "trackpad",
            "OpenXR", "Jetpack XR", "SceneCore", "ARCore", "Unity", "spatial anchors", "head tracking",
            "Claude", "Claude Code", "Anthropic", "Wispr Flow",
    };

    static String agentName(SharedPreferences p) {
        String n = p.getString("agent_name", "").trim();
        return n.isEmpty() ? DEFAULT_AGENT : n;
    }

    static List<String> customWords(SharedPreferences p) {
        List<String> out = new ArrayList<>();
        for (String w : p.getString("custom_words", "").split("[,\\n]")) if (!w.trim().isEmpty()) out.add(w.trim());
        return out;
    }

    /** Agent name and the user's own words first, so they survive the cap. */
    static List<String> keywords(SharedPreferences p) {
        Set<String> all = new LinkedHashSet<>();
        all.add(agentName(p));
        all.addAll(customWords(p));
        for (String w : XR_WORDS) all.add(w);
        List<String> out = new ArrayList<>();
        for (String w : all) {
            String clean = w.replaceAll("[<>\\r\\n]", " ").trim(); // the API rejects these characters
            if (!clean.isEmpty() && out.size() < MAX_KEYWORDS) out.add(clean);
        }
        return out;
    }

    static final Set<String> GREETINGS = Set.of("hey", "hi", "hello", "okay", "ok", "yo");

    /**
     * If the transcript starts with a greeting and the agent's name (or "Claude"), returns the
     * request that follows; otherwise null. Longer names are matched loosely so a near-miss
     * spelling ("Jarviss") still counts.
     */
    /** Which name agentRequest matched: the custom name, or DEFAULT_AGENT ("Claude"). Null if none. */
    static String matchedName(String transcript, String agentName) {
        if (agentRequest(transcript, agentName) == null) return null;
        String[] words = transcript.trim().split("\\s+");
        String[] nameWords = agentName.trim().split("\\s+");
        StringBuilder heard = new StringBuilder();
        for (int i = 1; i <= nameWords.length && i < words.length; i++) heard.append(norm(words[i]));
        return similar(heard.toString(), norm(agentName)) ? agentName : DEFAULT_AGENT;
    }

    static String agentRequest(String transcript, String agentName) {
        String[] words = transcript.trim().split("\\s+");
        if (words.length < 3 || !GREETINGS.contains(norm(words[0]))) return null;
        for (String name : new String[]{agentName, DEFAULT_AGENT}) {
            String[] nameWords = name.trim().split("\\s+");
            int n = nameWords.length;
            if (words.length <= 1 + n) continue;
            StringBuilder heard = new StringBuilder();
            for (int i = 1; i <= n; i++) heard.append(norm(words[i]));
            if (similar(heard.toString(), norm(name))) {
                StringBuilder rest = new StringBuilder();
                for (int i = 1 + n; i < words.length; i++) rest.append(i > 1 + n ? " " : "").append(words[i]);
                String request = rest.toString().replaceFirst("^[,.!:;\\s]+", "").trim();
                return request.isEmpty() ? null : request;
            }
        }
        return null;
    }

    static String norm(String s) { return s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", ""); }

    /**
     * Exact for names under 6 letters (otherwise "Nova" would also catch "Hey Nora, ..." meant for a
     * friend; the keywords list keeps short names spelled right). One typo from 6 letters, two from 9.
     */
    static boolean similar(String heard, String name) {
        if (heard.equals(name)) return true;
        int allowed = name.length() >= 9 ? 2 : name.length() >= 6 ? 1 : 0;
        return allowed > 0 && Math.abs(heard.length() - name.length()) <= allowed && distance(heard, name) <= allowed;
    }

    static int distance(String a, String b) {
        int[] prev = new int[b.length() + 1], cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++)
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
            int[] t = prev; prev = cur; cur = t;
        }
        return prev[b.length()];
    }
}
