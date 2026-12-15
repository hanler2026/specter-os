-- Migration 013:
-- 1. Actionable Notifications (with target_id, accepted connections, support replies)
-- 2. Client-to-Admin Support Messaging (support_messages)
-- 3. Granular Admin RBAC (super_admin, moderator, support + revoke)
-- 4. Private Admin-Only In-App Releases (spectre-admin-releases bucket + admin_app_releases table)

-- ============================================================================
-- 1. GRANULAR ADMIN ROLE HELPERS & PERMISSIONS
-- ============================================================================
create or replace function public.spectre_admin_role()
returns text
language sql
security definer
stable
set search_path = public, auth
as $$
  select coalesce((
    select a.role from public.admin_users a
    where lower(a.email) = lower(coalesce(auth.jwt()->>'email', ''))
    limit 1
  ), 'none');
$$;
revoke all on function public.spectre_admin_role() from public;
grant execute on function public.spectre_admin_role() to authenticated;

create or replace function public.spectre_admin_grant_admin(target_email text, target_role text default 'moderator')
returns boolean
language plpgsql
security definer
set search_path = public
as $$
begin
  if public.spectre_admin_role() <> 'super_admin' then
    raise exception 'Only a Super Admin can assign admin roles.' using errcode = '42501';
  end if;
  if target_role not in ('super_admin', 'moderator', 'support') then
    raise exception 'Invalid admin role.' using errcode = '22023';
  end if;
  insert into public.admin_users (email, role, granted_by)
  values (lower(trim(target_email)), target_role, coalesce(auth.jwt()->>'email', 'super_admin'))
  on conflict (email) do update set role = excluded.role;
  return true;
end;
$$;
revoke all on function public.spectre_admin_grant_admin(text, text) from public, anon;
grant execute on function public.spectre_admin_grant_admin(text, text) to authenticated;

create or replace function public.spectre_admin_revoke_admin(target_email text)
returns boolean
language plpgsql
security definer
set search_path = public
as $$
begin
  if public.spectre_admin_role() <> 'super_admin' then
    raise exception 'Only a Super Admin can revoke admin roles.' using errcode = '42501';
  end if;
  if lower(trim(target_email)) = lower(coalesce(auth.jwt()->>'email', '')) then
    raise exception 'You cannot revoke your own Super Admin access.' using errcode = '22023';
  end if;
  delete from public.admin_users where lower(email) = lower(trim(target_email));
  return true;
end;
$$;
revoke all on function public.spectre_admin_revoke_admin(text) from public, anon;
grant execute on function public.spectre_admin_revoke_admin(text) to authenticated;

create or replace function public.spectre_admin_execute_deletion(target_user_id uuid)
returns boolean
language plpgsql
security definer
set search_path = public, auth
as $$
begin
  if public.spectre_admin_role() <> 'super_admin' then
    raise exception 'Only a Super Admin can permanently delete accounts.' using errcode = '42501';
  end if;
  if target_user_id = auth.uid() then
    raise exception 'You cannot permanently delete your own active admin account.' using errcode = '22023';
  end if;
  update public.account_deletion_requests set status = 'completed' where user_id = target_user_id;
  delete from auth.users where id = target_user_id;
  return true;
end;
$$;
revoke all on function public.spectre_admin_execute_deletion(uuid) from public, anon;
grant execute on function public.spectre_admin_execute_deletion(uuid) to authenticated;

-- ============================================================================
-- 2. CLIENT-TO-ADMIN SUPPORT MESSAGING
-- ============================================================================
create table if not exists public.support_messages (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references public.profiles(id) on delete cascade,
  from_admin boolean not null default false,
  sender_label text not null default '',
  body text not null check (char_length(trim(body)) between 1 and 2000),
  created_at timestamptz not null default now()
);
alter table public.support_messages enable row level security;

drop policy if exists "support_own_select" on public.support_messages;
create policy "support_own_select" on public.support_messages
  for select to authenticated using (auth.uid() = user_id or public.is_spectre_admin());

drop policy if exists "support_own_insert" on public.support_messages;
create policy "support_own_insert" on public.support_messages
  for insert to authenticated with check (auth.uid() = user_id and from_admin = false);

