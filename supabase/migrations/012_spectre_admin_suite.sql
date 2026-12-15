-- Migration 012: Spectre Admin Command Center RBAC, Moderation, Telemetry & Broadcasts

create table if not exists public.admin_users (
  id uuid primary key default gen_random_uuid(),
  email text not null unique,
  role text not null default 'super_admin' check (role in ('super_admin', 'moderator', 'support')),
  granted_by text not null default 'owner',
  created_at timestamptz not null default now()
);
alter table public.admin_users enable row level security;

create table if not exists public.system_announcements (
  id uuid primary key default gen_random_uuid(),
  title text not null,
  body text not null,
  created_by text not null default 'Spectre Admin',
  created_at timestamptz not null default now()
);
alter table public.system_announcements enable row level security;

drop policy if exists "announcements_auth_read" on public.system_announcements;
create policy "announcements_auth_read" on public.system_announcements
  for select to authenticated using (true);

create or replace function public.is_spectre_admin()
returns boolean
language sql
security definer
stable
set search_path = public, auth
as $$
  select auth.uid() is not null
    and exists (
      select 1 from public.admin_users a
      where lower(a.email) = lower(coalesce(auth.jwt()->>'email', ''))
    );
$$;
revoke all on function public.is_spectre_admin() from public;
grant execute on function public.is_spectre_admin() to authenticated;

create or replace function public.spectre_admin_check()
returns table (is_admin boolean, role text, email text)
language sql
security definer
stable
set search_path = public, auth
as $$
  select
    exists (select 1 from public.admin_users a where lower(a.email) = lower(coalesce(auth.jwt()->>'email', ''))),
    coalesce((select a.role from public.admin_users a where lower(a.email) = lower(coalesce(auth.jwt()->>'email', '')) limit 1), 'none'),
    coalesce(auth.jwt()->>'email', '');
$$;
revoke all on function public.spectre_admin_check() from public, anon;
grant execute on function public.spectre_admin_check() to authenticated;

create or replace function public.spectre_admin_dashboard_stats()
returns table (
  total_users bigint,
  active_users bigint,
  dormant_users bigint,
  pending_deletions bigint,
  open_reports bigint,
  error_logs_24h bigint,
  total_conversations bigint,
  total_messages bigint,
  active_moments bigint
)
language plpgsql
security definer
stable
set search_path = public
as $$
begin
  if not public.is_spectre_admin() then
    raise exception 'Admin privileges are required.' using errcode = '42501';
  end if;
  return query
  select
    (select count(*) from public.profiles),
    (select count(*) from public.profiles where account_status = 'active'),
    (select count(*) from public.profiles where account_status = 'dormant'),
    (select count(*) from public.account_deletion_requests where status = 'pending'),
    (select count(*) from public.user_reports),
    (select count(*) from public.app_error_logs where created_at >= now() - interval '24 hours'),
    (select count(*) from public.conversations),
    (select count(*) from public.messages),
    (select count(*) from public.statuses where expires_at > now());
end;
$$;
revoke all on function public.spectre_admin_dashboard_stats() from public, anon;
grant execute on function public.spectre_admin_dashboard_stats() to authenticated;

create or replace function public.spectre_admin_list_users(search_term text default '', status_filter text default 'all')
returns table (
  id uuid, username text, display_name text, email text, phone_number text,
  account_status text, last_seen_at timestamptz, created_at timestamptz, deletion_reason text
)
language plpgsql
security definer
stable
set search_path = public, auth
as $$
declare q text := lower(trim(coalesce(search_term, '')));
begin
  if not public.is_spectre_admin() then
    raise exception 'Admin privileges are required.' using errcode = '42501';
  end if;
  return query
  select p.id, p.username, p.display_name, coalesce(u.email, ''), coalesce(p.phone_number, ''),
         p.account_status, p.last_seen_at, p.created_at,
         coalesce((select d.reason from public.account_deletion_requests d where d.user_id = p.id and d.status = 'pending' limit 1), '')
  from public.profiles p
  left join auth.users u on u.id = p.id
  where (status_filter = 'all' or p.account_status = status_filter)
    and (q = '' or lower(p.username) like '%' || q || '%' or lower(p.display_name) like '%' || q || '%' or lower(coalesce(u.email, '')) like '%' || q || '%')
  order by p.created_at desc
  limit 150;
end;
$$;
revoke all on function public.spectre_admin_list_users(text, text) from public, anon;
grant execute on function public.spectre_admin_list_users(text, text) to authenticated;

