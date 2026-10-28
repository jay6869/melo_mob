# Melo for Windows

A Windows desktop player using Melo's cream, sage, pastel Dark and AMOLED appearance. The installer and portable ZIP include the catalogue engine and Java runtime; users do not need Node, Java, Android Studio or an Android emulator.

## Run

Use `artifacts/windows/Melo-0.8.0-Windows-x64.exe` to install for the current Windows user. Alternatively, extract the entire portable ZIP and run `Melo.exe` inside it. Keep the DLLs and resources beside the executable. This preview is unsigned.

## Desktop features

- Persistent three-pane layout with a collapsible Sleeve / Queue / Lyrics panel. Artwork light reuses an already loaded image, and the footer capsule connects to the sleeve through supported view transitions.
- Liner Notes typography, pastel covers, theme previews and measured contrast, generated from the same `design/tokens.json` used by Android. OS reduced motion stops transitions and ambient movement.
- One-tap mood or artist starting points, real recent music and collection covers. The first choice plays music; later choices add to the queue.
- A queue that can be hidden, reordered by dragging, or managed alongside the library.
- Recursive folder import, local tags and cover art, multi-selection, sorting, collection filtering, favourites and named playlists.
- Catalogue search, autocomplete, typo ranking, version/duration filters, albums, playlists, artist pages and personal artist history.
- Windows download queue with 1–4 simultaneous transfers, pause/resume, automatic reconnects, preserved partial files, recording-format and size verification, speed/ETA, bandwidth limits, folder selection, and restart recovery.
- Tray playback controls, optional close-to-tray, optional global media keys, native media-session actions, and an always-on-top mini-player.
- Five-band equalizer, bass, speed, adaptive volume normalization, an output limiter, optional crossfade and a sleep timer.
- Synced/plain lyrics lookup, LRC/text import, line seeking and timing adjustment.
- Local weekly/monthly listening insights, library backup export, M3U8 playlist export, and Show in Explorer.

The original file stays on disk when a completed download is removed from the list. Cancelling an incomplete download removes its partial file. Re-downloading a previously forgotten file creates a separate copy.

## Shortcuts

| Action | Shortcut |
| --- | --- |
| Play/pause | Space |
| Search | Ctrl+K |
| Next song | Alt+Right |
| Seek five seconds | Left / Right |
| Previous view | Alt+Left |
| Toggle mini-player | Ctrl+M |
| Download current song | Ctrl+Shift+D |

## Build from source

Use Node.js 24+, npm, and a JDK 17+ for the catalogue worker. The desktop worker can be built independently of the Android SDK:

```powershell
# From the repository root, with JAVA_HOME pointing to a JDK:
.\gradlew.bat -p desktop-bridge bundle
.\desktop\scripts\prepare-runtime.ps1
cd desktop
npm ci
npm run package
```

`resources/runtime-lock.json` pins the verified Temurin runtime download and checksum. Font and app licences ship in `resources/licenses`. The catalogue worker uses the same pinned NewPipeExtractor dependency as Android and starts only when the catalogue is needed.

After a token edit, run `node ../design/generate-tokens.cjs` from `desktop/`. `npm run build` rejects stale generated values. The renderer imports only local fonts and adds no analytics, probes or runtime asset downloads.

## Checks

```powershell
npm test
npm run build
npm run test:ui
node test/live-catalogue.cjs
node test/live-player.cjs
```

The UI test uses a hidden window, isolated library storage and synthetic WAV files; audio is muted. Set `MELO_TEST_EXE` to the packaged executable to repeat it against the packaged app. Live checks access the actual catalogue. Logs and captures are under `.tools` and `artifacts/windows-previews`.

## Practical limits

Library data stays in the current user's application-data folder. Original imported files remain in their existing locations. Completed downloads remain available offline; catalogue availability still depends on the provider and network. The desktop and Android libraries are separate and do not sync automatically.

File playback uses Chromium's supported audio formats. Crossfade waits for the next recording to be ready and is disabled by repeat-one. Normalization adapts during playback; it is not a whole-track loudness analysis. Global media keys and close-to-tray are opt-in. Insights start with this version and checkpoint active listening rather than counting seeks as listening.

M3U8 exports use local file paths for imports/downloads and original catalogue links for other songs. Other players may need the audio downloaded first. The installer and actual output-device behaviour have not been tested across different Windows machines.
