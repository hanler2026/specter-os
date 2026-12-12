import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
let issues = 0;

function warn(msg) {
  issues++;
  console.log("[ISSUE]", msg);
}

function checkDomIds(htmlRel, jsRel) {
  const html = fs.readFileSync(path.join(root, htmlRel), "utf8");
  const js = fs.readFileSync(path.join(root, jsRel), "utf8");
  const idsInHtml = new Set([...html.matchAll(/id=["']([^"']+)["']/g)].map((m) => m[1]));
  const idsInJs = new Set([...js.matchAll(/getElementById\(["']([^"']+)["']\)/g)].map((m) => m[1]));
  const missing = [...idsInJs].filter((id) => !idsInHtml.has(id));
  if (missing.length) warn(`DOM ID mismatch (${jsRel} -> ${htmlRel}): missing ${missing.join(", ")}`);
  else console.log(`[OK] DOM IDs (${jsRel} -> ${htmlRel}): ${idsInJs.size}/${idsInJs.size}`);
}

checkDomIds("specter-ui/web/index.html", "specter-ui/web/app.js");
checkDomIds("specter-mobile/index.html", "specter-mobile/mobile.js");

const emojiRe = /[\u{1F300}-\u{1FAFF}\u{2600}-\u{27BF}]/gu;
for (const f of ["specter-ui/web/index.html", "specter-ui/web/app.js", "specter-ui/web/setup.html", "specter-mobile/index.html", "specter-mobile/mobile.js"]) {
  const txt = fs.readFileSync(path.join(root, f), "utf8");
  const found = [...new Set(txt.match(emojiRe) || [])];
  if (found.length) warn(`Emojis found in ${f}: ${found.join(" ")}`);
  else console.log(`[OK] Zero emojis in ${f}`);
}

// Check stale references
for (const f of [
  "os/config/includes.chroot/etc/calamares/branding/specter/branding.desc",
  "os/config/hooks/live/0120-configure-specter.hook.chroot",
  "os/build.sh",
  "specter-ai/__init__.py",
  "specter-ai/harness.py",
]) {
  const txt = fs.readFileSync(path.join(root, f), "utf8");
  if (/(?<!0\.)\b0\.1\b/.test(txt) || txt.includes("specter-liquid-glass.svg") || txt.includes("specter-logo.svg")) {
    warn(`Stale v0.1 or old asset reference in ${f}`);
  } else {
    console.log(`[OK] Clean branding/version in ${f}`);
  }
}

// Check all UI /api/* routes exist in gateway.py
const gw = fs.readFileSync(path.join(root, "specter-ai/gateway.py"), "utf8");
for (const f of ["specter-ui/web/app.js", "specter-ui/web/setup.html", "specter-mobile/mobile.js"]) {
  const txt = fs.readFileSync(path.join(root, f), "utf8");
  const eps = new Set(txt.match(/\/api\/[a-z0-9\-\/]+/g) || []);
  for (const ep of eps) {
    if (!gw.includes(ep)) warn(`Missing gateway route: ${f} -> ${ep}`);
  }
}
console.log("[OK] Gateway route check finished");

// Check os/build.sh APK staging bug
const buildSh = fs.readFileSync(path.join(root, "os/build.sh"), "utf8");
const buildYml = fs.readFileSync(path.join(root, ".github/workflows/build-iso.yml"), "utf8");
if (buildYml.includes("includes.chroot/opt/specter/downloads/spectre-mobile.apk") && buildSh.includes('rm -rf "${OPT_SPECTER}"')) {
  warn("CRITICAL: build-iso.yml copies spectre-mobile.apk into includes.chroot/opt/specter BEFORE os/build.sh runs rm -rf OPT_SPECTER!");
}

// Check Android assets are identical to specter-mobile/
for (const f of ["index.html", "mobile.js", "manifest.json"]) {
  const a = fs.readFileSync(path.join(root, "specter-mobile", f), "utf8");
  const b = fs.readFileSync(path.join(root, "specter-mobile/android/app/src/main/assets", f), "utf8");
  if (a !== b) warn(`Android asset out of sync: ${f}`);
}

console.log(`\nAudit finished with ${issues} issue(s).`);
process.exit(issues > 0 ? 1 : 0);
