const fs = require("node:fs/promises");
const { createWriteStream } = require("node:fs");
const path = require("node:path");
const { createHash, randomUUID } = require("node:crypto");
const { EventEmitter } = require("node:events");
const { setTimeout: sleep } = require("node:timers/promises");
const { videoKey } = require("./library.cjs");
const CHUNK = 4 * 1024 * 1024;
function interruptible(promise, signal) {
  return new Promise((resolve, reject) => {
    const abort = () => reject(signal.reason || new Error("Interrupted"));
    if (signal.aborted) {
      abort();
      return;
    }
    signal.addEventListener("abort", abort, { once: true });
    Promise.resolve(promise)
      .then(resolve, reject)
      .finally(() => signal.removeEventListener("abort", abort));
  });
}
function safeName(title) {
  let name = String(title)
    .replace(/[<>:"/\\|?*\x00-\x1f]/g, "")
    .replace(/[. ]+$/, "")
    .slice(0, 85);
  return !name || /^(con|prn|aux|nul|com[1-9]|lpt[1-9])(?:\.|$)/i.test(name)
    ? "Audio"
    : name;
}
function contentRange(value) {
  const m = /^bytes (\d+)-(\d+)\/(\d+)$/.exec(value || "");
  return m
    ? { start: Number(m[1]), end: Number(m[2]), total: Number(m[3]) }
    : null;
}
class Downloads extends EventEmitter {
  constructor({ file, settings, resolve, fetcher = fetch, allowHttp = false }) {
    super();
    this.file = file;
    this.settings = settings;
    this.resolve = resolve;
    this.fetcher = fetcher;
    this.allowHttp = allowHttp;
    this.entries = [];
    this.active = new Map();
    this.saving = Promise.resolve();
    this.lastPublish = 0;
    this.closed = false;
  }
  async load() {
    try {
      this.entries = JSON.parse(await fs.readFile(this.file, "utf8"));
    } catch {}
    if (!Array.isArray(this.entries)) this.entries = [];
    for (const e of this.entries) {
      if (["downloading", "preparing", "queued"].includes(e.status))
        e.status = "queued";
      e.speed = 0;
      if (e.status === "complete" && !(await this.exists(e.path)))
        e.status = "failed";
    }
    this.pump();
    return this.entries;
  }
  async exists(file) {
    if (!file) return false;
    try {
      return (await fs.stat(file)).size > 0;
    } catch {
      return false;
    }
  }
  snapshot() {
    return this.entries.map(({ source, ...entry }) => entry);
  }
  async save() {
    const data = JSON.stringify(
      this.entries.map(({ speed, eta, ...entry }) => entry),
    );
    this.saving = this.saving
      .catch(() => {})
      .then(async () => {
        await fs.mkdir(path.dirname(this.file), { recursive: true });
        await fs.writeFile(this.file + ".next", data);
        await fs.rename(this.file + ".next", this.file);
      });
    return this.saving;
  }
  publish(durable = false) {
    this.emit("changed", this.snapshot());
    if (durable) this.save().catch((e) => this.emit("failure", e.message));
  }
  async enqueue(tracks) {
    for (const track of tracks) {
      const key = videoKey(track.id),
        old = this.entries.find((e) => e.key === key);
      if (
        old &&
        ["queued", "preparing", "downloading", "complete", "paused"].includes(
          old.status,
        )
      )
        continue;
      this.entries = this.entries.filter((e) => e.key !== key);
      this.entries.push({
        token: randomUUID(),
        key,
        track,
        status: "queued",
        bytes: 0,
        total: 0,
        path: "",
        part: "",
        attempts: 0,
        message: "",
        highQuality: this.settings().highQuality !== false,
      });
    }
    await this.save();
    this.publish();
    this.pump();
  }
  async command(token, op) {
    const entry = this.entries.find((e) => e.token === token);
    if (!entry) return;
    if (op === "pause") {
      entry.status = "paused";
      this.active.get(token)?.abort();
    } else if (op === "resume" || op === "retry") {
      entry.status = "queued";
      entry.attempts = 0;
      entry.message = "";
    } else if (op === "remove") {
      this.active.get(token)?.abort();
      entry.status = "removed";
      this.entries = this.entries.filter((e) => e !== entry);
      if (entry.part)
        await fs
          .rm(entry.part, { force: true })
          .catch(
            () => {},
          ); /* Completed files are kept on disk; removing the entry is non-destructive. */
    }
    await this.save();
    this.publish();
    this.pump();
  }
  async all(op) {
    for (const e of [...this.entries]) {
      if (
        op === "pause" &&
        ["queued", "preparing", "downloading"].includes(e.status)
      )
        await this.command(e.token, "pause");
      if (op === "retry" && ["failed", "paused"].includes(e.status))
        await this.command(e.token, "retry");
    }
  }
  pump() {
    if (this.closed) return;
    const max = Math.max(1, Math.min(4, this.settings().concurrency || 2));
    for (const entry of this.entries) {
      if (this.active.size >= max) break;
      if (entry.status !== "queued" || this.active.has(entry.token)) continue;
      const controller = new AbortController();
      this.active.set(entry.token, controller);
      controller.done = this.run(entry, controller.signal)
        .catch((error) => {
          if (entry.status !== "paused" && entry.status !== "removed") {
            entry.status = "failed";
            entry.message = error.message;
          }
        })
        .finally(async () => {
          this.active.delete(entry.token);
          entry.speed = 0;
          if (entry.status === "removed" && entry.part)
            await fs.rm(entry.part, { force: true }).catch(() => {});
          this.publish(true);
          this.pump();
        });
    }
  }
  async run(entry, signal) {
    while (!signal.aborted) {
      try {
        entry.status = "preparing";
        this.publish();
        const source = await interruptible(
          this.resolve(
            entry.track,
            entry.attempts > 0 || entry.bytes > 0,
            entry.highQuality !== false,
          ),
          signal,
        );
        if (signal.aborted) return;
        const url = new URL(source.url);
        if (
          url.protocol !== "https:" &&
          !(this.allowHttp && url.hostname === "127.0.0.1")
        )
          throw new Error("This source cannot be downloaded.");
        const extension = /^[a-z0-9]{1,8}$/i.test(source.extension)
          ? source.extension
          : "audio";
        if (!entry.path) {
          const directory = this.settings().downloadDir;
          await fs.mkdir(directory, { recursive: true });
          entry.path = path.join(
            directory,
            `${safeName(entry.track.title)}-${createHash("sha256").update(entry.key).digest("hex").slice(0, 12)}.${extension}`,
          );
          if (await this.exists(entry.path)) {
            entry.path =
              entry.path.slice(0, -(extension.length + 1)) +
              "-" +
              randomUUID().slice(0, 8) +
              "." +
              extension;
          }
          entry.part = entry.path + ".part";
        }
        const sourceKey = source.formatKey || source.mime || extension;
        if (entry.sourceKey !== sourceKey) {
          await fs.rm(entry.part, { force: true });
          entry.bytes = 0;
          entry.total = 0;
          entry.etag = "";
          if (path.extname(entry.path) !== "." + extension) {
            entry.path =
              entry.path.slice(0, -path.extname(entry.path).length) +
              "." +
              extension;
            entry.part = entry.path + ".part";
          }
        }
        entry.sourceKey = sourceKey;
        entry.mime = source.mime;
        entry.bytes = await fs
          .stat(entry.part)
          .then((s) => s.size)
          .catch(() => 0);
        entry.status = "downloading";
        await this.save();
        this.publish();
        if (entry.total > 0 && entry.bytes === entry.total) {
          await fs.rename(entry.part, entry.path);
          entry.status = "complete";
          entry.message = "";
          await this.save();
          return;
        }
        let transferred = 0,
          start = Date.now(),
          lastSave = Date.now();
        for (;;) {
          if (signal.aborted) return;
          const offset = entry.bytes,
            headers = {
              "User-Agent": "Mozilla/5.0",
              "Accept-Encoding": "identity",
              Range: `bytes=${offset}-${offset + CHUNK - 1}`,
            };
          if (offset && entry.etag) headers["If-Range"] = entry.etag;
          const response = await this.fetcher(source.url, {
            headers,
            signal: AbortSignal.any([signal, AbortSignal.timeout(60000)]),
          });
          if (!response.ok) {
            await response.body?.cancel();
            const error = new Error(
              [403, 410].includes(response.status)
                ? "The audio link expired. Retrying…"
                : `Download returned HTTP ${response.status}.`,
            );
            error.retryable =
              [403, 410, 408, 429].includes(response.status) ||
              response.status >= 500;
            throw error;
          }
          const range = contentRange(response.headers.get("content-range"));
          if (
            response.status === 206 &&
            (!range ||
              range.start !== offset ||
              range.end < range.start ||
              range.total <= range.end)
          ) {
            await response.body?.cancel();
            throw new Error("The server returned an inconsistent audio range.");
          }
          if (response.status !== 206 && offset) {
            entry.bytes = 0;
            await fs.rm(entry.part, { force: true });
          }
          entry.total =
            range?.total || Number(response.headers.get("content-length")) || 0;
          const etag = response.headers.get("etag");
          if (
            offset &&
            response.status === 206 &&
            entry.etag &&
            etag &&
            entry.etag !== etag
          ) {
            await response.body?.cancel();
            await fs.rm(entry.part, { force: true });
            entry.bytes = 0;
            entry.etag = "";
            continue;
          }
          if (etag) entry.etag = etag;
          const output = await fs.open(entry.part, entry.bytes ? "a" : "w");
          let received = 0;
          try {
            for await (const buffer of response.body) {
              if (signal.aborted) return;
              let written = 0;
              while (written < buffer.length) {
                const result = await output.write(
                  buffer,
                  written,
                  buffer.length - written,
                );
                if (!result.bytesWritten)
                  throw new Error(
                    "Device storage could not accept more audio.",
                  );
                written += result.bytesWritten;
              }
              entry.bytes += buffer.length;
              transferred += buffer.length;
              received += buffer.length;
              const elapsed = Math.max(1, (Date.now() - start) / 1000);
              entry.speed = Math.round(transferred / elapsed);
              entry.eta =
                entry.total > entry.bytes
                  ? Math.ceil(
                      (entry.total - entry.bytes) / Math.max(1, entry.speed),
                    )
                  : 0;
              if (Date.now() - this.lastPublish > 500) {
                this.lastPublish = Date.now();
                this.publish();
              }
              if (Date.now() - lastSave > 2000) {
                lastSave = Date.now();
                await this.save();
              }
              const cap = (this.settings().speedLimit || 0) * 1024;
              if (cap) {
                const wait = (transferred / cap) * 1000 - (Date.now() - start);
                if (wait > 10) await sleep(wait, undefined, { signal });
              }
            }
          } finally {
            await output.close();
          }
          if (range && received !== range.end - range.start + 1)
            throw Object.assign(
              new Error("The connection ended early. Retrying…"),
              { retryable: true },
            );
          if (!entry.total || entry.bytes >= entry.total) {
            if (!entry.bytes) throw new Error("The downloaded file was empty.");
            if (entry.total && entry.bytes !== entry.total)
              throw new Error("The audio size did not match the source.");
            break;
          }
        }
        if (signal.aborted) return;
        await fs.rename(entry.part, entry.path);
        entry.status = "complete";
        entry.message = "";
        await this.save();
        return;
      } catch (error) {
        if (signal.aborted) return;
        const retryable =
          error.retryable ||
          ["TypeError", "TimeoutError"].includes(error.name) ||
          ["ECONNRESET", "ETIMEDOUT", "UND_ERR_SOCKET"].includes(
            error.cause?.code,
          );
        if (!retryable || entry.attempts >= 2) throw error;
        entry.attempts++;
        entry.message = "Reconnecting with a fresh audio link…";
        this.publish(true);
        await sleep(1000 * 2 ** (entry.attempts - 1), undefined, { signal });
      }
    }
  }
  async close() {
    this.closed = true;
    const jobs = [];
    for (const [token, controller] of this.active) {
      const e = this.entries.find((x) => x.token === token);
      if (e && e.status !== "paused" && e.status !== "removed")
        e.status = "queued";
      controller.abort();
      jobs.push(controller.done);
    }
    await Promise.allSettled(jobs);
    await this.save();
  }
}
module.exports = { Downloads, contentRange, safeName };
