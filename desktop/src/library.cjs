const fs = require("node:fs/promises");
const path = require("node:path");
const crypto = require("node:crypto");
const mimeFor = (file) =>
  ({
    ".mp3": "audio/mpeg",
    ".m4a": "audio/mp4",
    ".aac": "audio/aac",
    ".wav": "audio/wav",
    ".flac": "audio/flac",
    ".ogg": "audio/ogg",
    ".opus": "audio/ogg",
    ".webm": "audio/webm",
  })[path.extname(file).toLowerCase()] || "application/octet-stream";
const normalize = (value) =>
  String(value || "")
    .normalize("NFD")
    .replace(/(?<=\p{Script=Latin})\p{M}+/gu, "")
    .toLocaleLowerCase("en")
    .replace(/[^\p{L}\p{N}\p{M}]+/gu, " ")
    .trim()
    .normalize("NFC");
const videoKey = (value) =>
  String(value).match(/(?:[?&]v=|youtu\.be\/)([\w-]{11})/)?.[1] ||
  String(value);
const titleKey = (track) =>
  normalize(
    track.title
      .replace(/^.*? [–—|-] /, "")
      .replace(/\([^)]*\)|\[[^\]]*\]|\{[^}]*\}/g, " "),
  )
    .split(" ")
    .filter(
      (w) =>
        ![
          "official",
          "audio",
          "video",
          "lyrics",
          "lyric",
          "hd",
          "hq",
          "visualizer",
          "music",
          "mv",
        ].includes(w),
    )
    .join(" ");
const artistKey = (track) =>
  normalize(
    track.artist
      .replace(/ - Topic$|VEVO$/i, "")
      .split(/,| & | feat\.? | ft\.? | featuring /i)[0],
  );
