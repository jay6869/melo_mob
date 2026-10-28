# Motion and material

`tokens.json` is the source for Kotlin values, CSS custom properties and desktop token data. Run `node design/generate-tokens.cjs`; `--check` detects drift. Values are generated at build time, never parsed during app startup.

The four timings are 120 / 200 / 320 / 450ms. Entrances decelerate; exits accelerate. Touch-driven surfaces use springs, and the player transition is seekable in both directions. Only the six leading list items may stagger, by up to 30ms each. An OS Remove animations change takes effect without relaunching. Desktop follows `prefers-reduced-motion`.

Artwork is sampled from the bitmap already loaded for display, never through an extra request. A 48px analysis produces a bounded cached tonal ramp. Foreground pairs are calculated, including both wash and surface, rather than assuming a green will remain readable. AMOLED surfaces remain black; colour appears as artwork light and rims. Film grain is a cached texture; ambient movement uses layer transforms and stops under reduced motion. Device GPU cost remains a measurement, not a guarantee from the renderer test.

Touch targets start at 48dp. Rectangles share the artwork radius; actions are pills. The only shadow belongs to player artwork. Haptics are a tick for selection, a confirmation for like/save, and a longer pulse for opening a menu. Gesture actions also have labelled accessible controls.
