-- Spectre OS Cloud Schema (Free-Tier Safe, Strict Row-Level Security)

create table if not exists public.profiles (
  id uuid primary key references auth.users(id) on delete cascade,
  username text unique not null,
  display_name text not null default 'Spectre User',
  avatar_url text default '',
  theme_prefs jsonb not null default '{"wallpaper": "spectre-mountain-gold.jpg", "autohide_topbar": false}'::jsonb,
  ai_prefs jsonb not null default '{"mode": "hybrid", "local_model": "qwen2.5:1.5b"}'::jsonb,
  updated_at timestamptz not null default now()
);

create table if not exists public.devices (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  device_name text not null,
  device_type text not null check (device_type in ('pc', 'mobile')),
  local_ip text default '',
  os_version text default '0.4.0-dev',
  last_seen timestamptz not null default now()
);

create table if not exists public.spectre_messages (
  id uuid primary key default gen_random_uuid(),
  sender_id uuid not null references auth.users(id) on delete cascade,
  recipient_id uuid not null references auth.users(id) on delete cascade,
  channel text not null default 'social' check (channel in ('social', 'mail')),
  subject text default '',
  body text not null,
  is_read boolean not null default false,
  created_at timestamptz not null default now()
);

create table if not exists public.device_commands (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  target_device_id uuid references public.devices(id) on delete cascade,
  action text not null,
  payload jsonb not null default '{}'::jsonb,
  status text not null default 'pending' check (status in ('pending', 'executed', 'failed')),
  created_at timestamptz not null default now()
);

alter table public.profiles enable row level security;
alter table public.devices enable row level security;
alter table public.spectre_messages enable row level security;
alter table public.device_commands enable row level security;

drop policy if exists "profiles_select_authenticated" on public.profiles;
drop policy if exists "profiles_select_own" on public.profiles;
create policy "profiles_select_own" on public.profiles
  for select to authenticated using (auth.uid() = id);

drop policy if exists "profiles_insert_own" on public.profiles;
create policy "profiles_insert_own" on public.profiles
  for insert to authenticated with check (auth.uid() = id);

drop policy if exists "profiles_update_own" on public.profiles;
create policy "profiles_update_own" on public.profiles
  for update to authenticated using (auth.uid() = id) with check (auth.uid() = id);

drop policy if exists "devices_own_all" on public.devices;
create policy "devices_own_all" on public.devices
  for all to authenticated using (auth.uid() = user_id) with check (auth.uid() = user_id);

drop policy if exists "messages_participants_select" on public.spectre_messages;
create policy "messages_participants_select" on public.spectre_messages
  for select to authenticated using (auth.uid() = sender_id or auth.uid() = recipient_id);

drop policy if exists "messages_sender_insert" on public.spectre_messages;
create policy "messages_sender_insert" on public.spectre_messages
  for insert to authenticated with check (auth.uid() = sender_id);

drop policy if exists "messages_recipient_update" on public.spectre_messages;
create policy "messages_recipient_update" on public.spectre_messages
  for update to authenticated using (auth.uid() = recipient_id);

drop policy if exists "commands_own_all" on public.device_commands;
create policy "commands_own_all" on public.device_commands
  for all to authenticated using (auth.uid() = user_id) with check (auth.uid() = user_id);
