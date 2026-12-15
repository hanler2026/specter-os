// Run from repo root: node scripts/view-social-errors.js
// Displays recent silent error reports logged by Spectre Social devices.
const fs = require('fs');
const txt = fs.readFileSync('Specter OS SupaBase Details.txt', 'utf8');
const m = txt.match(/sbp_[A-Za-z0-9_]+/);
if (!m) { console.error('Missing sbp_ token in Specter OS SupaBase Details.txt'); process.exit(1); }

fetch('https://api.supabase.com/v1/projects/lvfgxjgzcrezybzsdnen/database/query', {
  method: 'POST',
  headers: { 'Authorization': 'Bearer ' + m[0], 'Content-Type': 'application/json' },
  body: JSON.stringify({
    query: 'select created_at, app_version, screen, error_code, error_detail from public.app_error_logs order by created_at desc limit 40;'
  })
}).then(async r => {
  const rows = await r.json();
  if (!Array.isArray(rows) || rows.length === 0) {
    console.log('No client errors logged yet.');
    return;
  }
  console.table(rows);
});
