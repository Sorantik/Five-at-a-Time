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
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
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
import android.view.animation.DecelerateInterpolator;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.URLEncoder;
import java.security.MessageDigest;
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
 * renamed, or deleted. Bookshelf design: the five stand as game-box
 * spines on a wooden shelf; the focused box pulls out and turns to show
 * its cover. Online features (RetroAchievements, Guide, libretro
 * cover art) are behind an
 * in-app toggle, OFF by default — offline, the app makes zero network
 * calls. All state on-device.
 */
public class MainActivity extends Activity {
    private static final int REQ_TREE = 42;
    private static final int REQ_PICK = 43;
    // Theme-driven colors (bookshelf themes recolor the room; the shelf
    // interaction is constant). GOLD = theme accent / focus glow.
    private Theme theme = Theme.ALL[0];
    private int BG = theme.bg;
    private int PANEL = theme.panel;
    private int INK = theme.ink;
    private int DIM = theme.dim;
    private int GOLD = theme.accent;
    private static final int GREEN = Color.rgb(110, 230, 130);

    private SharedPreferences prefs;
    private JSONObject state;
    private String screen = "home"; // home | setup | survey | drawer | hits | guide
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Random rng = new Random();
    private StatsPresentation presentation;
    private boolean scanning = false;
    private String focusedGameId = null;
    private View focusedCardView = null;
    private String guideGameId = null;
    private String guideSource = "gamefaqs";
    private WebView guideWeb;
    private String guideMirrorUrl = "";
    private final Map<String, Bitmap> artCache = new HashMap<>();
    private boolean fetchingCovers = false;
    private final Set<String> coverAttempted = new HashSet<>();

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
            s.put("emuStrategy", new JSONObject());
            s.put("lastLaunch", "");
            s.put("currentSet", new JSONArray());
            s.put("vetoUsed", false);
            s.put("setCounted", false);
            s.put("progress", new JSONObject());
            s.put("finished", new JSONObject());
            s.put("pin", "");
            s.put("setsCompleted", 0);
            // v1.2 consolidated batch (migration: loadState fills missing
            // keys from freshState, so v1.0/v1.1 state loads untouched).
            s.put("theme", "midnight");
            s.put("accentOverride", 0);
            s.put("bgOverride", 0);
            s.put("online", false);
            s.put("raUser", "");
            s.put("raKey", "");
            s.put("raWeight", false);
            s.put("raCache", new JSONObject());
            s.put("greatestHits", new JSONArray());
            s.put("ghSlotsMode", "earn"); // earn | fixed3 | fixed5
            s.put("lastPlayedId", "");
            s.put("tonightPickId", "");
            s.put("notes", new JSONObject());
            s.put("shortSession", false);
            s.put("vetoBank", 0);
            // v1.4 libretro covers (migration fills these in).
            s.put("coverMiss", new JSONObject());
            s.put("coverListingTs", new JSONObject());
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

    private boolean lastSystemNight = true;

