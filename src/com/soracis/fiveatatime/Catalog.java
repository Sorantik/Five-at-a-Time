package com.soracis.fiveatatime;

import android.graphics.Color;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Static knowledge: console detection, genre heuristics, emulator packages,
 *  demo shelf. No internet, no scraping — modest built-in dictionaries. */
final class Catalog {
    private Catalog() {}

    // ---------- consoles ----------
    static final String[] CONSOLE_ORDER = {
        "PS2", "PS1", "PSP", "GameCube", "Wii", "Switch", "N64", "SNES", "NES",
        "GBA", "GBC", "GB", "DS", "3DS", "Dreamcast", "Saturn", "Genesis",
        "Sega CD", "TurboGrafx", "Arcade", "PS Vita", "Other"
    };

    private static final Map<String, String> FOLDER_TO_CONSOLE = new HashMap<>();
    static {
        String[][] rows = {
            {"ps2", "PS2"}, {"playstation2", "PS2"}, {"playstation 2", "PS2"},
            {"psx", "PS1"}, {"ps1", "PS1"}, {"psone", "PS1"}, {"playstation", "PS1"},
            {"playstation1", "PS1"},
            {"psp", "PSP"},
            {"gamecube", "GameCube"}, {"gc", "GameCube"}, {"ngc", "GameCube"},
            {"wii", "Wii"},
            {"switch", "Switch"}, {"nsw", "Switch"},
            {"n64", "N64"}, {"nintendo64", "N64"}, {"nintendo 64", "N64"},
            {"snes", "SNES"}, {"super nintendo", "SNES"}, {"sfc", "SNES"},
            {"nes", "NES"}, {"famicom", "NES"},
            {"gba", "GBA"}, {"gameboy advance", "GBA"}, {"game boy advance", "GBA"},
            {"gbc", "GBC"}, {"gameboy color", "GBC"}, {"game boy color", "GBC"},
            {"gb", "GB"}, {"gameboy", "GB"}, {"game boy", "GB"},
            {"nds", "DS"}, {"ds", "DS"}, {"nintendo ds", "DS"},
            {"3ds", "3DS"}, {"n3ds", "3DS"},
            {"dreamcast", "Dreamcast"}, {"dc", "Dreamcast"},
            {"saturn", "Saturn"}, {"sega saturn", "Saturn"},
            {"genesis", "Genesis"}, {"megadrive", "Genesis"}, {"mega drive", "Genesis"},
            {"md", "Genesis"},
            {"segacd", "Sega CD"}, {"sega cd", "Sega CD"}, {"mega cd", "Sega CD"},
            {"tg16", "TurboGrafx"}, {"turbografx", "TurboGrafx"}, {"pce", "TurboGrafx"},
            {"pc engine", "TurboGrafx"},
            {"arcade", "Arcade"}, {"mame", "Arcade"}, {"fbneo", "Arcade"},
            {"vita", "PS Vita"}, {"psvita", "PS Vita"}, {"ps vita", "PS Vita"},
            {"xbox", "Other"}, {"ps3", "Other"},
        };
        for (String[] r : rows) FOLDER_TO_CONSOLE.put(r[0], r[1]);
    }

    static String consoleFromFolder(String segment) {
        if (segment == null) return null;
        String s = segment.toLowerCase(Locale.US).trim()
                .replace('_', ' ').replace('-', ' ');
        s = s.replaceAll("\\s+", " ");
        String hit = FOLDER_TO_CONSOLE.get(s);
        if (hit != null) return hit;
        String squashed = s.replace(" ", "");
        hit = FOLDER_TO_CONSOLE.get(squashed);
        if (hit != null) return hit;
        // e.g. "roms-ps2", "ps2 games", "sony ps2"
        for (String token : s.split(" ")) {
            hit = FOLDER_TO_CONSOLE.get(token);
            if (hit != null) return hit;
        }
        return null;
    }

