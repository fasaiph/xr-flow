package com.fasai.auraflow;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * XR apps built by voice: Claude writes a single-file XR Blocks (WebXR) app, XR Flow keeps it in its
 * own storage and serves it on http://localhost:8765, which Chrome treats as a secure origin, so WebXR
 * works with no hosting. Instructions live in design/xr_app_prompt.txt too, for testing from a computer.
 */
final class XrApps {
    static final String TAG = FlowService.TAG;
    static final int PORT = 8765;

    static final String PROMPT = "You build small WebXR apps for the XREAL Aura, optical see-through smart glasses running Android XR, using Google's XR Blocks library on three.js. The app opens in Chrome on the glasses; the wearer taps \"Enter XR\" and the app appears in their real room.\n\nReturn one complete, self-contained HTML file that runs as is.\n\nTHE DEVICE\n- Optical see-through and additive: the display can only add light. Black is fully transparent, dark colours look faint or invisible. Use bright, saturated colours and light materials. Never draw a background, sky, floor or room: the real world is the background.\n- Input is hand tracking. A pinch is a select: onSelectStart(event) / onSelecting() / onSelectEnd(event) on your xb.Script. There are no controllers and no keyboard.\n- Real surfaces: use depth. Plane boundaries are unreliable on this device, so prefer depth hit-tests for placing things on floors and tables.\n- Keep content between 0.5 m and 2.5 m away, at human scale, and in front of the wearer (negative z). Small apps: a handful of objects, smooth at 72 Hz.\n\nREQUIRED SKELETON (keep the head and importmap exactly; write your app inside the module script)\n<!DOCTYPE html>\n<html lang=\"en\">\n  <head>\n    <title>APP TITLE</title>\n    <meta charset=\"utf-8\" />\n    <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0, user-scalable=no\" />\n    <link type=\"text/css\" rel=\"stylesheet\" href=\"https://cdn.jsdelivr.net/gh/google/xrblocks@main/samples/main.css\" />\n    <script type=\"importmap\">\n      {\n        \"imports\": {\n          \"three\": \"https://cdn.jsdelivr.net/npm/three@0.186.0/build/three.module.js\",\n          \"three/addons/\": \"https://cdn.jsdelivr.net/npm/three@0.186.0/examples/jsm/\",\n          \"xrblocks\": \"https://cdn.jsdelivr.net/gh/google/xrblocks@build/xrblocks.js\",\n          \"xrblocks/addons/\": \"https://cdn.jsdelivr.net/gh/google/xrblocks@build/addons/\"\n        }\n      }\n    </script>\n  </head>\n  <body>\n    <script type=\"module\">\n      import * as THREE from 'three';\n      import * as xb from 'xrblocks';\n      // your xb.Script subclass(es) here\n      document.addEventListener('DOMContentLoaded', () => {\n        xb.add(new MainScript());\n        xb.init(options);\n      });\n    </script>\n  </body>\n</html>\n\nXR BLOCKS REFERENCE (only use APIs shown here or plain three.js)\n- Subclass xb.Script. Set up in init() (or init({depth, user}) with static dependencies = { depth: xb.Depth, user: xb.User }). Per-frame logic in update(). Clean up in dispose(). Add objects with this.add(obj) (several allowed).\n- Positions: xb.user.height (eye height in metres) and xb.user.objectDistance (comfortable distance). Example: obj.position.set(0, xb.user.height - 0.5, -xb.user.objectDistance). The camera is xb.core.camera.\n- Lighting: this.add(new THREE.HemisphereLight(0xffffff, 0x666666, 3)) plus optionally a DirectionalLight.\n- Options: const options = new xb.Options(); then any of options.enableDepth(); options.reticles.projectOnDepthMesh = true; options.enableReticles(); options.enableGestures(); options.gestures.setGestureEnabled('point', true); options.enableHeadGestures(); options.enablePlaneDetection();\n- Placing on real surfaces with depth:\n    static dependencies = { depth: xb.Depth, user: xb.User };\n    init({depth, user}) { this.depth = depth; this.user = user; ... }\n    update() { const hit = this.depth.depthMesh ? this.user.getIntersectionAt(this.depth.depthMesh) : null; /* hit.point, hit.normal */ }\n    onSelectStart(event) { if (event.surface === this.depth.depthMesh && event.intersection) { xb.placeObjectAtIntersectionFacingTarget(obj, {...event.intersection, normal: event.intersection.normal ?? event.intersection.face?.normal}, xb.core.camera); } }\n  with options.enableDepth(); options.reticles.projectOnDepthMesh = true;\n- Planes (less reliable here): await xb.world.placeOnHorizontalSurface(obj, {seconds: 15}) resolves to true when placed (needs options.enablePlaneDetection()).\n- Gestures: const g = xb.core.gestureRecognition; g.addEventListener('gesturestart', e => { e.detail.name /* pinch, open-palm, fist, thumbs-up, point, spread */; e.detail.hand /* 'left' | 'right' */ }); also 'gestureend'. Needs options.enableGestures().\n- An object that should not catch the pinch ray: obj.xb = {pointerEvents: 'none'};\n- A pinch on an object: event.intersection?.object in onSelectStart tells you what was pinched (walk up .parent to find your group).\n\nBUILDING THINGS\n- No external model or texture files. Build characters and props from three.js primitives (spheres, capsules, boxes, cones, cylinders, tori) grouped in THREE.Group, with MeshStandardMaterial in bright colours. Give characters simple idle motion in update() (breathing, bobbing, tail wag) so they feel alive.\n- For text in the scene, draw on a canvas and use it as a THREE.CanvasTexture on a small plane or sprite; white or bright text on a transparent background.\n- Show a short instruction label in the scene at start (\"Pinch the floor to place your dog\") and give feedback for every action (a sound is not available; use motion, scale pops, particles).\n- Use update()'s timing from performance.now() or a THREE.Clock for animation.\n- Be defensive: check for null hits, never throw in update(), keep state simple.\n- 150 to 450 lines. Readable code, short comments.\n\nWHEN CHANGING AN EXISTING APP\nYou get the current HTML and the change. Return the whole updated file, keeping everything that already works unless the change asks otherwise.\n\nOUTPUT\ntitle: 2 to 4 words for the app library. summary: one sentence on what it does and how to use it, written to the wearer. html: the complete file.";

