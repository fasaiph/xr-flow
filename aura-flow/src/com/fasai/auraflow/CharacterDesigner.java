package com.fasai.auraflow;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Turns a description ("a sleepy frog who conducts an orchestra") into character options, one
 * request per take running in parallel, so each card fills in as soon as it is ready (about 20 s). Structured output keeps every answer in the shape CustomCharacter reads.
 * The instructions and schema are also in design/ for testing from a computer.
 */
final class CharacterDesigner {
    interface Listener {
        void onOption(int index, JSONObject option); // option == null: this take failed
    }

    /** One composition per take, so the four options don't all come out as the same face. */
    static final String[] TAKES = {
            "a PORTRAIT - a bold, simple face or icon filling most of the frame, readable instantly at small size",
            "a FULL CHARACTER - a little more: the whole character with a lively pose or a prop that tells its story",
    };

    /** Short labels for the loading cards. */
    static final String[] TAKE_LABELS = {"Portrait", "Full character"};

    static final String PROMPT = "You design tiny animated mascots for XR Flow, a voice app on smart glasses. A mascot sits in a small pill at the bottom of the wearer's view and shows what the app is doing: listening (the wearer is talking), transcribing (turning speech into text), and thinking (the agent is working). It is drawn as clean single-colour line art, about 30 pixels tall, so it must read instantly at that size.\n\nDesign exactly 1 option for the description you are given: TAKE.\n\nDrawing rules\n- Canvas: a 24 x 24 grid, x right, y down. Keep everything inside 1..23, centred, using most of the space.\n- Line art: strokes are drawn 1.7 units wide with round caps, so keep features at least 2 units apart. Use \"fill\" only for small solid parts like pupils, noses and dots.\n- Use 4 to 14 parts. Fewer, bolder shapes beat detail.\n- Part kinds and their nums:\n  circle [cx, cy, r] - ellipse [cx, cy, rx, ry] - line [x1, y1, x2, y2] - rect [x, y, w, h, corner_radius] - path: nums [] and d uses only absolute M, L, Q, C and Z commands with numbers separated by spaces, e.g. \"M6 9 L7 4 L10 7\".\n- For non-path parts set d to \"\". Give every part a short unique id.\n- Mark eyes with role \"eye\" (they blink automatically) and exactly one mouth with role \"mouth\" (it opens with the wearer's voice while listening). A character with no face may skip both.\n\nMotion rules (per state, 1 to 3 motions each)\n- part: a part id, or \"*\" for the whole character.\n- type: bob (up/down), sway (left/right), rotate (around pivot [x, y]), pulse (grow/shrink), voice_open (a mouth opening with the voice; listening only), voice_scale (a part growing with the voice; listening only), look_around (eyes drifting), spin (continuous rotation around pivot).\n- amount: units for bob, sway and look_around (0.3 to 2); degrees for rotate (3 to 25); fraction for pulse and voice_scale (0.05 to 0.3); ignored for voice_open and spin. speed: cycles per second (0.3 to 4). pivot: [x, y], or [] when unused.\n- Listening should feel attentive and react to the voice. Transcribing should feel busy. Thinking should feel calm and curious. The three states must look different from each other.\n- transcribe_extra and think_extra add a small prop drawn in a free corner: pencil (scribbling), dots (thought dots), note (a rising music note), stars (twinkles), or none.";

