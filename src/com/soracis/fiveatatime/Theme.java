package com.soracis.fiveatatime;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;

import org.json.JSONObject;

/**
 * Bookshelf themes. The shelf/box look never changes — themes recolor the
 * room around it: background, shelf wood, card trim, accent/focus glow,
 * text. Default is "Midnight Arcade", the dark shelf from Steven's mockup.
 * Accent/background swatch overrides layer on top of any theme.
 * Choice persists in the main state JSON (SharedPreferences), so it
 * survives updates and old-state migration untouched.
 */
final class Theme {
    final String id;
    final String name;
    int bg;
    int panel;
    int ink;
    int dim;
    int accent;
    int shelf;      // shelf plank wood (top edge)
    int shelfDark;  // shelf plank wood (bottom edge)
    int cardTrim;   // unfocused card border

    private Theme(String id, String name, int bg, int panel, int ink, int dim,
                  int accent, int shelf, int shelfDark, int cardTrim) {
        this.id = id; this.name = name; this.bg = bg; this.panel = panel;
        this.ink = ink; this.dim = dim; this.accent = accent;
        this.shelf = shelf; this.shelfDark = shelfDark; this.cardTrim = cardTrim;
    }

    static final Theme[] ALL = {
        // DEFAULT (Steven): dark goldish-brown wood + gold accents,
        // near-black background, cream/gold text — the mockup look.
        new Theme("midnight", "Midnight Shelf",
            Color.rgb(14, 11, 8), Color.rgb(34, 26, 18),
            Color.rgb(248, 240, 222), Color.rgb(192, 172, 142),
            Color.rgb(255, 190, 0),
            Color.rgb(150, 92, 40), Color.rgb(84, 50, 22),
            Color.rgb(122, 92, 52)),
        new Theme("light", "White Shelf",
            Color.rgb(245, 242, 235), Color.rgb(255, 252, 246),
            Color.rgb(35, 28, 20), Color.rgb(110, 95, 75),
            Color.rgb(217, 119, 6),
            Color.rgb(212, 172, 112), Color.rgb(160, 115, 65),
            Color.rgb(190, 165, 130)),
        // "system" is a selector, not a palette: resolved at runtime to
        // Midnight Shelf (system dark) or White Shelf (system light).
        new Theme("system", "Follow System",
            Color.rgb(14, 11, 8), Color.rgb(34, 26, 18),
            Color.rgb(248, 240, 222), Color.rgb(192, 172, 142),
            Color.rgb(255, 190, 0),
            Color.rgb(150, 92, 40), Color.rgb(84, 50, 22),
            Color.rgb(122, 92, 52)),
        new Theme("neon", "Neon Arcade",
            Color.rgb(8, 4, 24), Color.rgb(24, 10, 44),
            Color.rgb(245, 240, 255), Color.rgb(175, 160, 220),
            Color.rgb(255, 45, 170),
            Color.rgb(70, 30, 110), Color.rgb(38, 14, 66),
            Color.rgb(0, 220, 255)),
        new Theme("wood", "Warm Library",
            Color.rgb(24, 16, 10), Color.rgb(44, 30, 18),
            Color.rgb(250, 240, 222), Color.rgb(205, 180, 145),
            Color.rgb(255, 170, 60),
            Color.rgb(170, 110, 55), Color.rgb(110, 68, 30),
            Color.rgb(140, 100, 60)),
        new Theme("minimal", "Clean Minimal",
            Color.rgb(16, 17, 20), Color.rgb(32, 34, 40),
            Color.rgb(245, 246, 248), Color.rgb(160, 165, 175),
            Color.rgb(90, 200, 255),
            Color.rgb(80, 84, 92), Color.rgb(48, 50, 56),
            Color.rgb(90, 95, 105)),
        new Theme("crt", "CRT Green",
            Color.rgb(4, 14, 6), Color.rgb(10, 30, 14),
            Color.rgb(205, 255, 215), Color.rgb(120, 200, 140),
            Color.rgb(80, 255, 120),
            Color.rgb(40, 90, 45), Color.rgb(20, 52, 26),
            Color.rgb(45, 130, 65)),
    };

