package com.fasai.auraprobe;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

/**
 * Test tool: logs which keys and trackpad events reach an accessibility service on the Aura,
 * and whether the accessibility tree of on-screen apps is readable. Never consumes key events.
 *
 *   adb logcat -s AuraProbe
 *   adb shell am broadcast -a com.fasai.auraprobe.MOTION --ei seconds 30   (capture trackpad; it is blocked for apps meanwhile)
 *   adb shell am broadcast -a com.fasai.auraprobe.TREE                     (dump on-screen windows)
 *   adb shell am broadcast -a com.fasai.auraprobe.TYPE --es text "hello"   (append text to the focused field)
 */
public class ProbeService extends AccessibilityService {
    static final String TAG = "AuraProbe";
    final Handler handler = new Handler(Looper.getMainLooper());
    int lastPointerCount = 0;

    final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if ("com.fasai.auraprobe.MOTION".equals(i.getAction())) {
                startMotionCapture(i.getIntExtra("seconds", 30));
            } else if ("com.fasai.auraprobe.TREE".equals(i.getAction())) {
                dumpWindows();
            } else if ("com.fasai.auraprobe.TYPE".equals(i.getAction())) {
                typeIntoFocus(i.getStringExtra("text"));
            }
        }
    };

    @Override protected void onServiceConnected() {
        IntentFilter f = new IntentFilter();
        f.addAction("com.fasai.auraprobe.MOTION");
        f.addAction("com.fasai.auraprobe.TREE");
        f.addAction("com.fasai.auraprobe.TYPE");
        // Only adb (the shell user holds DUMP) may send these; other apps on the device cannot.
        registerReceiver(receiver, f, "android.permission.DUMP", null, Context.RECEIVER_EXPORTED);
        AccessibilityServiceInfo info = getServiceInfo();
        info.flags |= AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
        setServiceInfo(info);
        Log.i(TAG, "connected; flags=0x" + Integer.toHexString(getServiceInfo().flags)
                + " capabilities=" + getServiceInfo().getCapabilities() + ", motion capture off");
    }

    @Override protected boolean onKeyEvent(KeyEvent e) {
        InputDevice d = e.getDevice();
        Log.i(TAG, String.format("KEY %s %s repeat=%d device=\"%s\" source=0x%x",
                KeyEvent.keyCodeToString(e.getKeyCode()),
                e.getAction() == KeyEvent.ACTION_DOWN ? "DOWN" : "UP",
                e.getRepeatCount(), d == null ? "?" : d.getName(), e.getSource()));
        return false; // observe only
    }

    void startMotionCapture(int seconds) {
        AccessibilityServiceInfo info = getServiceInfo();
        info.setMotionEventSources(InputDevice.SOURCE_TOUCHPAD | InputDevice.SOURCE_MOUSE);
        setServiceInfo(info);
        Log.i(TAG, "motion capture ON for " + seconds + "s (trackpad blocked for apps meanwhile)");
        handler.removeCallbacksAndMessages(null);
        handler.postDelayed(() -> {
            AccessibilityServiceInfo off = getServiceInfo();
            off.setMotionEventSources(0);
            setServiceInfo(off);
            Log.i(TAG, "motion capture OFF");
            logMotionSummary();
        }, seconds * 1000L);
    }

    final java.util.TreeMap<String, Integer> motionCounts = new java.util.TreeMap<>();

    @Override public void onMotionEvent(MotionEvent e) {
        int action = e.getActionMasked();
        String key = MotionEvent.actionToString(action) + " pointers=" + e.getPointerCount()
                + " classification=" + e.getClassification() + " buttons=" + e.getButtonState();
        motionCounts.merge(key, 1, Integer::sum);
        // Log everything except plain movement, which would flood the log.
        if (action != MotionEvent.ACTION_MOVE && action != MotionEvent.ACTION_HOVER_MOVE || e.getPointerCount() != lastPointerCount) {
            Log.i(TAG, String.format("MOTION %s t=%d source=0x%x", key, e.getEventTime(), e.getSource()));
        }
        lastPointerCount = e.getPointerCount();
    }

    void logMotionSummary() {
        for (java.util.Map.Entry<String, Integer> m : motionCounts.entrySet()) Log.i(TAG, "SUMMARY " + m.getValue() + "x " + m.getKey());
        motionCounts.clear();
    }

    void dumpWindows() {
        for (AccessibilityWindowInfo w : getWindows()) {
            Log.i(TAG, "WINDOW type=" + w.getType() + " title=" + w.getTitle() + " focused=" + w.isFocused());
            AccessibilityNodeInfo root = w.getRoot();
            if (root != null) dumpNode(root, 1);
        }
        AccessibilityNodeInfo input = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        Log.i(TAG, "INPUT FOCUS " + (input == null ? "none" : input.getClassName() + " editable=" + input.isEditable()));
    }

    void dumpNode(AccessibilityNodeInfo n, int depth) {
        if (depth > 12) return;
        CharSequence label = n.getText() != null ? n.getText() : n.getContentDescription();
        if (label != null || n.isClickable() || n.isEditable()) {
            Log.i(TAG, "  ".repeat(depth) + n.getClassName() + (label != null ? " \"" + label + "\"" : "")
                    + (n.isClickable() ? " [click]" : "") + (n.isEditable() ? " [edit]" : ""));
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo c = n.getChild(i);
            if (c != null) dumpNode(c, depth + 1);
        }
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            Log.i(TAG, "WINDOW CHANGED " + e.getPackageName());
        }
    }

    void typeIntoFocus(String text) {
        AccessibilityNodeInfo input = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (input == null || !input.isEditable()) {
            Log.i(TAG, "TYPE failed: no editable field focused (" + (input == null ? "none" : input.getClassName()) + ")");
            return;
        }
        CharSequence existing = input.getText();
        android.os.Bundle args = new android.os.Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                (existing == null || input.isShowingHintText() ? "" : existing) + text);
        boolean ok = input.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
        Log.i(TAG, "TYPE \"" + text + "\" into " + input.getPackageName() + "/" + input.getClassName() + " ok=" + ok);
    }

    @Override public boolean onUnbind(Intent intent) {
        unregisterReceiver(receiver);
        return super.onUnbind(intent);
    }

    @Override public void onInterrupt() {}
}
