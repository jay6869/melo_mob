const path = require("node:path");
module.exports = async (context) => {
  if (context.electronPlatformName !== "win32") return;
  const { rcedit } = await import("rcedit");
  await rcedit(path.join(context.appOutDir, "Melo.exe"), {
    icon: path.join(context.packager.projectDir, "resources/icon.ico"),
    "file-version": "0.6.0",
    "product-version": "0.6.0",
    "version-string": {
      ProductName: "Melo",
      FileDescription: "Melo for Windows",
      CompanyName: "Melo contributors",
      OriginalFilename: "Melo.exe",
      LegalCopyright: "GPL-3.0-or-later",
    },
  });
};
