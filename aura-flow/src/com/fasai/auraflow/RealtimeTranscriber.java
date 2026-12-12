package com.fasai.auraflow;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Streams 24 kHz mono PCM16 to OpenAI's realtime transcription (gpt-live-transcribe) and reports
 * the transcript while you talk. One instance per dictation: start(), append() audio, finish().
 * Turn detection is off; finish() commits the buffer and waits for the final transcript.
 */
class RealtimeTranscriber implements MiniWebSocket.Listener {
    static final String TAG = FlowService.TAG;
    static final String MODEL = "gpt-live-transcribe";
    static final int SAMPLE_RATE = 24000;

    interface Partial { void onPartial(String textSoFar); }

    private final String apiKey;
    private final List<String> languages, keywords;
    private final Partial partial;
    private final StringBuilder soFar = new StringBuilder();
    private final List<String> pending = new ArrayList<>(); // audio sent before the session is configured
    private final CompletableFuture<String> result = new CompletableFuture<>();
    private MiniWebSocket ws;
    private boolean configured;

    RealtimeTranscriber(String apiKey, List<String> languages, List<String> keywords, Partial partial) {
        this.apiKey = apiKey;
        this.languages = languages;
        this.keywords = keywords;
        this.partial = partial;
    }

    /** Opens the connection on a background thread; audio appended meanwhile is queued. */
    void start() {
        Thread t = new Thread(() -> {
            try {
                Map<String, String> headers = new HashMap<>();
                headers.put("Authorization", "Bearer " + apiKey);
                MiniWebSocket socket = new MiniWebSocket("api.openai.com", "/v1/realtime?intent=transcription", headers, this);
                synchronized (this) { ws = socket; }
            } catch (Exception e) {
                result.completeExceptionally(e);
            }
        }, "realtime-connect");
        t.setDaemon(true);
        t.start();
    }

    synchronized void append(byte[] pcm, int length) {
        if (result.isDone()) return;
        String b64 = Base64.getEncoder().encodeToString(length == pcm.length ? pcm : java.util.Arrays.copyOf(pcm, length));
        String event = "{\"type\":\"input_audio_buffer.append\",\"audio\":\"" + b64 + "\"}";
        if (!configured) { pending.add(event); return; }
        send(event);
    }

    /** Commits the audio and waits for the final transcript. Throws if streaming failed. */
    String finish(long timeoutMs) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        synchronized (this) {
            // If the session never got configured, there is nothing to commit; let the caller fall back.
            while (!configured && !result.isDone() && System.currentTimeMillis() < deadline) wait(50);
            if (!configured) throw new Exception("realtime session not ready");
            send("{\"type\":\"input_audio_buffer.commit\"}");
        }
        try {
            return result.get(Math.max(1, deadline - System.currentTimeMillis()), TimeUnit.MILLISECONDS);
        } finally {
            close();
        }
    }

    synchronized void close() {
        if (ws != null) ws.close();
        if (!result.isDone()) result.completeExceptionally(new Exception("closed"));
    }

    private void send(String event) {
        try {
            ws.sendText(event);
        } catch (Exception e) {
            result.completeExceptionally(e);
        }
    }

    @Override public void onText(String text) {
        try {
            JSONObject e = new JSONObject(text);
            String type = e.optString("type");
            switch (type) {
                case "session.created":
                    configure();
                    break;
                case "conversation.item.input_audio_transcription.delta":
                    String so;
                    synchronized (this) { soFar.append(e.optString("delta")); so = soFar.toString(); }
                    partial.onPartial(so);
                    break;
                case "conversation.item.input_audio_transcription.completed":
                    result.complete(e.optString("transcript"));
                    break;
                case "conversation.item.input_audio_transcription.failed":
                case "error":
                    Log.w(TAG, "realtime " + type + ": " + text);
                    result.completeExceptionally(new Exception(type + ": " + e.optJSONObject("error")));
                    break;
                default:
                    break;
            }
        } catch (Exception ex) {
            Log.w(TAG, "bad realtime event: " + text, ex);
        }
    }

    private synchronized void configure() throws Exception {
        JSONObject transcription = new JSONObject().put("model", MODEL);
        if (!languages.isEmpty()) transcription.put("languages", new JSONArray(languages));
        if (!keywords.isEmpty()) transcription.put("keywords", new JSONArray(keywords)); // spell these our way
        JSONObject input = new JSONObject()
                .put("format", new JSONObject().put("type", "audio/pcm").put("rate", SAMPLE_RATE))
                .put("transcription", transcription)
                .put("turn_detection", JSONObject.NULL);
        JSONObject update = new JSONObject()
                .put("type", "session.update")
                .put("session", new JSONObject()
                        .put("type", "transcription")
                        .put("audio", new JSONObject().put("input", input)));
        send(update.toString());
        for (String event : pending) send(event);
        pending.clear();
        configured = true;
        notifyAll();
    }

    @Override public void onClosed(String reason) {
        if (!result.isDone()) {
            Log.w(TAG, "realtime connection closed: " + reason);
            result.completeExceptionally(new Exception("closed: " + reason));
        }
        synchronized (this) { notifyAll(); }
    }
}
