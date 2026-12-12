package com.fasai.auraflow;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * The XR Flow app: Languages, Style (character and colours) and Settings.
 * Built in code (see Ui) to keep the APK resource-free.
 */
public class MainActivity extends Activity {
    /** Code (as accepted by gpt-live-transcribe), English name, native name. */
    static final String[][] LANGUAGES = {
            {"en", "English", "English"}, {"th", "Thai", "ไทย"}, {"es", "Spanish", "Español"},
            {"fr", "French", "Français"}, {"de", "German", "Deutsch"}, {"it", "Italian", "Italiano"},
            {"pt", "Portuguese", "Português"}, {"nl", "Dutch", "Nederlands"}, {"sv", "Swedish", "Svenska"},
            {"da", "Danish", "Dansk"}, {"no", "Norwegian", "Norsk"}, {"fi", "Finnish", "Suomi"},
            {"pl", "Polish", "Polski"}, {"cs", "Czech", "Čeština"}, {"sk", "Slovak", "Slovenčina"},
            {"hu", "Hungarian", "Magyar"}, {"ro", "Romanian", "Română"}, {"bg", "Bulgarian", "Български"},
            {"el", "Greek", "Ελληνικά"}, {"uk", "Ukrainian", "Українська"}, {"ru", "Russian", "Русский"},
            {"tr", "Turkish", "Türkçe"}, {"ar", "Arabic", "العربية"}, {"he", "Hebrew", "עברית"},
            {"fa", "Persian", "فارسی"}, {"hi", "Hindi", "हिन्दी"}, {"bn", "Bengali", "বাংলা"},
            {"ur", "Urdu", "اردو"}, {"ta", "Tamil", "தமிழ்"}, {"te", "Telugu", "తెలుగు"},
            {"mr", "Marathi", "मराठी"}, {"zh-cn", "Chinese (Simplified)", "中文（简体）"},
            {"zh-tw", "Chinese (Traditional)", "中文（繁體）"}, {"yue", "Cantonese", "粵語"},
            {"ja", "Japanese", "日本語"}, {"ko", "Korean", "한국어"}, {"vi", "Vietnamese", "Tiếng Việt"},
            {"id", "Indonesian", "Bahasa Indonesia"}, {"ms", "Malay", "Bahasa Melayu"},
            {"tl", "Filipino", "Filipino"}, {"km", "Khmer", "ខ្មែរ"}, {"lo", "Lao", "ລາວ"},
            {"my", "Burmese", "မြန်မာ"}, {"sw", "Swahili", "Kiswahili"}, {"af", "Afrikaans", "Afrikaans"},
            {"ca", "Catalan", "Català"}, {"hr", "Croatian", "Hrvatski"}, {"sr", "Serbian", "Српски"},
    };

    static final String[] TABS = {"Languages", "Agent", "Apps", "Settings"};

    Ui ui;
    LinearLayout tabBar;
    FrameLayout content;
    String query = "";
    LinearLayout languageGroups;
    boolean voicesOpen, allLanguagesOpen;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ui = new Ui(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);
        root.setPadding(ui.dp(32), ui.dp(28), ui.dp(32), 0);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        ImageView icon = new ImageView(this);
        icon.setImageDrawable(getApplicationInfo().loadIcon(getPackageManager()));
        header.addView(icon, new LinearLayout.LayoutParams(ui.dp(44), ui.dp(44)));
        TextView title = ui.title("XR Flow");
        title.setPadding(ui.dp(14), 0, 0, 0);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(statusBadge());
        root.addView(header);

