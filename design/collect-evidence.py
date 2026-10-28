"""Collect actual renderer output and create a local, network-free review gallery."""
from pathlib import Path
from shutil import copy2
import html
from PIL import Image, ImageDraw, ImageFont, ImageStat

root = Path(__file__).resolve().parents[1]
review = root / "artifacts/liner-notes"
after = review / "after"
windows = review / "windows-after"
after.mkdir(parents=True, exist_ok=True)
windows.mkdir(parents=True, exist_ok=True)
themes = ("light", "dark", "amoled")
prefixes = ("melo-listen", "melo-search", "melo-library", "melo-settings", "melo-artist", "melo-insights", "melo-downloads", "melo-lyrics", "melo-personal-discovery", "melo-session")
names = {f"{prefix}-{theme}.png" for prefix in prefixes for theme in themes}
names.update(name + ".png" for name in ("melo-listen", "melo-search", "melo-library", "melo-discovery-collection", "melo-search-advanced", "melo-audio-controls", "melo-transitions", "melo-compact-track", "melo-compact-sound"))
for source in (root / "app/build/outputs/ui").glob("*.png"):
    if source.name in names or source.name.startswith("liner-"):
        copy2(source, after / source.name)
for source in (root / "artifacts/windows-previews").glob("*.png"):
    if max(ImageStat.Stat(Image.open(source).convert("RGB")).var) < 1:
        raise RuntimeError(f"Blank Windows capture: {source.name}; rerun the screenshot test before collecting evidence.")
    copy2(source, windows / source.name)

def image_card(folder, name, label):
    file = review / folder / name
    if not file.exists():
        return f'<figure><div class="missing">Not captured in the baseline</div><figcaption>{html.escape(label)}</figcaption></figure>'
    return f'<figure><a href="{folder}/{name}"><img loading="lazy" src="{folder}/{name}" alt="{html.escape(label)}"></a><figcaption>{html.escape(label)}</figcaption></figure>'

parts = ['''<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Melo · Liner Notes review</title><style>
*{box-sizing:border-box}body{margin:0;background:#f3f2ea;color:#1c2a23;font:16px/1.6 system-ui,sans-serif}main{max-width:1440px;margin:auto;padding:40px 24px}h1{font:400 64px/1 Georgia,serif;margin:0 0 24px}h2{font:400 36px/1.2 Georgia,serif;margin:56px 0 16px}p{max-width:900px}nav{display:flex;gap:16px;flex-wrap:wrap}a{color:inherit}.grid{display:grid;grid-template-columns:repeat(6,minmax(0,1fr));gap:16px;align-items:start}figure{margin:0;min-width:0}img{display:block;max-width:100%;height:auto;border:1px solid #cdd3c6;border-radius:8px}figcaption{font:12px/1.5 ui-monospace,monospace;margin-top:8px}.missing{padding:32px 16px;border:1px dashed #5c665d}.wide{grid-template-columns:repeat(3,minmax(0,1fr))}.note{padding:16px 20px;background:#ebdfac;border-radius:12px}@media(max-width:850px){.grid{grid-template-columns:repeat(2,minmax(0,1fr))}.wide{grid-template-columns:1fr}}@media(prefers-color-scheme:dark){body{background:#171c19;color:#eef0e6}.note{background:#41422b}} </style><main>
<h1>Melo / Liner Notes</h1><p>Actual Android host renders and Windows application captures, collected on 29 October 2026. Click any image for its original size. Rendering fixtures are test content; the installed app has no demonstration songs or invented listening data.</p>
<p class="note">Screenshots verify layout. They do not certify a phone’s audio, TalkBack, predictive-back edge gesture, 60fps, GPU blur cost, cold start or ten-second first play. No Android device was connected. Older captures use different test data; compare the layout and controls rather than assuming matching catalogue results.</p>
<nav><a href="#components">Tokens</a><a href="#player">Player / navigation</a><a href="#screens">Screens</a><a href="#states">States / accessibility</a><a href="#windows">Windows</a></nav>''']
parts += ['<h2 id="components">01 / Tokens and components</h2><p>One JSON generates Kotlin, CSS and desktop values. The specimen shows the enlarged type scale, pastel roles, controls, rows and covers. Contrast checks cover neutral themes and 540 sampled artwork ramps. There was no component-sheet baseline.</p><div class="grid">']
for theme in themes: parts.append(image_card("after", f"liner-components-{theme}.png", f"Component sheet / {theme}"))
parts.append('</div><h2 id="player">02 / Player and navigation</h2><p>The capsule and sleeve share layout bounds in a seekable scene. Native pointer tests cover opening, reversing during expansion and downward dismissal. Lyrics is a mode of the same surface. Queue tests cover vertical reorder, horizontal removal, Undo and accessible moves. Historical full-player baselines exist for Light and Dark only.</p><div class="grid">')
for theme in themes:
    parts.append(image_card("before", {"light":"tmp-player.png", "dark":"tmp-player-dark.png", "amoled":"missing-player-amoled.png"}[theme], f"Before player / {theme}"))
    parts.append(image_card("after", f"liner-player-{theme}.png", f"After player / {theme}"))
