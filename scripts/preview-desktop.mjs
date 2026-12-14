import http from "node:http";
import fs from "node:fs";
import path from "node:path";
import { exec } from "node:child_process";
import { fileURLToPath } from "node:url";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const webDir = path.join(root, "specter-ui", "web");
const mime = {
  ".html": "text/html; charset=utf-8",
  ".css": "text/css; charset=utf-8",
  ".js": "application/javascript; charset=utf-8",
  ".png": "image/png",
  ".jpg": "image/jpeg",
  ".svg": "image/svg+xml",
  ".json": "application/json",
};

const server = http.createServer((req, res) => {
  const urlPath = (req.url || "/desktop.html").split("?")[0];
  if (urlPath === "/api/status") {
    res.writeHead(200, { "Content-Type": "application/json" });
    res.end(JSON.stringify({
      os_name: "Spectre OS",
      version: "0.4.0-dev",
      profile: { display_name: "Brendon" },
      config: { enabled: true, mode: "hybrid", local: { model: "qwen2.5:1.5b" }, cloud: { active_provider: "openrouter", providers: {} } },
      system: { os: "Spectre OS 0.3", disk_free_gb: 256.0, disk_total_gb: 512.0, battery_pct: 92 },
      audio: { volume_pct: 95, muted: false },
      bridge: {
        android_waydroid: { available: false, note: "Not integrated in this preview." },
        windows_wine: { available: false, note: "Not integrated in this preview." },
        linux_native: { available: true },
        macos_darling: { darling: false, note: "Experimental and not installed." },
        web_apps: { available: true },
      },
    }));
    return;
  }
  const rel = urlPath === "/" ? "index.html" : urlPath.replace(/^\/+/, "");
  const file = path.join(webDir, rel);
  if (fs.existsSync(file) && fs.statSync(file).isFile()) {
    res.writeHead(200, { "Content-Type": mime[path.extname(file)] || "application/octet-stream" });
    fs.createReadStream(file).pipe(res);
  } else {
    res.writeHead(404);
    res.end("Not found");
  }
});

server.listen(11436, "127.0.0.1", () => {
  const url = "http://127.0.0.1:11436/desktop.html";
  console.log(`Spectre OS v0.4.0-dev Desktop Shell Preview running at ${url}`);
  exec(`start "" "${url}"`);
});
