-- Migration 014:
-- 1. 14-day username change cooldown
-- 2. Admin-gated Email Change Request Queue + Admin Account Recovery
-- 3. Granular independent Privacy toggles (online status, last seen, chat read receipts, moment views)

create extension if not exists pgcrypto;

-- ============================================================================
-- 1. 14-DAY USERNAME CHANGE COOLDOWN
-- ============================================================================
alter table public.profiles
  add column if not exists username_changed_at timestamptz;

create or replace function public.spectre_change_username(new_username text)
returns text
language plpgsql
security definer
set search_path = public
as $$
declare
  clean text := lower(trim(regexp_replace(coalesce(new_username, ''), '^@', '')));
  last_change timestamptz;
  days_left integer;
begin
  if auth.uid() is null then raise exception 'Sign in is required.' using errcode = '42501'; end if;
  if clean !~ '^[a-z0-9][a-z0-9._]{1,22}[a-z0-9]$' or clean like '%..%' or clean like '%._%' or clean like '%_.%' then
    raise exception 'Use 3 to 24 lowercase letters or numbers, with single dots or underscores.' using errcode = '22023';
  end if;

  select coalesce(username_changed_at, created_at) into last_change
  from public.profiles where id = auth.uid();

  if last_change is not null and last_change > now() - interval '14 days' then
    days_left := greatest(1, ceil(extract(epoch from ((last_change + interval '14 days') - now())) / 86400.0)::integer);
    raise exception 'Usernames can only be changed once every 14 days. Try again in % day(s).', days_left using errcode = '42501';
  end if;

  if exists (select 1 from public.profiles where lower(username) = clean and id <> auth.uid()) then
    raise exception 'Username @% is already taken.', clean using errcode = '23505';
  end if;

  update public.profiles
  set username = clean,
      username_changed_at = now()
  where id = auth.uid();
  return clean;
end;
$$;
revoke all on function public.spectre_change_username(text) from public, anon;
grant execute on function public.spectre_change_username(text) to authenticated;

-- ============================================================================
-- 2. GRANULAR INDEPENDENT PRIVACY CONTROLS
-- ============================================================================
alter table public.profiles
  add column if not exists show_online_status boolean not null default true,
  add column if not exists show_last_seen boolean not null default true,
  add column if not exists show_chat_read_receipts boolean not null default true,
  add column if not exists show_moment_views boolean not null default true;

create or replace function public.spectre_update_privacy(
  p_online boolean default null,
  p_last_seen boolean default null,
  p_chat_receipts boolean default null,
  p_moment_views boolean default null
)
returns table (
  show_online_status boolean,
  show_last_seen boolean,
  show_chat_read_receipts boolean,
  show_moment_views boolean
)
language plpgsql
security definer
set search_path = public
as $$
begin
  if auth.uid() is null then raise exception 'Sign in is required.' using errcode = '42501'; end if;
  update public.profiles p
  set show_online_status = coalesce(p_online, p.show_online_status),
      show_last_seen = coalesce(p_last_seen, p.show_last_seen),
      show_activity = coalesce(p_online, p.show_online_status) or coalesce(p_last_seen, p.show_last_seen),
      show_chat_read_receipts = coalesce(p_chat_receipts, p.show_chat_read_receipts),
      show_moment_views = coalesce(p_moment_views, p.show_moment_views),
      show_read_receipts = coalesce(p_chat_receipts, p.show_chat_read_receipts)
  where p.id = auth.uid();

  if p_moment_views is false then
    delete from public.status_views where viewer_id = auth.uid();
  end if;

  return query
  select p.show_online_status, p.show_last_seen, p.show_chat_read_receipts, p.show_moment_views
  from public.profiles p where p.id = auth.uid();
end;
$$;
revoke all on function public.spectre_update_privacy(boolean, boolean, boolean, boolean) from public, anon;
grant execute on function public.spectre_update_privacy(boolean, boolean, boolean, boolean) to authenticated;

