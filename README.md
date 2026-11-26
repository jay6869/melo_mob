# Melo

A native Android music app built in Kotlin and Jetpack Compose, with a warm pastel interface, YouTube Music catalogue search, background audio, and an on-device library. Android 8.0 or later.

## Install

The finished installable build is placed at `artifacts/Melo.apk`. Transfer it to an Android phone and open it to install. Android will ask to allow installation from the app used to open the file. This preview uses a development signing key; it is not a Play Store release.

## Windows version

The Windows installer is `artifacts/windows/Melo-0.8.0-Windows-x64.exe`. A portable ZIP is beside it; extract the whole folder and run `Melo.exe`. Java and the catalogue engine are included. This Windows preview is unsigned.

Windows adds a persistent queue, recursive folder import, multi-selection, sorting, batch pause/resume downloads, transfer and speed limits, keyboard/media shortcuts, tray controls, an always-on-top mini-player, playlist export and library backup export. See `desktop/README.md` for controls, development instructions and practical limits.

Version 0.8 brings the **Liner Notes** interface to Android and Windows. Android keeps 0.7's deeper personal discovery and connection recovery. The download improvements from 0.6 remain in place: two transfer slots, delayed source preparation, fresh-link retries, reduced polling and indexed offline lookup. Existing downloads, settings and library data remain compatible.

Android 0.8.1 makes the album, playlist or personal-mix name at the top of the player a direct link back to that collection. Its identity follows the queue through song changes, reordering, Undo and app restarts. Opening the collection keeps the current song playing. Android also stops its progress ticker while paused, rests decorative animation when hidden, reuses queue metadata between timeline changes, and releases detail pages after they leave the back stack. Audio quality, effects and buffering settings are unchanged. Windows remains at 0.8.0.

## Liner Notes navigation

- **Listen** starts with a time-of-day headline and a real song to play. A new library offers mood or artist starting points; the first successful choice plays music, and the next choices add to the queue. Personal mixes show their actual basis. Recent music and private weekly listening follow.
- **Search** has one focused field, recent-search chips, browse covers, grouped available results and a large top result. Type chips narrow the catalogue. The filter button opens recording-version and duration choices. Android's All view groups returned results, saved category results and artists credited on those songs; it does not start additional category searches to fill a layout.
- **Library** has Liked, Playlists, Downloaded, On device and Recent filters, sorting and grid/list views. Downloads are one filter away, Insights has its own card, and the header gear opens Settings. Playlist covers open full collection pages; Back restores their place.
- Tap or swipe the **mini player** upward to expand its sleeve. Swipe artwork to change song, double-tap it to like, or pull downward at the top to return to the capsule. The context line names the mix, playlist or collection; provider and quality sit below the song. Lyrics changes the same surface into a typeset reading mode, with line seeking, timing and file import.
- **Up next** shows session choices directly. The queue has vertical drag handles with edge scrolling, horizontal swipe removal and Undo. TalkBack offers labelled move and remove actions. Playback progress is observed only by the scrubber, capsule progress and lyrics components.
- At **840dp and wider**, browsing and the listening sleeve share two panes. Android respects system font scaling through 200% and Remove animations. Light, pastel Dark and AMOLED use distinct generated palettes; artwork tones and metadata contrast are measured.
- **Windows** shares the tokens, editorial covers and capsule player. Its right panel switches between Sleeve, Queue and Lyrics. Keyboard focus, shortcuts, right-click song menus, native mini-player, imports and transfer controls remain available. View transitions are used when supported and stop under reduced motion.

The audit, motion notes and screenshot review are in `design/` and `artifacts/liner-notes/`. Rendering fixtures are labelled as test content; the installed app contains no demonstration catalogue. Physical-device timing and accessibility checks are recorded separately from host tests in `artifacts/VALIDATION.md`.

## Android features

