package com.soracis.fiveatatime;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Display;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Five at a Time — a tiny home launcher for the AYN Thor.
 * Wake the device, see only your current five games, tap one to play.
 * ROM files are only ever referenced through SAF grants; never moved,
 * renamed, or deleted. No internet, no accounts, all data on-device.
 */
public class MainActivity extends Activity {
    private static final int REQ_TREE = 42;
    private static final int BG = Color.rgb(10, 10, 18);
    private static final int PANEL = Color.rgb(22, 22, 36);
    private static final int INK = Color.rgb(238, 238, 248);
    private static final int DIM = Color.rgb(165, 165, 190);
    private static final int GOLD = Color.rgb(255, 190, 0);
    private static final int GREEN = Color.rgb(110, 230, 130);

    private SharedPreferences prefs;
    private JSONObject state;
    private String screen = "home"; // home | setup | survey | drawer
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Random rng = new Random();
    private StatsPresentation presentation;
    private boolean scanning = false;

    // ---------------- state ----------------
    private JSONObject freshState() {
        JSONObject s = new JSONObject();
        try {
            s.put("roots", new JSONArray());
            s.put("library", new JSONArray());
            s.put("demoMode", false);
            s.put("survey", new JSONObject());
            s.put("surveyDone", false);
            s.put("mode", "three");
            s.put("pickedConsoles", new JSONArray());
            s.put("emuChoice", new JSONObject());
            s.put("currentSet", new JSONArray());
            s.put("vetoUsed", false);
            s.put("setCounted", false);
            s.put("progress", new JSONObject());
            s.put("finished", new JSONObject());
            s.put("pin", "");
            s.put("setsCompleted", 0);
        } catch (Exception ignored) {}
        return s;
    }

    private void loadState() {
        prefs = getSharedPreferences("fiveatatime", MODE_PRIVATE);
        String raw = prefs.getString("state", null);
        if (raw == null) { state = freshState(); return; }
        try {
            state = new JSONObject(raw);
            JSONObject fresh = freshState();
            JSONArray names = fresh.names();
            for (int i = 0; names != null && i < names.length(); i++) {
                String k = names.optString(i);
                if (!state.has(k)) state.put(k, fresh.opt(k));
            }
        } catch (Exception e) {
            state = freshState();
        }
    }

    private void save() {
        prefs.edit().putString("state", state.toString()).apply();
    }

    private JSONArray arr(String key) {
        JSONArray a = state.optJSONArray(key);
        if (a == null) { a = new JSONArray(); try { state.put(key, a); } catch (Exception ignored) {} }
        return a;
    }

    private JSONObject obj(String key) {
        JSONObject o = state.optJSONObject(key);
        if (o == null) { o = new JSONObject(); try { state.put(key, o); } catch (Exception ignored) {} }
        return o;
    }

    private List<JSONObject> library() {
        List<JSONObject> out = new ArrayList<>();
        JSONArray a = arr("library");
        for (int i = 0; i < a.length(); i++) {
            JSONObject g = a.optJSONObject(i);
            if (g != null) out.add(g);
        }
        return out;
    }

    private JSONObject gameById(String id) {
        for (JSONObject g : library()) {
            if (id.equals(g.optString("id"))) return g;
        }
        return null;
    }

    private List<String> currentSetIds() {
        List<String> out = new ArrayList<>();
        JSONArray a = arr("currentSet");
        for (int i = 0; i < a.length(); i++) out.add(a.optString(i));
        return out;
    }

    private JSONObject progressFor(String id) {
        JSONObject all = obj("progress");
        JSONObject p = all.optJSONObject(id);
        if (p == null) {
            p = new JSONObject();
            try {
                p.put("sessions", 0);
                p.put("minutes", 0);
                p.put("bounces", new JSONArray());
                p.put("status", "active");
                all.put(id, p);
            } catch (Exception ignored) {}
        }
        return p;
    }

    private boolean isDone(String id) {
        String st = progressFor(id).optString("status", "active");
        return !"active".equals(st);
    }

    private boolean allDone() {
        List<String> ids = currentSetIds();
        if (ids.isEmpty()) return false;
        for (String id : ids) if (!isDone(id)) return false;
        return true;
    }

