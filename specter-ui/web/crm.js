const data = { accounts: [], contacts: [], deals: [], tasks: [] };
const labels = { overview: "Overview", accounts: "Accounts", contacts: "Contacts", deals: "Deals", tasks: "Tasks" };
let activeView = "overview";
let editing = null;

function localDateTimeInput(value) {
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return "";
  date.setMinutes(date.getMinutes() - date.getTimezoneOffset());
  return date.toISOString().slice(0, 16);
}

async function api(path, method = "GET", body = null) {
  try {
    const options = { method, headers: { "Content-Type": "application/json" } };
    if (body !== null) options.body = JSON.stringify(body);
    const response = await fetch(path, options);
    return { ok: response.ok, status: response.status, data: await response.json().catch(() => ({})) };
  } catch {
    return { ok: false, status: 0, data: { error: "Specter Cloud could not be reached." } };
  }
}

function text(tag, value, className = "") {
  const el = document.createElement(tag);
  if (className) el.className = className;
  el.textContent = value == null || value === "" ? "—" : String(value);
  return el;
}

function setNotice(message, showLink = false) {
  const box = document.getElementById("connection-message");
  box.replaceChildren(document.createTextNode(message));
  if (showLink) {
    box.append(" ");
    const link = document.createElement("a");
    link.href = "/?tab=accounts";
    link.textContent = "Open Spectre ID settings.";
    box.append(link);
  }
  box.classList.remove("hidden");
}

function hideNotice() {
  document.getElementById("connection-message").classList.add("hidden");
}

async function loadCrm() {
  const session = await api("/api/account/session");
  const userChip = document.getElementById("crm-user");
  if (!session.ok || !session.data.authenticated) {
    userChip.textContent = "Offline profile";
    setNotice("Sign in with a Spectre ID to open your cloud CRM. Any email provider works; this is not an email inbox.", true);
    renderAll();
    return;
  }
  userChip.textContent = session.data.user.email || session.data.display_name || "Spectre ID";

  const results = await Promise.all(Object.keys(data).map(async (entity) => [entity, await api(`/api/crm/${entity}`)]));
  const failed = results.find(([, result]) => !result.ok);
  if (failed) {
    const [entity, result] = failed;
    const message = result.data.error || `Could not load ${entity}.`;
    const migrationMissing = result.status === 404 || result.status === 400 || /relation .* does not exist|schema cache/i.test(message);
    setNotice(migrationMissing
      ? "The CRM database is not installed in Specter Cloud yet. Run supabase/migrations/002_specter_crm.sql in the Supabase SQL Editor, then refresh."
      : message);
    renderAll();
    return;
  }
  hideNotice();
  for (const [entity, result] of results) data[entity] = result.data.records || [];
  renderAll();
}

function accountName(id) {
  return data.accounts.find((record) => record.id === id)?.name || "";
}

function contactName(id) {
  const contact = data.contacts.find((record) => record.id === id);
  return contact ? `${contact.first_name || ""} ${contact.last_name || ""}`.trim() : "";
}

function money(amount, currency) {
  try {
    return new Intl.NumberFormat(undefined, { style: "currency", currency: currency || "USD", maximumFractionDigits: 0 }).format(Number(amount) || 0);
  } catch {
    return `${currency || "USD"} ${Number(amount) || 0}`;
  }
}

function detailsFor(entity, record) {
  if (entity === "accounts") return [record.industry || record.website, record.phone];
  if (entity === "contacts") return [record.email || record.phone, accountName(record.account_id)];
  if (entity === "deals") return [money(record.amount, record.currency), accountName(record.account_id) || contactName(record.contact_id)];
  return [record.due_at ? new Date(record.due_at).toLocaleDateString() : "No due date", record.priority || "normal"];
}

function titleFor(entity, record) {
  if (entity === "contacts") return `${record.first_name || ""} ${record.last_name || ""}`.trim() || "Unnamed contact";
  return record.name || record.title || "Untitled";
}