- In Android 0.9, open a song’s menu → **Song radio** to browse matching recordings. Tap **Play radio** to start, or choose a particular track. The same action appears under **Up next** in the full player. As autoplay adds more songs, the original song stays the station’s reference. Offline, Melo uses matches it can play from downloads and imported music.
- Home with mood searches, actual listening history, and related-song discovery after a first listen.
- Home → Made for you: Daily mix balances familiar music and discoveries using the saved discovery slider; Weekly discoveries chooses unheard recordings and keeps the list recognisable until the next local Monday; Morning/Afternoon/Evening/Late night mix learns from actual listening at those times; On repeat requires positive, meaningful listening. Each mix holds up to 24 real songs, explains its basis, respects negative feedback, and can be saved as a normal playlist. Empty mixes are not filled with invented or unrelated songs.
- Mixes and recent catalogue/search/album/radio results are saved on the phone. Cached results appear while a refresh runs and remain browsable after a failed connection. Catalogue storage is bounded to 80 snapshots / 8 MB, with a 14-day lifetime. The four personal mix snapshots are stored separately so searches cannot evict them. Saved track lists do not download their audio automatically.
- Three saved appearance modes in Settings → Appearance: Light, Dark (pastel black), and AMOLED (pure-black background). Changes apply immediately across the screens, player, queue, menus, and system-bar icons.
- YouTube Music search for songs, music videos, albums, playlists, and artists; typed search debounces for 350 ms, cancels stale results, and keeps five-minute search results in memory.
- Ranking that considers title and artist matches, preserves non-Latin scripts, folds Latin accents, removes duplicate source IDs, and downranks covers/remixes unless requested.
- Autocomplete from YouTube and local history, fuzzy typo matching, recording-version choices (original/live/remix/cover), and duration filters. Version filtering uses recording titles; unknown durations only appear under Any length.
- Direct YouTube song links, including Android's Share menu.
- Albums and remote playlists with paged track loading. Artist results open focused artist pages.
- Background playback with Android media notifications, lock-screen controls, audio focus, and automatic pause when headphones disconnect.
- Full player with seeking, shuffle, repeat, queue insertion/removal/reordering, and a sleep timer owned by the background service.
- Saved likes, named playlists, recent searches, listening history, and queue restoration including position.
- Local audio import with Android's document picker and persistent URI access. These files remain available offline while the originals remain accessible.
- Full-song downloads managed by Android, with progress, cancellation, retry, restart recovery, offline playback, removal, and Save a copy. Android 10+ saves files in Downloads/Melo; Android 8–9 uses the app's music folder. Temporary playback-cache cleanup does not remove downloads.
- Artist pages with an actual artist profile, paged songs/albums, your favourites, and recent history. Saved songs remain visible when online details cannot load.
- Private weekly/monthly insights with top songs, artists, actual listening time, plays, daily activity, and previous-period navigation. Dated accounting begins with version 0.5; old totals are not assigned invented dates.
- Session-only autoplay controls: Keep this mood, Explore further, and Avoid repeats, plus Automatic. Changes rebuild future autoplay picks while retaining the current song and manually queued songs.
- Optional 256 MB audio cache and next-song preparation, restricted to unmetered networks by default.
- Recommendations ranked from likes, skips, replay/completion statistics, and explicit “less like this” feedback. A familiarity/discovery slider controls the mix; statistics and feedback stay local.
- On-demand LRCLIB synced/plain lyrics, full-screen line following, tap-to-seek, per-song timing offsets, and imported UTF-8/UTF-16 LRC/text files. Imported and fetched lyrics are stored on-device; imported files are never uploaded.
- Five-band software equalizer with presets, bass adjustment, pitch-preserving 0.5–2× speed, and bounded adaptive loudness normalization with peak protection. Processing affects playback rather than cached source bytes.
- Gapless Media3 queues and optional 0–12 second crossfade with a stable media session and up to two decoders. An unready next track falls back to ordinary playback; pause, seek, queue edits, and repeat-one cancel overlap.
- Actionable network, unavailable-source, local-file, and playback errors; one automatic refresh attempt for expired stream responses.
- Playback buffers up to 90 seconds of available audio, retries interrupted reads with bounded backoff, and keeps its song/position while waiting for a validated network. Recovery never overrides a user pause. Offline autoplay chooses completed downloads and imported files. Fully cached, length-verified audio can also be replayed offline; partial cache entries cannot. Audio transfers have a read timeout without the short whole-call deadline used for catalogue requests.