parts.append('</div><h2 id="screens">03 / Screens</h2><p>Listen loses its duplicate field and introduces one-tap starting points. Search gains grouped available results and browse covers. Library exposes downloads and insights, sort/view controls and full collection pages. Artist and insights get their own typographic hierarchy; sound and sheets use the same controls.</p>')
for screen in ("listen", "search", "library", "artist", "insights", "downloads", "lyrics", "settings"):
    parts.append(f'<h3>{screen.title()}</h3><div class="grid">')
    for theme in themes:
        parts.append(image_card("before", f"melo-{screen}-{theme}.png", f"Before {screen} / {theme}"))
        new = f"liner-artist-state-{theme}.png" if screen == "artist" else f"melo-{screen}-{theme}.png"
        parts.append(image_card("after", new, f"After {screen} / {theme}"))
    parts.append('</div>')
parts.append('<h2 id="states">04 / States, large type and reduced motion</h2><p>Static layout-matched skeletons, saved-content notes, a persistent offline banner and actionable errors replace unexplained blanks. These captures use 200% font size with reduced motion; lyrics and queue remain scrollable and their actions remain reachable.</p><div class="grid">')
for screen in ("listen", "search", "library", "queue", "lyrics", "sound", "artist"):
    parts.append(image_card("after", f"liner-{screen}-font-200-reduced.png", f"{screen.title()} / 200% / reduced motion"))
parts.append('</div><div class="grid">')
for name in ("liner-first-run-error", "liner-search-loading", "liner-search-error"):
    parts.append(image_card("after", name + ".png", name.replace("liner-", "")))
parts.append('</div><h3>Tablet / two panes</h3><div class="wide grid">')
for theme in themes: parts.append(image_card("after", f"liner-tablet-{theme}.png", f"960dp tablet / {theme}"))
parts.append('</div><h2 id="windows">05 / Windows parity</h2><p>The same generated palette and type scale frame a sidebar, editorial centre, Sleeve / Queue / Lyrics panel and capsule footer. Focus rings, existing shortcuts, right-click actions and transfer controls remain. The packaged application is tested separately from these development captures.</p><div class="grid wide">')
for theme in themes:
    parts.append(image_card("windows-after", f"liner-windows-listen-{theme}.png", f"Windows Listen / {theme}"))
parts.append('</div><h3>Settings / shared themes</h3><div class="grid wide">')
for theme in themes:
    parts.append(image_card("windows-before", f"melo-windows-settings-{theme}.png", f"Before Windows settings / {theme}"))
    parts.append(image_card("windows-after", f"melo-windows-settings-{theme}.png", f"After Windows settings / {theme}"))
parts.append('</div><div class="wide grid">')
for name in ("liner-windows-sleeve-amoled", "liner-windows-lyrics-amoled"):
    parts.append(image_card("windows-after", name + ".png", name.replace("liner-windows-", "Windows / ")))
parts.append('</div><p>See VALIDATION.md for the exact test counts and device limitations, and design/AUDIT.md for the initial findings. Android retains system-managed download waiting, cancel and retry. Manual pause/resume remains available on Windows; adding it to Android would change the transfer engine.</p></main></html>')
(review / "index.html").write_text("\n".join(parts), encoding="utf-8")

# A compact contact sheet is only a labelled arrangement of the original captures.
font = ImageFont.truetype("C:/Windows/Fonts/segoeui.ttf", 18)
small = ImageFont.truetype("C:/Windows/Fonts/consola.ttf", 13)
width, height = 1200, 520
sheet = Image.new("RGB", (width, height), "#f3f2ea")
draw = ImageDraw.Draw(sheet)
draw.text((24, 18), "Melo / Listen — before and after", fill="#1c2a23", font=font)
for index, theme in enumerate(themes):
    for offset, folder in enumerate(("before", "after")):
        source = review / folder / f"melo-listen-{theme}.png"
        picture = Image.open(source).convert("RGB")
        picture.thumbnail((176, 820))
        x = 24 + (index * 2 + offset) * 194
        draw.text((x, 55), f"{theme.upper()} / {folder.upper()}", fill="#1c2a23", font=small)
        sheet.paste(picture, (x, 86))
draw.text((24, height - 36), "Actual host renders · test fixtures only · device timing and TalkBack unverified", fill="#5c665d", font=small)
sheet.save(review / "listen-comparison.png")
print(f"Collected {len(list(after.glob('*.png')))} Android and {len(list(windows.glob('*.png')))} Windows captures.")
