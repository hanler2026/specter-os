let wallIdx = 0;
let topZ = 50;
let autoHideTopbar = false;
let dockHidden = false;
const openWindows = new Map();

const wallpapers = [
  "/assets/spectre-mountain-gold.jpg",
  "/assets/spectre-gold-waves.jpg",
];

const APP_TITLES = {
  system: "Spectre Settings",
  aura: "AURA Assistant",
  store: "Spectre Store",
  explorer: "Spectre Explorer",
  nearby: "Spectre Drop (Nearby)",
  phonelink: "Spectre Phone Link",
  network: "Wi-Fi & Bluetooth",
  studio: "Spectre Studio",
  trading: "Wall Street Edge — Black Mamba",
  keys: "Spectre AI Models & API Keys",
  apps: "Universal Apps (Android & Windows)",
};

function updateClocks() {
  const now = new Date();
  const timeStr = now.toLocaleTimeString([], { hour: "2-digit", minute: "2-digit", hour12: false });
  const dateStr = now.toLocaleDateString([], { weekday: "short", month: "short", day: "2-digit", year: "numeric" });
  document.getElementById("lock-clock").textContent = timeStr;
  document.getElementById("lock-date").textContent = dateStr;
  document.getElementById("top-clock").textContent = timeStr;
}
setInterval(updateClocks, 1000);
updateClocks();

// Smooth Boot Splash -> Lock Screen transition
setTimeout(() => {
  const splash = document.getElementById("boot-splash");
  if (splash) {
    splash.classList.add("fade-out");
    setTimeout(() => splash.classList.add("hidden"), 650);
  }
}, 1700);

async function api(path, method = "GET", body = null) {
  const opts = { method, headers: { "Content-Type": "application/json" } };
  if (body !== null) opts.body = JSON.stringify(body);
  try {
    const res = await fetch(path, opts);
    return { ok: res.ok, data: await res.json().catch(() => ({})) };
  } catch {
    return { ok: false, data: {} };
  }
}

async function syncTelemetry() {
  const res = await api("/api/status");
  if (!res.ok) return;
  const d = res.data;
  const name = d.profile?.display_name || "Spectre User";
  document.getElementById("lock-username").textContent = name;
  document.getElementById("perf-disk").textContent = `${d.system?.disk_free_gb ?? "?"} GB`;
  document.getElementById("perf-ai").textContent = (d.config?.mode || "hybrid").toUpperCase();
  const bat = d.system?.battery_pct != null ? `${d.system.battery_pct}%` : "AC";
  document.getElementById("perf-bat").textContent = bat;
  document.getElementById("top-bat").textContent = bat;
  document.getElementById("lock-bat").textContent = bat;
  if (d.audio?.volume_pct != null) {
    document.getElementById("top-vol").textContent = `Vol ${d.audio.volume_pct}%`;
  }
}
syncTelemetry();
setInterval(syncTelemetry, 10000);

// Lock Screen
document.getElementById("lock-form").onsubmit = (e) => {
  e.preventDefault();
  document.getElementById("lock-pin").value = "";
  document.getElementById("lock-screen").classList.add("hidden");
  document.getElementById("desktop-shell").classList.remove("hidden");
};

window.unlockAndOpen = (tab, standalone = true) => {
  document.getElementById("lock-screen").classList.add("hidden");
  document.getElementById("desktop-shell").classList.remove("hidden");
  openAppWindow(tab, standalone);
};

window.lockDesktop = () => {
  document.getElementById("desktop-shell").classList.add("hidden");
  document.getElementById("lock-screen").classList.remove("hidden");
};

// Multi-Window Standalone App Manager (Draggable + — □ ✕ Controls)
window.openAppWindow = (tab, standalone = true) => {
  hideCtxMenu();
  const key = `${tab}-${standalone ? "app" : "settings"}`;
  if (openWindows.has(key)) {
    const existing = openWindows.get(key);
    existing.classList.remove("hidden");
    existing.style.zIndex = String(++topZ);
    return;
  }

  const layer = document.getElementById("windows-layer");
  const win = document.createElement("div");
  win.className = "app-window glass-panel";
  const offset = (openWindows.size % 5) * 28;
  win.style.left = `${Math.max(24, Math.floor((window.innerWidth - 980) / 2) + offset)}px`;
  win.style.top = `${60 + offset}px`;
  win.style.zIndex = String(++topZ);

  const title = APP_TITLES[tab] || "Spectre OS";
  const url = `/?tab=${encodeURIComponent(tab)}${standalone ? "&standalone=1" : ""}`;

  win.innerHTML = `
    <div class="win-titlebar">
      <div class="win-title">${title}</div>
      <div class="win-controls">
        <button class="win-btn min" title="Minimize">&#8212;</button>
        <button class="win-btn max" title="Maximize">&#9633;</button>
        <button class="win-btn close" title="Close">&#10005;</button>
      </div>
    </div>
    <iframe class="win-frame" src="${url}"></iframe>
  `;

  win.addEventListener("mousedown", () => { win.style.zIndex = String(++topZ); });
  win.querySelector(".min").onclick = () => { win.classList.add("hidden"); };
  win.querySelector(".max").onclick = () => { win.classList.toggle("maximized"); };
  win.querySelector(".close").onclick = () => {
    win.remove();
    openWindows.delete(key);
  };

  // Drag window by titlebar
  const bar = win.querySelector(".win-titlebar");
  bar.addEventListener("mousedown", (e) => {
    if (e.target.closest(".win-controls") || win.classList.contains("maximized")) return;
    const startX = e.clientX;
    const startY = e.clientY;
    const rect = win.getBoundingClientRect();
    const onMove = (ev) => {
      win.style.left = `${Math.max(0, rect.left + ev.clientX - startX)}px`;
      win.style.top = `${Math.max(0, rect.top + ev.clientY - startY)}px`;
    };
    const onUp = () => {
      window.removeEventListener("mousemove", onMove);
      window.removeEventListener("mouseup", onUp);
    };
    window.addEventListener("mousemove", onMove);
    window.addEventListener("mouseup", onUp);
  });

  layer.appendChild(win);
  openWindows.set(key, win);
};

