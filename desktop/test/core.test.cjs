const test = require("node:test"),
  assert = require("node:assert/strict"),
  fs = require("node:fs/promises"),
  path = require("node:path");
const { Library, rank, radioPicks, videoKey } = require("../src/library.cjs");
const { safeName, contentRange } = require("../src/downloads.cjs");
test("artist and song searches prefer the credited recording over a title-only cover", () => {
  const tracks = [
    { id: "cover", title: "Coldplay Yellow", artist: "Piano performer", seconds: 176 },
    { id: "original", title: "Yellow", artist: "Coldplay", seconds: 267 },
    { id: "live", title: "Yellow (Live)", artist: "Coldplay", seconds: 270 }
  ];
  assert.equal(rank("Coldplay Yellow", tracks)[0].id, "original");
});
test("search finds typos and respects duration and recording versions", () => {
  const songs = [
    { id: "a", title: "Yellow", artist: "Coldplay", seconds: 260 },
    { id: "b", title: "Yellow (Live)", artist: "Coldplay", seconds: 200 },
    { id: "c", title: "Yellow", artist: "Other", seconds: 120 },
  ];
  assert.equal(rank("yelow coldplay", songs)[0].id, "a");
  assert.deepEqual(
    rank("Yellow", songs, { version: "original", duration: "short" }).map(
      (t) => t.id,
    ),
    ["c"],
  );
});
test("radio modes avoid known alternate uploads and explore unfamiliar artists", () => {
  const known = {
      id: "a",
      title: "Yellow",
      artist: "Coldplay",
      kind: "song",
      seconds: 220,
    },
    fresh = {
      id: "b",
      title: "New song",
      artist: "Different band",
      kind: "song",
      seconds: 210,
    },
    duplicate = { ...known, id: "c", title: "Yellow [Official Audio]" };
  const state = {
    liked: ["a"],
    history: ["a"],
    tracks: { a: known },
    dismissed: [],
  };
  assert.equal(radioPicks([known, fresh], state, "explore")[0].id, "b");
  assert.deepEqual(
    radioPicks([known, duplicate, fresh], state, "avoid").map((t) => t.id),
    ["b"],
  );
  assert.equal(
    videoKey("https://music.youtube.com/watch?v=aaaaaaaaaaa"),
    "aaaaaaaaaaa",
  );
});
test("library writes atomically, restores playlists, and aggregates private listening", async () => {
  const dir = await fs.mkdtemp(
      path.join(__dirname, "../../.tools/desktop-library-"),
    ),
    file = path.join(dir, "library.json"),
    library = new Library(file);
  await library.load();
  library.add([{ id: "a", title: "A", artist: "Artist" }]);
  library.data.playlists.push({ id: "p", name: "Saved", ids: ["a"] });
  library.record("a", 30000, true);
  await library.flush();
  const reopened = new Library(file);
  await reopened.load();
  assert.equal(reopened.data.playlists[0].name, "Saved");
  assert.equal(reopened.insights("month").ms, 30000);
  assert.equal(reopened.insights("month").plays, 1);
});
test("download names and range parsing reject unsafe inputs", () => {
  assert.equal(safeName("CON"), "Audio");
  assert.equal(safeName("a/b:c?"), "abc");
  assert.deepEqual(contentRange("bytes 10-19/30"), {
    start: 10,
    end: 19,
    total: 30,
  });
  assert.equal(contentRange("bytes nonsense"), null);
});
