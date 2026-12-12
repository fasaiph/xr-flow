package com.fasai.auraflow;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The wearer's shared Mem0 memory (the same space their other Claudes use), so the agent on the
 * glasses knows what they've told Claude elsewhere and vice versa. Memories it writes are tagged
 * "[xr-flow]". Raw HTTP against api.mem0.ai v3.
 */
final class Mem0 {
    static final String BASE = "https://api.mem0.ai";
    static final String TAG = "[xr-flow] ";

    /** PINs, passwords, codes and card numbers never go into memory. */
    static final Pattern SECRET = Pattern.compile(
            "(?i)\\b(pin|passcode|password|passwd|pass code|secret|otp|one-time code|cvv|security code)\\b|\\d[\\d\\s-]{3,}\\d");

    static boolean looksSecret(String text) { return SECRET.matcher(text).find(); }

    /** The most relevant memories for a query (memory text only). */
    static List<String> search(String key, String userId, String query, int topK) throws Exception {
        JSONObject body = new JSONObject()
                .put("query", query)
                .put("filters", new JSONObject().put("user_id", userId))
                .put("top_k", topK);
        JSONObject res = post(key, "/v3/memories/search/", body, 8_000);
        List<String> out = new ArrayList<>();
        JSONArray results = res.optJSONArray("results");
        for (int i = 0; results != null && i < results.length(); i++) {
            String m = results.getJSONObject(i).optString("memory");
            if (!m.isEmpty()) out.add(m);
        }
        return out;
    }

    /** Stores one fact as written (no extraction), tagged as coming from XR Flow. */
    static void add(String key, String userId, String fact) throws Exception {
        JSONObject body = new JSONObject()
                .put("messages", new JSONArray().put(new JSONObject().put("role", "user").put("content", TAG + fact)))
                .put("user_id", userId)
                .put("infer", false)
                .put("metadata", new JSONObject().put("project", "xr-flow"));
        post(key, "/v3/memories/add/", body, 10_000);
    }

    static JSONObject post(String key, String path, JSONObject body, int timeoutMs) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(BASE + path).openConnection();
        c.setDoOutput(true);
        c.setConnectTimeout(timeoutMs);
        c.setReadTimeout(timeoutMs);
        c.setRequestProperty("Authorization", "Token " + key);
        c.setRequestProperty("Content-Type", "application/json");
        c.setRequestProperty("Accept", "application/json");
        try (OutputStream out = c.getOutputStream()) { out.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
        int status = c.getResponseCode();
        String text = Claude.readAll(status < 400 ? c.getInputStream() : c.getErrorStream());
        if (status >= 400) throw new Exception("Mem0 HTTP " + status + ": " + text);
        return text.trim().startsWith("{") ? new JSONObject(text) : new JSONObject().put("results", new JSONArray(text));
    }
}
