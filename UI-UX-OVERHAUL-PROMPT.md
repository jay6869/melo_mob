# Melo — UI/UX Overhaul Brief

> Paste everything below the line into your coding agent. It is written to be run inside this repository.

---

## Role

You are a principal product designer and design engineer. You have won Awwwards Site of the Day several times and shipped consumer audio products used by millions. You care about typography, motion and restraint as much as about the sixth tap of a tired user at 1 a.m. You write production Kotlin/Compose and React yourself. You don't hand off mockups.

Your job: take **Melo** from a tidy, tasteful first version to an award-calibre music app that feels made by hand. The goal is a product people screenshot and keep open, not a reskin.

## What Melo is (read before touching anything)

- A private, on-device music player: YouTube Music catalogue search (NewPipeExtractor), background playback, downloads, local imports, likes/playlists, personal mixes (Daily, Weekly discoveries, time-of-day, On repeat), radio/autoplay session modes, lyrics (LRCLIB), EQ/crossfade/normalisation, sleep timer, listening insights. No accounts, no backend, no analytics.
- **Android**: Kotlin + Jetpack Compose + Material 3, minSdk 26. UI lives in `app/src/main/java/app/melo/ui/`:
  - `Theme.kt`: palette (Light / Dark "pastel black" / AMOLED), type scale, shapes
  - `Components.kt`: Artwork, SectionTitle, TextTabs, Choice, InkButton, TrackRow, NowPlayingBars, LikeIcon, EmptyState, ErrorCard
  - `Screens.kt`: app shell and navigation, Listen, Search, Library, Settings, dialogs, collection sheet
  - `Player.kt`: MiniPlayer, PlayerSheet, QueueSheet
  - `LibraryFeatures.kt`: Artist, Insights, Downloads, SessionModePicker
  - `ListeningFeatures.kt`: Lyrics, Audio controls, sliders and switches
  - `ArtworkColor.kt`: artwork-derived tones (`ink`, `strong`, `wash`)
- **Windows**: Electron + React 19 + Vite + Phosphor icons. `desktop/ui/src/app.jsx`, `Player.jsx`, `style.css` (~2,000 lines, its own tokens).
- Rendering tests save screenshots to `app/build/outputs/ui/` in all three themes. Use them as your before/after evidence.

## Honest audit of the current design

What's already good, so keep it:
- The type pairing. Instrument Serif for display, Outfit for UI, tabular figures for times. It has character.
- The paper-and-ink idea: warm off-white paper, a near-black ink, the mini player as "the one dark object on the page".
- Artwork-derived colour in the player, press-scale feedback, haptics on transport controls, the heart pop, now-playing bars that rest when paused.
- Calm, truthful copy ("Empty mixes are not filled with invented songs").

What holds it back:
1. **It's timid.** Every screen is the same thing: big serif title, hairline, list. No rhythm, no scale contrast between sections, no single moment that makes you go "oh". It reads as an elegant template, not a point of view.
2. **Empty states are most of the product on day one, and they're voids.** A new user gets "0" in a black square, three paragraphs of "will show up here", and Library is about 70% blank screen. First run is where people decide to keep an app.
3. **Home duplicates Search.** The "Evening" greeting plus search field takes the whole first viewport, and the Search tab opens with the same field and a plain "Try" list.
4. **No spatial model.** Screens are boolean flags behind a 220 ms crossfade (`Screens.kt` `screen` string). Artist, Downloads, Insights, Lyrics, Settings and Audio all appear the same way, from nowhere. There's no shared-element continuity, no predictive back, and the mini player → full player jump is a stock `ModalBottomSheet`.
5. **The player is a default layout.** Centred art, title, slider, five buttons, a row of four labelled icons that looks like a settings strip. "Playing from: YouTube Music" names the provider instead of the context (which mix, playlist or album). No gestures: you can't swipe art to skip or drag down to dismiss with physics.
6. **Colour is underused.** Sage, lilac, peach, butter and rose exist only as monogram placeholders. The accent green is barely distinguishable from muted text in dark mode. Light, Dark and AMOLED differ only in surface values.
7. **Generic Material leaks through.** AlertDialogs for the sleep timer and "Add to playlist", dropdown menus for queue reordering (Move up / Move down instead of drag), stock linear progress bars.
8. **Features are buried.** Downloads and Insights are two text links at the top of Library. Settings is a sliders icon on Home. Session modes hide inside the queue sheet. Lyrics are one tap away but feel like a separate app.
9. **Two design systems.** Desktop re-implements tokens by hand in CSS, so the platforms will drift.

