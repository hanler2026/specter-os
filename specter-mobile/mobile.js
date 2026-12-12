let aiEnabled = true;

const urlInput = document.getElementById("pc-url");
urlInput.value = localStorage.getItem("spectre_pc_url") || "http://192.168.1.100:11435";

function base() {
  const u = urlInput.value.trim().replace(/\/+$/, "");
  localStorage.setItem("spectre_pc_url", u);
  return u;
}

async function req(path, method = "GET", body = null) {
  const opts = { method, headers: { "Content-Type": "application/json" } };
  if (body !== null) opts.body = JSON.stringify(body);
  const res = await fetch(`${base()}${path}`, opts);
  const data = await res.json().catch(() => ({}));
  return { ok: res.ok, data };
}

window.openTab = (name, btn) => {
  document.querySelectorAll(".page").forEach((p) => p.classList.remove("active"));
  document.querySelectorAll(".tabbar button").forEach((b) => b.classList.remove("active"));
  document.getElementById(`pg-${name}`).classList.add("active");
  btn.classList.add("active");
  if (name === "aura") refreshAura();
  if (name === "social") loadSocial();
};

window.connectPC = async () => {
  const tel = document.getElementById("pc-telemetry");
  const lbl = document.getElementById("conn-label");
  tel.textContent = "Connecting to Spectre OS PC...";
  try {
    const r = await req("/api/status");
    if (!r.ok) throw new Error("Failed");
    const d = r.data;
    aiEnabled = Boolean(d.config?.enabled && d.config?.mode !== "off");
    lbl.textContent = `Connected: ${d.system?.host || "Spectre PC"}`;
    const pill = document.getElementById("ai-pill");
    pill.textContent = aiEnabled ? `AI: ${d.config.mode}` : "AI: OFF";
    pill.className = `pill ${aiEnabled ? "" : "off"}`;
    const bat = d.system?.battery_pct != null ? ` | Battery: ${d.system.battery_pct}%` : "";
    tel.textContent = `${d.system?.os || "Spectre OS"} | Free Disk: ${d.system?.disk_free_gb ?? "?"} GB${bat}`;
    if (d.audio?.volume_pct != null) document.getElementById("mob-vol").value = d.audio.volume_pct;
  } catch {
    lbl.textContent = "Disconnected";
    tel.textContent = "Could not reach PC. Ensure phone and Spectre PC are on the same Wi-Fi/Hotspot.";
  }
};

window.toggleMasterAI = async () => {
  await req("/api/toggle", "POST", { enabled: !aiEnabled });
  connectPC();
};

window.pcPower = async (action) => {
  if (["restart", "shutdown"].includes(action) && !confirm(`Confirm ${action} on your Spectre PC?`)) return;
  const r = await req("/api/system/power", "POST", { action });
  document.getElementById("pc-telemetry").textContent = r.data.message || r.data.error || `Sent: ${action}`;
};

window.setVol = async (v) => {
  await req("/api/system/audio", "POST", { volume_pct: Number(v), mute: false });
};

window.launchApp = async (tool) => {
  const r = await req("/api/system/launch", "POST", { tool });
  document.getElementById("pc-telemetry").textContent = r.ok ? `Launched ${tool}` : (r.data.error || "Failed");
};

window.toggleIcons = async (show) => {
  const r = await req("/api/system/desktop-icons", "POST", { show });
  document.getElementById("pc-telemetry").textContent = r.data.message || r.data.error || "";
};

window.sendAura = async () => {
  const inp = document.getElementById("aura-in");
  const text = inp.value.trim();
  if (!text) return;
  inp.value = "";
  document.getElementById("aura-out").innerHTML = "<pre>AURA is processing...</pre>";
  const r = await req("/api/aura/command", "POST", { text });
  document.getElementById("aura-out").innerHTML = `<pre>${r.data.say || r.data.error || "Done"}</pre>`;
  refreshAura();
};

window.auraBriefing = async () => {
  const r = await req("/api/aura/briefing");
  document.getElementById("aura-out").innerHTML = `<pre>${r.data.briefing || r.data.error || ""}</pre>`;
};

window.refreshAura = async () => {
  try {
    const r = await req("/api/aura/status");
    const perms = r.data.pending_permissions || [];
    const el = document.getElementById("mob-perms");
    el.innerHTML = perms.length
      ? perms
          .map(
            (p) => `<div class="inner" style="margin-bottom:6px;">
              <div><strong>${p.action_type}</strong>: ${p.description}</div>
              <div class="row" style="margin-top:6px;">
                <button class="gold" onclick="decidePerm('${p.id}', true)">Approve</button>
                <button class="dark" onclick="decidePerm('${p.id}', false)">Deny</button>
              </div>
            </div>`
          )
          .join("")
      : "No pending PC permission requests.";
  } catch {}
};

window.decidePerm = async (id, approve) => {
  await req("/api/aura/permission", "POST", { id, approve });
  refreshAura();
};

window.startVoice = () => {
  const SR = window.SpeechRecognition || window.webkitSpeechRecognition;
  if (!SR) { alert("Voice input not supported in this WebView; type your command."); return; }
  const rec = new SR();
  rec.lang = "en-US";
  const btn = document.getElementById("mob-voice-btn");
  btn.textContent = "Listening...";
  rec.onresult = (e) => {
    btn.textContent = "Voice Talk";
    document.getElementById("aura-in").value = e.results[0][0].transcript;
    sendAura();
  };
  rec.onerror = rec.onend = () => { btn.textContent = "Voice Talk"; };
  rec.start();
};

