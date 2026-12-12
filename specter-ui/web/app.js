let state = null;
let btPowered = false;
const chatHistory = [];

async function api(path, method = "GET", body = null) {
  const opts = { method, headers: { "Content-Type": "application/json" } };
  if (body !== null) opts.body = JSON.stringify(body);
  const res = await fetch(path, opts);
  const data = await res.json().catch(() => ({}));
  return { ok: res.ok, status: res.status, data };
}

function appendMessage(role, text, meta = "") {
  const log = document.getElementById("chat-log");
  const div = document.createElement("div");
  div.className = `msg ${role}`;
  if (meta) {
    const m = document.createElement("div");
    m.className = "msg-meta";
    m.textContent = meta;
    div.appendChild(m);
  }
  const b = document.createElement("div");
  b.className = "msg-body";
  b.textContent = text;
  div.appendChild(b);
  log.appendChild(div);
  log.scrollTop = log.scrollHeight;
}

window.setWall = async (path) => {
  const res = await api("/api/system/wallpaper", "POST", { path });
  document.getElementById("sys-feedback").textContent = res.ok ? "Wallpaper updated." : (res.data.error || "Active on Spectre OS Linux.");
};

window.toggleIcons = async (show) => {
  const res = await api("/api/system/desktop-icons", "POST", { show });
  document.getElementById("sys-feedback").textContent = res.data.message || res.data.error || "";
};

window.launchTool = async (tool) => {
  const res = await api("/api/system/launch", "POST", { tool });
  document.getElementById("sys-feedback").textContent = res.ok
    ? `Launched ${tool}.`
    : res.data.error || "Unable to launch tool on this host.";
};

window.doPower = async (action) => {
  if (["restart", "shutdown"].includes(action) && !confirm(`Are you sure you want to ${action} Specter OS?`)) {
    return;
  }
  const res = await api("/api/system/power", "POST", { action });
  document.getElementById("sys-feedback").textContent = res.data.message || res.data.error || "";
};

async function loadNetwork() {
  const wifiEl = document.getElementById("wifi-list");
  const statusEl = document.getElementById("wifi-status");
  statusEl.textContent = "Scanning Wi-Fi networks...";
  const res = await api("/api/system/wifi");
  if (!res.ok || !res.data.supported) {
    statusEl.textContent = res.data.note || "Wi-Fi management is active when running on Specter OS.";
    wifiEl.innerHTML = "";
  } else if (!res.data.enabled) {
    statusEl.textContent = "Wi-Fi radio is turned OFF.";
    wifiEl.innerHTML = `<button class="btn-primary" onclick="enableWifi()">Turn Wi-Fi ON</button>`;
  } else {
    const nets = res.data.networks || [];
    statusEl.textContent = `Found ${nets.length} Wi-Fi network(s).`;
    wifiEl.innerHTML = "";
    nets.forEach((n) => {
      const row = document.createElement("div");
      row.className = "glass-inner provider-row";
      row.innerHTML = `
        <div><strong>${n.ssid}</strong> ${n.active ? '<span class="tag">Connected</span>' : ""}</div>
        <div class="muted small">Signal: ${n.signal}% · ${n.security}</div>
        <input class="glass-input wifi-pass" type="password" placeholder="${n.active ? "Connected" : "Wi-Fi Password"}" ${n.active ? "disabled" : ""} />
        <button class="btn-primary" ${n.active ? "disabled" : ""}>${n.active ? "Active" : "Connect"}</button>
      `;
      row.querySelector("button").onclick = async () => {
        const pass = row.querySelector(".wifi-pass").value;
        statusEl.textContent = `Connecting to ${n.ssid}...`;
        const c = await api("/api/system/wifi/connect", "POST", { ssid: n.ssid, password: pass });
        statusEl.textContent = c.ok ? `Connected to ${n.ssid}!` : `Failed: ${c.data.message || c.data.error}`;
        if (c.ok) loadNetwork();
      };
      wifiEl.appendChild(row);
    });
  }

  const bt = await api("/api/system/bluetooth");
  const btBox = document.getElementById("bt-box");
  if (bt.ok && bt.data.supported) {
    btPowered = bt.data.powered;
    const devs = (bt.data.devices || []).map((d) => `${d.name} (${d.mac})`).join(", ") || "No paired devices yet";
    btBox.innerHTML = `
      <div class="card-top"><h4>Bluetooth Adapter</h4><span class="pill ${btPowered ? "pill-on" : "pill-off"}">${btPowered ? "ON" : "OFF"}</span></div>
      <p class="muted small">${devs}</p>
      <button class="btn-secondary" onclick="launchTool('bluetooth_manager')">Open Bluetooth Manager</button>
    `;
  } else {
    btBox.innerHTML = `<p class="muted small">Bluetooth adapter management is active on Specter OS hardware.</p>`;
  }
}

window.enableWifi = async () => {
  await api("/api/system/wifi/toggle", "POST", { enabled: true });
  loadNetwork();
};