    private static final Map<String, String> EXT_TO_CONSOLE = new HashMap<>();
    static {
        String[][] rows = {
            {"n64", "N64"}, {"z64", "N64"}, {"v64", "N64"},
            {"smc", "SNES"}, {"sfc", "SNES"},
            {"nes", "NES"},
            {"gba", "GBA"}, {"gbc", "GBC"}, {"gb", "GB"},
            {"nds", "DS"}, {"3ds", "3DS"}, {"cia", "3DS"},
            {"cso", "PSP"}, {"pbp", "PSP"},
            {"wbfs", "Wii"}, {"rvz", "GameCube"}, {"gcm", "GameCube"},
            {"gdi", "Dreamcast"}, {"cdi", "Dreamcast"},
            {"md", "Genesis"}, {"gen", "Genesis"}, {"smd", "Genesis"},
            {"pce", "TurboGrafx"},
            {"nsp", "Switch"}, {"xci", "Switch"}, {"nsz", "Switch"},
            {"vpk", "PS Vita"},
        };
        for (String[] r : rows) EXT_TO_CONSOLE.put(r[0], r[1]);
    }

    /** Extensions that count as a game file at all. */
    static final Set<String> ROM_EXTS = new HashSet<>();
    static {
        String[] exts = {"iso", "chd", "cso", "wbfs", "rvz", "gcm", "gdi", "cdi",
            "bin", "cue", "m3u", "zip", "7z", "n64", "z64", "v64", "smc", "sfc",
            "nes", "gba", "gbc", "gb", "nds", "3ds", "cia", "nsp", "xci", "nsz",
            "md", "gen", "smd", "pce", "pbp", "vpk", "elf", "wad", "dol"};
        for (String e : exts) ROM_EXTS.add(e);
    }

    /** Never treat these as games (saves, bios, artwork, docs). */
    static boolean isJunkName(String lowerName) {
        return lowerName.startsWith(".")
            || lowerName.startsWith("bios")
            || lowerName.contains("[bios]")
            || lowerName.endsWith(".sav") || lowerName.endsWith(".srm")
            || lowerName.endsWith(".state") || lowerName.endsWith(".png")
            || lowerName.endsWith(".jpg") || lowerName.endsWith(".txt")
            || lowerName.endsWith(".nfo") || lowerName.endsWith(".xml")
            || lowerName.endsWith(".json") || lowerName.endsWith(".dat");
    }

    static String consoleFromExt(String ext) {
        return ext == null ? null : EXT_TO_CONSOLE.get(ext);
    }

    static int consoleColor(String console) {
        switch (console == null ? "" : console) {
            case "PS2": return Color.rgb(0, 140, 255);
            case "PS1": return Color.rgb(120, 160, 255);
            case "PSP": return Color.rgb(0, 200, 220);
            case "GameCube": return Color.rgb(150, 110, 255);
            case "Wii": return Color.rgb(220, 230, 240);
            case "Switch": return Color.rgb(255, 60, 70);
            case "N64": return Color.rgb(255, 190, 0);
            case "SNES": return Color.rgb(170, 120, 255);
            case "NES": return Color.rgb(230, 60, 60);
            case "GBA": return Color.rgb(90, 120, 255);
            case "GBC": return Color.rgb(255, 210, 0);
            case "GB": return Color.rgb(140, 200, 90);
            case "DS": return Color.rgb(200, 200, 210);
            case "3DS": return Color.rgb(255, 110, 110);
            case "Dreamcast": return Color.rgb(255, 140, 0);
            case "Saturn": return Color.rgb(90, 200, 200);
            case "Genesis": return Color.rgb(60, 90, 220);
            case "Sega CD": return Color.rgb(80, 160, 200);
            case "TurboGrafx": return Color.rgb(255, 170, 60);
            case "Arcade": return Color.rgb(255, 70, 160);
            case "PS Vita": return Color.rgb(0, 180, 170);
            default: return Color.rgb(150, 150, 165);
        }
    }