create or replace function public.spectre_send_support_message(msg_body text)
returns uuid
language plpgsql
security definer
set search_path = public
as $$
declare new_id uuid; uname text;
begin
  if auth.uid() is null then raise exception 'Sign in is required.' using errcode = '42501'; end if;
  select username into uname from public.profiles where id = auth.uid();
  insert into public.support_messages (user_id, from_admin, sender_label, body)
  values (auth.uid(), false, '@' || coalesce(uname, 'user'), trim(msg_body))
  returning id into new_id;
  return new_id;
end;
$$;
revoke all on function public.spectre_send_support_message(text) from public, anon;
grant execute on function public.spectre_send_support_message(text) to authenticated;

create or replace function public.spectre_list_my_support_messages()
returns table (id uuid, from_admin boolean, sender_label text, body text, created_at timestamptz)
language sql
security definer
stable
set search_path = public
as $$
  select s.id, s.from_admin, s.sender_label, s.body, s.created_at
  from public.support_messages s
  where s.user_id = auth.uid()
  order by s.created_at asc
  limit 100;
$$;
revoke all on function public.spectre_list_my_support_messages() from public, anon;
grant execute on function public.spectre_list_my_support_messages() to authenticated;

create or replace function public.spectre_admin_list_support_threads()
returns table (
  user_id uuid, username text, display_name text, last_message text,
  last_from_admin boolean, last_at timestamptz, message_count bigint
)
language plpgsql
security definer
stable
set search_path = public
as $$
begin
  if not public.is_spectre_admin() then raise exception 'Admin privileges are required.' using errcode = '42501'; end if;
  return query
  select p.id, p.username, p.display_name,
         (select sm.body from public.support_messages sm where sm.user_id = p.id order by sm.created_at desc limit 1),
         (select sm.from_admin from public.support_messages sm where sm.user_id = p.id order by sm.created_at desc limit 1),
         (select sm.created_at from public.support_messages sm where sm.user_id = p.id order by sm.created_at desc limit 1),
         (select count(*) from public.support_messages sm where sm.user_id = p.id)
  from public.profiles p
  where exists (select 1 from public.support_messages sm where sm.user_id = p.id)
  order by 6 desc
  limit 100;
end;
$$;
revoke all on function public.spectre_admin_list_support_threads() from public, anon;
grant execute on function public.spectre_admin_list_support_threads() to authenticated;

create or replace function public.spectre_admin_get_support_messages(target_user_id uuid)
returns table (id uuid, from_admin boolean, sender_label text, body text, created_at timestamptz)
language plpgsql
security definer
stable
set search_path = public
as $$
begin
  if not public.is_spectre_admin() then raise exception 'Admin privileges are required.' using errcode = '42501'; end if;
  return query
  select s.id, s.from_admin, s.sender_label, s.body, s.created_at
  from public.support_messages s
  where s.user_id = target_user_id
  order by s.created_at asc
  limit 150;
end;
$$;
revoke all on function public.spectre_admin_get_support_messages(uuid) from public, anon;
grant execute on function public.spectre_admin_get_support_messages(uuid) to authenticated;

create or replace function public.spectre_admin_reply_support(target_user_id uuid, msg_body text)
returns uuid
language plpgsql
security definer
set search_path = public
as $$
declare new_id uuid;
begin
  if not public.is_spectre_admin() then raise exception 'Admin privileges are required.' using errcode = '42501'; end if;
  insert into public.support_messages (user_id, from_admin, sender_label, body)
  values (target_user_id, true, 'Spectre Support', trim(msg_body))
  returning id into new_id;
  return new_id;
end;
$$;
revoke all on function public.spectre_admin_reply_support(uuid, text) from public, anon;
grant execute on function public.spectre_admin_reply_support(uuid, text) to authenticated;

