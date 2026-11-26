# Android 0.9.0 · Song radio and streaming recovery

The Android live check built a 24-song station from Sade’s “Smooth Operator (Single Version)”. Media3 recognised the audio containers and read 64 KiB from both the seed and “Just the Two of Us (Edit)”. After changing the simulated default-network identifier, the test checked that Melo requested a fresh source and read audio starting at byte 524,288. Both requests used the host’s internet connection. No physical phone was attached for an audible playback or Wi-Fi to cellular handoff test.

The app interaction test opened Song radio from the full player, started a matching local recording, and checked the original song attached to the queue. Separate tests cover selection from offline music, filtering duplicates and dismissed recordings, and retaining the original song as autoplay adds tracks.

# Android 0.8.1 · Playback source navigation and resource use

Date: 1 November 2026, Asia/Colombo. Android: `app.melo`, `0.8.1-preview`, version code 9. Windows remains at 0.8.0; its source and binaries were not changed.

- **Navigation:** the player and tablet pane link the album, remote playlist, saved playlist or personal mix to its actual identity. Queue entries retain that identity through track changes, reordering, removal/Undo and queue persistence. The original loaded collection is reused after browsing elsewhere. A cold restart can use catalogue cache and the source's queued tracks while refreshing. Old queue files remain compatible; missing or malformed identity does not create an invented link. Deleted saved playlists are handled without interrupting playback.
- **Resource work:** paused playback performs no periodic UI progress reads; seeks still publish immediately. Hidden activities stop the sleeve drift and now-playing bars, and lifecycle subscriptions stop progress and artwork observation. Bar heights and capsule progress are read during drawing, avoiding animation-driven recomposition. Queue metadata is reused until timeline/metadata changes; each entry is read once per snapshot, with repeated source identities decoded once. Unreachable detail pages and their saved screen state are released after navigation transitions. Existing audio quality, effects, decoder and buffering settings are unchanged.
- **Checks:** all 123 local Android tests passed; five opt-in live-provider cases skipped (128 total), zero failures/errors. New tests cover source metadata/persistence/legacy compatibility, queue Undo identity, all-theme accessible headings, actual player-to-playlist/album navigation, and selecting another source-album song. A simulated paused minute adds no progress reads, while a seek updates immediately. A 100-entry queue snapshot reads each entry once and shares its decoded source identity. The full Android lint and shrunk preview build passed; lint reports zero errors and 23 existing warnings. APK signature verification passed with the existing development certificate.
- **Evidence:** current player renders in Light, Dark and AMOLED and the source-navigation captures are in `artifacts/android-0.8.1/ui/`. These are labelled local test fixtures. Build/lint/signature/device logs are in its `logs/` folder, and current XML results are in `artifacts/android-test-results.zip`. `artifacts/Melo.apk` and `artifacts/Melo-0.8.1-preview.apk` are the new Android build. The source archive includes the updated Android code alongside unchanged Windows code; 0.8.0 source and test archives are retained for reference.
- **Device limits:** `adb devices -l` found no attached phone. Total RAM/CPU savings, physical sound output, real-device frame timing and TalkBack remain unmeasured. The test results establish the removed work and navigation behaviour; they do not establish a percentage reduction on a phone.

Reproduce with `:app:testDebugUnitTest :app:lintDebug :app:assemblePreview`. No new runtime dependency, network probe, analytics or asset service was introduced.

---

# Historical validation · Melo 0.8 · Liner Notes

Date: 29 October 2026, Asia/Colombo. Android: `app.melo`, version `0.8.0-preview`, code 8, minSdk 26. Windows: `0.8.0`, x64.

## Current checks

- **Android:** 117 passed, zero failed/error cases, five opt-in live-provider cases skipped (122 cases total). This includes the existing search, recommendation, connection-recovery, persistence, download and audio tests, plus navigation, player interruption/swipes, queue reorder/remove/Undo/provenance, live settings, first-run retry, 200% font scale, reduced motion and tablet rendering.
- **Contrast:** all shared theme text/control checks passed. The renderer tests also check 540 artwork hue/lightness/theme combinations and computed player metadata pairs. The checked pairs meet AA; these tests are not a substitute for a device accessibility walkthrough.
- **Android lint:** zero errors, 23 warnings. Remaining warnings concern pinned dependency versions, existing manifest declarations and existing KTX style suggestions. The build does not update dependencies.
- **Android package:** the shrunk preview built successfully. APK signature verification passed with the same development certificate as 0.7 (`c9aaa92fabf737fd94a1fa06960f9a97b49dafb9032a99ba927db0c43592f512`). It is a development-signed preview, not a production-store signature.
- **Windows:** all 13 local tests passed, including transfer integrity, concurrency, pause/resume, fresh-link recovery, restart recovery, shared-token parity and theme contrast. Both development and packaged-app interaction checks passed: imports, playback, seek, favourites, playlists, three themes, mini-player, downloads, insights, restart persistence and isolated renderer. The expanded checks also exercise the sleeve panel, imported lyrics and reduced motion. The installer and portable ZIP built successfully; they are unsigned previews.
- **Evidence:** 45 preserved Android baseline captures, 81 current Android renders and 13 Windows renders are in `artifacts/liner-notes/`. `index.html` groups the before/after evidence by phase. Windows captures wait for view transitions to finish; the collector rejects blank images. Some historical component/player baseline variants were never captured and are labelled as missing.
- **Scope:** 29 protected service/data files were compared with the pre-overhaul hashes. Recommendation, playback, transfer services and Windows backend files match. The one changed data file adds deletion of a single recent query for the new removal chip; there is no schema migration. ViewModel changes expose UI state, retain route snapshots and call the existing queue/media APIs.
- **Privacy:** no new account, backend, analytics, runtime font/asset fetch or network probe. Artwork colour/ambient rendering reuses images already loaded. Search grouping uses returned/cached categories instead of automatic provider fan-out. Mood and artist starting points use the existing catalogue API on user action.

