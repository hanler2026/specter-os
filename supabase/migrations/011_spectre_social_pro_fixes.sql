-- Migration 011: Root-cause RLS & Realtime fixes + Pro Features
-- 1. Fix realtime.messages topic parsing (chat:<uuid> has 2 segments, not 3)
-- 2. Fix storage.objects UPDATE policies for spectre-moments & spectre-chat (x-upsert)
-- 3. Silent client error telemetry (app_error_logs) for PC/Admin diagnostics
-- 4. Archived chats, Restricted chat mode, Group conversations
-- 5. Muted Moments + Moment created_at timestamps
-- 6. User Reports + Unified Notifications RPC

-- ============================================================================
-- 1. FIX REALTIME PRIVATE CHANNEL RLS (TOPIC IS "chat:<uuid>")
-- ============================================================================
drop policy if exists "spectre_chat_broadcast_read" on realtime.messages;
create policy "spectre_chat_broadcast_read" on realtime.messages
  for select to authenticated using (
    extension = 'broadcast'
    and exists (
      select 1 from public.conversation_members cm
      where cm.conversation_id::text = regexp_replace((select realtime.topic()), '^.*:', '')
        and cm.user_id = auth.uid()
    )
  );

drop policy if exists "spectre_chat_broadcast_send" on realtime.messages;
create policy "spectre_chat_broadcast_send" on realtime.messages
  for insert to authenticated with check (
    extension = 'broadcast'
    and exists (
      select 1 from public.conversation_members cm
      where cm.conversation_id::text = regexp_replace((select realtime.topic()), '^.*:', '')
        and cm.user_id = auth.uid()
    )
  );

-- ============================================================================
-- 2. FIX STORAGE UPDATE POLICIES FOR X-UPSERT ON MOMENTS & CHAT MEDIA
-- ============================================================================
drop policy if exists "spectre_moment_media_own_update" on storage.objects;
create policy "spectre_moment_media_own_update" on storage.objects
  for update to authenticated using (
    bucket_id = 'spectre-moments' and (storage.foldername(name))[1] = auth.uid()::text
  ) with check (
    bucket_id = 'spectre-moments' and (storage.foldername(name))[1] = auth.uid()::text
  );

drop policy if exists "spectre_chat_member_update" on storage.objects;
create policy "spectre_chat_member_update" on storage.objects
  for update to authenticated using (
    bucket_id = 'spectre-chat'
    and exists (
      select 1 from public.conversation_members cm
      where cm.conversation_id::text = (storage.foldername(name))[1]
        and cm.user_id = auth.uid()
    )
  ) with check (
    bucket_id = 'spectre-chat'
    and exists (
      select 1 from public.conversation_members cm
      where cm.conversation_id::text = (storage.foldername(name))[1]
        and cm.user_id = auth.uid()
    )
  );

-- Also ensure statuses INSERT policy allows authenticated user to insert own Moment
drop policy if exists "statuses_own_insert" on public.statuses;
create policy "statuses_own_insert" on public.statuses
  for insert to authenticated with check (auth.uid() = user_id);

-- ============================================================================
-- 3. SILENT CLIENT ERROR TELEMETRY (FOR PC / ADMIN DIAGNOSTICS)
-- ============================================================================
create table if not exists public.app_error_logs (
  id uuid primary key default gen_random_uuid(),
  user_id uuid references public.profiles(id) on delete set null,
  app_version text not null default '',
  screen text not null default '',
  error_code text not null default '',
  error_detail text not null default '',
  created_at timestamptz not null default now()
);
alter table public.app_error_logs enable row level security;

create or replace function public.spectre_log_client_error(
  app_ver text,
  screen_name text,
  err_code text,
  err_detail text
)
returns boolean
language plpgsql
security definer
set search_path = public
as $$
begin
  insert into public.app_error_logs (user_id, app_version, screen, error_code, error_detail)
  values (auth.uid(), left(coalesce(app_ver, ''), 32), left(coalesce(screen_name, ''), 64), left(coalesce(err_code, ''), 64), left(coalesce(err_detail, ''), 1000));
  return true;
end;
$$;
revoke all on function public.spectre_log_client_error(text, text, text, text) from public;
grant execute on function public.spectre_log_client_error(text, text, text, text) to anon, authenticated;

-- ============================================================================
-- 4. ARCHIVED CHATS, RESTRICTED CHATS, GROUPS, REPORTS
-- ============================================================================
alter table public.conversation_members
  add column if not exists archived_at timestamptz;

alter table public.conversations
  add column if not exists is_restricted boolean not null default false;

create or replace function public.spectre_set_conversation_archived(conv_id uuid, archived boolean)
returns boolean
language plpgsql
security definer
set search_path = public
as $$
begin
  if auth.uid() is null then raise exception 'Sign in is required.' using errcode = '42501'; end if;
  update public.conversation_members
  set archived_at = case when coalesce(archived, false) then now() else null end
  where conversation_id = conv_id and user_id = auth.uid();
  return coalesce(archived, false);