    // ---------- genres ----------
    static final String[] GENRES = {
        "RPG", "Platformer", "Racing", "Fighting", "Shooter", "Puzzle",
        "Sports", "Horror", "Strategy", "Adventure", "Beat-'em-up", "Shmup"
    };

    private static final String[][] GENRE_KEYS = {
        {"RPG", "final fantasy|dragon quest|pokemon|pokémon|chrono|persona|"
            + "kingdom hearts|tales of|star ocean|xenogears|xenosaga|suikoden|"
            + "breath of fire|wild arms|grandia|lunar|phantasy star|shining force|"
            + "fire emblem|golden sun|mother|earthbound|secret of mana|"
            + "valkyrie profile|dark cloud|rogue galaxy|disgaea|etrian|"
            + "monster hunter|ys |trails|atelier|ni no kuni|dragon age|"
            + "mass effect|fallout|elder scrolls|skyrim|witcher|baldur"},
        {"Platformer", "mario|sonic|crash|spyro|rayman|donkey kong|kirby|"
            + "mega man|megaman|castlevania|metroid|ratchet|jak and daxter|"
            + "sly cooper|ape escape|banjo|conker|yoshi|wario|klonoa|"
            + "littlebigplanet|astro|celeste|hollow knight|ori and|shovel knight"},
        {"Racing", "gran turismo|need for speed|mario kart|f-zero|f zero|"
            + "ridge racer|burnout|wipeout|wipeout|outrun|daytona|crazy taxi|"
            + "midnight club|forza|dirt |grid |project gotham|motorstorm|"
            + "wave race|diddy kong racing|crash team racing|sonic racing"},
        {"Fighting", "street fighter|tekken|mortal kombat|king of fighters|"
            + "soulcalibur|soul calibur|dead or alive|virtua fighter|"
            + "guilty gear|blazblue|marvel vs|smash bros|super smash|"
            + "killer instinct|fatal fury|samurai shodown|darkstalkers|"
            + "dragon ball fighterz|injustice"},
        {"Shooter", "doom|quake|halo|call of duty|battlefield|goldeneye|"
            + "perfect dark|timesplitters|half-life|half life|bioshock|"
            + "resident evil|dead space|gears of war|killzone|resistance|"
            + "medal of honor|wolfenstein|turok|metroid prime|splatoon|"
            + "borderlands|destiny|titanfall|rainbow six|ghost recon"},
        {"Puzzle", "tetris|puyo|columns|dr. mario|dr mario|bust-a-move|"
            + "puzzle bobble|lumines|meteos|picross|portal|lemmings|"
            + "baba is you|the witness|professor layton|ace attorney|"
            + "catherine|super puzzle"},
        {"Sports", "fifa|madden|nba|nhl|mlb|tony hawk|skate|ssx|"
            + "pro evolution|winning eleven|pga|wwe|ufc|baseball|"
            + "football|soccer|basketball|hockey|golf|tennis|boxing|"
            + "hot shots|mario golf|mario tennis|wii sports"},
        {"Horror", "silent hill|resident evil|fatal frame|dead space|"
            + "alone in the dark|clock tower|dino crisis|parasite eve|"
            + "amnesia|outlast|siren|forbidden siren|haunting ground|"
            + "rule of rose|condemned|f.e.a.r|fear"},
        {"Strategy", "advance wars|fire emblem|final fantasy tactics|"
            + "tactics ogre|disgaea|valkyria|age of empires|command & conquer|"
            + "starcraft|warcraft|civilization|xcom|x-com|pikmin|"
            + "advance wars|ogre battle|front mission|super robot wars|"
            + "into the breach|wargroove"},
        {"Adventure", "zelda|monkey island|grim fandango|broken sword|"
            + "myst|shadow of the colossus|ico|okami|beyond good|"
            + "uncharted|tomb raider|god of war|devil may cry|bayonetta|"
            + "metal gear|hitman|splinter cell|assassin|prince of persia|"
            + "dark souls|bloodborne|sekiro|elden ring|horizon|"
            + "the last of us|heavy rain|detroit|life is strange"},
        {"Beat-'em-up", "streets of rage|final fight|double dragon|"
            + "golden axe|tmnt|teenage mutant|river city|castle crashers|"
            + "scott pilgrim|dynasty warriors|samurai warriors|"
            + "the warriors|fighting force|god hand|yakuza|judgment"},
        {"Shmup", "gradius|r-type|rtype|ikaruga|darius|thunder force|"
            + "raiden|dodonpachi|donpachi|mushihimesama|espgaluda|"
            + "castle of shikigami|sine mora|resogun|geometry wars|"
            + "twinbee|parodius|axelay|space harrier|after burner"},
    };

