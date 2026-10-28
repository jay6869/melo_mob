const {
  app,
  BrowserWindow,
  ipcMain,
  protocol,
  net,
  dialog,
  shell,
  Tray,
  Menu,
  nativeImage,
  globalShortcut,
} = require("electron");
const fs = require("node:fs/promises");
const { createReadStream } = require("node:fs");
const path = require("node:path");
const { Readable } = require("node:stream");
const { pathToFileURL } = require("node:url");
const crypto = require("node:crypto");
const {
  Library,
  normalize,
  rank,
  videoKey,
  artistKey,
  radioPicks,
  fileId,
  mimeFor,
} = require("./library.cjs");
const { Catalogue } = require("./catalogue.cjs");
const { Downloads } = require("./downloads.cjs");
protocol.registerSchemesAsPrivileged([
  {
    scheme: "melo-media",
    privileges: {
      standard: true,
      secure: true,
      supportFetchAPI: true,
      stream: true,
      corsEnabled: true,
    },
  },
  {
    scheme: "melo-cover",
    privileges: { standard: true, secure: true, supportFetchAPI: true },
  },
]);
const testMode = process.env.MELO_TEST === "1";
if (testMode && process.env.MELO_DATA_DIR)
  app.setPath("userData", path.resolve(process.env.MELO_DATA_DIR));
const resources = app.isPackaged
  ? process.resourcesPath
  : path.join(__dirname, "../resources");
const uiFile = path.join(__dirname, "../dist/index.html");
let win,
  tray,
  library,
  catalogue,
  downloads,
  quitting = false,
  mini = false,
  normalBounds,
  playing = false,
  sessionMode = "automatic",
  anchor = null,
  radioJob = null,
  radioGeneration = 0;
const played = new Set(),
  media = new Map();
const audioExtensions = new Set([
  ".mp3",
  ".flac",
  ".m4a",
  ".aac",
  ".wav",
  ".ogg",
  ".opus",
  ".webm",
]);
const state = () => library.data;
function snapshot() {
  return {
    ...state(),
    tracks: Object.fromEntries(
      Object.entries(state().tracks).map(
        ([id, { path: localPath, ...track }]) => [id, track],
      ),
    ),
    playing,
    sessionMode,
    mini,
  };
}
function send(channel, data) {
  if (win && !win.isDestroyed()) win.webContents.send(channel, data);
}
function changed() {
  library.changed();
  send("melo:state", snapshot());
}
function known(id) {
  if (typeof id !== "string" || !Object.hasOwn(state().tracks, id))
    throw new Error("This song is no longer in the library.");
  return state().tracks[id];
}
function validIds(value) {
  if (
    !Array.isArray(value) ||
    value.length > 1000 ||
    value.some(
      (id) => typeof id !== "string" || !Object.hasOwn(state().tracks, id),
    )
  )
    throw new Error("Choose songs from the library or search results.");
  return [...new Set(value)];
}
function queue() {
  return state().queue;
}
function current() {
  return state().tracks[queue().ids[queue().index]];
}
function errorText(error) {
  return error?.message || "Something went wrong. Please try again.";
}
function notify(error) {
  send("melo:notice", errorText(error));
}

