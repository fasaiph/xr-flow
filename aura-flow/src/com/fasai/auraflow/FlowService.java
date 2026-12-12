package com.fasai.auraflow;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.media.ToneGenerator;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Wispr-style dictation for the XREAL Aura.
 * Controls (both volume buttons together, read through InputHelper since Android XR hides keys from
 * accessibility services): hold = talk, release = send; tap = stop everything. Say "Hey Claude, ..."
 * to hand the request to Agent for XR instead of typing it. Audio streams to OpenAI while you talk (live text in the pill), then
 * Claude cleans up the transcript (if an Anthropic key is set) and it is typed at the cursor.
 *
 *   adb logcat -s AuraFlow
 *   adb shell am broadcast -a com.fasai.auraflow.SET_KEY --es key <openai key>   (see setup.sh)
 *   adb shell am broadcast -a com.fasai.auraflow.TOGGLE                           (same as a tap, for testing)
 *   adb shell am broadcast -a com.fasai.auraflow.SET_PTT --ei code 353            (push-to-talk key code, -1 = none,
 *                                                                                  -2 = both volume buttons together, the default)
 *   adb shell am broadcast -a com.fasai.auraflow.SET_LANG --es lang en,th         (dictation languages; "" = auto-detect;
 *                                                                                  normally set in the XR Flow app)
 *   adb shell am broadcast -a com.fasai.auraflow.SET_CLAUDE_KEY --es key <anthropic key>
 *   adb shell am broadcast -a com.fasai.auraflow.SET_CLEANUP --ez on true [--es model claude-opus-5-5]
 *   adb shell am broadcast -a com.fasai.auraflow.AGENT [--es request "open Chrome"]   (agent mode; same as a four-finger tap)
 *   adb shell am broadcast -a com.fasai.auraflow.DUMP                             (log the screen as the agent sees it)
 *
 * Agent for XR: start a dictation with "Hey Claude, ..." and say what to do. Tap to stop it.
 */
public class FlowService extends AccessibilityService {
    static volatile FlowService instance; // for MainActivity's status list
    static final String TAG = "AuraFlow";
    static final String UPLOAD_MODEL = "gpt-4o-transcribe"; // fallback when streaming fails
    static final int CHUNK_BYTES = 4800;                     // 100 ms of 24 kHz mono PCM16
    static final long MAX_RECORDING_MS = 120_000;
    static final long MIN_RECORDING_MS = 400;

    enum State { IDLE, RECORDING, TRANSCRIBING, AGENT }
    enum Mode { DICTATE, AGENT, CONFIRM }
    static final long TAP_MS = 400;   // a press shorter than this is a tap = stop everything
    int generation;                   // bumped by every recording and every kill; stale results are dropped

    final Handler main = new Handler(Looper.getMainLooper());
    final ExecutorService worker = Executors.newSingleThreadExecutor();
    /**
     * Each agent request runs on a fresh thread of its own: a spoken "yes" must be transcribed while the agent
     * waits for it, and a new request must never queue behind a stopped one that's still finishing.
     */
    volatile Thread agentThread;
    /** Bumped when a run starts or is stopped; a run whose number is stale no longer touches the controls. */
    volatile int agentRun;
    State state = State.IDLE;
    Mode mode = Mode.DICTATE;
    volatile boolean agentCancelled;
    volatile java.util.concurrent.CompletableFuture<Boolean> pendingConfirm;
    android.speech.tts.TextToSpeech tts;
    AudioRecord audio;
    Thread audioThread;
    ByteArrayOutputStream pcm;
    RealtimeTranscriber streaming;
    long recordingStartedAt;
    long lastTapAt;
    volatile int peakAmplitude;
    volatile float micLevel; // 0..1, drives the character while listening
    long pttPressedAt;
    boolean logAllKeys = false;
    static final int KEY_VOLUMEDOWN = 114, KEY_VOLUMEUP = 115, PTT_VOLUME_CHORD = -2;
    boolean volUpDown, volDownDown, chordActive;
    long volUpAt, volDownAt;
    ToneGenerator tones;
    TextView pill;
    android.widget.FrameLayout pillLayer;