function distance(a, b) {
  const row = Array.from({ length: b.length + 1 }, (_, i) => i);
  for (let i = 1; i <= a.length; i++) {
    let previous = row[0];
    row[0] = i;
    for (let j = 1; j <= b.length; j++) {
      const old = row[j];
      row[j] = Math.min(
        row[j] + 1,
        row[j - 1] + 1,
        previous + (a[i - 1] === b[j - 1] ? 0 : 1),
      );
      previous = old;
    }
  }
  return row[b.length];
}
function rank(query, tracks, options = {}) {
  const words = normalize(query).split(" "),
    seen = new Set();
  return tracks
    .filter((t) => {
      const key = videoKey(t.id);
      if (seen.has(key)) return false;
      seen.add(key);
      return true;
    })
    .filter((t) => {
      const s = t.seconds || 0,
        text = normalize(t.title);
      if (options.duration === "short" && !(s > 0 && s < 180)) return false;
      if (options.duration === "medium" && !(s >= 180 && s <= 300))
        return false;
      if (options.duration === "long" && s <= 300) return false;
      if (
        options.version === "original" &&
        /\b(live|remix|cover|slowed|sped|karaoke)\b/.test(text)
      )
        return false;
      return (
        !["live", "remix", "cover"].includes(options.version) ||
        text.includes(options.version)
      );
    })
    .map((t, index) => {
      const artistWords = artistKey(t).split(" ").filter(Boolean);
      const title = titleKey(t);
      const artistRequested =
        artistWords.length > 0 &&
        artistWords.every((word) => words.includes(word));
      const remaining = words
        .filter((word) => !artistWords.includes(word))
        .join(" ");
      const identity = artistRequested
        ? 40 + (remaining && title === remaining ? 70 : 0)
        : 0;
      const variantPenalty =
        ["cover", "karaoke", "remix", "live", "slowed", "sped"].filter(
          (word) =>
            normalize(t.title).split(" ").includes(word) &&
            !words.includes(word),
        ).length * 16;
      return {
        t,
        score:
          identity -
          variantPenalty +
          words.reduce(
            (score, w) =>
              score +
              Math.max(
                0,
                ...normalize(t.title + " " + t.artist)
                  .split(" ")
                  .map((x) =>
                    x === w
                      ? 12
                      : x.startsWith(w)
                        ? 8
                        : distance(w, x) <= 1
                          ? 5
                          : 0,
                  ),
              ),
            normalize(t.title) === normalize(query) ? 80 : 0,
          ) -
          index * 0.01,
      };
    })
    .sort((a, b) => b.score - a.score)
    .map((x) => x.t);
}
function radioPicks(
  pool,
  state,
  mode = "automatic",
  played = new Set(),
  queued = [],
) {
  const heard = new Set(state.history.map(videoKey)),
    blocked = new Set([
      ...played,
      ...queued.map((t) => videoKey(t.id)),
      ...state.dismissed.map(videoKey),
    ]);
  const knownTitles = new Set(
      state.history
        .map((id) => state.tracks[id])
        .filter(Boolean)
        .map(titleKey),
    ),
    usedTitles = new Set(queued.map(titleKey));
  const liked = new Set(state.liked.map(videoKey)),
    artists = new Set(
      state.liked
        .map((id) => state.tracks[id])
        .filter(Boolean)
        .map(artistKey),
    );
  const seen = new Set(),
    scored = pool
      .filter((t) => {
        const key = videoKey(t.id);
        if (seen.has(key) || blocked.has(key) || t.local || t.kind !== "song")
          return false;
        seen.add(key);
        return (
          (t.seconds === 0 || (t.seconds >= 60 && t.seconds <= 600)) &&
          !/\b(slowed|sped|karaoke|nightcore|cover|remix)\b/.test(
            normalize(t.title),
          ) &&
          !(
            mode === "avoid" &&
            (heard.has(key) || knownTitles.has(titleKey(t)))
          )
        );
      })
      .map((t, i) => ({
        t,
        score:
          (mode === "mood" ? 2 : 1) / (1 + i / 6) +
          (liked.has(videoKey(t.id)) ? 0.8 : 0) +
          (mode === "explore"
            ? (!heard.has(videoKey(t.id)) ? 1.5 : -1.5) +
              (!artists.has(artistKey(t)) ? 0.7 : 0)
            : 0),
      }))
      .sort((a, b) => b.score - a.score)
      .map((x) => x.t);
  const selected = [],
    counts = new Map();
  let previous = queued.at(-1) ? artistKey(queued.at(-1)) : "";
  while (selected.length < 10 && scored.length) {
    let i = scored.findIndex(
      (t) =>
        artistKey(t) !== previous &&
        (counts.get(artistKey(t)) || 0) < 2 &&
        !usedTitles.has(titleKey(t)),
    );
    if (i < 0) i = scored.findIndex((t) => !usedTitles.has(titleKey(t)));
    if (i < 0) break;
    const [t] = scored.splice(i, 1);
    selected.push(t);
    usedTitles.add(titleKey(t));
    previous = artistKey(t);
    counts.set(previous, (counts.get(previous) || 0) + 1);
  }
  return selected;
}
const defaults = () => ({
  version: 1,
  tracks: {},
  liked: [],
  history: [],
  dismissed: [],
  playlists: [],
  daily: {},
  listening: {},
  queue: { ids: [], index: 0, position: 0, auto: [] },
  settings: {
    theme: "light",
    autoplay: true,
    crossfade: 0,
    volume: 0.75,
    speed: 1,
    eq: [0, 0, 0, 0, 0],
    bass: 0,
    normalize: false,
    repeat: "off",
    shuffle: false,
    concurrency: 2,
    speedLimit: 0,
    closeToTray: false,
    globalKeys: false,
    downloadDir: "",
  },
});
class Library {
  constructor(file) {
    this.file = file;
    this.data = defaults();
    this.pending = Promise.resolve();
    this.timer = null;
  }
  async load() {
    try {
      const data = JSON.parse(await fs.readFile(this.file, "utf8"));
      this.data = {
        ...defaults(),
        ...data,
        settings: { ...defaults().settings, ...data.settings },
      };
    } catch (error) {
      if (error.code !== "ENOENT")
        await fs.copyFile(this.file, this.file + ".recovery").catch(() => {});
    }
    return this.data;
  }
  changed() {
    clearTimeout(this.timer);
    this.timer = setTimeout(() => this.flush().catch(() => {}), 350);
    this.timer.unref?.();
  }
  async flush() {
    clearTimeout(this.timer);
    this.timer = null;
    const text = JSON.stringify(this.data);
    this.pending = this.pending
      .catch(() => {})
      .then(async () => {
        await fs.mkdir(path.dirname(this.file), { recursive: true });
        await fs.writeFile(this.file + ".next", text);
        await fs.rename(this.file + ".next", this.file);
      });
    await this.pending;
  }
  add(tracks) {
    for (const t of tracks) {
      if (!t || typeof t.id !== "string" || typeof t.title !== "string")
        continue;
      this.data.tracks[t.id] = { ...this.data.tracks[t.id], ...t };
    }
    this.changed();
  }
  record(id, ms, started = false, skipped = false) {
    const t = this.data.tracks[id];
    if (!t) return;
    ms = Math.max(0, Math.min(45000, Number(ms) || 0));
    const now = new Date(),
      day = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, "0")}-${String(now.getDate()).padStart(2, "0")}`;
    const daily = (this.data.daily[day] ??= {});
    const row = (daily[id] ??= { ms: 0, plays: 0 });
    row.ms += ms;
    row.plays += started ? 1 : 0;
    const stats = (this.data.listening[id] ??= { ms: 0, plays: 0, skips: 0 });
    stats.ms += ms;
    stats.plays += started ? 1 : 0;
    stats.skips += skipped ? 1 : 0;
    if (started)
      this.data.history = [
        id,
        ...this.data.history.filter((x) => x !== id),
      ].slice(0, 1000);
    this.changed();
  }
  insights(period = "week", offset = 0) {
    const start = new Date();
    start.setHours(0, 0, 0, 0);
    if (period === "month") {
      start.setDate(1);
      start.setMonth(start.getMonth() + offset);
    } else {
      start.setDate(start.getDate() - ((start.getDay() + 6) % 7) + offset * 7);
    }
    const end = new Date(start);
    if (period === "month") end.setMonth(end.getMonth() + 1);
    else end.setDate(end.getDate() + 7);
    const days = [],
      rows = new Map();
    for (let d = new Date(start); d < end; d.setDate(d.getDate() + 1)) {
      const key = `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
      let ms = 0;
      for (const [id, value] of Object.entries(this.data.daily[key] || {})) {
        const t = this.data.tracks[id];
        if (!t) continue;
        ms += value.ms;
        const row = rows.get(id) || { track: t, ms: 0, plays: 0 };
        row.ms += value.ms;
        row.plays += value.plays;
        rows.set(id, row);
      }
      days.push({ date: key, ms });
    }
    const tracks = [...rows.values()].sort((a, b) => b.ms - a.ms),
      artists = new Map();
    for (const row of tracks) {
      const key = artistKey(row.track),
        a = artists.get(key) || {
          name: row.track.artist,
          ms: 0,
          plays: 0,
          artwork: row.track.artwork,
        };
      a.ms += row.ms;
      a.plays += row.plays;
      artists.set(key, a);
    }
    return {
      start: start.toISOString(),
      end: end.toISOString(),
      days,
      tracks,
      artists: [...artists.values()].sort((a, b) => b.ms - a.ms),
      ms: days.reduce((n, d) => n + d.ms, 0),
      plays: tracks.reduce((n, t) => n + t.plays, 0),
    };
  }
}
const fileId = (file) =>
  "local:" +
  crypto
    .createHash("sha256")
    .update(path.resolve(file))
    .digest("hex")
    .slice(0, 24);
module.exports = {
  mimeFor,
  Library,
  normalize,
  videoKey,
  titleKey,
  artistKey,
  rank,
  radioPicks,
  fileId,
  distance,
};