async function topUp() {
  if (
    quitting ||
    radioJob ||
    !state().settings.autoplay ||
    state().settings.repeat !== "off" ||
    !current() ||
    current().local ||
    queue().ids.length - queue().index > 5
  )
    return;
  const generation = radioGeneration,
    seed =
      state().tracks[sessionMode === "mood" ? anchor : current().id] ||
      current();
  radioJob = (async () => {
    const result = await catalogue.call("radio", { url: seed.url });
    if (generation !== radioGeneration) return;
    library.add(result.items);
    const queued = queue()
        .ids.map((id) => state().tracks[id])
        .filter(Boolean),
      picks = radioPicks(result.items, state(), sessionMode, played, queued);
    queue().ids.push(...picks.map((t) => t.id));
    queue().auto.push(...picks.map((t) => t.id));
    changed();
  })()
    .catch(() => {})
    .finally(() => {
      radioJob = null;
      if (generation !== radioGeneration && playing) topUp();
    });
  return radioJob;
}
async function changeQueue(args) {
  const q = queue();
  switch (args.op) {
    case "play": {
      const ids = validIds(args.ids).filter((id) => known(id).kind === "song");
      if (!ids.length) return;
      radioGeneration++;
      q.ids = ids;
      q.index = Math.max(0, ids.indexOf(args.id));
      q.position = 0;
      q.auto = [];
      anchor = q.ids[q.index];
      playing = true;
      played.clear();
      break;
    }
    case "toggle":
      if (current()) playing = !playing;
      break;
    case "pause":
      playing = false;
      break;
    case "next": {
      if (current()) played.add(videoKey(current().id));
      if (args.natural && state().settings.repeat === "one") {
        q.position = 0;
        send("melo:command", "restart");
        return snapshot();
      }
      if (q.index >= q.ids.length - 1) await topUp();
      if (state().settings.shuffle && q.ids.length > 1) {
        const choices = q.ids.map((_, i) => i).filter((i) => i !== q.index);
        q.index = choices[Math.floor(Math.random() * choices.length)];
      } else if (q.index < q.ids.length - 1) q.index++;
      else if (state().settings.repeat === "all") q.index = 0;
      else playing = false;
      q.position = 0;
      break;
    }
    case "previous":
      q.index = Math.max(0, q.index - 1);
      q.position = 0;
      break;
    case "jump":
      if (
        Number.isInteger(args.index) &&
        args.index >= 0 &&
        args.index < q.ids.length
      ) {
        q.index = args.index;
        q.position = 0;
        playing = true;
      }
      break;
    case "add": {
      const ids = validIds(args.ids).filter(
        (id) => !q.ids.includes(id) && known(id).kind === "song",
      );
      q.ids.splice(args.next ? q.index + 1 : q.ids.length, 0, ...ids);
      break;
    }
    case "remove": {
      const index = q.ids.indexOf(args.id);
      if (index < 0) break;
      const active = index === q.index;
      q.ids.splice(index, 1);
      q.auto = q.auto.filter((id) => id !== args.id);
      if (index < q.index) q.index--;
      q.index = Math.max(0, Math.min(q.index, q.ids.length - 1));
      if (active) q.position = 0;
      if (!q.ids.length) playing = false;
      break;
    }
    case "move": {
      const from = Number(args.from),
        to = Number(args.to);
      if (
        Number.isInteger(from) &&
        Number.isInteger(to) &&
        from >= 0 &&
        to >= 0 &&
        from < q.ids.length &&
        to < q.ids.length
      ) {
        const active = q.ids[q.index];
        q.ids.splice(to, 0, q.ids.splice(from, 1)[0]);
        q.index = q.ids.indexOf(active);
      }
      break;
    }
    case "clear": {
      const active = current();
      q.ids = active ? [active.id] : [];
      q.index = 0;
      q.auto = [];
      radioGeneration++;
      break;
    }
    default:
      throw new Error("Unknown queue action");
  }
  changed();
  if (playing) topUp();
  return snapshot();
}