-- Update presence lookup to respect show_online_status and show_last_seen independently
create or replace function public.spectre_get_presence(peer_id uuid)
returns table (is_online boolean, last_seen_at timestamptz, is_hidden boolean)
language sql
security definer
stable
set search_path = public
as $$
  select
    case when p.show_online_status then p.last_seen_at >= now() - interval '90 seconds' else false end,
    case when p.show_last_seen then p.last_seen_at else null end,
    (not p.show_online_status and not p.show_last_seen)
  from public.profiles p
  where auth.uid() is not null and p.id = peer_id;
$$;
revoke all on function public.spectre_get_presence(uuid) from public, anon;
grant execute on function public.spectre_get_presence(uuid) to authenticated;

-- Update chat read cursor to respect show_chat_read_receipts only
create or replace function public.spectre_get_conversation_read_state(conversation_id uuid)
returns table (peer_last_read_at timestamptz)
language sql
security definer
stable
set search_path = public
as $$
  select case when p.show_chat_read_receipts then peer.last_read_at else null end
  from public.conversation_members mine
  join public.conversation_members peer on peer.conversation_id = mine.conversation_id and peer.user_id <> auth.uid()
  join public.profiles p on p.id = peer.user_id
  where auth.uid() is not null
    and mine.conversation_id = spectre_get_conversation_read_state.conversation_id
    and mine.user_id = auth.uid()
  order by peer.joined_at
  limit 1;
$$;
revoke all on function public.spectre_get_conversation_read_state(uuid) from public, anon;
grant execute on function public.spectre_get_conversation_read_state(uuid) to authenticated;

-- Update Moment view recording to respect show_moment_views only
create or replace function public.spectre_record_moment_view(moment_id uuid)
returns boolean
language plpgsql
security definer
set search_path = public
as $$
declare views_enabled boolean;
begin
  if auth.uid() is null then raise exception 'Sign in is required.' using errcode = '42501'; end if;
  if not public.spectre_can_view_moment(moment_id) then return false; end if;
  select p.show_moment_views into views_enabled from public.profiles p where p.id = auth.uid();
  if not coalesce(views_enabled, true) then return false; end if;
  insert into public.status_views(status_id, viewer_id, viewed_at)
  values (moment_id, auth.uid(), now())
  on conflict (status_id, viewer_id) do update set viewed_at = excluded.viewed_at;
  return true;
end;
$$;
revoke all on function public.spectre_record_moment_view(uuid) from public, anon;
grant execute on function public.spectre_record_moment_view(uuid) to authenticated;

-- ============================================================================
-- 3. ADMIN-GATED EMAIL CHANGE REQUESTS & ADMIN ACCOUNT RECOVERY
-- ============================================================================
create table if not exists public.email_change_requests (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references public.profiles(id) on delete cascade,
  username text not null,
  current_email text not null,
  requested_email text not null,
  status text not null default 'pending' check (status in ('pending', 'approved', 'rejected')),
  reviewed_by text,
  reviewed_at timestamptz,
  created_at timestamptz not null default now()
);
alter table public.email_change_requests enable row level security;

create or replace function public.spectre_request_email_change(new_email text)
returns uuid
language plpgsql
security definer
set search_path = public, auth
as $$
declare
  clean text := lower(trim(coalesce(new_email, '')));
  cur_email text;
  uname text;
  req_id uuid;
begin
  if auth.uid() is null then raise exception 'Sign in is required.' using errcode = '42501'; end if;
  if clean !~ '^[^@\s]+@[^@\s]+\.[^@\s]+$' then
    raise exception 'Enter a valid email address.' using errcode = '22023';
  end if;
  if exists (select 1 from auth.users where lower(email) = clean and id <> auth.uid()) then
    raise exception 'That email address is already registered to another Spectre ID.' using errcode = '23505';
  end if;
  select email into cur_email from auth.users where id = auth.uid();
  select username into uname from public.profiles where id = auth.uid();

  delete from public.email_change_requests where user_id = auth.uid() and status = 'pending';
  insert into public.email_change_requests (user_id, username, current_email, requested_email, status)
  values (auth.uid(), coalesce(uname, 'user'), coalesce(cur_email, ''), clean, 'pending')
  returning id into req_id;
  return req_id;