create or replace function public.spectre_admin_set_user_status(target_user_id uuid, new_status text)
returns boolean
language plpgsql
security definer
set search_path = public
as $$
begin
  if not public.is_spectre_admin() then
    raise exception 'Admin privileges are required.' using errcode = '42501';
  end if;
  if new_status not in ('active', 'dormant', 'deletion_requested') then
    raise exception 'Invalid status.' using errcode = '22023';
  end if;
  update public.profiles
  set account_status = new_status,
      dormant_at = case when new_status = 'dormant' then now() else null end,
      reactivate_at = null
  where id = target_user_id;
  if new_status = 'active' then
    update public.account_deletion_requests set status = 'cancelled' where user_id = target_user_id and status = 'pending';
  end if;
  return true;
end;
$$;
revoke all on function public.spectre_admin_set_user_status(uuid, text) from public, anon;
grant execute on function public.spectre_admin_set_user_status(uuid, text) to authenticated;

create or replace function public.spectre_admin_execute_deletion(target_user_id uuid)
returns boolean
language plpgsql
security definer
set search_path = public, auth
as $$
begin
  if not public.is_spectre_admin() then
    raise exception 'Admin privileges are required.' using errcode = '42501';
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

create or replace function public.spectre_admin_list_reports()
returns table (
  id uuid, reporter_username text, reported_id uuid, reported_username text,
  reason text, created_at timestamptz
)
language plpgsql
security definer
stable
set search_path = public
as $$
begin
  if not public.is_spectre_admin() then
    raise exception 'Admin privileges are required.' using errcode = '42501';
  end if;
  return query
  select r.id, coalesce(rep.username, 'unknown'), r.reported_id, coalesce(tgt.username, 'unknown'),
         r.reason, r.created_at
  from public.user_reports r
  left join public.profiles rep on rep.id = r.reporter_id
  left join public.profiles tgt on tgt.id = r.reported_id
  order by r.created_at desc
  limit 100;
end;
$$;
revoke all on function public.spectre_admin_list_reports() from public, anon;
grant execute on function public.spectre_admin_list_reports() to authenticated;

create or replace function public.spectre_admin_resolve_report(report_id uuid)
returns boolean
language plpgsql
security definer
set search_path = public
as $$
begin
  if not public.is_spectre_admin() then
    raise exception 'Admin privileges are required.' using errcode = '42501';
  end if;
  delete from public.user_reports where id = report_id;
  return true;
end;
$$;
revoke all on function public.spectre_admin_resolve_report(uuid) from public, anon;
grant execute on function public.spectre_admin_resolve_report(uuid) to authenticated;

create or replace function public.spectre_admin_list_error_logs(limit_count integer default 80)
returns table (
  id uuid, username text, app_version text, screen text, error_code text, error_detail text, created_at timestamptz
)
language plpgsql
security definer
stable
set search_path = public
as $$
begin
  if not public.is_spectre_admin() then
    raise exception 'Admin privileges are required.' using errcode = '42501';
  end if;
  return query
  select e.id, coalesce(p.username, 'guest'), e.app_version, e.screen, e.error_code, e.error_detail, e.created_at
  from public.app_error_logs e
  left join public.profiles p on p.id = e.user_id
  order by e.created_at desc
  limit greatest(1, least(limit_count, 200));
end;
$$;
revoke all on function public.spectre_admin_list_error_logs(integer) from public, anon;
grant execute on function public.spectre_admin_list_error_logs(integer) to authenticated;

create or replace function public.spectre_admin_clear_error_logs()
returns boolean
language plpgsql
security definer
set search_path = public
as $$
begin
  if not public.is_spectre_admin() then
    raise exception 'Admin privileges are required.' using errcode = '42501';
  end if;
  delete from public.app_error_logs;
  return true;
end;
$$;
revoke all on function public.spectre_admin_clear_error_logs() from public, anon;
grant execute on function public.spectre_admin_clear_error_logs() to authenticated;

create or replace function public.spectre_admin_list_moments()
returns table (
  id uuid, author_username text, content_text text, media_type text, visibility text, created_at timestamptz, expires_at timestamptz
)
language plpgsql
security definer
stable
set search_path = public
as $$
begin
  if not public.is_spectre_admin() then
    raise exception 'Admin privileges are required.' using errcode = '42501';
  end if;
  return query
  select s.id, p.username, coalesce(s.content_text, ''), s.media_type, s.visibility, s.created_at, s.expires_at
  from public.statuses s
  join public.profiles p on p.id = s.user_id
  where s.expires_at > now()
  order by s.created_at desc
  limit 100;