function renderStatus() {
  if (!state) return;
  const cfg = state.config;
  const enabled = cfg.enabled && cfg.mode !== "off";

  // Greeting & System info
  const prof = state.profile || {};
  document.getElementById("profile-greeting").textContent = `${prof.display_name || "Specter User"} · v0.2 Developer Edition`;
  document.getElementById("acc-name").value = prof.display_name || "";
  document.getElementById("acc-email").value = prof.email || "";

  const sys = state.system || {};
  const batText = sys.battery_pct != null ? ` · Battery ${sys.battery_pct}%` : "";
  document.getElementById("sys-summary").textContent = `${sys.os || "Specter OS 0.2"} · ${sys.disk_free_gb ?? "?"} GB free / ${sys.disk_total_gb ?? "?"} GB${batText}`;

  if (state.audio) {
    const v = state.audio.volume_pct ?? 90;
    document.getElementById("vol-slider").value = v;
    document.getElementById("vol-label").textContent = state.audio.muted ? "MUTED" : `${v}%`;
  }

  const toggle = document.getElementById("master-ai-toggle");
  toggle.checked = enabled;

  const pill = document.getElementById("ai-status-pill");
  pill.textContent = enabled ? `AI: ${cfg.mode.toUpperCase()}` : "AI: OFF";
  pill.className = `pill ${enabled ? "pill-on" : "pill-off"}`;

  document.querySelectorAll("#mode-buttons button").forEach((btn) => {
    btn.classList.toggle("active", btn.dataset.mode === cfg.mode);
  });

  document.getElementById("ai-off-banner").classList.toggle("hidden", enabled);
  document.getElementById("chat-input").disabled = !enabled;
  document.getElementById("chat-send").disabled = !enabled;

  // Studio apps & project selector
  const studioGrid = document.getElementById("studio-apps-grid");
  const studioSelect = document.getElementById("studio-project-select");
  const studioApps = state.studio_apps || [];
  if (studioSelect) {
    const prev = studioSelect.value;
    studioSelect.innerHTML = `<option value="">Auto-create project</option>` + studioApps.map((a) => `<option value="${a.slug}">${a.app_name}</option>`).join("");
    if (prev) studioSelect.value = prev;
  }
  if (studioApps.length === 0) {
    studioGrid.innerHTML = `<div class="glass-inner card"><p class="muted small">No projects yet. Create a project or run the Specter Studio Agent above!</p></div>`;
  } else {
    studioGrid.innerHTML = studioApps
      .map(
        (a) => `
      <div class="glass-inner card">
        <div class="card-top"><h4>${a.app_name}</h4><span class="tag">${a.app_type || "project"}</span></div>
        <p class="muted small">${a.summary || ""}</p>
        <div style="display:flex;gap:6px;">
          <button class="btn-secondary" onclick="openProjectTree('${a.slug}')">Files</button>
          ${a.preview_url ? `<a class="btn-primary" style="text-decoration:none;" href="${a.preview_url}" target="_blank">Open App</a>` : ""}
        </div>
      </div>`
      )
      .join("");
  }

  // Wall Street Edge saved accounts
  const trAccts = state.trading?.accounts || [];
  const trList = document.getElementById("tr-accounts-list");
  if (trList) {
    trList.innerHTML = trAccts.length
      ? trAccts.map((a) => `<div class="glass-inner card"><div class="card-top"><h4>${a.label}</h4><span class="tag">${a.mode}</span></div><p class="muted small">${a.broker} · ${a.server} · Login: ${a.login}</p></div>`).join("")
      : `<div class="glass-inner card"><p class="muted small">No MT5 accounts saved yet. Add Deriv, Exness, or any MT5 broker above.</p></div>`;
  }

  // Ollama badge & installed models
  const ol = state.ollama || {};
  const badge = document.getElementById("ollama-badge");
  if (!enabled) {
    badge.textContent = "Ollama: Paused (AI OFF)";
    badge.className = "pill pill-off";
  } else if (ol.online) {
    badge.textContent = `Ollama: ONLINE (${ol.models.length} models)`;
    badge.className = "pill pill-on";
  } else {
    badge.textContent = "Ollama: OFFLINE";
    badge.className = "pill pill-off";
  }

  const instContainer = document.getElementById("installed-models");
  instContainer.innerHTML = "";
  const installed = ol.models || [];
  if (installed.length === 0) {
    instContainer.innerHTML = `<div class="glass-inner card"><p class="muted">No local models pulled yet. Pull one below once connected to Wi-Fi.</p></div>`;
  } else {
    installed.forEach((m) => {
      const active = cfg.local.model === m.name;
      const card = document.createElement("div");
      card.className = "glass-inner card";
      card.innerHTML = `
        <div class="card-top"><h4>${m.name}</h4><span class="tag">${m.size_gb} GB</span></div>
        <button class="btn-secondary">${active ? "Active Local Model" : "Set as Default"}</button>
      `;
      card.querySelector("button").onclick = async () => {
        await api("/api/config", "POST", { local_model: m.name });
        await refresh();
      };
      instContainer.appendChild(card);
    });
  }

  // Recommended local models
  const recContainer = document.getElementById("recommended-models");
  recContainer.innerHTML = "";
  (state.recommended_models || []).forEach((m) => {
    const card = document.createElement("div");
    card.className = "glass-inner card";
    card.innerHTML = `
      <div class="card-top"><h4>${m.name}</h4><span class="tag">${m.tag}</span></div>
      <p class="muted small">${m.description}</p>
      <div class="card-top"><span class="muted small">${m.size}</span><button class="btn-secondary">Pull</button></div>
    `;
    card.querySelector("button").onclick = () => pullModel(m.name);
    recContainer.appendChild(card);
  });

  // BYOK Providers
  const provContainer = document.getElementById("providers-list");
  provContainer.innerHTML = "";
  const providers = cfg.cloud.providers || {};
  Object.entries(providers).forEach(([key, p]) => {
    const isActive = cfg.cloud.active_provider === key;
    const row = document.createElement("div");
    row.className = "glass-inner provider-row";
    row.innerHTML = `
      <div>
        <strong>${p.label || key}</strong> ${isActive ? '<span class="tag">Active</span>' : ""}
        <div class="muted small">${p.has_key ? `Saved: ${p.api_key_masked}` : "No API key saved"}</div>
      </div>
      <input class="glass-input prov-model" value="${p.model}" placeholder="Model ID" />
      <input class="glass-input prov-key" type="password" placeholder="${p.has_key ? "Enter new key to replace..." : "Paste API key..."}" />
      <div style="display:flex;gap:6px;">
        <button class="btn-primary save-btn">Save</button>
        <button class="btn-secondary use-btn">Use</button>
      </div>
    `;
    row.querySelector(".save-btn").onclick = async () => {
      const apiKey = row.querySelector(".prov-key").value.trim();
      const model = row.querySelector(".prov-model").value.trim();
      await api("/api/config", "POST", {
        active_provider: key,
        provider_update: { provider: key, api_key: apiKey || undefined, model },
      });
      await refresh();
    };
    row.querySelector(".use-btn").onclick = async () => {
      await api("/api/config", "POST", { active_provider: key });
      await refresh();
    };
    provContainer.appendChild(row);
  });

  // Universal Apps Bridge
  const b = state.bridge || {};
  const bridgeGrid = document.getElementById("bridge-grid");
  const items = [
    { title: "Android Apps (.apk)", ok: b.android_waydroid?.available, desc: "Passwordless Waydroid container on Wayland (e.g., WhatsApp)." },
    { title: "Windows Apps (.exe / .msi)", ok: b.windows_wine?.available, desc: "Full Wine32 + Wine64 compatibility layer." },
    { title: "Linux Native & Flatpak", ok: b.linux_native?.available, desc: "Native APT, Flatpak (Flathub), and AppImage." },
    { title: "Apple & Web Apps (PWA)", ok: b.apple_compat?.pwa_browser, desc: "Standalone dock web apps + optional Darling." },
  ];
  bridgeGrid.innerHTML = items
    .map(
      (it) => `
      <div class="glass-inner card">
        <div class="card-top"><h4>${it.title}</h4><span class="pill ${it.ok ? "pill-on" : "pill-off"}">${it.ok ? "READY" : "SPECTER OS"}</span></div>
        <p class="muted small">${it.desc}</p>
      </div>`
    )
    .join("");
}

