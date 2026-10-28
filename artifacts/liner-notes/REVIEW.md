# Melo 0.8 · Liner Notes review

Open [the before/after gallery](index.html). It contains the preserved baseline, component specimens, player and feature screens, all three themes, 200% type with reduced motion, tablet layouts and Windows captures. The original Android render output remains in `app/build/outputs/ui/`.

![Listen in Light, Dark and AMOLED before and after](listen-comparison.png)

| Phase | What changed and why | Evidence |
| --- | --- | --- |
| Audit | Saved the original source and 45 Android captures. Identified repeated screen structure, empty first-run views, undersized targets and duplicate artwork requests. | `design/AUDIT.md`, `before/` |
| Tokens and components | One source generates Kotlin, CSS and desktop values. The enlarged type scale, pastel roles, 48dp controls and measured artwork ramps establish hierarchy and readable dark accents. | `after/liner-components-{light,dark,amoled}.png` |
| Navigation and player | Typed routes retain artist/collection snapshots. Spatial navigation, a seekable capsule/sleeve scene, artwork gestures, a settling ambient field and lyrics mode give screens an origin and preserve context. | `after/liner-player-*.png`, `LinerInteractionTest`, `NavigationStateTest` |
| Screens | Listen starts with music; Search groups available results; Library promotes downloads and insights. Artist, insights and sound have distinct layouts. Queue gestures have accessible alternatives and Undo. Stock alert/menu flows became matching sheets. | Matched screen pairs in the gallery |
| States and access | Layout-matched skeletons, retained cached contents, offline availability labels, retry actions, live settings, reduced motion and 200% font renders. Tablet browsing and listening use two panes. | `after/liner-*-font-200-reduced.png`, `after/liner-tablet-*.png` |
| Windows | Shared tokens, editorial first-run covers, sleeve/queue/lyrics panel, capsule footer, supported view transitions, focus rings, a trapped dialog focus order and the existing desktop controls. | `windows-before/`, `windows-after/`, packaged-app test log |

The screenshots contain clearly labelled local rendering fixtures, not an invented catalogue shipped with Melo. Earlier fixtures and time-of-day headings differ from the new captures. There was no old component sheet or AMOLED full-player capture; the gallery labels those missing baselines instead of fabricating them.

The Android data/playback/download service files and Windows services were checked against 29 saved hashes. The sole data-file change is removal of one recent search when its delete chip is pressed. Recommendation, playback and transfer engines are otherwise preserved.

Android's existing DownloadManager integration exposes progress, system-managed waiting, cancel and retry. Manual pause/resume would require transfer-engine work, outside the brief's UI-only boundary. Windows retains its existing manual pause/resume controls.

Host checks do not establish a phone's frame rate, cold-start time, blur cost, TalkBack order in actual windows, predictive-back edge feel, audio output or time to the first audible song. No phone/emulator was connected. Native sheet-window interactions and the ten-second/60fps/2ms targets remain device verification items. See [the complete validation record](../VALIDATION.md).