end;
$$;
revoke all on function public.spectre_set_conversation_archived(uuid, boolean) from public, anon;
grant execute on function public.spectre_set_conversation_archived(uuid, boolean) to authenticated;

create or replace function public.spectre_set_conversation_restricted(conv_id uuid, restricted boolean)
returns boolean
language plpgsql
security definer
set search_path = public
as $$
begin
  if auth.uid() is null then raise exception 'Sign in is required.' using errcode = '42501'; end if;
  if not public.is_conversation_member(conv_id) then raise exception 'Not a member.' using errcode = '42501'; end if;
  update public.conversations
  set is_restricted = coalesce(restricted, false)
  where id = conv_id;
  return coalesce(restricted, false);
end;
$$;
revoke all on function public.spectre_set_conversation_restricted(uuid, boolean) from public, anon;
grant execute on function public.spectre_set_conversation_restricted(uuid, boolean) to authenticated;

create or replace function public.spectre_set_conversation_expiry(conv_id uuid, expiry_secs integer)
returns integer
language plpgsql
security definer
set search_path = public
as $$
begin
  if auth.uid() is null then raise exception 'Sign in is required.' using errcode = '42501'; end if;
  if not public.is_conversation_member(conv_id) then raise exception 'Not a member.' using errcode = '42501'; end if;
  update public.conversations
  set default_expiry_seconds = expiry_secs,
      is_private_mode = (expiry_secs is not null and expiry_secs > 0)
  where id = conv_id;
  return expiry_secs;
end;
$$;
revoke all on function public.spectre_set_conversation_expiry(uuid, integer) from public, anon;
grant execute on function public.spectre_set_conversation_expiry(uuid, integer) to authenticated;

create or replace function public.spectre_create_group_conversation(group_title text, member_ids uuid[])
returns setof public.conversations
language plpgsql
security definer
set search_path = public
as $$
declare
  caller_id uuid := auth.uid();
  created public.conversations;
  mid uuid;
begin
  if caller_id is null then raise exception 'Sign in is required.' using errcode = '42501'; end if;
  insert into public.conversations (is_group, title, is_private_mode, created_by)
  values (true, coalesce(nullif(trim(group_title), ''), 'Spectre Group'), false, caller_id)
  returning * into created;

  insert into public.conversation_members (conversation_id, user_id, role)
  values (created.id, caller_id, 'owner') on conflict do nothing;

  if member_ids is not null then
    foreach mid in array member_ids loop
      if mid is not null and mid <> caller_id then
        insert into public.conversation_members (conversation_id, user_id, role)
        values (created.id, mid, 'member') on conflict do nothing;
      end if;
    end loop;
  end if;
  return next created;
end;
$$;
revoke all on function public.spectre_create_group_conversation(text, uuid[]) from public, anon;
grant execute on function public.spectre_create_group_conversation(text, uuid[]) to authenticated;

create table if not exists public.user_reports (
  id uuid primary key default gen_random_uuid(),
  reporter_id uuid not null references public.profiles(id) on delete cascade,
  reported_id uuid not null references public.profiles(id) on delete cascade,
  reason text not null default '',
  created_at timestamptz not null default now()
);
alter table public.user_reports enable row level security;

create or replace function public.spectre_report_user(target_user_id uuid, report_reason text)
returns boolean
language plpgsql
security definer
set search_path = public
as $$
begin
  if auth.uid() is null then raise exception 'Sign in is required.' using errcode = '42501'; end if;
  insert into public.user_reports (reporter_id, reported_id, reason)
  values (auth.uid(), target_user_id, left(coalesce(report_reason, ''), 500));
  return true;
end;
$$;
revoke all on function public.spectre_report_user(uuid, text) from public, anon;
grant execute on function public.spectre_report_user(uuid, text) to authenticated;