window.pullModel = async function pullModel(name) {
  const statusEl = document.getElementById("pull-status");
  const studioEl = document.getElementById("studio-status");
  const msg = `Downloading ${name} via Ollama...`;
  if (statusEl) statusEl.textContent = msg;
  if (studioEl) studioEl.textContent = msg;
  const res = await api("/api/models/pull", "POST", { model: name });
  if (res.ok) {
    await api("/api/config", "POST", { local_model: name });
    const okMsg = `Ready! ${name} downloaded and set as your active local AI model.`;
    if (statusEl) statusEl.textContent = okMsg;
    if (studioEl) studioEl.textContent = okMsg;
    await refresh();
  } else {
    const errMsg = `Pull failed: ${res.data.error || "Ensure Wi-Fi is connected and Ollama is running."}`;
    if (statusEl) statusEl.textContent = errMsg;
    if (studioEl) studioEl.textContent = errMsg;
  }
};

async function refresh() {
  const res = await api("/api/status");
  if (res.ok) {
    state = res.data;
    renderStatus();
  }
}

// Event bindings
document.querySelectorAll(".nav-btn").forEach((btn) => {
  btn.onclick = () => {
    document.querySelectorAll(".nav-btn").forEach((b) => b.classList.remove("active"));
    document.querySelectorAll(".tab-view").forEach((t) => t.classList.remove("active"));
    btn.classList.add("active");
    document.getElementById(`tab-${btn.dataset.tab}`).classList.add("active");
    if (btn.dataset.tab === "network") loadNetwork();
    if (btn.dataset.tab === "comm") loadComm();
    if (btn.dataset.tab === "gallery") loadGallery();
    if (btn.dataset.tab === "store") { loadStore(); loadDownloads(); }
    if (btn.dataset.tab === "explorer") loadExplorer("");
    if (btn.dataset.tab === "nearby") loadNearby();
    if (btn.dataset.tab === "aura") loadAura();
    if (btn.dataset.tab === "phonelink") loadPhoneLink();
  };
});

function auraSpeak(text) {
  if (!text || !("speechSynthesis" in window)) return;
  try {
    window.speechSynthesis.cancel();
    const u = new SpeechSynthesisUtterance(text);
    u.rate = 1.02;
    window.speechSynthesis.speak(u);
  } catch {}
}

async function loadAura() {
  const res = await api("/api/aura/status");
  if (!res.ok) return;
  const d = res.data;
  document.getElementById("aura-perm-toggle").checked = Boolean(d.require_permission);
  document.querySelectorAll("#aura-mode-btns button").forEach((b) => {
    b.className = b.dataset.amode === d.mode ? "btn-primary" : "btn-secondary";
  });

  const perms = d.pending_permissions || [];
  const pEl = document.getElementById("aura-perms");
  pEl.innerHTML = perms.length
    ? perms
        .map(
          (p) => `<div class="glass-inner provider-row" style="grid-template-columns:1.5fr 0.6fr auto;">
          <div><strong>${p.action_type}</strong><div class="muted small">${p.description}</div></div>
          <div class="muted small">${p.ts}</div>
          <div style="display:flex;gap:6px;">
            <button class="btn-primary" onclick="decideAuraPerm('${p.id}', true)">Approve</button>
            <button class="btn-secondary" onclick="decideAuraPerm('${p.id}', false)">Deny</button>
          </div>
        </div>`
        )
        .join("")
    : `<div class="muted small">No pending permission requests.</div>`;

  const feed = d.feed || [];
  document.getElementById("aura-feed").innerHTML = feed
    .map((f) => `<div class="glass-inner" style="padding:10px 12px;"><div class="msg-meta">${f.title} · ${f.ts}</div><div class="muted small">${f.message}</div></div>`)
    .join("");
}