## Build

Open this folder in Android Studio. Use its bundled JDK 21 and install Android SDK Platform 36.1 and Build Tools 36.1.0. Node.js is also needed for the shared-token check. Android Studio can create `local.properties` for your SDK location.

`design/tokens.json` is the shared source for Android values, desktop CSS and desktop token data. After editing it, run `node design/generate-tokens.cjs`. Both builds check for stale generated values; application startup does not read this source file.

```powershell
# Installable developer build
.\gradlew.bat :app:assembleDebug

# Installable, shrunk preview using the development signing key
.\gradlew.bat :app:assemblePreview

# Offline tests and Android static checks
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug

# Explicitly opt into live external-provider checks
.\gradlew.bat :app:testDebugUnitTest -PliveTests=true

# Playlist dialog checks on a connected phone/emulator
.\gradlew.bat :app:connectedDebugAndroidTest
```

Outputs are under `app/build/outputs/apk/`. A production release remains unsigned; configure your own signing credentials outside source control before distribution.

## Where to find the new controls

- Search: catalogue type, recording-version chips, duration chips, and suggested searches. Unavailable results can offer a corrected spelling.
- Home: song options in the recommendation list include **Less like this**.
- Home → **Made for you**: open a mix to play it or **Save mix** to retain a copy in your playlists. **Refresh mixes** checks candidate pools without replacing the week's existing discoveries. Morning/evening habits begin learning with version 0.7; earlier listening is not assigned invented times of day.
- Settings → Your discoveries: adjust **Familiar favourites ↔ New discoveries**, or reset negative feedback.
- Settings → Audio & transitions, or the player's **Audio controls** button: equalizer, bass, normalization, speed, gapless, and crossfade.
- Full player → Lyrics: fetch matching lyrics, follow the current line, tap a timed line to seek, or import an LRC/text file. **Earlier/Later** adjust timing in 250 ms increments.
- Song options → **Download** or **View artist**. The artist name in the full player also opens the artist page.
- Library → **Downloads** or **Insights**. Completed downloads can be exported to a location of your choice using **Save a copy**.
- Queue → **This listening session**: choose an autoplay mode. These controls do not change the saved familiarity/discovery slider. Automatic restores the normal session behaviour.

## Playback design

```text
Search → stable source track ID → queue entry
                                ↓
                    in-process source resolution
                                ↓
                  Media3 → original audio bytes
                                ↓
                  256 MB bounded disk cache

Current song has 20 seconds buffered → prepare next URL → cache its first 512 KB
```

Source IDs are stored separately from short-lived signed stream URLs. Resolved URLs and shared stream information have bounded in-memory lifetimes. Concurrent requests for the same source share a lookup. Cache keys distinguish selected quality and actual stream format/audio track so incompatible encodings cannot share cached bytes. Audio never passes through a separate server or `yt-dlp` process and is never re-encoded.

Preloading starts after the active player reaches ready state and has at least 20 seconds buffered, so it does not compete with startup. It can be disabled, respects metered-network preferences, and is cancelled when the active track changes or playback pauses. Source lookups have network timeouts. Search work uses bounded background parallelism; SQLite reads/writes and queue persistence run away from the main thread. Position updates are collected only by player components while visible. Connectivity comes from one OS callback rather than polling a server.

## Project map