-- Update spectre_list_conversations with is_archived and is_restricted
drop function if exists public.spectre_list_conversations();
create function public.spectre_list_conversations()
returns table (
  id uuid, title text, is_group boolean, is_private_mode boolean,
  default_expiry_seconds integer, last_message text, updated_at timestamptz,
  peer_id uuid, peer_avatar_url text, peer_show_activity boolean, peer_last_seen_at timestamptz,
  is_pinned boolean, marked_unread boolean, peer_unavailable boolean,
  is_archived boolean, is_restricted boolean
)
language sql
security definer
stable
set search_path = public
as $$
  select c.id,
         case
           when c.is_group then coalesce(nullif(c.title, ''), 'Group conversation')
           when peer.account_status <> 'active' then 'Spectre User (Unavailable)'
           else coalesce('@' || peer.username, nullif(c.title, ''), 'Conversation')
         end,
         c.is_group, c.is_private_mode, c.default_expiry_seconds,
         coalesce((
           select case when m.deleted_for_everyone then 'Message deleted' when m.view_once then 'Ghost Mode media' else m.body end
           from public.messages m
           where m.conversation_id = c.id
             and (m.expires_at is null or m.expires_at > now())
             and (m.scheduled_for is null or m.scheduled_for <= now() or m.sender_id = auth.uid())
             and not (auth.uid() = any(m.deleted_for_users))
             and (mine.cleared_at is null or m.created_at > mine.cleared_at)
           order by m.created_at desc limit 1
         ), ''),
         c.updated_at,
         peer.id,
         case when peer.account_status = 'active' then coalesce(peer.avatar_url, '') else '' end,
         case when peer.account_status = 'active' then coalesce(peer.show_activity, false) else false end,
         case when peer.account_status = 'active' and peer.show_activity then peer.last_seen_at else null end,
         (mine.pinned_at is not null) as is_pinned,
         mine.marked_unread,
         coalesce(peer.account_status <> 'active', false) as peer_unavailable,
         (mine.archived_at is not null) as is_archived,
         c.is_restricted
  from public.conversations c
  join public.conversation_members mine on mine.conversation_id = c.id and mine.user_id = auth.uid()
  left join lateral (
    select p.id, p.username, p.avatar_url, p.show_activity, p.last_seen_at, p.account_status
    from public.conversation_members other_member
    join public.profiles p on p.id = other_member.user_id
    where other_member.conversation_id = c.id and other_member.user_id <> auth.uid()
    order by other_member.joined_at limit 1
  ) peer on true
  where auth.uid() is not null
    and mine.hidden_at is null
    and (peer.id is null or not exists (
      select 1 from public.blocked_users b
      where b.blocker_id = auth.uid() and b.blocked_id = peer.id
    ))
  order by (mine.pinned_at is not null) desc, mine.pinned_at desc nulls last, c.updated_at desc
  limit 100;
$$;
revoke all on function public.spectre_list_conversations() from public, anon;
grant execute on function public.spectre_list_conversations() to authenticated;

-- ============================================================================
-- 5. MUTED MOMENTS & RELATIVE TIMESTAMPS
-- ============================================================================
create table if not exists public.muted_moment_users (
  user_id uuid not null references public.profiles(id) on delete cascade,
  muted_user_id uuid not null references public.profiles(id) on delete cascade,
  created_at timestamptz not null default now(),
  primary key (user_id, muted_user_id)
);
alter table public.muted_moment_users enable row level security;

create or replace function public.spectre_toggle_mute_moments(target_user_id uuid)
returns boolean
language plpgsql
security definer
set search_path = public
as $$
begin
  if auth.uid() is null then raise exception 'Sign in is required.' using errcode = '42501'; end if;
  if exists (select 1 from public.muted_moment_users where user_id = auth.uid() and muted_user_id = target_user_id) then
    delete from public.muted_moment_users where user_id = auth.uid() and muted_user_id = target_user_id;
    return false;
  end if;
  insert into public.muted_moment_users (user_id, muted_user_id) values (auth.uid(), target_user_id) on conflict do nothing;
  return true;
end;
$$;
revoke all on function public.spectre_toggle_mute_moments(uuid) from public, anon;
grant execute on function public.spectre_toggle_mute_moments(uuid) to authenticated;

drop function if exists public.spectre_list_moments();
create function public.spectre_list_moments()
returns table (
  id uuid, user_id uuid, media_type text, content_text text, media_url text, visibility text,
  expires_at timestamptz, author_username text, author_display_name text, author_avatar_url text,
  like_count bigint, view_count bigint, liked_by_me boolean, viewed_by_me boolean,
  allow_download boolean, allow_reshare boolean,
  allow_replies boolean, allow_comments boolean, comments_visibility text,
  scheduled_for timestamptz, comment_count bigint,
  created_at timestamptz, is_muted_by_me boolean
)
language sql
security definer
stable
set search_path = public
as $$
  select s.id, s.user_id, s.media_type, coalesce(s.content_text, ''), coalesce(s.media_url, ''), s.visibility, s.expires_at,
         p.username, p.display_name, coalesce(p.avatar_url, ''),
         (select count(*) from public.status_likes l where l.status_id = s.id),
         (select count(*) from public.status_views v where v.status_id = s.id),
         exists (select 1 from public.status_likes l where l.status_id = s.id and l.user_id = auth.uid()),
         exists (select 1 from public.status_views v where v.status_id = s.id and v.viewer_id = auth.uid()),
         s.allow_download, s.allow_reshare,
         s.allow_replies, s.allow_comments, s.comments_visibility,
         s.scheduled_for,
         (select count(*) from public.status_comments c
          where c.status_id = s.id
            and (s.user_id = auth.uid() or c.author_id = auth.uid() or (s.comments_visibility = 'public' and not c.is_hidden_from_public))),
         s.created_at,
         exists (select 1 from public.muted_moment_users m where m.user_id = auth.uid() and m.muted_user_id = s.user_id)
  from public.statuses s
  join public.profiles p on p.id = s.user_id
  where auth.uid() is not null and public.spectre_can_view_moment(s.id)
  order by coalesce(s.scheduled_for, s.created_at) desc
  limit 100;
$$;
revoke all on function public.spectre_list_moments() from public, anon;
grant execute on function public.spectre_list_moments() to authenticated;

-- ============================================================================
-- 6. UNIFIED NOTIFICATIONS FEED
-- ============================================================================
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
