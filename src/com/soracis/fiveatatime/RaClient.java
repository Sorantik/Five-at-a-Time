package com.soracis.fiveatatime;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * RetroAchievements Web API client (read-only).
 *
 * Endpoints (https://retroachievements.org/API/):
 *   API_GetUserSummary.php            z=user y=key u=user g=5 a=5
 *   API_GetUserRecentAchievements.php z=user y=key u=user m=minutes
 *   API_GetGameList.php               z=user y=key i=consoleId f=1 h=0
 *   API_GetUserProgress.php           z=user y=key u=user i=id,id,...
 *
 * The web API key is passed in by the caller, sent only to
 * retroachievements.org over HTTPS, and NEVER logged or included in
 * error messages. Callers gate every call behind the Online toggle.
 * Matching local games to RA games is by normalized title within the
 * mapped console — best-effort, no ROM hashing.
 */
final class RaClient {
    private RaClient() {}

    /** Our console labels -> RetroAchievements console IDs.
     *  (rcheevos rc_consoles.h values; Switch/Vita/3DS have no RA sets.) */
    static final Map<String, Integer> CONSOLE_IDS = new HashMap<>();
    static {
        CONSOLE_IDS.put("Genesis", 1);
        CONSOLE_IDS.put("N64", 2);
        CONSOLE_IDS.put("SNES", 3);
        CONSOLE_IDS.put("GB", 4);
        CONSOLE_IDS.put("GBA", 5);
        CONSOLE_IDS.put("GBC", 6);
        CONSOLE_IDS.put("NES", 7);
        CONSOLE_IDS.put("TurboGrafx", 8);
        CONSOLE_IDS.put("Sega CD", 9);
        CONSOLE_IDS.put("PS1", 12);
        CONSOLE_IDS.put("GameCube", 16);
        CONSOLE_IDS.put("DS", 18);
        CONSOLE_IDS.put("Wii", 19);
        CONSOLE_IDS.put("PS2", 21);
        CONSOLE_IDS.put("Arcade", 27);
        CONSOLE_IDS.put("Saturn", 39);
        CONSOLE_IDS.put("Dreamcast", 40);
        CONSOLE_IDS.put("PSP", 41);
    }

    static final class RaException extends Exception {
        RaException(String msg) { super(msg); }
    }

    private static String get(String endpoint, String user, String key,
                              String extraQuery) throws RaException {
        HttpURLConnection conn = null;
        try {
            String url = "https://retroachievements.org/API/" + endpoint
                + "?z=" + URLEncoder.encode(user, "UTF-8")
                + "&y=" + URLEncoder.encode(key, "UTF-8")
                + (extraQuery == null ? "" : extraQuery);
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(20000);
            conn.setRequestProperty("User-Agent", "FiveAtATime/1.2 (Android)");
            int code = conn.getResponseCode();
            if (code == 401 || code == 403) {
                throw new RaException("RetroAchievements rejected the "
                    + "username/API key (HTTP " + code + "). Check Setup → "
                    + "Online: username + web API key from your RA profile "
                    + "→ Keys.");
            }
            if (code != 200) {
                throw new RaException("RetroAchievements answered HTTP "
                    + code + " — try Refresh again in a bit.");
            }
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(
                    conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
            }
            String body = sb.toString().trim();
            if (body.isEmpty() || body.startsWith("<")) {
                throw new RaException("RetroAchievements sent back "
                    + "something unexpected — check the username/key, "
                    + "then Refresh.");
            }
            return body;
        } catch (RaException e) {
            throw e;
        } catch (Exception e) {
            throw new RaException("Couldn't reach RetroAchievements ("
                + e.getClass().getSimpleName() + "). Offline, or the site "
                + "is down — cached data still shows.");
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** Points/rank summary. Fields vary; caller reads defensively. */
    static JSONObject userSummary(String user, String key) throws RaException {
        try {
            return new JSONObject(get("API_GetUserSummary.php", user, key,
                "&u=" + URLEncoder.encode(user, "UTF-8") + "&g=5&a=5"));
        } catch (RaException e) {
            throw e;
        } catch (Exception e) {
            throw new RaException("Couldn't read the RA summary response.");
        }
    }

    /** Achievements earned in the last {@code minutes}. */
    static JSONArray recentAchievements(String user, String key, int minutes)
            throws RaException {
        try {
            return new JSONArray(get("API_GetUserRecentAchievements.php",
                user, key,
                "&u=" + URLEncoder.encode(user, "UTF-8") + "&m=" + minutes));
        } catch (RaException e) {
            throw e;
        } catch (Exception e) {
            throw new RaException("Couldn't read recent RA unlocks.");
        }
    }

    /** Games WITH achievement sets for one console (titles + IDs). */
    static JSONArray gameList(String user, String key, int consoleId)
            throws RaException {
        try {
            return new JSONArray(get("API_GetGameList.php", user, key,
                "&i=" + consoleId + "&f=1&h=0"));
        } catch (RaException e) {
            throw e;
        } catch (Exception e) {
            throw new RaException("Couldn't read the RA game list.");
        }
    }

    /** Progress for a comma-separated list of RA game IDs.
     *  Response: object keyed by game ID with NumAchieved /
     *  NumPossibleAchievements (field names vary by era; read loosely). */
    static JSONObject userProgress(String user, String key, String gameIdsCsv)
            throws RaException {
        try {
            return new JSONObject(get("API_GetUserProgress.php", user, key,
                "&u=" + URLEncoder.encode(user, "UTF-8")
                + "&i=" + gameIdsCsv));
        } catch (RaException e) {
            throw e;
        } catch (Exception e) {
            throw new RaException("Couldn't read RA progress.");
        }
    }

    /** Title normalization for matching: lowercase, strip articles,
     *  punctuation, disc/region noise. "The Legend of Zelda" == "legend
     *  of zelda"; "Final Fantasy VII (Disc 1)" == "final fantasy vii". */
    static String normalizeTitle(String title) {
        if (title == null) return "";
        String s = title.toLowerCase(Locale.US);
        s = s.replaceAll("\\([^)]*\\)", " ");
        s = s.replaceAll("\\[[^\\]]*\\]", " ");
        s = s.replace("&", " and ");
        s = s.replaceAll("[^a-z0-9 ]", " ");
        s = s.replaceAll("\\s+", " ").trim();
        if (s.startsWith("the ")) s = s.substring(4);
        if (s.endsWith(" the")) s = s.substring(0, s.length() - 4);
        return s.trim();
    }
}
