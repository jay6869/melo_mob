const { _electron: electron } = require("playwright");
const path = require("node:path"),
  assert = require("node:assert/strict");
const root = path.resolve(__dirname, "../..");
(async () => {
  const instance = await electron.launch({
    executablePath: process.env.MELO_TEST_EXE || undefined,
    args: process.env.MELO_TEST_EXE ? [] : [path.join(root, "desktop")],
    env: {
      ...process.env,
      MELO_TEST: "1",
      MELO_DATA_DIR: path.join(root, ".tools/windows-live-data-" + Date.now()),
    },
    timeout: 30000,
  });
  try {
    const page = await instance.firstWindow();
    await page.waitForSelector(".sidebar");
    await page
      .getByRole("textbox", { name: "Search music", exact: true })
      .fill("Coldplay Yellow");
    await page
      .getByRole("textbox", { name: "Search music", exact: true })
      .press("Enter");
    await page
      .locator(".song-name>div>button:first-child")
      .first()
      .waitFor({ timeout: 75000 });
    const title = await page
      .locator(".song-name>div>button:first-child")
      .first()
      .textContent();
    await page.locator(".song-name>div>button:first-child").first().click();
    await page.waitForFunction(
      () =>
        Number(
          document.querySelector('input[aria-label="Song position"]').value,
        ) > 0.5,
      { timeout: 45000 },
    );
    await page.evaluate(() =>
      window.dispatchEvent(
        new CustomEvent("melo:seek", { detail: { absolute: 30 } }),
      ),
    );
    await page.waitForFunction(
      () =>
        Number(
          document.querySelector('input[aria-label="Song position"]').value,
        ) >= 30,
      { timeout: 20000 },
    );
    if (!process.env.MELO_TEST_EXE) await page.screenshot({
      path: path.join(
        root,
        "artifacts/windows-previews/melo-windows-catalogue.png",
      ),
    });
    await page.evaluate(() => window.melo.call("queue", { op: "pause" }));
    console.log(
      "WINDOWS_ONLINE_PLAYBACK_PASS: " +
        title +
        "; audio advanced and seeking worked.",
    );
  } finally {
    await instance.close();
  }
})().catch((error) => {
  console.error(error);
  process.exitCode = 1;
});