    static final String SCHEMA = "{\"type\": \"object\", \"additionalProperties\": false, \"required\": [\"options\"], \"properties\": {\"options\": {\"type\": \"array\", \"items\": {\"type\": \"object\", \"additionalProperties\": false, \"required\": [\"parts\", \"listen\", \"transcribe\", \"think\", \"transcribe_extra\", \"think_extra\"], \"properties\": {\"parts\": {\"type\": \"array\", \"items\": {\"type\": \"object\", \"additionalProperties\": false, \"required\": [\"id\", \"kind\", \"style\", \"role\", \"nums\", \"d\"], \"properties\": {\"id\": {\"type\": \"string\"}, \"kind\": {\"type\": \"string\", \"enum\": [\"circle\", \"ellipse\", \"line\", \"rect\", \"path\"]}, \"style\": {\"type\": \"string\", \"enum\": [\"stroke\", \"fill\"]}, \"role\": {\"type\": \"string\", \"enum\": [\"none\", \"eye\", \"mouth\"]}, \"nums\": {\"type\": \"array\", \"items\": {\"type\": \"number\"}}, \"d\": {\"type\": \"string\"}}}}, \"listen\": {\"$ref\": \"#/$defs/motions\"}, \"transcribe\": {\"$ref\": \"#/$defs/motions\"}, \"think\": {\"$ref\": \"#/$defs/motions\"}, \"transcribe_extra\": {\"type\": \"string\", \"enum\": [\"none\", \"pencil\", \"dots\", \"note\", \"stars\"]}, \"think_extra\": {\"type\": \"string\", \"enum\": [\"none\", \"pencil\", \"dots\", \"note\", \"stars\"]}}}}}, \"$defs\": {\"motions\": {\"type\": \"array\", \"items\": {\"type\": \"object\", \"additionalProperties\": false, \"required\": [\"part\", \"type\", \"amount\", \"speed\", \"pivot\"], \"properties\": {\"part\": {\"type\": \"string\"}, \"type\": {\"type\": \"string\", \"enum\": [\"bob\", \"sway\", \"rotate\", \"pulse\", \"voice_open\", \"voice_scale\", \"look_around\", \"spin\"]}, \"amount\": {\"type\": \"number\"}, \"speed\": {\"type\": \"number\"}, \"pivot\": {\"type\": \"array\", \"items\": {\"type\": \"number\"}}}}}}}";

    static final ExecutorService pool = Executors.newFixedThreadPool(TAKES.length);

    /** Starts all four takes; the listener is called from background threads. */
    static void design(String apiKey, String model, String description, Listener listener) {
        for (int i = 0; i < TAKES.length; i++) {
            int index = i;
            pool.execute(() -> {
                JSONObject option = null;
                try {
                    option = designOne(apiKey, model, description, TAKES[index]);
                } catch (Exception e) {
                    android.util.Log.w(FlowService.TAG, "character take " + index + " failed: " + e.getMessage());
                }
                listener.onOption(index, option);
            });
        }
    }

    static JSONObject designOne(String apiKey, String model, String description, String take) throws Exception {
        JSONObject body = new JSONObject()
                .put("model", model)
                .put("max_tokens", 8000)
                .put("system", PROMPT.replace("TAKE", take))
                .put("output_config", new JSONObject()
                        .put("effort", "medium")
                        .put("format", new JSONObject().put("type", "json_schema").put("schema", new JSONObject(SCHEMA))))
                .put("messages", new JSONArray().put(new JSONObject()
                        .put("role", "user")
                        .put("content", "Description: " + description)));
        JSONObject response = Claude.messages(apiKey, body, 120_000);
        String stop = response.optString("stop_reason");
        if ("refusal".equals(stop) || "max_tokens".equals(stop)) throw new Exception("stopped: " + stop);
        StringBuilder text = new StringBuilder();
        JSONArray content = response.getJSONArray("content");
        for (int i = 0; i < content.length(); i++)
            if ("text".equals(content.getJSONObject(i).optString("type"))) text.append(content.getJSONObject(i).optString("text"));
        JSONObject option = new JSONObject(text.toString()).getJSONArray("options").getJSONObject(0);
        option.put("id", Long.toString(System.currentTimeMillis(), 36) + Integer.toString((int) (Math.random() * 1296), 36));
        option.put("prompt", description);
        option.put("name", TAKE_LABELS[java.util.Arrays.asList(TAKES).indexOf(take)]); // replaced by the wearer's name in step 3
        new CustomCharacter(option); // throws if nothing in it can be drawn
        return option;
    }
}
