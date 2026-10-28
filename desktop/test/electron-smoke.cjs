const { _electron: electron } = require("playwright");
const assert = require("node:assert/strict"),
  fs = require("node:fs/promises"),
  path = require("node:path");
const root = path.resolve(__dirname, "../.."),
  data = path.join(root, ".tools/windows-ui-data-" + Date.now()),
  music = path.join(root, ".tools/windows-ui-music"),
  shots = path.join(root, "artifacts/windows-previews");
const capture = async (page, options) => {
  // Hidden packaged windows can suspend their compositor; functionality checks still run below.
  if (!process.env.MELO_TEST_EXE) {
    await page.evaluate(() => new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve))));
    if (await page.evaluate(() => CSS.supports("selector(:active-view-transition)")))
      await page.waitForFunction(() => !document.documentElement.matches(":active-view-transition"));
    await page.evaluate(async () => {
      const finite = document.getAnimations().filter(animation => Number.isFinite(animation.effect?.getComputedTiming().endTime));
      await Promise.allSettled(finite.map(animation => animation.finished));
    });
    await page.screenshot(options);
  }
};
function wav(seconds, hz) {
  const n = 44100 * seconds,
    buffer = Buffer.alloc(44 + n * 2);
  buffer.write("RIFF", 0);
  buffer.writeUInt32LE(buffer.length - 8, 4);
  buffer.write("WAVEfmt ", 8);
  buffer.writeUInt32LE(16, 16);
  buffer.writeUInt16LE(1, 20);
  buffer.writeUInt16LE(1, 22);
  buffer.writeUInt32LE(44100, 24);
  buffer.writeUInt32LE(88200, 28);
  buffer.writeUInt16LE(2, 32);
  buffer.writeUInt16LE(16, 34);
  buffer.write("data", 36);
  buffer.writeUInt32LE(n * 2, 40);
  for (let i = 0; i < n; i++)
    buffer.writeInt16LE(
      Math.round(Math.sin((i * 2 * Math.PI * hz) / 44100) * 3000),
      44 + i * 2,
    );
  return buffer;
}
async function launch() {
  return electron.launch({
    executablePath: process.env.MELO_TEST_EXE || undefined,
    args: process.env.MELO_TEST_EXE ? [] : [path.join(root, "desktop")],
    env: { ...process.env, MELO_TEST: "1", MELO_DATA_DIR: data },
    timeout: 30000,
  });
}
(async () => {
  await fs.mkdir(music, { recursive: true });
  await fs.mkdir(shots, { recursive: true });
  await fs.writeFile(path.join(music, "Preview one.wav"), wav(14, 220));
  await fs.writeFile(path.join(music, "Preview two.wav"), wav(16, 330));
  const lyricFile = path.join(music, "Rendering fixture.lrc");
  await fs.writeFile(lyricFile, "[00:00.00]A local lyric rendering fixture\n[00:06.00]Kept with the song on this computer\n");
  let app = await launch();
  try {
    const page = await app.firstWindow(),
      errors = [];
    page.on("pageerror", (e) => errors.push(e.message));
    await page.waitForSelector(".sidebar");
    assert.equal(await page.evaluate(() => typeof window.require), "undefined");
    await capture(page, {
      path: path.join(shots, "melo-windows-listen.png"),
    });
    await app.evaluate(({ dialog }, folder) => {
      dialog.showOpenDialog = async () => ({
        canceled: false,
        filePaths: [folder],
      });
    }, music);
    await page
      .getByRole("button", { name: "Import a folder", exact: true })
      .click();
    await page.getByRole("button", { name: "Library", exact: true }).click();
    await page
      .getByRole("button", { name: "Preview one", exact: true })
      .waitFor();
    const snapshot = await page.evaluate(() => window.melo.call("bootstrap"));
    const ids = Object.values(snapshot.tracks)
      .filter((t) => t.local)
      .map((t) => t.id);
    assert.equal(ids.length, 2);
    await page.evaluate(
      (ids) => window.melo.call("queue", { op: "play", ids, id: ids[0] }),
      ids,
    );
    await page.waitForFunction(
      () =>
        Number(
          document.querySelector('input[aria-label="Song position"]').value,
        ) > 0.5,
      { timeout: 15000 },
    );
    await page.evaluate(() =>
      window.dispatchEvent(
        new CustomEvent("melo:seek", { detail: { absolute: 5 } }),
      ),
    );
    await page.waitForFunction(
      () =>
        Number(
          document.querySelector('input[aria-label="Song position"]').value,
        ) >= 5,
    );
    await page
      .getByRole("button", { name: "Like Preview one", exact: true })
      .click();
    await capture(page, {
      path: path.join(shots, "melo-windows-library.png"),
    });
    await page
      .getByRole("button", { name: "Create playlist", exact: true })
      .click();
    await page.getByLabel("Playlist name", { exact: true }).fill("After hours");
    await page
      .getByRole("dialog")
      .getByRole("button", { name: "Create playlist", exact: true })
      .click();
    await page.getByRole("button", { name: "Settings", exact: true }).click();
    for (const theme of ["Light", "Dark", "AMOLED"]) {
      await page.getByRole("button", { name: theme, exact: true }).click();
      await page.waitForSelector(".theme-" + theme.toLowerCase());
      await capture(page, {
        path: path.join(
          shots,
          "melo-windows-settings-" + theme.toLowerCase() + ".png",
        ),
      });
      await page.getByRole("button", { name: "Listen", exact: true }).click();
      await capture(page, { path: path.join(shots, `liner-windows-listen-${theme.toLowerCase()}.png`) });
      await page.getByRole("button", { name: "Settings", exact: true }).click();
    }
    await page.evaluate(() => window.melo.call("queue", { op: "pause" }));
    await app.evaluate(({ dialog }, file) => { dialog.showOpenDialog = async () => ({ canceled: false, filePaths: [file] }); }, lyricFile);
    const currentId = await page.evaluate(async () => { const s = await window.melo.call("bootstrap"); return s.queue.ids[s.queue.index]; });
    await page.evaluate(id => window.melo.call("importLyrics", { id }), currentId);
    await page.getByRole("button", { name: "Open playing sleeve", exact: true }).click();
    await page.waitForSelector(".now-sleeve");
    await capture(page, { path: path.join(shots, "liner-windows-sleeve-amoled.png") });
    await page.getByRole("tab", { name: "Lyrics", exact: true }).click();
    await page.getByRole("button", { name: "A local lyric rendering fixture", exact: true }).waitFor();
    await capture(page, { path: path.join(shots, "liner-windows-lyrics-amoled.png") });
    await page.emulateMedia({ reducedMotion: "reduce" });
    assert.equal(await page.locator(".lyrics-lines").evaluate(el => getComputedStyle(el).animationName), "none");
    await page.getByRole("tab", { name: "Queue", exact: true }).click();
    await page.emulateMedia({ reducedMotion: "no-preference" });
    await page.evaluate(() => window.melo.call("mini"));
    await page.waitForSelector(".app.mini");
    await capture(page, { path: path.join(shots, "melo-windows-mini.png") });
    await page
      .getByRole("button", { name: "Expand player", exact: true })
      .click();
    await page.waitForSelector(".app:not(.mini)");
    await page.getByRole("button", { name: "Downloads", exact: true }).click();
    await page
      .getByRole("heading", { name: "Downloads", exact: true })
      .waitFor();
    await page.getByRole("button", { name: "Insights", exact: true }).click();
    await page
      .getByRole("heading", { name: "Listening insights", exact: true })
      .waitFor();
    await page.waitForSelector(".activity-chart");
    await capture(page, {
      path: path.join(shots, "melo-windows-insights.png"),
    });
    assert.deepEqual(errors, []);
    await app.close();
    app = await launch();
    const reopened = await app.firstWindow();
    await reopened.waitForSelector(".sidebar");
    const restored = await reopened.evaluate(() =>
      window.melo.call("bootstrap"),
    );
    assert.ok(restored.liked.includes(ids[0]));
    assert.ok(restored.playlists.some((p) => p.name === "After hours"));
    assert.equal(restored.playing, false);
    console.log(
      "WINDOWS_UI_PASS: import, playback, seek, favourites, playlists, three themes, mini-player, downloads, insights, restart persistence, isolated renderer.",
    );
  } finally {
    await app.close();
  }
})().catch((error) => {
  console.error(error);
  process.exitCode = 1;
});