    // ---------------- lifecycle ----------------
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        loadState();
        render();
    }

    @Override
    protected void onResume() {
        super.onResume();
        handlePendingSession();
        showPresentation();
        if ("home".equals(screen)) render();
        updatePresentation();
    }

    @Override
    protected void onDestroy() {
        if (presentation != null) {
            try { presentation.dismiss(); } catch (Exception ignored) {}
            presentation = null;
        }
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (!"home".equals(screen)) {
            screen = "home";
            render();
        }
        // On the shelf, Back does nothing: this is home now.
    }

    /** A game was launched earlier; coming back to the launcher ends the
     *  (approximate) session. Guideline tracking, not surveillance. */
    private void handlePendingSession() {
        JSONObject pending = state.optJSONObject("pending");
        if (pending == null) return;
        String id = pending.optString("id");
        long ts = pending.optLong("ts", 0);
        try { state.remove("pending"); } catch (Exception ignored) {}
        if (id.isEmpty() || ts == 0) { save(); return; }
        long elapsedMin = (System.currentTimeMillis() - ts) / 60000L;
        JSONObject game = gameById(id);
        String title = game == null ? "That game" : game.optString("title");
        if (elapsedMin < 1) {
            toast("Back already — if the emulator didn't open, long-press the card for options.");
            save();
            return;
        }
        recordSession(id, (int) Math.min(elapsedMin, 600));
        JSONObject p = progressFor(id);
        toast(title + ": session " + p.optInt("sessions") + ", ~"
            + fmtMinutes(p.optInt("minutes")) + " total"
            + (isDone(id) ? " — that one's DONE ✓" : ""));
        save();
    }

    private void recordSession(String id, int minutes) {
        JSONObject p = progressFor(id);
        try {
            p.put("sessions", p.optInt("sessions") + 1);
            p.put("minutes", p.optInt("minutes") + minutes);
            if (minutes < 20) {
                String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US)
                    .format(new Date());
                JSONArray bounces = p.optJSONArray("bounces");
                if (bounces == null) { bounces = new JSONArray(); p.put("bounces", bounces); }
                boolean seen = false;
                for (int i = 0; i < bounces.length(); i++) {
                    if (today.equals(bounces.optString(i))) seen = true;
                }
                if (!seen) bounces.put(today);
            }
            // Done guideline: ~5 hours played, or bounced 3 separate nights.
            if ("active".equals(p.optString("status"))
                    && (p.optInt("minutes") >= 300
                        || (p.optJSONArray("bounces") != null
                            && p.optJSONArray("bounces").length() >= 3))) {
                p.put("status", "done");
                obj("finished").put(id, "done");
            }
        } catch (Exception ignored) {}
        checkSetComplete();
    }

    private void checkSetComplete() {
        if (allDone() && !state.optBoolean("setCounted")) {
            try {
                state.put("setCounted", true);
                state.put("setsCompleted", state.optInt("setsCompleted") + 1);
            } catch (Exception ignored) {}
        }
    }

    // ---------------- small UI helpers ----------------
    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private TextView tv(String text, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private Button btn(String text, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(16);
        b.setTextColor(INK);
        b.setAllCaps(false);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(PANEL);
        bg.setCornerRadius(dp(12));
        bg.setStroke(dp(1), Color.rgb(70, 70, 105));
        b.setBackground(bg);
        b.setPadding(dp(16), dp(10), dp(16), dp(10));
        b.setFocusable(true);
        if (click != null) b.setOnClickListener(click);
        b.setOnFocusChangeListener((v, focused) -> {
            GradientDrawable g = new GradientDrawable();
            g.setColor(focused ? Color.rgb(45, 42, 80) : PANEL);
            g.setCornerRadius(dp(12));
            g.setStroke(dp(focused ? 3 : 1), focused ? GOLD : Color.rgb(70, 70, 105));
            v.setBackground(g);
        });
        return b;
    }

    private LinearLayout col() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
    }

    private String fmtMinutes(int minutes) {
        if (minutes < 60) return minutes + "m";
        return (minutes / 60) + "h " + (minutes % 60) + "m";
    }

    private GradientDrawable panelBg(int fill, int stroke, int strokeDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(16));
        g.setStroke(dp(strokeDp), stroke);
        return g;
    }

    private void render() {
        switch (screen) {
            case "setup": renderSetup(); break;
            case "survey": renderSurvey(); break;
            case "drawer": renderDrawer(); break;
            default: renderHome(); break;
        }
        updatePresentation();
    }

    private LinearLayout scaffold(String subtitle) {
        LinearLayout root = col();
        GradientDrawable bg = new GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{Color.rgb(16, 14, 34), BG});
        root.setBackground(bg);
        root.setPadding(dp(20), dp(14), dp(20), dp(14));

        LinearLayout header = row();
        TextView title = tv("FIVE AT A TIME", 26, GOLD, true);
        title.setLetterSpacing(0.08f);
        // Hidden escape hatch: long-press the title.
        title.setOnLongClickListener(v -> { escapeHatch(); return true; });
        header.addView(title);
        TextView ver = tv("  v1.0", 13, DIM, false);
        header.addView(ver);
        View spacer = new View(this);
        header.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1));
        if (!"home".equals(screen)) {
            header.addView(btn("⌂ Shelf", v -> { screen = "home"; render(); }));
        }
        header.addView(btn("⚙ Setup", v -> { screen = "setup"; render(); }));
        root.addView(header);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView sub = tv(subtitle, 15, DIM, false);
            sub.setPadding(0, dp(4), 0, dp(8));
            root.addView(sub);
        }
        return root;
    }

    // ---------------- home shelf ----------------
    private void renderHome() {
        List<JSONObject> lib = library();
        List<String> ids = currentSetIds();
        boolean demo = state.optBoolean("demoMode");

        String subtitle;
        if (lib.isEmpty()) subtitle = "Your whole library is too much. Five games is not.";
        else if (ids.isEmpty()) subtitle = lib.size() + " games on the shelf"
            + (demo ? " (demo)" : "") + " — ready to draw five.";
        else if (allDone()) subtitle = "Set complete. Nice work. Draw five more when ready.";
        else {
            int done = 0;
            for (String id : ids) if (isDone(id)) done++;
            subtitle = "Current five — " + done + " of " + ids.size() + " done. "
                + "Done = beaten, ~5 hours, or bounced 3 nights.";
        }

        LinearLayout root = scaffold(subtitle);

        if (lib.isEmpty()) {
            root.addView(welcomeView());
            setContentView(root);
            return;
        }

        if (ids.isEmpty()) {
            LinearLayout mid = col();
            mid.setGravity(Gravity.CENTER);
            mid.setPadding(dp(30), dp(30), dp(30), dp(30));
            TextView big = tv("No current five.", 30, INK, true);
            big.setGravity(Gravity.CENTER);
            mid.addView(big);
            TextView hint = tv(modeSummary(), 16, DIM, false);
            hint.setGravity(Gravity.CENTER);
            hint.setPadding(0, dp(8), 0, dp(20));
            mid.addView(hint);
            Button draw = btn("🎲  Draw my five", v -> drawSet());
            draw.setTextSize(22);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.gravity = Gravity.CENTER_HORIZONTAL;
            mid.addView(draw, lp);
            TextView stats = tv(libraryStats(), 15, DIM, false);
            stats.setGravity(Gravity.CENTER);
            stats.setPadding(0, dp(24), 0, 0);
            mid.addView(stats);
            root.addView(mid, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
            setContentView(root);
            draw.requestFocus();
            return;
        }

        // The shelf: five cartridge cards.
        boolean landscape = getResources().getDisplayMetrics().widthPixels
            >= getResources().getDisplayMetrics().heightPixels;
        LinearLayout shelf = new LinearLayout(this);
        shelf.setOrientation(landscape ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        shelf.setGravity(Gravity.CENTER);
        for (String id : ids) {
            JSONObject game = gameById(id);
            if (game == null) continue;
            View card = gameCard(game);
            LinearLayout.LayoutParams lp = landscape
                ? new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1)
                : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(dp(6), dp(6), dp(6), dp(6));
            shelf.addView(card, lp);
        }
        if (landscape) {
            root.addView(shelf, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
            // Wooden shelf plank
            View plank = new View(this);
            GradientDrawable wood = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.rgb(150, 92, 40), Color.rgb(96, 56, 24)});
            wood.setCornerRadius(dp(6));
            plank.setBackground(wood);
            LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(16));
            pp.setMargins(dp(2), dp(2), dp(2), dp(10));
            root.addView(plank, pp);
        } else {
            ScrollView sv = new ScrollView(this);
            sv.addView(shelf);
            root.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        }

        LinearLayout footer = row();
        footer.setGravity(Gravity.CENTER);
        if (allDone()) {
            Button more = btn("🎲  Draw five more", v -> drawSet());
            more.setTextSize(20);
            footer.addView(more);
        } else if (ids.size() < 5) {
            Button topUp = btn("🎲  Top up to five", v -> topUpSet());
            topUp.setTextSize(18);
            footer.addView(topUp);
        } else {
            String veto = state.optBoolean("vetoUsed")
                ? "Veto used for this set"
                : "One veto left — long-press a card to swap it";
            footer.addView(tv(veto + "   ·   Long-press a card: beaten / dropped / done",
                14, DIM, false));
        }
        root.addView(footer);
        setContentView(root);
    }

    private View welcomeView() {
        LinearLayout mid = col();
        mid.setGravity(Gravity.CENTER);
        mid.setPadding(dp(30), dp(20), dp(30), dp(20));
        TextView big = tv("Wake up. See five games.\nPlay one.", 32, INK, true);
        big.setGravity(Gravity.CENTER);
        mid.addView(big);
        TextView hint = tv("Point me at your ROM folder(s). I only reference the files — "
            + "never move, rename, or delete anything. Then I draw five games, "
            + "weighted toward stuff you'll actually like, and that's your shelf "
            + "until they're done.", 16, DIM, false);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(dp(20), dp(14), dp(20), dp(24));
        mid.addView(hint);

        LinearLayout buttons = row();
        buttons.setGravity(Gravity.CENTER);
        Button add = btn("📁  Add ROM folder", v -> pickFolder());
        add.setTextSize(19);
        buttons.addView(add);
        TextView gap = tv("   ", 16, DIM, false);
        buttons.addView(gap);
        Button demo = btn("▶  Try the demo shelf", v -> loadDemo());
        demo.setTextSize(19);
        buttons.addView(demo);
        mid.addView(buttons);

        TextView note = tv("Demo shelf = fake sample games so you can poke the UI "
            + "before granting folder access.", 13, DIM, false);
        note.setGravity(Gravity.CENTER);
        note.setPadding(0, dp(14), 0, 0);
        mid.addView(note);
        return mid;
    }

    private View gameCard(JSONObject game) {
        String id = game.optString("id");
        String title = game.optString("title", "Unknown");
        String console = game.optString("console", "Other");
        int accent = Catalog.consoleColor(console);
        JSONObject p = progressFor(id);
        String status = p.optString("status", "active");
        boolean done = !"active".equals(status);

        LinearLayout card = col();
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        card.setBackground(panelBg(PANEL, accent, 2));
        card.setFocusable(true);
        card.setClickable(true);
        card.setOnClickListener(v -> launchGame(game));
        card.setOnLongClickListener(v -> { cardMenu(game); return true; });
        card.setOnFocusChangeListener((v, focused) -> {
            v.setBackground(panelBg(focused ? Color.rgb(38, 34, 70) : PANEL,
                focused ? GOLD : accent, focused ? 4 : 2));
            v.setScaleX(focused ? 1.03f : 1f);
            v.setScaleY(focused ? 1.03f : 1f);
            v.setElevation(focused ? dp(10) : dp(2));
        });

        // Cartridge label art: console-colored block, big initial.
        TextView art = tv(title.isEmpty() ? "?" : title.substring(0, 1).toUpperCase(Locale.US),
            54, Color.rgb(12, 12, 22), true);
        art.setGravity(Gravity.CENTER);
        GradientDrawable artBg = new GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            new int[]{accent, darken(accent)});
        artBg.setCornerRadius(dp(12));
        art.setBackground(artBg);
        art.setAlpha(done ? 0.45f : 1f);
        LinearLayout.LayoutParams artLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(120));
        artLp.setMargins(0, 0, 0, dp(10));
        card.addView(art, artLp);

        TextView consoleTv = tv(console.toUpperCase(Locale.US)
            + (game.optBoolean("demo") ? "  ·  DEMO" : ""), 13, accent, true);
        consoleTv.setLetterSpacing(0.12f);
        card.addView(consoleTv);

        TextView titleTv = tv(title, 20, done ? DIM : INK, true);
        titleTv.setMaxLines(3);
        titleTv.setPadding(0, dp(4), 0, dp(4));
        card.addView(titleTv);

        String genre = Catalog.genreFor(title);
        if (genre != null) card.addView(tv(genre, 13, DIM, false));

        View spacer = new View(this);
        card.addView(spacer, new LinearLayout.LayoutParams(1, 0, 1));

        if (done) {
            String stamp = "beaten".equals(status) ? "✓ BEATEN"
                : "dropped".equals(status) ? "✕ DROPPED" : "✓ DONE";
            TextView s = tv(stamp, 18, GREEN, true);
            card.addView(s);
        } else {
            int bounces = p.optJSONArray("bounces") == null
                ? 0 : p.optJSONArray("bounces").length();
            String prog = p.optInt("sessions") == 0
                ? "Not started yet"
                : p.optInt("sessions") + " session(s) · ~"
                    + fmtMinutes(p.optInt("minutes"))
                    + (bounces > 0 ? " · bounced " + bounces + "/3 nights" : "");
            card.addView(tv(prog, 13, DIM, false));
            card.addView(tv("▶  Tap / A to play", 14, GOLD, true));
        }
        return card;
    }

    private int darken(int color) {
        return Color.rgb((int) (Color.red(color) * 0.55f),
            (int) (Color.green(color) * 0.55f),
            (int) (Color.blue(color) * 0.55f));
    }

    private void cardMenu(JSONObject game) {
        String id = game.optString("id");
        String title = game.optString("title");
        List<String> items = new ArrayList<>();
        items.add("▶ Play");
        if (!isDone(id)) {
            items.add("✓ Mark beaten");
            items.add("✓ Done anyway (counts as done)");
            items.add("✕ Dropped — not for me");
            if (!state.optBoolean("vetoUsed")) items.add("🎲 Veto — swap this one (once per set)");
        } else {
            items.add("↩ Put it back in play");
        }
        items.add("ℹ Emulator info");
        new AlertDialog.Builder(this)
            .setTitle(title)
            .setItems(items.toArray(new String[0]), (d, which) -> {
                String pick = items.get(which);
                if (pick.startsWith("▶")) launchGame(game);
                else if (pick.contains("beaten")) markStatus(id, "beaten");
                else if (pick.contains("Done anyway")) markStatus(id, "done");
                else if (pick.contains("Dropped")) markStatus(id, "dropped");
                else if (pick.contains("Veto")) veto(game);
                else if (pick.contains("back in play")) {
                    try {
                        progressFor(id).put("status", "active");
                        obj("finished").remove(id);
                        state.put("setCounted", false);
                    } catch (Exception ignored) {}
                    save(); render();
                } else if (pick.contains("Emulator")) {
                    String console = game.optString("console");
                    toast(console + " → " + emulatorLabelFor(console)
                        + "\nFile: " + game.optString("path", game.optString("title")));
                }
            })
            .show();
    }

    private void markStatus(String id, String status) {
        try {
            progressFor(id).put("status", status);
            obj("finished").put(id, status);
        } catch (Exception ignored) {}
        checkSetComplete();
        save();
        render();
    }

    private void veto(JSONObject game) {
        List<JSONObject> pool = drawPool();
        pool.removeIf(g -> currentSetIds().contains(g.optString("id")));
        String mode = state.optString("mode", "three");
        if ("three".equals(mode) && !pickedConsoles().isEmpty()) {
            List<JSONObject> filtered = new ArrayList<>(pool);
            filtered.removeIf(g -> !pickedConsoles().contains(g.optString("console")));
            if (!filtered.isEmpty()) pool = filtered;
        } else if ("perconsole".equals(mode)) {
            List<JSONObject> same = new ArrayList<>(pool);
            same.removeIf(g -> !game.optString("console").equals(g.optString("console")));
            if (!same.isEmpty()) pool = same;
        }
        if (pool.isEmpty()) {
            toast("Nothing left to swap in — the pool is empty.");
            return;
        }
        JSONObject replacement = weightedPick(pool);
        try {
            JSONArray set = arr("currentSet");
            for (int i = 0; i < set.length(); i++) {
                if (game.optString("id").equals(set.optString(i))) {
                    set.put(i, replacement.optString("id"));
                }
            }
            state.put("vetoUsed", true);
        } catch (Exception ignored) {}
        progressFor(replacement.optString("id"));
        save();
        toast("Swapped in: " + replacement.optString("title")
            + " (" + replacement.optString("console") + "). Veto spent.");
        render();
    }

    // ---------------- draw ----------------
    private String modeSummary() {
        String mode = state.optString("mode", "three");
        if ("all".equals(mode)) return "Draw mode: five across all consoles.";
        if ("perconsole".equals(mode)) return "Draw mode: one game per console (five consoles).";
        List<String> picked = pickedConsoles();
        return "Draw mode: five across " + (picked.isEmpty()
            ? "3 consoles (pick them in Setup)" : String.join(" + ", picked)) + ".";
    }

    private List<String> pickedConsoles() {
        List<String> out = new ArrayList<>();
        JSONArray a = arr("pickedConsoles");
        for (int i = 0; i < a.length(); i++) out.add(a.optString(i));
        return out;
    }

    private Map<String, Integer> consoleCounts() {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String c : Catalog.CONSOLE_ORDER) counts.put(c, 0);
        for (JSONObject g : library()) {
            String c = g.optString("console", "Other");
            counts.put(c, counts.containsKey(c) ? counts.get(c) + 1 : 1);
        }
        counts.values().removeIf(v -> v == 0);
        return counts;
    }

    private String libraryStats() {
        Map<String, Integer> counts = consoleCounts();
        if (counts.isEmpty()) return "";
        StringBuilder sb = new StringBuilder("On your shelf: ");
        boolean first = true;
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            if (!first) sb.append(" · ");
            sb.append(e.getKey()).append(" ").append(e.getValue());
            first = false;
        }
        int finished = obj("finished").length();
        if (finished > 0) sb.append("\nFinished so far: ").append(finished);
        if (state.optInt("setsCompleted") > 0) {
            sb.append(" · Sets completed: ").append(state.optInt("setsCompleted"));
        }
        return sb.toString();
    }

    /** Games eligible to be drawn: not finished before. */
    private List<JSONObject> drawPool() {
        JSONObject finished = obj("finished");
        List<JSONObject> pool = new ArrayList<>();
        for (JSONObject g : library()) {
            if (!finished.has(g.optString("id"))) pool.add(g);
        }
        return pool;
    }

    private double weightFor(JSONObject game) {
        String genre = Catalog.genreFor(game.optString("title"));
        if (genre == null) return 1.2;
        int pref = obj("survey").optInt(genre, 1); // 2 love, 1 ok, 0 no
        if (pref == 2) return 4.0;
        if (pref == 0) return 0.05;
        return 1.0;
    }

    private JSONObject weightedPick(List<JSONObject> pool) {
        double total = 0;
        for (JSONObject g : pool) total += weightFor(g);
        double roll = rng.nextDouble() * total;
        for (JSONObject g : pool) {
            roll -= weightFor(g);
            if (roll <= 0) return g;
        }
        return pool.get(pool.size() - 1);
    }

    /** A rescan can shrink the set (files moved); refill to five. */
    private void topUpSet() {
        List<String> ids = currentSetIds();
        List<JSONObject> pool = drawPool();
        pool.removeIf(g -> ids.contains(g.optString("id")));
        if ("three".equals(state.optString("mode", "three"))
                && !pickedConsoles().isEmpty()) {
            List<JSONObject> filtered = new ArrayList<>(pool);
            filtered.removeIf(g -> !pickedConsoles().contains(g.optString("console")));
            if (!filtered.isEmpty()) pool = filtered;
        }
        try {
            JSONArray set = arr("currentSet");
            while (set.length() < 5 && !pool.isEmpty()) {
                JSONObject pick = weightedPick(pool);
                set.put(pick.optString("id"));
                progressFor(pick.optString("id"));
                pool.remove(pick);
            }
            state.put("setCounted", false);
        } catch (Exception ignored) {}
        save();
        render();
    }

    private void drawSet() {
        List<JSONObject> pool = drawPool();
        if (pool.isEmpty()) {
            toast("Nothing left to draw — everything's finished, or the shelf is empty.");
            return;
        }
        String mode = state.optString("mode", "three");
        List<JSONObject> picks = new ArrayList<>();

        if ("perconsole".equals(mode)) {
            Map<String, List<JSONObject>> byConsole = new HashMap<>();
            for (JSONObject g : pool) {
                byConsole.computeIfAbsent(g.optString("console"),
                    k -> new ArrayList<>()).add(g);
            }
            List<String> consoles = new ArrayList<>(byConsole.keySet());
            Collections.shuffle(consoles, rng);
            for (String c : consoles) {
                if (picks.size() >= 5) break;
                picks.add(weightedPick(byConsole.get(c)));
            }
        } else {
            List<JSONObject> eligible = new ArrayList<>(pool);
            if ("three".equals(mode)) {
                List<String> picked = pickedConsoles();
                if (!picked.isEmpty()) {
                    eligible.removeIf(g -> !picked.contains(g.optString("console")));
                    if (eligible.isEmpty()) eligible = new ArrayList<>(pool);
                    // Guarantee each picked console shows up at least once.
                    for (String c : picked) {
                        List<JSONObject> ofConsole = new ArrayList<>();
                        for (JSONObject g : eligible) {
                            if (c.equals(g.optString("console"))) ofConsole.add(g);
                        }
                        if (!ofConsole.isEmpty() && picks.size() < 5) {
                            JSONObject pick = weightedPick(ofConsole);
                            picks.add(pick);
                            eligible.remove(pick);
                        }
                    }
                }
            }
            while (picks.size() < 5 && !eligible.isEmpty()) {
                JSONObject pick = weightedPick(eligible);
                picks.add(pick);
                eligible.remove(pick);
            }
        }

        try {
            JSONArray set = new JSONArray();
            for (JSONObject g : picks) {
                set.put(g.optString("id"));
                progressFor(g.optString("id"));
            }
            state.put("currentSet", set);
            state.put("vetoUsed", false);
            state.put("setCounted", false);
        } catch (Exception ignored) {}
        save();
        screen = "home";
        render();
        if (picks.size() < 5) {
            toast("Only " + picks.size() + " game(s) left in the pool — that's your set.");
        }
    }

    // ---------------- demo shelf ----------------
    private void loadDemo() {
        try {
            JSONArray lib = new JSONArray();
            for (String[] row : Catalog.DEMO) {
                JSONObject g = new JSONObject();
                g.put("id", "demo:" + row[1] + ":" + row[0]);
                g.put("title", row[0]);
                g.put("console", row[1]);
                g.put("uri", "");
                g.put("path", "Demo shelf");
                g.put("demo", true);
                lib.put(g);
            }
            state.put("library", lib);
            state.put("demoMode", true);
            state.put("currentSet", new JSONArray());
            // Sensible default 3-console pick for the demo.
            JSONArray picked = new JSONArray();
            picked.put("PS2"); picked.put("GameCube"); picked.put("SNES");
            state.put("pickedConsoles", picked);
        } catch (Exception ignored) {}
        save();
        maybeSurveyPrompt();
        render();
    }

    private void maybeSurveyPrompt() {
        if (state.optBoolean("surveyDone")) return;
        new AlertDialog.Builder(this)
            .setTitle("Quick taste check?")
            .setMessage("30 seconds: tell me which genres you love or can't stand, "
                + "and I'll weight the draw toward games you'll actually play.")
            .setPositiveButton("Let's do it", (d, w) -> { screen = "survey"; render(); })
            .setNegativeButton("Skip", (d, w) -> {
                try { state.put("surveyDone", true); } catch (Exception ignored) {}
                save();
            })
            .show();
    }

    // ---------------- folder picking + scanning ----------------
    private void pickFolder() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
            | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(intent, REQ_TREE);
        } catch (Exception e) {
            toast("No folder picker available on this device.");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_TREE || resultCode != RESULT_OK || data == null) return;
        Uri treeUri = data.getData();
        if (treeUri == null) return;
        try {
            getContentResolver().takePersistableUriPermission(treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception ignored) {}
        String name = "ROM folder";
        try {
            String docId = DocumentsContract.getTreeDocumentId(treeUri);
            Uri docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId);
            try (Cursor c = getContentResolver().query(docUri,
                    new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME},
                    null, null, null)) {
                if (c != null && c.moveToFirst()) name = c.getString(0);
            }
        } catch (Exception ignored) {}
        try {
            JSONArray roots = arr("roots");
            boolean exists = false;
            for (int i = 0; i < roots.length(); i++) {
                if (treeUri.toString().equals(roots.optJSONObject(i).optString("uri"))) {
                    exists = true;
                }
            }
            if (!exists) {
                JSONObject root = new JSONObject();
                root.put("uri", treeUri.toString());
                root.put("name", name);
                roots.put(root);
            }
            state.put("demoMode", false);
        } catch (Exception ignored) {}
        save();
        scanAll(true);
    }

    private static final Pattern DISC = Pattern.compile(
        "(?i)[\\(\\[]?\\s*(disc|disk|cd)\\s*([0-9]+)\\s*[\\)\\]]?");
    private static final Pattern TAGS = Pattern.compile("\\([^)]*\\)|\\[[^\\]]*\\]");

    private String cleanTitle(String fileName) {
        String name = fileName;
        int dot = name.lastIndexOf('.');
        if (dot > 0) name = name.substring(0, dot);
        name = name.replace('_', ' ');
        Matcher disc = DISC.matcher(name);
        String discLabel = "";
        if (disc.find()) discLabel = " (Disc " + disc.group(2) + ")";
        name = DISC.matcher(name).replaceAll(" ");
        name = TAGS.matcher(name).replaceAll(" ");
        name = name.replaceAll("\\s+", " ").trim();
        name = name.replaceAll("[\\-\\s]+$", "").trim();
        if (name.isEmpty()) name = fileName;
        return name + discLabel;
    }

    private int discNumber(String fileName) {
        Matcher m = DISC.matcher(fileName);
        if (m.find()) {
            try { return Integer.parseInt(m.group(2)); } catch (Exception ignored) {}
        }
        return 1;
    }

    private String extOf(String fileName) {
        int dot = fileName.lastIndexOf('.');
        if (dot < 0 || dot == fileName.length() - 1) return "";
        return fileName.substring(dot + 1).toLowerCase(Locale.US);
    }

    /** Recursive SAF scan on a background thread. References only. */
    private void scanAll(boolean promptSurveyAfter) {
        if (scanning) { toast("Already scanning…"); return; }
        JSONArray roots = arr("roots");
        if (roots.length() == 0) {
            toast("Add a ROM folder first.");
            return;
        }
        scanning = true;
        TextView progressText = tv("Scanning…", 16, INK, false);
        progressText.setPadding(dp(24), dp(20), dp(24), dp(20));
        AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle("Scanning your library")
            .setView(progressText)
            .setCancelable(false)
            .create();
        dialog.show();

        new Thread(() -> {
            Map<String, JSONObject> byKey = new LinkedHashMap<>();
            Map<String, Integer> discOfKey = new HashMap<>();
            int[] scanned = {0};
            try {
                for (int r = 0; r < roots.length(); r++) {
                    JSONObject root = roots.optJSONObject(r);
                    if (root == null) continue;
                    Uri treeUri = Uri.parse(root.optString("uri"));
                    String rootDocId = DocumentsContract.getTreeDocumentId(treeUri);
                    walk(treeUri, rootDocId, root.optString("name"), null, 0,
                        byKey, discOfKey, scanned, progressText);
                }
            } catch (Exception e) {
                ui.post(() -> toast("Scan hit a problem: " + e.getMessage()));
            }
            List<JSONObject> games = new ArrayList<>(byKey.values());
            Collections.sort(games, (a, b) -> {
                int c = a.optString("console").compareTo(b.optString("console"));
                return c != 0 ? c
                    : a.optString("title").compareToIgnoreCase(b.optString("title"));
            });
            ui.post(() -> {
                scanning = false;
                try { dialog.dismiss(); } catch (Exception ignored) {}
                try {
                    JSONArray lib = new JSONArray();
                    for (JSONObject g : games) lib.put(g);
                    state.put("library", lib);
                    state.put("demoMode", false);
                    // Drop set entries that no longer exist.
                    Set<String> ids = new HashSet<>();
                    for (JSONObject g : games) ids.add(g.optString("id"));
                    JSONArray set = new JSONArray();
                    for (String id : currentSetIds()) {
                        if (ids.contains(id)) set.put(id);
                    }
                    state.put("currentSet", set);
                    // Default 3-console pick if none chosen yet.
                    if (pickedConsoles().isEmpty()) {
                        JSONArray picked = new JSONArray();
                        for (String c : consoleCounts().keySet()) {
                            if (picked.length() >= 3) break;
                            picked.put(c);
                        }
                        state.put("pickedConsoles", picked);
                    }
                } catch (Exception ignored) {}
                save();
                toast("Found " + games.size() + " games. " + libraryStats());
                screen = "home";
                render();
                if (promptSurveyAfter) maybeSurveyPrompt();
            });
        }).start();
    }

    private void walk(Uri treeUri, String docId, String path, String consoleHint,
                      int depth, Map<String, JSONObject> byKey,
                      Map<String, Integer> discOfKey, int[] scanned,
                      TextView progressText) {
        if (depth > 6 || scanned[0] > 30000) return;
        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId);
        String[] cols = {
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        };
        try (Cursor c = getContentResolver().query(childrenUri, cols, null, null, null)) {
            if (c == null) return;
            while (c.moveToNext()) {
                String childId = c.getString(0);
                String name = c.getString(1);
                String mime = c.getString(2);
                if (name == null) continue;
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                    String hint = Catalog.consoleFromFolder(name);
                    walk(treeUri, childId, path + "/" + name,
                        hint != null ? hint : consoleHint, depth + 1,
                        byKey, discOfKey, scanned, progressText);
                } else {
                    String lower = name.toLowerCase(Locale.US);
                    if (Catalog.isJunkName(lower)) continue;
                    String ext = extOf(name);
                    if (!Catalog.ROM_EXTS.contains(ext)) continue;
                    // .bin without .cue/.m3u nearby is usually a track, keep
                    // it only when nothing better exists — simplest: keep,
                    // dedupe by title will collapse most multi-track sets.
                    scanned[0]++;
                    if (scanned[0] % 250 == 0) {
                        int n = scanned[0];
                        ui.post(() -> progressText.setText(
                            "Scanning… " + n + " game files so far\n" + path));
                    }
                    String console = consoleHint;
                    if (console == null) console = Catalog.consoleFromExt(ext);
                    if (console == null) console = "Other";
                    String title = cleanTitle(name);
                    String baseTitle = DISC.matcher(title).replaceAll("")
                        .replaceAll("\\s+", " ").trim().toLowerCase(Locale.US);
                    String key = console + "|" + baseTitle;
                    int disc = discNumber(name);
                    Integer existingDisc = discOfKey.get(key);
                    if (existingDisc != null && existingDisc <= disc) continue;
                    try {
                        JSONObject g = new JSONObject();
                        Uri fileUri = DocumentsContract
                            .buildDocumentUriUsingTree(treeUri, childId);
                        g.put("id", fileUri.toString());
                        g.put("title", title);
                        g.put("console", console);
                        g.put("uri", fileUri.toString());
                        g.put("path", path + "/" + name);
                        g.put("demo", false);
                        byKey.put(key, g);
                        discOfKey.put(key, disc);
                    } catch (Exception ignored) {}
                }
            }
        } catch (Exception ignored) {
            // Unreadable folder (permission revoked etc.) — skip it.
        }
    }

    // ---------------- launching ----------------
    private boolean isInstalled(String pkg) {
        try {
            getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private String emulatorPackageFor(String console) {
        String choice = obj("emuChoice").optString(console, "auto");
        if (!"auto".equals(choice) && isInstalled(choice)) return choice;
        for (String candidate : Catalog.emulatorCandidates(console)) {
            if (isInstalled(candidate)) return candidate;
        }
        return null;
    }

    private String emulatorLabelFor(String console) {
        String pkg = emulatorPackageFor(console);
        return pkg == null ? "no emulator found yet" : Catalog.emulatorName(pkg);
    }

    private void launchGame(JSONObject game) {
        if (game.optBoolean("demo")) {
            new AlertDialog.Builder(this)
                .setTitle(game.optString("title"))
                .setMessage("This is a demo-shelf game — no real ROM behind it. "
                    + "Add your ROM folder in Setup and the same tap launches "
                    + "the real thing in " + emulatorLabelFor(game.optString("console")) + ".")
                .setPositiveButton("Simulate a 30-min session", (d, w) -> {
                    recordSession(game.optString("id"), 30);
                    save(); render();
                    toast("Simulated session logged for " + game.optString("title"));
                })
                .setNegativeButton("Close", null)
                .show();
            return;
        }
        String console = game.optString("console");
        String pkg = emulatorPackageFor(console);
        if (pkg == null) {
            launchFallback(game, "No known " + console + " emulator found installed.");
            return;
        }
        tryLaunch(game, pkg);
    }

    private void tryLaunch(JSONObject game, String pkg) {
        Uri uri = Uri.parse(game.optString("uri"));
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri, "*/*");
        intent.setPackage(pkg);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
            | Intent.FLAG_ACTIVITY_NEW_TASK);
        // Dolphin accepts a boot-file extra when it's a plain path.
        if ("org.dolphinemu.dolphinemu".equals(pkg) && "file".equals(uri.getScheme())) {
            intent.putExtra("AutoStartFile", uri.getPath());
        }
        try {
            JSONObject pending = new JSONObject();
            pending.put("id", game.optString("id"));
            pending.put("ts", System.currentTimeMillis());
            state.put("pending", pending);
            save();
            startActivity(intent);
        } catch (Exception e) {
            try { state.remove("pending"); } catch (Exception ignored) {}
            save();
            launchFallback(game, "Tried " + Catalog.emulatorName(pkg)
                + " (" + pkg + ") with:\n" + game.optString("path")
                + "\n\nIt didn't open (" + e.getClass().getSimpleName() + ").");
        }
    }

    private void launchFallback(JSONObject game, String explanation) {
        new AlertDialog.Builder(this)
            .setTitle("Couldn't launch " + game.optString("title"))
            .setMessage(explanation + "\n\nPick the app that should open "
                + game.optString("console") + " games and I'll remember it, "
                + "or hand it to Android's app chooser once.")
            .setPositiveButton("Pick app (remember)", (d, w) ->
                pickApp(app -> {
                    try {
                        obj("emuChoice").put(game.optString("console"), app.activityInfo.packageName);
                    } catch (Exception ignored) {}
                    save();
                    tryLaunch(game, app.activityInfo.packageName);
                }))
            .setNeutralButton("Android chooser", (d, w) -> {
                try {
                    JSONObject pending = new JSONObject();
                    pending.put("id", game.optString("id"));
                    pending.put("ts", System.currentTimeMillis());
                    state.put("pending", pending);
                    save();
                    Intent intent = new Intent(Intent.ACTION_VIEW);
                    intent.setDataAndType(Uri.parse(game.optString("uri")), "*/*");
                    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(Intent.createChooser(intent,
                        "Open with…"));
                } catch (Exception e) {
                    toast("No app on this device offered to open that file.");
                }
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private interface AppPickCallback { void onPick(ResolveInfo app); }

    private List<ResolveInfo> launcherApps() {
        Intent intent = new Intent(Intent.ACTION_MAIN);
        intent.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> apps = getPackageManager()
            .queryIntentActivities(intent, 0);
        apps.removeIf(a -> getPackageName().equals(a.activityInfo.packageName));
        Collections.sort(apps, (a, b) -> appLabel(a)
            .compareToIgnoreCase(appLabel(b)));
        return apps;
    }

    private String appLabel(ResolveInfo app) {
        CharSequence label = app.loadLabel(getPackageManager());
        return label == null ? app.activityInfo.packageName : label.toString();
    }

    private void pickApp(AppPickCallback callback) {
        List<ResolveInfo> apps = launcherApps();
        String[] names = new String[apps.size()];
        for (int i = 0; i < apps.size(); i++) names[i] = appLabel(apps.get(i));
        new AlertDialog.Builder(this)
            .setTitle("Pick an app")
            .setItems(names, (d, which) -> callback.onPick(apps.get(which)))
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void launchApp(ResolveInfo app) {
        try {
            Intent intent = new Intent(Intent.ACTION_MAIN);
            intent.addCategory(Intent.CATEGORY_LAUNCHER);
            intent.setComponent(new ComponentName(
                app.activityInfo.packageName, app.activityInfo.name));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Exception e) {
            toast("Couldn't open " + appLabel(app));
        }
    }

    // ---------------- escape hatch / drawer ----------------
    private void escapeHatch() {
        String pin = state.optString("pin", "");
        if (pin.isEmpty()) {
            screen = "drawer";
            render();
            return;
        }
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER
            | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint("PIN");
        new AlertDialog.Builder(this)
            .setTitle("Escape hatch")
            .setView(input)
            .setPositiveButton("Open", (d, w) -> {
                if (pin.equals(input.getText().toString())) {
                    screen = "drawer";
                    render();
                } else {
                    toast("Wrong PIN.");
                }
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void renderDrawer() {
        LinearLayout root = scaffold("All apps — the way out. Long-press the title on the shelf to get here.");
        LinearLayout top = row();
        top.addView(btn("⚙ Android Settings", v -> {
            try { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
            catch (Exception ignored) { toast("Settings unavailable."); }
        }));
        if (isInstalled("com.soracis.oxidecompanion")) {
            TextView gap = tv("  ", 14, DIM, false);
            top.addView(gap);
            top.addView(btn("🗺 Oxide Companion", v -> {
                Intent i = getPackageManager()
                    .getLaunchIntentForPackage("com.soracis.oxidecompanion");
                if (i != null) startActivity(i);
            }));
        }
        root.addView(top);

        EditText search = new EditText(this);
        search.setHint("Search apps…");
        search.setTextColor(INK);
        search.setHintTextColor(DIM);
        root.addView(search);

        ScrollView sv = new ScrollView(this);
        LinearLayout list = col();
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        List<ResolveInfo> apps = launcherApps();
        Runnable rebuild = () -> {
            list.removeAllViews();
            String q = search.getText().toString().toLowerCase(Locale.US);
            for (ResolveInfo app : apps) {
                String label = appLabel(app);
                if (!q.isEmpty() && !label.toLowerCase(Locale.US).contains(q)) continue;
                Button b = btn(label, v -> launchApp(app));
                b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.setMargins(0, dp(3), 0, dp(3));
                list.addView(b, lp);
            }
            if (list.getChildCount() == 0) {
                list.addView(tv("No apps match.", 15, DIM, false));
            }
        };
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) { rebuild.run(); }
            public void afterTextChanged(Editable s) {}
        });
        rebuild.run();
        setContentView(root);
    }

    // ---------------- setup ----------------
    private TextView sectionTitle(String text) {
        TextView t = tv(text, 19, GOLD, true);
        t.setPadding(0, dp(22), 0, dp(8));
        return t;
    }

    private void renderSetup() {
        LinearLayout root = scaffold("Setup — folders, draw mode, emulators, and the way home.");
        ScrollView sv = new ScrollView(this);
        LinearLayout body = col();
        body.setPadding(0, 0, 0, dp(40));
        sv.addView(body);
        root.addView(sv, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        // Library
        body.addView(sectionTitle("📚 Library"));
        body.addView(tv(library().isEmpty()
            ? "No games yet. Add a ROM folder, or load the demo shelf."
            : library().size() + " games"
                + (state.optBoolean("demoMode") ? " (demo shelf)" : "")
                + "\n" + libraryStats(), 15, INK, false));
        JSONArray roots = arr("roots");
        for (int i = 0; i < roots.length(); i++) {
            JSONObject r = roots.optJSONObject(i);
            if (r == null) continue;
            final int idx = i;
            LinearLayout line = row();
            line.addView(tv("📁 " + r.optString("name"), 15, DIM, false));
            TextView gap = tv("  ", 14, DIM, false);
            line.addView(gap);
            line.addView(btn("Remove", v -> {
                JSONArray kept = new JSONArray();
                for (int j = 0; j < roots.length(); j++) {
                    if (j != idx) kept.put(roots.optJSONObject(j));
                }
                try { state.put("roots", kept); } catch (Exception ignored) {}
                save();
                toast("Folder removed. Rescan to drop its games from the shelf.");
                render();
            }));
            body.addView(line);
        }
        LinearLayout libButtons = row();
        libButtons.addView(btn("📁 Add ROM folder", v -> pickFolder()));
        libButtons.addView(tv("  ", 14, DIM, false));
        libButtons.addView(btn("↻ Rescan folders", v -> scanAll(false)));
        libButtons.addView(tv("  ", 14, DIM, false));
        libButtons.addView(btn("▶ Load demo shelf", v -> loadDemo()));
        body.addView(libButtons);
        body.addView(tv("Files are only referenced — never moved, renamed, or deleted. "
            + "Console is guessed from subfolder names (ps2, gamecube, snes…) "
            + "and file extensions.", 13, DIM, false));

        // Draw mode
        body.addView(sectionTitle("🎲 Draw mode"));
        String mode = state.optString("mode", "three");
        LinearLayout modes = row();
        modes.addView(modeButton("3 consoles → 5 games", "three", mode));
        modes.addView(tv("  ", 14, DIM, false));
        modes.addView(modeButton("5 across everything", "all", mode));
        modes.addView(tv("  ", 14, DIM, false));
        modes.addView(modeButton("1 per console ×5", "perconsole", mode));
        body.addView(modes);

        body.addView(tv("For 3-console mode, pick up to 3 consoles "
            + "(each is guaranteed a slot in the five):", 14, DIM, false));
        List<String> picked = pickedConsoles();
        for (Map.Entry<String, Integer> e : consoleCounts().entrySet()) {
            CheckBox cb = new CheckBox(this);
            cb.setText(e.getKey() + "  (" + e.getValue() + " games)");
            cb.setTextColor(INK);
            cb.setTextSize(16);
            cb.setChecked(picked.contains(e.getKey()));
            cb.setOnCheckedChangeListener((button, checked) -> {
                List<String> now = pickedConsoles();
                if (checked) {
                    if (now.size() >= 3) {
                        button.setChecked(false);
                        toast("Three consoles max — uncheck one first.");
                        return;
                    }
                    now.add(e.getKey());
                } else {
                    now.remove(e.getKey());
                }
                try {
                    JSONArray a = new JSONArray();
                    for (String c : now) a.put(c);
                    state.put("pickedConsoles", a);
                } catch (Exception ignored) {}
                save();
            });
            body.addView(cb);
        }
        if (consoleCounts().isEmpty()) {
            body.addView(tv("(Consoles appear here after a scan or the demo shelf.)",
                14, DIM, false));
        }

        // Taste
        body.addView(sectionTitle("❤ Taste survey"));
        body.addView(tv("Weights the draw toward genres you love, away from "
            + "ones you can't stand. Title-keyword guessing, nothing leaves the device.",
            14, DIM, false));
        body.addView(btn("Redo taste survey", v -> { screen = "survey"; render(); }));

        // Emulators
        body.addView(sectionTitle("🕹 Emulators"));
        body.addView(tv("Auto = first known emulator found installed. Tap a console "
            + "to pin a specific app instead.", 14, DIM, false));
        for (String console : consoleCounts().keySet()) {
            LinearLayout line = row();
            TextView label = tv(console + "  →  " + emulatorLabelFor(console), 15, INK, false);
            line.addView(label, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            line.addView(btn("Change", v -> pickApp(app -> {
                try { obj("emuChoice").put(console, app.activityInfo.packageName); }
                catch (Exception ignored) {}
                save(); render();
            })));
            line.addView(tv(" ", 14, DIM, false));
            line.addView(btn("Auto", v -> {
                try { obj("emuChoice").put(console, "auto"); }
                catch (Exception ignored) {}
                save(); render();
            }));
            body.addView(line);
        }
        if (consoleCounts().isEmpty()) {
            body.addView(tv("(Emulator mapping appears after a scan.)", 14, DIM, false));
        }

        // Current set
        body.addView(sectionTitle("🃏 Current set"));
        body.addView(btn("Reset current five (draw fresh)", v ->
            new AlertDialog.Builder(this)
                .setTitle("Reset the current five?")
                .setMessage("Guideline, not a jail — but the whole point is "
                    + "finishing a set. Progress on these games is kept.")
                .setPositiveButton("Reset", (d, w) -> {
                    try {
                        state.put("currentSet", new JSONArray());
                        state.put("vetoUsed", false);
                        state.put("setCounted", false);
                    } catch (Exception ignored) {}
                    save();
                    screen = "home";
                    render();
                })
                .setNegativeButton("Keep playing", null)
                .show()));

        // Escape PIN
        body.addView(sectionTitle("🔓 Escape hatch"));
        body.addView(tv("Long-press the FIVE AT A TIME title on the shelf to reach "
            + "all apps + Settings. Optional PIN, off by default.", 14, DIM, false));
        LinearLayout pinRow = row();
        pinRow.addView(btn(state.optString("pin", "").isEmpty()
            ? "Set escape PIN" : "Change / clear escape PIN", v -> {
            EditText input = new EditText(this);
            input.setInputType(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
            input.setHint("New PIN (blank = no PIN)");
            new AlertDialog.Builder(this)
                .setTitle("Escape PIN")
                .setView(input)
                .setPositiveButton("Save", (d, w) -> {
                    try { state.put("pin", input.getText().toString().trim()); }
                    catch (Exception ignored) {}
                    save(); render();
                    toast(state.optString("pin", "").isEmpty()
                        ? "PIN cleared." : "PIN set. Don't forget it!");
                })
                .setNegativeButton("Cancel", null)
                .show();
        }));
        body.addView(pinRow);

        // Home launcher help
        body.addView(sectionTitle("⌂ Make this your home screen"));
        body.addView(tv("1. Open Android Settings → Apps → Default apps → Home app.\n"
            + "2. Choose \"Five at a Time\".\n"
            + "3. Press Home — you should land on your five games.\n\n"
            + "To revert: same Settings path, choose your stock launcher "
            + "(AYN/Odin launcher or similar). Nothing is locked: the escape "
            + "hatch (long-press the title) always reaches every app.", 15, INK, false));
        body.addView(btn("Open Default apps settings", v -> {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));
            } catch (Exception e) {
                try { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
                catch (Exception ignored) { toast("Settings unavailable."); }
            }
        }));

        body.addView(sectionTitle("ℹ About"));
        body.addView(tv("Five at a Time v1.0 · com.soracis.fiveatatime\n"
            + "Offline, no accounts, no internet permission. Session time is "
            + "approximate (launch → return to shelf). Done = beaten, ~5 hours, "
            + "or bounced 3 separate nights.", 14, DIM, false));

        setContentView(root);
    }

    private Button modeButton(String label, String value, String current) {
        Button b = btn((value.equals(current) ? "● " : "○ ") + label, v -> {
            try { state.put("mode", value); } catch (Exception ignored) {}
            save(); render();
        });
        if (value.equals(current)) b.setTextColor(GOLD);
        return b;
    }

    // ---------------- survey ----------------
    private void renderSurvey() {
        LinearLayout root = scaffold("Taste check — Love it, it's OK, or No thanks. "
            + "This weights every draw.");
        ScrollView sv = new ScrollView(this);
        LinearLayout body = col();
        body.setPadding(0, 0, 0, dp(30));
        sv.addView(body);
        root.addView(sv, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        JSONObject survey = obj("survey");
        for (String genre : Catalog.GENRES) {
            LinearLayout line = row();
            line.setPadding(0, dp(6), 0, dp(6));
            TextView label = tv(genre, 18, INK, true);
            line.addView(label, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            int pref = survey.optInt(genre, 1);
            line.addView(surveyButton("❤ Love", genre, 2, pref));
            line.addView(tv(" ", 14, DIM, false));
            line.addView(surveyButton("OK", genre, 1, pref));
            line.addView(tv(" ", 14, DIM, false));
            line.addView(surveyButton("✕ No", genre, 0, pref));
            body.addView(line);
        }

        Button done = btn("✓ Done — back to the shelf", v -> {
            try { state.put("surveyDone", true); } catch (Exception ignored) {}
            save();
            screen = "home";
            render();
        });
        done.setTextSize(18);
        body.addView(done);
        setContentView(root);
    }

    private Button surveyButton(String label, String genre, int value, int current) {
        Button b = btn((value == current ? "● " : "○ ") + label, v -> {
            try { obj("survey").put(genre, value); } catch (Exception ignored) {}
            save(); render();
        });
        if (value == current) {
            b.setTextColor(value == 2 ? Color.rgb(255, 110, 150)
                : value == 0 ? Color.rgb(255, 120, 110) : GOLD);
        }
        return b;
    }

    // ---------------- bottom-screen stats ----------------
    private void showPresentation() {
        try {
            DisplayManager dm = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
            if (dm == null) return;
            Display[] displays = dm.getDisplays(
                DisplayManager.DISPLAY_CATEGORY_PRESENTATION);
            Display target = null;
            int defaultId = getWindowManager().getDefaultDisplay().getDisplayId();
            for (Display d : displays) {
                if (d.getDisplayId() != defaultId) { target = d; break; }
            }
            if (target == null) {
                for (Display d : dm.getDisplays()) {
                    if (d.getDisplayId() != defaultId) { target = d; break; }
                }
            }
            if (target == null) return;
            if (presentation == null) {
                presentation = new StatsPresentation(this, target);
                presentation.show();
            }
        } catch (Exception ignored) {
            // Bottom screen is a bonus; never let it break the shelf.
            presentation = null;
        }
    }

    private void updatePresentation() {
        if (presentation == null) return;
        try {
            List<String> ids = currentSetIds();
            StringBuilder sb = new StringBuilder();
            if (ids.isEmpty()) {
                sb.append(library().isEmpty()
                    ? "Add a ROM folder to draw your first five."
                    : library().size() + " games ready.\nDraw your five up top.");
            } else {
                int done = 0;
                for (String id : ids) if (isDone(id)) done++;
                sb.append(done).append(" of ").append(ids.size()).append(" done\n\n");
                for (String id : ids) {
                    JSONObject g = gameById(id);
                    if (g == null) continue;
                    sb.append(isDone(id) ? "✓ " : "• ")
                        .append(g.optString("title"))
                        .append("  (").append(g.optString("console")).append(")\n");
                }
            }
            if (state.optInt("setsCompleted") > 0) {
                sb.append("\nSets completed: ").append(state.optInt("setsCompleted"));
            }
            presentation.update(sb.toString());
        } catch (Exception ignored) {}
    }

    // D-pad / controller: A button activates the focused card or button.
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN
                && (event.getKeyCode() == KeyEvent.KEYCODE_BUTTON_A
                    || event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    || event.getKeyCode() == KeyEvent.KEYCODE_DPAD_CENTER)) {
            View focused = getCurrentFocus();
            if (focused != null && focused.isClickable()) {
                focused.performClick();
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }
}
