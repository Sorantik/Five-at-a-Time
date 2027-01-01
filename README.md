# Five at a Time — AYN Thor home launcher

Steven's design (approved 2026-12-31): his Thor library is huge, he forgets
whole systems (tons of PS2 games), and choice paralysis means tinkering
instead of playing. Five at a Time is a tiny home launcher: wake the Thor,
see ONLY your current five games on a cartridge shelf, tap one to launch it
in the right emulator.

- Package `com.soracis.fiveatatime`, v1.4 (versionCode 5), minSdk 26,
  targetSdk 34. Native Java, no Gradle, no dependencies.
- APK: `../FiveAtATime-v1.4.apk` (plain filename, keep the `.apk`).
- Signing keystore: `../.five-at-a-time.keystore` (created on first build;
  password lives in `build.sh` only). **Keep it** — every update must use
  the same key or Android refuses to install over the old version and the
  saved shelf/progress is lost. Raise versionCode/versionName each build.
- Rebuild: `./build.sh` (uses the shared toolchain at
  `../../../proactivity/shiftquick-apk/toolchain/`, JDK 17 +
  android-34/build-tools 34.0.0; `JAVA_HOME`/`ANDROID_HOME` override).
- INTERNET permission exists for the opt-in Online features only
  (RetroAchievements + Guide browser + libretro cover art), behind an in-app toggle that is
  OFF by default: offline, the app makes zero network calls. No storage
  permission. ROM folders are granted via the system folder picker (SAF,
  persisted grants) and files are only ever referenced — never moved,
  renamed, or deleted. All state (library index, current five, progress,
  survey, settings, RA cache) is JSON in SharedPreferences on-device.
  The RA web API key is stored only on-device, sent only to
  retroachievements.org, and never logged.

## Style

Bookshelf: the five stand as game-box SPINES on a wooden shelf plank
(vertical spine titles, console banners/colors, like books/console boxes).
The focused box PULLS OUT and TURNS to face you (rotationY flip with camera
distance, ~280ms, cancels cleanly on rapid D-pad movement) showing the full
cover — cached libretro boxart when downloaded (see Cover art below),
else box art from your ROM folders when found (same-name images or
boxart/covers/artwork folders, referenced via SAF, thumbnails cached),
else generated label art. Tap a spine to pull it out; tap the cover
(or A/Enter) to play; long-press = menu. Greatest Hits row beneath the
shelf, progress/Tonight's Pick panel in the footer, RA points + Guide +
Theme chips in the top bar. D-pad/controller friendly throughout.

Themes (Setup → Appearance, live preview, both screens): **Midnight Shelf**
(default — dark goldish-brown wood, gold accents, near-black background,
cream text), **White Shelf** (light), **Follow System** (Android dark →
Midnight Shelf, light → White Shelf, reacts live via uiMode config change),
plus Neon Arcade, Warm Library, Clean Minimal, CRT Green. Accent and
background swatch customization layers on top of any theme; focus glow
stays high-contrast in all of them. Icon unchanged (`make_icon.py`).

## Features

- **Home launcher**: declares MAIN+HOME+DEFAULT (and LAUNCHER for testing
  before committing). In-app instructions to set as default home and to
  revert to the stock launcher. Escape hatch: long-press the title →
  all-apps drawer (searchable) + Android Settings + Oxide Companion
  shortcut when installed. Optional escape PIN (off by default).
- **Library**: multiple SAF root folders, recursive background scan with
  progress (depth ≤ 6, ≤ 30k files), console guessed from subfolder names
  (ps2/psx/gamecube/snes/…) then extension, cleaned titles (region/tags
  stripped, disc label kept), multi-disc deduped to the lowest disc,
  saves/BIOS/artwork skipped. Rescan button; per-console counts in Setup.
  Built-in demo shelf (36 fake games, clearly labeled) to test UI/draw
  before granting folder access; demo cards simulate sessions.
- **Taste survey**: 12 genres, Love/OK/No. Draw weighting via a modest
  title-keyword/franchise dictionary (no scraping): loved ×4, disliked
  ×0.05, unknown ×1.2. Genre tag shown on card when detected.
- **Draw modes** (default first): 3 picked consoles → 5 games across them
  (each picked console guaranteed a slot); 5 across all consoles; 1 per
  console ×5. Weighted random without replacement; finished games excluded.
  One veto/reroll per set.