    /** Preset accent swatches (name, color). */
    static final Object[][] ACCENT_SWATCHES = {
        {"Gold", Color.rgb(255, 190, 0)},
        {"Neon pink", Color.rgb(255, 45, 170)},
        {"Cyan", Color.rgb(0, 220, 255)},
        {"Lime", Color.rgb(140, 255, 60)},
        {"Orange", Color.rgb(255, 120, 40)},
        {"Violet", Color.rgb(160, 100, 255)},
        {"Red", Color.rgb(255, 70, 70)},
        {"White", Color.rgb(245, 245, 250)},
    };

    /** Preset background swatches (name, color). Dark options are OLED-friendly; light options
     *  auto-flip text dark so focus/text stay readable. */
    static final Object[][] BG_SWATCHES = {
        {"Midnight", Color.rgb(10, 10, 18)},
        {"Deep purple", Color.rgb(16, 8, 34)},
        {"Forest", Color.rgb(6, 20, 12)},
        {"Warm brown", Color.rgb(26, 17, 10)},
        {"Slate", Color.rgb(20, 24, 30)},
        {"Wine", Color.rgb(28, 8, 16)},
        {"True black", Color.rgb(0, 0, 0)},
        {"Navy", Color.rgb(6, 14, 34)},
        {"Cream", Color.rgb(245, 242, 235)},
        {"White", Color.rgb(255, 255, 255)},
        {"Pale wood", Color.rgb(238, 224, 200)},
    };

    static Theme byId(String id) {
        for (Theme t : ALL) if (t.id.equals(id)) return t;
        return ALL[0];
    }

    /** Fresh copy of the saved theme with swatch overrides applied. */
    static Theme current(Context ctx) {
        String id = "midnight";
        int accentOverride = 0;
        int bgOverride = 0;
        try {
            SharedPreferences prefs =
                ctx.getSharedPreferences("fiveatatime", Context.MODE_PRIVATE);
            String raw = prefs.getString("state", null);
            if (raw != null) {
                JSONObject s = new JSONObject(raw);
                id = s.optString("theme", "midnight");
                accentOverride = s.optInt("accentOverride", 0);
                bgOverride = s.optInt("bgOverride", 0);
            }
        } catch (Exception ignored) {}
        return from(id, accentOverride, bgOverride, isSystemNight(ctx));
    }

    static boolean isSystemNight(Context ctx) {
        int mode = ctx.getResources().getConfiguration().uiMode
            & Configuration.UI_MODE_NIGHT_MASK;
        return mode != Configuration.UI_MODE_NIGHT_NO;
    }

    static Theme from(String id, int accentOverride, int bgOverride) {
        return from(id, accentOverride, bgOverride, true);
    }

    static Theme from(String id, int accentOverride, int bgOverride,
                      boolean systemNight) {
        if ("system".equals(id)) id = systemNight ? "midnight" : "light";
        Theme base = byId(id);
        Theme t = new Theme(base.id, base.name, base.bg, base.panel, base.ink,
            base.dim, base.accent, base.shelf, base.shelfDark, base.cardTrim);
        if (accentOverride != 0) t.accent = accentOverride;
        if (bgOverride != 0) {
            t.bg = bgOverride;
            double lum = (0.299 * Color.red(bgOverride)
                + 0.587 * Color.green(bgOverride)
                + 0.114 * Color.blue(bgOverride)) / 255.0;
            if (lum > 0.55) { // light background: dark text, light panel
                t.panel = lighten(bgOverride, 0.35f);
                t.ink = Color.rgb(35, 28, 20);
                t.dim = Color.rgb(110, 95, 75);
                t.cardTrim = darken(bgOverride, 0.25f);
            } else {
                t.panel = lighten(bgOverride, 0.16f);
            }
        }
        return t;
    }

    static int lighten(int color, float amount) {
        return Color.rgb(
            clamp(Color.red(color) + (int) ((255 - Color.red(color)) * amount)),
            clamp(Color.green(color) + (int) ((255 - Color.green(color)) * amount)),
            clamp(Color.blue(color) + (int) ((255 - Color.blue(color)) * amount)));
    }

    static int darken(int color, float amount) {
        return Color.rgb(
            clamp((int) (Color.red(color) * (1f - amount))),
            clamp((int) (Color.green(color) * (1f - amount))),
            clamp((int) (Color.blue(color) * (1f - amount))));
    }

    private static int clamp(int v) {
        return Math.max(0, Math.min(255, v));
    }
}