    @Override
    public void onConfigurationChanged(
            android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // Follow System theme reacts live to dark/light flips.
        render();
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean night = Theme.isSystemNight(this);
        if (night != lastSystemNight
                && "system".equals(state.optString("theme", "midnight"))) {
            lastSystemNight = night;
            render();
        } else {
            lastSystemNight = night;
        }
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
        if ("guide".equals(screen) && guideWeb != null && guideWeb.canGoBack()) {
            guideWeb.goBack();
            return;
        }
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
            String playDay = new SimpleDateFormat("yyyy-MM-dd", Locale.US)
                .format(new Date());
            JSONArray playDates = p.optJSONArray("playDates");
            if (playDates == null) { playDates = new JSONArray(); p.put("playDates", playDates); }
            boolean daySeen = false;
            for (int i = 0; i < playDates.length(); i++) {
                if (playDay.equals(playDates.optString(i))) daySeen = true;
            }
            if (!daySeen) playDates.put(playDay);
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
                // Veto bank: finishing a set banks an extra veto.
                state.put("vetoBank", Math.min(3, state.optInt("vetoBank") + 1));
            } catch (Exception ignored) {}
        }
    }

    // ---------------- small UI helpers ----------------
    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    // Responsive sizing (v1.3): Thor landscape is primary (~960dp+ wide),
    // phone portrait is ~360-430dp. Layouts branch on these instead of
    // assuming landscape and crushing portrait into columns.
    private int widthDp() {
        android.util.DisplayMetrics m = getResources().getDisplayMetrics();
        return (int) (m.widthPixels / m.density);
    }
    private int heightDp() {
        android.util.DisplayMetrics m = getResources().getDisplayMetrics();
        return (int) (m.heightPixels / m.density);
    }
    private boolean narrow() { return widthDp() < 600; }
    private boolean portrait() { return heightDp() > widthDp(); }
    private boolean shortScreen() { return heightDp() < 520; }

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
        b.setTextSize(narrow() ? 13 : 14);
        b.setSingleLine(true);
        b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(dp(42));
        b.setMinimumHeight(dp(42));
        b.setTextColor(INK);
        b.setAllCaps(false);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(PANEL);
        bg.setCornerRadius(dp(10));
        bg.setStroke(dp(1), theme.cardTrim);
        b.setBackground(bg);
        b.setPadding(dp(10), dp(6), dp(10), dp(6));
        b.setFocusable(true);
        if (click != null) b.setOnClickListener(click);
        b.setOnFocusChangeListener((v, focused) -> {
            GradientDrawable g = new GradientDrawable();
            g.setColor(focused ? Theme.lighten(PANEL, 0.18f) : PANEL);
            g.setCornerRadius(dp(10));
            g.setStroke(dp(focused ? 3 : 1), focused ? GOLD : theme.cardTrim);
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

    private void applyTheme() {
        theme = Theme.from(state.optString("theme", "midnight"),
            state.optInt("accentOverride", 0), state.optInt("bgOverride", 0),
            Theme.isSystemNight(this));
        BG = theme.bg; PANEL = theme.panel; INK = theme.ink;
        DIM = theme.dim; GOLD = theme.accent;
    }

    private void render() {
        applyTheme();
        switch (screen) {
            case "setup": renderSetup(); break;
            case "survey": renderSurvey(); break;
            case "drawer": renderDrawer(); break;
            case "hits": renderHits(); break;
            case "guide": renderGuide(); break;
            default: renderHome(); break;
        }
        updatePresentation();
        maybeFetchCovers(false, false);
    }

    private LinearLayout scaffold(String subtitle) {
        LinearLayout root = col();
        GradientDrawable bg = new GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{Theme.lighten(BG, 0.12f), BG});
        root.setBackground(bg);
        int pad = narrow() ? 12 : 16;
        root.setPadding(dp(pad), dp(10), dp(pad), dp(10));

        LinearLayout titleRow = row();
        TextView title = tv("FIVE AT A TIME", narrow() ? 19 : 23, GOLD, true);
        title.setLetterSpacing(0.08f);
        title.setSingleLine(true);
        // Hidden escape hatch: long-press the title.
        title.setOnLongClickListener(v -> { escapeHatch(); return true; });
        titleRow.addView(title);
        titleRow.addView(tv("  v1.4", 12, DIM, false));
        View spacer = new View(this);
        titleRow.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1));
        JSONObject raCache = obj("raCache");
        if (raCache.optInt("points", -1) >= 0) {
            titleRow.addView(btn("\uD83C\uDFC6 " + raCache.optInt("points") + " pts",
                v -> { screen = "setup"; render(); }));
        }
        root.addView(titleRow);

        LinearLayout nav = row();
        if (!"home".equals(screen)) {
            nav.addView(btn("\u2302 Shelf", v -> { screen = "home"; render(); }));
            nav.addView(tv(" ", 12, DIM, false));
        }
        nav.addView(btn("\u2605 Hits", v -> { screen = "hits"; render(); }));
        nav.addView(tv(" ", 12, DIM, false));
        nav.addView(btn("\uD83D\uDCD6 Guide", v -> { screen = "guide"; render(); }));
        nav.addView(tv(" ", 12, DIM, false));
        nav.addView(btn("\uD83C\uDFA8 Theme", v -> { screen = "setup"; render(); }));
        nav.addView(tv(" ", 12, DIM, false));
        nav.addView(btn("\u2699 Setup", v -> { screen = "setup"; render(); }));
        if (narrow()) {
            // Nav gets its own full-width row under the title; buttons
            // share the width instead of squeezing the title row.
            for (int i = 0; i < nav.getChildCount(); i++) {
                View c = nav.getChildAt(i);
                if (c instanceof Button) {
                    c.setLayoutParams(new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                }
            }
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
            nlp.setMargins(0, dp(6), 0, 0);
            root.addView(nav, nlp);
        } else {
            // Landscape: nav rides on the title row.
            root.removeView(titleRow);
            LinearLayout header = row();
            header.addView(titleRow, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            header.addView(nav);
            root.addView(header);
        }

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView sub = tv(subtitle, narrow() ? 13 : 14, DIM, false);
            sub.setPadding(0, dp(4), 0, dp(6));
            if (shortScreen()) {
                // Landscape phone: subtitle costs shelf height the cover
                // needs. Hide it; the shelf speaks for itself.
                sub.setVisibility(View.GONE);
            }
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
            mid.setPadding(dp(16), dp(16), dp(16), dp(16));
            TextView big = tv("No current five.", narrow() ? 24 : 28, INK, true);
            big.setGravity(Gravity.CENTER);
            mid.addView(big);
            TextView hint = tv(modeSummary(), 16, DIM, false);
            hint.setGravity(Gravity.CENTER);
            hint.setPadding(0, dp(8), 0, dp(20));
            mid.addView(hint);
            Button draw = btn("🎲  Draw my five", v -> drawSet());
            draw.setTextSize(narrow() ? 17 : 19);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.gravity = Gravity.CENTER_HORIZONTAL;
            mid.addView(draw, lp);
            JSONObject lastPlayed = gameById(state.optString("lastPlayedId", ""));
            if (lastPlayed != null) {
                Button cont = btn("▶ Continue: " + lastPlayed.optString("title"),
                    v -> launchGame(lastPlayed));
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
                clp.gravity = Gravity.CENTER_HORIZONTAL;
                clp.setMargins(0, dp(14), 0, 0);
                mid.addView(cont, clp);
            }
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

        if (focusedGameId == null || !ids.contains(focusedGameId)) {
            focusedGameId = ids.get(0);
            for (String id : ids) {
                if (!isDone(id)) { focusedGameId = id; break; }
            }
        }
        // The bookshelf: five game-box spines; focused box pulls out.
        if (portrait()) {
            // Portrait: five spines in a row scaled to width on the
            // plank, pulled-out cover below at a sensible size.
            android.widget.FrameLayout coverSlot =
                new android.widget.FrameLayout(this);
            Runnable[] showCover = new Runnable[1];
            LinearLayout spineRow = row();
            spineRow.setGravity(Gravity.CENTER);
            for (String id : ids) {
                JSONObject game = gameById(id);
                if (game == null) continue;
                View spine = spineView(game, () -> {
                    focusedGameId = id;
                    showCover[0].run();
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, dp(150), 1);
                lp.setMargins(dp(3), dp(3), dp(3), dp(3));
                spineRow.addView(spine, lp);
                if (id.equals(focusedGameId)) focusedCardView = spine;
            }
            root.addView(spineRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
            root.addView(plankView());
            showCover[0] = () -> {
                JSONObject fg = gameById(focusedGameId);
                coverSlot.removeAllViews();
                if (fg == null) return;
                View cover = gameCard(fg, true);
                cover.setFocusable(false);
                cover.setCameraDistance(dp(1400));
                coverSlot.addView(cover, new android.widget.FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
                cover.setRotationY(-70f);
                cover.setScaleX(0.92f); cover.setScaleY(0.92f);
                cover.animate().rotationY(0f).scaleX(1f).scaleY(1f)
                    .setDuration(240)
                    .setInterpolator(new DecelerateInterpolator()).start();
            };
            showCover[0].run();
            // NOTE: width must go through dp() — v1.3 passed a dp number
            // as raw pixels, making the portrait cover a skinny tower.
            LinearLayout.LayoutParams coverLp = new LinearLayout.LayoutParams(
                dp(Math.min(widthDp() - 24, 360)),
                ViewGroup.LayoutParams.MATCH_PARENT);
            coverLp.gravity = Gravity.CENTER_HORIZONTAL;
            coverLp.setMargins(0, dp(4), 0, dp(6));
            // Wrap so the cover keeps a sane width but fills height.
            LinearLayout coverWrap = col();
            coverWrap.setGravity(Gravity.CENTER_HORIZONTAL);
            coverWrap.addView(coverSlot, coverLp);
            root.addView(coverWrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        } else {
            LinearLayout shelf = new LinearLayout(this);
            shelf.setOrientation(LinearLayout.HORIZONTAL);
            shelf.setGravity(Gravity.CENTER);
            for (String id : ids) {
                JSONObject game = gameById(id);
                if (game == null) continue;
                View card = gameCard(game);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
                lp.setMargins(dp(5), dp(4), dp(5), dp(4));
                shelf.addView(card, lp);
            }
            root.addView(shelf, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
            root.addView(plankView());
        }

        // Greatest Hits row beneath the shelf (wide cover cards).
        List<String> hitIds = greatestHitIds();
        // Home GH row only when there's real vertical room (tall
        // screens); on Thor 540dp / portrait phones it would steal
        // shelf height and re-clip the pulled-out cover. Hits are
        // always one tap away via the ★ Hits button.
        if (!hitIds.isEmpty()
                && heightDp() >= (portrait() ? 980 : 700)) {
            LinearLayout ghHead = row();
            ghHead.addView(tv("★ Greatest Hits", 17, INK, true));
            View ghSpacer = new View(this);
            ghHead.addView(ghSpacer, new LinearLayout.LayoutParams(0, 1, 1));
            ghHead.addView(btn("View all ›",
                v -> { screen = "hits"; render(); }));
            root.addView(ghHead);
            android.widget.HorizontalScrollView hsv =
                new android.widget.HorizontalScrollView(this);
            LinearLayout ghRow = row();
            for (String hid : hitIds) {
                JSONObject hg = gameById(hid);
                if (hg == null) continue;
                View mini = greatestHitCard(hg);
                LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                    dp(narrow() ? 250 : 280), ViewGroup.LayoutParams.WRAP_CONTENT);
                mlp.setMargins(dp(4), dp(4), dp(4), dp(4));
                ghRow.addView(mini, mlp);
            }
            hsv.addView(ghRow);
            root.addView(hsv);
        }

        LinearLayout footer = narrow() ? col() : row();
        footer.setGravity(Gravity.CENTER);
        JSONObject lastPlayed = gameById(state.optString("lastPlayedId", ""));
        if (lastPlayed != null) {
            Button cont = btn("▶ Continue: " + lastPlayed.optString("title"),
                v -> launchGame(lastPlayed));
            footer.addView(cont);
            footer.addView(tv("  ", 14, DIM, false));
        }
        Button tonightBtn = btn("🎲 Tonight's Pick", v -> tonightsPick());
        footer.addView(tonightBtn);
        footer.addView(tv("  ", 14, DIM, false));
        if (allDone()) {
            Button more = btn("🎲  Draw five more", v -> drawSet());
            more.setTextSize(16);
            footer.addView(more);
        } else if (ids.size() < 5) {
            Button topUp = btn("🎲  Top up to five", v -> topUpSet());
            topUp.setTextSize(15);
            footer.addView(topUp);
        } else {
            int bank = state.optInt("vetoBank");
            String veto = !state.optBoolean("vetoUsed")
                ? "One veto left — long-press a box to swap it"
                : bank > 0 ? "Veto bank: " + bank + " extra swap(s) — long-press a box"
                : "Veto used for this set";
            footer.addView(tv(veto + "   ·   Long-press a card: beaten / dropped / done",
                12, DIM, false));
        }
        root.addView(footer);
        setContentView(root);
        if (focusedCardView != null) focusedCardView.requestFocus();
    }

    private View plankView() {
        View plank = new View(this);
        GradientDrawable wood = new GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{theme.shelf, theme.shelfDark});
        wood.setCornerRadius(dp(5));
        plank.setBackground(wood);
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(12));
        pp.setMargins(dp(2), dp(1), dp(2), dp(8));
        plank.setLayoutParams(pp);
        return plank;
    }

    /** Portrait spine: tap/focus pulls the cover out below the shelf. */
    private View spineView(JSONObject game, Runnable onPick) {
        String id = game.optString("id");
        String title = game.optString("title", "Unknown");
        String console = game.optString("console", "Other");
        int accent = Catalog.consoleColor(console);
        boolean tonight = id.equals(state.optString("tonightPickId", ""));
        boolean starred = greatestHitIds().contains(id);
        LinearLayout spine = col();
        spine.setGravity(Gravity.CENTER_HORIZONTAL);
        spine.setFocusable(true);
        spine.setClickable(true);
        GradientDrawable bgd = new GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            new int[]{darken(accent), accent, darken(accent)});
        bgd.setCornerRadius(dp(7));
        bgd.setStroke(dp(1), theme.cardTrim);
        spine.setBackground(bgd);
        spine.setPadding(dp(3), dp(7), dp(3), dp(7));
        TextView cons = tv(console.toUpperCase(Locale.US), 9,
            Color.rgb(255, 255, 255), true);
        cons.setGravity(Gravity.CENTER);
        cons.setSingleLine(true);
        cons.setEllipsize(android.text.TextUtils.TruncateAt.END);
        spine.addView(cons, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT));
        SpineTitleView t = new SpineTitleView(this, title,
            Color.rgb(255, 255, 255), dp(14));
        android.widget.FrameLayout wrap = new android.widget.FrameLayout(this);
        wrap.addView(t, new android.widget.FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT));
        spine.addView(wrap, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        String marks = (starred ? "\u2605" : "") + (isDone(id) ? "\u2713" : "")
            + (tonight ? "\uD83C\uDF19" : "");
        if (!marks.isEmpty()) spine.addView(tv(marks, 12, GOLD, true));
        spine.setOnClickListener(v -> {
            if (id.equals(focusedGameId)) launchGame(game);
            else { v.requestFocus(); onPick.run(); }
        });
        spine.setOnLongClickListener(v -> { cardMenu(game); return true; });
        spine.setOnFocusChangeListener((v, focused) -> {
            GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{darken(accent), accent, darken(accent)});
            g.setCornerRadius(dp(7));
            g.setStroke(dp(focused ? 3 : 1), focused ? GOLD : theme.cardTrim);
            v.setBackground(g);
            v.animate().translationY(focused ? -dp(8) : 0)
                .setDuration(160).start();
            if (focused && !id.equals(focusedGameId)) onPick.run();
        });
        return spine;
    }

    private View welcomeView() {
        ScrollView sv = new ScrollView(this);
        LinearLayout mid = col();
        mid.setGravity(Gravity.CENTER);
        int pad = narrow() ? 14 : 30;
        mid.setPadding(dp(pad), dp(14), dp(pad), dp(14));
        TextView big = tv("Wake up. See five games.\nPlay one.",
            narrow() ? 25 : 30, INK, true);
        big.setGravity(Gravity.CENTER);
        mid.addView(big);
        TextView hint = tv("Point me at your ROM folder(s). I only reference the files \u2014 "
            + "never move, rename, or delete anything. Then I draw five games, "
            + "weighted toward stuff you'll actually like, and that's your shelf "
            + "until they're done.", narrow() ? 14 : 15, DIM, false);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(dp(6), dp(10), dp(6), dp(16));
        mid.addView(hint);

        Button add = btn("\uD83D\uDCC1  Add ROM folder", v -> pickFolder());
        add.setTextSize(16);
        Button demo = btn("\u25B6  Try the demo shelf", v -> loadDemo());
        demo.setTextSize(16);
        if (portrait()) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(50));
            lp.setMargins(0, dp(4), 0, dp(4));
            mid.addView(add, lp);
            LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(50));
            lp2.setMargins(0, dp(4), 0, dp(4));
            mid.addView(demo, lp2);
        } else {
            LinearLayout buttons = row();
            buttons.setGravity(Gravity.CENTER);
            buttons.addView(add, new LinearLayout.LayoutParams(0,
                dp(50), 1));
            buttons.addView(tv("   ", 14, DIM, false));
            buttons.addView(demo, new LinearLayout.LayoutParams(0,
                dp(50), 1));
            mid.addView(buttons);
        }

        TextView note = tv("Demo shelf = fake sample games so you can poke the UI "
            + "before granting folder access.", 12, DIM, false);
        note.setGravity(Gravity.CENTER);
        note.setPadding(0, dp(10), 0, 0);
        mid.addView(note);
        sv.addView(mid);
        return sv;
    }

    private View gameCard(JSONObject game) {
        return gameCard(game, false);
    }

    /**
     * Bookshelf box: unfocused = spine standing on the shelf (vertical
     * title, console banner/color); focused = pulls out and turns to
     * face you with the full cover. Flip is rotationY with camera
     * distance (~280ms total), cancelled cleanly on rapid D-pad moves.
     * coverOnly (Greatest Hits) always shows the cover.
     */
    private View gameCard(JSONObject game, boolean coverOnly) {
        String id = game.optString("id");
        String title = game.optString("title", "Unknown");
        String console = game.optString("console", "Other");
        int accent = Catalog.consoleColor(console);
        JSONObject p = progressFor(id);
        String status = p.optString("status", "active");
        boolean done = !"active".equals(status);
        boolean tonight = id.equals(state.optString("tonightPickId", ""));
        boolean starred = greatestHitIds().contains(id);

        android.widget.FrameLayout card = new android.widget.FrameLayout(this);
        card.setFocusable(true);
        card.setClickable(true);
        card.setCameraDistance(dp(1400));
        card.setOnClickListener(v -> {
            if (!coverOnly && !v.isFocused()) {
                v.requestFocus(); // tap spine = pull it out
            } else {
                launchGame(game); // tap cover / A = play
            }
        });
        card.setOnLongClickListener(v -> { cardMenu(game); return true; });

        // ---- spine ----
        LinearLayout spine = col();
        spine.setGravity(Gravity.CENTER_HORIZONTAL);
        GradientDrawable spineBg = new GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            new int[]{darken(accent), accent, darken(accent)});
        spineBg.setCornerRadius(dp(8));
        spineBg.setStroke(dp(1), theme.cardTrim);
        spine.setBackground(spineBg);
        spine.setPadding(dp(3), dp(7), dp(3), dp(7));
        TextView spineConsole = tv(console.toUpperCase(Locale.US), 10,
            Color.rgb(255, 255, 255), true);
        spineConsole.setGravity(Gravity.CENTER);
        spineConsole.setSingleLine(true);
        spineConsole.setEllipsize(android.text.TextUtils.TruncateAt.END);
        spine.addView(spineConsole);
        // Canvas-drawn spine title: a rotated TextView wider than its
        // parent gets clipped at the START by the parent (v1.3 bug:
        // "…liens Versus Preda."). SpineTitleView ellipsizes to the
        // spine height with the beginning always visible.
        android.widget.FrameLayout spineTitleWrap =
            new android.widget.FrameLayout(this);
        SpineTitleView spineTitle = new SpineTitleView(this, title,
            Color.rgb(255, 255, 255), dp(15));
        spineTitleWrap.addView(spineTitle,
            new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        spine.addView(spineTitleWrap, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        if (starred) spine.addView(tv("★", 16, GOLD, true));
        if (done) spine.addView(tv("✓", 16, GREEN, true));
        if (tonight) spine.addView(tv("🌙", 15, GOLD, true));
        android.widget.FrameLayout.LayoutParams spineLp =
            new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER_HORIZONTAL);
        spineLp.setMargins(dp(10), 0, dp(10), 0);
        card.addView(spine, spineLp);

        // ---- cover ----
        LinearLayout cover = col();
        cover.setPadding(dp(9), dp(7), dp(9), dp(7));
        cover.setBackground(panelBg(PANEL, tonight ? GOLD : accent,
            tonight ? 3 : 2));
        TextView banner = tv(console.toUpperCase(Locale.US)
            + (game.optBoolean("demo") ? "  ·  DEMO" : "")
            + (starred ? "  ★" : "") + (tonight ? "  🌙 TONIGHT" : ""),
            12, Color.rgb(255, 255, 255), true);
        banner.setLetterSpacing(0.12f);
        banner.setGravity(Gravity.CENTER);
        GradientDrawable bannerBg = new GradientDrawable();
        bannerBg.setColor(accent);
        bannerBg.setCornerRadius(dp(6));
        banner.setBackground(bannerBg);
        banner.setPadding(dp(6), dp(4), dp(6), dp(4));
        cover.addView(banner);

        // Box art front: cached libretro cover, else local folder art,
        // else generated label art. Never blocks on network.
        android.widget.FrameLayout artWrap = new android.widget.FrameLayout(this);
        addArt(artWrap, game, done);
        // Art shrinks first; banner/title/meta/progress/Press-A always
        // fit. Budget (dp): landscape phone 800x360 -> header 42 +
        // plank 21 + footer 42 + root padding 20 = shelf ~235, card
        // ~227 after margins; fixed cover content ~120 (banner 24,
        // title 20, meta 15, progress 14, bar 6, Press-A 17, padding
        // and margins ~24), so art gets ~60 and everything fits with
        // room for the RA line. Thor 960x540 -> shelf ~390, art 110.
        // Portrait cover is ~340dp wide; art ~210 keeps a real-box
        // aspect instead of the v1.3 tall skinny tower.
        int artH;
        if (portrait()) {
            int coverW = Math.min(widthDp() - 24, 360);
            artH = Math.max(110, Math.min(200, (coverW - 18) * 58 / 100));
        } else if (shortScreen()) {
            artH = Math.max(36, Math.min(64, heightDp() - 300));
        } else {
            artH = Math.max(64, Math.min(110, heightDp() - 300));
        }
        LinearLayout.LayoutParams artLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(artH));
        artLp.setMargins(0, dp(5), 0, dp(5));
        cover.addView(artWrap, artLp);

        TextView titleTv = tv(title, shortScreen() ? 15 : narrow() ? 16 : 17, done ? DIM : INK, true);
        titleTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleTv.setMaxLines(shortScreen() ? 1 : 2);
        cover.addView(titleTv);
        String genre = Catalog.genreFor(title);
        String meta = (genre == null ? console : genre + " · " + console);
        String note = obj("notes").optString(id, "");
        if (!note.isEmpty()) meta += "  📝";
        TextView metaTv = tv(meta, 12, DIM, false);
        metaTv.setSingleLine(true);
        metaTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        cover.addView(metaTv);

        View spacer = new View(this);
        cover.addView(spacer, new LinearLayout.LayoutParams(1, 0, 1));

        if (done) {
            String stamp = "beaten".equals(status) ? "✓ BEATEN"
                : "dropped".equals(status) ? "✕ DROPPED" : "✓ DONE";
            cover.addView(tv(stamp, 15, GREEN, true));
        } else {
            int bounces = p.optJSONArray("bounces") == null
                ? 0 : p.optJSONArray("bounces").length();
            String prog = p.optInt("sessions") == 0
                ? "Not started yet"
                : p.optInt("sessions") + " session(s) · ~"
                    + fmtMinutes(p.optInt("minutes"))
                    + (bounces > 0 ? " · bounced " + bounces + "/3" : "");
            cover.addView(tv(prog, 11, DIM, false));
            ProgressBar bar = new ProgressBar(this, null,
                android.R.attr.progressBarStyleHorizontal);
            bar.setMax(100);
            bar.setProgress((int) Math.round(progress01(game) * 100));
            cover.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(6)));
            JSONObject raProg = raProgressFor(id);
            if (raProg != null && raProg.optInt("total") > 0) {
                cover.addView(tv("🏆 " + raProg.optInt("earned") + "/"
                    + raProg.optInt("total") + " achievements", 12, GOLD, true));
            }
            TextView pressA = tv("▶  Press A to play", 13, GOLD, true);
            pressA.setSingleLine(true);
            cover.addView(pressA);
        }
        card.addView(cover, new android.widget.FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT));

        boolean startCover = coverOnly || id.equals(focusedGameId);
        spine.setVisibility(startCover ? View.GONE : View.VISIBLE);
        cover.setVisibility(startCover ? View.VISIBLE : View.GONE);
        if (id.equals(focusedGameId) && !coverOnly) focusedCardView = card;

        card.setOnFocusChangeListener((v, focused) -> {
            if (coverOnly) {
                v.setScaleX(focused ? 1.03f : 1f);
                v.setScaleY(focused ? 1.03f : 1f);
                return;
            }
            v.animate().cancel();
            if (focused) {
                focusedGameId = id;
                focusedCardView = v;
                // Pull out + turn: rotate to edge, swap spine->cover,
                // rotate back facing you, slightly raised and larger.
                v.animate().rotationY(88f).setDuration(140)
                    .setInterpolator(new DecelerateInterpolator())
                    .withEndAction(() -> {
                        if (!v.isFocused()) return;
                        spine.setVisibility(View.GONE);
                        cover.setVisibility(View.VISIBLE);
                        v.setRotationY(-88f);
                        float grow = shortScreen() ? 1.02f : 1.05f;
                        v.animate().rotationY(0f).scaleX(grow).scaleY(grow)
                            .translationY(-dp(shortScreen() ? 4 : 10))
                            .setDuration(170)
                            .setInterpolator(new DecelerateInterpolator())
                            .start();
                    }).start();
                v.setElevation(dp(12));
            } else {
                v.setRotationY(0f);
                v.animate().scaleX(1f).scaleY(1f).translationY(0f)
                    .setDuration(160).start();
                spine.setVisibility(View.VISIBLE);
                cover.setVisibility(View.GONE);
                v.setElevation(dp(2));
            }
        });
        return card;
    }

    private double progress01(JSONObject game) {
        JSONObject p = progressFor(game.optString("id"));
        if (!"active".equals(p.optString("status", "active"))) return 1.0;
        double byTime = Math.min(1.0, p.optInt("minutes") / 300.0);
        JSONObject ra = raProgressFor(game.optString("id"));
        if (ra != null && ra.optInt("total") > 0) {
            double byRa = (double) ra.optInt("earned") / ra.optInt("total");
            return Math.max(byTime, byRa);
        }
        return byTime;
    }


    // ---------------- libretro cover art (online, opt-in) ----------------
    // Source: thumbnails.libretro.com Named_Boxarts (public, no key).
    // Gated by the Online toggle: off = zero network, cached covers and
    // local/label art still show. Fetch targets only current five +
    // Greatest Hits + Continue game; images cache in internal storage
    // keyed by console+normalized title so they persist offline.

    private File coversDir() {
        File d = new File(getFilesDir(), "covers");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private File cachedCoverFile(JSONObject game) {
        String key = game.optString("console") + "|"
            + CoverClient.normalizeTitle(game.optString("title"));
        try {
            byte[] hash = MessageDigest.getInstance("SHA-1")
                .digest(key.getBytes("UTF-8"));
            StringBuilder hex = new StringBuilder();
            for (byte b : hash) hex.append(String.format("%02x", b));
            return new File(coversDir(), hex + ".png");
        } catch (Exception e) {
            return new File(coversDir(), "cover.png");
        }
    }

    private boolean hasCachedCover(JSONObject game) {
        File f = cachedCoverFile(game);
        return f.exists() && f.length() > 0;
    }

    private int cachedCoverCount() {
        File[] files = coversDir().listFiles(
            (dir, name) -> name.endsWith(".png"));
        return files == null ? 0 : files.length;
    }

    /**
     * Fill an art frame: generated label art at the back, then local
     * folder art, then cached libretro cover on top (fallback order:
     * cached cover -> local art -> label). Synchronous file-exists
     * checks only; bitmap decode is async. Never touches network.
     */
    private void addArt(android.widget.FrameLayout wrap, JSONObject game,
                        boolean done) {
        String title = game.optString("title", "Unknown");
        int accent = Catalog.consoleColor(game.optString("console"));
        TextView art = tv(title.isEmpty() ? "?"
            : title.substring(0, 1).toUpperCase(Locale.US),
            40, Color.rgb(12, 12, 22), true);
        art.setGravity(Gravity.CENTER);
        GradientDrawable artBg = new GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            new int[]{accent, darken(accent)});
        artBg.setCornerRadius(dp(10));
        art.setBackground(artBg);
        art.setAlpha(done ? 0.45f : 1f);
        wrap.addView(art, new android.widget.FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT));
        String artUri = game.optString("art", "");
        if (hasCachedCover(game)) {
            ImageView img = new ImageView(this);
            img.setScaleType(ImageView.ScaleType.FIT_CENTER);
            img.setAlpha(done ? 0.55f : 1f);
            wrap.addView(img, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
            loadCoverFile(img, cachedCoverFile(game));
        } else if (!artUri.isEmpty()) {
            ImageView img = new ImageView(this);
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            img.setAlpha(done ? 0.55f : 1f);
            wrap.addView(img, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
            loadArt(img, artUri);
        }
    }

    private void loadCoverFile(ImageView target, File file) {
        String key = "cover:" + file.getAbsolutePath();
        Bitmap cached = artCache.get(key);
        if (cached != null) { target.setImageBitmap(cached); return; }
        new Thread(() -> {
            try {
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
                int sample = 1;
                while (bounds.outWidth / sample > 640
                        || bounds.outHeight / sample > 640) sample *= 2;
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inSampleSize = sample;
                Bitmap bmp = BitmapFactory.decodeFile(
                    file.getAbsolutePath(), opts);
                if (bmp != null) {
                    artCache.put(key, bmp);
                    ui.post(() -> target.setImageBitmap(bmp));
                }
            } catch (Exception ignored) {}
        }).start();
    }

    private List<JSONObject> coverTargets() {
        List<JSONObject> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String id : currentSetIds()) {
            JSONObject g = gameById(id);
            if (g != null && seen.add(id)) out.add(g);
        }
        for (String id : greatestHitIds()) {
            JSONObject g = gameById(id);
            if (g != null && seen.add(id)) out.add(g);
        }
        JSONObject last = gameById(state.optString("lastPlayedId", ""));
        if (last != null && seen.add(last.optString("id"))) out.add(last);
        return out;
    }

    private File listingCacheFile(String systemDir) {
        File d = new File(getFilesDir(), "cover-listings");
        if (!d.exists()) d.mkdirs();
        return new File(d, systemDir.replaceAll("[^A-Za-z0-9]+", "_") + ".txt");
    }

    /** Listing from on-device cache (30 days) or network. Online only. */
    private List<CoverClient.Entry> listingFor(String systemDir,
                                               boolean force)
            throws Exception {
        File cache = listingCacheFile(systemDir);
        long ts = obj("coverListingTs").optLong(systemDir, 0);
        boolean fresh = cache.exists() && cache.length() > 0
            && System.currentTimeMillis() - ts < 30L * 24 * 3600 * 1000;
        if (fresh && !force) {
            List<CoverClient.Entry> out = new ArrayList<>();
            String text = new String(java.nio.file.Files.readAllBytes(
                cache.toPath()), "UTF-8");
            for (String line : text.split("\n")) {
                int tab = line.indexOf('\t');
                if (tab > 0) out.add(new CoverClient.Entry(
                    line.substring(0, tab), line.substring(tab + 1)));
            }
            if (!out.isEmpty()) return out;
        }
        List<CoverClient.Entry> entries = CoverClient.fetchListing(systemDir);
        StringBuilder sb = new StringBuilder();
        for (CoverClient.Entry e : entries) {
            sb.append(e.href).append('\t').append(e.name).append('\n');
        }
        try (FileOutputStream fos = new FileOutputStream(cache)) {
            fos.write(sb.toString().getBytes("UTF-8"));
        }
        ui.post(() -> {
            try { obj("coverListingTs").put(systemDir,
                System.currentTimeMillis()); } catch (Exception ignored) {}
            save();
        });
        return entries;
    }

    /**
     * Fetch missing covers for current five + Greatest Hits + Continue.
     * ONLY runs when the Online toggle is on; sequential downloads, one
     * listing fetch per system, label/local art shows until a cover
     * arrives and then swaps in via re-render. No-match games are
     * remembered (coverMiss, 30 days) so we don't hammer the server.
     */
    private void maybeFetchCovers(boolean force, boolean announce) {
        if (!state.optBoolean("online")) {
            if (announce) toast("Online features are off — turn them on "
                + "in Setup first. Cached covers still show offline.");
            return;
        }
        if (fetchingCovers) {
            if (announce) toast("Cover fetch already running…");
            return;
        }
        final List<JSONObject> targets = new ArrayList<>();
        JSONObject miss = obj("coverMiss");
        for (JSONObject g : coverTargets()) {
            if (hasCachedCover(g) && !force) continue;
            String id = g.optString("id");
            if (!force && coverAttempted.contains(id)) continue;
            long missTs = miss.optLong(id, 0);
            if (!force && missTs > 0 && System.currentTimeMillis() - missTs
                    < 30L * 24 * 3600 * 1000) continue;
            if (CoverClient.dirsFor(g.optString("console")).length == 0) {
                continue;
            }
            targets.add(g);
        }
        if (targets.isEmpty()) {
            if (announce) toast("Covers up to date — "
                + cachedCoverCount() + " cached on-device.");
            return;
        }
        fetchingCovers = true;
        if (announce) toast("Fetching cover art…");
        new Thread(() -> {
            int got = 0, missed = 0;
            Map<String, List<CoverClient.Entry>> listings = new HashMap<>();
            for (JSONObject g : targets) {
                String id = g.optString("id");
                coverAttempted.add(id);
                boolean ok = false;
                for (String dir : CoverClient.dirsFor(
                        g.optString("console"))) {
                    try {
                        List<CoverClient.Entry> entries = listings.get(dir);
                        if (entries == null) {
                            entries = listingFor(dir, force);
                            listings.put(dir, entries);
                        }
                        CoverClient.Entry match = CoverClient.bestMatch(
                            g.optString("title"), entries);
                        if (match == null) continue;
                        byte[] png = CoverClient.fetchImage(dir, match);
                        if (png.length < 100) continue;
                        File dest = cachedCoverFile(g);
                        File tmp = new File(dest.getParentFile(),
                            dest.getName() + ".tmp");
                        try (FileOutputStream fos =
                                 new FileOutputStream(tmp)) {
                            fos.write(png);
                        }
                        if (tmp.renameTo(dest)) { ok = true; break; }
                    } catch (Exception ignored) {
                        // Try next system dir / next game; label art stays.
                    }
                }
                if (ok) {
                    got++;
                    artCache.remove("cover:"
                        + cachedCoverFile(g).getAbsolutePath());
                    ui.post(() -> {
                        try { obj("coverMiss").remove(id); }
                        catch (Exception ignored) {}
                        save();
                    });
                } else {
                    missed++;
                    ui.post(() -> {
                        try { obj("coverMiss").put(id,
                            System.currentTimeMillis()); }
                        catch (Exception ignored) {}
                        save();
                    });
                }
            }
            final int fGot = got, fMissed = missed;
            ui.post(() -> {
                fetchingCovers = false;
                if (announce) {
                    toast(fGot > 0
                        ? "🖼 " + fGot + " cover(s) downloaded"
                            + (fMissed > 0 ? ", " + fMissed
                                + " had no libretro match" : "")
                            + ". " + cachedCoverCount() + " cached total."
                        : "No libretro covers matched ("
                            + fMissed + " tried). Label art stays.");
                }
                if (fGot > 0) render();
                else updatePresentation();
            });
        }).start();
    }

    private void clearCoverCache() {
        int removed = 0;
        File[] covers = coversDir().listFiles();
        if (covers != null) for (File f : covers) if (f.delete()) removed++;
        File listings = new File(getFilesDir(), "cover-listings");
        File[] lf = listings.listFiles();
        if (lf != null) for (File f : lf) f.delete();
        artCache.keySet().removeIf(k -> k.startsWith("cover:"));
        coverAttempted.clear();
        try {
            state.put("coverMiss", new JSONObject());
            state.put("coverListingTs", new JSONObject());
        } catch (Exception ignored) {}
        save();
        toast("Cover cache cleared (" + removed + " image(s)).");
        render();
    }

    private void loadArt(ImageView target, String artUri) {
        Bitmap cached = artCache.get(artUri);
        if (cached != null) { target.setImageBitmap(cached); return; }
        new Thread(() -> {
            try (InputStream in = getContentResolver()
                    .openInputStream(Uri.parse(artUri))) {
                if (in == null) return;
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                // Need two passes; reopen for the real decode.
                BitmapFactory.decodeStream(in, null, bounds);
                int sample = 1;
                while (bounds.outWidth / sample > 480
                        || bounds.outHeight / sample > 480) sample *= 2;
                try (InputStream in2 = getContentResolver()
                        .openInputStream(Uri.parse(artUri))) {
                    BitmapFactory.Options opts = new BitmapFactory.Options();
                    opts.inSampleSize = sample;
                    Bitmap bmp = BitmapFactory.decodeStream(in2, null, opts);
                    if (bmp != null) {
                        artCache.put(artUri, bmp);
                        ui.post(() -> target.setImageBitmap(bmp));
                    }
                }
            } catch (Exception ignored) {}
        }).start();
    }

    /** Wide Greatest Hits card (cover thumbnail + progress). */
    private View greatestHitCard(JSONObject game) {
        String id = game.optString("id");
        int accent = Catalog.consoleColor(game.optString("console"));
        LinearLayout card = row();
        card.setPadding(dp(8), dp(6), dp(8), dp(6));
        card.setBackground(panelBg(PANEL, GOLD, 1));
        card.setFocusable(true);
        card.setClickable(true);
        card.setOnClickListener(v -> launchGame(game));
        card.setOnLongClickListener(v -> { cardMenu(game); return true; });
        card.setOnFocusChangeListener((v, focused) -> {
            v.setBackground(panelBg(focused ? Theme.lighten(PANEL, 0.18f) : PANEL,
                focused ? GOLD : GOLD, focused ? 3 : 1));
            v.setScaleX(focused ? 1.03f : 1f);
            v.setScaleY(focused ? 1.03f : 1f);
        });
        android.widget.FrameLayout thumbWrap = new android.widget.FrameLayout(this);
        addArt(thumbWrap, game, false);
        int thumbDp = narrow() || shortScreen() ? 56 : 72;
        card.addView(thumbWrap, new LinearLayout.LayoutParams(dp(thumbDp), dp(thumbDp)));
        LinearLayout texts = col();
        texts.setPadding(dp(12), 0, 0, 0);
        TextView ghTitle = tv("★ " + game.optString("title"), 14, INK, true);
        ghTitle.setSingleLine(true);
        ghTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(ghTitle);
        JSONObject p = progressFor(id);
        String sub = game.optString("console") + " · ~"
            + fmtMinutes(p.optInt("minutes")) + " played";
        JSONObject ra = raProgressFor(id);
        if (ra != null && ra.optInt("total") > 0) {
            sub += " · 🏆 " + ra.optInt("earned") + "/" + ra.optInt("total");
        }
        texts.addView(tv(sub, 12, DIM, false));
        ProgressBar bar = new ProgressBar(this, null,
            android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setProgress((int) Math.round(progress01(game) * 100));
        texts.addView(bar, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(6)));
        card.addView(texts, new LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        card.addView(tv("▶", 20, GOLD, true));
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
            if (!state.optBoolean("vetoUsed") || state.optInt("vetoBank") > 0) items.add("🎲 Veto — swap this one");
        } else {
            items.add("↩ Put it back in play");
        }
        items.add(greatestHitIds().contains(id)
            ? "★ Remove from Greatest Hits" : "★ Add to Greatest Hits");
        items.add("📖 Guide for this game");
        items.add("📝 Note" + (obj("notes").optString(id, "").isEmpty()
            ? "" : " (saved)"));
        items.add("⏱ How long to beat (manual)");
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
                } else if (pick.contains("Greatest Hits")) toggleGreatestHit(game);
                else if (pick.contains("Guide")) {
                    guideGameId = id;
                    screen = "guide";
                    render();
                }
                else if (pick.contains("Note")) editNote(game);
                else if (pick.contains("How long")) editHltb(game);
                else if (pick.contains("Emulator")) {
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
            if (state.optBoolean("vetoUsed")) {
                state.put("vetoBank", Math.max(0, state.optInt("vetoBank") - 1));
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
        double w;
        if (genre == null) w = 1.2;
        else {
            int pref = obj("survey").optInt(genre, 1); // 2 love, 1 ok, 0 no
            w = pref == 2 ? 4.0 : pref == 0 ? 0.05 : 1.0;
        }
        // Optional RA weighting — cached data only, never blocks a draw.
        if (state.optBoolean("raWeight")) {
            JSONObject ra = raProgressFor(game.optString("id"));
            if (ra != null && ra.optInt("total") > 0) {
                double frac = (double) ra.optInt("earned") / ra.optInt("total");
                w *= frac >= 0.7 ? 2.5 : 1.8; // near-mastery boost
            } else if (raHasSet(game)) {
                w *= 1.8;
            }
        }
        // Short-session mode: favour games with a manual HLTB <= 10h.
        if (state.optBoolean("shortSession")) {
            int hltb = progressFor(game.optString("id")).optInt("hltbMinutes", 0);
            if (hltb > 0 && hltb <= 600) w *= 2.0;
            else if (hltb > 1800) w *= 0.4;
        }
        return w;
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


    // ---------------- Greatest Hits / Tonight / notes ----------------
    private List<String> greatestHitIds() {
        List<String> out = new ArrayList<>();
        JSONArray a = arr("greatestHits");
        for (int i = 0; i < a.length(); i++) {
            String id = a.optString(i);
            if (gameById(id) != null) out.add(id);
        }
        return out;
    }

    private int greatestHitSlots() {
        String mode = state.optString("ghSlotsMode", "earn");
        if ("fixed3".equals(mode)) return 3;
        if ("fixed5".equals(mode)) return 5;
        // Earn: start 3, +1 per finished set, cap 5.
        return Math.min(5, 3 + state.optInt("setsCompleted"));
    }

    private void toggleGreatestHit(JSONObject game) {
        String id = game.optString("id");
        List<String> hits = greatestHitIds();
        try {
            if (hits.contains(id)) {
                hits.remove(id);
                toast("Removed from Greatest Hits: " + game.optString("title"));
            } else {
                if (hits.size() >= greatestHitSlots()) {
                    toast("Greatest Hits is full (" + hits.size() + "/"
                        + greatestHitSlots() + " slots). Finish a set to "
                        + "earn another slot, or set 5 outright in Setup.");
                    return;
                }
                hits.add(id);
                toast("★ Greatest Hit: " + game.optString("title")
                    + " (" + hits.size() + "/" + greatestHitSlots() + ")");
            }
            JSONArray a = new JSONArray();
            for (String h : hits) a.put(h);
            state.put("greatestHits", a);
        } catch (Exception ignored) {}
        save(); render();
    }

    private void tonightsPick() {
        List<JSONObject> candidates = new ArrayList<>();
        for (String id : currentSetIds()) {
            JSONObject g = gameById(id);
            if (g != null && !isDone(id)) candidates.add(g);
        }
        if (candidates.isEmpty()) {
            toast("No unfinished games in the current five to pick from.");
            return;
        }
        JSONObject pick = candidates.get(rng.nextInt(candidates.size()));
        try { state.put("tonightPickId", pick.optString("id")); }
        catch (Exception ignored) {}
        focusedGameId = pick.optString("id");
        save();
        toast("🌙 Tonight's pick: " + pick.optString("title")
            + " (" + pick.optString("console") + ")");
        if ("home".equals(screen)) render(); else updatePresentation();
    }

    private void editNote(JSONObject game) {
        String id = game.optString("id");
        EditText input = new EditText(this);
        input.setHint("Note for this game…");
        input.setText(obj("notes").optString(id, ""));
        input.setTextColor(INK);
        input.setHintTextColor(DIM);
        new AlertDialog.Builder(this)
            .setTitle("📝 " + game.optString("title"))
            .setView(input)
            .setPositiveButton("Save", (d, w) -> {
                try {
                    String text = input.getText().toString().trim();
                    if (text.isEmpty()) obj("notes").remove(id);
                    else obj("notes").put(id, text);
                } catch (Exception ignored) {}
                save(); render();
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void editHltb(JSONObject game) {
        String id = game.optString("id");
        int current = progressFor(id).optInt("hltbMinutes", 0);
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER
            | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        input.setHint("Hours to beat, e.g. 12 (blank = unknown)");
        if (current > 0) input.setText(String.valueOf(current / 60.0));
        input.setTextColor(INK);
        input.setHintTextColor(DIM);
        new AlertDialog.Builder(this)
            .setTitle("⏱ How long to beat — " + game.optString("title"))
            .setMessage("Your own estimate, stored on-device. Short-session "
                + "mode (Setup) favours games at 10h or under.")
            .setView(input)
            .setPositiveButton("Save", (d, w) -> {
                try {
                    String text = input.getText().toString().trim();
                    int mins = text.isEmpty() ? 0
                        : (int) Math.round(Double.parseDouble(text) * 60);
                    progressFor(id).put("hltbMinutes", mins);
                } catch (Exception ignored) {}
                save(); render();
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    /** Consecutive-day play streak ending today or yesterday. */
    private int playStreak() {
        Set<String> days = new HashSet<>();
        JSONObject all = obj("progress");
        JSONArray names = all.names();
        for (int i = 0; names != null && i < names.length(); i++) {
            JSONObject p = all.optJSONObject(names.optString(i));
            if (p == null) continue;
            JSONArray dates = p.optJSONArray("playDates");
            for (int j = 0; dates != null && j < dates.length(); j++) {
                days.add(dates.optString(j));
            }
        }
        if (days.isEmpty()) return 0;
        java.util.Calendar cal = java.util.Calendar.getInstance();
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        if (!days.contains(fmt.format(cal.getTime()))) {
            cal.add(java.util.Calendar.DAY_OF_YEAR, -1);
            if (!days.contains(fmt.format(cal.getTime()))) return 0;
        }
        int streak = 0;
        while (days.contains(fmt.format(cal.getTime()))) {
            streak++;
            cal.add(java.util.Calendar.DAY_OF_YEAR, -1);
        }
        return streak;
    }

    // ---------------- RetroAchievements (online, opt-in) ----------------
    private JSONObject raProgressFor(String localGameId) {
        JSONObject cache = obj("raCache");
        JSONObject progress = cache.optJSONObject("progress");
        return progress == null ? null : progress.optJSONObject(localGameId);
    }

    private boolean raHasSet(JSONObject game) {
        JSONObject cache = obj("raCache");
        JSONObject titles = cache.optJSONObject("setTitles");
        if (titles == null) return false;
        JSONArray list = titles.optJSONArray(game.optString("console"));
        if (list == null) return false;
        String norm = RaClient.normalizeTitle(game.optString("title"));
        for (int i = 0; i < list.length(); i++) {
            if (norm.equals(list.optString(i))) return true;
        }
        return false;
    }

    /**
     * Refresh RA cache. ONLY called when the Online toggle is on.
     * Summary + recent unlocks + match current five/Greatest Hits by
     * normalized title within console game lists (cached 7 days) +
     * per-game progress. Key never logged; errors are plain-language.
     */
    private void refreshRa(boolean announce) {
        if (!state.optBoolean("online")) {
            if (announce) toast("Online features are off — turn them on "
                + "in Setup → Online / RetroAchievements first.");
            return;
        }
        final String user = state.optString("raUser", "").trim();
        final String key = state.optString("raKey", "").trim();
        if (user.isEmpty() || key.isEmpty()) {
            if (announce) toast("Enter your RetroAchievements username + "
                + "web API key in Setup first (RA profile → Keys).");
            return;
        }
        if (announce) toast("Refreshing RetroAchievements…");
        // Snapshot the games we care about on the UI thread.
        final List<JSONObject> targets = new ArrayList<>();
        Set<String> seenIds = new HashSet<>();
        for (String id : currentSetIds()) {
            JSONObject g = gameById(id);
            if (g != null && seenIds.add(id)) targets.add(g);
        }
        for (String id : greatestHitIds()) {
            JSONObject g = gameById(id);
            if (g != null && seenIds.add(id)) targets.add(g);
        }
        final JSONObject oldCache = obj("raCache");
        new Thread(() -> {
            try {
                JSONObject cache = new JSONObject();
                JSONObject summary = RaClient.userSummary(user, key);
                int points = summary.optInt("TotalPoints",
                    summary.optInt("totalPoints", -1));
                if (points < 0) points = summary.optInt("Points", -1);
                cache.put("points", points);
                cache.put("rank", summary.optInt("Rank", 0));

                JSONArray recentRaw =
                    RaClient.recentAchievements(user, key, 60 * 24 * 7);
                JSONArray recent = new JSONArray();
                for (int i = 0; i < Math.min(recentRaw.length(), 8); i++) {
                    JSONObject a = recentRaw.optJSONObject(i);
                    if (a == null) continue;
                    String line = a.optString("Title", "Achievement")
                        + " — " + a.optString("GameTitle", "")
                        + " (" + a.optInt("Points") + " pts)";
                    recent.put(line);
                }
                cache.put("recent", recent);

                // Console game lists (achievement sets), cached 7 days.
                JSONObject setTitles = new JSONObject();
                JSONObject oldTitles = oldCache.optJSONObject("setTitlesRaw");
                long titlesTs = oldCache.optLong("setTitlesTs", 0);
                boolean titlesFresh = oldTitles != null
                    && System.currentTimeMillis() - titlesTs
                        < 7L * 24 * 3600 * 1000;
                Map<String, Map<String, Integer>> byConsole = new HashMap<>();
                Set<String> consolesNeeded = new HashSet<>();
                for (JSONObject g : targets) {
                    consolesNeeded.add(g.optString("console"));
                }
                // Also cache lists for draw weighting across picked consoles.
                consolesNeeded.addAll(pickedConsoles());
                for (String console : consolesNeeded) {
                    Integer consoleId = RaClient.CONSOLE_IDS.get(console);
                    if (consoleId == null) continue;
                    Map<String, Integer> titleToId = new HashMap<>();
                    JSONArray normTitles = new JSONArray();
                    if (titlesFresh && oldTitles.has(console)) {
                        JSONArray old = oldTitles.optJSONArray(console);
                        // Old cache stores "normTitle|raId" strings.
                        for (int i = 0; old != null && i < old.length(); i++) {
                            String entry = old.optString(i);
                            int bar = entry.lastIndexOf('|');
                            if (bar > 0) {
                                try {
                                    titleToId.put(entry.substring(0, bar),
                                        Integer.parseInt(entry.substring(bar + 1)));
                                    normTitles.put(entry);
                                } catch (Exception ignored) {}
                            }
                        }
                    } else {
                        JSONArray games = RaClient.gameList(user, key, consoleId);
                        for (int i = 0; i < games.length(); i++) {
                            JSONObject rg = games.optJSONObject(i);
                            if (rg == null) continue;
                            String norm = RaClient.normalizeTitle(
                                rg.optString("Title"));
                            int raId = rg.optInt("ID", rg.optInt("Id", 0));
                            if (!norm.isEmpty() && raId > 0
                                    && !titleToId.containsKey(norm)) {
                                titleToId.put(norm, raId);
                                normTitles.put(norm + "|" + raId);
                            }
                        }
                    }
                    byConsole.put(console, titleToId);
                    setTitles.put(console, normTitles);
                }
                // raHasSet reads plain titles; store a parallel plain list.
                JSONObject plainTitles = new JSONObject();
                JSONArray consoleNames = setTitles.names();
                for (int i = 0; consoleNames != null
                        && i < consoleNames.length(); i++) {
                    String console = consoleNames.optString(i);
                    JSONArray entries = setTitles.optJSONArray(console);
                    JSONArray plain = new JSONArray();
                    for (int j = 0; entries != null && j < entries.length(); j++) {
                        String entry = entries.optString(j);
                        int bar = entry.lastIndexOf('|');
                        plain.put(bar > 0 ? entry.substring(0, bar) : entry);
                    }
                    plainTitles.put(console, plain);
                }
                cache.put("setTitlesRaw", setTitles);
                cache.put("setTitles", plainTitles);
                cache.put("setTitlesTs", titlesFresh ? titlesTs
                    : System.currentTimeMillis());

                // Match targets -> RA ids -> progress.
                Map<String, String> localByRaId = new HashMap<>();
                List<String> raIds = new ArrayList<>();
                for (JSONObject g : targets) {
                    Map<String, Integer> map =
                        byConsole.get(g.optString("console"));
                    if (map == null) continue;
                    Integer raId = map.get(
                        RaClient.normalizeTitle(g.optString("title")));
                    if (raId != null) {
                        localByRaId.put(String.valueOf(raId),
                            g.optString("id"));
                        raIds.add(String.valueOf(raId));
                    }
                }
                JSONObject progress = new JSONObject();
                if (!raIds.isEmpty()) {
                    JSONObject raw = RaClient.userProgress(user, key,
                        String.join(",", raIds));
                    for (Map.Entry<String, String> e : localByRaId.entrySet()) {
                        JSONObject rp = raw.optJSONObject(e.getKey());
                        if (rp == null) continue;
                        JSONObject entry = new JSONObject();
                        entry.put("raId", Integer.parseInt(e.getKey()));
                        entry.put("earned", rp.optInt("NumAchieved",
                            rp.optInt("numAchieved", 0)));
                        entry.put("total", rp.optInt("NumPossibleAchievements",
                            rp.optInt("numPossibleAchievements", 0)));
                        progress.put(e.getValue(), entry);
                    }
                }
                cache.put("progress", progress);
                cache.put("ts", System.currentTimeMillis());
                cache.put("error", "");
                ui.post(() -> {
                    try { state.put("raCache", cache); }
                    catch (Exception ignored) {}
                    save();
                    if (announce) toast("🏆 RetroAchievements updated: "
                        + cache.optInt("points") + " pts");
                    render();
                });
            } catch (RaClient.RaException e) {
                ui.post(() -> {
                    try {
                        JSONObject cache = obj("raCache");
                        cache.put("error", e.getMessage());
                        state.put("raCache", cache);
                    } catch (Exception ignored) {}
                    save();
                    if (announce) toast(e.getMessage());
                    render();
                });
            } catch (Exception e) {
                ui.post(() -> {
                    if (announce) toast("RA refresh failed ("
                        + e.getClass().getSimpleName() + ").");
                });
            }
        }).start();
    }

    // ---------------- Guide ----------------
    private String guideUrl(JSONObject game, String source) {
        String q = game.optString("title") + " " + game.optString("console")
            + " walkthrough guide";
        try {
            String enc = URLEncoder.encode(q, "UTF-8");
            String encTitle = URLEncoder.encode(
                game.optString("title"), "UTF-8");
            switch (source) {
                case "strategywiki":
                    return "https://strategywiki.org/w/index.php?search="
                        + encTitle;
                case "web":
                    return "https://www.bing.com/search?q=" + enc;
                default:
                    return "https://gamefaqs.gamespot.com/search?game="
                        + encTitle;
            }
        } catch (Exception e) {
            return "https://gamefaqs.gamespot.com/";
        }
    }

    private List<JSONObject> guideCandidates() {
        List<JSONObject> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        JSONObject focused = gameById(focusedGameId == null ? "" : focusedGameId);
        if (focused != null && seen.add(focused.optString("id"))) out.add(focused);
        for (String id : currentSetIds()) {
            JSONObject g = gameById(id);
            if (g != null && seen.add(id)) out.add(g);
        }
        for (String id : greatestHitIds()) {
            JSONObject g = gameById(id);
            if (g != null && seen.add(id)) out.add(g);
        }
        JSONObject last = gameById(state.optString("lastPlayedId", ""));
        if (last != null && seen.add(last.optString("id"))) out.add(last);
        return out;
    }

    private void renderGuide() {
        LinearLayout root = scaffold("Guide — look it up without leaving the shelf.");
        if (!state.optBoolean("online")) {
            LinearLayout mid = col();
            mid.setGravity(Gravity.CENTER);
            mid.setPadding(dp(16), dp(16), dp(16), dp(16));
            TextView big = tv("📖 Guides need Online features", narrow() ? 19 : 22, INK, true);
            big.setGravity(Gravity.CENTER);
            mid.addView(big);
            TextView hint = tv("The Guide browser and RetroAchievements "
                + "are behind the Online toggle (off by default, so the "
                + "app makes zero network calls until you say so).\n\n"
                + "Turn it on in Setup → Online / RetroAchievements.",
                16, DIM, false);
            hint.setGravity(Gravity.CENTER);
            hint.setPadding(dp(16), dp(14), dp(16), dp(20));
            mid.addView(hint);
            Button go = btn("⚙ Open Setup", v -> { screen = "setup"; render(); });
            mid.addView(go);
            root.addView(mid, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
            setContentView(root);
            return;
        }
        List<JSONObject> candidates = guideCandidates();
        if (candidates.isEmpty()) {
            root.addView(tv("Draw your five first — then guides for those "
                + "games live here.", 16, DIM, false));
            setContentView(root);
            return;
        }
        JSONObject selected = gameById(guideGameId == null ? "" : guideGameId);
        if (selected == null) selected = candidates.get(0);
        guideGameId = selected.optString("id");

        android.widget.HorizontalScrollView hsv =
            new android.widget.HorizontalScrollView(this);
        LinearLayout chips = row();
        for (JSONObject g : candidates) {
            boolean sel = g.optString("id").equals(guideGameId);
            Button chip = btn((sel ? "● " : "○ ") + g.optString("title"),
                v -> { guideGameId = g.optString("id"); render(); });
            if (sel) chip.setTextColor(GOLD);
            chips.addView(chip);
            chips.addView(tv(" ", 13, DIM, false));
        }
        hsv.addView(chips);
        root.addView(hsv);

        LinearLayout sources = row();
        String[][] srcs = {{"GameFAQs", "gamefaqs"},
            {"StrategyWiki", "strategywiki"}, {"Web search", "web"}};
        for (String[] src : srcs) {
            boolean sel = src[1].equals(guideSource);
            Button b = btn((sel ? "● " : "○ ") + src[0],
                v -> { guideSource = src[1]; render(); });
            if (sel) b.setTextColor(GOLD);
            sources.addView(b, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            sources.addView(tv(" ", 13, DIM, false));
        }
        root.addView(sources);

        guideWeb = new WebView(this);
        WebSettings ws = guideWeb.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setBuiltInZoomControls(true);
        ws.setDisplayZoomControls(false);
        guideWeb.setWebViewClient(new WebViewClient());
        guideWeb.setFocusable(true);
        String url = guideUrl(selected, guideSource);
        guideWeb.loadUrl(url);
        root.addView(guideWeb, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        root.addView(tv("Browsing only — nothing is scraped. Back steps "
            + "through guide pages, then back to the shelf. The bottom "
            + "screen mirrors this guide.", 12, DIM, false));
        setContentView(root);
        guideMirrorUrl = url;
        if (presentation != null) {
            try { presentation.showGuide(selected.optString("title"), url); }
            catch (Exception ignored) {}
        }
    }

    // ---------------- Greatest Hits screen ----------------
    private void renderHits() {
        LinearLayout root = scaffold("★ Greatest Hits — always playable, "
            + "even while the five are unfinished.");
        ScrollView sv = new ScrollView(this);
        LinearLayout body = col();
        body.setPadding(0, 0, 0, dp(30));
        sv.addView(body);
        root.addView(sv, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        List<String> hits = greatestHitIds();
        body.addView(tv(hits.size() + " of " + greatestHitSlots()
            + " slots used"
            + ("earn".equals(state.optString("ghSlotsMode", "earn"))
                ? " — finish sets to earn more (3 → 5)."
                : " (fixed in Setup)."), 15, DIM, false));
        if (hits.isEmpty()) {
            body.addView(tv("No Greatest Hits yet. Star a game below, or "
                + "long-press any box on the shelf.", 16, INK, false));
        }
        for (String id : hits) {
            JSONObject g = gameById(id);
            if (g == null) continue;
            View card = greatestHitCard(g);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, dp(4), 0, dp(4));
            body.addView(card, lp);
        }

        // Trophy shelf (cover thumbs where cached/local art exists)
        List<JSONObject> trophyGames = trophyGames();
        if (!trophyGames.isEmpty()) {
            body.addView(sectionTitle("🏆 Trophy shelf"));
            android.widget.HorizontalScrollView thsv =
                new android.widget.HorizontalScrollView(this);
            LinearLayout trow = row();
            for (JSONObject tg : trophyGames) {
                LinearLayout cell = col();
                cell.setGravity(Gravity.CENTER_HORIZONTAL);
                cell.setFocusable(true);
                cell.setClickable(true);
                cell.setOnClickListener(v -> launchGame(tg));
                android.widget.FrameLayout tw =
                    new android.widget.FrameLayout(this);
                addArt(tw, tg, false);
                cell.addView(tw, new LinearLayout.LayoutParams(dp(64), dp(80)));
                TextView tt = tv(tg.optString("title"), 11, INK, false);
                tt.setGravity(Gravity.CENTER);
                tt.setMaxLines(2);
                tt.setEllipsize(android.text.TextUtils.TruncateAt.END);
                cell.addView(tt, new LinearLayout.LayoutParams(dp(84),
                    ViewGroup.LayoutParams.WRAP_CONTENT));
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
                clp.setMargins(dp(4), dp(4), dp(4), dp(4));
                trow.addView(cell, clp);
            }
            thsv.addView(trow);
            body.addView(thsv);
        }

        // Star from library (search)
        body.addView(sectionTitle("Star a game"));
        EditText search = new EditText(this);
        search.setHint("Search your library to star a favorite…");
        search.setTextColor(INK);
        search.setHintTextColor(DIM);
        search.setSingleLine(true);
        body.addView(search);
        LinearLayout results = col();
        body.addView(results);
        Runnable rebuild = () -> {
            results.removeAllViews();
            String q = search.getText().toString().toLowerCase(Locale.US).trim();
            if (q.isEmpty()) {
                results.addView(tv("Type to search " + library().size()
                    + " games.", 13, DIM, false));
                return;
            }
            int shown = 0;
            for (JSONObject g : library()) {
                if (shown >= 30) break;
                if (!g.optString("title").toLowerCase(Locale.US).contains(q)) {
                    continue;
                }
                boolean starred = greatestHitIds().contains(g.optString("id"));
                LinearLayout line = row();
                TextView starTitle = tv(g.optString("title") + "  ("
                    + g.optString("console") + ")", 14, INK, false);
                starTitle.setSingleLine(true);
                starTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
                line.addView(starTitle,
                    new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                line.addView(btn(starred ? "★ Starred" : "☆ Star",
                    v -> toggleGreatestHit(g)));
                results.addView(line);
                shown++;
            }
            if (shown == 0) {
                results.addView(tv("No games match.", 14, DIM, false));
            }
        };
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                rebuild.run();
            }
            public void afterTextChanged(Editable s) {}
        });
        rebuild.run();
        setContentView(root);
    }

    private List<JSONObject> trophyGames() {
        List<JSONObject> out = new ArrayList<>();
        JSONObject finished = obj("finished");
        JSONArray names = finished.names();
        for (int i = 0; names != null && i < names.length(); i++) {
            String id = names.optString(i);
            if ("dropped".equals(finished.optString(id))) continue;
            JSONObject g = gameById(id);
            if (g != null) out.add(g);
        }
        Collections.sort(out, (a, b) -> a.optString("title")
            .compareToIgnoreCase(b.optString("title")));
        return out;
    }

    private List<String> trophyTitles() {
        List<String> out = new ArrayList<>();
        JSONObject finished = obj("finished");
        JSONArray names = finished.names();
        for (int i = 0; names != null && i < names.length(); i++) {
            String id = names.optString(i);
            String status = finished.optString(id);
            if ("dropped".equals(status)) continue;
            JSONObject g = gameById(id);
            if (g != null) out.add("🏆 " + g.optString("title"));
        }
        Collections.sort(out);
        return out;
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
        if (requestCode == REQ_PICK) {
            if (resultCode == RESULT_OK) handlePickResult(data);
            return;
        }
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
            Map<String, String> images = new HashMap<>();
            int[] scanned = {0};
            try {
                for (int r = 0; r < roots.length(); r++) {
                    JSONObject root = roots.optJSONObject(r);
                    if (root == null) continue;
                    Uri treeUri = Uri.parse(root.optString("uri"));
                    String rootDocId = DocumentsContract.getTreeDocumentId(treeUri);
                    walk(treeUri, rootDocId, root.optString("name"), null, 0,
                        byKey, discOfKey, images, scanned, progressText);
                }
            } catch (Exception e) {
                ui.post(() -> toast("Scan hit a problem: " + e.getMessage()));
            }
            // Attach box art found beside ROMs / in art folders.
            for (JSONObject g : byKey.values()) {
                String art = images.get(artKey(g.optString("title")));
                if (art == null) {
                    String path = g.optString("path");
                    int slash = path.lastIndexOf('/');
                    if (slash >= 0) art = images.get(artKey(path.substring(slash + 1)));
                }
                if (art != null) {
                    try { g.put("art", art); } catch (Exception ignored) {}
                }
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

    private String artKey(String name) {
        return cleanTitle(name).toLowerCase(Locale.US)
            .replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim();
    }

    private void walk(Uri treeUri, String docId, String path, String consoleHint,
                      int depth, Map<String, JSONObject> byKey,
                      Map<String, Integer> discOfKey,
                      Map<String, String> images, int[] scanned,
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
                        byKey, discOfKey, images, scanned, progressText);
                } else {
                    String lower = name.toLowerCase(Locale.US);
                    String imgExt = extOf(name);
                    if (imgExt.equals("png") || imgExt.equals("jpg")
                            || imgExt.equals("jpeg") || imgExt.equals("webp")) {
                        // Box art candidate: same-name image beside the ROM
                        // or in boxart/covers/artwork folders.
                        Uri imgUri = DocumentsContract
                            .buildDocumentUriUsingTree(treeUri, childId);
                        String key = artKey(name);
                        String lp = path.toLowerCase(Locale.US);
                        boolean artFolder = lp.contains("boxart")
                            || lp.contains("box art") || lp.contains("covers")
                            || lp.contains("artwork") || lp.contains("/art");
                        if (!images.containsKey(key) || artFolder) {
                            images.put(key, imgUri.toString());
                        }
                        continue;
                    }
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
    // v1.1 launch engine. v1.0 sent a generic ACTION_VIEW to the emulator
    // package with no component and no extras; AetherSX2/NetherSX2 never
    // boot a game that way (Steven: "wouldn't connect to the emulation").
    // Frontends (Daijisho/ES-DE) launch PS2 as:
    //   component <pkg>/xyz.aethersx2.android.EmulationActivity,
    //   action MAIN, string extra "bootPath" = game URI,
    //   clear-task + clear-top.
    // Strategies (remembered per console, "Try another way" cycles):
    //   0 direct emulator contract (component + bootPath/extras)
    //   1 real file path (resolved from SAF document id) in extras
    //   2 content-URI ACTION_VIEW to the package (the v1.0 way)
    //   3 Android chooser
    private static final String[] STRATEGY_NAMES = {
        "Direct (emulator activity + bootPath)",
        "Real file path",
        "Content URI view",
        "Android chooser"
    };
    private String pendingPickConsole;
    private String pendingPickGameId;

    private boolean isInstalled(String pkg) {
        try {
            getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private String appLabelForPackage(String pkg) {
        try {
            CharSequence label = getPackageManager().getApplicationLabel(
                getPackageManager().getApplicationInfo(pkg, 0));
            return label == null ? pkg : label.toString();
        } catch (Exception e) {
            return pkg;
        }
    }

    private String emulatorPackageFor(String console) {
        String choice = obj("emuChoice").optString(console, "auto");
        if (!"auto".equals(choice)) {
            // Pinned: honour it exactly; if it vanished, say so via null
            // instead of silently switching emulators on him.
            return isInstalled(choice) ? choice : null;
        }
        List<String> installed = new ArrayList<>();
        for (String candidate : Catalog.emulatorCandidates(console)) {
            if (isInstalled(candidate)) installed.add(candidate);
        }
        if (installed.isEmpty()) return null;
        // Steven has NetherSX2 + AetherSX2 and uses NetherSX2: if separate
        // packages are present, prefer the one labelled "Nether". (If they
        // share xyz.aethersx2.android only one can exist; its label tells
        // us which, and the launch contract is identical either way.)
        if ("PS2".equals(console)) {
            for (String pkg : installed) {
                if (appLabelForPackage(pkg).toLowerCase(Locale.US).contains("nether")) {
                    return pkg;
                }
            }
        }
        return installed.get(0);
    }

    private String emulatorLabelFor(String console) {
        String choice = obj("emuChoice").optString(console, "auto");
        String pkg = emulatorPackageFor(console);
        if (pkg == null) {
            return "auto".equals(choice)
                ? "no emulator found yet"
                : "pinned app missing (" + choice + ")";
        }
        String label = appLabelForPackage(pkg);
        String known = Catalog.emulatorName(pkg);
        String shown = label.equals(pkg) ? known : label;
        return shown + ("auto".equals(choice) ? " (auto)" : " (pinned)");
    }

    private int strategyFor(String console) {
        int s = obj("emuStrategy").optInt(console, 0);
        return (s < 0 || s >= STRATEGY_NAMES.length) ? 0 : s;
    }

    /** Best-effort real path from a SAF document URI, or null.
     *  primary:ROMs/ps2/game.iso -> /storage/emulated/0/ROMs/ps2/game.iso
     *  1234-ABCD:ROMs/...       -> /storage/1234-ABCD/ROMs/... */
    private String resolveRealPath(Uri uri) {
        if (uri == null) return null;
        if ("file".equals(uri.getScheme())) return uri.getPath();
        try {
            String docId = DocumentsContract.getDocumentId(uri);
            if (docId == null) return null;
            if (docId.startsWith("raw:")) return docId.substring(4);
            int colon = docId.indexOf(':');
            if (colon < 0) return null;
            String volume = docId.substring(0, colon);
            String rest = docId.substring(colon + 1);
            if ("primary".equalsIgnoreCase(volume)) {
                return "/storage/emulated/0/" + rest;
            }
            return "/storage/" + volume + "/" + rest;
        } catch (Exception e) {
            return null;
        }
    }

    private void launchGame(JSONObject game) {
        if (game.optBoolean("demo")) {
            new AlertDialog.Builder(this)
                .setTitle(game.optString("title"))
                .setMessage("This is a demo-shelf game — no real ROM behind it. "
                    + "Add your ROM folder in Setup and the same tap launches "
                    + "the real thing in " + emulatorLabelFor(game.optString("console")) + ".")
                .setPositiveButton("Simulate a 30-min session", (d, w) -> {
                    try { state.put("lastPlayedId", game.optString("id")); }
                    catch (Exception ignored) {}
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
            String choice = obj("emuChoice").optString(console, "auto");
            launchFallback(game, "auto".equals(choice)
                ? "No known " + console + " emulator found installed.\n\n"
                    + "Tap \"Pick emulator app\" and choose from every app "
                    + "on the Thor — I'll remember it for " + console + "."
                : "The app pinned for " + console + " (" + choice
                    + ") isn't installed anymore.\n\nPick a replacement "
                    + "and I'll remember it.", null, strategyFor(console));
            return;
        }
        tryLaunch(game, pkg, strategyFor(console));
    }

    private void tryLaunch(JSONObject game, String pkg, int strategy) {
        String console = game.optString("console");
        Uri uri = Uri.parse(game.optString("uri"));
        String realPath = resolveRealPath(uri);
        StringBuilder diag = new StringBuilder();
        diag.append("Game: ").append(game.optString("title"))
            .append(" (").append(console).append(")\n");
        diag.append("Emulator: ").append(appLabelForPackage(pkg))
            .append(" (").append(pkg).append(")\n");
        diag.append("Way: ").append(STRATEGY_NAMES[strategy]).append("\n");
        diag.append("File: ").append(game.optString("path")).append("\n");
        try {
            Intent intent = buildLaunchIntent(game, pkg, strategy, uri, realPath, diag);
            // Explicit read grant to the target, on top of the intent flag.
            try {
                grantUriPermission(pkg, uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {}
            try { obj("emuStrategy").put(console, strategy); } catch (Exception ignored) {}
            try { state.put("lastLaunch", diag.toString()); } catch (Exception ignored) {}
            JSONObject pending = new JSONObject();
            pending.put("id", game.optString("id"));
            pending.put("ts", System.currentTimeMillis());
            state.put("pending", pending);
            state.put("lastPlayedId", game.optString("id"));
            save();
            startActivity(intent);
        } catch (Exception e) {
            try { state.remove("pending"); } catch (Exception ignored) {}
            try { state.put("lastLaunch", diag.toString()); } catch (Exception ignored) {}
            save();
            launchFallback(game,
                "That way didn't open (" + e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : ": " + e.getMessage()) + ").\n\n"
                    + diag
                    + "\nScreenshot this if it keeps failing — it says "
                    + "exactly what was tried.",
                pkg, strategy);
        }
    }

    private Intent buildLaunchIntent(JSONObject game, String pkg, int strategy,
                                     Uri uri, String realPath, StringBuilder diag) {
        String activity = Catalog.emulatorActivity(pkg);
        Intent intent;
        switch (strategy) {
            case 0: { // Direct emulator contract.
                if (activity != null) {
                    intent = new Intent(Intent.ACTION_MAIN);
                    intent.setComponent(new ComponentName(pkg, activity));
                    diag.append("Activity: ").append(activity).append("\n");
                } else {
                    intent = new Intent(Intent.ACTION_VIEW);
                    intent.setPackage(pkg);
                    diag.append("Activity: (package default)\n");
                }
                intent.setDataAndType(uri, "*/*");
                // bootPath is the AetherSX2/NetherSX2/DuckStation key;
                // the others cover Dolphin and generic frontends.
                intent.putExtra("bootPath", uri.toString());
                intent.putExtra("AutoStartFile",
                    realPath != null ? realPath : uri.toString());
                intent.putExtra("ROM", uri.toString());
                intent.putExtra("GamePath", uri.toString());
                diag.append("Sent: content URI + bootPath extra\n");
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                return intent;
            }
            case 1: { // Real file path in extras (no file:// data URI:
                      // that throws FileUriExposedException at targetSdk 34).
                if (realPath == null) {
                    throw new IllegalStateException(
                        "couldn't work out a real file path from the folder grant");
                }
                intent = new Intent(Intent.ACTION_MAIN);
                if (activity != null) {
                    intent.setComponent(new ComponentName(pkg, activity));
                    diag.append("Activity: ").append(activity).append("\n");
                } else {
                    Intent launch = getPackageManager()
                        .getLaunchIntentForPackage(pkg);
                    if (launch == null || launch.getComponent() == null) {
                        throw new IllegalStateException(
                            "no launchable activity found for " + pkg);
                    }
                    intent.setComponent(launch.getComponent());
                    diag.append("Activity: ")
                        .append(launch.getComponent().getClassName()).append("\n");
                }
                intent.setDataAndType(uri, "*/*");
                intent.putExtra("bootPath", realPath);
                intent.putExtra("AutoStartFile", realPath);
                intent.putExtra("ROM", realPath);
                intent.putExtra("GamePath", realPath);
                diag.append("Sent: real path ").append(realPath)
                    .append(" in bootPath/AutoStartFile extras\n");
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                return intent;
            }
            case 3: { // Android chooser.
                intent = new Intent(Intent.ACTION_VIEW);
                intent.setDataAndType(uri, "*/*");
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_ACTIVITY_NEW_TASK);
                diag.append("Sent: content URI to Android chooser\n");
                return Intent.createChooser(intent, "Open with…");
            }
            default: { // 2: content-URI VIEW to package (v1.0 way).
                intent = new Intent(Intent.ACTION_VIEW);
                intent.setDataAndType(uri, "*/*");
                intent.setPackage(pkg);
                if ("org.dolphinemu.dolphinemu".equals(pkg) && realPath != null) {
                    intent.putExtra("AutoStartFile", realPath);
                }
                diag.append("Sent: content URI, ACTION_VIEW to package\n");
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_ACTIVITY_NEW_TASK);
                return intent;
            }
        }
    }

    private void launchFallback(JSONObject game, String explanation,
                                String pkg, int strategy) {
        String console = game.optString("console");
        LinearLayout body = col();
        body.setPadding(dp(20), dp(12), dp(20), dp(12));
        body.addView(tv(explanation, 15, INK, false));
        AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle("Couldn't launch " + game.optString("title"))
            .setView(new ScrollView(this) {{ addView(body); }})
            .setNegativeButton("Cancel", null)
            .create();
        body.addView(btn("🕹 Pick emulator app (all apps)", v -> {
            dialog.dismiss();
            pickApp(console, game);
        }));
        if (pkg != null) {
            int next = (strategy + 1) % STRATEGY_NAMES.length;
            body.addView(btn("↻ Try another way: " + STRATEGY_NAMES[next], v -> {
                dialog.dismiss();
                tryLaunch(game, pkg, next);
            }));
            body.addView(btn("▶ Open emulator only (load game manually)", v -> {
                dialog.dismiss();
                openEmulatorOnly(pkg, console);
            }));
        }
        dialog.show();
    }

    private void openEmulatorOnly(String pkg, String console) {
        try {
            Intent launch = getPackageManager().getLaunchIntentForPackage(pkg);
            if (launch == null) throw new IllegalStateException("no launcher entry");
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(launch);
            toast("Opened " + appLabelForPackage(pkg)
                + " — load the " + console + " game from inside it.");
        } catch (Exception e) {
            toast("Couldn't even open " + appLabelForPackage(pkg)
                + " (" + e.getClass().getSimpleName() + "). "
                + "Pick a different emulator app in Setup.");
        }
    }

    /** Full-screen picker: every launchable app, suggested first.
     *  game != null means launch it right after pinning. */
    private void pickApp(String console, JSONObject game) {
        pendingPickConsole = console;
        pendingPickGameId = game == null ? null : game.optString("id");
        Intent intent = new Intent(this, AppPickerActivity.class);
        intent.putExtra("console", console);
        intent.putExtra("currentPkg",
            obj("emuChoice").optString(console, "auto"));
        try {
            startActivityForResult(intent, REQ_PICK);
        } catch (Exception e) {
            toast("Couldn't open the app picker ("
                + e.getClass().getSimpleName() + ").");
        }
    }

    private void handlePickResult(Intent data) {
        if (data == null) return;
        String console = data.getStringExtra("console");
        String pkg = data.getStringExtra("package");
        if (console == null || pkg == null) return;
        try { obj("emuChoice").put(console, pkg); } catch (Exception ignored) {}
        // New emulator = start again from the direct contract.
        try { obj("emuStrategy").put(console, 0); } catch (Exception ignored) {}
        save();
        toast("auto".equals(pkg)
            ? console + " emulator: automatic"
            : console + " emulator pinned: " + appLabelForPackage(pkg));
        String gameId = pendingPickGameId;
        pendingPickConsole = null;
        pendingPickGameId = null;
        if (gameId != null) {
            JSONObject game = gameById(gameId);
            if (game != null) {
                launchGame(game);
                return;
            }
        }
        render();
    }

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

    private void launchApp(ResolveInfo app) {
        try {
            Intent intent = new Intent(Intent.ACTION_MAIN);
            intent.addCategory(Intent.CATEGORY_LAUNCHER);
            intent.setComponent(new ComponentName(
                app.activityInfo.packageName, app.activityInfo.name));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Exception e) {
            toast("Couldn't open " + appLabel(app)
                + " (" + e.getClass().getSimpleName() + ").");
        }
    }

    private void testLaunch(String console) {
        for (JSONObject game : library()) {
            if (console.equals(game.optString("console"))
                    && !game.optBoolean("demo")) {
                toast("Testing " + console + " with "
                    + game.optString("title") + "…");
                launchGame(game);
                return;
            }
        }
        toast("No " + console + " game in the library yet — "
            + "scan a ROM folder first, then Test.");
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
        LinearLayout top = narrow() ? col() : row();
        top.addView(btn("⚙ Android Settings", v -> {
            try { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
            catch (Exception ignored) { toast("Settings unavailable."); }
        }));
        if (isInstalled("com.soracis.oxidecompanion")) {
            TextView gap = tv("  ", 14, DIM, false);
            top.addView(gap);
            top.addView(btn("🗺 Survivor's Assistant", v -> {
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
        TextView t = tv(text, 17, GOLD, true);
        t.setPadding(0, dp(16), 0, dp(6));
        return t;
    }

    private void renderSetup() {
        LinearLayout root = scaffold("Setup — library, draw, emulators, appearance, online, and the way home.");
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
            TextView rootName = tv("📁 " + r.optString("name"), 14, DIM, false);
            rootName.setSingleLine(true);
            rootName.setEllipsize(android.text.TextUtils.TruncateAt.END);
            line.addView(rootName, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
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
        LinearLayout libButtons = narrow() ? col() : row();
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
        LinearLayout modes = narrow() ? col() : row();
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
            cb.setTextSize(14);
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

        // Emulators — PS2 first (Steven's pain point), then the rest.
        body.addView(sectionTitle("🕹 Emulators"));
        body.addView(tv("Auto = first known emulator found installed "
            + "(PS2 prefers NetherSX2). Change opens the full app list — "
            + "every app on the Thor, suggested emulators first — and pins "
            + "your pick for that console. Test launches that console's "
            + "first library game so you can check the connection.",
            14, DIM, false));
        List<String> emuConsoles = new ArrayList<>(consoleCounts().keySet());
        Collections.sort(emuConsoles, (a, b) -> {
            if ("PS2".equals(a) != "PS2".equals(b)) return "PS2".equals(a) ? -1 : 1;
            return a.compareToIgnoreCase(b);
        });
        for (String console : emuConsoles) {
            LinearLayout line = narrow() ? col() : row();
            line.setPadding(0, dp(5), 0, dp(5));
            TextView label = tv(console + "  →  " + emulatorLabelFor(console)
                + "\n     way: " + STRATEGY_NAMES[strategyFor(console)],
                15, INK, false);
            line.addView(label, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            line.addView(btn("Change", v -> pickApp(console, null)));
            line.addView(tv(" ", 14, DIM, false));
            line.addView(btn("Test", v -> testLaunch(console)));
            line.addView(tv(" ", 14, DIM, false));
            line.addView(btn("Auto", v -> {
                try { obj("emuChoice").put(console, "auto"); }
                catch (Exception ignored) {}
                try { obj("emuStrategy").put(console, 0); }
                catch (Exception ignored) {}
                save(); render();
                toast(console + " emulator: automatic ("
                    + emulatorLabelFor(console) + ")");
            }));
            body.addView(line);
        }
        if (emuConsoles.isEmpty()) {
            body.addView(tv("(Emulator mapping appears after a scan. "
                + "PS2 will default to NetherSX2 when found.)", 14, DIM, false));
        }
        String lastLaunch = state.optString("lastLaunch", "");
        if (!lastLaunch.isEmpty()) {
            body.addView(tv("Last launch attempt:\n" + lastLaunch, 13, DIM, false));
        }


        // Appearance / themes (live preview: applies immediately)
        body.addView(sectionTitle("🎨 Appearance"));
        body.addView(tv("Bookshelf themes recolor the room — shelf wood, "
            + "background, accent/focus glow. Default: Midnight Shelf "
            + "(dark wood + gold). Applies to both screens instantly.",
            14, DIM, false));
        android.widget.HorizontalScrollView themeScroll =
            new android.widget.HorizontalScrollView(this);
        LinearLayout themeRow = row();
        for (Theme t : Theme.ALL) {
            boolean sel = t.id.equals(state.optString("theme", "midnight"));
            Button tb = btn((sel ? "● " : "○ ") + t.name, v -> {
                try { state.put("theme", t.id); } catch (Exception ignored) {}
                save(); render();
            });
            if (sel) tb.setTextColor(GOLD);
            themeRow.addView(tb);
            themeRow.addView(tv(" ", 13, DIM, false));
        }
        themeScroll.addView(themeRow);
        body.addView(themeScroll);
        body.addView(tv("Accent / focus glow:", 14, INK, true));
        body.addView(swatchRow(Theme.ACCENT_SWATCHES, "accentOverride"));
        body.addView(tv("Background:", 14, INK, true));
        body.addView(swatchRow(Theme.BG_SWATCHES, "bgOverride"));
        body.addView(btn("Reset custom colors", v -> {
            try {
                state.put("accentOverride", 0);
                state.put("bgOverride", 0);
            } catch (Exception ignored) {}
            save(); render();
        }));

        // Online / RetroAchievements (opt-in, off by default)
        body.addView(sectionTitle("🌐 Online / RetroAchievements"));
        CheckBox onlineBox = new CheckBox(this);
        onlineBox.setText("Online features (RetroAchievements + Guide + cover art)");
        onlineBox.setTextColor(INK);
        onlineBox.setTextSize(14);
        onlineBox.setChecked(state.optBoolean("online"));
        onlineBox.setOnCheckedChangeListener((button, checked) -> {
            try { state.put("online", checked); } catch (Exception ignored) {}
            save(); render();
            toast(checked ? "Online features ON — RA, Guide + covers enabled."
                : "Online features OFF — zero network calls.");
        });
        body.addView(onlineBox);
        body.addView(tv("Off by default. When on, the app talks only to "
            + "retroachievements.org (your points/unlocks/progress), "
            + "thumbnails.libretro.com (boxart for your five / Greatest "
            + "Hits / Continue game — the public source RetroArch uses, "
            + "no account or key), and loads guide pages you open. Your "
            + "RA web API key stays on this device and is never logged "
            + "or shared. Downloaded covers cache on-device and keep "
            + "showing offline.",
            13, DIM, false));
        body.addView(tv("🖼 Cover art: " + cachedCoverCount()
            + " cached on-device"
            + (state.optBoolean("online") ? ""
                : " (turn Online on to fetch more)"), 14, INK, true));
        LinearLayout coverButtons = narrow() ? col() : row();
        coverButtons.addView(btn("🖼 Refresh covers",
            v -> maybeFetchCovers(true, true)));
        coverButtons.addView(tv("  ", 14, DIM, false));
        coverButtons.addView(btn("Clear cover cache",
            v -> clearCoverCache()));
        body.addView(coverButtons);
        EditText raUserInput = new EditText(this);
        raUserInput.setHint("RetroAchievements username");
        raUserInput.setText(state.optString("raUser", ""));
        raUserInput.setTextColor(INK);
        raUserInput.setHintTextColor(DIM);
        raUserInput.setSingleLine(true);
        body.addView(raUserInput);
        EditText raKeyInput = new EditText(this);
        raKeyInput.setHint("Web API key (retroachievements.org → your profile → Keys)");
        raKeyInput.setText(state.optString("raKey", ""));
        raKeyInput.setInputType(InputType.TYPE_CLASS_TEXT
            | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        raKeyInput.setTextColor(INK);
        raKeyInput.setHintTextColor(DIM);
        raKeyInput.setSingleLine(true);
        body.addView(raKeyInput);
        LinearLayout raButtons = narrow() ? col() : row();
        raButtons.addView(btn("Save RA login", v -> {
            try {
                state.put("raUser", raUserInput.getText().toString().trim());
                state.put("raKey", raKeyInput.getText().toString().trim());
            } catch (Exception ignored) {}
            save();
            toast("RA login saved on-device.");
            if (state.optBoolean("online")) refreshRa(true);
            else render();
        }));
        raButtons.addView(tv("  ", 14, DIM, false));
        raButtons.addView(btn("🏆 Refresh RA now", v -> {
            try {
                state.put("raUser", raUserInput.getText().toString().trim());
                state.put("raKey", raKeyInput.getText().toString().trim());
            } catch (Exception ignored) {}
            save();
            refreshRa(true);
        }));
        body.addView(raButtons);
        CheckBox raWeightBox = new CheckBox(this);
        raWeightBox.setText("Weight draws toward achievement sets / near-mastery");
        raWeightBox.setTextColor(INK);
        raWeightBox.setTextSize(13);
        raWeightBox.setChecked(state.optBoolean("raWeight"));
        raWeightBox.setOnCheckedChangeListener((button, checked) -> {
            try { state.put("raWeight", checked); } catch (Exception ignored) {}
            save();
        });
        body.addView(raWeightBox);
        JSONObject raCache = obj("raCache");
        if (raCache.optInt("points", -1) >= 0) {
            body.addView(tv("🏆 " + raCache.optInt("points") + " pts"
                + (raCache.optInt("rank") > 0
                    ? " · rank " + raCache.optInt("rank") : "")
                + " · updated " + new SimpleDateFormat("MMM d, h:mm a",
                    Locale.US).format(new Date(raCache.optLong("ts"))),
                14, GOLD, true));
        }
        if (!raCache.optString("error", "").isEmpty()) {
            body.addView(tv("⚠ " + raCache.optString("error"),
                13, Color.rgb(255, 150, 120), false));
        }

        // Greatest Hits + draw extras
        body.addView(sectionTitle("★ Greatest Hits"));
        body.addView(tv(greatestHitIds().size() + " of "
            + greatestHitSlots() + " slots used. Always playable; the "
            + "current five remain the path to the next draw. "
            + "Veto bank: " + state.optInt("vetoBank")
            + " (earn one per finished set).", 14, DIM, false));
        LinearLayout ghModes = narrow() ? col() : row();
        String[][] ghModeRows = {{"Earn 3→5", "earn"},
            {"Fixed 3", "fixed3"}, {"Fixed 5", "fixed5"}};
        for (String[] m : ghModeRows) {
            boolean sel = m[1].equals(state.optString("ghSlotsMode", "earn"));
            Button b = btn((sel ? "● " : "○ ") + m[0], v -> {
                try { state.put("ghSlotsMode", m[1]); }
                catch (Exception ignored) {}
                save(); render();
            });
            if (sel) b.setTextColor(GOLD);
            ghModes.addView(b);
            ghModes.addView(tv(" ", 13, DIM, false));
        }
        body.addView(ghModes);
        body.addView(btn("★ Open Greatest Hits shelf",
            v -> { screen = "hits"; render(); }));
        CheckBox shortBox = new CheckBox(this);
        shortBox.setText("Short-session mode (favour ≤10h games by your HLTB notes)");
        shortBox.setTextColor(INK);
        shortBox.setTextSize(13);
        shortBox.setChecked(state.optBoolean("shortSession"));
        shortBox.setOnCheckedChangeListener((button, checked) -> {
            try { state.put("shortSession", checked); }
            catch (Exception ignored) {}
            save();
        });
        body.addView(shortBox);
        int streak = playStreak();
        if (streak > 0) {
            body.addView(tv("🔥 Play streak: " + streak + " day(s)",
                14, GOLD, true));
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
        body.addView(tv("Five at a Time v1.4 · com.soracis.fiveatatime\n"
            + "Bookshelf launcher: spines on a shelf, focused box pulls out "
            + "to its cover. Online features (RetroAchievements + Guide + "
            + "libretro cover art) are opt-in and off by default; offline "
            + "the app makes zero network "
            + "calls. Session time is approximate (launch → return to shelf). "
            + "Done = beaten, ~5 hours, or bounced 3 separate nights.",
            14, DIM, false));

        setContentView(root);
    }

    private View swatchRow(Object[][] swatches, String stateKey) {
        android.widget.HorizontalScrollView hsv =
            new android.widget.HorizontalScrollView(this);
        LinearLayout rowLayout = row();
        int current = state.optInt(stateKey, 0);
        for (Object[] sw : swatches) {
            String name = (String) sw[0];
            int color = (Integer) sw[1];
            Button b = new Button(this);
            b.setText((color == current ? "● " : "") + name);
            b.setTextSize(12);
            // Readable text on the swatch itself.
            double lum = (0.299 * Color.red(color) + 0.587 * Color.green(color)
                + 0.114 * Color.blue(color)) / 255.0;
            b.setTextColor(lum > 0.55 ? Color.rgb(25, 20, 14)
                : Color.rgb(248, 244, 235));
            b.setAllCaps(false);
            GradientDrawable bgd = new GradientDrawable();
            bgd.setColor(color);
            bgd.setCornerRadius(dp(10));
            bgd.setStroke(dp(color == current ? 3 : 1),
                color == current ? GOLD : theme.cardTrim);
            b.setBackground(bgd);
            b.setFocusable(true);
            b.setPadding(dp(9), dp(5), dp(9), dp(5));
            b.setMinWidth(0);
            b.setMinimumWidth(0);
            b.setOnClickListener(v -> {
                try { state.put(stateKey, color); } catch (Exception ignored) {}
                save(); render(); // live preview
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
            lp.setMargins(dp(3), dp(3), dp(3), dp(3));
            rowLayout.addView(b, lp);
        }
        hsv.addView(rowLayout);
        return hsv;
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
            LinearLayout block = col();
            block.setPadding(0, dp(7), 0, dp(7));
            TextView label = tv(genre, 16, INK, true);
            label.setSingleLine(true);
            block.addView(label);
            int pref = survey.optInt(genre, 1);
            LinearLayout choices = row();
            choices.setPadding(0, dp(4), 0, 0);
            choices.addView(surveyButton("\u2764 Love", genre, 2, pref),
                new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            choices.addView(tv(" ", 12, DIM, false));
            choices.addView(surveyButton("OK", genre, 1, pref),
                new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            choices.addView(tv(" ", 12, DIM, false));
            choices.addView(surveyButton("\u2715 No", genre, 0, pref),
                new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            block.addView(choices);
            body.addView(block);
        }

        Button done = btn("✓ Done — back to the shelf", v -> {
            try { state.put("surveyDone", true); } catch (Exception ignored) {}
            save();
            screen = "home";
            render();
        });
        done.setTextSize(15);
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
                presentation.setListener(() -> ui.post(this::tonightsPick));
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
            if ("guide".equals(screen) && state.optBoolean("online")) {
                // Mirror the guide on the bottom screen (also covers the
                // presentation being created after the guide opened).
                JSONObject sel = gameById(guideGameId == null ? "" : guideGameId);
                if (sel != null) {
                    String url = guideUrl(sel, guideSource);
                    if (!url.equals(guideMirrorUrl)) {
                        guideMirrorUrl = url;
                        presentation.showGuide(sel.optString("title"), url);
                    }
                }
                return;
            }
            presentation.showStats();
            JSONObject snap = new JSONObject();
            snap.put("theme", state.optString("theme", "midnight"));
            snap.put("accentOverride", state.optInt("accentOverride", 0));
            snap.put("bgOverride", state.optInt("bgOverride", 0));
            List<String> ids = currentSetIds();
            JSONArray five = new JSONArray();
            for (String id : ids) {
                JSONObject g = gameById(id);
                if (g == null) continue;
                JSONObject p = progressFor(id);
                JSONObject row = new JSONObject();
                row.put("title", g.optString("title"));
                row.put("console", g.optString("console"));
                row.put("done", isDone(id));
                row.put("tonight",
                    id.equals(state.optString("tonightPickId", "")));
                row.put("progress01", progress01(g));
                if (hasCachedCover(g)) {
                    row.put("coverPath",
                        cachedCoverFile(g).getAbsolutePath());
                }
                row.put("progressText", p.optInt("sessions") == 0
                    ? "Not started yet"
                    : p.optInt("sessions") + " session(s) · ~"
                        + fmtMinutes(p.optInt("minutes")) + " played");
                JSONObject ra = raProgressFor(id);
                if (ra != null) {
                    row.put("raEarned", ra.optInt("earned"));
                    row.put("raTotal", ra.optInt("total"));
                }
                five.put(row);
            }
            snap.put("five", five);
            if (ids.isEmpty()) {
                snap.put("hint", library().isEmpty()
                    ? "Add a ROM folder to draw your first five."
                    : library().size() + " games ready.\nDraw your five up top.");
            }
            JSONObject tonight = gameById(state.optString("tonightPickId", ""));
            snap.put("tonightTitle",
                tonight == null ? "" : tonight.optString("title"));
            JSONObject pending = state.optJSONObject("pending");
            if (pending != null) {
                JSONObject pg = gameById(pending.optString("id"));
                JSONObject session = new JSONObject();
                session.put("title", pg == null ? "Game" : pg.optString("title"));
                session.put("ts", pending.optLong("ts"));
                snap.put("session", session);
            }
            snap.put("ghCount", greatestHitIds().size());
            snap.put("ghSlots", greatestHitSlots());
            snap.put("streak", playStreak());
            snap.put("setsCompleted", state.optInt("setsCompleted"));
            snap.put("libraryCount", library().size());
            snap.put("finishedCount", obj("finished").length());
            JSONArray trophies = new JSONArray();
            for (JSONObject tg : trophyGames()) {
                JSONObject to = new JSONObject();
                to.put("title", tg.optString("title"));
                if (hasCachedCover(tg)) {
                    to.put("coverPath",
                        cachedCoverFile(tg).getAbsolutePath());
                }
                trophies.put(to);
            }
            snap.put("trophies", trophies);
            JSONObject raCache = obj("raCache");
            if (raCache.optInt("points", -1) >= 0
                    || raCache.optJSONArray("recent") != null) {
                JSONObject ra = new JSONObject();
                ra.put("points", raCache.optInt("points", -1));
                if (raCache.optJSONArray("recent") != null) {
                    ra.put("recent", raCache.optJSONArray("recent"));
                }
                snap.put("ra", ra);
            }
            presentation.update(snap);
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
