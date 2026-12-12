let state = null;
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

function renderStatus() {
  if (!state) return;
  const cfg = state.config;
  const enabled = cfg.enabled && cfg.mode !== "off";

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
    instContainer.innerHTML = `<div class="glass-inner card"><p class="muted">No local models detected yet. Pull one below once Ollama is running.</p></div>`;
  } else {
    installed.forEach((m) => {
      const active = cfg.local.model === m.name;
      const card = document.createElement("div");
      card.className = "glass-inner card";
      card.innerHTML = `
        <div class="card-top"><h4>${m.name}</h4><span class="tag">${m.size_gb} GB</span></div>
        <button class="btn-secondary" data-use="${m.name}">${active ? "Active Local Model" : "Set as Default"}</button>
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
      <div class="card-top">
        <span class="muted small">${m.size}</span>
        <button class="btn-secondary">Pull</button>
      </div>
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
    { title: "Android Apps (.apk)", ok: b.android_waydroid?.available, desc: b.android_waydroid?.note || "Waydroid container on Wayland." },
    { title: "Windows Apps (.exe / .msi)", ok: b.windows_wine?.available, desc: b.windows_wine?.note || "Wine isolated prefix." },
    { title: "Linux Native & Flatpak", ok: b.linux_native?.available, desc: "Native APT, Flatpak (Flathub), and AppImage." },
    { title: "Apple & Web Apps (PWA)", ok: b.apple_compat?.pwa_browser, desc: b.apple_compat?.note || "Standalone dock web apps + optional Darling." },
  ];
  bridgeGrid.innerHTML = items
    .map(
      (it) => `
      <div class="glass-inner card">
        <div class="card-top">
          <h4>${it.title}</h4>
          <span class="pill ${it.ok ? "pill-on" : "pill-off"}">${it.ok ? "READY" : "SPECTER OS"}</span>
        </div>
        <p class="muted small">${it.desc}</p>
      </div>`
    )
    .join("");
}

async function pullModel(name) {
  const statusEl = document.getElementById("pull-status");
  statusEl.textContent = `Pulling ${name} from Ollama... this may take a few minutes.`;
  const res = await api("/api/models/pull", "POST", { model: name });
  if (res.ok) {
    statusEl.textContent = `Successfully pulled ${name}!`;
    await refresh();
  } else {
    statusEl.textContent = `Pull failed: ${res.data.error || "Check that Ollama is running."}`;
  }
}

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
  };
});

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

document.getElementById("pull-custom-btn").onclick = () => {
  const val = document.getElementById("custom-model-input").value.trim();
  if (val) pullModel(val);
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
  const res = await api("/api/chat", "POST", { messages: chatHistory, target });
  if (res.ok) {
    const reply = res.data.reply || "(empty response)";
    chatHistory.push({ role: "assistant", content: reply });
    appendMessage("assistant", reply, `${res.data.backend} · ${res.data.model}`);
  } else {
    appendMessage("error", res.data.error || "Request failed", "Specter AI");
  }
};

refresh();