- **Lock-in guideline**: per-game sessions, approximate playtime
  (launch → return to shelf, capped), distinct bounce nights. Done =
  beaten (manual), ~5 hours, or bounced 3 separate nights; manual
  Beaten/Dropped/Done-anyway and put-back-in-play via card long-press.
  All five done → celebration state + "Draw five more". Reset in Setup
  (guideline, not a jail).
- **Emulator launching (v1.1 rework)**: v1.0 sent a generic ACTION_VIEW
  to the emulator package with no component/extras — AetherSX2/NetherSX2
  never boot a game that way (Steven on-device 2026-12-31: PS2 "wouldn't
  connect to the emulation", and the name-only picker dialog had "not
  enough options to be able to select a certain app", all consoles).
  v1.1 launch strategies, remembered per console, cycled with
  "Try another way" in the failure dialog:
  0. **Direct contract** — explicit emulation activity + extras.
     PS2 (AetherSX2/NetherSX2 family, incl. Turnip/Classic/Pink package
     variants): component `<pkg>/xyz.aethersx2.android.EmulationActivity`,
     ACTION_MAIN, string extra `bootPath` = game content URI,
     clear-task/clear-top — the Daijisho/ES-DE contract. ARMSX2
     (`come.nanodata.armsx2`): `com.armsx2.MainActivity`, VIEW, content
     URI (it ignores bootPath; file:// only opens its library).
     DuckStation: `.EmulationActivity` + bootPath. PPSSPP/DraStic/Citra:
     explicit activity + content URI. Others: VIEW to package.
  1. **Real file path** — path resolved from the SAF document id
     (`primary:` → `/storage/emulated/0/…`, SD volume → `/storage/<vol>/…`)
     passed in `bootPath`/`AutoStartFile`/`ROM`/`GamePath` extras
     (never as file:// data — FileUriExposedException at targetSdk 34).
  2. **Content-URI VIEW** to the package (the v1.0 way).
  3. **Android chooser**.
  Explicit `grantUriPermission` to the target package on every launch.
  Failure dialog shows exactly what was tried (emulator label + package,
  activity, strategy, URI/path sent) for screenshotting, with
  "Pick emulator app", "Try another way", and "Open emulator only"
  (manual load floor). Setup shows per-console emulator (PS2 first,
  auto prefers a "Nether"-labelled package — Steven has NetherSX2 +
  AetherSX2 and uses NetherSX2), current strategy, Change/Test/Auto,
  and the last launch attempt. Test launches the console's first
  library game.
- **App picker (v1.1)**: full-screen `AppPickerActivity` listing EVERY
  launchable app (MAIN+LAUNCHER `queryIntentActivities`; manifest
  `<queries>` declares MAIN/LAUNCHER, VIEW `*/*`, and known emulator
  packages so Android 11+ package visibility returns the full set).
  Icons, labels, package names, search, visible "N of M apps" count,
  suggested emulators for the console pinned on top, currently-pinned
  marked, "Use automatic" to clear a pin. Any app pinnable for any
  console; pin persists and is confirmed by toast + Setup label.
- **Greatest Hits**: star favorites (card long-press or search in the Hits
  shelf); always playable while the five are unfinished (the five remain
  the unlock path for the next draw). 3 slots to start, earn up to 5 by
  finishing sets, or fix 3/5 outright in Setup.
- **Continue**: one-tap relaunch of the last played game.
- **Tonight's Pick**: spotlight one unfinished game from the five (top
  screen button and bottom-screen button).
- **RetroAchievements (opt-in)**: Setup → Online: toggle + username + web
  API key (retroachievements.org → profile → Keys), entered once, stored
  on-device only. Refresh pulls points/rank (`API_GetUserSummary.php`),
  recent unlocks (`API_GetUserRecentAchievements.php`), console game
  lists with sets (`API_GetGameList.php`, cached 7 days), and per-game
  progress for the current five/Greatest Hits (`API_GetUserProgress.php`),
  matched by normalized title within console. Bottom screen shows points
  chip, recent unlocks, per-game achievement progress. Optional draw
  weighting toward sets/near-mastery uses cached data only and never
  blocks a draw. Plain-language errors for bad key/offline.
- **Cover art (v1.4, opt-in)**: real boxart from
  thumbnails.libretro.com `Named_Boxarts` (the public source RetroArch
  uses — no account, no API key; ScreenScraper deliberately deferred by
  Steven's choice, no login fields). Same Online toggle, off = zero
  network. When on, covers fetch sequentially for the current five +
  Greatest Hits + Continue game only (never the whole library): one
  directory-listing fetch per system (cached on-device 30 days), titles
  normalized (region/disc/language tags, punctuation, articles,
  version/edition dropped) and fuzzy-matched preferring USA, then
  World/Europe; listing hrefs used verbatim for image URLs. Images
  cache in internal storage keyed by console+title and keep showing
  offline. Fallback order: cached cover → local folder art → generated
  label art; the shelf never blocks on network (label/local first,
  cover swaps in). No-match games are remembered 30 days so the server
  isn't hammered. Setup → Online shows cached count, Refresh covers,
  Clear cover cache. Covers show on the pulled-out cover card
  (portrait + landscape), Greatest Hits cards, bottom-screen rows, and
  the trophy shelf; spines stay spine-styled. Switch has no libretro
  thumbnail directory, so Switch games keep local/label art.
- **Guide tab**: in-app browser (no scraping) opening GameFAQs /
  StrategyWiki / web search for a picked game from the five, Greatest
  Hits, or Continue. Same Online toggle; bottom screen mirrors the guide.
- **Bottom screen**: current five with progress bars + time played,
  Tonight's Pick button, live session timer, trophy shelf, Greatest Hits
  slots, streak, RA points/recent unlocks — themed to match.
- **Extras**: per-game notes, manual how-long-to-beat + short-session draw
  mode, play streaks, veto bank (earn an extra veto per finished set).
- **Setup**: Library, Draw mode, Taste survey, Emulators, Appearance
  (themes/swatches), Online/RetroAchievements, Greatest Hits, Current set,
  Escape hatch, Home instructions, About.

## Known limits / untested on device

v1.0 on-device (2026-12-31): app generally worked, but PS2 launching
failed and the app picker was too limited (all consoles) — see v1.1
rework above. v1.2 is the consolidated batch (Steven: batch ideas first,
then one build; "clean it up, make it pretty" around the bookshelf
reference). v1.4 is libretro cover art (above) + the v1.3-screenshot layout
leftovers: landscape focused cover fully fits shelf height (art shrinks
first, subtitle hidden on short screens, title one line, gentler
pull-out scale), spine titles drawn on canvas so the beginning always
shows with ellipsis at the end (rotated TextViews clipped the start),
and the portrait pulled-out cover is wide/short like a real box (a
dp-as-pixels width bug made it a skinny tower) with full title and
one-line Press-A. The home Greatest Hits row only shows when there's
real vertical room (≥700dp landscape / ≥980dp portrait); Hits stay one
tap away. Status: awaiting Steven's retest (enable Online, watch covers
swap in). v1.3 was the responsive-layout fix after Steven's OnePlus 13 phone test
of v1.2 (cramped portrait: welcome buttons crushed into a column, taste
labels wrapping mid-word, oversized buttons, portrait shelf stacked,
landscape cover cut off at the bottom, clipped spine titles). Sizing is
now width/orientation driven: compact buttons globally (14sp/13sp,
42dp min height, no 88dp minimum width), two-row header on narrow
screens, welcome buttons stacked full-width in portrait, taste label on
its own line above compact Love/OK/No choices, portrait shelf = five
spines in a row on the plank with the pulled-out cover below, cover art
shrinks before title/progress/Press-A, spine titles ellipsized to fit.
Still untested on Thor: v1.1/v1.2 direct-contract PS2 boot
into his NetherSX2 build, picker completeness/feel, spine pull-out
animation smoothness, themes/Follow System, RA matching against his real
library + key, Guide WebView on both screens, box-art discovery in his
folder layout, Greatest Hits flow, launcher-as-home, session estimation.

Launch-contract sources (researched 2026-12-31):
- Daijisho player args (AetherSX2 bootPath): http://context7.com/tapiocafox/daijishou/llms.txt?tokens=10000
- Daijisho ARMSX2 player commit: https://github.com/TapiocaFox/Daijishou/commit/6a9cd1feef16a860f8b4c47e4c3301ee8c7f3148
- ES-DE Android emulator notes: https://github.com/uzucore/es-de/blob/HEAD/ANDROID.md
- NetherSX2 Turnip package variants: https://github.com/nckstwrt/nethersx2-turnip/blob/HEAD/README.md
- Thor launch checks (ARMSX2/DuckStation): https://sortie-launcher.github.io/sortie/reference/launchers/

Calibration info still needed: ROM folder structure / console subfolder
names, scan counts, which emulators per system beyond PS2, and whether
v1.1 boots PS2 (screenshot the failure dialog if not).