    static String genreFor(String title) {
        if (title == null) return null;
        String t = title.toLowerCase(Locale.US);
        for (String[] row : GENRE_KEYS) {
            for (String key : row[1].split("\\|")) {
                if (t.contains(key)) return row[0];
            }
        }
        return null;
    }

    // ---------- emulators ----------
    /** Candidate emulator packages per console, best first. RetroArch last
     *  for cartridge systems since dedicated emulators usually feel better. */
    static String[] emulatorCandidates(String console) {
        switch (console == null ? "" : console) {
            case "PS2": return new String[]{"xyz.aethersx2.android",
                "xyz.aethersx2.tturnip", "xyz.aethersx2.cturnip",
                "xyz.aethersx2.cpink02", "come.nanodata.armsx2",
                "com.tahlreth.nethersx2", "org.purei.play",
                "org.pcsx2.emulator"};
            case "PS1": return new String[]{"com.github.stenzek.duckstation",
                "com.retroarch.aarch64", "com.retroarch"};
            case "PSP": return new String[]{"org.ppsspp.ppsspp",
                "org.ppsspp.ppssppgold"};
            case "GameCube": case "Wii":
                return new String[]{"org.dolphinemu.dolphinemu",
                    "org.dolphinemu.mmjr", "org.dolphinemu.mmjr2"};
            case "Switch": return new String[]{"dev.eden.eden_emulator",
                "org.yuzu.yuzu_emu", "dev.ryujinx.ryujinx"};
            case "3DS": return new String[]{"org.citra.citra_emu",
                "io.github.lime3ds.android", "org.mandarine3ds.mandarine"};
            case "DS": return new String[]{"me.magnum.melonds",
                "com.dsemu.drastic", "com.retroarch.aarch64", "com.retroarch"};
            case "N64": return new String[]{"org.mupen64plusae.v3.fzurita",
                "com.retroarch.aarch64", "com.retroarch"};
            case "Dreamcast": return new String[]{"com.flycast.emulator",
                "io.recompiled.redream", "com.retroarch.aarch64", "com.retroarch"};
            case "PS Vita": return new String[]{"org.vita3k.emulator"};
            case "Saturn": return new String[]{"org.devmiyax.yabause",
                "com.retroarch.aarch64", "com.retroarch"};
            default: return new String[]{"com.retroarch.aarch64", "com.retroarch"};
        }
    }

    static String emulatorName(String pkg) {
        if (pkg == null) return "Auto";
        switch (pkg) {
            case "xyz.aethersx2.android": return "NetherSX2/AetherSX2";
            case "xyz.aethersx2.tturnip": return "NetherSX2 Turnip";
            case "xyz.aethersx2.cturnip": return "NetherSX2 Turnip Classic";
            case "xyz.aethersx2.cpink02": return "NetherSX2 (Pink/Turnip fix)";
            case "come.nanodata.armsx2": return "ARMSX2";
            case "com.tahlreth.nethersx2": return "NetherSX2";
            case "org.purei.play": return "Play!";
            case "org.pcsx2.emulator": return "PCSX2";
            case "com.github.stenzek.duckstation": return "DuckStation";
            case "org.ppsspp.ppsspp": return "PPSSPP";
            case "org.ppsspp.ppssppgold": return "PPSSPP Gold";
            case "org.dolphinemu.dolphinemu": return "Dolphin";
            case "org.dolphinemu.mmjr": case "org.dolphinemu.mmjr2": return "Dolphin MMJR";
            case "dev.eden.eden_emulator": return "Eden";
            case "org.yuzu.yuzu_emu": return "Yuzu";
            case "org.citra.citra_emu": return "Azahar/Citra";
            case "io.github.lime3ds.android": return "Lime3DS";
            case "me.magnum.melonds": return "melonDS";
            case "com.dsemu.drastic": return "DraStic";
            case "org.mupen64plusae.v3.fzurita": return "Mupen64Plus AE";
            case "com.flycast.emulator": return "Flycast";
            case "io.recompiled.redream": return "Redream";
            case "org.vita3k.emulator": return "Vita3K";
            case "org.devmiyax.yabause": return "Yaba Sanshiro";
            case "com.retroarch.aarch64": case "com.retroarch": return "RetroArch";
            default: return pkg;
        }
    }

