package com.soracis.fiveatatime;

import android.app.Presentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Bottom/second-screen companion — the bookshelf's lower shelf.
 * Shows the current five with progress bars + time played, Tonight's
 * Pick, a live session timer, the beaten trophy shelf, Greatest Hits
 * count, and RetroAchievements points/recent unlocks when online data
 * is cached. Can also mirror the Guide browser. Themed to match the
 * top screen. Purely a companion: the top screen is fully functional
 * alone, and every failure here is swallowed by the caller.
 */
final class StatsPresentation extends Presentation {
    interface Listener {
        void onTonightsPick();
    }

    private final Handler ui = new Handler(Looper.getMainLooper());
    private LinearLayout statsRoot;
    private LinearLayout guideRoot;
    private WebView guideWeb;
    private TextView guideTitle;
    private TextView sessionLabel;
    private long sessionTs = 0;
    private String sessionTitle = "";
    private Listener listener;
    private JSONObject snapshot;
    private boolean guideMode = false;

    StatsPresentation(Context context, Display display) {
        super(context, display);
    }

    void setListener(Listener l) { listener = l; }

    private int dp(int v) {
        return (int) (v * getContext().getResources()
            .getDisplayMetrics().density + 0.5f);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } catch (Exception ignored) {}
        statsRoot = new LinearLayout(getContext());
        statsRoot.setOrientation(LinearLayout.VERTICAL);
        setContentView(statsRoot);
        if (snapshot != null) renderStats();
    }

    // ---------------- guide mode ----------------
    void showGuide(String title, String url) {
        guideMode = true;
        try {
            if (guideRoot == null) {
                guideRoot = new LinearLayout(getContext());
                guideRoot.setOrientation(LinearLayout.VERTICAL);
                Theme t = Theme.current(getContext());
                guideRoot.setBackgroundColor(t.bg);
                guideTitle = new TextView(getContext());
                guideTitle.setTextColor(t.accent);
                guideTitle.setTextSize(17);
                guideTitle.setTypeface(Typeface.DEFAULT_BOLD);
                guideTitle.setPadding(dp(12), dp(7), dp(12), dp(4));
                guideRoot.addView(guideTitle);
                guideWeb = new WebView(getContext());
                WebSettings ws = guideWeb.getSettings();
                ws.setJavaScriptEnabled(true);
                ws.setDomStorageEnabled(true);
                ws.setBuiltInZoomControls(true);
                ws.setDisplayZoomControls(false);
                guideWeb.setWebViewClient(new WebViewClient());
                guideRoot.addView(guideWeb, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
            }
            guideTitle.setText("📖 Guide — " + title);
            setContentView(guideRoot);
            if (url != null && !url.equals(guideWeb.getUrl())) {
                guideWeb.loadUrl(url);
            }
        } catch (Exception ignored) {}
    }

    void showStats() {
        guideMode = false;
        try {
            if (statsRoot != null) {
                setContentView(statsRoot);
                renderStats();
            }
        } catch (Exception ignored) {}
    }

    // ---------------- stats mode ----------------
    void update(JSONObject snap) {
        snapshot = snap;
        if (!guideMode) renderStats();
    }

    private TextView tv(String text, int sp, int color, boolean bold) {
        TextView t = new TextView(getContext());
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private void renderStats() {
        if (statsRoot == null || snapshot == null) return;
        try {
            JSONObject s = snapshot;
            Theme theme = Theme.from(s.optString("theme", "midnight"),
                s.optInt("accentOverride", 0), s.optInt("bgOverride", 0));
            statsRoot.removeAllViews();
            GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Theme.lighten(theme.bg, 0.10f), theme.bg});
            statsRoot.setBackground(bg);
            statsRoot.setPadding(dp(14), dp(10), dp(14), dp(10));

            // Header: title + RA points chip
            LinearLayout header = new LinearLayout(getContext());
            header.setOrientation(LinearLayout.HORIZONTAL);
            header.setGravity(Gravity.CENTER_VERTICAL);
            TextView title = tv("FIVE AT A TIME", 18, theme.accent, true);
            title.setLetterSpacing(0.08f);
            header.addView(title);
            View spacer = new View(getContext());
            header.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1));
            JSONObject ra = s.optJSONObject("ra");
            if (ra != null && ra.optInt("points", -1) >= 0) {
                TextView chip = tv("🏆 RetroAchievements  "
                    + ra.optInt("points") + " pts", 15, theme.ink, true);
                GradientDrawable chipBg = new GradientDrawable();
                chipBg.setColor(theme.panel);
                chipBg.setCornerRadius(dp(20));
                chipBg.setStroke(dp(1), theme.accent);
                chip.setBackground(chipBg);
                chip.setPadding(dp(10), dp(4), dp(10), dp(4));
                header.addView(chip);
            }
            statsRoot.addView(header);

            ScrollView sv = new ScrollView(getContext());
            LinearLayout body = new LinearLayout(getContext());
            body.setOrientation(LinearLayout.VERTICAL);
            sv.addView(body);
            statsRoot.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

            // Session timer
            JSONObject session = s.optJSONObject("session");
            sessionTs = session == null ? 0 : session.optLong("ts", 0);
            sessionTitle = session == null ? "" : session.optString("title");
            sessionLabel = tv("", 16, theme.accent, true);
            sessionLabel.setPadding(0, dp(6), 0, dp(2));
            body.addView(sessionLabel);
            tickSession();

            // Current five with progress bars
            JSONArray five = s.optJSONArray("five");
            if (five == null || five.length() == 0) {
                TextView hint = tv(s.optString("hint",
                    "Draw your five up top."), 18, theme.dim, false);
                hint.setGravity(Gravity.CENTER);
                hint.setPadding(0, dp(30), 0, dp(30));
                body.addView(hint);
            } else {
                int done = 0;
                for (int i = 0; i < five.length(); i++) {
                    if (five.optJSONObject(i).optBoolean("done")) done++;
                }
                body.addView(tv("CURRENT FIVE — " + done + " of "
                    + five.length() + " done", 14, theme.dim, true));
                for (int i = 0; i < five.length(); i++) {
                    JSONObject g = five.optJSONObject(i);
                    if (g == null) continue;
                    boolean isDone = g.optBoolean("done");
                    boolean tonight = g.optBoolean("tonight");
                    LinearLayout row = new LinearLayout(getContext());
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    GradientDrawable cardBg = new GradientDrawable();
                    cardBg.setColor(theme.panel);
                    cardBg.setCornerRadius(dp(12));
                    cardBg.setStroke(dp(tonight ? 3 : 1),
                        tonight ? theme.accent : theme.cardTrim);
                    row.setBackground(cardBg);
                    row.setPadding(dp(10), dp(6), dp(10), dp(6));
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                    lp.setMargins(0, dp(4), 0, dp(4));
                    row.setLayoutParams(lp);

                    // Cached libretro cover thumb when present.
                    String coverPath = g.optString("coverPath", "");
                    if (!coverPath.isEmpty()) {
                        ImageView thumb = new ImageView(getContext());
                        thumb.setScaleType(ImageView.ScaleType.FIT_CENTER);
                        loadThumb(thumb, coverPath);
                        LinearLayout.LayoutParams tlp =
                            new LinearLayout.LayoutParams(dp(44), dp(56));
                        tlp.setMargins(0, 0, dp(10), 0);
                        row.addView(thumb, tlp);
                    }
                    LinearLayout texts = new LinearLayout(getContext());
                    texts.setOrientation(LinearLayout.VERTICAL);
                    String head = (isDone ? "✓ " : tonight ? "🌙 " : "• ")
                        + g.optString("title")
                        + "   (" + g.optString("console") + ")"
                        + (tonight ? "   TONIGHT'S PICK" : "");
                    TextView headTv = tv(head, 17,
                        tonight ? theme.accent : theme.ink, true);
                    headTv.setSingleLine(true);
                    headTv.setEllipsize(
                        android.text.TextUtils.TruncateAt.END);
                    texts.addView(headTv);
                    String sub = g.optString("progressText");
                    int raTotal = g.optInt("raTotal", 0);
                    if (raTotal > 0) {
                        sub += "   ·   🏆 " + g.optInt("raEarned")
                            + "/" + raTotal + " achievements";
                    }
                    texts.addView(tv(sub, 13, theme.dim, false));
                    ProgressBar bar = new ProgressBar(getContext(), null,
                        android.R.attr.progressBarStyleHorizontal);
                    bar.setMax(100);
                    bar.setProgress((int) Math.round(
                        g.optDouble("progress01", 0) * 100));
                    texts.addView(bar, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(10)));
                    row.addView(texts, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                    body.addView(row);
                }
            }

            // Tonight's pick button (bottom-screen touch)
            Button pick = new Button(getContext());
            pick.setText("🎲  Tonight's Pick");
            pick.setTextSize(15);
            pick.setMinWidth(0);
            pick.setMinimumWidth(0);
            pick.setMinHeight(dp(42));
            pick.setTextColor(android.graphics.Color.rgb(20, 16, 4));
            pick.setTypeface(Typeface.DEFAULT_BOLD);
            pick.setAllCaps(false);
            GradientDrawable pickBg = new GradientDrawable();
            pickBg.setColor(theme.accent);
            pickBg.setCornerRadius(dp(24));
            pick.setBackground(pickBg);
            pick.setPadding(dp(16), dp(8), dp(16), dp(8));
            pick.setOnClickListener(v -> {
                if (listener != null) listener.onTonightsPick();
            });
            LinearLayout pickRow = new LinearLayout(getContext());
            pickRow.setGravity(Gravity.CENTER);
            pickRow.setPadding(0, dp(10), 0, dp(4));
            pickRow.addView(pick);
            body.addView(pickRow);
            String tonightTitle = s.optString("tonightTitle", "");
            if (!tonightTitle.isEmpty()) {
                TextView tt = tv("Tonight: " + tonightTitle, 15,
                    theme.accent, true);
                tt.setGravity(Gravity.CENTER);
                body.addView(tt);
            }

            // Greatest Hits + streak + sets
            StringBuilder meta = new StringBuilder();
            meta.append("★ Greatest Hits: ").append(s.optInt("ghCount"))
                .append("/").append(s.optInt("ghSlots")).append(" slots");
            if (s.optInt("streak") > 0) {
                meta.append("   ·   🔥 ").append(s.optInt("streak"))
                    .append("-day streak");
            }
            if (s.optInt("setsCompleted") > 0) {
                meta.append("   ·   Sets completed: ")
                    .append(s.optInt("setsCompleted"));
            }
            if (s.optInt("libraryCount") > 0) {
                meta.append("\n").append(s.optInt("libraryCount"))
                    .append(" games · ").append(s.optInt("finishedCount"))
                    .append(" finished");
            }
            TextView metaTv = tv(meta.toString(), 14, theme.dim, false);
            metaTv.setGravity(Gravity.CENTER);
            metaTv.setPadding(0, dp(8), 0, dp(4));
            body.addView(metaTv);

            // RA recent unlocks
            if (ra != null) {
                JSONArray recent = ra.optJSONArray("recent");
                if (recent != null && recent.length() > 0) {
                    body.addView(tv("RECENT UNLOCKS", 14, theme.dim, true));
                    for (int i = 0; i < Math.min(recent.length(), 5); i++) {
                        body.addView(tv("🏆 " + recent.optString(i),
                            14, theme.ink, false));
                    }
                }
            }

            // Trophy shelf
            JSONArray trophies = s.optJSONArray("trophies");
            if (trophies != null && trophies.length() > 0) {
                body.addView(tv("🏆 TROPHY SHELF", 14, theme.dim, true));
                HorizontalScrollView thsv = new HorizontalScrollView(getContext());
                LinearLayout trow = new LinearLayout(getContext());
                trow.setOrientation(LinearLayout.HORIZONTAL);
                for (int i = 0; i < trophies.length(); i++) {
                    JSONObject to = trophies.optJSONObject(i);
                    String tTitle = to != null ? to.optString("title")
                        : trophies.optString(i);
                    String tCover = to != null
                        ? to.optString("coverPath", "") : "";
                    LinearLayout cell = new LinearLayout(getContext());
                    cell.setOrientation(LinearLayout.VERTICAL);
                    cell.setGravity(Gravity.CENTER_HORIZONTAL);
                    if (!tCover.isEmpty()) {
                        ImageView thumb = new ImageView(getContext());
                        thumb.setScaleType(ImageView.ScaleType.FIT_CENTER);
                        loadThumb(thumb, tCover);
                        cell.addView(thumb, new LinearLayout.LayoutParams(
                            dp(56), dp(72)));
                    }
                    TextView tt = tv("🏆 " + tTitle, 12, theme.ink, false);
                    tt.setGravity(Gravity.CENTER);
                    tt.setMaxLines(2);
                    tt.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    cell.addView(tt, new LinearLayout.LayoutParams(dp(84),
                        ViewGroup.LayoutParams.WRAP_CONTENT));
                    LinearLayout.LayoutParams clp =
                        new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
                    clp.setMargins(dp(4), dp(4), dp(4), dp(4));
                    trow.addView(cell, clp);
                }
                thsv.addView(trow);
                body.addView(thsv);
            }
        } catch (Exception ignored) {}
    }

    private void loadThumb(ImageView target, String path) {
        new Thread(() -> {
            try {
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(path, bounds);
                int sample = 1;
                while (bounds.outWidth / sample > 320
                        || bounds.outHeight / sample > 320) sample *= 2;
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inSampleSize = sample;
                Bitmap bmp = BitmapFactory.decodeFile(path, opts);
                if (bmp != null) ui.post(() -> target.setImageBitmap(bmp));
            } catch (Exception ignored) {}
        }).start();
    }

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            tickSession();
            if (sessionTs > 0) ui.postDelayed(this, 1000);
        }
    };

    private void tickSession() {
        ui.removeCallbacks(ticker);
        if (sessionLabel == null) return;
        if (sessionTs <= 0) {
            sessionLabel.setText("");
            sessionLabel.setVisibility(View.GONE);
            return;
        }
        long elapsed = Math.max(0, System.currentTimeMillis() - sessionTs);
        long mins = elapsed / 60000;
        long secs = (elapsed / 1000) % 60;
        sessionLabel.setVisibility(View.VISIBLE);
        sessionLabel.setText("⏱ Now playing: " + sessionTitle + " — "
            + (mins >= 60 ? (mins / 60) + "h " + (mins % 60) + "m"
                          : mins + "m " + secs + "s"));
        ui.postDelayed(ticker, 1000);
    }

    @Override
    public void dismiss() {
        ui.removeCallbacks(ticker);
        try {
            if (guideWeb != null) guideWeb.destroy();
        } catch (Exception ignored) {}
        super.dismiss();
    }
}