async function prepare(id, fresh = false) {
  const track = known(id);
  await downloadsReady;
  const download = downloads.entries.find(
    (e) => e.key === videoKey(id) && e.status === "complete",
  );
  let local = track.local ? track.path : download?.path;
  if (local && !(await downloads.exists(local))) local = null;
  if (track.local && !local)
    throw new Error("This file was moved or removed. Import it again.");
  let source = local
    ? {
        path: local,
        mime: download?.mime || mimeFor(local),
        quality: "On this device",
      }
    : await catalogue.call("resolve", {
        url: track.url,
        high: state().settings.highQuality !== false,
        fresh,
      });
  if (!local && !new URL(source.url).hostname.endsWith(".googlevideo.com"))
    throw new Error("The catalogue returned an unsupported audio server.");
  const token = crypto.randomUUID();
  if (media.size > 200) media.delete(media.keys().next().value);
  media.set(token, { ...source, trackId: id });
  return {
    url: `melo-media://play/${token}`,
    quality: source.quality,
    seconds: track.seconds,
  };
}
async function fileResponse(file, request, mime) {
  const stat = await fs.stat(file);
  let start = 0,
    end = stat.size - 1,
    status = 200;
  const range = request.headers.get("range");
  if (range) {
    const match = /^bytes=(\d*)-(\d*)$/.exec(range);
    if (!match)
      return new Response(null, {
        status: 416,
        headers: { "Content-Range": `bytes */${stat.size}` },
      });
    if (!match[1]) start = Math.max(0, stat.size - Number(match[2]));
    else start = Number(match[1]);
    if (match[1] && match[2]) end = Math.min(end, Number(match[2]));
    if (start > end || start >= stat.size)
      return new Response(null, {
        status: 416,
        headers: { "Content-Range": `bytes */${stat.size}` },
      });
    status = 206;
  }
  const headers = {
    "Content-Type": mime || "application/octet-stream",
    "Content-Length": String(end - start + 1),
    "Accept-Ranges": "bytes",
    "Access-Control-Allow-Origin": "*",
  };
  if (status === 206)
    headers["Content-Range"] = `bytes ${start}-${end}/${stat.size}`;
  return new Response(
    request.method === "HEAD"
      ? null
      : Readable.toWeb(createReadStream(file, { start, end })),
    { status, headers },
  );
}
async function serveMedia(request) {
  try {
    const token = new URL(request.url).pathname.slice(1),
      binding = media.get(token);
    if (!binding) return new Response(null, { status: 404 });
    if (binding.path)
      return await fileResponse(binding.path, request, binding.mime);
    const headers = { "User-Agent": "Mozilla/5.0" };
    const range = request.headers.get("range");
    if (range) headers.Range = range;
    let response = await net.fetch(binding.url, {
      headers,
      signal: request.signal,
    });
    if ([403, 410].includes(response.status)) {
      await response.body?.cancel();
      const track = known(binding.trackId),
        fresh = await catalogue.call("resolve", {
          url: track.url,
          fresh: true,
          high: state().settings.highQuality !== false,
        });
      if (!new URL(fresh.url).hostname.endsWith(".googlevideo.com"))
        throw new Error("Unsupported audio server");
      binding.url = fresh.url;
      response = await net.fetch(binding.url, {
        headers,
        signal: request.signal,
      });
    }
    const result = new Headers();
    for (const name of [
      "content-type",
      "content-length",
      "content-range",
      "accept-ranges",
    ])
      if (response.headers.has(name))
        result.set(name, response.headers.get(name));
    result.set("Access-Control-Allow-Origin", "*");
    return new Response(response.body, {
      status: response.status,
      headers: result,
    });
  } catch {
    return new Response(null, { status: 503 });
  }
}

