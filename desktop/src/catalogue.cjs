const { spawn } = require("node:child_process");
const path = require("node:path");
const readline = require("node:readline");
class Catalogue {
  constructor(resources) {
    this.resources = resources;
    this.child = null;
    this.requests = new Map();
    this.sequence = 0;
    this.cache = new Map();
    this.inflight = new Map();
  }
  start() {
    if (this.child) return;
    const java = path.join(this.resources, "java", "bin", "java.exe");
    this.child = spawn(
      java,
      [
        "-Xms24m",
        "-Xmx192m",
        "-Dfile.encoding=UTF-8",
        "-cp",
        path.join(this.resources, "engine", "*"),
        "app.melo.desktop.CatalogueBridge",
      ],
      { stdio: ["pipe", "pipe", "pipe"], windowsHide: true },
    );
    readline
      .createInterface({ input: this.child.stdout })
      .on("line", (line) => {
        try {
          const msg = JSON.parse(line),
            entry = this.requests.get(msg.id);
          if (!entry) return;
          clearTimeout(entry.timer);
          this.requests.delete(msg.id);
          msg.error
            ? entry.reject(new Error(msg.error))
            : entry.resolve(msg.result);
        } catch {}
      });
    this.child.stderr.on("data", () => {});
    this.child.on("error", (e) => this.failed(e));
    this.child.on("exit", () => {
      this.child = null;
      this.failed(new Error("The catalogue restarted. Please try again."));
    });
  }
  failed(error) {
    for (const entry of this.requests.values()) {
      clearTimeout(entry.timer);
      entry.reject(error);
    }
    this.requests.clear();
  }
  async call(action, args = {}) {
    const key = JSON.stringify([action, args]);
    const cached = this.cache.get(key);
    if (cached && cached.expires > Date.now()) return cached.value;
    if (this.inflight.has(key)) return this.inflight.get(key);
    const pending = this.request(action, args)
      .then((value) => {
        if (["search", "suggest", "radio", "artist"].includes(action)) {
          if (this.cache.size > 70)
            this.cache.delete(this.cache.keys().next().value);
          this.cache.set(key, {
            value,
            expires: Date.now() + (action === "radio" ? 1800000 : 300000),
          });
        }
        return value;
      })
      .finally(() => this.inflight.delete(key));
    this.inflight.set(key, pending);
    return pending;
  }
  request(action, args) {
    this.start();
    return new Promise((resolve, reject) => {
      const id = ++this.sequence;
      const timer = setTimeout(() => {
        this.requests.delete(id);
        reject(new Error("The catalogue took too long. Try again."));
      }, 75000);
      this.requests.set(id, { resolve, reject, timer });
      this.child.stdin.write(
        JSON.stringify({ id, action, ...args }) + "\n",
        (e) => {
          if (e) {
            clearTimeout(timer);
            this.requests.delete(id);
            reject(e);
          }
        },
      );
    });
  }
  close() {
    this.failed(new Error("Melo closed"));
    this.child?.kill();
    this.child = null;
  }
}
module.exports = { Catalogue };