end;
$$;
revoke all on function public.spectre_admin_list_moments() from public, anon;
grant execute on function public.spectre_admin_list_moments() to authenticated;

create or replace function public.spectre_admin_delete_moment(moment_id uuid)
returns boolean
language plpgsql
security definer
set search_path = public
as $$
begin
  if not public.is_spectre_admin() then
    raise exception 'Admin privileges are required.' using errcode = '42501';
  end if;
  delete from public.statuses where id = moment_id;
  return true;
end;
$$;
revoke all on function public.spectre_admin_delete_moment(uuid) from public, anon;
grant execute on function public.spectre_admin_delete_moment(uuid) to authenticated;

create or replace function public.spectre_admin_send_broadcast(msg_title text, msg_body text)
returns uuid
language plpgsql
security definer
set search_path = public
as $$
declare new_id uuid;
begin
  if not public.is_spectre_admin() then
    raise exception 'Admin privileges are required.' using errcode = '42501';
  end if;
  insert into public.system_announcements (title, body, created_by)
  values (trim(msg_title), trim(msg_body), coalesce(auth.jwt()->>'email', 'Spectre Admin'))
  returning id into new_id;
  return new_id;
end;
$$;
revoke all on function public.spectre_admin_send_broadcast(text, text) from public, anon;
grant execute on function public.spectre_admin_send_broadcast(text, text) to authenticated;

create or replace function public.spectre_admin_list_admins()
returns table (id uuid, email text, role text, created_at timestamptz)
language plpgsql
security definer
stable
set search_path = public
as $$
begin
  if not public.is_spectre_admin() then
    raise exception 'Admin privileges are required.' using errcode = '42501';
  end if;
  return query select a.id, a.email, a.role, a.created_at from public.admin_users a order by a.created_at asc;
end;
$$;
revoke all on function public.spectre_admin_list_admins() from public, anon;
grant execute on function public.spectre_admin_list_admins() to authenticated;

create or replace function public.spectre_admin_grant_admin(target_email text, target_role text default 'moderator')
returns boolean
language plpgsql
security definer
set search_path = public
as $$
begin
  if not public.is_spectre_admin() then
    raise exception 'Admin privileges are required.' using errcode = '42501';
  end if;
  insert into public.admin_users (email, role, granted_by)
  values (lower(trim(target_email)), target_role, coalesce(auth.jwt()->>'email', 'admin'))
  on conflict (email) do update set role = excluded.role;
  return true;
end;
$$;
revoke all on function public.spectre_admin_grant_admin(text, text) from public, anon;
grant execute on function public.spectre_admin_grant_admin(text, text) to authenticated;

-- Also surface system_announcements inside Spectre Social's Notifications feed!
create or replace function public.spectre_list_notifications()
returns table (
  id text, kind text, title text, body text, actor_username text, actor_avatar_url text, created_at timestamptz
)
language sql
security definer
stable
set search_path = public
as $$
  (
    select 'ann-' || a.id::text, 'announcement',
           a.title, a.body, 'spectre', '', a.created_at
    from public.system_announcements a
  )
  union all
  (
    select 'req-' || f.requester_id::text, 'connection_request',
           '@' || p.username || ' wants to connect',
           coalesce(nullif(p.display_name, ''), '@' || p.username) || ' sent you a connection request.',
           p.username, coalesce(p.avatar_url, ''), f.created_at
    from public.friendships f
    join public.profiles p on p.id = f.requester_id
    where f.addressee_id = auth.uid() and f.status = 'pending'
  )
  union all
  (
    select 'like-' || l.status_id::text || '-' || l.user_id::text, 'moment_like',
           '@' || p.username || ' liked your Moment',
           coalesce(nullif(left(s.content_text, 60), ''), 'Photo Moment'),
           p.username, coalesce(p.avatar_url, ''), l.created_at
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
           p.username, coalesce(p.avatar_url, ''), c.created_at
    from public.status_comments c
    join public.statuses s on s.id = c.status_id
    join public.profiles p on p.id = c.author_id
    where s.user_id = auth.uid() and c.author_id <> auth.uid()
  )
  order by 7 desc
  limit 60;
$$;
revoke all on function public.spectre_list_notifications() from public, anon;
grant execute on function public.spectre_list_notifications() to authenticated;