| Location | Purpose |
| --- | --- |
| `ui/Theme.kt` | Pastel colours and typography; easiest place to reskin |
| `ui/Screens.kt` | Home, search, library, settings, and collections |
| `ui/Components.kt` | Reusable artwork, rows, empty states, and errors |
| `ui/Player.kt` | Mini player, full player, queue |
| `ui/MeloViewModel.kt` | Screen state, search lifecycle, library actions, player connection |
| `data/MusicRepository.kt` | Catalogue search and collection pagination |
| `data/Models.kt` | Models, matching/ranking, duration formatting |
| `data/LibraryStore.kt` | Local SQLite library and preferences |
| `data/QueueStore.kt` | Atomic queue persistence |
| `data/SourceInfoStore.kt` | Shared in-memory source metadata |
| `data/Discovery.kt` | Typo matching, version/duration filters, and personal recommendation ranking |
| `data/PersonalDiscovery.kt` | Daily/weekly/time-of-day/repeat mixes, deterministic ranking and durable snapshots |
| `data/CatalogueCache.kt` | Bounded, atomic metadata snapshots for weak/offline connections |
| `data/NetworkMonitor.kt` | Validated network and network-switch signals |
| `data/Lyrics.kt` | LRC parsing, lyrics lookup, import, cache, and offsets |
| `ui/ListeningFeatures.kt` | Lyrics and audio controls |
| `ui/LibraryFeatures.kt` | Artist pages, downloads, listening insights, and session controls |
| `data/Downloads.kt` | Android transfer integration, durable download journal, offline-file lookup |
| `data/Insights.kt` | Calendar periods, dated listening summaries, artist matching |
| `data/Radio.kt` | Song identity, session signals, radio ranking and session modes |
| `playback/AutoQueue.kt` | Autoplay replenishment and session-mode queue updates |
| `playback/AudioEngine.kt` | Stream selection, URL reuse, cache, prefetch |
| `playback/MeloAudioProcessor.kt` | Per-decoder PCM equalization, bass, loudness, and peak protection |
| `playback/CrossfadePlayer.kt` | Stable session player, focus ownership, and overlapping decoders |
| `playback/PlaybackService.kt` | Background session, playback, timer, queue restoration |
| `playback/ConnectionRecovery.kt` | Bounded load retries and position-preserving reconnect recovery |

Kotlin sources are under `app/src/main/java/app/melo/`.

## Verification and practical limits

See `artifacts/VALIDATION.md` for the checks run on this build and their results. Tests cover ranking, URL validation, persistence, queue restoration, and navigation. Local Android rendering tests save screen captures under `app/build/outputs/ui/` when supported by the test runtime.

This is a working first version, not a measured performance victory over Riff. Its native architecture removes desktop and process-launch overhead, and its caches/preloading avoid redundant work. A fair comparison still requires the same tracks, network, device, and cold/warm runs of both apps. Benchmark tap-to-first-audible-frame, skip latency, dropped frames, memory, battery, and transferred bytes on a physical phone.

YouTube access uses the independent NewPipeExtractor integration rather than an official YouTube API. Provider changes, bot checks, regional restrictions, sign-in requirements, or missing streams can interrupt search, playback, or downloads. Only completed downloads and accessible local imports are promised as offline sources; partial playback-cache entries are not downloads. Retrying a failed download resolves a fresh audio URL. Discovery ranks provider radio candidates and the user's library on the device. Spotify account/playlist import and synced accounts are not included.

Insights record real listening time rather than the media position, so pauses and seeking do not inflate totals. Active playback checkpoints every 30 seconds and flushes the remainder on a normal track change or service shutdown. An abrupt process termination can lose up to one checkpoint interval of insight time. Calendar periods use the device's local date; Clear history also clears insights. Session controls last for the current playback-service session and return to Automatic after a service restart.

LRCLIB matches title, artist, and duration; some recordings have only plain text or no match. Importing a lyric file remains available in that case. Crossfade and gapless results depend on source readiness and decoder/output compatibility. Crossfade is optional and uses an additional decoder near transitions. Normalization estimates level during playback with a bounded gain range; it is not offline whole-track LUFS analysis. Effects require Media3's PCM processing path rather than audio passthrough/offload. Physical-phone listening and battery checks remain necessary.

Listening history, time-of-day habits, personal mixes, feedback, likes, playlists, and queue metadata stay on the device. Search, autocomplete, and playback contact the source provider; artwork requests contact its image servers. Opening online lyrics sends title, artist, and duration to LRCLIB. No analytics service or application backend is included. Android backups are disabled for this preview. A long outage still requires downloaded/imported or fully cached music; metadata snapshots cannot replace missing audio. Physical-phone reconnect, battery and output-device testing remains necessary.

## License

GPL-3.0-or-later. See `LICENSE` and `THIRD_PARTY_NOTICES.md`. NewPipeExtractor requires GPL-compatible distribution of the combined application. This project contains no Riff source code.
