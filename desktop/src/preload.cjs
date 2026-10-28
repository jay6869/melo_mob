const { contextBridge, ipcRenderer, webUtils } = require("electron");
const allowed = new Set([
  "bootstrap",
  "search",
  "suggest",
  "collection",
  "artist",
  "queue",
  "prepare",
  "like",
  "dismiss",
  "playlist",
  "download",
  "downloadAction",
  "downloads",
  "settings",
  "session",
  "position",
  "record",
  "insights",
  "import",
  "downloadFolder",
  "reveal",
  "lyrics",
  "importLyrics",
  "exportPlaylist",
  "backup",
  "mini",
  "window",
]);
contextBridge.exposeInMainWorld("melo", {
  call: (operation, args = {}) => {
    if (!allowed.has(operation))
      return Promise.reject(new Error("Unknown action"));
    return ipcRenderer.invoke("melo:call", operation, args);
  },
  dropped: (files) =>
    ipcRenderer.invoke(
      "melo:drop",
      Array.from(files)
        .map((file) => webUtils.getPathForFile(file))
        .filter(Boolean),
    ),
  on: (name, callback) => {
    if (!["state", "downloads", "notice", "command"].includes(name))
      return () => {};
    const listener = (_event, data) => callback(data);
    ipcRenderer.on("melo:" + name, listener);
    return () => ipcRenderer.removeListener("melo:" + name, listener);
  },
});