async function importFiles(files) {
  const list = [];
  async function scan(file, depth = 0) {
    if (list.length >= 10000 || depth > 12) return;
    const stat = await fs.stat(file).catch(() => null);
    if (!stat) return;
    if (stat.isDirectory()) {
      for (const child of await fs.readdir(file, { withFileTypes: true })) {
        if (child.isSymbolicLink()) continue;
        await scan(path.join(file, child.name), depth + 1);
      }
    } else if (audioExtensions.has(path.extname(file).toLowerCase()))
      list.push(file);
  }
  for (const file of files) await scan(file);
  const { parseFile } = await import("music-metadata");
  const results = [];
  let failed = 0;
  for (const file of list) {
    try {
      const info = await parseFile(file, { duration: true }),
        id = fileId(file);
      let artwork = "";
      const cover = info.common.picture?.[0];
      if (cover?.data?.length && cover.data.length < 15 * 1024 * 1024) {
        const image = nativeImage.createFromBuffer(Buffer.from(cover.data));
        if (!image.isEmpty()) {
          await fs.mkdir(path.join(app.getPath("userData"), "covers"), {
            recursive: true,
          });
          await fs.writeFile(
            path.join(app.getPath("userData"), "covers", id.slice(6) + ".png"),
            image.resize({ width: 300 }).toPNG(),
          );
          artwork = `melo-cover://art/${id.slice(6)}`;
        }
      }
      results.push({
        id,
        url: id,
        title: info.common.title || path.basename(file, path.extname(file)),
        artist: info.common.artist || "Unknown artist",
        album: info.common.album || "",
        seconds: Math.round(info.format.duration || 0),
        artwork,
        local: true,
        path: file,
        kind: "song",
        added: Date.now(),
      });
    } catch {
      failed++;
    }
    if (results.length % 50 === 0 && results.length) {
      library.add(results.splice(0));
      changed();
      send(
        "melo:notice",
        `Imported ${list.indexOf(file) + 1} of ${list.length} files…`,
      );
    }
  }
  library.add(results);
  changed();
  send(
    "melo:notice",
    `Imported ${list.length - failed} audio files${failed ? `; ${failed} couldn't be read` : ""}.`,
  );
  return snapshot();
}
async function lyrics(id, force = false) {
  const track = known(id),
    file = path.join(
      app.getPath("userData"),
      "lyrics",
      crypto.createHash("sha256").update(id).digest("hex") + ".json",
    );
  if (!force)
    try {
      return JSON.parse(await fs.readFile(file, "utf8"));
    } catch {}
  const query = new URLSearchParams({
    track_name: track.title.replace(/\([^)]*\)|\[[^\]]*\]/g, "").trim(),
    artist_name: track.artist.replace(/ - Topic$/, ""),
  });
  if (track.seconds) query.set("duration", String(track.seconds));
  const response = await fetch("https://lrclib.net/api/get?" + query, {
    signal: AbortSignal.timeout(12000),
    headers: { "User-Agent": "Melo/0.6.0" },
  });
  if (!response.ok) return { plain: "", lines: [], offset: 0 };
  const data = await response.json();
  const result = {
    plain: data.plainLyrics || "",
    lines: parseLrc(data.syncedLyrics || ""),
    offset: 0,
  };
  await fs.mkdir(path.dirname(file), { recursive: true });
  await fs.writeFile(file, JSON.stringify(result));
  return result;
}
function parseLrc(text) {
  const lines = [];
  for (const line of text.split(/\r?\n/)) {
    const tags = [...line.matchAll(/\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?\]/g)];
    const content = line.replace(/\[[^\]]*\]/g, "").trim();
    for (const tag of tags)
      lines.push({
        time:
          Number(tag[1]) * 60 + Number(tag[2]) + Number("0." + (tag[3] || 0)),
        text: content,
      });
  }
  return lines.sort((a, b) => a.time - b.time);
}
function settingsPatch(value) {
  const s = state().settings;
  for (const key of [
    "autoplay",
    "normalize",
    "closeToTray",
    "globalKeys",
    "highQuality",
  ])
    if (typeof value[key] === "boolean") s[key] = value[key];
  if (["light", "dark", "amoled"].includes(value.theme)) s.theme = value.theme;
  if (["off", "one", "all"].includes(value.repeat)) s.repeat = value.repeat;
  if (typeof value.shuffle === "boolean") s.shuffle = value.shuffle;
  for (const [key, min, max] of [
    ["volume", 0, 1],
    ["speed", 0.5, 2],
    ["bass", 0, 12],
    ["crossfade", 0, 12],
    ["concurrency", 1, 4],
    ["speedLimit", 0, 16384],
  ])
    if (Number.isFinite(value[key]))
      s[key] = Math.min(max, Math.max(min, value[key]));
  if (
    Array.isArray(value.eq) &&
    value.eq.length === 5 &&
    value.eq.every(Number.isFinite)
  )
    s.eq = value.eq.map((v) => Math.min(12, Math.max(-12, v)));
  configureKeys();
  changed();
  downloads.pump();
  return snapshot();
}
function configureKeys() {
  globalShortcut.unregisterAll();
  if (state().settings.globalKeys)
    for (const [key, op] of [
      ["MediaPlayPause", "toggle"],
      ["MediaNextTrack", "next"],
      ["MediaPreviousTrack", "previous"],
    ])
      globalShortcut.register(key, () => changeQueue({ op }).catch(notify));
}
function toggleMini() {
  if (!mini) {
    normalBounds = win.getBounds();
    mini = true;
    win.setMinimumSize(380, 150);
    win.setBounds({ ...normalBounds, width: 460, height: 170 });
    win.setAlwaysOnTop(true);
  } else {
    mini = false;
    win.setAlwaysOnTop(false);
    win.setMinimumSize(920, 640);
    win.setBounds(normalBounds || { width: 1320, height: 860 });
  }
  changed();
  return snapshot();
}
let downloadsReady;
const operations = {
  bootstrap: () => snapshot(),
  search: async (args) => {
    if (typeof args.query !== "string" || args.query.length > 500)
      throw new Error("Enter a song or artist name.");
    const result = await catalogue.call("search", {
      query: args.query,
      filter: args.filter || "music_songs",
      cursor: args.cursor || "",
    });
    library.add(result.items);
    if ((args.filter || "music_songs") === "music_songs")
      result.items = rank(args.query, result.items, args);
    changed();
    return result;
  },
  suggest: (args) =>
    typeof args.query === "string" && args.query.length <= 250
      ? catalogue.call("suggest", { query: args.query })
      : [],
  collection: async (args) => {
    const track = known(args.id);
    const result = await catalogue.call("playlist", {
      url: track.url,
      cursor: args.cursor || "",
    });
    library.add(result.items);
    changed();
    return result;
  },
  artist: async (args) => {
    const t = known(args.id),
      name = t.kind === "artist" ? t.title : t.artist.replace(/ - Topic$/, "");
    let artist = t;
    if (t.kind !== "artist") {
      const result = await catalogue.call("search", {
        query: name,
        filter: "music_artists",
      });
      artist =
        result.items.find((a) => normalize(a.title) === normalize(name)) ||
        result.items[0];
    }
    if (!artist) throw new Error("No artist profile is available.");
    let profile;
    try {
      profile = await catalogue.call("artist", { url: artist.url });
    } catch {
      profile = artist;
    }
    library.add([profile]);
    const [songs, albums] = await Promise.all([
      catalogue.call("search", { query: profile.title, filter: "music_songs" }),
      catalogue.call("search", {
        query: profile.title,
        filter: "music_albums",
      }),
    ]);
    const matches = (t) =>
      artistKey(t) === artistKey({ artist: profile.title });
    songs.items = songs.items.filter(matches);
    albums.items = albums.items.filter(matches);
    library.add([...songs.items, ...albums.items]);
    changed();
    return { profile, songs, albums };
  },
  queue: changeQueue,
  prepare: (args) => prepare(args.id, !!args.fresh),
  like: (args) => {
    for (const id of validIds(args.ids)) {
      const i = state().liked.indexOf(id);
      if (i >= 0) state().liked.splice(i, 1);
      else state().liked.push(id);
    }
    changed();
    return snapshot();
  },
  dismiss: (args) => {
    known(args.id);
    state().dismissed = [...new Set([...state().dismissed, args.id])];
    changed();
    return snapshot();
  },
  playlist: (args) => {
    const name =
      typeof args.name === "string" ? args.name.trim().slice(0, 80) : "";
    if (args.op === "create") {
      if (!name) throw new Error("Give your playlist a name.");
      state().playlists.push({
        id: crypto.randomUUID(),
        name,
        ids: validIds(args.ids || []),
      });
    } else {
      const list = state().playlists.find((p) => p.id === args.id);
      if (!list) throw new Error("Playlist not found");
      if (args.op === "add")
        list.ids = [...new Set([...list.ids, ...validIds(args.ids)])];
      if (args.op === "remove")
        list.ids = list.ids.filter((id) => !validIds(args.ids).includes(id));
      if (args.op === "rename" && name) list.name = name;
      if (args.op === "delete")
        state().playlists = state().playlists.filter((p) => p !== list);
    }
    changed();
    return snapshot();
  },
  download: async (args) => {
    await downloads.enqueue(
      validIds(args.ids)
        .map(known)
        .filter((t) => !t.local && t.kind === "song"),
    );
    return downloads.snapshot();
  },
  downloadAction: async (args) => {
    if (args.all) await downloads.all(args.op);
    else await downloads.command(String(args.token), args.op);
    return downloads.snapshot();
  },
  downloads: () => downloads.snapshot(),
  settings: (args) => settingsPatch(args),
  session: (args) => {
    if (!["automatic", "mood", "explore", "avoid"].includes(args.mode))
      throw new Error("Invalid session mode");
    sessionMode = args.mode;
    radioGeneration++;
    const q = queue(),
      active = q.ids[q.index];
    q.ids = q.ids.filter(
      (id, index) => index <= q.index || !q.auto.includes(id),
    );
    q.index = q.ids.indexOf(active);
    q.auto = [];
    changed();
    topUp();
    return snapshot();
  },
  position: (args) => {
    if (Number.isFinite(args.seconds)) {
      queue().position = Math.max(0, args.seconds);
      library.changed();
    }
    return true;
  },
  record: (args) => {
    known(args.id);
    library.record(args.id, args.ms, !!args.started, !!args.skipped);
    return true;
  },
  insights: (args) =>
    library.insights(
      args.period === "month" ? "month" : "week",
      Math.max(-120, Math.min(0, Math.trunc(Number(args.offset) || 0))),
    ),
  import: async (args) => {
    const result = await dialog.showOpenDialog(win, {
      title: args.folder ? "Import a music folder" : "Import music",
      properties: args.folder
        ? ["openDirectory"]
        : ["openFile", "multiSelections"],
      filters: args.folder
        ? undefined
        : [
            {
              name: "Audio",
              extensions: [...audioExtensions].map((x) => x.slice(1)),
            },
          ],
    });
    return result.canceled ? null : importFiles(result.filePaths);
  },
  downloadFolder: async () => {
    const result = await dialog.showOpenDialog(win, {
      title: "Choose download folder",
      properties: ["openDirectory", "createDirectory"],
    });
    if (!result.canceled) {
      state().settings.downloadDir = result.filePaths[0];
      changed();
    }
    return snapshot();
  },
  reveal: async (args) => {
    const t = known(args.id),
      download = downloads.entries.find(
        (e) => e.key === videoKey(t.id) && e.status === "complete",
      );
    const file = t.local ? t.path : download?.path;
    if (file && (await downloads.exists(file))) shell.showItemInFolder(file);
    return true;
  },
  lyrics: (args) => lyrics(args.id, !!args.fresh),
  importLyrics: async (args) => {
    known(args.id);
    const result = await dialog.showOpenDialog(win, {
      title: "Import lyrics",
      properties: ["openFile"],
      filters: [{ name: "Lyrics", extensions: ["lrc", "txt"] }],
    });
    if (result.canceled) return null;
    const file = result.filePaths[0];
    if ((await fs.stat(file)).size > 512 * 1024)
      throw new Error("Choose a lyric file smaller than 512 KB.");
    const text = await fs.readFile(file, "utf8"),
      document = {
        plain: text,
        lines: parseLrc(text),
        offset: 0,
        imported: true,
      };
    const target = path.join(
      app.getPath("userData"),
      "lyrics",
      crypto.createHash("sha256").update(args.id).digest("hex") + ".json",
    );
    await fs.mkdir(path.dirname(target), { recursive: true });
    await fs.writeFile(target, JSON.stringify(document));
    return document;
  },
  exportPlaylist: async (args) => {
    const ids = validIds(args.ids);
    const result = await dialog.showSaveDialog(win, {
      title: "Export playlist",
      defaultPath: "Melo-playlist.m3u8",
      filters: [{ name: "M3U playlist", extensions: ["m3u8"] }],
    });
    if (result.canceled) return false;
    let text = "#EXTM3U\n";
    for (const id of ids) {
      const t = known(id),
        download = downloads.entries.find(
          (e) => e.key === videoKey(id) && e.status === "complete",
        );
      text += `#EXTINF:${t.seconds || -1},${t.artist.replace(/[\r\n]/g, " ")} - ${t.title.replace(/[\r\n]/g, " ")}\n${t.local ? t.path : download?.path || t.url}\n`;
    }
    await fs.writeFile(result.filePath, text, "utf8");
    return true;
  },
  backup: async () => {
    const result = await dialog.showSaveDialog(win, {
      title: "Back up library",
      defaultPath: "Melo-library.json",
      filters: [{ name: "Melo backup", extensions: ["json"] }],
    });
    if (!result.canceled)
      await fs.writeFile(result.filePath, JSON.stringify(state(), null, 2));
    return !result.canceled;
  },
  mini: () => toggleMini(),
  window: (args) => {
    if (args.op === "minimize") win.minimize();
    if (args.op === "maximize")
      win.isMaximized() ? win.unmaximize() : win.maximize();
    if (args.op === "close") win.close();
    return true;
  },
};