## Design thesis: "Liner Notes"

Melo should feel like holding a beautiful record sleeve that changes with whatever you're playing.

- **Editorial confidence.** Big typographic gestures, real scale contrast, asymmetric layouts and generous negative space that's intentional, not leftover. Think gallery catalogue and record sleeve, not dashboard.
- **The artwork is the environment.** Whatever is playing sets the light: tone, tint, grain and motion. When music stops, the app falls back to quiet paper.
- **Motion carries meaning.** Every transition answers "where did this come from, where did it go". Nothing animates just for decoration.
- **Honest and personal.** The app knows your listening, but it's private. It shows its reasoning ("Because you played X at night") and never invents.
- **One hero per screen.** Each screen has a single dominant element, and everything else steps back.

Signature moments. These are what get the award, so build them well:
1. **The morph.** The mini-player capsule expands into the full player as one continuous shared-element transition: art grows into place, title re-sets from Outfit to Instrument Serif, the capsule's ink becomes the player's wash. It's interruptible and gesture-driven both ways.
2. **Living sleeve.** The full player background is a slow, low-contrast field generated from the artwork palette, with a subtle film grain. It reacts gently to playback (it breathes on pause and drifts while playing) and never distracts. On API 31+ use `RenderEffect` blur, below that a pre-blurred bitmap or gradient mesh. It must stay still under reduced-motion settings.
3. **Typeset lyrics.** Synced lyrics set like a poem: the current line in display serif at large size, past lines receding in opacity and scale, tap a line to seek. It switches into this from the player with no screen change, as a mode of the same surface.
4. **The first five minutes.** Onboarding without a wizard: the empty Home invites you to pick three moods or artists, starts playing within one tap, and visibly builds "Made for you" as you go.

## Design system (rebuild first, then the screens)

Create a single source of truth for tokens and use it everywhere. No hard-coded `dp`, colour or duration values in screens.

**Typography**
- Display: Instrument Serif (regular and italic only, never synthetic bold). Use italics as an accent voice for context words like "*for tonight*" and "*on repeat*".
- UI: Outfit, variable weights 400–700.
- Labels and metadata: keep the mono `labelSmall` idea, but promote it to a deliberate "liner note" voice for sources, bitrates, timestamps and counts. Uppercase, tracked, small.
- Define a modular scale (about 1.25 ratio) with a dramatic top end for hero titles (72–96sp on phones where the content allows). Specify line heights and tracking for each step. Respect system font scaling up to 200% without layout breakage.

**Colour**
- Keep paper/ink as the neutral base for all three themes.
- Give the pastels jobs: each personal mix and library section gets one (Daily = butter, Weekly = lilac, Night = a deep version of rose…), used for covers, chips and the section's ambient wash.
- Dynamic layer: extend `ArtworkColor.kt` to produce a full tonal ramp (wash, surface, strong, on-strong, ink) per track, with WCAG AA contrast guaranteed by computation, not hope.
- Fix the dark accent. Text and interactive colours must meet AA (4.5:1 body, 3:1 large text and icons) in Light, Dark and AMOLED.
- AMOLED gets its own personality: true black, artwork colour used only as light (glows and rims), no grey cards.

**Space, shape and elevation**
- 4dp base grid. Keep the shared `Gutter`, and add a 12-column layout for tablets/foldables (`widthIn(max = 760.dp)` today; design real two-pane layouts for ≥ 840dp).
- Shape language: soft rectangles for art (one corner radius family), full pills for actions, and nothing in between. No shadows except the player artwork. Hierarchy comes from tone and scale.

