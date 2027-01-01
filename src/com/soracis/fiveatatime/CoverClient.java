package com.soracis.fiveatatime;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Libretro thumbnail boxart (the public, no-account/no-key source
 * RetroArch uses): https://thumbnails.libretro.com/<System>/Named_Boxarts/
 *
 * Listings are the server's HTML index; hrefs are used verbatim for image
 * URLs (they are already percent-encoded — libretro writes e.g. "&" as
 * "_" in filenames, so constructing names ourselves would miss).
 * Matching normalizes No-Intro/Redump naming (region/disc/language tags,
 * punctuation, articles) and prefers USA, then World/Europe.
 *
 * Network methods here are ONLY called by MainActivity when the Online
 * toggle is on. ScreenScraper is deliberately not used (Steven chose the
 * simpler source; no login fields anywhere).
 */
final class CoverClient {
    private CoverClient() {}

    static final String BASE = "https://thumbnails.libretro.com/";
    private static final String UA = "FiveAtATime/1.4 (Android; boxart)";

    static final class Entry {
        final String href; // verbatim from listing (percent-encoded)
        final String name; // decoded filename, e.g. "Killzone - Liberation (USA).png"
        Entry(String href, String name) { this.href = href; this.name = name; }
    }

    /** App console -> libretro thumbnail directory name(s), best first.
     *  Verified against the live root index 2026-12-31 (129 systems).
     *  Switch has no libretro thumbnail directory -> no covers. */
    private static final Map<String, String[]> SYSTEM_DIRS = new HashMap<>();
    static {
        SYSTEM_DIRS.put("PS2", new String[]{"Sony - PlayStation 2"});
        SYSTEM_DIRS.put("PS1", new String[]{"Sony - PlayStation"});
        SYSTEM_DIRS.put("PSP", new String[]{"Sony - PlayStation Portable"});
        SYSTEM_DIRS.put("PS Vita", new String[]{"Sony - PlayStation Vita"});
        SYSTEM_DIRS.put("GameCube", new String[]{"Nintendo - GameCube"});
        SYSTEM_DIRS.put("Wii", new String[]{"Nintendo - Wii"});
        SYSTEM_DIRS.put("N64", new String[]{"Nintendo - Nintendo 64"});
        SYSTEM_DIRS.put("SNES", new String[]{
            "Nintendo - Super Nintendo Entertainment System"});
        SYSTEM_DIRS.put("NES", new String[]{
            "Nintendo - Nintendo Entertainment System"});
        SYSTEM_DIRS.put("GBA", new String[]{"Nintendo - Game Boy Advance"});
        SYSTEM_DIRS.put("GBC", new String[]{"Nintendo - Game Boy Color"});
        SYSTEM_DIRS.put("GB", new String[]{"Nintendo - Game Boy"});
        SYSTEM_DIRS.put("DS", new String[]{"Nintendo - Nintendo DS",
            "Nintendo - Nintendo DSi"});
        SYSTEM_DIRS.put("3DS", new String[]{"Nintendo - Nintendo 3DS",
            "Nintendo - Nintendo 3DS (Digital)"});
        SYSTEM_DIRS.put("Dreamcast", new String[]{"Sega - Dreamcast"});
        SYSTEM_DIRS.put("Saturn", new String[]{"Sega - Saturn"});
        SYSTEM_DIRS.put("Genesis", new String[]{"Sega - Mega Drive - Genesis"});
        SYSTEM_DIRS.put("Sega CD", new String[]{"Sega - Mega-CD - Sega CD"});
        SYSTEM_DIRS.put("TurboGrafx", new String[]{
            "NEC - PC Engine - TurboGrafx 16",
            "NEC - PC Engine CD - TurboGrafx-CD"});
        SYSTEM_DIRS.put("Arcade", new String[]{"MAME", "FBNeo - Arcade Games"});
    }

    static String[] dirsFor(String console) {
        if (console == null) return new String[0];
        String[] d = SYSTEM_DIRS.get(console);
        return d == null ? new String[0] : d;
    }

    // ---------------- matching (pure, unit-testable) ----------------

    /**
     * Normalize a ROM or boxart title for comparison: strip extension and
     * (region)/(disc)/[tag] groups, fold accents/case/punctuation, drop
     * articles and "and" (libretro writes "&" as "_", so "Lilo & Stitch"
     * must match "Lilo _ Stitch"), fold versus->vs.
     */
    static String normalizeTitle(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        s = s.replaceAll("(?i)\\.(png|jpg|jpeg)$", "");
        // "Game, The" -> "The Game" before tags/punctuation go away.
        s = s.replaceAll("(?i),\\s*(the|a|an)\\s*(?=\\(|\\[|$)", " $1 ");
        s = s.replaceAll("\\([^)]*\\)", " ");
        s = s.replaceAll("\\[[^]]*\\]", " ");
        s = Normalizer.normalize(s, Normalizer.Form.NFKD)
            .replaceAll("\\p{M}+", "");
        s = s.toLowerCase(Locale.US).replace("&", " and ");
        s = s.replaceAll("[^a-z0-9]+", " ");
        StringBuilder out = new StringBuilder();
        for (String tok : s.split("\\s+")) {
            if (tok.isEmpty()) continue;
            if (tok.equals("the") || tok.equals("a") || tok.equals("an")
                    || tok.equals("and")) continue;
            // Libretro/No-Intro appends these ("Pokemon - Emerald
            // Version"); ROM names often omit them.
            if (tok.equals("version") || tok.equals("edition")) continue;
            if (tok.equals("versus")) tok = "vs";
            if (out.length() > 0) out.append(' ');
            out.append(tok);
        }
        return out.toString();
    }