window.decideAuraPerm = async (id, approve) => {
  const res = await api("/api/aura/permission", "POST", { id, approve });
  const box = document.getElementById("aura-reply-box");
  box.classList.remove("hidden");
  box.innerHTML = `<div class="muted small">${res.data.message || JSON.stringify(res.data.result || {})}</div>`;
  loadAura();
};

async function runAuraCommand(text) {
  const box = document.getElementById("aura-reply-box");
  box.classList.remove("hidden");
  box.innerHTML = `<div class="muted small">AURA is processing...</div>`;
  const res = await api("/api/aura/command", "POST", { text });
  if (res.ok) {
    const say = res.data.say || "Done.";
    box.innerHTML = `<div><strong>AURA:</strong> ${say}</div>${res.data.result ? `<div class="muted small" style="margin-top:6px;">${JSON.stringify(res.data.result)}</div>` : ""}`;
    auraSpeak(say);
    loadAura();
  } else {
    box.innerHTML = `<div class="muted small">AURA notice: ${res.data.error || "Enable Spectre AI first."}</div>`;
  }
}

let currentExpPath = "";

async function loadStore() {
  const cat = document.getElementById("store-cat")?.value || "All";
  const q = document.getElementById("store-search")?.value || "";
  const res = await api(`/api/store/catalog?category=${encodeURIComponent(cat)}&q=${encodeURIComponent(q)}`);
  const grid = document.getElementById("store-grid");
  if (!res.ok) return;
  const apps = res.data.apps || [];
  grid.innerHTML = apps
    .map(
      (a) => `
    <div class="glass-inner card">
      <div class="card-top"><h4>${a.name}</h4><span class="tag">${a.compat}</span></div>
      <p class="muted small">${a.description}</p>
      <div class="card-top">
        <span class="muted small">${a.category} · v${a.version}</span>
        <button class="${a.installed ? "btn-secondary" : "btn-primary"}" onclick="installStoreApp('${a.id}')">${a.installed ? "Installed" : "Install"}</button>
      </div>
    </div>`
    )
    .join("");
}

window.installStoreApp = async (id) => {
  const res = await api("/api/store/install", "POST", { id });
  document.getElementById("store-status").textContent = res.data.message || res.data.error || "";
};