## Device checks and boundary

No Android phone or emulator was attached. Physical TalkBack order in sheets, predictive-back edge gestures, sound output/effects, battery use, cold-start timing, sustained 60fps, the artwork blur's 2ms budget and first audible music within ten seconds remain unmeasured. Rendering and pointer tests establish layout and control behaviour, not those hardware results. The connected-device playlist/sheet test remains available in `app/src/androidTest/`.

Android's existing DownloadManager integration supports system-managed waiting, progress, cancellation and retry. Manual pause/resume would require changing the download engine, so the UI does not offer a nonfunctional button. Windows retains its existing manual pause/resume implementation.

Reproduce the Android checks with `:app:testDebugUnitTest :app:lintDebug :app:assemblePreview`. Windows uses `npm test`, `npm run test:ui` and `npm run package`; the packaged check sets `MELO_TEST_EXE` to the built executable. Logs are in `artifacts/liner-notes/logs/`, with XML results in `artifacts/android-test-results.zip`. SHA-256 values for the deliverables are in `artifacts/SHA256SUMS`.

---

# Historical validation · Android 0.7 / Windows 0.6

The following record predates the 0.8 interface work. Its counts and package versions are historical; the current results are listed above.

Date: 28 October 2026. Android package: app.melo, version 0.7.0-preview, code 7. Windows remains version 0.6.0, x64; its source/resources and delivered packages match all 342 pre-change file hashes. The Windows validation below was performed for the 26 October build and is retained as historical evidence.

## Android personal discovery and connection recovery

- Daily mix uses the familiarity/discovery setting, artist affinity, likes, listening, completion, replay and skip signals. Candidate ranking is deterministic for its date, deduplicates alternate uploads, and favours artist variety.
- Weekly discoveries excludes already-heard/liked recordings when generating the week's selections, uses local Mondays, and preserves the saved selection through the week. Negative feedback removes songs immediately. A saved week's songs can subsequently become familiar without disappearing from that week's snapshot.
- Morning/Afternoon/Evening/Late night mixes learn from actual time spent listening in those periods. The database upgrades from earlier versions without inventing historical time-of-day data. On repeat requires meaningful positive listening.
- Mixes contain up to 24 real recordings. Empty libraries have an honest empty state. The existing fonts, colours and three appearance modes are retained. New Home cards open a mix collection with normal song actions and Save mix, which creates a durable playlist copy.
- Four personal mix snapshots are stored separately from the 80-entry / 8-MB catalogue metadata cache so searches cannot evict them. Metadata expires after 14 days. Search/collection results display saved contents before refreshing and fall back on failure. Cached artist profiles and radio pools remain available; candidate lookups coalesce and reuse caches.
- Automatic discovery refresh runs only while Home is visible and follows an OS connectivity callback. Background playback does not continuously refresh discovery. There is no polling/probe server, analytics backend or transmission of the private listening profile.
- Playback aims for 30–90 seconds of buffer with a fast initial start. Next-song prefetch waits until the active track has 20 seconds buffered, respects the existing metered-network preference, and caches a bounded 512-KB prefix.
- Audio reads have no short whole-transfer deadline. Interrupted reads receive bounded retries; connection recovery retains the same track/position, reacts to validated network restoration, and cancels on a user pause or track change. Expired-link recovery remains in place. Permanent unavailable files are not treated as connection drops.
- Completed downloads are preferred for playback. Complete, length-verified audio cache entries bypass source extraction; partial cache entries do not count as offline-ready. Offline autoplay chooses completed downloads and imported files instead of repeatedly queuing unavailable streams.

104 local Android tests passed, with five opt-in live tests skipped. Checks include deterministic discovery/familiarity, unheard recording identity, feedback, real time-of-day learning, meaningful repeat listening, weekly stability, disk-cache bounds/expiry/corruption, offline restart, provider failure, database persistence, Home → mix → Save mix, all three themes, offline autoplay, bounded reconnect attempts, pause cancellation, retained position, and byte-for-byte reads from a complete audio cache. Android lint reported zero errors and 23 warnings.