**Motion** (document it as tokens)
- Durations: micro 120 ms, small 200 ms, medium 320 ms, large 450 ms. Springs for anything the finger touches.
- Easing: emphasised decelerate for entrances, standard accelerate for exits.
- Rules: every navigation is spatial (push/pop, sheet up/down, shared element). Use predictive back on Android 14+. Lists stagger in by at most 30 ms per item and at most 6 items. Every animation respects "Remove animations" and reduced motion.

**Iconography and feedback**
- One icon family, rounded and consistent with Outfit. Custom-draw the signature glyphs: play/pause morph, like, now-playing bars.
- Haptics map: tick for toggles, confirm for like and save, a heavier pulse for a long-press menu. Keep what exists, but make it systematic.

## Information architecture and navigation

- Bottom nav stays at three destinations (**Listen, Search, Library**), but the tabs get an icon, a label and an animated indicator that slides between them. The mini player sits above it as the ink capsule.
- Replace the boolean-flag navigation in `MeloApp` with a real back stack (Navigation Compose with type-safe routes, or an equivalent you justify). Artist, Collection, Downloads, Insights, Settings, Audio and Lyrics get proper routes with shared-element transitions from the element that opened them: artist name → artist hero, cover → collection header.
- Promote what's buried. Downloads become a filter or section in Library with a live progress chip on the tab while a transfer runs. Insights becomes a card in Library and in Listen ("Your week: 6h 12m"). Settings moves to a profile/gear entry in Library's header. Session modes become visible chips in the player's "Up next" area.

## Screen-by-screen direction

**Listen (Home)**
- Hero: time-of-day greeting set huge, with the italic context line ("*Evening — slow and warm*"), and directly beneath it the single best thing to play now as a large playable card. Drop the duplicate search field and use a compact search affordance in the header instead.
- "Made for you": a horizontal row of distinct mix covers, generative and typographic, each in its assigned pastel with its name in display serif. Each card shows its basis in one line.
- "Jump back in", recent history and related discoveries follow with varied layouts (large card, then grid, then list) so scrolling has rhythm.
- First-run state: a playful mood/artist picker that plays something within one tap. No paragraphs of "will appear here".

**Search**
- Focus-first: the field is the hero and lifts into place with a shared transition from the Listen header.
- Before typing: recent searches as removable chips, plus browse tiles for moods and genres (typographic, coloured). The current "Try" list becomes these.
- While typing: instant results grouped as Top result (large) → Songs → Albums → Artists → Playlists, instead of forcing a tab choice first. The type tabs become filter chips. Advanced options (version, duration) go in a bottom sheet with clear active-filter chips.
- Pasted YouTube links get a distinct "Play this link" card.

**Library**
- Header: "Library" in display serif with stats in liner-note mono ("212 songs · 14 playlists · 3.1 GB offline").
- Segmented filter chips (Liked, Playlists, Downloaded, On device, Recent) plus sort and grid/list toggle.
- Liked Songs gets a generated cover, not a "0". Playlists get mosaics. Downloads get live progress rings and pause/resume.
- Empty states are illustrated and typographic, each with one clear action, and use the section's pastel.

**Full player**
- Context header: "From *Daily mix*" or "From *Album name*". The provider moves to the liner-note line along with quality (`state.quality`).
- Art: large, swipe left/right to skip with a parallax peek of next/previous, double-tap to like with a heart burst.
- Title in display serif, artist tappable with an underline on press.
- Custom scrubber: thicker on touch, shows the time bubble while dragging, and a waveform or progress texture if it's cheap to compute. Otherwise keep it clean.
- Transport: play/pause as a morphing glyph inside a shape that subtly reflects the playback state.
- Secondary actions become a compact, tasteful tool row (Lyrics, Sound, Timer, Queue) with an active state for timer and EQ.
- Scrolling down reveals "Up next", lyrics preview and artist card on the same surface, so it reads as one continuous object.
- Drag-down to dismiss with velocity physics back into the mini player.

**Queue**
- Drag-to-reorder with a handle, haptic ticks and auto-scroll. Swipe to remove, with undo in a snackbar.
- Clear sections: Now playing, Next from you, Autoplay (with its "Songs like X" reasoning and session-mode chips inline).