    final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if ("com.fasai.auraflow.SET_KEY".equals(i.getAction())) {
                prefs().edit().putString("openai_key", i.getStringExtra("key")).apply();
                Log.i(TAG, "OpenAI key saved");
            } else if ("com.fasai.auraflow.SET_MEM0_KEY".equals(i.getAction())) {
                prefs().edit().putString("mem0_key", i.getStringExtra("key"))
                        .putString("mem0_user", i.hasExtra("user") ? i.getStringExtra("user") : "mem0-mcp").apply();
                Log.i(TAG, "Mem0 key saved (user " + prefs().getString("mem0_user", "") + ")");
            } else if ("com.fasai.auraflow.SET_CLAUDE_KEY".equals(i.getAction())) {
                prefs().edit().putString("anthropic_key", i.getStringExtra("key")).apply();
                Log.i(TAG, "Anthropic key saved");
            } else if ("com.fasai.auraflow.SET_CLEANUP".equals(i.getAction())) {
                SharedPreferences.Editor ed = prefs().edit().putBoolean("cleanup", i.getBooleanExtra("on", true));
                if (i.hasExtra("model")) ed.putString("cleanup_model", i.getStringExtra("model"));
                ed.apply();
                Log.i(TAG, "cleanup " + prefs().getBoolean("cleanup", true) + " with " + prefs().getString("cleanup_model", Claude.DEFAULT_MODEL));
            } else if ("com.fasai.auraflow.TOGGLE".equals(i.getAction())) {
                toggle();
            } else if ("com.fasai.auraflow.AGENT".equals(i.getAction())) {
                if (i.hasExtra("request")) runAgent(i.getStringExtra("request")); else agentTrigger();
            } else if ("com.fasai.auraflow.PTT".equals(i.getAction())) {
                onPtt(i.getBooleanExtra("down", false), SystemClock.uptimeMillis()); // testing: the volume chord without hands
            } else if ("com.fasai.auraflow.SAY".equals(i.getAction())) {
                Speech.speak(FlowService.this, i.getStringExtra("text"), i.getStringExtra("voice"));
            } else if ("com.fasai.auraflow.PREVIEW".equals(i.getAction())) {
                previewPill();
            } else if ("com.fasai.auraflow.OPEN_APP".equals(i.getAction())) {
                String id = i.hasExtra("id") ? i.getStringExtra("id") : XrApps.current(prefs());
                if (id != null) new Thread(() -> XrApps.openAndEnter(FlowService.this, id)).start();
            } else if ("com.fasai.auraflow.DUMP".equals(i.getAction())) {
                String screen = new Agent(agentHost(), "", "", "", "").readScreen();
                for (String line : screen.split("\n")) Log.i(TAG, "SCREEN " + line);
            } else if ("com.fasai.auraflow.SET_LANG".equals(i.getAction())) {
                prefs().edit().putString("languages", i.getStringExtra("lang") == null ? "" : i.getStringExtra("lang")).apply();
                Log.i(TAG, "languages = " + MainActivity.chosenLanguages(prefs()) + " (empty = auto-detect)");
            } else if ("com.fasai.auraflow.SET_PTT".equals(i.getAction())) {
                prefs().edit().putInt("ptt_code", i.getIntExtra("code", -1)).apply();
                Log.i(TAG, "push-to-talk key code = " + prefs().getInt("ptt_code", -1));
            }
        }
    };

    SharedPreferences prefs() { return getSharedPreferences("auraflow", MODE_PRIVATE); }

    @Override protected void onServiceConnected() {
        IntentFilter f = new IntentFilter();
        f.addAction("com.fasai.auraflow.SET_KEY");
        f.addAction("com.fasai.auraflow.TOGGLE");
        f.addAction("com.fasai.auraflow.AGENT");
        f.addAction("com.fasai.auraflow.DUMP");
        f.addAction("com.fasai.auraflow.OPEN_APP");
        f.addAction("com.fasai.auraflow.SET_MEM0_KEY");
        f.addAction("com.fasai.auraflow.PREVIEW");
        f.addAction("com.fasai.auraflow.SAY");
        f.addAction("com.fasai.auraflow.PTT");
        f.addAction("com.fasai.auraflow.SET_PTT");
        f.addAction("com.fasai.auraflow.SET_LANG");
        f.addAction("com.fasai.auraflow.SET_CLAUDE_KEY");
        f.addAction("com.fasai.auraflow.SET_CLEANUP");
        // Only adb (the shell user holds DUMP) may send these; other apps on the device cannot.
        registerReceiver(receiver, f, "android.permission.DUMP", null, Context.RECEIVER_EXPORTED);
        instance = this;


        tones = new ToneGenerator(AudioManager.STREAM_MUSIC, 60);
        startHelperConnection();
        XrApps.startServer(this);
        tts = new android.speech.tts.TextToSpeech(this, status -> {
            if (status == android.speech.tts.TextToSpeech.SUCCESS) tts.setLanguage(java.util.Locale.US);
        });
        Log.i(TAG, "ready; OpenAI key " + (prefs().getString("openai_key", null) == null ? "MISSING (run setup.sh)" : "set")
                + ", Claude cleanup " + (prefs().getString("anthropic_key", null) == null ? "off (no Anthropic key)" : "on"));
    }

    volatile boolean connected = true;
    volatile boolean helperConnected;

    // Reads button events from InputHelper (runs as the shell user; see start-helper.sh). Reconnects forever.
    void startHelperConnection() {
        Thread t = new Thread(() -> {
            boolean warned = false;
            while (connected) {
                try (java.net.Socket s = new java.net.Socket("127.0.0.1", InputHelper.PORT);
                     java.io.BufferedReader in = new java.io.BufferedReader(new java.io.InputStreamReader(s.getInputStream()))) {
                    Log.i(TAG, "connected to input helper");
                    helperConnected = true;
                    warned = false;
                    String line;
                    while ((line = in.readLine()) != null) {
                        String[] parts = line.split("\t");
                        if (parts.length != 3) continue;
                        String device = parts[0];
                        int code = Integer.parseInt(parts[1]), value = Integer.parseInt(parts[2]);
                        main.post(() -> onHelperKey(device, code, value));
                    }
                } catch (Exception e) {
                    helperConnected = false;
                    if (!warned) Log.w(TAG, "input helper not reachable (run start-helper.sh): " + e.getMessage());
                    warned = true;
                }
                SystemClock.sleep(2000);
            }
        }, "input-helper");
        t.setDaemon(true);
        t.start();
    }

    void onHelperKey(String device, int code, int value) {
        if (value == 2) return; // auto-repeat
        if (logAllKeys) Log.i(TAG, "KEY code=" + code + (value == 1 ? " DOWN" : " UP") + " device=\"" + device + "\"");
        int ptt = prefs().getInt("ptt_code", PTT_VOLUME_CHORD);
        long now = SystemClock.uptimeMillis();
        if (ptt == PTT_VOLUME_CHORD) {
            // Both volume buttons pressed within 250 ms of each other act as one push-to-talk button.
            if (code == KEY_VOLUMEUP) { volUpDown = value == 1; if (volUpDown) volUpAt = now; }
            else if (code == KEY_VOLUMEDOWN) { volDownDown = value == 1; if (volDownDown) volDownAt = now; }
            else return;
            boolean both = volUpDown && volDownDown && Math.abs(volUpAt - volDownAt) < 250;
            if (both && !chordActive) { chordActive = true; onPtt(true, now); }
            else if (chordActive && !(volUpDown && volDownDown)) { chordActive = false; onPtt(false, now); }
            return;
        }
        if (code != ptt) return;
        onPtt(value == 1, now);
    }

    /**
     * The volume chord is the only control. Hold = talk (release to send). Tap = stop everything.
     * While the agent asks for confirmation: hold and say "yes" to approve; a tap is "no".
     * A press always starts listening, whatever was running: it stops that first, so XR Flow can never
     * get stuck. Recording starts on press so no words are lost; a press released within TAP_MS is a tap.
     */
    void onPtt(boolean down, long now) {
        if (down) {
            pttPressedAt = now;
            if (pendingConfirm != null && !pendingConfirm.isDone() && state == State.AGENT) {
                mode = Mode.CONFIRM; startRecording(); return;
            }
            pressStoppedSomething = state != State.IDLE || Speech.speaking();
            if (pressStoppedSomething) stopAll();
            mode = Mode.DICTATE;
            startRecording();
            if (state != State.RECORDING) { state = State.IDLE; kill(); } // mic failed: at least leave things clean
            return;
        }
        if (state != State.RECORDING) return;
        if (now - pttPressedAt < TAP_MS) {
            if (mode == Mode.CONFIRM) { discardRecording(); answerConfirm(pendingConfirm, false); }
            else if (!pressStoppedSomething && mode == Mode.DICTATE && lastDictationRaw != null && pttPressedAt - lastDictationAt < REDIRECT_MS) {
                discardRecording();
                redirectLastDictation();
            } else kill();
            return;
        }
        stopAndTranscribe();
    }

    boolean pressStoppedSomething;

    // ---- smart mode ----

    static final long REDIRECT_MS = 3000;
    String lastDictationRaw, lastFieldBefore;
    long lastDictationAt;
    AccessibilityNodeInfo lastField;
    boolean lastUndoable;

    /** "That was a command": takes back the text just typed (when the field allows it) and hands the words to the agent. */
    void redirectLastDictation() {
        String raw = lastDictationRaw;
        lastDictationRaw = null;
        if (lastUndoable && lastField != null) {
            try {
                lastField.refresh();
                Bundle args = new Bundle();
                args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, lastFieldBefore);
                lastField.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
            } catch (Exception e) {
                Log.w(TAG, "undo failed: " + e.getMessage());
            }
        }
        Log.i(TAG, "smart mode: redirected last dictation to the agent (" + (lastUndoable ? "text removed" : "text kept") + ")");
        runAgent(raw);
    }

    /**
     * A cheap local check so plain dictation skips the routing call entirely: only words that start like an
     * instruction ("open…", "can you search…", "build me…") are worth asking Claude about.
     */
    static final java.util.regex.Pattern COMMAND_START = java.util.regex.Pattern.compile(
            "^\\W*(?:(?:ok(?:ay)?|hey|so|um+|uh+|please)[,\\s]+)*(?:(?:can|could|would|will) you\\s+|i want you to\\s+|i need you to\\s+|let'?s\\s+)?"
            + "(?:please\\s+)?(open|launch|start|close|quit|search|find|look ?up|google|build|make|create|go|take me|navigate|turn|switch|set|change|"
            + "show|play|pause|stop|delete|remove|send|call|text|reply|scroll|tap|click|press|select|copy|paste|undo|save|share|install|add|"
            + "read|summari[sz]e|translate|move|resize|minimi[sz]e|remind|book|order|buy|check|update|fix|edit)\\b",
            java.util.regex.Pattern.CASE_INSENSITIVE);

    static boolean soundsLikeCommand(String text) { return COMMAND_START.matcher(text).find(); }

    static class Focus {
        boolean editable, claudeApp;
        String describe = "";
    }

    /** What is selected right now, described for the routing call. */
    Focus focus() {
        Focus f = new Focus();
        try {
            AccessibilityNodeInfo n = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
            String pkg = n == null ? null : String.valueOf(n.getPackageName());
            f.editable = n != null && (n.isEditable() || String.valueOf(n.getClassName()).contains("EditText"));
            f.claudeApp = "com.anthropic.claude".equals(pkg);
            if (!f.editable) { f.describe = "No text field is selected."; return f; }
            String app = pkg;
            try { app = getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(pkg, 0)).toString(); } catch (Exception ignored) {}
            CharSequence hint = n.getHintText(), text = n.getText();
            String so = text == null || n.isShowingHintText() ? "" : text.toString();
            if (so.length() > 300) so = "…" + so.substring(so.length() - 300);
            f.describe = "App: " + app + "\nSelected field: " + String.valueOf(n.getClassName()).replaceAll(".*\\.", "")
                    + (hint != null ? " (placeholder: \"" + hint + "\")" : "")
                    + (n.getContentDescription() != null ? " labelled \"" + n.getContentDescription() + "\"" : "")
                    + "\nText already in the field: " + (so.isEmpty() ? "(empty)" : "\"" + so + "\"");
        } catch (Exception e) {
            f.describe = "Unknown.";
        }
        return f;
    }

    /** Tap: stop the agent, cancel a recording or transcription, stop speaking, clear the pill. */
    void kill() {
        stopAll();
        showPill("■ Stopped", Color.rgb(255, 170, 60));
        main.postDelayed(this::hideIfIdle, 1200);
    }

    /** Stops everything and returns to idle, without touching the pill. */
    void stopAll() {
        generation++;
        agentCancelled = true;
        if (pendingConfirm != null) pendingConfirm.complete(false);
        Speech.stop();
        if (state == State.RECORDING) discardRecording();
        if (state == State.TRANSCRIBING) state = State.IDLE;
        Log.i(TAG, "killed (state " + state + ")");
        if (state == State.AGENT) agentRun++;
        Thread t = agentThread;
        if (t != null) { agentThread = null; Claude.abort(t); } // actually stop it, mid-request if need be
        state = State.IDLE;
    }

    final Runnable maxRecording = () -> { if (state == State.RECORDING) stopAndTranscribe(); };

    void discardRecording() {
        main.removeCallbacks(maxRecording);
        if (audio != null) { try { audio.stop(); } catch (Exception ignored) {} audio.release(); audio = null; }
        if (streaming != null) { streaming.close(); streaming = null; }
        state = State.IDLE;
    }

    void toggle() {
        if (pendingConfirm != null) { pendingConfirm.complete(false); return; }
        switch (state) {
            case IDLE: mode = Mode.DICTATE; startRecording(); break;
            case RECORDING: stopAndTranscribe(); break;
            case TRANSCRIBING: Log.i(TAG, "busy transcribing, tap ignored"); break;
            case AGENT: kill(); break;
        }
    }

    /** AGENT broadcast (testing): start listening for an agent request, send it, or stop a running agent. */
    void agentTrigger() {
        switch (state) {
            case IDLE: mode = Mode.AGENT; startRecording(); break;
            case RECORDING: stopAndTranscribe(); break;
            case AGENT:
                agentCancelled = true;
                if (pendingConfirm != null) pendingConfirm.complete(false);
                showPill("Stopping…", Color.rgb(255, 170, 60));
                break;
            default: break;
        }
    }

    void startRecording() {
        String key = prefs().getString("openai_key", null);
        if (key == null) {
            Log.w(TAG, "no OpenAI key; run setup.sh");
            showPill("XR Flow: no API key", Color.rgb(255, 170, 60));
            main.postDelayed(this::hideIfIdle, 2500);
            return;
        }
        int minBuf = AudioRecord.getMinBufferSize(RealtimeTranscriber.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        try {
            audio = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RealtimeTranscriber.SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(minBuf, CHUNK_BYTES * 4));
            audio.startRecording();
        } catch (Exception ex) {
            Log.e(TAG, "could not start recording", ex);
            if (audio != null) { audio.release(); audio = null; }
            showPill("Mic unavailable", Color.rgb(255, 90, 90));
            main.postDelayed(this::hideIfIdle, 2500);
            return;
        }
        state = State.RECORDING;
        generation++;
        recordingStartedAt = SystemClock.uptimeMillis();
        peakAmplitude = 0;
        pcm = new ByteArrayOutputStream();
        streaming = new RealtimeTranscriber(key, MainActivity.transcriptionLanguages(prefs()), Vocabulary.keywords(prefs()), soFar -> main.post(() -> {
            if (state == State.RECORDING) showPill((mode == Mode.AGENT ? "✦ " : "● ") + tail(soFar), mode == Mode.AGENT ? AGENT_COLOR : LISTEN_COLOR);
        }));
        streaming.start();

        AudioRecord rec = audio;
        RealtimeTranscriber stream = streaming;
        ByteArrayOutputStream buffer = pcm;
        audioThread = new Thread(() -> {
            byte[] chunk = new byte[CHUNK_BYTES];
            while (rec.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) {
                int n = rec.read(chunk, 0, chunk.length);
                if (n <= 0) continue;
                int chunkPeak = 0;
                for (int i = 0; i + 1 < n; i += 2) {
                    int sample = Math.abs((short) ((chunk[i] & 0xff) | (chunk[i + 1] << 8)));
                    if (sample > chunkPeak) chunkPeak = sample;
                }
                if (chunkPeak > peakAmplitude) peakAmplitude = chunkPeak;
                micLevel = Math.min(1f, chunkPeak / 9000f);
                buffer.write(chunk, 0, n);
                stream.append(chunk, n);
            }
        }, "audio");
        audioThread.start();

        tones.startTone(ToneGenerator.TONE_PROP_BEEP, 120);
        showPill(mode == Mode.CONFIRM ? "? Say yes to approve" : mode == Mode.AGENT ? "✦ Agent listening" : "● Listening",
                mode == Mode.CONFIRM ? CONFIRM_COLOR : mode == Mode.AGENT ? AGENT_COLOR : LISTEN_COLOR);
        main.postDelayed(maxRecording, MAX_RECORDING_MS);
        Log.i(TAG, "recording (streaming)");
    }

    static String tail(String s) {
        s = s.trim();
        return s.length() <= 48 ? s : "…" + s.substring(s.length() - 47);
    }

    void stopAndTranscribe() {
        long duration = SystemClock.uptimeMillis() - recordingStartedAt;
        if (audio == null || streaming == null) { Log.w(TAG, "nothing was recording"); discardRecording(); hidePill(); return; }
        try { audio.stop(); } catch (Exception ex) { Log.w(TAG, "stop failed", ex); }
        try { audioThread.join(500); } catch (InterruptedException ignored) {}
        audio.release();
        audio = null;
        main.removeCallbacks(maxRecording);
        tones.startTone(ToneGenerator.TONE_PROP_ACK, 150);
        Log.i(TAG, "stopped after " + duration + " ms, peak amplitude " + peakAmplitude);

        RealtimeTranscriber stream = streaming;
        streaming = null;
        java.util.concurrent.CompletableFuture<Boolean> confirmFor = mode == Mode.CONFIRM ? pendingConfirm : null;
        if (duration < MIN_RECORDING_MS || peakAmplitude == 0) {
            Log.w(TAG, peakAmplitude == 0 ? "recording was silent (mic blocked?)" : "too short, ignored");
            stream.close();
            state = State.IDLE;
            if (mode == Mode.CONFIRM) { answerConfirm(confirmFor, false); return; }
            showPill(peakAmplitude == 0 ? "Mic heard nothing" : "Too short", Color.rgb(255, 170, 60));
            main.postDelayed(this::hideIfIdle, 2000);
            return;
        }

        state = State.TRANSCRIBING;
        showPill("… Transcribing", TRANSCRIBE_COLOR);
        String openaiKey = prefs().getString("openai_key", "");
        String claudeKey = prefs().getString("anthropic_key", null);
        boolean agent = mode == Mode.AGENT;
        boolean cleanup = !agent && claudeKey != null && prefs().getBoolean("cleanup", true);
        String cleanupModel = prefs().getString("cleanup_model", Claude.DEFAULT_MODEL);
        byte[] recorded = pcm.toByteArray();
        boolean confirming = mode == Mode.CONFIRM;
        int gen = generation;
        Focus focus = focus();
        boolean smart = prefs().getBoolean("smart_mode", true);
        worker.execute(() -> {
            long t0 = SystemClock.uptimeMillis();
            String text = null;
            try {
                text = stream.finish(5000).trim();
                Log.i(TAG, "streamed transcript ready " + (SystemClock.uptimeMillis() - t0) + " ms after stop: \"" + text + "\"");
            } catch (Exception ex) {
                Log.w(TAG, "streaming failed (" + ex.getMessage() + "), uploading instead");
                try {
                    text = transcribeFile(wav(recorded), openaiKey).trim();
                    Log.i(TAG, "uploaded transcript ready " + (SystemClock.uptimeMillis() - t0) + " ms after stop: \"" + text + "\"");
                } catch (Exception ex2) {
                    Log.e(TAG, "transcription failed", ex2);
                }
            }
            if (gen != generation) { Log.i(TAG, "result dropped (stopped)"); return; }
            if (confirming) {
                boolean yes = text != null && YES.matcher(text).find();
                Log.i(TAG, "confirmation heard \"" + text + "\" -> " + (yes ? "approved" : "declined"));
                main.post(() -> answerConfirm(confirmFor, yes));
                return;
            }
            String spoken = text;
            String name = Vocabulary.agentName(prefs());
            String heyRequest = text == null ? null : Vocabulary.agentRequest(text, name);
            // In the Claude app's message box, "Hey Claude, ..." is meant for the Claude app, not the agent.
            if (heyRequest != null && focus.claudeApp && Vocabulary.DEFAULT_AGENT.equals(Vocabulary.matchedName(text, name))) heyRequest = null;
            String agentRequest = agent ? text : heyRequest;
            boolean polished = false;
            if (agentRequest == null && smart && text != null && !text.isEmpty()) {
                if (!focus.editable) {
                    agentRequest = text; // nowhere to type, so it must be for the agent
                    Log.i(TAG, "smart mode: no text field, agent");
                } else if (!focus.claudeApp && claudeKey != null && soundsLikeCommand(text)) {
                    long t1 = SystemClock.uptimeMillis();
                    main.post(() -> showPill("✎ " + tail(spoken), TRANSCRIBE_COLOR));
                    try {
                        JSONObject r = Claude.route(claudeKey, cleanupModel, text, focus.describe, cleanup);
                        if (r != null) {
                            String routed = r.optString("text", text).trim();
                            if ("agent".equals(r.optString("mode"))) agentRequest = routed.isEmpty() ? text : routed;
                            else if (!routed.isEmpty()) { text = routed; polished = cleanup; }
                            Log.i(TAG, "smart mode: " + r.optString("mode") + " in " + (SystemClock.uptimeMillis() - t1) + " ms: \"" + routed + "\"");
                        }
                    } catch (Exception ex) {
                        Log.w(TAG, "smart mode failed, dictating: " + ex.getMessage());
                    }
                }
            }
            if (gen != generation) { Log.i(TAG, "result dropped (stopped)"); return; }
            if (text != null && !text.isEmpty() && agentRequest != null) {
                String request = agentRequest;
                main.post(() -> { state = State.IDLE; runAgent(request); });
                return;
            }
            if (text != null && !text.isEmpty() && cleanup && !polished) {
                String raw = text;
                main.post(() -> showPill("✎ " + tail(raw), TRANSCRIBE_COLOR));
                long t1 = SystemClock.uptimeMillis();
                try {
                    String cleaned = Claude.cleanup(claudeKey, cleanupModel, text);
                    if (cleaned != null) text = cleaned;
                    Log.i(TAG, "cleaned in " + (SystemClock.uptimeMillis() - t1) + " ms: \"" + text + "\"");
                } catch (Exception ex) {
                    Log.w(TAG, "cleanup failed, typing raw transcript: " + ex.getMessage());
                }
            }
            String result = text;
            main.post(() -> {
                if (gen != generation) { Log.i(TAG, "result dropped (stopped)"); return; }
                state = State.IDLE;
                if (result != null && !result.isEmpty()) {
                    lastUndoable = false;
                    insertText(result);
                    lastDictationRaw = spoken;          // a tap in the next few seconds sends these words to the agent
                    lastDictationAt = SystemClock.uptimeMillis();
                    hidePill();
                } else {
                    showPill(result != null ? "Heard nothing" : "Transcription failed", Color.rgb(255, 90, 90));
                    main.postDelayed(this::hideIfIdle, 2500);
                }
            });
        });
    }

    /** Hands a yes/no back to the agent, unless that question already timed out or the agent was stopped. */
    void answerConfirm(java.util.concurrent.CompletableFuture<Boolean> question, boolean yes) {
        if (question != null && question == pendingConfirm && !question.isDone()) {
            state = State.AGENT;
            question.complete(yes);
            showPill(yes ? "✦ Approved" : "✦ Cancelled", AGENT_COLOR);
        } else {
            Log.i(TAG, "confirmation answer arrived after the question closed");
            state = State.IDLE;
            hidePill();
        }
    }

    static final int AGENT_COLOR = Color.rgb(170, 130, 255);
    static final int CONFIRM_COLOR = Color.rgb(255, 200, 80);
    static final java.util.regex.Pattern YES = java.util.regex.Pattern.compile(
            "^\\W*(yes|yeah|yep|yup|sure|do it|go ahead|confirm|approved?|okay|ok)\\b", java.util.regex.Pattern.CASE_INSENSITIVE);

    Agent.Host agentHost() { return agentHost(agentRun); }

    Agent.Host agentHost(int run) {
        return new Agent.Host() {
            public AccessibilityService service() { return FlowService.this; }
            public void status(String text) { main.post(() -> showPill("✦ " + tail(text), AGENT_COLOR)); }
            public boolean cancelled() { return agentCancelled || run != agentRun; }
            public void typeInto(AccessibilityNodeInfo field, String text) {
                java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
                main.post(() -> { insertInto(field, text); done.countDown(); });
                try { done.await(3, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
            }
            public boolean confirm(String question) {
                java.util.concurrent.CompletableFuture<Boolean> answer = new java.util.concurrent.CompletableFuture<>();
                pendingConfirm = answer;
                main.post(() -> {
                    showPill("? " + tail(question) + "  (hold & say yes · tap = no)", CONFIRM_COLOR);
                    speak(question);
                });
                try {
                    return answer.get(60, java.util.concurrent.TimeUnit.SECONDS);
                } catch (Exception timeout) {
                    return false;
                } finally {
                    pendingConfirm = null;
                }
            }
        };
    }

    static final long FOLLOW_UP_MS = 5 * 60_000;
    volatile JSONArray agentHistory;
    volatile long agentHistoryAt;
    volatile String agentHistorySetup;

    void runAgent(String request) {
        String claudeKey = prefs().getString("anthropic_key", null);
        if (claudeKey == null) {
            showPill("Agent needs an Anthropic key", Color.rgb(255, 170, 60));
            main.postDelayed(this::hideIfIdle, 2500);
            return;
        }
        state = State.AGENT;
        agentCancelled = false;
        int run = ++agentRun;
        Log.i(TAG, "agent request: \"" + request + "\"");
        showPill("✦ " + tail(request), AGENT_COLOR);
        String model = prefs().getString("agent_model", Claude.DEFAULT_MODEL);
        String effort = prefs().getString("agent_effort", "low");
        String mem0Key = prefs().getString("mem0_key", null), mem0User = prefs().getString("mem0_user", "mem0-mcp");
        String name = Vocabulary.agentName(prefs());
        // Follow-ups within FOLLOW_UP_MS continue the same conversation; after that it starts fresh. Claude only
        // accepts its earlier thinking if everything before it is sent exactly as before, so a changed setup (a
        // new agent name, model or memory on/off) also starts fresh.
        String setup = name + "|" + model + "|" + effort + "|" + (mem0Key != null);
        long now = SystemClock.uptimeMillis();
        JSONArray saved = agentHistory != null && now - agentHistoryAt < FOLLOW_UP_MS && setup.equals(agentHistorySetup)
                && agentHistory.toString().length() < 400_000 ? agentHistory : null;
        JSONArray history;
        try { history = saved == null ? null : new JSONArray(saved.toString()); } // a copy: a stopped run can't touch the saved one
        catch (Exception e) { history = null; }
        Log.i(TAG, history == null ? "agent: new conversation" : "agent: follow-up (" + history.length() + " messages)");
        JSONArray followUp = history;
        Thread t = new Thread(() -> {
            String answer;
            Agent agent = new Agent(agentHost(run), claudeKey, model, effort, name, followUp, mem0Key, mem0User);
            try {
                answer = agent.run(request);
            } catch (Exception e) {
                if (followUp != null && run == agentRun && String.valueOf(e.getMessage()).contains("HTTP 400")) {
                    // The API turned the follow-up down: answer it as a new conversation rather than fail.
                    Log.w(TAG, "follow-up rejected, starting fresh: " + e.getMessage());
                    agent = new Agent(agentHost(run), claudeKey, model, effort, name, null, mem0Key, mem0User);
                    try { answer = agent.run(request); }
                    catch (Exception e2) { Log.e(TAG, "agent failed", e2); answer = whyItFailed(e2); }
                } else {
                    Log.e(TAG, "agent failed", e);
                    answer = whyItFailed(e);
                }
            }
            // Keep the conversation only if it ended on a clean answer; a stopped or failed run would leave a
            // half-finished turn that the API would reject next time.
            if (run != agentRun) { Log.i(TAG, "agent run " + run + " ended after being stopped"); return; }
            agentHistory = agent.finishedCleanly && !agentCancelled ? agent.messages : null;
            agentHistorySetup = setup;
            agentHistoryAt = SystemClock.uptimeMillis();
            String spoken = answer;
            Log.i(TAG, "agent answer: \"" + spoken + "\"");
            main.post(() -> {
                if (run != agentRun) return; // stopped: the controls were already freed
                state = State.IDLE;
                if (agentCancelled) { hidePill(); return; } // stopped by a tap: no answer
                showPill("✦ " + tail(spoken), AGENT_COLOR);
                speak(spoken);
                main.postDelayed(() -> { if (state == State.IDLE) hidePill(); }, 6000);
            });
            if (agentThread == Thread.currentThread()) agentThread = null;
        }, "agent-" + run);
        agentThread = t;
        t.start();
    }

    void speak(String text) { Speech.speak(this, text); }

    /** Says what actually went wrong when it's something the wearer can fix. */
    static String whyItFailed(Exception e) {
        String m = String.valueOf(e.getMessage()).toLowerCase();
        if (m.contains("credit balance")) return "Your Anthropic credits ran out. Top up in the Anthropic console, then try again.";
        if (m.contains("http 401") || m.contains("authentication") || m.contains("invalid x-api-key")) return "Your Anthropic key isn't working. Check it in the setup.";
        if (m.contains("http 429") || m.contains("rate limit")) return "Claude is rate limited right now. Try again in a minute.";
        if (m.contains("http 529") || m.contains("overloaded")) return "Claude is overloaded right now. Try again in a moment.";
        if (e instanceof java.net.UnknownHostException || e instanceof java.net.SocketTimeoutException || m.contains("unable to resolve")) return "I couldn't reach Claude. Check the Wi-Fi.";
        return "Sorry, something went wrong.";
    }

    /** Wraps raw 24 kHz mono PCM16 in a WAV header for the upload fallback. */
    static byte[] wav(byte[] pcm) {
        int rate = RealtimeTranscriber.SAMPLE_RATE;
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(44 + pcm.length).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes()).putInt(36 + pcm.length).put("WAVE".getBytes())
         .put("fmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 1)
         .putInt(rate).putInt(rate * 2).putShort((short) 2).putShort((short) 16)
         .put("data".getBytes()).putInt(pcm.length).put(pcm);
        return b.array();
    }

    String transcribeFile(byte[] wav, String key) throws Exception {
        String boundary = "auraflow" + System.nanoTime();
        HttpURLConnection c = (HttpURLConnection) new URL("https://api.openai.com/v1/audio/transcriptions").openConnection();
        c.setDoOutput(true);
        c.setConnectTimeout(10_000);
        c.setReadTimeout(60_000);
        c.setRequestProperty("Authorization", "Bearer " + key);
        c.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
        try (OutputStream out = c.getOutputStream()) {
            writeField(out, boundary, "model", UPLOAD_MODEL);
            writeField(out, boundary, "response_format", "json");
            // The upload model has no keywords list; a prompt naming the words nudges its spelling.
            writeField(out, boundary, "prompt", "Vocabulary: " + String.join(", ", Vocabulary.keywords(prefs())) + ".");
            java.util.List<String> languages = MainActivity.transcriptionLanguages(prefs());
            if (languages.size() == 1) // pinning one language stops silence turning into other languages
                writeField(out, boundary, "language", languages.get(0).startsWith("zh") ? "zh" : languages.get(0));
            out.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"dictation.wav\"\r\n"
                    + "Content-Type: audio/wav\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            out.write(wav);
            out.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        }
        int status = c.getResponseCode();
        String body = readAll(status < 400 ? c.getInputStream() : c.getErrorStream());
        if (status >= 400) throw new Exception("HTTP " + status + ": " + body);
        return new JSONObject(body).getString("text");
    }

    static void writeField(OutputStream out, String boundary, String name, String value) throws Exception {
        out.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + name + "\"\r\n\r\n"
                + value + "\r\n").getBytes(StandardCharsets.UTF_8));
    }

    static String readAll(InputStream in) throws Exception {
        if (in == null) return "";
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        in.transferTo(b);
        return b.toString(StandardCharsets.UTF_8.name());
    }

    /** Inserts text at the cursor of the focused field, or puts it on the clipboard if nothing is focused. */
    void insertText(String text) {
        AccessibilityNodeInfo field = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (field == null) {
            copyToClipboard(text, "no text field focused");
            return;
        }
        insertInto(field, text);
    }

    /** Types at the cursor of a given field: set text if the field allows it, otherwise paste. */
    void insertInto(AccessibilityNodeInfo field, String text) {
        if (!field.isEditable()) {
            // Custom editors (e.g. Google Docs) don't report themselves as editable but still accept a paste.
            pasteInto(field, text);
            return;
        }
        String existing = field.getText() == null || field.isShowingHintText() ? "" : field.getText().toString();
        int start = field.getTextSelectionStart(), end = field.getTextSelectionEnd();
        if (start < 0 || end < 0 || start > existing.length()) { start = end = existing.length(); }
        String before = existing.substring(0, start);
        if (!before.isEmpty() && !Character.isWhitespace(before.charAt(before.length() - 1))) text = " " + text;
        String updated = before + text + existing.substring(Math.min(end, existing.length()));

        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, updated);
        boolean ok = field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
        if (ok) { lastField = field; lastFieldBefore = existing; lastUndoable = true; }
        if (!ok) {
            pasteInto(field, text);
            return;
        }
        Bundle cursor = new Bundle();
        int caret = before.length() + text.length();
        cursor.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, caret);
        cursor.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, caret);
        field.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, cursor);
        Log.i(TAG, "typed into " + field.getPackageName() + " ok=" + ok);
    }

    /** Pastes through the clipboard (what a person would do), then restores what was on the clipboard before. */
    void pasteInto(AccessibilityNodeInfo field, String text) {
        ClipboardManager cb = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        ClipData previous = cb.getPrimaryClip();
        cb.setPrimaryClip(ClipData.newPlainText("XR Flow", text));
        boolean ok = field.performAction(AccessibilityNodeInfo.ACTION_PASTE);
        Log.i(TAG, "pasted into " + field.getPackageName() + " ok=" + ok);
        if (!ok) {
            copyToClipboard(text.trim(), "paste refused by " + field.getPackageName());
            return;
        }
        // Give the app a moment to read the clipboard before putting the old contents back.
        main.postDelayed(() -> {
            if (previous != null) cb.setPrimaryClip(previous); else cb.clearPrimaryClip();
        }, 800);
    }

    void copyToClipboard(String text, String why) {
        ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("XR Flow", text));
        Log.i(TAG, why + "; copied to clipboard");
        showPill("Copied to clipboard", TRANSCRIBE_COLOR);
        main.postDelayed(this::hideIfIdle, 2000);
    }

    // ---- status pill ----
    // Android XR floats any overlay window smaller than the screen as its own panel in the middle of
    // your view, ignoring gravity. Only a full-screen layer puts the pill at the bottom, so the pill
    // always uses one, in every state. (That layer can catch pinches meant for app windows behind it
    // while it's showing; it's removed as soon as the pill hides.)

    static final int LISTEN_COLOR = Color.rgb(255, 80, 120), TRANSCRIBE_COLOR = Color.rgb(120, 200, 255);
    LinearLayout pillBox;
    CharacterView pillFace;
    String pillLabel = "";
    int pillColor;
    Style.Phase previewPhase;
    static final java.util.Set<String> STATUS_WORDS = new java.util.HashSet<>(java.util.Arrays.asList(
            "Listening", "Agent listening", "Transcribing", "Thinking"));

    void showPill(String label, int color) {
        try {
            if (pill == null) {
                pillLayer = new android.widget.FrameLayout(this);
                pillLayer.setBackgroundColor(Color.TRANSPARENT);
                pillBox = new LinearLayout(this);
                pillBox.setOrientation(LinearLayout.HORIZONTAL);
                pillBox.setGravity(Gravity.CENTER_VERTICAL);
                pillBox.setPadding(28, 12, 36, 12);
                pillFace = new CharacterView(this);
                pillFace.level = () -> micLevel;
                LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(84, 84);
                fp.rightMargin = 14;
                pillBox.addView(pillFace, fp);
                pill = new TextView(this);
                pill.setTextSize(18);
                pillBox.addView(pill);
                android.widget.FrameLayout.LayoutParams pp = new android.widget.FrameLayout.LayoutParams(
                        android.widget.FrameLayout.LayoutParams.WRAP_CONTENT, android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                        Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
                pp.bottomMargin = 40;
                pillLayer.addView(pillBox, pp);
                WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                        WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                        PixelFormat.TRANSLUCENT);
                lp.gravity = Gravity.BOTTOM;
                ((WindowManager) getSystemService(WINDOW_SERVICE)).addView(pillLayer, lp);
            }
            pillLabel = label;
            pillColor = themed(color);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(60);
            bg.setColor(pillColor); // bright on purpose: the Aura's display is additive, dark colours vanish
            pillBox.setBackground(bg);
            int ink = Style.textOn(pillColor);
            pill.setTextColor(ink);

            String character = Style.character(prefs());
            boolean symbol = label.length() > 1 && "●…✎✦".indexOf(label.charAt(0)) >= 0 && label.charAt(1) == ' ';
            if (!character.isEmpty() && symbol) {
                pillFace.setVisibility(android.view.View.VISIBLE);
                pillFace.set(character, phase(), ink, pillColor);
                // The character already shows the state, so plain status words are dropped; live words stay.
                String rest = label.substring(2);
                boolean statusOnly = STATUS_WORDS.contains(rest);
                pill.setText(rest);
                pill.setVisibility(statusOnly ? android.view.View.GONE : android.view.View.VISIBLE);
                pillBox.setPadding(statusOnly ? 24 : 28, 12, statusOnly ? 24 : 36, 12);
                ((LinearLayout.LayoutParams) pillFace.getLayoutParams()).rightMargin = statusOnly ? 0 : 14;
            } else {
                pill.setVisibility(android.view.View.VISIBLE);
                pillBox.setPadding(28, 12, 36, 12);
                pillFace.setVisibility(android.view.View.GONE);
                pill.setText(label);
            }
        } catch (Exception ex) {
            Log.w(TAG, "overlay failed", ex);
        }
    }

    /** Listening, transcribing and agent pills use the colours picked in the app; warnings keep theirs. */
    int themed(int color) {
        if (color == LISTEN_COLOR) return Style.color(prefs(), Style.Phase.LISTEN);
        if (color == TRANSCRIBE_COLOR) return Style.color(prefs(), Style.Phase.TRANSCRIBE);
        if (color == AGENT_COLOR) return Style.color(prefs(), Style.Phase.THINK);
        return color;
    }

    Style.Phase phase() {
        if (previewPhase != null) return previewPhase;
        switch (state) {
            case RECORDING: return Style.Phase.LISTEN;
            case TRANSCRIBING: return Style.Phase.TRANSCRIBE;
            case AGENT: return Style.Phase.THINK;
            default: return null;
        }
    }

    /** Preview from the app: listening (with a fake voice), then transcribing, then thinking. */
    void previewPill() {
        Style.Phase[] phases = {Style.Phase.LISTEN, Style.Phase.TRANSCRIBE, Style.Phase.THINK};
        String[] labels = {"● Listening", "… Transcribing", "✦ Thinking"};
        int[] colors = {LISTEN_COLOR, TRANSCRIBE_COLOR, AGENT_COLOR};
        long start = SystemClock.uptimeMillis();
        for (int i = 0; i < 3; i++) {
            int k = i;
            main.postDelayed(() -> {
                previewPhase = phases[k];
                micLevel = 0;
                showPill(labels[k], colors[k]);
                if (k == 0) fakeVoice(start);
            }, i * 2200L);
        }
        main.postDelayed(() -> { previewPhase = null; micLevel = 0; if (state == State.IDLE) hidePill(); }, 3 * 2200L);
    }

    void fakeVoice(long start) {
        if (previewPhase != Style.Phase.LISTEN) return;
        float t = (SystemClock.uptimeMillis() - start) / 1000f;
        micLevel = (float) Math.abs(Math.sin(t * 5) * Math.sin(t * 1.7));
        main.postDelayed(() -> fakeVoice(start), 50);
    }

    void hideIfIdle() { if (state == State.IDLE) hidePill(); }

    void hidePill() {
        if (pill == null) return;
        try { ((WindowManager) getSystemService(WINDOW_SERVICE)).removeView(pillLayer); } catch (Exception ignored) {}
        pill = null;
        pillBox = null;
        pillFace = null;
        pillLayer = null;
    }

    @Override public boolean onUnbind(Intent intent) {
        connected = false;
        instance = null;
        unregisterReceiver(receiver);
        if (audio != null) { try { audio.stop(); } catch (Exception ignored) {} audio.release(); audio = null; }
        if (streaming != null) streaming.close();
        hidePill();
        if (tones != null) tones.release();
        if (tts != null) tts.shutdown();
        agentCancelled = true;
        return super.onUnbind(intent);
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) {}
    @Override public void onInterrupt() {}
}