window.showCleanDesktop = () => {
  openWindows.forEach((w) => w.classList.add("hidden"));
};

// Auto-Hide Top Bar
const topbar = document.getElementById("os-topbar");
const hoverZone = document.getElementById("top-hover-zone");

window.toggleAutoHideTopbar = () => {
  autoHideTopbar = !autoHideTopbar;
  topbar.classList.toggle("autohide", autoHideTopbar);
  document.getElementById("topbar-pin-btn").textContent = autoHideTopbar ? "Pinned Off" : "Auto-Hide";
  hideCtxMenu();
};

hoverZone.addEventListener("mouseenter", () => {
  if (autoHideTopbar) topbar.classList.add("revealed");
});
topbar.addEventListener("mouseleave", () => {
  if (autoHideTopbar) topbar.classList.remove("revealed");
});

// Hideable Floating Dock + Small Gold Pull-Up Handle
window.hideDock = () => {
  dockHidden = true;
  document.getElementById("os-dock-wrap").classList.add("dock-hidden");
  document.getElementById("dock-restore-pill").classList.remove("hidden");
  hideCtxMenu();
};

window.showDock = () => {
  dockHidden = false;
  document.getElementById("os-dock-wrap").classList.remove("dock-hidden");
  document.getElementById("dock-restore-pill").classList.add("hidden");
  hideCtxMenu();
};

window.toggleDockVisibility = () => {
  if (dockHidden) showDock();
  else hideDock();
};

window.toggleWidgets = () => {
  document.getElementById("right-widgets").classList.toggle("hidden");
  hideCtxMenu();
};

window.toggleLeftRail = () => {
  document.getElementById("left-rail").classList.toggle("hidden");
  hideCtxMenu();
};

window.switchWallpaper = () => {
  wallIdx = (wallIdx + 1) % wallpapers.length;
  document.body.style.backgroundImage = `url("${wallpapers[wallIdx]}")`;
  hideCtxMenu();
};

window.doPower = async (action) => {
  await api("/api/system/power", "POST", { action });
};

window.launchNative = async (tool) => {
  if (tool === "browser" || tool === "terminal") {
    await api("/api/aura/command", "POST", { text: `open ${tool}` });
  } else {
    await api("/api/system/launch", "POST", { tool });
  }
  hideCtxMenu();
};

document.getElementById("top-search-form").onsubmit = async (e) => {
  e.preventDefault();
  const q = document.getElementById("top-search-input").value.trim();
  if (!q) return;
  document.getElementById("top-search-input").value = "";
  openAppWindow("aura", true);
};

document.getElementById("widget-ai-form").onsubmit = async (e) => {
  e.preventDefault();
  const inp = document.getElementById("widget-ai-input");
  const prompt = inp.value.trim();
  if (!prompt) return;
  inp.value = "";
  const box = document.getElementById("widget-ai-reply");
  box.classList.remove("hidden");
  box.textContent = "Thinking...";
  const res = await api("/api/chat", "POST", { prompt, web_search: true });
  box.textContent = res.ok ? (res.data.reply || "Done.") : (res.data.error || "Enable Spectre AI in Settings.");
};

const ctx = document.getElementById("ctx-menu");
function hideCtxMenu() { ctx.classList.add("hidden"); }

document.getElementById("desktop-canvas").addEventListener("contextmenu", (e) => {
  e.preventDefault();
  ctx.style.left = `${Math.min(e.clientX, window.innerWidth - 230)}px`;
  ctx.style.top = `${Math.min(e.clientY, window.innerHeight - 310)}px`;
  ctx.classList.remove("hidden");
});
window.addEventListener("click", hideCtxMenu);