app
  .whenReady()
  .then(async () => {
    library = new Library(path.join(app.getPath("userData"), "library.json"));
    await library.load();
    if (!state().settings.downloadDir)
      state().settings.downloadDir = path.join(
        app.getPath("downloads"),
        "Melo",
      );
    catalogue = new Catalogue(resources);
    downloads = new Downloads({
      file: path.join(app.getPath("userData"), "downloads.json"),
      settings: () => state().settings,
      resolve: (track, fresh, high) =>
        catalogue.call("resolve", { url: track.url, fresh, high }),
    });
    downloads.on("changed", (value) => send("melo:downloads", value));
    downloads.on("failure", notify);
    downloadsReady = downloads.load();
    protocol.handle("melo-media", serveMedia);
    protocol.handle("melo-cover", async (request) => {
      const id = new URL(request.url).pathname.slice(1);
      if (!/^[a-f0-9]{24}$/.test(id))
        return new Response(null, { status: 404 });
      try {
        return await fileResponse(
          path.join(app.getPath("userData"), "covers", id + ".png"),
          request,
          "image/png",
        );
      } catch {
        return new Response(null, { status: 404 });
      }
    });
    const csp =
      "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; font-src 'self'; img-src 'self' data: https: melo-cover:; media-src 'self' melo-media:; connect-src 'self'; object-src 'none'; base-uri 'none'; frame-src 'none'";
    win = new BrowserWindow({
      width: 1360,
      height: 900,
      minWidth: 920,
      minHeight: 640,
      frame: false,
      backgroundColor: "#f3f2ea",
      icon: path.join(resources, "icon.png"),
      show: !testMode,
      webPreferences: {
        preload: path.join(__dirname, "preload.cjs"),
        contextIsolation: true,
        nodeIntegration: false,
        sandbox: true,
        webSecurity: true,
        allowRunningInsecureContent: false,
        backgroundThrottling: false,
        autoplayPolicy: "no-user-gesture-required",
      },
    });
    if (testMode) win.webContents.setAudioMuted(true);
    win.webContents.session.setPermissionRequestHandler(
      (_wc, _permission, callback) => callback(false),
    );
    win.webContents.session.webRequest.onHeadersReceived((details, callback) =>
      callback({
        responseHeaders: {
          ...details.responseHeaders,
          "Content-Security-Policy": [csp],
        },
      }),
    );
    win.webContents.on("will-navigate", (event) => event.preventDefault());
    win.webContents.setWindowOpenHandler(() => ({ action: "deny" }));
    ipcMain.handle("melo:call", async (event, op, args = {}) => {
      if (
        event.sender !== win.webContents ||
        event.senderFrame !== win.webContents.mainFrame ||
        !Object.hasOwn(operations, op) ||
        !args ||
        typeof args !== "object" ||
        JSON.stringify(args).length > 1000000
      )
        throw new Error("Invalid request");
      return operations[op](args);
    });
    ipcMain.handle("melo:drop", async (event, files) => {
      if (
        event.sender !== win.webContents ||
        !Array.isArray(files) ||
        files.length > 500 ||
        files.some((x) => typeof x !== "string")
      )
        throw new Error("Invalid files");
      return importFiles(files);
    });
    Menu.setApplicationMenu(null);
    await win.loadFile(uiFile);
    const icon = nativeImage
      .createFromPath(path.join(resources, "icon.png"))
      .resize({ width: 24, height: 24 });
    tray = new Tray(icon);
    tray.setToolTip("Melo");
    tray.setContextMenu(
      Menu.buildFromTemplate([
        {
          label: "Open Melo",
          click: () => {
            win.show();
            win.focus();
          },
        },
        {
          label: "Play / Pause",
          click: () => changeQueue({ op: "toggle" }).catch(notify),
        },
        {
          label: "Next song",
          click: () => changeQueue({ op: "next" }).catch(notify),
        },
        { type: "separator" },
        {
          label: "Quit Melo",
          click: () => {
            quitting = true;
            app.quit();
          },
        },
      ]),
    );
    tray.on("double-click", () => {
      win.show();
      win.focus();
    });
    win.on("close", (event) => {
      if (!quitting && state().settings.closeToTray) {
        event.preventDefault();
        win.hide();
      }
    });
    win.on("closed", () => {
      win = null;
      app.quit();
    });
    configureKeys();
  })
  .catch((error) => {
    console.error(error);
    app.exit(1);
  });
app.on("window-all-closed", () => app.quit());
let closing = false;
app.on("before-quit", (event) => {
  quitting = true;
  if (closing) return;
  event.preventDefault();
  closing = true;
  globalShortcut.unregisterAll();
  Promise.allSettled([downloads?.close(), library?.flush()]).finally(() => {
    catalogue?.close();
    tray?.destroy();
    app.quit();
  });
});
module.exports = { parseLrc };