function createRecordRow(entity, record) {
  const row = document.createElement("article");
  row.className = "record-row";
  const main = document.createElement("div");
  main.className = "record-main";
  main.append(text("strong", titleFor(entity, record)));
  const sub = entity === "contacts" ? record.title : entity === "accounts" ? record.notes : entity === "deals" ? record.notes : record.description;
  main.append(text("small", sub || ""));
  row.append(main);

  const [detailA, detailB] = detailsFor(entity, record);
  row.append(text("span", detailA, "record-meta"));
  const state = entity === "deals" ? record.stage : entity === "tasks" ? record.status : detailB;
  const stateEl = text("span", state || "", entity === "deals" || entity === "tasks" ? "badge" : "record-meta");
  row.append(stateEl);

  const actions = document.createElement("div");
  actions.className = "record-actions";
  if (entity === "tasks" && record.status === "open") {
    const done = text("button", "Mark done", "quiet");
    done.type = "button";
    done.addEventListener("click", () => updateRecord(entity, record.id, { status: "done" }));
    actions.append(done);
  }
  const edit = text("button", "Edit", "quiet");
  edit.type = "button";
  edit.addEventListener("click", () => openRecordForm(entity, record));
  const remove = text("button", "Delete", "quiet");
  remove.type = "button";
  remove.addEventListener("click", () => removeRecord(entity, record));
  actions.append(edit, remove);
  row.append(actions);
  return row;
}

function renderList(containerId, entity, records, limit = Infinity) {
  const container = document.getElementById(containerId);
  container.replaceChildren();
  const needle = document.getElementById("crm-search").value.trim().toLowerCase();
  const filtered = records.filter((record) => JSON.stringify(record).toLowerCase().includes(needle)).slice(0, limit);
  if (!filtered.length) {
    container.append(text("p", needle ? "No matching records." : `No ${entity} yet. Add your first one to get started.`, "empty-state"));
    return;
  }
  filtered.forEach((record) => container.append(createRecordRow(entity, record)));
}

function renderAll() {
  document.getElementById("stat-accounts").textContent = data.accounts.length;
  document.getElementById("stat-contacts").textContent = data.contacts.length;
  const openDeals = data.deals.filter((deal) => !["won", "lost"].includes(deal.stage));
  document.getElementById("stat-pipeline").textContent = money(openDeals.reduce((sum, deal) => sum + (Number(deal.amount) || 0), 0), "USD");
  document.getElementById("stat-tasks").textContent = data.tasks.filter((task) => task.status === "open").length;
  renderList("overview-deals", "deals", [...data.deals].sort((a, b) => (b.updated_at || "").localeCompare(a.updated_at || "")), 5);
  renderList("overview-tasks", "tasks", data.tasks.filter((task) => task.status === "open").sort((a, b) => (a.due_at || "9999").localeCompare(b.due_at || "")), 5);
  renderList("accounts-list", "accounts", data.accounts);
  renderList("contacts-list", "contacts", data.contacts);
  renderList("deals-list", "deals", data.deals);
  renderList("tasks-list", "tasks", data.tasks);
}

function showView(view) {
  if (!labels[view]) return;
  activeView = view;
  document.getElementById("view-title").textContent = labels[view];
  document.querySelectorAll(".crm-view").forEach((section) => section.classList.add("hidden"));
  document.getElementById(`${view}-view`).classList.remove("hidden");
  document.querySelectorAll("#crm-nav button").forEach((button) => button.classList.toggle("active", button.dataset.view === view));
}

const fields = {
  accounts: [
    { key: "name", label: "Account name", required: true },
    { key: "website", label: "Website", type: "url" },
    { key: "industry", label: "Industry" },
    { key: "phone", label: "Phone" },
    { key: "notes", label: "Notes", type: "textarea", wide: true },
  ],
  contacts: [
    { key: "first_name", label: "First name", required: true },
    { key: "last_name", label: "Last name" },
    { key: "email", label: "Email", type: "email" },
    { key: "phone", label: "Phone", type: "tel" },
    { key: "title", label: "Job title" },
    { key: "account_id", label: "Account", type: "account" },
    { key: "notes", label: "Notes", type: "textarea", wide: true },
  ],
  deals: [
    { key: "name", label: "Deal name", required: true },
    { key: "amount", label: "Amount", type: "number", min: "0", step: "0.01" },
    { key: "currency", label: "Currency", value: "USD", maxLength: 3 },
    { key: "stage", label: "Stage", type: "options", value: "lead", options: ["lead", "qualified", "proposal", "negotiation", "won", "lost"] },
    { key: "account_id", label: "Account", type: "account" },
    { key: "contact_id", label: "Contact", type: "contact" },
    { key: "expected_close_date", label: "Expected close", type: "date" },
    { key: "notes", label: "Notes", type: "textarea", wide: true },
  ],
  tasks: [
    { key: "title", label: "Task", required: true },
    { key: "due_at", label: "Due date", type: "datetime-local" },
    { key: "priority", label: "Priority", type: "options", value: "normal", options: ["low", "normal", "high"] },
    { key: "status", label: "Status", type: "options", value: "open", options: ["open", "done", "cancelled"] },
    { key: "account_id", label: "Account", type: "account" },
    { key: "contact_id", label: "Contact", type: "contact" },
    { key: "deal_id", label: "Deal", type: "deal" },
    { key: "description", label: "Description", type: "textarea", wide: true },
  ],
};