end;
$$;
revoke all on function public.spectre_request_email_change(text) from public, anon;
grant execute on function public.spectre_request_email_change(text) to authenticated;

create or replace function public.spectre_admin_list_email_requests()
returns table (
  id uuid, user_id uuid, username text, current_email text, requested_email text, status text, created_at timestamptz
)
language plpgsql
security definer
stable
set search_path = public
as $$
begin
  if not public.is_spectre_admin() then raise exception 'Admin privileges are required.' using errcode = '42501'; end if;
  return query
  select r.id, r.user_id, r.username, r.current_email, r.requested_email, r.status, r.created_at
  from public.email_change_requests r
  where r.status = 'pending'
  order by r.created_at asc
  limit 100;
end;
$$;
revoke all on function public.spectre_admin_list_email_requests() from public, anon;
grant execute on function public.spectre_admin_list_email_requests() to authenticated;

create or replace function public.spectre_admin_review_email_request(request_id uuid, approve boolean)
returns boolean
language plpgsql
security definer
set search_path = public, auth
as $$
declare req public.email_change_requests;
begin
  if public.spectre_admin_role() <> 'super_admin' then
    raise exception 'Only a Super Admin can approve or reject email changes.' using errcode = '42501';
  end if;
  select * into req from public.email_change_requests where id = request_id and status = 'pending';
  if not found then raise exception 'Request not found or already reviewed.' using errcode = 'P0002'; end if;

  if approve then
    update auth.users
    set email = req.requested_email,
        email_confirmed_at = coalesce(email_confirmed_at, now()),
        updated_at = now()
    where id = req.user_id;

    update public.email_change_requests
    set status = 'approved', reviewed_by = coalesce(auth.jwt()->>'email', 'super_admin'), reviewed_at = now()
    where id = request_id;
  else
    update public.email_change_requests
    set status = 'rejected', reviewed_by = coalesce(auth.jwt()->>'email', 'super_admin'), reviewed_at = now()
    where id = request_id;
  end if;
  return true;
end;
$$;
revoke all on function public.spectre_admin_review_email_request(uuid, boolean) from public, anon;
grant execute on function public.spectre_admin_review_email_request(uuid, boolean) to authenticated;

-- Admin Account Recovery: reactivate + optionally update email or set a temporary recovery password
create or replace function public.spectre_admin_recover_account(
  target_user_id uuid,
  new_email text default '',
  temp_password text default ''
)
returns boolean
language plpgsql
security definer
set search_path = public, auth, extensions
as $$
declare
  clean_email text := lower(trim(coalesce(new_email, '')));
  clean_pass text := trim(coalesce(temp_password, ''));
begin
  if public.spectre_admin_role() <> 'super_admin' then
    raise exception 'Only a Super Admin can perform account recovery.' using errcode = '42501';
  end if;

  update public.profiles
  set account_status = 'active',
      dormant_at = null,
      reactivate_at = null
  where id = target_user_id;

  update public.account_deletion_requests
  set status = 'cancelled'
  where user_id = target_user_id and status = 'pending';

  if clean_email <> '' then
    update auth.users set email = clean_email, email_confirmed_at = coalesce(email_confirmed_at, now()), updated_at = now()
    where id = target_user_id;
  end if;

  if char_length(clean_pass) >= 8 then
    update auth.users set encrypted_password = crypt(clean_pass, gen_salt('bf')), updated_at = now()
    where id = target_user_id;
  end if;
  return true;
end;
$$;
revoke all on function public.spectre_admin_recover_account(uuid, text, text) from public, anon;
grant execute on function public.spectre_admin_recover_account(uuid, text, text) to authenticated;