    private static int regionBonus(String fileName) {
        String n = fileName;
        if (n.contains("(USA")) return 10;
        if (n.contains("(World")) return 7;
        if (n.contains("(Europe")) return 5;
        if (n.contains("(Japan")) return 1;
        return 0;
    }

    private static double score(String normTitle, Entry e) {
        String normName = normalizeTitle(e.name);
        if (normName.isEmpty() || normTitle.isEmpty()) return -1;
        double base;
        if (normName.equals(normTitle)) {
            base = 100;
        } else if (normName.replace(" ", "")
                .equals(normTitle.replace(" ", ""))) {
            base = 95; // "KillZone Liberation" vs "Killzone - Liberation"
        } else {
            Set<String> a = new HashSet<>();
            for (String t : normTitle.split(" ")) a.add(t);
            Set<String> b = new HashSet<>();
            for (String t : normName.split(" ")) b.add(t);
            Set<String> inter = new HashSet<>(a);
            inter.retainAll(b);
            Set<String> union = new HashSet<>(a);
            union.addAll(b);
            double jaccard = union.isEmpty() ? 0
                : (double) inter.size() / union.size();
            double lev = levenshteinRatio(normTitle, normName);
            base = Math.max(jaccard * 80, lev > 0.88 ? lev * 85 : 0);
        }
        double s = base + regionBonus(e.name);
        String lower = e.name.toLowerCase(Locale.US);
        if (lower.contains("(demo") || lower.contains("(proto")
                || lower.contains("(beta") || lower.contains("(sample")) {
            s -= 40;
        }
        // Prefer the plain release over re-release variants on ties
        // (e.g. "Konami Krazy Racers (USA)" over "... (USA) (Virtual Console)").
        if (lower.contains("(virtual console") || lower.contains("(greatest hits")
                || lower.contains("(platinum") || lower.contains("(classics")) {
            s -= 3;
        }
        // Multi-disc: prefer Disc 1.
        Matcher disc = Pattern.compile("(?i)\\(disc\\s*(\\d+)").matcher(e.name);
        if (disc.find() && !"1".equals(disc.group(1))) s -= 2;
        // Shorter filename wins remaining ties (fewer extra tags).
        s -= Math.min(2.0, e.name.length() / 200.0);
        return s;
    }

    /** Best boxart entry for a title, or null below the confidence bar. */
    static Entry bestMatch(String title, List<Entry> entries) {
        String norm = normalizeTitle(title);
        if (norm.isEmpty() || entries == null) return null;
        Entry best = null;
        double bestScore = 0;
        for (Entry e : entries) {
            double s = score(norm, e);
            if (s > bestScore) { bestScore = s; best = e; }
        }
        // Exact/compact matches land >=95; strong fuzzy >=75 with region.
        return bestScore >= 75 ? best : null;
    }

    private static double levenshteinRatio(String a, String b) {
        int n = a.length(), m = b.length();
        if (n == 0 || m == 0) return 0;
        int[] prev = new int[m + 1];
        int[] cur = new int[m + 1];
        for (int j = 0; j <= m; j++) prev[j] = j;
        for (int i = 1; i <= n; i++) {
            cur[0] = i;
            for (int j = 1; j <= m; j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1),
                    prev[j - 1] + cost);
            }
            int[] tmp = prev; prev = cur; cur = tmp;
        }
        return 1.0 - (double) prev[m] / Math.max(n, m);
    }

    // ---------------- listing parse + network ----------------

    private static final Pattern HREF_PNG =
        Pattern.compile("href=\"([^\"]+\\.png)\"", Pattern.CASE_INSENSITIVE);

    static List<Entry> parseListing(String html) {
        List<Entry> out = new ArrayList<>();
        if (html == null) return out;
        Matcher m = HREF_PNG.matcher(html);
        while (m.find()) {
            String href = m.group(1);
            String name;
            try {
                name = URLDecoder.decode(href, "UTF-8");
            } catch (Exception e) {
                name = href;
            }
            out.add(new Entry(href, name));
        }
        return out;
    }

    static String encodeSegment(String segment) {
        try {
            return URLEncoder.encode(segment, "UTF-8")
                .replace("+", "%20").replace("%7E", "~");
        } catch (Exception e) {
            return segment.replace(" ", "%20");
        }
    }

    static String listingUrl(String systemDir) {
        return BASE + encodeSegment(systemDir) + "/Named_Boxarts/";
    }

    static String imageUrl(String systemDir, Entry e) {
        // href verbatim: already percent-encoded by the server index.
        return listingUrl(systemDir) + e.href;
    }

    private static byte[] httpGet(String url) throws Exception {
        HttpURLConnection conn =
            (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setRequestProperty("User-Agent", UA);
        conn.setInstanceFollowRedirects(true);
        try {
            int code = conn.getResponseCode();
            if (code != 200) throw new Exception("HTTP " + code + " for " + url);
            try (InputStream in = conn.getInputStream();
                 ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buf = new byte[16384];
                int r;
                while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
                return out.toByteArray();
            }
        } finally {
            conn.disconnect();
        }
    }

    static List<Entry> fetchListing(String systemDir) throws Exception {
        byte[] data = httpGet(listingUrl(systemDir));
        return parseListing(new String(data, StandardCharsets.UTF_8));
    }

    static byte[] fetchImage(String systemDir, Entry e) throws Exception {
        return httpGet(imageUrl(systemDir, e));
    }
}