async function loadExplorer(pathStr) {
  const res = await api(`/api/explorer/list?path=${encodeURIComponent(pathStr || "")}`);
  const st = await api("/api/explorer/storage");
  if (st.ok) {
    document.getElementById("exp-storage-pill").textContent = `Storage: ${st.data.used_gb} / ${st.data.total_gb} GB (${st.data.used_pct}%)`;
  }
  if (!res.ok || !res.data.ok) return;
  currentExpPath = res.data.path;
  document.getElementById("exp-path").textContent = `Location: ${currentExpPath}`;
  const qb = document.getElementById("exp-quick-bar");
  qb.innerHTML = (res.data.parent ? `<button class="btn-secondary" onclick="loadExplorer('${res.data.parent.replace(/\\/g, "\\\\")}')">Up</button>` : "") +
    (res.data.quick_access || []).map((q) => `<button class="btn-secondary" onclick="loadExplorer('${q.path.replace(/\\/g, "\\\\")}')">${q.name}</button>`).join("");

  const list = document.getElementById("exp-list");
  list.innerHTML = (res.data.entries || [])
    .map((e) => {
      const safe = e.path.replace(/\\/g, "\\\\").replace(/'/g, "\\'");
      return `<div class="glass-inner provider-row" style="grid-template-columns:1.5fr 0.7fr 0.8fr auto;">
        <div><strong>${e.is_dir ? "[DIR] " : ""}${e.name}</strong></div>
        <div class="muted small">${e.is_dir ? "Folder" : `${Math.round(e.size_bytes / 1024)} KB`}</div>
        <div class="muted small">${e.modified}</div>
        <div style="display:flex;gap:6px;">
          ${e.is_dir ? `<button class="btn-secondary" onclick="loadExplorer('${safe}')">Open</button>` : ""}
          <button class="btn-secondary" onclick="deleteExpItem('${safe}')">Delete</button>
        </div>
      </div>`;
    })
    .join("");
}

window.loadExplorer = loadExplorer;
window.deleteExpItem = async (p) => {
  if (!confirm(`Delete ${p}?`)) return;
  await api("/api/explorer/delete", "POST", { path: p });
  loadExplorer(currentExpPath);
};

async function loadNearby() {
  const res = await api("/api/nearby/peers");
  if (!res.ok) return;
  document.getElementById("nearby-self").textContent = `This PC: ${res.data.host} (${res.data.local_ip}:11435) — Use this IP in Spectre Mobile Companion.`;
  const grid = document.getElementById("nearby-peers");
  const peers = res.data.peers || [];
  grid.innerHTML = peers.length
    ? peers.map((p) => `<div class="glass-inner card"><div class="card-top"><h4>${p.name}</h4><span class="tag">${p.ip}</span></div><button class="btn-secondary" onclick="document.getElementById('nb-ip').value='${p.ip}'">Select Peer</button></div>`).join("")
    : `<div class="glass-inner card"><p class="muted small">No other Spectre OS PCs detected on this Wi-Fi/Hotspot yet. You can still enter a peer IP directly below.</p></div>`;
  document.getElementById("nb-msgs").innerHTML = (res.data.messages || [])
    .map((m) => `<div class="muted small"><strong>${m.from}</strong> [${m.ts}]: ${m.text}</div>`)
    .join("");
}

let activeStudioSlug = "";
let activeStudioFile = "";

window.openProjectTree = async (slug) => {
  activeStudioSlug = slug;
  const sel = document.getElementById("studio-project-select");
  if (sel) sel.value = slug;
  const res = await api(`/api/studio/tree?slug=${encodeURIComponent(slug)}`);
  const treeEl = document.getElementById("studio-tree");
  if (!res.ok || !res.data.ok) {
    treeEl.textContent = res.data.error || "Could not load project tree.";
    return;
  }
  const files = res.data.files || [];
  treeEl.innerHTML = files.length
    ? files.map((f) => f.is_dir ? `<div>[DIR] ${f.path}</div>` : `<div><a href="#" style="color:#fde68a;text-decoration:none;" onclick="openProjectFile('${slug}','${f.path}');return false;">[FILE] ${f.path}</a></div>`).join("")
    : "Empty project.";
};

window.openProjectFile = async (slug, path) => {
  activeStudioSlug = slug;
  activeStudioFile = path;
  const res = await api(`/api/studio/file?slug=${encodeURIComponent(slug)}&path=${encodeURIComponent(path)}`);
  if (res.ok && res.data.ok) {
    document.getElementById("studio-editor-title").textContent = `${slug}/${path}`;
    document.getElementById("studio-editor").value = res.data.content;
    document.getElementById("studio-save-file").classList.remove("hidden");
  }
};

async function loadComm() {
  const s = await api("/api/social/state");
  if (s.ok) {
    const msgs = s.data.messages || [];
    document.getElementById("soc-messages").innerHTML = msgs
      .map((m) => `<div class="msg assistant" style="max-width:100%;padding:8px 10px;"><div class="msg-meta">${m.from} → ${m.to} · ${m.ts}</div><div class="msg-body">${m.text}</div></div>`)
      .join("");
  }
  const ml = await api("/api/mail/state");
  if (ml.ok) {
    document.getElementById("mail-list").innerHTML = (ml.data.mails || [])
      .map((m) => `<div class="glass-inner" style="padding:8px;"><div class="msg-meta">${m.subject} (${m.folder})</div><div class="muted small">${m.from} → ${m.to}: ${m.body}</div></div>`)
      .join("");
  }
}

async function loadGallery() {
  const res = await api("/api/gallery/list");
  const grid = document.getElementById("gal-grid");
  const imgs = res.ok ? (res.data.images || []) : [];
  if (imgs.length === 0) {
    grid.innerHTML = `<div class="glass-inner card"><p class="muted small">No images found yet in Pictures, Downloads, or Desktop.</p></div>`;
    return;
  }
  grid.innerHTML = imgs
    .slice(0, 24)
    .map(
      (im) => `
    <div class="glass-inner card">
      <img src="/api/gallery/file?path=${encodeURIComponent(im.path)}" alt="${im.name}" style="width:100%;height:140px;object-fit:cover;border-radius:10px;" loading="lazy" />
      <div class="muted small">${im.name} (${im.folder})</div>
    </div>`
    )
    .join("");
}

document.getElementById("master-ai-toggle").onchange = async (e) => {
  await api("/api/toggle", "POST", { enabled: e.target.checked });
  await refresh();
};

document.querySelectorAll("#mode-buttons button").forEach((btn) => {
  btn.onclick = async () => {
    await api("/api/config", "POST", { mode: btn.dataset.mode });
    await refresh();
  };
});

document.getElementById("vol-slider").oninput = async (e) => {
  const v = Number(e.target.value);
  document.getElementById("vol-label").textContent = `${v}%`;
  await api("/api/system/audio", "POST", { volume_pct: v, mute: false });
};

document.getElementById("vol-mute-btn").onclick = async () => {
  const muted = !(state?.audio?.muted);
  await api("/api/system/audio", "POST", { mute: muted });
  await refresh();
};

document.getElementById("tap-on-btn").onclick = async () => {
  await api("/api/system/trackpad", "POST", { tap_to_click: true });
  document.getElementById("sys-feedback").textContent = "Trackpad tap-to-click enabled!";
};

document.getElementById("natural-on-btn").onclick = async () => {
  await api("/api/system/trackpad", "POST", { natural_scroll: true });
  document.getElementById("sys-feedback").textContent = "Trackpad natural scrolling enabled!";
};

document.getElementById("wifi-scan-btn").onclick = () => loadNetwork();
document.getElementById("bt-toggle-btn").onclick = async () => {
  await api("/api/system/bluetooth/toggle", "POST", { enabled: !btPowered });
  loadNetwork();
};

document.getElementById("pull-custom-btn").onclick = () => {
  const val = document.getElementById("custom-model-input").value.trim();
  if (val) pullModel(val);
};

document.getElementById("studio-create-btn").onclick = async () => {
  const name = document.getElementById("studio-new-name").value.trim();
  if (!name) return;
  const res = await api("/api/studio/create", "POST", { name });
  if (res.ok) {
    document.getElementById("studio-new-name").value = "";
    await refresh();
    openProjectTree(res.data.project.slug);
  }
};

document.getElementById("studio-save-file").onclick = async () => {
  if (!activeStudioSlug || !activeStudioFile) return;
  const content = document.getElementById("studio-editor").value;
  await api("/api/studio/file", "POST", { slug: activeStudioSlug, path: activeStudioFile, content });
  document.getElementById("studio-status").textContent = `Saved ${activeStudioSlug}/${activeStudioFile}`;
};

document.getElementById("studio-build-btn").onclick = async () => {
  const prompt = document.getElementById("studio-prompt").value.trim();
  if (!prompt) return;
  const slug = document.getElementById("studio-project-select").value || undefined;
  const st = document.getElementById("studio-status");
  st.textContent = "Specter Studio Agent is running tools (reading/writing files & building)...";
  const res = await api("/api/studio/build", "POST", { prompt, slug });
  if (res.ok && res.data.built) {
    st.textContent = `Agent finished "${res.data.app.app_name}": ${res.data.summary || ""}`;
    document.getElementById("studio-editor-title").textContent = "Agent Tool Trace";
    document.getElementById("studio-editor").value = JSON.stringify(res.data.trace || [], null, 2);
    document.getElementById("studio-save-file").classList.add("hidden");
    document.getElementById("studio-prompt").value = "";
    await refresh();
    openProjectTree(res.data.app.slug);
  } else {
    st.textContent = `Studio notice: ${res.data.error || res.data.summary || "Could not run agent."}`;
  }
};

document.getElementById("bm-scan-btn").onclick = async () => {
  const symbol = document.getElementById("tr-inst").value.replace(" (Gold)", "").replace(" (Deriv)", "");
  const balance = Number(document.getElementById("tr-bal").value || 1000);
  const risk_per_trade = Number(document.getElementById("tr-risk").value || 1.0);
  const box = document.getElementById("bm-result");
  box.classList.remove("hidden");
  box.innerHTML = `<p class="muted small">Running Black Mamba Brain on ${symbol}...</p>`;
  const res = await api("/api/trading/analyze", "POST", { symbol, balance, risk_per_trade });
  if (res.ok) {
    const d = res.data;
    const m = d.metrics || {};
    box.innerHTML = `
      <div class="card-top">
        <h4>Black Mamba [${d.specialist}] · ${d.symbol} → ${d.action} ${d.tradeType || ""}</h4>
        <span class="pill ${d.approved ? "pill-on" : "pill-off"}">Confidence: ${d.confidence}% · Tier: ${d.risk?.tier}</span>
      </div>
      <p class="muted small"><strong>Setup:</strong> ${d.setup} — ${d.reason}</p>
      <p class="muted small">Price: ${m.price} · Trend: ${m.trend} · RSI(14): ${m.rsi} · ATR(14): ${m.atr} · EMA8/21: ${m.fastEma} / ${m.slowEma}</p>
    `;
  }
};

document.getElementById("bm-ai-btn").onclick = async () => {
  const symbol = document.getElementById("tr-inst").value.replace(" (Gold)", "").replace(" (Deriv)", "");
  const balance = Number(document.getElementById("tr-bal").value || 1000);
  const risk_per_trade = Number(document.getElementById("tr-risk").value || 1.0);
  const box = document.getElementById("bm-result");
  box.classList.remove("hidden");
  box.innerHTML = `<p class="muted small">Asking Specter AI Trade Co-Pilot (+ Black Mamba Brain &amp; Live Market Web Search) for ${symbol}...</p>`;
  const res = await api("/api/trading/ai-assist", "POST", { symbol, balance, risk_per_trade, web_search: true });
  if (res.ok && res.data.ai?.reply) {
    box.innerHTML = `<div class="card-top"><h4>AI Trade Co-Pilot · ${symbol}</h4><span class="tag">${res.data.ai.backend}</span></div><pre style="white-space:pre-wrap;font-family:inherit;font-size:0.86rem;line-height:1.5;">${res.data.ai.reply}</pre>`;
  } else {
    box.innerHTML = `<p class="muted small">AI Trade Co-Pilot notice: ${res.data.error || "Enable Specter AI with a local model or API key first."}</p>`;
  }
};

document.getElementById("mt5-launch-btn").onclick = async () => {
  const res = await api("/api/trading/mt5", "POST", {});
  document.getElementById("tr-status").textContent = res.data.message || res.data.error || "";
};

document.getElementById("tr-save-acct").onclick = async () => {
  const res = await api("/api/trading/account", "POST", {
    broker: document.getElementById("tr-broker").value,
    server: document.getElementById("tr-server").value,
    login: document.getElementById("tr-login").value,
    mode: document.getElementById("tr-mode").value,
  });
  document.getElementById("tr-status").textContent = res.ok ? "Trading account saved!" : "Failed to save account.";
  await refresh();
};

document.getElementById("tr-calc-btn").onclick = async () => {
  const res = await api("/api/trading/calc", "POST", {
    instrument: document.getElementById("tr-inst").value,
    balance: Number(document.getElementById("tr-bal").value),
    risk_pct: Number(document.getElementById("tr-risk").value),
    entry: Number(document.getElementById("tr-entry").value),
    stop_loss: Number(document.getElementById("tr-sl").value),
    take_profit: Number(document.getElementById("tr-tp").value),
  });
  if (res.ok) {
    const d = res.data;
    document.getElementById("tr-calc-out").innerHTML = `<strong>${d.direction}</strong> · Lot: <strong>${d.recommended_lot}</strong> · Risk: $${d.risk_amount} (${d.sl_pips} pips) · Reward: $${d.reward_amount} · R:R <strong>${d.rr_ratio}</strong>`;
  }
};

document.getElementById("soc-add-btn").onclick = async () => {
  const handle = document.getElementById("soc-handle").value.trim();
  if (!handle) return;
  await api("/api/social/contact", "POST", { handle });
  document.getElementById("soc-to").value = handle;
  document.getElementById("soc-handle").value = "";
  loadComm();
};

document.getElementById("soc-send-btn").onclick = async () => {
  const to = document.getElementById("soc-to").value.trim();
  const text = document.getElementById("soc-text").value.trim();
  if (!to || !text) return;
  await api("/api/social/send", "POST", { to, text });
  document.getElementById("soc-text").value = "";
  loadComm();
};

document.getElementById("mail-send-btn").onclick = async () => {
  const to = document.getElementById("mail-to").value.trim();
  const subject = document.getElementById("mail-sub").value.trim();
  const body = document.getElementById("mail-body").value.trim();
  if (!to || !subject) return;
  await api("/api/mail/send", "POST", { to, subject, body });
  document.getElementById("mail-sub").value = "";
  document.getElementById("mail-body").value = "";
  loadComm();
};

async function loadPhoneLink() {
  const res = await api("/api/phone/devices");
  const grid = document.getElementById("pl-devices");
  if (!res.ok || !grid) return;
  const devs = res.data.devices || [];
  grid.innerHTML = devs.length
    ? devs
        .map(
          (d) => `<div class="glass-inner card">
          <div class="card-top"><h4>${d.model}</h4><span class="tag">Bat: ${d.battery_pct}%</span></div>
          <div class="muted small">${d.serial}</div>
          <div style="display:flex;gap:6px;flex-wrap:wrap;">
            <button class="btn-primary" onclick="plAction('/api/phone/install-apk', '${d.serial}')">Install Spectre APK</button>
            <button class="btn-secondary" onclick="plAction('/api/phone/mirror', '${d.serial}')">Mirror Screen</button>
            <button class="btn-secondary" onclick="plAction('/api/phone/screenshot', '${d.serial}')">Screenshot</button>
          </div>
        </div>`
        )
        .join("")
    : `<div class="glass-inner card"><p class="muted small">${res.data.note || "No Android phones detected yet. Plug in via USB Debugging or pair wirelessly below."}</p></div>`;
}

window.plAction = async (ep, serial) => {
  const res = await api(ep, "POST", { serial });
  document.getElementById("pl-status").textContent = res.data.message || res.data.saved_to || res.data.error || "";
};

document.getElementById("pl-refresh-btn").onclick = () => loadPhoneLink();
document.getElementById("pl-pair-btn").onclick = async () => {
  const res = await api("/api/phone/pair", "POST", {
    host_port: document.getElementById("pl-pair-addr").value,
    code: document.getElementById("pl-pair-code").value,
  });
  document.getElementById("pl-status").textContent = res.data.message || res.data.error || "";
};
document.getElementById("pl-conn-btn").onclick = async () => {
  const res = await api("/api/phone/connect", "POST", { host_port: document.getElementById("pl-conn-addr").value });
  document.getElementById("pl-status").textContent = res.data.message || res.data.error || "";
  loadPhoneLink();
};
document.getElementById("pl-install-btn").onclick = () => plAction("/api/phone/install-apk", "");

document.getElementById("gal-refresh-btn").onclick = () => loadGallery();

async function loadDownloads() {
  const res = await api("/api/downloads/list");
  const el = document.getElementById("dl-list");
  if (!res.ok || !el) return;
  const items = res.data.downloads || [];
  el.innerHTML = items.length
    ? items
        .map(
          (d) => `<div class="glass-inner provider-row" style="grid-template-columns:1.5fr 0.7fr 0.8fr auto;">
          <div><strong>${d.filename}</strong><div class="muted small">${d.saved_to || d.url}</div></div>
          <div class="muted small">${d.size_mb} MB · ${d.progress_pct}%</div>
          <div class="muted small">${d.error || d.started_at}</div>
          <span class="pill ${d.status === "completed" ? "pill-on" : "pill-off"}">${d.status}</span>
        </div>`
        )
        .join("")
    : `<div class="muted small">No downloads yet. Paste any URL above to download directly into ~/Downloads.</div>`;
}

document.getElementById("dl-start-btn").onclick = async () => {
  const url = document.getElementById("dl-url").value.trim();
  const mode = document.getElementById("dl-mode").value;
  if (!url) return;
  await api("/api/downloads/start", "POST", { url, mode });
  document.getElementById("dl-url").value = "";
  loadDownloads();
};

document.getElementById("dl-refresh-btn").onclick = () => loadDownloads();

document.getElementById("store-go-btn").onclick = () => loadStore();
document.getElementById("store-cat").onchange = () => loadStore();
document.getElementById("store-update-btn").onclick = async () => {
  const res = await api("/api/store/update-all", "POST", {});
  document.getElementById("store-status").textContent = res.data.message || res.data.error || "";
};

document.getElementById("exp-ai-btn").onclick = async () => {
  const q = document.getElementById("exp-ai-query").value.trim();
  if (!q) return;
  const res = await api(`/api/explorer/search?q=${encodeURIComponent(q)}`);
  if (res.ok) {
    document.getElementById("exp-path").textContent = `AI Search Results for "${q}" (${res.data.results.length} found)`;
    document.getElementById("exp-list").innerHTML = (res.data.results || [])
      .map((r) => `<div class="glass-inner provider-row" style="grid-template-columns:1.5fr 0.7fr 0.8fr auto;"><div><strong>${r.name}</strong><div class="muted small">${r.path}</div></div><div class="muted small">${r.size_kb} KB</div><div class="muted small">${r.modified}</div><span class="tag">${r.folder}</span></div>`)
      .join("");
  }
};

document.getElementById("exp-mkdir-btn").onclick = async () => {
  const name = document.getElementById("exp-new-folder").value.trim();
  if (!name || !currentExpPath) return;
  await api("/api/explorer/mkdir", "POST", { path: currentExpPath, name });
  document.getElementById("exp-new-folder").value = "";
  loadExplorer(currentExpPath);
};

document.getElementById("nearby-refresh-btn").onclick = () => loadNearby();
document.getElementById("nb-send-msg").onclick = async () => {
  const ip = document.getElementById("nb-ip").value.trim();
  const text = document.getElementById("nb-text").value.trim();
  if (!ip || !text) return;
  const res = await api("/api/nearby/send-msg", "POST", { ip, text });
  document.getElementById("nb-status").textContent = res.ok ? "Message delivered offline over LAN." : (res.data.error || "Failed");
  document.getElementById("nb-text").value = "";
  loadNearby();
};

document.getElementById("nb-send-file").onclick = async () => {
  const ip = document.getElementById("nb-ip").value.trim();
  const path = document.getElementById("nb-file-path").value.trim();
  if (!ip || !path) return;
  document.getElementById("nb-status").textContent = "Transferring file directly over LAN...";
  const res = await api("/api/nearby/send-file", "POST", { ip, path });
  document.getElementById("nb-status").textContent = res.ok ? `Sent! Saved on peer at ${res.data.saved_to}` : (res.data.error || "Transfer failed");
};

document.querySelectorAll("#aura-mode-btns button").forEach((b) => {
  b.onclick = async () => {
    await api("/api/aura/settings", "POST", { mode: b.dataset.amode });
    loadAura();
  };
});

document.getElementById("aura-perm-toggle").onchange = async (e) => {
  await api("/api/aura/settings", "POST", { require_permission: e.target.checked });
  loadAura();
};

document.getElementById("aura-rem-add").onclick = async () => {
  const text = document.getElementById("aura-rem-text").value.trim();
  const minutes = Number(document.getElementById("aura-rem-min").value || 5);
  if (!text) return;
  await api("/api/aura/reminder", "POST", { text, minutes });
  document.getElementById("aura-rem-text").value = "";
  loadAura();
};

document.getElementById("aura-cmd-send").onclick = () => {
  const input = document.getElementById("aura-cmd-input");
  const text = input.value.trim();
  if (!text) return;
  input.value = "";
  runAuraCommand(text);
};

document.getElementById("aura-briefing-btn").onclick = async () => {
  const res = await api("/api/aura/briefing");
  if (res.ok) {
    const box = document.getElementById("aura-reply-box");
    box.classList.remove("hidden");
    box.innerHTML = `<div><strong>AURA Briefing:</strong> ${res.data.briefing}</div>`;
    auraSpeak(res.data.briefing);
    loadAura();
  }
};

document.getElementById("aura-voice-btn").onclick = () => {
  const SR = window.SpeechRecognition || window.webkitSpeechRecognition;
  if (!SR) {
    alert("Browser speech recognition unavailable here; type your command below.");
    return;
  }
  const rec = new SR();
  rec.lang = "en-US";
  const btn = document.getElementById("aura-voice-btn");
  btn.textContent = "Listening...";
  rec.onresult = (ev) => {
    const transcript = ev.results[0][0].transcript;
    btn.textContent = "Start Voice Talk";
    document.getElementById("aura-cmd-input").value = transcript;
    runAuraCommand(transcript);
  };
  rec.onerror = () => { btn.textContent = "Start Voice Talk"; };
  rec.onend = () => { btn.textContent = "Start Voice Talk"; };
  rec.start();
};

document.getElementById("acc-save-btn").onclick = async () => {
  const display_name = document.getElementById("acc-name").value.trim();
  const lock_pin = document.getElementById("acc-pin").value.trim();
  const res = await api("/api/account/profile", "POST", { display_name, lock_pin });
  document.getElementById("acc-status").textContent = res.ok
    ? `Profile saved! ${res.data.pin_note || ""}`
    : "Failed to save profile.";
  document.getElementById("acc-pin").value = "";
  await refresh();
};

document.getElementById("acc-signin-btn").onclick = async () => {
  const email = document.getElementById("acc-email").value.trim();
  const password = document.getElementById("acc-pass").value;
  const res = await api("/api/account/auth", "POST", { action: "signin", email, password });
  document.getElementById("acc-status").textContent = res.ok
    ? res.data.message || "Signed in to Specter ID!"
    : `Sign-in error: ${res.data.error || "Check credentials"}`;
  await refresh();
};

document.getElementById("acc-signup-btn").onclick = async () => {
  const email = document.getElementById("acc-email").value.trim();
  const password = document.getElementById("acc-pass").value;
  const display_name = document.getElementById("acc-name").value.trim();
  const res = await api("/api/account/auth", "POST", { action: "signup", email, password, display_name });
  document.getElementById("acc-status").textContent = res.ok
    ? res.data.message || "Specter ID created!"
    : `Sign-up error: ${res.data.error || "Could not create account"}`;
  await refresh();
};

document.getElementById("chat-form").onsubmit = async (e) => {
  e.preventDefault();
  const input = document.getElementById("chat-input");
  const prompt = input.value.trim();
  if (!prompt) return;
  input.value = "";
  appendMessage("user", prompt, "You");
  chatHistory.push({ role: "user", content: prompt });

  const target = document.getElementById("chat-target").value || undefined;
  const web_search = Boolean(document.getElementById("chat-web-search")?.checked);
  const res = await api("/api/chat", "POST", { messages: chatHistory, target, web_search });
  if (res.ok) {
    const reply = res.data.reply || "(empty response)";
    chatHistory.push({ role: "assistant", content: reply });
    appendMessage("assistant", reply, `${res.data.backend} · ${res.data.model}`);
  } else {
    appendMessage("error", res.data.error || "Request failed", "Spectre AI");
  }
};

refresh();

// Support opening directly to a tab or standalone app window from Spectre Desktop Shell
const params = new URLSearchParams(window.location.search);
if (params.get("standalone") === "1") {
  document.body.classList.add("standalone-app");
}
const initTab = params.get("tab");
if (initTab) {
  const targetBtn = document.querySelector(`.nav-btn[data-tab="${initTab}"]`);
  if (targetBtn) targetBtn.click();
}