function optionSelect(field, value) {
  const select = document.createElement("select");
  select.name = field.key;
  const empty = document.createElement("option");
  empty.value = "";
  empty.textContent = "None";
  select.append(empty);
  let records = [];
  if (field.type === "account") records = data.accounts.map((record) => [record.id, record.name]);
  if (field.type === "contact") records = data.contacts.map((record) => [record.id, titleFor("contacts", record)]);
  if (field.type === "deal") records = data.deals.map((record) => [record.id, record.name]);
  if (field.type === "options") records = field.options.map((entry) => [entry, entry]);
  for (const [id, name] of records) {
    const option = document.createElement("option");
    option.value = id;
    option.textContent = name;
    select.append(option);
  }
  select.value = value ?? field.value ?? "";
  return select;
}

function openRecordForm(entity, record = null) {
  if (!fields[entity]) return;
  editing = { entity, id: record?.id || "" };
  document.getElementById("dialog-title").textContent = `${record ? "Edit" : "New"} ${entity.slice(0, -1)}`;
  document.getElementById("dialog-error").textContent = "";
  const container = document.getElementById("dialog-fields");
  container.replaceChildren();
  for (const field of fields[entity]) {
    const wrapper = document.createElement("div");
    wrapper.className = `field${field.wide ? " wide" : ""}`;
    const label = text("label", field.label);
    label.htmlFor = `field-${field.key}`;
    let input;
    if (["account", "contact", "deal", "options"].includes(field.type)) {
      input = optionSelect(field, record?.[field.key]);
    } else if (field.type === "textarea") {
      input = document.createElement("textarea");
      input.value = record?.[field.key] ?? "";
    } else {
      input = document.createElement("input");
      input.type = field.type || "text";
      input.value = record?.[field.key] ?? field.value ?? "";
      if (field.type === "datetime-local" && input.value) input.value = localDateTimeInput(input.value);
      if (field.min) input.min = field.min;
      if (field.step) input.step = field.step;
      if (field.maxLength) input.maxLength = field.maxLength;
    }
    input.id = `field-${field.key}`;
    input.name = field.key;
    input.required = Boolean(field.required);
    wrapper.append(label, input);
    container.append(wrapper);
  }
  document.getElementById("record-dialog").showModal();
}

async function updateRecord(entity, id, payload) {
  const result = await api(`/api/crm/${entity}/${id}`, "PATCH", payload);
  if (!result.ok) setNotice(result.data.error || "Could not update the record.");
  else await loadCrm();
}

async function removeRecord(entity, record) {
  if (!confirm(`Delete ${titleFor(entity, record)}? This cannot be undone.`)) return;
  const result = await api(`/api/crm/${entity}/${record.id}`, "DELETE");
  if (!result.ok) setNotice(result.data.error || "Could not delete the record.");
  else await loadCrm();
}

document.getElementById("record-form").addEventListener("submit", async (event) => {
  event.preventDefault();
  if (!editing) return;
  const form = new FormData(event.currentTarget);
  const payload = {};
  for (const field of fields[editing.entity]) {
    let value = form.get(field.key);
    if (field.type === "number") value = value === "" ? 0 : Number(value);
    else if (["account_id", "contact_id", "deal_id", "expected_close_date"].includes(field.key)) value = value || null;
    else if (field.type === "datetime-local") value = value ? new Date(value).toISOString() : null;
    payload[field.key] = value;
  }
  const path = editing.id ? `/api/crm/${editing.entity}/${editing.id}` : `/api/crm/${editing.entity}`;
  const result = await api(path, editing.id ? "PATCH" : "POST", payload);
  if (!result.ok) {
    document.getElementById("dialog-error").textContent = result.data.error || "Could not save this record.";
    return;
  }
  document.getElementById("record-dialog").close();
  await loadCrm();
});

document.getElementById("dialog-close").onclick = () => document.getElementById("record-dialog").close();
document.getElementById("dialog-cancel").onclick = () => document.getElementById("record-dialog").close();
document.getElementById("crm-nav").addEventListener("click", (event) => {
  const button = event.target.closest("button[data-view]");
  if (button) showView(button.dataset.view);
});
document.querySelectorAll("[data-view-jump]").forEach((button) => button.addEventListener("click", () => showView(button.dataset.viewJump)));
document.querySelectorAll("[data-create]").forEach((button) => button.addEventListener("click", () => openRecordForm(button.dataset.create)));
document.getElementById("crm-search").addEventListener("input", renderAll);

loadCrm();