        tabBar = new LinearLayout(this);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2);
        tlp.topMargin = ui.dp(24);
        root.addView(tabBar, tlp);

        content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
    }

    @Override protected void onResume() {
        super.onResume();
        show(prefs().getString("last_tab", "Languages"));
    }

    void show(String tab) {
        if (tab.equals("Style")) tab = "Agent"; // the tab's old name
        if (!Arrays.asList(TABS).contains(tab)) tab = "Languages";
        prefs().edit().putString("last_tab", tab).apply();
        tabBar.removeAllViews();
        tabBar.addView(ui.segmented(TABS, tab, this::show), new LinearLayout.LayoutParams(-1, -2));
        content.removeAllViews();
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(0, ui.dp(8), 0, ui.dp(40));
        if (tab.equals("Agent")) agentPage(page);
        else if (tab.equals("Apps")) appsPage(page);
        else if (tab.equals("Settings")) settingsPage(page);
        else languagesPage(page);
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(page);
        content.addView(scroll);
    }

    /** "Ready" when everything is set up, otherwise a nudge towards Settings. */
    View statusBadge() {
        FlowService s = FlowService.instance;
        SharedPreferences p = prefs();
        boolean ready = s != null && s.helperConnected && p.getString("openai_key", null) != null;
        LinearLayout badge = new LinearLayout(this);
        badge.setGravity(Gravity.CENTER_VERTICAL);
        badge.setBackground(ui.rounded(Ui.GLASS, 14));
        badge.setPadding(ui.dp(12), ui.dp(7), ui.dp(14), ui.dp(7));
        View dot = new View(this);
        dot.setBackground(ui.rounded(ready ? Ui.GOOD : Ui.WARN, 5));
        badge.addView(dot, new LinearLayout.LayoutParams(ui.dp(9), ui.dp(9)));
        TextView t = ui.text(ready ? "Ready" : "Needs setup", 14, Ui.TEXT, Ui.MEDIUM);
        t.setPadding(ui.dp(8), 0, 0, 0);
        badge.addView(t);
        badge.setClickable(true);
        badge.setOnClickListener(v -> show("Settings"));
        return badge;
    }

    // ---------------- Languages ----------------

    void languagesPage(LinearLayout page) {
        SharedPreferences p = prefs();
        Ui.Toggle auto = new Ui.Toggle(this, autoDetect(p));
        LinearLayout autoRow = ui.row("Detect automatically", "Any language, but quiet moments can come out wrong", auto);
        page.addView(spaced(ui.group(ui.pressable(autoRow, v -> {
            p.edit().putBoolean("auto_detect", !autoDetect(p)).apply();
            show("Languages");
        })), 16));

        EditText search = new EditText(this);
        search.setHint("Search languages");
        search.setHintTextColor(Ui.SECONDARY);
        search.setTextColor(Ui.TEXT);
        search.setTypeface(Ui.REGULAR);
        search.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        search.setSingleLine(true);
        search.setPadding(ui.dp(18), ui.dp(14), ui.dp(18), ui.dp(14));
        search.setBackground(ui.rounded(Ui.GLASS, 16));
        search.setText(query);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable s) { query = s.toString(); renderLanguages(); }
        });
        page.addView(spaced(search, 18));

        languageGroups = new LinearLayout(this);
        languageGroups.setOrientation(LinearLayout.VERTICAL);
        page.addView(languageGroups);
        renderLanguages();
    }

    void renderLanguages() {
        languageGroups.removeAllViews();
        List<String> chosen = chosenLanguages(prefs());
        String q = query.trim().toLowerCase(Locale.ROOT);
        LinearLayout mine = ui.group(), all = ui.group();
        for (String[] l : LANGUAGES) {
            if (!q.isEmpty() && !(l[1] + " " + l[2] + " " + l[0]).toLowerCase(Locale.ROOT).contains(q)) continue;
            boolean on = chosen.contains(l[0]);
            LinearLayout r = ui.row(l[2], l[1].equals(l[2]) ? null : l[1], ui.check(on));
            ui.pressable(r, v -> toggleLanguage(l[0]));
            ui.addToGroup(on ? mine : all, r);
        }
        if (mine.getChildCount() > 0) {
            languageGroups.addView(ui.caption("Your languages"));
            languageGroups.addView(mine);
            languageGroups.addView(ui.footnote(autoDetect(prefs())
                    ? "Auto-detect is on, so these are used as hints."
                    : "XR Flow listens for these. One language is the most accurate."));
        }
        if (all.getChildCount() > 0 && q.isEmpty() && !allLanguagesOpen) {
            LinearLayout add = ui.row("Add a language", null, ui.chevronDetail(all.getChildCount() / 2 + 1 + " more  ›"));
            ui.pressable(add, v -> { allLanguagesOpen = true; renderLanguages(); });
            languageGroups.addView(spaced(ui.group(add), 18));
        } else if (all.getChildCount() > 0) {
            languageGroups.addView(ui.caption(q.isEmpty() ? "All languages" : "Matches"));
            languageGroups.addView(all);
        }
        if (mine.getChildCount() == 0 && all.getChildCount() == 0) languageGroups.addView(ui.footnote("No language matches \"" + query + "\"."));
    }

    void toggleLanguage(String code) {
        List<String> chosen = chosenLanguages(prefs());
        if (chosen.contains(code)) {
            if (chosen.size() == 1) { android.widget.Toast.makeText(this, "Keep at least one language", android.widget.Toast.LENGTH_SHORT).show(); return; }
            chosen.remove(code);
        } else {
            chosen.add(code);
            allLanguagesOpen = false; // picked one: fold the long list away again
        }
        prefs().edit().putString("languages", String.join(",", chosen)).apply();
        renderLanguages();
    }

    /** Languages to send to the transcriber: empty means auto-detect. */
    static List<String> transcriptionLanguages(SharedPreferences p) {
        return autoDetect(p) ? new ArrayList<>() : chosenLanguages(p);
    }

    static boolean autoDetect(SharedPreferences p) { return p.getBoolean("auto_detect", false); }

    static List<String> chosenLanguages(SharedPreferences p) {
        String v = p.getString("languages", null);
        if (v == null) v = p.getString("language", "en"); // older single-language setting
        if (v.isEmpty()) v = "en";
        return new ArrayList<>(Arrays.asList(v.split(",")));
    }

    // ---------------- Style ----------------

    void agentPage(LinearLayout page) {
        SharedPreferences p = prefs();
        String character = Style.character(p);

        // The name: "Hey <name>", independent of which character is chosen.
        EditText nameField = inlineField(Vocabulary.agentName(p).equals(Vocabulary.DEFAULT_AGENT) ? "" : Vocabulary.agentName(p),
                Vocabulary.DEFAULT_AGENT, v -> p.edit().putString("agent_name", v.trim()).apply());
        page.addView(spaced(ui.group(ui.row("Name", null, nameField)), 16));
        boolean custom = !Vocabulary.agentName(p).equals(Vocabulary.DEFAULT_AGENT);
        page.addView(ui.footnote("Say \"Hey " + Vocabulary.agentName(p) + ", …\" at the start of a hold to hand it a task."
                + (custom ? " \"Hey Claude\" always works too." : " Give it your own name, something distinctive and not a friend's name.")));

        // Voice: one row showing the current voice; tap to open the list, tap a voice to hear and choose it.
        String chosenVoice = Speech.voice(p);
        String chosenLabel = chosenVoice;
        for (String[] v : Speech.VOICES) if (v[0].equals(chosenVoice)) chosenLabel = v[1];
        LinearLayout voices = ui.group();
        LinearLayout head = ui.row("Voice", null, ui.chevronDetail(chosenLabel + (voicesOpen ? "  ⌃" : "  ›")));
        ui.pressable(head, x -> { voicesOpen = !voicesOpen; show("Agent"); });
        ui.addToGroup(voices, head);
        if (voicesOpen) {
            String sample = "Hi, I'm " + Vocabulary.agentName(p) + ". Hold both volume buttons and tell me what you need.";
            for (String[] v : Speech.VOICES) {
                LinearLayout r = ui.row(v[1], v[2], ui.check(v[0].equals(chosenVoice)));
                ui.pressable(r, x -> {
                    p.edit().putString("voice", v[0]).apply();
                    Speech.speak(this, sample, v[0]);
                    voicesOpen = false;
                    show("Agent");
                });
                ui.addToGroup(voices, r);
            }
        }
        page.addView(spaced(voices, 14));
        if (voicesOpen) page.addView(ui.footnote("Tap a voice to hear it. Natural voices are AI-generated by OpenAI and need internet; "
                + "if they can't be reached, the glasses voice takes over."));

        // One list: no character, the built-in ones, the ones you created, then an empty slot to create another.
        page.addView(ui.caption("Characters"));
        List<String> all = new ArrayList<>();
        all.add("");
        all.addAll(Arrays.asList(Style.CHARACTERS));
        List<String> mine = new ArrayList<>(Style.customs(p).keySet());
        java.util.Collections.reverse(mine); // oldest first, so a new one lands just before the empty slot
        all.addAll(mine);
        all.add(CREATE_SLOT);
        tileGrid(page, all, character);

        page.addView(ui.caption("Colours"));
        LinearLayout colours = ui.group();
        for (Style.Phase ph : Style.Phase.values()) ui.addToGroup(colours, colourRow(ph, character));
        page.addView(colours);
        page.addView(ui.footnote("Warnings and questions keep their own colours so they stand out."));

        TextView preview = ui.text("Preview on the glasses", 16, Color.rgb(24, 18, 44), Ui.MEDIUM);
        preview.setGravity(Gravity.CENTER);
        preview.setPadding(0, ui.dp(15), 0, ui.dp(15));
        preview.setBackground(ui.glow(16));
        preview.setClickable(true);
        preview.setOnClickListener(v -> {
            FlowService svc = FlowService.instance;
            if (svc != null) svc.main.post(svc::previewPill);
        });
        page.addView(spaced(preview, 22));
    }

    void tileGrid(LinearLayout page, List<String> names, String character) {
        LinearLayout line = null;
        for (int i = 0; i < names.size(); i++) {
            if (i % 4 == 0) {
                line = new LinearLayout(this);
                page.addView(spaced(line, i == 0 ? 0 : 10));
            }
            String name = names.get(i);
            line.addView(characterTile(name, name.equals(character)), tileParams());
        }
        for (int i = names.size() % 4; i > 0 && i < 4; i++) line.addView(new View(this), tileParams());
    }

    LinearLayout.LayoutParams tileParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.rightMargin = ui.dp(10);
        return lp;
    }

    static final String CREATE_SLOT = "+create";

    /** The empty slot at the end of the characters: opens the create flow. */
    View createTile() {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER_HORIZONTAL);
        tile.setPadding(ui.dp(8), ui.dp(16), ui.dp(8), ui.dp(14));
        android.graphics.drawable.GradientDrawable bg = ui.rounded(Color.BLACK, 20);
        bg.setStroke(ui.dp(2), Ui.HAIRLINE, ui.dp(8), ui.dp(6)); // dashed: an unfilled slot
        tile.setBackground(bg);
        TextView plus = ui.text("+", 34, Ui.SECONDARY, Ui.REGULAR);
        plus.setGravity(Gravity.CENTER);
        tile.addView(plus, new LinearLayout.LayoutParams(ui.dp(56), ui.dp(56)));
        TextView label = ui.text("Create your own", 14, Ui.SECONDARY, Ui.MEDIUM);
        label.setPadding(0, ui.dp(10), 0, 0);
        label.setGravity(Gravity.CENTER);
        tile.addView(label, new LinearLayout.LayoutParams(-1, -2));
        tile.setClickable(true);
        tile.setOnClickListener(v -> startActivity(new android.content.Intent(this, CreateActivity.class)));
        return tile;
    }

    View characterTile(String name, boolean on) {
        if (name.equals(CREATE_SLOT)) return createTile();
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER_HORIZONTAL);
        tile.setPadding(ui.dp(8), ui.dp(16), ui.dp(8), ui.dp(14));
        android.graphics.drawable.GradientDrawable bg = ui.rounded(on ? Ui.GLASS_PRESSED : Ui.GLASS, 20);
        if (on) bg.setStroke(ui.dp(2), Ui.ACCENT);
        tile.setBackground(bg);
        if (name.isEmpty()) {
            TextView aa = ui.text("Aa", 26, Ui.TEXT, Ui.MEDIUM);
            aa.setGravity(Gravity.CENTER);
            tile.addView(aa, new LinearLayout.LayoutParams(ui.dp(56), ui.dp(56)));
        } else {
            CharacterView face = new CharacterView(this) {
                @Override protected void onDraw(android.graphics.Canvas canvas) {
                    phase = Style.Phase.values()[(int) (android.os.SystemClock.uptimeMillis() / 2500) % 3];
                    super.onDraw(canvas);
                }
            };
            face.level = MainActivity::fakeVoice;
            face.set(name, Style.Phase.LISTEN, Ui.TEXT, Ui.GLASS);
            tile.addView(face, new LinearLayout.LayoutParams(ui.dp(56), ui.dp(56)));
        }
        TextView label = ui.text(name.isEmpty() ? "None" : Style.displayName(prefs(), name), 14, on ? Ui.TEXT : Ui.SECONDARY, Ui.MEDIUM);
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        label.setPadding(0, ui.dp(10), 0, 0);
        label.setGravity(Gravity.CENTER);
        tile.addView(label, new LinearLayout.LayoutParams(-1, -2));
        tile.setClickable(true);
        tile.setOnClickListener(v -> { prefs().edit().putString("character", name).apply(); show("Agent"); });
        if (name.startsWith(Style.CUSTOM)) tile.setOnLongClickListener(v -> {
            String gone = Style.displayName(prefs(), name);
            Style.deleteCustom(prefs(), name);
            Style.forget(name);
            android.widget.Toast.makeText(this, "Removed " + gone, android.widget.Toast.LENGTH_SHORT).show();
            show("Agent");
            return true;
        });
        return tile;
    }

    View colourRow(Style.Phase ph, String character) {
        SharedPreferences p = prefs();
        int current = Style.color(p, ph);
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12));

        FrameLayout chip = new FrameLayout(this);
        chip.setBackground(ui.rounded(current, 12));
        if (!character.isEmpty()) {
            CharacterView face = new CharacterView(this);
            face.level = MainActivity::fakeVoice;
            face.set(character, ph, Style.textOn(current), current);
            chip.addView(face, new FrameLayout.LayoutParams(ui.dp(30), ui.dp(30), Gravity.CENTER));
        }
        r.addView(chip, new LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)));

        TextView name = ui.text(Style.PHASE_NAMES[ph.ordinal()], 17, Ui.TEXT, Ui.REGULAR);
        name.setPadding(ui.dp(14), 0, 0, 0);
        r.addView(name, new LinearLayout.LayoutParams(0, -2, 1));

        for (Object[] c : Style.COLORS) {
            int color = (Integer) c[1];
            View sw = ui.swatch(color, color == current);
            sw.setContentDescription(c[0] + " for " + Style.PHASE_NAMES[ph.ordinal()]);
            sw.setClickable(true);
            sw.setOnClickListener(v -> { p.edit().putInt(Style.key(ph), color).apply(); show("Agent"); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ui.dp(34), ui.dp(34));
            lp.leftMargin = ui.dp(6);
            r.addView(sw, lp);
        }
        return r;
    }

    /** A pretend voice so the previews look alive. */
    static float fakeVoice() {
        double t = android.os.SystemClock.uptimeMillis();
        return (float) Math.abs(Math.sin(t / 190.0) * Math.sin(t / 560.0));
    }

    // ---------------- Apps ----------------

    void appsPage(LinearLayout page) {
        SharedPreferences p = prefs();
        org.json.JSONArray apps = XrApps.list(p);
        String name = Vocabulary.agentName(p);
        TextView lead = ui.text("Say \"Hey " + name + ", build me…\" and your agent writes a WebXR app and opens it. "
                + "Say \"Hey " + name + ", make it…\" to change the one you're using.", 15, Ui.SECONDARY, Ui.REGULAR);
        lead.setLineSpacing(0, 1.2f);
        lead.setPadding(ui.dp(4), ui.dp(16), ui.dp(4), 0);
        page.addView(lead);
        if (apps.length() == 0) {
            page.addView(ui.footnote("No apps yet. Try \"Hey " + name + ", build me an app where I can feed a dog in my house.\""));
            return;
        }
        page.addView(ui.caption("Your apps"));
        LinearLayout group = ui.group();
        for (int i = 0; i < apps.length(); i++) {
            org.json.JSONObject a = apps.optJSONObject(i);
            String id = a.optString("id");
            LinearLayout r = ui.row(a.optString("title"), a.optString("summary"), ui.chevronDetail("Open"));
            ui.pressable(r, v -> new Thread(() -> XrApps.openAndEnter(this, id)).start());
            r.setOnLongClickListener(v -> {
                XrApps.delete(this, id);
                android.widget.Toast.makeText(this, "Deleted " + a.optString("title"), android.widget.Toast.LENGTH_SHORT).show();
                show("Apps");
                return true;
            });
            ui.addToGroup(group, r);
        }
        page.addView(group);
        page.addView(ui.footnote("Tap to open it in XR. Long-press to delete."));

        org.json.JSONObject latest = apps.optJSONObject(0);
        LinearLayout studio = ui.row("Try it in AI Studio instead", "Copies \"" + latest.optString("title") + "\"'s request and opens Google AI Studio", ui.chevronDetail("›"));
        ui.pressable(studio, v -> {
            ((android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(
                    android.content.ClipData.newPlainText("XR app request", "Using XR Blocks, build: " + latest.optString("prompt")));
            android.widget.Toast.makeText(this, "Request copied. Paste it into AI Studio.", android.widget.Toast.LENGTH_LONG).show();
            startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://aistudio.google.com/apps")));
        });
        page.addView(ui.caption("Fallback"));
        page.addView(ui.group(studio));
    }

    // ---------------- Settings ----------------

    void settingsPage(LinearLayout page) {
        SharedPreferences p = prefs();
        Ui.Toggle polish = new Ui.Toggle(this, p.getBoolean("cleanup", true));
        LinearLayout polishRow = ui.row("Polish with Claude", "Removes filler words, fixes punctuation, applies \"no wait, I mean…\"", polish);
        page.addView(spaced(ui.group(ui.pressable(polishRow, v -> {
            p.edit().putBoolean("cleanup", !p.getBoolean("cleanup", true)).apply();
            show("Settings");
        })), 16));

        Ui.Toggle smartToggle = new Ui.Toggle(this, p.getBoolean("smart_mode", true));
        LinearLayout smartRow = ui.row("Smart mode", "Decides between typing and the agent from what's on screen", smartToggle);
        page.addView(spaced(ui.group(ui.pressable(smartRow, v -> {
            p.edit().putBoolean("smart_mode", !p.getBoolean("smart_mode", true)).apply();
            show("Settings");
        })), 12));
        page.addView(ui.footnote("No text field selected: it's for the agent. A text field selected: it's typed, unless it's clearly a command. "
                + "Tap the volume buttons within 3 seconds of text appearing to send those words to the agent instead."));

        page.addView(ui.caption("Vocabulary"));
        EditText words = new EditText(this);
        words.setText(p.getString("custom_words", ""));
        words.setHint("Juilliard, Future Stages, EDC, …");
        styleField(words);
        words.setMinLines(2);
        words.setGravity(Gravity.TOP | Gravity.START);
        words.setPadding(ui.dp(18), ui.dp(14), ui.dp(18), ui.dp(14));
        words.setBackground(ui.rounded(Ui.GLASS, 20));
        words.addTextChangedListener(onText(v -> p.edit().putString("custom_words", v).apply()));
        page.addView(words);
        page.addView(ui.footnote("Names and terms you say often, separated by commas, so they're spelled right. "
                + "XREAL Aura and Android XR terms like auto spatialization, passthrough and Home Space are built in."));

        page.addView(ui.caption("Controls"));
        page.addView(ui.group(
                ui.row("Hold both volume buttons", null, ui.chevronDetail("Talk")),
                ui.row("Tap both volume buttons", null, ui.chevronDetail("Stop")),
                ui.row("Tap right after text appears", null, ui.chevronDetail("Send to agent")),
                ui.row("Start with \"Hey " + Vocabulary.agentName(p) + "\"", null, ui.chevronDetail("Agent")),
                ui.row("Hold and say \"yes\"", null, ui.chevronDetail("Approve"))));

        page.addView(ui.caption("Status"));
        FlowService s = FlowService.instance;
        boolean helper = s != null && s.helperConnected;
        page.addView(ui.group(
                ui.row("XR Flow service", null, statusText(s != null, "On", "Off")),
                ui.row("Volume buttons", null, statusText(helper, "Connected", "Not connected")),
                ui.row("OpenAI", null, statusText(p.getString("openai_key", null) != null, "Ready", "No key")),
                ui.row("Claude", null, statusText(p.getString("anthropic_key", null) != null, "Ready", "No key")),
                ui.row("Shared memory (Mem0)", null, statusText(p.getString("mem0_key", null) != null, "Connected", "Not set up"))));
        if (s == null) page.addView(ui.footnote("Turn on XR Flow in Settings → Accessibility."));
        else if (!helper) page.addView(ui.footnote("After a restart, run start-helper.sh from your Mac to reconnect the volume buttons."));
    }

    View statusText(boolean ok, String good, String bad) {
        LinearLayout l = new LinearLayout(this);
        l.setGravity(Gravity.CENTER_VERTICAL);
        View dot = new View(this);
        dot.setBackground(ui.rounded(ok ? Ui.GOOD : Ui.WARN, 4));
        l.addView(dot, new LinearLayout.LayoutParams(ui.dp(8), ui.dp(8)));
        TextView t = ui.text(ok ? good : bad, 15, Ui.SECONDARY, Ui.REGULAR);
        t.setPadding(ui.dp(8), 0, 0, 0);
        l.addView(t);
        return l;
    }

    // ---------------- helpers ----------------

    /** A right-aligned text field that sits at the end of a row. */
    EditText inlineField(String value, String hint, java.util.function.Consumer<String> onChange) {
        EditText f = new EditText(this);
        f.setText(value);
        f.setHint(hint);
        styleField(f);
        f.setSingleLine(true);
        f.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        f.setBackground(null);
        f.setPadding(ui.dp(8), 0, 0, 0);
        f.setMinWidth(ui.dp(220));
        f.addTextChangedListener(onText(onChange));
        return f;
    }

    void styleField(EditText f) {
        f.setTextColor(Ui.TEXT);
        f.setHintTextColor(Ui.SECONDARY);
        f.setTypeface(Ui.REGULAR);
        f.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
    }

    static TextWatcher onText(java.util.function.Consumer<String> onChange) {
        return new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable s) { onChange.accept(s.toString()); }
        };
    }

    View spaced(View v, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = ui.dp(topDp);
        v.setLayoutParams(lp);
        return v;
    }

    SharedPreferences prefs() { return getSharedPreferences("auraflow", MODE_PRIVATE); }
}