    /**
     * Known explicit emulation activity for a package, or null.
     * AetherSX2/NetherSX2 family: Daijisho/ES-DE launch
     * <pkg>/xyz.aethersx2.android.EmulationActivity with ACTION_MAIN and a
     * "bootPath" string extra (the game URI). A generic ACTION_VIEW to the
     * package does NOT boot a game — that was the v1.0 PS2 bug.
     */
    static String emulatorActivity(String pkg) {
        if (pkg == null) return null;
        if (pkg.startsWith("xyz.aethersx2.")) {
            return "xyz.aethersx2.android.EmulationActivity";
        }
        switch (pkg) {
            case "come.nanodata.armsx2": return "com.armsx2.MainActivity";
            case "com.github.stenzek.duckstation":
                return "com.github.stenzek.duckstation.EmulationActivity";
            case "org.ppsspp.ppsspp": case "org.ppsspp.ppssppgold":
                return "org.ppsspp.ppsspp.PpssppActivity";
            case "com.dsemu.drastic": return "com.dsemu.drastic.DraSticActivity";
            case "org.citra.citra_emu":
                return "org.citra.citra_emu.activities.EmulationActivity";
            default: return null;
        }
    }

    // ---------- demo shelf ----------
    static final String[][] DEMO = {
        {"Shadow of the Colossus", "PS2"}, {"God of War II", "PS2"},
        {"Final Fantasy X", "PS2"}, {"Gran Turismo 4", "PS2"},
        {"Silent Hill 2", "PS2"}, {"Okami", "PS2"},
        {"Metal Gear Solid", "PS1"}, {"Castlevania: Symphony of the Night", "PS1"},
        {"Chrono Cross", "PS1"}, {"Tekken 3", "PS1"},
        {"The Legend of Zelda: The Wind Waker", "GameCube"},
        {"Metroid Prime", "GameCube"}, {"Mario Kart: Double Dash", "GameCube"},
        {"F-Zero GX", "GameCube"},
        {"Super Mario World", "SNES"}, {"Chrono Trigger", "SNES"},
        {"Super Metroid", "SNES"}, {"Donkey Kong Country 2", "SNES"},
        {"Sonic the Hedgehog 2", "Genesis"}, {"Streets of Rage 2", "Genesis"},
        {"Gunstar Heroes", "Genesis"},
        {"Pokemon Emerald", "GBA"}, {"Advance Wars", "GBA"},
        {"Castlevania: Aria of Sorrow", "GBA"},
        {"Shenmue", "Dreamcast"}, {"Crazy Taxi", "Dreamcast"},
        {"Ikaruga", "Dreamcast"},
        {"GoldenEye 007", "N64"}, {"Banjo-Kazooie", "N64"},
        {"Wave Race 64", "N64"},
        {"Tetris DS", "DS"}, {"Elite Beat Agents", "DS"},
        {"Crisis Core: Final Fantasy VII", "PSP"}, {"Lumines", "PSP"},
        {"Persona 4 Golden", "PS Vita"}, {"Tearaway", "PS Vita"},
    };
}
