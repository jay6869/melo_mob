const test = require("node:test"), assert = require("node:assert/strict"), fs = require("node:fs"), path = require("node:path"), { execFileSync } = require("node:child_process");
const design = path.resolve(__dirname, "../../design"), tokens = require(path.join(design, "tokens.json"));
function luminance(hex) { const rgb = hex.slice(1).match(/../g).map(n => parseInt(n,16) / 255).map(v => v <= .04045 ? v / 12.92 : ((v+.055)/1.055)**2.4); return rgb[0]*.2126 + rgb[1]*.7152 + rgb[2]*.0722; }
function contrast(a,b) { const [low, high] = [luminance(a),luminance(b)].sort((a,b)=>a-b); return (high+.05)/(low+.05); }
test("Android and Windows generated tokens match the one source", () => { execFileSync(process.execPath, [path.join(design,"generate-tokens.cjs"),"--check"]); });
test("Shared theme text and control roles meet AA", () => {
  for (const [theme,t] of Object.entries(tokens.themes)) {
    for (const role of ["background","card","sage","lilac","peach","butter","rose"]) assert.ok(contrast(t.text,t[role]) >= 4.5, `${theme}: text on ${role}`);
    for (const role of ["background","card"]) { assert.ok(contrast(t.muted,t[role]) >= 4.5, `${theme}: metadata on ${role}`); assert.ok(contrast(t.accent,t[role]) >= 4.5, `${theme}: interactive text on ${role}`); }
  }
});