    static final String SCHEMA = "{\"type\": \"object\", \"additionalProperties\": false, \"required\": [\"title\", \"summary\", \"html\"], \"properties\": {\"title\": {\"type\": \"string\"}, \"summary\": {\"type\": \"string\"}, \"html\": {\"type\": \"string\"}}}";

    // ---------------- building ----------------

    /** Builds a new app (changeOf == null) or changes an existing one. Returns its library entry. Call off the main thread. */
    static JSONObject build(Context ctx, String apiKey, String request, String changeOf) throws Exception {
        String user;
        JSONObject previous = changeOf == null ? null : find(prefs(ctx), changeOf);
        if (previous != null) {
            String html = new String(Files.readAllBytes(file(ctx, changeOf).toPath()), StandardCharsets.UTF_8);
            user = "Current app (" + previous.optString("title") + "):\n" + html + "\n\nChange: " + request;
        } else {
            user = "Build: " + request;
        }
        JSONObject body = new JSONObject()
                .put("model", prefs(ctx).getString("builder_model", Claude.DEFAULT_MODEL))
                .put("max_tokens", 32000)
                .put("system", PROMPT)
                .put("output_config", new JSONObject()
                        .put("effort", "medium")
                        .put("format", new JSONObject().put("type", "json_schema").put("schema", new JSONObject(SCHEMA))))
                .put("messages", new JSONArray().put(new JSONObject().put("role", "user").put("content", user)));
        long t0 = System.currentTimeMillis();
        JSONObject response = Claude.messages(apiKey, body, 300_000);
        String stop = response.optString("stop_reason");
        if (!"end_turn".equals(stop)) throw new Exception("builder stopped: " + stop);
        StringBuilder text = new StringBuilder();
        JSONArray content = response.getJSONArray("content");
        for (int i = 0; i < content.length(); i++)
            if ("text".equals(content.getJSONObject(i).optString("type"))) text.append(content.getJSONObject(i).optString("text"));
        JSONObject out = new JSONObject(text.toString());
        String html = out.getString("html");
        if (!html.contains("xrblocks") || !html.contains("</html>")) throw new Exception("builder returned an incomplete page");

        String id = previous != null ? changeOf : Long.toString(System.currentTimeMillis(), 36);
        File f = file(ctx, id);
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), html.getBytes(StandardCharsets.UTF_8));
        JSONObject entry = new JSONObject()
                .put("id", id)
                .put("title", out.optString("title", "XR app"))
                .put("summary", out.optString("summary"))
                .put("prompt", previous != null ? previous.optString("prompt") + " / " + request : request)
                .put("updated", System.currentTimeMillis());
        save(ctx, entry);
        Log.i(TAG, "built XR app " + id + " \"" + entry.optString("title") + "\" in " + (System.currentTimeMillis() - t0) + " ms, " + html.length() + " chars");
        return entry;
    }

    /** Opens an app in Chrome. The query string makes Chrome fetch the latest version after a change. */
    static void open(Context ctx, String id) {
        Uri url = Uri.parse("http://localhost:" + PORT + "/apps/" + id + ".html?v=" + System.currentTimeMillis());
        Intent i = new Intent(Intent.ACTION_VIEW, url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        i.setPackage("com.android.chrome");
        try {
            ctx.startActivity(i);
        } catch (Exception e) {
            ctx.startActivity(new Intent(Intent.ACTION_VIEW, url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
        prefs(ctx).edit().putString("last_xr_app", id).apply();
    }

    /**
     * Presses the page's "Enter XR" button once Chrome has loaded it, so the app starts immersive
     * without the wearer pinching. Blocks up to timeoutMs; call off the main thread. Returns true if pressed.
     */
    static boolean enterXr(long timeoutMs) {
        FlowService svc = FlowService.instance;
        if (svc == null) return false;
        long end = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < end && !Thread.currentThread().isInterrupted()) {
            android.os.SystemClock.sleep(400);
            for (android.view.accessibility.AccessibilityWindowInfo w : svc.getWindows()) {
                android.view.accessibility.AccessibilityNodeInfo root = w.getRoot();
                if (root == null || !"com.android.chrome".contentEquals(String.valueOf(root.getPackageName()))) continue;
                android.view.accessibility.AccessibilityNodeInfo button = findEnter(root, 0);
                if (button == null) continue;
                android.view.accessibility.AccessibilityNodeInfo target = button;
                while (target != null && !target.isClickable()) target = target.getParent();
                boolean ok = (target != null ? target : button).performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK);
                Log.i(TAG, "pressed Enter XR: " + ok);
                return ok;
            }
        }
        Log.w(TAG, "Enter XR button not found");
        return false;
    }

    static android.view.accessibility.AccessibilityNodeInfo findEnter(android.view.accessibility.AccessibilityNodeInfo n, int depth) {
        if (n == null || depth > 60) return null;
        String label = (String.valueOf(n.getText()) + " " + String.valueOf(n.getContentDescription())).toLowerCase(java.util.Locale.ROOT);
        if (n.isVisibleToUser() && (label.contains("enter xr") || label.contains("enter ar") || label.contains("enter vr"))) return n;
        for (int i = 0; i < n.getChildCount(); i++) {
            android.view.accessibility.AccessibilityNodeInfo hit = findEnter(n.getChild(i), depth + 1);
            if (hit != null) return hit;
        }
        return null;
    }

    /** Opens the app and, unless turned off in Settings, starts it in XR. Call off the main thread. */
    static boolean openAndEnter(Context ctx, String id) {
        open(ctx, id);
        return prefs(ctx).getBoolean("auto_enter_xr", true) && enterXr(15_000);
    }

    // ---------------- library ----------------

    static SharedPreferences prefs(Context ctx) { return ctx.getSharedPreferences("auraflow", Context.MODE_PRIVATE); }

    static File file(Context ctx, String id) { return new File(new File(ctx.getFilesDir(), "apps"), id.replaceAll("[^a-z0-9]", "") + ".html"); }

    /** Library entries, newest first. */
    static JSONArray list(SharedPreferences p) {
        try { return new JSONArray(p.getString("xr_apps", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    static JSONObject find(SharedPreferences p, String id) {
        JSONArray a = list(p);
        for (int i = 0; i < a.length(); i++) if (a.optJSONObject(i).optString("id").equals(id)) return a.optJSONObject(i);
        return null;
    }

    static synchronized void save(Context ctx, JSONObject entry) throws Exception {
        JSONArray a = list(prefs(ctx)), out = new JSONArray().put(entry);
        for (int i = 0; i < a.length(); i++) if (!a.getJSONObject(i).optString("id").equals(entry.optString("id"))) out.put(a.getJSONObject(i));
        prefs(ctx).edit().putString("xr_apps", out.toString()).apply();
    }

    static synchronized void delete(Context ctx, String id) {
        JSONArray a = list(prefs(ctx)), out = new JSONArray();
        for (int i = 0; i < a.length(); i++) if (!a.optJSONObject(i).optString("id").equals(id)) out.put(a.optJSONObject(i));
        prefs(ctx).edit().putString("xr_apps", out.toString()).apply();
        file(ctx, id).delete();
    }

    /** The app to change when the wearer says "make it…": the one most recently opened. */
    static String current(SharedPreferences p) {
        String id = p.getString("last_xr_app", null);
        if (id != null && find(p, id) != null) return id;
        JSONArray a = list(p);
        return a.length() > 0 ? a.optJSONObject(0).optString("id") : null;
    }

    // ---------------- local server ----------------

    static volatile ServerSocket server;

    /** Serves files/apps/*.html on localhost only. Started by FlowService. */
    static void startServer(Context ctx) {
        if (server != null) return;
        Thread t = new Thread(() -> {
            try (ServerSocket s = new ServerSocket(PORT, 8, InetAddress.getByName("127.0.0.1"))) {
                server = s;
                Log.i(TAG, "XR app server on http://localhost:" + PORT);
                while (true) {
                    Socket c = s.accept();
                    new Thread(() -> serve(ctx, c), "xr-app-request").start();
                }
            } catch (Exception e) {
                Log.w(TAG, "XR app server stopped: " + e.getMessage());
                server = null;
            }
        }, "xr-app-server");
        t.setDaemon(true);
        t.start();
    }

    static void serve(Context ctx, Socket c) {
        try (Socket sock = c; InputStream in = sock.getInputStream(); OutputStream out = sock.getOutputStream()) {
            StringBuilder line = new StringBuilder();
            int ch;
            while ((ch = in.read()) != -1 && ch != '\n') line.append((char) ch);
            String[] parts = line.toString().trim().split(" ");
            String path = parts.length > 1 ? parts[1] : "/";
            int q = path.indexOf('?');
            if (q >= 0) path = path.substring(0, q);
            File f = path.startsWith("/apps/") && path.endsWith(".html") ? file(ctx, path.substring(6, path.length() - 5)) : null;
            if (f == null || !f.exists()) {
                byte[] msg = "Not found".getBytes(StandardCharsets.UTF_8);
                out.write(("HTTP/1.1 404 Not Found\r\nContent-Type: text/plain\r\nContent-Length: " + msg.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
                out.write(msg);
                return;
            }
            byte[] body = Files.readAllBytes(f.toPath());
            out.write(("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nCache-Control: no-store\r\nContent-Length: " + body.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            out.write(body);
        } catch (Exception ignored) {
        }
    }
}
