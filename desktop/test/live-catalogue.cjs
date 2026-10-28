const { Catalogue } = require("../src/catalogue.cjs");
const path = require("node:path"),
  assert = require("node:assert/strict");
(async () => {
  const catalogue = new Catalogue(path.join(__dirname, "../resources"));
  try {
    assert.equal((await catalogue.call("ping")).ready, true);
    const found = await catalogue.call("search", {
      query: "Coldplay Yellow",
      filter: "music_songs",
    });
    assert.ok(found.items.length);
    const song = found.items[0],
      source = await catalogue.call("resolve", { url: song.url, high: true });
    assert.ok(source.url.startsWith("https://"));
    assert.ok(source.formatKey);
    const response = await fetch(source.url, {
      headers: { Range: "bytes=0-1023", "User-Agent": "Mozilla/5.0" },
      signal: AbortSignal.timeout(20000),
    });
    assert.ok(response.ok);
    const reader = response.body.getReader(),
      part = await reader.read();
    assert.ok(part.value?.length);
    await reader.cancel();
    console.log(
      `WINDOWS_CATALOGUE_PASS: ${found.items.length} songs; ${source.quality}; readable audio; persistent worker.`,
    );
  } finally {
    catalogue.close();
  }
})().catch((error) => {
  console.error(error.message);
  process.exitCode = 1;
});
