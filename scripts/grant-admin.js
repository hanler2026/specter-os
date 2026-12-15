// Run from repo root: node scripts/grant-admin.js someone@example.com [super_admin|moderator|support]
const fs = require('fs');
const email = (process.argv[2] || '').trim().toLowerCase();
const role = (process.argv[3] || 'super_admin').trim();
if (!email || !email.includes('@')) {
  console.error('Usage: node scripts/grant-admin.js <email> [super_admin|moderator|support]');
  process.exit(1);
}
const txt = fs.readFileSync('Specter OS SupaBase Details.txt', 'utf8');
const m = txt.match(/sbp_[A-Za-z0-9_]+/);
if (!m) { console.error('Missing sbp_ token in Specter OS SupaBase Details.txt'); process.exit(1); }

const safeEmail = email.replace(/'/g, "''");
const safeRole = ['super_admin', 'moderator', 'support'].includes(role) ? role : 'super_admin';
const sql = `insert into public.admin_users (email, role, granted_by) values ('${safeEmail}', '${safeRole}', 'owner_cli') on conflict (email) do update set role = excluded.role returning email, role;`;

fetch('https://api.supabase.com/v1/projects/lvfgxjgzcrezybzsdnen/database/query', {
  method: 'POST',
  headers: { 'Authorization': 'Bearer ' + m[0], 'Content-Type': 'application/json' },
  body: JSON.stringify({ query: sql })
}).then(async r => {
  console.log('HTTP', r.status, await r.text());
});