window.askAI = async () => {
  const prompt = document.getElementById("ai-in").value.trim();
  if (!prompt) return;
  document.getElementById("ai-out").innerHTML = "<pre>Thinking...</pre>";
  const r = await req("/api/chat", "POST", { prompt, web_search: true });
  document.getElementById("ai-out").innerHTML = `<pre>${r.data.reply || r.data.error || ""}</pre>`;
};

window.runBlackMamba = async () => {
  const symbol = document.getElementById("tr-sym").value;
  const balance = Number(document.getElementById("tr-bal").value || 1000);
  const risk_per_trade = Number(document.getElementById("tr-risk").value || 1.0);
  const r = await req("/api/trading/analyze", "POST", { symbol, balance, risk_per_trade });
  const d = r.data;
  document.getElementById("tr-out").innerHTML = `<pre>${d.symbol} [${d.specialist}] -> ${d.action} ${d.tradeType || ""}\nConfidence: ${d.confidence}% | Tier: ${d.risk?.tier}\nSetup: ${d.setup}\n${d.reason}</pre>`;
};

window.runTradeAI = async () => {
  const symbol = document.getElementById("tr-sym").value;
  const balance = Number(document.getElementById("tr-bal").value || 1000);
  const risk_per_trade = Number(document.getElementById("tr-risk").value || 1.0);
  document.getElementById("tr-out").innerHTML = "<pre>Asking AI Trade Co-Pilot...</pre>";
  const r = await req("/api/trading/ai-assist", "POST", { symbol, balance, risk_per_trade, web_search: true });
  document.getElementById("tr-out").innerHTML = `<pre>${r.data.ai?.reply || r.data.error || ""}</pre>`;
};

window.launchMT5 = async () => {
  const r = await req("/api/trading/mt5", "POST", {});
  document.getElementById("tr-out").innerHTML = `<pre>${r.data.message || r.data.error || ""}</pre>`;
};

window.loadSocial = async () => {
  try {
    const s = await req("/api/social/state");
    document.getElementById("soc-feed").innerHTML = (s.data.messages || [])
      .slice(-8)
      .map((m) => `<div style="margin-bottom:6px;"><strong>${m.from} -> ${m.to}</strong>: ${m.text}</div>`)
      .join("");
    const ml = await req("/api/mail/state");
    document.getElementById("ml-feed").innerHTML = (ml.data.mails || [])
      .slice(0, 6)
      .map((m) => `<div style="margin-bottom:6px;"><strong>${m.subject}</strong> (${m.from}): ${m.body}</div>`)
      .join("");
  } catch {}
};

window.sendSocial = async () => {
  const to = document.getElementById("soc-to").value.trim();
  const text = document.getElementById("soc-msg").value.trim();
  if (!to || !text) return;
  await req("/api/social/send", "POST", { to, text });
  document.getElementById("soc-msg").value = "";
  loadSocial();
};

window.sendMail = async () => {
  const to = document.getElementById("ml-to").value.trim();
  const subject = document.getElementById("ml-sub").value.trim();
  const body = document.getElementById("ml-body").value.trim();
  if (!to || !subject) return;
  await req("/api/mail/send", "POST", { to, subject, body });
  document.getElementById("ml-sub").value = "";
  document.getElementById("ml-body").value = "";
  loadSocial();
};

window.searchPCFiles = async () => {
  const q = document.getElementById("exp-q").value.trim();
  if (!q) return;
  const r = await req(`/api/explorer/search?q=${encodeURIComponent(q)}`);
  document.getElementById("exp-out").innerHTML = (r.data.results || [])
    .slice(0, 12)
    .map((f) => `<div style="margin-bottom:5px;"><strong>${f.name}</strong> (${f.size_kb} KB) — ${f.folder}</div>`)
    .join("") || "No matching files found.";
};

window.startPCDownload = async () => {
  const url = document.getElementById("dl-url").value.trim();
  const mode = document.getElementById("dl-mode").value;
  if (!url) return;
  const r = await req("/api/downloads/start", "POST", { url, mode });
  document.getElementById("dl-out").textContent = r.ok ? `Started download on PC: ${r.data.job?.filename}` : (r.data.error || "Failed");
  document.getElementById("dl-url").value = "";
};

window.dropFileToPC = async () => {
  const input = document.getElementById("drop-file");
  const file = input.files?.[0];
  if (!file) return;
  const out = document.getElementById("drop-out");
  out.textContent = `Sending ${file.name} to Spectre PC...`;
  const reader = new FileReader();
  reader.onload = async () => {
    const b64 = String(reader.result).split(",")[1];
    const r = await req("/api/nearby/receive-file", "POST", { filename: file.name, content_b64: b64 });
    out.textContent = r.ok ? `Delivered! Saved on PC at ${r.data.saved_to}` : (r.data.error || "Transfer failed");
  };
  reader.readAsDataURL(file);
};

window.pushClipboard = async () => {
  const text = document.getElementById("clip-text").value;
  const r = await req("/api/clipboard/set", "POST", { text });
  document.getElementById("note-out").textContent = r.data.message || "Pushed to PC clipboard.";
};

window.pullClipboard = async () => {
  const r = await req("/api/clipboard/get");
  document.getElementById("clip-text").value = r.data.text || "";
  document.getElementById("note-out").textContent = r.data.text ? "Pulled PC clipboard." : "PC clipboard is empty.";
};

window.saveVoiceNote = async () => {
  const text = document.getElementById("note-in").value.trim();
  if (!text) return;
  document.getElementById("note-out").textContent = "Spectre AI is summarizing and saving to your PC...";
  const r = await req("/api/notes/voice-ai", "POST", { text });
  document.getElementById("note-out").textContent = r.ok ? `Saved to PC: ${r.data.saved_to}` : (r.data.error || "Failed");
  document.getElementById("note-in").value = "";
};