A subsequent opt-in real-provider discovery check passed: search returned 20 songs, generated 23 unseen weekly recommendations, and restored the same weekly list and search results after an offline repository restart. The five connection/cache checks were rerun after the final cache-first playback change, including bypassing extraction while online. Merged reports contain 105 passed cases and four unrun legacy live cases.

No Android device was attached. Physical-phone network handoffs, sound output, battery use and comparative performance remain unmeasured. A long outage still requires downloaded/imported or fully cached audio; saved metadata is not a download.

## Android download optimization

- Two download slots, with source preparation deferred until a slot is available. Failed preparation immediately releases its slot.
- Existing queued work resumes after startup instead of being marked failed. Android continues to own system transfers and network waits.
- Expired or transient server failures receive at most two automatic retries, with fresh sources and 5/10-second backoff. Normal downloads reuse valid source information.
- Download progress polls every 1.5 seconds while observed by the UI and every eight seconds in the background. Completed files are not rechecked during each progress tick; they are checked when opening Downloads or using an offline source.
- Indexed offline lookup and structural journal comparisons reduce repeated scans and allocations. Progress remains in memory rather than rewriting the journal every tick.
- Existing settings, downloads and library data remain compatible. The 0.6 download behaviour remains covered by the current Android suite.

The earlier 0.6 build passed 82 local tests. The current counts above supersede that Android result. The APK is a minified preview signed with the same development key used for previous previews.

## Windows edition

The Windows installer and portable ZIP include Electron, the persistent NewPipe catalogue worker, and a checksum-verified Temurin Java runtime. Users do not need Java, Node, Android Studio or an emulator installed.

Desktop additions include a persistent/reorderable queue, recursive folder import with tags/artwork, multi-selection, sorting/filtering, batch pause/resume downloads, 1–4 transfer slots, bandwidth limits, progress/ETA, reconnects and restart recovery, keyboard/media shortcuts, tray controls, an always-on-top mini-player, M3U8 export and library backup export. The app also has artist/catalogue pages, three themes, audio controls, optional crossfade, lyrics and private listening insights.

The Windows transfer engine uses four-MB ranges, checks returned ranges and recording identity, preserves trusted partial files, and exposes only completed files as offline playback sources. It verifies expected sizes rather than claiming a provider checksum. Controlled tests compared every resulting byte with the original fixture data.

## Windows verification

- Eleven Node tests passed: fuzzy/version/duration ranking, artist-aware ranking, recommendation modes, durable library/insights, file naming/range parsing, bounded batch transfers, pause/resume byte accuracy, expired-link recovery, invalid ranges, interrupted-process recovery, and closing without waiting for source preparation.
- The Electron UI test passed import, actual local WAV playback, seeking, favourites, playlists, Light/Dark/AMOLED, mini-player expansion, downloads, insights, persistence after restart and renderer isolation.
- The same functional checks passed against the packaged Melo.exe using its bundled resources. Hidden packaged-window screenshots were skipped because the Windows compositor did not reliably capture those windows; visual captures came from the development executable using the same renderer.
- Both development and packaged builds passed live catalogue playback and seeking. The artist-aware search selected Yellow by Coldplay, the playback position advanced, and seeking to 30 seconds worked. Audio was muted during the checks.
- The independent catalogue-worker check returned 20 real songs and readable WebM Opus audio. The worker also builds independently of the Android SDK.
- Application icon/version metadata and required application, font, runtime and dependency licences are included.

Windows installer execution/installation, other computers, Bluetooth/audio hardware, global keyboard hardware, battery use and comparative performance against Riff were not measured. The Windows preview is unsigned. The installer is approximately 157 MB; the portable ZIP is approximately 203 MB. Codec support and online availability depend on Chromium and the source provider. Android and Windows libraries do not automatically sync.

## Delivered files

- Melo.apk: updated Android preview.
- windows/Melo-0.6.0-Windows-x64.exe: Windows installer.
- windows/Melo-0.6.0-Windows-x64.zip: portable Windows folder; extract everything and run Melo.exe.
- Melo-source.zip: combined Android and Windows source, tests, wrapper/build configuration, dependency lockfiles, runtime download script and licences. Build caches, node_modules, generated runtime binaries and machine-specific SDK settings are excluded.
- SHA256SUMS: checksums for the APK, installer, portable ZIP and source archive.
- verified-build.log, windows-build.log, windows-unit-tests.log, windows-packaged-ui.log and windows-packaged-online.log: validation evidence.
- android-test-results.zip: merged Android JUnit reports from the full local suite and final connection/live checks. android-previews/: rendered discovery cards in all three themes and Home after saving a mix, using synthetic test songs. Opening the collection and its Save mix action were also verified through UI interactions.
- windows-previews/: actual Windows app captures using synthetic local music and a live catalogue view. Listen, Library, mini-player and catalogue views were visually inspected.

See desktop/README.md for controls, shortcuts and source build instructions. Earlier screenshots and RECOMMENDATION-FIX.md document previous updates.