-- ============================================================================
-- 3. RICH ACTIONABLE NOTIFICATIONS (WITH TARGET_ID & ACCEPTED CONNECTIONS)
-- ============================================================================
drop function if exists public.spectre_list_notifications();
create function public.spectre_list_notifications()
returns table (
  id text, kind text, title text, body text, actor_username text, actor_avatar_url text,
  created_at timestamptz, target_id text
)
language sql
security definer
stable
set search_path = public
as $$
  (
    select 'ann-' || a.id::text, 'announcement',
           a.title, a.body, 'spectre', '', a.created_at, a.id::text
    from public.system_announcements a
  )
  union all
  (
    select 'sup-' || s.id::text, 'support_reply',
           'Spectre Support replied', left(s.body, 90), 'spectre', '', s.created_at, s.id::text
    from public.support_messages s
    where s.user_id = auth.uid() and s.from_admin = true
  )
  union all
  (
    select 'req-' || f.requester_id::text, 'connection_request',
           '@' || p.username || ' sent you a connection request',
           coalesce(nullif(p.display_name, ''), '@' || p.username) || ' wants to connect with you.',
           p.username, coalesce(p.avatar_url, ''), f.created_at, f.requester_id::text
    from public.friendships f
    join public.profiles p on p.id = f.requester_id
    where f.addressee_id = auth.uid() and f.status = 'pending'
  )
  union all
  (
    select 'acc-' || f.addressee_id::text, 'connection_accepted',
           '@' || p.username || ' accepted your request',
           'You are now connected with @' || p.username || '.',
           p.username, coalesce(p.avatar_url, ''), f.created_at, f.addressee_id::text
    from public.friendships f
    join public.profiles p on p.id = f.addressee_id
    where f.requester_id = auth.uid() and f.status = 'accepted'
  )
  union all
  (
    select 'like-' || l.status_id::text || '-' || l.user_id::text, 'moment_like',
           '@' || p.username || ' liked your Moment',
           coalesce(nullif(left(s.content_text, 60), ''), 'Photo Moment'),
           p.username, coalesce(p.avatar_url, ''), l.created_at, l.status_id::text
    from public.status_likes l
    join public.statuses s on s.id = l.status_id
    join public.profiles p on p.id = l.user_id
    where s.user_id = auth.uid() and l.user_id <> auth.uid()
  )
  union all
  (
    select 'cmt-' || c.id::text, 'moment_comment',
           '@' || p.username || ' commented on your Moment',
           left(c.body, 80),
           p.username, coalesce(p.avatar_url, ''), c.created_at, c.status_id::text
    from public.status_comments c
    join public.statuses s on s.id = c.status_id
    join public.profiles p on p.id = c.author_id
    where s.user_id = auth.uid() and c.author_id <> auth.uid()
  )
  order by 7 desc
  limit 80;
$$;
revoke all on function public.spectre_list_notifications() from public, anon;
grant execute on function public.spectre_list_notifications() to authenticated;

-- ============================================================================
-- 4. PRIVATE ADMIN-ONLY IN-APP RELEASES (ZERO PUBLIC EXPOSURE)
-- ============================================================================
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('spectre-admin-releases', 'spectre-admin-releases', false, 52428800, array['application/vnd.android.package-archive', 'application/octet-stream'])
on conflict (id) do update
  set public = false,
      file_size_limit = excluded.file_size_limit,
      allowed_mime_types = excluded.allowed_mime_types;

drop policy if exists "spectre_admin_releases_read" on storage.objects;
create policy "spectre_admin_releases_read" on storage.objects
  for select to authenticated using (
    bucket_id = 'spectre-admin-releases' and public.is_spectre_admin()
  );

create table if not exists public.admin_app_releases (
  id uuid primary key default gen_random_uuid(),
  version_name text not null unique,
  version_code integer not null,
  storage_path text not null,
  release_notes text not null default '',
  published_at timestamptz not null default now()
);
alter table public.admin_app_releases enable row level security;

create or replace function public.spectre_admin_latest_release()
returns table (version_name text, version_code integer, storage_path text, release_notes text, published_at timestamptz)
language plpgsql
security definer
stable
set search_path = public
as $$
begin
  if not public.is_spectre_admin() then raise exception 'Admin privileges are required.' using errcode = '42501'; end if;
  return query
  select r.version_name, r.version_code, r.storage_path, r.release_notes, r.published_at
  from public.admin_app_releases r
  order by r.version_code desc, r.published_at desc
  limit 1;
end;
$$;
revoke all on function public.spectre_admin_latest_release() from public, anon;
grant execute on function public.spectre_admin_latest_release() to authenticated;

-- Grant guidemillard@gmail.com Super Admin immediately!
insert into public.admin_users (email, role, granted_by)
values ('guidemillard@gmail.com', 'super_admin', 'owner_bootstrap')
on conflict (email) do update set role = 'super_admin';
