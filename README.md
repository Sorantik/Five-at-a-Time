# Five at a Time

A tiny home launcher for the AYN Thor that shows only five games at a time.

Pick 3 consoles, draw 5 games weighted by your taste survey, finish them, draw 5 more. Wake the Thor and see only your current five on a cartridge shelf — tap one to launch it in the right emulator.

## Features

- Home launcher with a hidden escape hatch (long-press the title) to all apps and Settings — you're never trapped
- Point it at your ROM folders; it only references files, never moves or renames them
- Taste survey (Love / OK / No per genre) weights the draw toward games you'll like
- Draw modes: 3 consoles → 5 games (default), 5 across everything, or 1 per console
- Lock-in guideline: a game counts done when beaten, ~5 hours in, or bounced off 3 separate nights; one veto per set
- Demo shelf built in to test the flow before granting folder access
- Zero permissions: no internet, no storage access, no accounts. All state stays on-device

## Building

Native Java, no Gradle, no dependencies. Requires JDK 17 and Android SDK build-tools 34.

```sh
KEYSTORE_PASSWORD=your-password ./build.sh
```

The first build creates a local signing keystore (gitignored). Keep it — updates must be signed with the same key.

## Status

v1.0, early and untested on a wide range of setups. Emulator launching is best-effort with a per-console app picker fallback.
