package com.soracis.fiveatatime;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Full-screen per-console emulator picker (v1.1).
 *
 * v1.0 used a cramped name-only AlertDialog; Steven reported there were
 * "not enough options to be able to select a certain app" on PS2 and other
 * consoles. This picker lists EVERY launchable app on the device (MAIN +
 * LAUNCHER query, with matching <queries> in the manifest so Android 11+
 * package visibility returns the full set), with icons, package names,
 * search, a visible app count, and suggested emulators pinned to the top.
 * Any app can be pinned for any console.
 */
public class AppPickerActivity extends Activity {
    // Bookshelf theme colors, resolved in onCreate (incl. Follow System).
    private int BG;
    private int PANEL;
    private int INK;
    private int DIM;
    private int GOLD;
    private static final int GREEN = Color.rgb(110, 230, 130);

    private String console;
    private String currentPkg;
    private List<ResolveInfo> apps = new ArrayList<>();
    private LinearLayout list;
    private TextView countLabel;

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Theme theme = Theme.current(this);
        BG = theme.bg; PANEL = theme.panel; INK = theme.ink;
        DIM = theme.dim; GOLD = theme.accent;
        console = getIntent().getStringExtra("console");
        if (console == null) console = "";
        currentPkg = getIntent().getStringExtra("currentPkg");

        // Full launchable set. Manifest <queries> declares MAIN/LAUNCHER
        // (and VIEW */*) so package visibility does not filter this down.
        Intent query = new Intent(Intent.ACTION_MAIN);
        query.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> found = getPackageManager()
            .queryIntentActivities(query, 0);
        Set<String> seen = new HashSet<>();
        for (ResolveInfo app : found) {
            String pkg = app.activityInfo.packageName;
            if (getPackageName().equals(pkg)) continue;
            if (seen.add(pkg)) apps.add(app);
        }
        final Set<String> suggested = new HashSet<>();
        Collections.addAll(suggested, Catalog.emulatorCandidates(console));
        Collections.sort(apps, (a, b) -> {
            boolean sa = suggested.contains(a.activityInfo.packageName);
            boolean sb = suggested.contains(b.activityInfo.packageName);
            if (sa != sb) return sa ? -1 : 1;
            return label(a).compareToIgnoreCase(label(b));
        });

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(12), dp(10), dp(12), dp(10));

        TextView title = new TextView(this);
        title.setText("Pick the " + console + " emulator");
        title.setTextColor(INK);
        title.setTextSize(20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("Every app on this device is listed — suggested "
            + console + " emulators first. Tap one to pin it for "
            + console + " games.");
        sub.setTextColor(DIM);
        sub.setTextSize(14);
        root.addView(sub);

        countLabel = new TextView(this);
        countLabel.setTextColor(GOLD);
        countLabel.setTextSize(14);
        countLabel.setPadding(0, dp(6), 0, dp(6));
        root.addView(countLabel);

        EditText search = new EditText(this);
        search.setHint("Search apps… (try: nether, aether, retro)");
        search.setTextColor(INK);
        search.setHintTextColor(DIM);
        search.setSingleLine(true);
        root.addView(search, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Button auto = new Button(this);
        auto.setText("Use automatic (first known " + console + " emulator found)");
        auto.setTextSize(14);
        auto.setMinWidth(0);
        auto.setMinimumWidth(0);
        auto.setFocusable(true);
        auto.setOnClickListener(v -> finishWith("auto"));
        LinearLayout.LayoutParams autoLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        autoLp.setMargins(0, dp(8), 0, dp(8));
        root.addView(auto, autoLp);

        ScrollView sv = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                rebuild(s.toString());
            }
            public void afterTextChanged(Editable s) {}
        });
        rebuild("");
        setContentView(root);
    }

    private String label(ResolveInfo app) {
        CharSequence l = app.loadLabel(getPackageManager());
        return l == null ? app.activityInfo.packageName : l.toString();
    }

    private void rebuild(String query) {
        list.removeAllViews();
        String q = query.toLowerCase(Locale.US).trim();
        Set<String> suggested = new HashSet<>();
        Collections.addAll(suggested, Catalog.emulatorCandidates(console));
        int shown = 0;
        boolean suggestedHeaderDone = false;
        boolean allHeaderDone = false;
        for (ResolveInfo app : apps) {
            String pkg = app.activityInfo.packageName;
            String name = label(app);
            if (!q.isEmpty() && !name.toLowerCase(Locale.US).contains(q)
                    && !pkg.toLowerCase(Locale.US).contains(q)) continue;
            boolean isSuggested = suggested.contains(pkg);
            if (isSuggested && !suggestedHeaderDone) {
                list.addView(header("★ Suggested for " + console));
                suggestedHeaderDone = true;
            }
            if (!isSuggested && !allHeaderDone) {
                list.addView(header("All apps"));
                allHeaderDone = true;
            }
            list.addView(row(app, name, pkg, isSuggested));
            shown++;
        }
        countLabel.setText(shown + " of " + apps.size() + " apps"
            + (currentPkg == null || "auto".equals(currentPkg)
                ? "  ·  currently: automatic"
                : "  ·  currently pinned: " + currentPkg));
        if (shown == 0) {
            TextView none = new TextView(this);
            none.setText("No apps match \"" + query + "\". Clear the search to see all "
                + apps.size() + " apps.");
            none.setTextColor(DIM);
            none.setTextSize(15);
            none.setPadding(0, dp(12), 0, dp(12));
            list.addView(none);
        }
    }

    private TextView header(String text) {
        TextView h = new TextView(this);
        h.setText(text);
        h.setTextColor(GOLD);
        h.setTextSize(15);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setPadding(0, dp(12), 0, dp(4));
        return h;
    }

    private View row(ResolveInfo app, String name, String pkg, boolean isSuggested) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundColor(PANEL);
        row.setPadding(dp(9), dp(5), dp(9), dp(5));
        row.setFocusable(true);
        row.setClickable(true);
        row.setOnFocusChangeListener((v, focused) -> {
            v.setBackgroundColor(focused ? Theme.lighten(PANEL, 0.18f) : PANEL);
            v.setScaleX(focused ? 1.01f : 1f);
            v.setScaleY(focused ? 1.01f : 1f);
        });
        boolean pinned = pkg.equals(currentPkg);
        row.setOnClickListener(v -> finishWith(pkg));

        ImageView icon = new ImageView(this);
        try {
            Drawable d = app.loadIcon(getPackageManager());
            icon.setImageDrawable(d);
        } catch (Exception ignored) {}
        row.addView(icon, new LinearLayout.LayoutParams(dp(36), dp(36)));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(dp(9), 0, 0, 0);
        TextView nameView = new TextView(this);
        nameView.setText((isSuggested ? "★ " : "") + name
            + (pinned ? "   ✓ pinned" : ""));
        nameView.setTextColor(pinned ? GREEN : INK);
        nameView.setTextSize(15);
        nameView.setSingleLine(true);
        nameView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(nameView);
        TextView pkgView = new TextView(this);
        pkgView.setText(pkg);
        pkgView.setTextColor(DIM);
        pkgView.setTextSize(11);
        pkgView.setSingleLine(true);
        pkgView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(pkgView);
        row.addView(texts, new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
        lp.setMargins(0, dp(3), 0, dp(3));
        row.setLayoutParams(lp);
        return row;
    }

    private void finishWith(String pkg) {
        Intent result = new Intent();
        result.putExtra("console", console);
        result.putExtra("package", pkg);
        setResult(RESULT_OK, result);
        finish();
    }
}
