package com.fasai.auraflow;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.util.Log;

import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The agent's voice. Natural voices come from OpenAI text-to-speech (gpt-4o-mini-tts), streamed as raw
 * 24 kHz PCM so playback starts before the whole sentence is generated. "system" is the glasses' own
 * Android voice, which works offline and is the automatic fallback.
 * Note: OpenAI lists gpt-4o-mini-tts as deprecated, shutting down 2027-01-06; after that every request
 * fails and the fallback takes over until this moves to their realtime voice API.
 */
final class Speech {
    static final String TAG = FlowService.TAG;
    static final String MODEL = "gpt-4o-mini-tts";
    static final String SYSTEM = "system";
    static final String DEFAULT_VOICE = "marin";
    static final int RATE = 24000;

    /** id, label, detail. marin and cedar are the ones OpenAI recommends for quality. */
    static final String[][] VOICES = {
            {"marin", "Marin", "Most natural"},
            {"cedar", "Cedar", "Most natural"},
            {"coral", "Coral", null},
            {"sage", "Sage", null},
            {"ash", "Ash", null},
            {"verse", "Verse", null},
            {SYSTEM, "Glasses voice", "Built in, works offline"},
    };

    static final String STYLE = "Speak naturally and warmly, like a helpful friend talking in a quiet room. Relaxed pace, "
            + "conversational intonation, no announcer voice.";

    static final ExecutorService player = Executors.newSingleThreadExecutor();
    static volatile int generation;
    static volatile AudioTrack track;

    static String voice(SharedPreferences p) { return p.getString("voice", DEFAULT_VOICE); }

    /** Speaks with the chosen voice. Replaces anything already speaking. */
    static void speak(Context ctx, String text) { speak(ctx, text, null); }

    static void speak(Context ctx, String text, String voiceOverride) {
        SharedPreferences p = ctx.getSharedPreferences("auraflow", Context.MODE_PRIVATE);
        String voice = voiceOverride != null ? voiceOverride : voice(p);
        String key = p.getString("openai_key", null);
        stop();
        int mine = ++generation;
        if (SYSTEM.equals(voice) || key == null) { system(text); return; }
        player.execute(() -> {
            try {
                stream(key, voice, text, mine);
            } catch (Exception e) {
                Log.w(TAG, "natural voice failed, using the glasses voice: " + e.getMessage());
                if (mine == generation) system(text);
            }
        });
    }

    static void stream(String key, String voice, String text, int mine) throws Exception {
        long t0 = System.currentTimeMillis();
        HttpURLConnection c = (HttpURLConnection) new URL("https://api.openai.com/v1/audio/speech").openConnection();
        c.setDoOutput(true);
        c.setConnectTimeout(8_000);
        c.setReadTimeout(20_000);
        c.setRequestProperty("Authorization", "Bearer " + key);
        c.setRequestProperty("Content-Type", "application/json");
        JSONObject body = new JSONObject()
                .put("model", MODEL)
                .put("voice", voice)
                .put("input", text.length() > 4000 ? text.substring(0, 4000) : text)
                .put("instructions", STYLE)
                .put("response_format", "pcm");
        try (OutputStream out = c.getOutputStream()) { out.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
        int status = c.getResponseCode();
        if (status >= 400) throw new Exception("HTTP " + status + ": " + Claude.readAll(c.getErrorStream()));

        int min = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioTrack t = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(Math.max(min, RATE)) // about half a second
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build();
        if (mine != generation) { t.release(); return; }
        track = t;
        t.play();
        byte[] buf = new byte[4800];
        int carry = -1; // PCM16 frames must stay aligned across reads
        boolean first = true;
        try (InputStream in = c.getInputStream()) {
            int n;
            while ((n = in.read(buf, carry >= 0 ? 1 : 0, buf.length - 1)) > 0) {
                if (mine != generation) return;
                if (carry >= 0) { buf[0] = (byte) carry; n += 1; carry = -1; }
                if (n % 2 == 1) { carry = buf[n - 1] & 0xff; n -= 1; }
                if (first) { Log.i(TAG, "voice " + voice + " started after " + (System.currentTimeMillis() - t0) + " ms"); first = false; }
                t.write(buf, 0, n);
            }
        }
        // Let the buffered tail play out, then release unless something newer took over.
        Thread.sleep(600);
        if (mine == generation) { t.stop(); t.release(); track = null; }
    }

    static void system(String text) {
        FlowService svc = FlowService.instance;
        if (svc != null && svc.tts != null) svc.tts.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "auraflow");
    }

    static boolean speaking() {
        FlowService svc = FlowService.instance;
        return track != null || (svc != null && svc.tts != null && svc.tts.isSpeaking());
    }

    /** Stops whatever is speaking (a tap on the volume buttons). */
    static void stop() {
        generation++;
        AudioTrack t = track;
        track = null;
        if (t != null) { try { t.pause(); t.flush(); t.release(); } catch (Exception ignored) {} }
        FlowService svc = FlowService.instance;
        if (svc != null && svc.tts != null) svc.tts.stop();
    }
}
