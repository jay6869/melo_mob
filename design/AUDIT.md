# Melo · Liner Notes audit

Baseline: Android 0.7 and Windows 0.6. The Android rendering suite passed before changes; 45 existing captures are preserved in `artifacts/liner-notes/before/`. The checkout initially had no Git repository, so source and screenshots were preserved as local snapshots first. A local repository was initialized for the final source and screenshot checkpoint.

The strongest existing decisions are the Instrument/Outfit pairing, warm paper, restrained ink, and real listening data. Preserve these. The current Home spends its first viewport introducing itself and repeating Search. Library shows collection size before offering something useful to do. Repetition of a title, rule, and list gives unrelated screens equal emphasis. The player feels detached from the page because it is hosted in a separate Material sheet window.

Additional findings from code and baseline rendering:

- Colour extraction executes a second Coil request. Derive tones from the artwork already loaded instead, so the redesign adds no artwork requests.
- Choice and primary buttons allow 40/44dp heights. Expand interactive targets to 48dp while allowing text to grow with font scale.
- Mini-player foreground is obtained by reversing the app palette, rather than measuring the derived background. Dynamic colour needs explicit contrast pairs.
- Progress is already scoped to player components; preserve that boundary. Ambient motion belongs in drawing/layer transforms, not an app-wide timer or React render loop.
- Search categories currently represent separate provider searches. Group only results already supplied/cached; do not fan out requests simply to populate decorative sections.
- Android has no navigation history between feature screens. The equivalent typed stack can retain the existing ViewModel data and avoid refetching on a visual transition.

Design decisions: one hero per screen; four named mix colours; liner-note metadata; illustrated actionable first-run states; a single player surface whose art and capsule interpolate continuously; lyrics as a mode of that surface; visible session controls; spatial routes and accessible alternatives to gestures. Tablet layouts divide twelve columns between browsing and the listening surface at 840dp.

Verification: generated-token parity, computed contrast over all themes and sampled artwork hues, existing behaviour tests, new navigation/gesture/state tests, 200% font-scale rendering, reduced-motion rendering, desktop keyboard/renderer checks, and packaged builds. Real-device TalkBack, predictive-back edge gestures, frame timing, cold-start timing, blur cost, audio hardware, and ten-second first-play timing require a connected phone and cannot be certified by host rendering tests.