**Lyrics**
- The typeset mode described above. Adjustable offset, plain-text fallback set beautifully, and import as a quiet secondary action. It's a player mode, not a separate screen.

**Artist**
- Full-bleed hero: artist image, or a typographic poster when there is none, with the name in huge serif that collapses into the top bar on scroll. Below it: Play / Shuffle, then top songs, your favourites, albums (horizontal), and a liner-note line about your history.

**Insights**
- Make it an editorial "issue": big numbers in display serif, a day-by-day activity strip, top artist with art, and period navigation as swipeable pages. Use charts only where they explain something. Keep the honesty notes about what's measured.

**Settings and Sound**
- Grouped, scannable settings with live previews: the theme picker shows real mini-renders, the EQ shows a curve you can drag. Replace stock dialogs (sleep timer, add to playlist, new playlist) with custom bottom sheets that match the system.

**States everywhere**
- Loading: skeletons that match final layout, not spinners. Cached content shows immediately with a subtle "refreshing" liner note.
- Offline: a persistent, calm banner, with unplayable items visibly dimmed and explained, never hidden.
- Errors: one sentence on what happened plus one action. Keep the current honest tone.

## Windows (desktop)

- Share the same tokens. Generate `tokens.css` (custom properties) from one source (e.g. a JSON in the repo) that also generates the Kotlin `Theme.kt` values, and refactor `style.css` onto them.
- Desktop layout: left sidebar (Listen, Search, Library, playlists), centre content, and a collapsible right panel for Now playing / Queue / Lyrics. The player bar at the bottom uses the same ink capsule language.
- Add hover states, focus rings, keyboard shortcuts shown in tooltips, and context menus on right-click. The living-sleeve background and morph transition get desktop equivalents (View Transitions API where Electron supports it).

## Non-negotiables

- **No feature regressions.** Every feature in `README.md` must stay reachable in the same number of taps or fewer. Don't touch data, playback or download logic except where the UI needs a new state exposed.
- **Truthfulness.** Never show fake songs, fake counts or placeholder content as if it were real. Mix cards show their real basis.
- **Accessibility.** AA contrast in all three themes. Touch targets ≥ 48dp. Content descriptions on every control. TalkBack order makes sense in the player and queue. Full support for font scaling and reduced motion.
- **Performance.** No jank on a mid-range phone: 60 fps scroll, no recomposition storms from progress updates (keep progress reads scoped as `MiniPlayer` does now). Artwork blur and grain cost under 2 ms per frame, or fall back. Cold start must not get slower.
- **Privacy.** No new network calls and no third-party fonts or assets fetched at runtime.
- **Code quality.** Match the existing style: small composables, short KDoc that explains intent, no dead code. Keep existing tests green and update UI tests and screenshots for new layouts.

## How to work

1. **Audit.** Run the existing UI rendering tests, collect the current screenshots in all three themes, and write a one-page audit with your own findings added to the ones above.
2. **Tokens and components.** Rebuild `Theme.kt` and `Components.kt` (and desktop `tokens.css`) first. Show a component sheet screenshot: type scale, colour ramps in all themes, buttons, chips, track rows, cards, sheets.
3. **Navigation and motion skeleton.** Real back stack, shared-element transitions, the mini → full player morph.
4. **Screens.** In order: Player → Listen → Search → Library → Queue → Lyrics → Artist → Insights → Settings/Sound → dialogs.
5. **States pass.** Empty, loading, offline and error for every screen.
6. **Desktop parity.**
7. **Polish pass.** Timing, haptics, contrast checks, TalkBack walkthrough, font scale at 200%, reduced motion.

After each phase, show before/after screenshots (Light, Dark, AMOLED) from `app/build/outputs/ui/`, list what changed and why, and flag anything you couldn't verify on a real device.

## Definition of done

- A stranger can open Melo for the first time and be listening to something they like within 10 seconds.
- Each of the four signature moments works, is interruptible, and respects reduced motion.
- Every screen has a clear hero and passes AA contrast in all three themes.
- Android and Windows share one token source and feel like the same product.
- All existing tests pass, updated screenshots are committed, and `README.md` describes the new navigation.
