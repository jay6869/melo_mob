const test = require("node:test"),
  assert = require("node:assert/strict"),
  fs = require("node:fs/promises"),
  path = require("node:path"),
  http = require("node:http");
const { Downloads } = require("../src/downloads.cjs");
const wait = async (check, timeout = 12000) => {
  const start = Date.now();
  while (!check()) {
    if (Date.now() - start > timeout)
      throw new Error("Download test timed out");
    await new Promise((r) => setTimeout(r, 20));
  }
};
async function fixture(handler) {
  const dir = await fs.mkdtemp(
    path.join(__dirname, "../../.tools/desktop-download-"),
  );
  const data = Buffer.alloc(5 * 1024 * 1024 + 517);
  for (let i = 0; i < data.length; i++) data[i] = i % 251;
  const server = http.createServer((req, res) => handler(req, res, data));
  await new Promise((r) => server.listen(0, "127.0.0.1", r));
  const url = `http://127.0.0.1:${server.address().port}/audio`;
  let resolves = 0;
  const manager = new Downloads({
    file: path.join(dir, "downloads.json"),
    settings: () => ({ downloadDir: dir, concurrency: 2 }),
    resolve: async () => {
      resolves++;
      return { url, extension: "bin", mime: "audio/test", formatKey: "stable" };
    },
    allowHttp: true,
  });
  await manager.load();
  return {
    dir,
    data,
    server,
    manager,
    resolves: () => resolves,
    close: async () => {
      await manager.close();
      server.closeAllConnections();
      await new Promise((r) => server.close(r));
    },
  };
}
function ranged(req, res, data, slow = false) {
  const match = /bytes=(\d+)-(\d+)/.exec(req.headers.range || ""),
    start = match ? Number(match[1]) : 0,
    end = match ? Math.min(data.length - 1, Number(match[2])) : data.length - 1;
  res.writeHead(match ? 206 : 200, {
    "Content-Type": "audio/test",
    "Content-Length": end - start + 1,
    ...(match
      ? { "Content-Range": `bytes ${start}-${end}/${data.length}` }
      : {}),
  });
  if (!slow) {
    res.end(data.subarray(start, end + 1));
    return;
  }
  let offset = start;
  const timer = setInterval(() => {
    if (offset > end) {
      clearInterval(timer);
      res.end();
      return;
    }
    const next = Math.min(end + 1, offset + 65536);
    res.write(data.subarray(offset, next));
    offset = next;
    if (offset > end) {
      clearInterval(timer);
      res.end();
    }
  }, 5);
  res.on("close", () => clearInterval(timer));
}
test("ranged transfers preserve every byte and cap concurrent downloads", async () => {
  let maximum = 0;
  const f = await fixture((req, res, data) => ranged(req, res, data, true));
  f.manager.on("changed", () => {
    maximum = Math.max(maximum, f.manager.active.size);
  });
  try {
    await f.manager.enqueue(
      [1, 2, 3].map((i) => ({ id: String(i), title: "Test " + i })),
    );
    assert.equal(f.manager.entries[2].status, "queued");
    assert.equal(f.resolves(), 2);
    await wait(() => f.manager.entries.every((e) => e.status === "complete"));
    assert.equal(maximum, 2);
    for (const e of f.manager.entries)
      assert.deepEqual(await fs.readFile(e.path), f.data);
  } finally {
    await f.close();
  }
});
test("closing during source preparation does not wait for the network", async () => {
  const dir = await fs.mkdtemp(
    path.join(__dirname, "../../.tools/desktop-close-"),
  );
  const manager = new Downloads({
    file: path.join(dir, "downloads.json"),
    settings: () => ({ downloadDir: dir, concurrency: 2 }),
    resolve: () => new Promise(() => {}),
  });
  await manager.load();
  await manager.enqueue([{ id: "waiting", title: "Waiting" }]);
  assert.equal(manager.entries[0].status, "preparing");
  await Promise.race([
    manager.close(),
    new Promise((_, reject) =>
      setTimeout(
        () => reject(new Error("Closing waited for source resolution")),
        1000,
      ),
    ),
  ]);
  assert.equal(manager.active.size, 0);
  assert.equal(manager.entries[0].status, "queued");
});
test("pause and resume reuses the partial file without corrupting audio", async () => {
  const f = await fixture((req, res, data) => ranged(req, res, data, true));
  try {
    await f.manager.enqueue([{ id: "one", title: "Resumable" }]);
    const e = f.manager.entries[0];
    await wait(() => e.bytes > 200000);
    await f.manager.command(e.token, "pause");
    await wait(() => !f.manager.active.size);
    const partial = (await fs.stat(e.part)).size;
    assert.ok(partial > 0 && partial < f.data.length);
    await f.manager.command(e.token, "resume");
    await wait(() => e.status === "complete");
    assert.deepEqual(await fs.readFile(e.path), f.data);
    assert.ok(f.resolves() >= 2);
  } finally {
    await f.close();
  }
});
test("expired links recover with a fresh resolution", async () => {
  let request = 0;
  const f = await fixture((req, res, data) => {
    if (request++ === 0) {
      res.writeHead(403);
      res.end();
    } else ranged(req, res, data);
  });
  try {
    await f.manager.enqueue([{ id: "one", title: "Retry" }]);
    const e = f.manager.entries[0];
    await wait(() => e.status === "complete");
    assert.ok(f.resolves() === 2);
    assert.deepEqual(await fs.readFile(e.path), f.data);
  } finally {
    await f.close();
  }
});
test("inconsistent ranges never become completed files", async () => {
  const f = await fixture((req, res) => {
    res.writeHead(206, {
      "Content-Range": "bytes 17-26/100",
      "Content-Length": "10",
    });
    res.end(Buffer.alloc(10));
  });
  try {
    await f.manager.enqueue([{ id: "one", title: "Invalid range" }]);
    const e = f.manager.entries[0];
    await wait(() => e.status === "failed");
    assert.match(e.message, /inconsistent/);
    assert.equal(await f.manager.exists(e.path), false);
  } finally {
    await f.close();
  }
});
test("interrupted transfers recover across a restart", async () => {
  const f = await fixture((req, res, data) => ranged(req, res, data, true));
  let reopened;
  try {
    await f.manager.enqueue([{ id: "one", title: "Restart" }]);
    await wait(() => f.manager.entries[0].bytes > 200000);
    await f.manager.close();
    reopened = new Downloads({
      file: path.join(f.dir, "downloads.json"),
      settings: () => ({ downloadDir: f.dir, concurrency: 2 }),
      resolve: async () => ({
        url: `http://127.0.0.1:${f.server.address().port}/audio`,
        extension: "bin",
        mime: "audio/test",
        formatKey: "stable",
      }),
      allowHttp: true,
    });
    await reopened.load();
    await wait(() => reopened.entries[0].status === "complete");
    assert.deepEqual(await fs.readFile(reopened.entries[0].path), f.data);
  } finally {
    await reopened?.close();
    await f.close();
  }
});
