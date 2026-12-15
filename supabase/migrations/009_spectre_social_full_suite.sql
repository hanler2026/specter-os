-- Migration 009: Spectre Social Full Feature Suite
-- Adds:
-- 1. Account lifecycle: dormant mode (1h reactivation window), deletion_requested queue for Admin APK, phone_number
-- 2. Ghost Mode (view-once) consumption + local media download tracking
-- 3. Message deletion: Delete for Me (any message) & Delete for Everyone (sender only, within 7 days)
-- 4. Scheduled messages & scheduled Moments
-- 5. Moment replies toggle, Moment comments (public/private, hide from public, like, delete)
-- 6. Chat organization: pin up to 3 chats, mark unread, clear/delete chat, block/unblock users

-- ============================================================================
-- 1. ACCOUNT LIFECYCLE (DORMANT, 1-HOUR REACTIVATION, DELETION QUEUE, PHONE)
-- ============================================================================
alter table public.profiles
  add column if not exists account_status text not null default 'active'
    check (account_status in ('active', 'dormant', 'deletion_requested')),
  add column if not exists dormant_at timestamptz,
  add column if not exists reactivate_at timestamptz,
  add column if not exists deletion_requested_at timestamptz,
  add column if not exists phone_number text default '';

create table if not exists public.account_deletion_requests (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null unique references public.profiles(id) on delete cascade,
  username text not null,
  reason text default '',
  requested_at timestamptz not null default now(),
  status text not null default 'pending' check (status in ('pending', 'completed', 'cancelled'))
);
alter table public.account_deletion_requests enable row level security;

drop policy if exists "deletion_requests_own_select" on public.account_deletion_requests;
create policy "deletion_requests_own_select" on public.account_deletion_requests
  for select to authenticated using (auth.uid() = user_id);

drop policy if exists "deletion_requests_own_insert" on public.account_deletion_requests;
create policy "deletion_requests_own_insert" on public.account_deletion_requests
  for insert to authenticated with check (auth.uid() = user_id);

-- Auto-reactivate helper: flips dormant accounts whose 1-hour timer has elapsed
create or replace function public.spectre_check_account_status()
returns table (
  account_status text,
  dormant_at timestamptz,
  reactivate_at timestamptz,
  deletion_requested_at timestamptz
)
language plpgsql
security definer
set search_path = public
as $$
begin
  if auth.uid() is null then raise exception 'Sign in is required.' using errcode = '42501'; end if;
  update public.profiles p
  set account_status = 'active',
      dormant_at = null,
      reactivate_at = null
  where p.id = auth.uid()
    and p.account_status = 'dormant'
    and p.reactivate_at is not null
    and p.reactivate_at <= now();

  return query
  select p.account_status, p.dormant_at, p.reactivate_at, p.deletion_requested_at
  from public.profiles p
  where p.id = auth.uid();
end;
$$;
revoke all on function public.spectre_check_account_status() from public, anon;
grant execute on function public.spectre_check_account_status() to authenticated;

create or replace function public.spectre_set_account_dormant()
returns boolean
language plpgsql
security definer
set search_path = public
as $$
begin
  if auth.uid() is null then raise exception 'Sign in is required.' using errcode = '42501'; end if;
  update public.profiles
  set account_status = 'dormant',
      dormant_at = now(),
      reactivate_at = null
  where id = auth.uid();
  return true;
end;
$$;
revoke all on function public.spectre_set_account_dormant() from public, anon;
grant execute on function public.spectre_set_account_dormant() to authenticated;

create or replace function public.spectre_request_account_reactivation()
returns timestamptz
language plpgsql
security definer
set search_path = public
as $$
declare target_time timestamptz := now() + interval '1 hour';
begin
  if auth.uid() is null then raise exception 'Sign in is required.' using errcode = '42501'; end if;
  update public.profiles
  set reactivate_at = coalesce(reactivate_at, target_time)
  where id = auth.uid() and account_status = 'dormant'
  returning reactivate_at into target_time;
  return target_time;
end;
$$;
revoke all on function public.spectre_request_account_reactivation() from public, anon;
grant execute on function public.spectre_request_account_reactivation() to authenticated;

create or replace function public.spectre_request_account_deletion(reason_text text default '')
returns boolean
language plpgsql
security definer
set search_path = public
as $$
declare uname text;
begin
  if auth.uid() is null then raise exception 'Sign in is required.' using errcode = '42501'; end if;
  select username into uname from public.profiles where id = auth.uid();
  update public.profiles
  set account_status = 'deletion_requested',
      deletion_requested_at = now()
  where id = auth.uid();

  insert into public.account_deletion_requests (user_id, username, reason, requested_at, status)
  values (auth.uid(), coalesce(uname, 'unknown'), coalesce(reason_text, ''), now(), 'pending')
  on conflict (user_id) do update
    set reason = excluded.reason,
        requested_at = now(),
        status = 'pending';
  return true;
end;
$$;
revoke all on function public.spectre_request_account_deletion(text) from public, anon;
grant execute on function public.spectre_request_account_deletion(text) to authenticated;

-- Username change RPC (enforces lowercase + uniqueness)
create or replace function public.spectre_change_username(new_username text)
returns text
language plpgsql
security definer
set search_path = public
as $$
declare clean text := lower(trim(regexp_replace(coalesce(new_username, ''), '^@', '')));
begin
  if auth.uid() is null then raise exception 'Sign in is required.' using errcode = '42501'; end if;
  if clean !~ '^[a-z0-9][a-z0-9._]{1,22}[a-z0-9]$' or clean like '%..%' or clean like '%._%' or clean like '%_.%' then
    raise exception 'Use 3 to 24 lowercase letters or numbers, with single dots or underscores.' using errcode = '22023';
  end if;
  if exists (select 1 from public.profiles where lower(username) = clean and id <> auth.uid()) then
    raise exception 'Username @% is already taken.', clean using errcode = '23505';
  end if;
  update public.profiles set username = clean where id = auth.uid();
  return clean;
end;
$$;
revoke all on function public.spectre_change_username(text) from public, anon;
grant execute on function public.spectre_change_username(text) to authenticated;

-- ============================================================================
-- 2. BLOCKED USERS & CHAT ORGANIZATION (PIN MAX 3, UNREAD, CLEAR/DELETE)
-- ============================================================================
alter table public.conversation_members
  add column if not exists pinned_at timestamptz,
  add column if not exists marked_unread boolean not null default false,
  add column if not exists cleared_at timestamptz,
  add column if not exists hidden_at timestamptz;

create or replace function public.spectre_toggle_pin_conversation(conv_id uuid)
returns boolean
language plpgsql
security definer
set search_path = public
as $$
declare
  currently_pinned boolean;
  pinned_count integer;
begin
  if auth.uid() is null then raise exception 'Sign in is required.' using errcode = '42501'; end if;
  select (pinned_at is not null) into currently_pinned
  from public.conversation_members
  where conversation_id = conv_id and user_id = auth.uid();

  if currently_pinned is null then
    raise exception 'Conversation not found.' using errcode = 'P0002';
  end if;

  if currently_pinned then
    update public.conversation_members
    set pinned_at = null
    where conversation_id = conv_id and user_id = auth.uid();
    return false;
  else
    select count(*) into pinned_count
    from public.conversation_members
    where user_id = auth.uid() and pinned_at is not null and hidden_at is null;
    if pinned_count >= 3 then
      raise exception 'You can pin up to 3 conversations.' using errcode = '22023';
    end if;
    update public.conversation_members
    set pinned_at = now()
    where conversation_id = conv_id and user_id = auth.uid();
    return true;
  end if;
end;
$$;
revoke all on function public.spectre_toggle_pin_conversation(uuid) from public, anon;
grant execute on function public.spectre_toggle_pin_conversation(uuid) to authenticated;

create or replace function public.spectre_set_conversation_unread(conv_id uuid, is_unread boolean)
returns boolean
language plpgsql
security definer
set search_path = public
as $$
begin
  if auth.uid() is null then raise exception 'Sign in is required.' using errcode = '42501'; end if;
  update public.conversation_members
  set marked_unread = coalesce(is_unread, false)
  where conversation_id = conv_id and user_id = auth.uid();
  return coalesce(is_unread, false);
end;
$$;
revoke all on function public.spectre_set_conversation_unread(uuid, boolean) from public, anon;
grant execute on function public.spectre_set_conversation_unread(uuid, boolean) to authenticated;

create or replace function public.spectre_clear_conversation(conv_id uuid)
returns boolean
language plpgsql
security definer
set search_path = public
as $$
begin
  if auth.uid() is null then raise exception 'Sign in is required.' using errcode = '42501'; end if;
  update public.conversation_members
  set cleared_at = now()
  where conversation_id = conv_id and user_id = auth.uid();
  return true;
end;
$$;
revoke all on function public.spectre_clear_conversation(uuid) from public, anon;
grant execute on function public.spectre_clear_conversation(uuid) to authenticated;

create or replace function public.spectre_delete_conversation_for_me(conv_id uuid)
returns boolean
language plpgsql
security definer
set search_path = public
as $$
begin
  if auth.uid() is null then raise exception 'Sign in is required.' using errcode = '42501'; end if;
  update public.conversation_members
  set cleared_at = now(),
      hidden_at = now(),
      pinned_at = null
  where conversation_id = conv_id and user_id = auth.uid();
  return true;
end;
$$;
revoke all on function public.spectre_delete_conversation_for_me(uuid) from public, anon;
grant execute on function public.spectre_delete_conversation_for_me(uuid) to authenticated;

create or replace function public.spectre_block_user(target_user_id uuid)
returns boolean
language plpgsql
security definer
set search_path = public
as $$
begin
  if auth.uid() is null then raise exception 'Sign in is required.' using errcode = '42501'; end if;
  if target_user_id is null or target_user_id = auth.uid() then
    raise exception 'Invalid user.' using errcode = '22023';
  end if;
  insert into public.blocked_users (blocker_id, blocked_id)
  values (auth.uid(), target_user_id)
  on conflict (blocker_id, blocked_id) do nothing;

  delete from public.friendships
  where (requester_id = auth.uid() and addressee_id = target_user_id)
     or (addressee_id = auth.uid() and requester_id = target_user_id);
  return true;
end;
$$;
revoke all on function public.spectre_block_user(uuid) from public, anon;
grant execute on function public.spectre_block_user(uuid) to authenticated;

create or replace function public.spectre_unblock_user(target_user_id uuid)
returns boolean
language plpgsql
security definer
set search_path = public
as $$
begin
  if auth.uid() is null then raise exception 'Sign in is required.' using errcode = '42501'; end if;
  delete from public.blocked_users
  where blocker_id = auth.uid() and blocked_id = target_user_id;
  return true;
end;
$$;
revoke all on function public.spectre_unblock_user(uuid) from public, anon;
grant execute on function public.spectre_unblock_user(uuid) to authenticated;

create or replace function public.spectre_list_blocked_users()
returns table (id uuid, username text, display_name text, avatar_url text)
language sql
security definer
stable
set search_path = public
as $$
  select p.id, p.username, p.display_name, coalesce(p.avatar_url, '')
  from public.blocked_users b
  join public.profiles p on p.id = b.blocked_id
  where b.blocker_id = auth.uid()
  order by b.created_at desc;
$$;
revoke all on function public.spectre_list_blocked_users() from public, anon;
grant execute on function public.spectre_list_blocked_users() to authenticated;

-- Update profile search to hide dormant, deletion_requested, and blocked users
drop function if exists public.spectre_search_profiles(text);
create function public.spectre_search_profiles(search_term text)
returns table (
  id uuid, username text, display_name text, about text, avatar_url text, connection_state text
)
language sql
security definer
stable
set search_path = public
as $$
  select
    p.id, p.username, p.display_name, coalesce(p.about, ''), coalesce(p.avatar_url, ''),
    coalesce((
      select case
        when f.status = 'accepted' then 'connected'
        when f.status = 'pending' and f.requester_id = auth.uid() then 'outgoing'
        when f.status = 'pending' and f.addressee_id = auth.uid() then 'incoming'
        else 'none'
      end
      from public.friendships f
      where (f.requester_id = auth.uid() and f.addressee_id = p.id)
         or (f.addressee_id = auth.uid() and f.requester_id = p.id)
      limit 1
    ), 'none') as connection_state
  from public.profiles p
  where auth.uid() is not null
    and p.id <> auth.uid()
    and p.account_status = 'active'
    and not exists (
      select 1 from public.blocked_users b
      where (b.blocker_id = auth.uid() and b.blocked_id = p.id)
         or (b.blocker_id = p.id and b.blocked_id = auth.uid())
    )
    and (
      lower(p.username) like '%' || lower(trim(regexp_replace(coalesce(search_term, ''), '^@', ''))) || '%'
      or lower(p.display_name) like '%' || lower(trim(coalesce(search_term, ''))) || '%'
    )
  order by (lower(p.username) = lower(trim(regexp_replace(coalesce(search_term, ''), '^@', '')))) desc, p.username
  limit 25;
$$;
revoke all on function public.spectre_search_profiles(text) from public, anon;
grant execute on function public.spectre_search_profiles(text) to authenticated;

-- ============================================================================
-- 3. MESSAGES: GHOST MODE, DELETE FOR ME / EVERYONE (7 DAYS), SCHEDULED
-- ============================================================================
alter table public.messages
  add column if not exists deleted_for_users uuid[] not null default '{}'::uuid[],
  add column if not exists deleted_for_everyone boolean not null default false,
  add column if not exists deleted_at timestamptz,
  add column if not exists scheduled_for timestamptz,
  add column if not exists ghost_consumed_by uuid[] not null default '{}'::uuid[];

-- Update messages SELECT policy to respect deleted_for_users, cleared_at, and scheduled_for
drop policy if exists "messages_member_select" on public.messages;
create policy "messages_member_select" on public.messages
  for select to authenticated
  using (
    public.is_conversation_member(conversation_id)
    and not (auth.uid() = any(deleted_for_users))
    and (scheduled_for is null or scheduled_for <= now() or sender_id = auth.uid())
    and not exists (
      select 1 from public.conversation_members cm
      where cm.conversation_id = messages.conversation_id
        and cm.user_id = auth.uid()
        and cm.cleared_at is not null
        and messages.created_at <= cm.cleared_at
    )
  );

-- Unhide conversation automatically when a new message is sent
create or replace function public.spectre_unhide_on_new_message()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
begin
  update public.conversation_members
  set hidden_at = null
  where conversation_id = new.conversation_id;
  update public.conversations
  set updated_at = now()
  where id = new.conversation_id;
  return new;
end;
$$;
drop trigger if exists messages_unhide_conversation on public.messages;
create trigger messages_unhide_conversation
after insert on public.messages
for each row execute function public.spectre_unhide_on_new_message();

create or replace function public.spectre_delete_messages_for_me(message_ids uuid[])
returns integer
language plpgsql
security definer
set search_path = public
as $$
declare changed integer;
begin
  if auth.uid() is null then raise exception 'Sign in is required.' using errcode = '42501'; end if;
  update public.messages m
  set deleted_for_users = case
    when auth.uid() = any(m.deleted_for_users) then m.deleted_for_users
    else array_append(m.deleted_for_users, auth.uid())
  end
  where m.id = any(message_ids)
    and public.is_conversation_member(m.conversation_id);
  get diagnostics changed = row_count;
  return changed;
end;
$$;
revoke all on function public.spectre_delete_messages_for_me(uuid[]) from public, anon;
grant execute on function public.spectre_delete_messages_for_me(uuid[]) to authenticated;

create or replace function public.spectre_delete_message_for_everyone(target_message_id uuid)
returns text
language plpgsql
security definer
set search_path = public
as $$
declare
  msg public.messages;
  media_path text := '';
begin
  if auth.uid() is null then raise exception 'Sign in is required.' using errcode = '42501'; end if;
  select * into msg from public.messages where id = target_message_id;
  if not found then raise exception 'Message not found.' using errcode = 'P0002'; end if;
  if msg.sender_id <> auth.uid() then
    raise exception 'You can only delete your own messages for everyone.' using errcode = '42501';
  end if;
  if msg.created_at < now() - interval '7 days' then
    raise exception 'Messages can only be deleted for everyone within 7 days of sending.' using errcode = '42501';
  end if;

  select storage_path into media_path from public.message_media where message_id = target_message_id limit 1;
  update public.message_media set remote_available = false where message_id = target_message_id;
  update public.messages
  set deleted_for_everyone = true,
      deleted_at = now(),
      body = 'This message was deleted'
  where id = target_message_id;
  return coalesce(media_path, '');
end;
$$;
revoke all on function public.spectre_delete_message_for_everyone(uuid) from public, anon;
grant execute on function public.spectre_delete_message_for_everyone(uuid) to authenticated;

-- Ghost Mode consume RPC: marks ghost media viewed/opened and removes cloud availability
create or replace function public.spectre_consume_ghost_message(target_message_id uuid)
returns text
language plpgsql
security definer
set search_path = public
as $$
declare
  media_path text := '';
begin
  if auth.uid() is null then raise exception 'Sign in is required.' using errcode = '42501'; end if;
  update public.messages m
  set ghost_consumed_by = case
    when auth.uid() = any(m.ghost_consumed_by) then m.ghost_consumed_by
    else array_append(m.ghost_consumed_by, auth.uid())
  end
  where m.id = target_message_id
    and m.view_once = true
    and public.is_conversation_member(m.conversation_id);

  update public.message_media mm
  set downloaded_by = case when auth.uid() = any(mm.downloaded_by) then mm.downloaded_by else array_append(mm.downloaded_by, auth.uid()) end,
      remote_available = false
  where mm.message_id = target_message_id
  returning mm.storage_path into media_path;

  return coalesce(media_path, '');
end;
$$;
revoke all on function public.spectre_consume_ghost_message(uuid) from public, anon;
grant execute on function public.spectre_consume_ghost_message(uuid) to authenticated;

-- Update conversation list RPC with pin, unread, hidden, dormant peer handling
drop function if exists public.spectre_list_conversations();
create function public.spectre_list_conversations()
returns table (
  id uuid, title text, is_group boolean, is_private_mode boolean,
  default_expiry_seconds integer, last_message text, updated_at timestamptz,
  peer_id uuid, peer_avatar_url text, peer_show_activity boolean, peer_last_seen_at timestamptz,
  is_pinned boolean, marked_unread boolean, peer_unavailable boolean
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
         coalesce(peer.account_status <> 'active', false) as peer_unavailable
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
-- 4. MOMENTS: REPLIES, COMMENTS (PUBLIC/PRIVATE/HIDE/LIKE/DELETE), SCHEDULED
-- ============================================================================
alter table public.statuses
  add column if not exists allow_replies boolean not null default true,
  add column if not exists allow_comments boolean not null default true,
  add column if not exists comments_visibility text not null default 'public'
    check (comments_visibility in ('public', 'private')),
  add column if not exists scheduled_for timestamptz;

create table if not exists public.status_comments (
  id uuid primary key default gen_random_uuid(),
  status_id uuid not null references public.statuses(id) on delete cascade,
  author_id uuid not null references public.profiles(id) on delete cascade,
  body text not null check (char_length(trim(body)) between 1 and 500),
  is_hidden_from_public boolean not null default false,
  created_at timestamptz not null default now()
);
alter table public.status_comments enable row level security;

create table if not exists public.status_comment_likes (
  comment_id uuid not null references public.status_comments(id) on delete cascade,
  user_id uuid not null references public.profiles(id) on delete cascade,
  created_at timestamptz not null default now(),
  primary key (comment_id, user_id)
);
alter table public.status_comment_likes enable row level security;

-- Update spectre_can_view_moment to enforce scheduled_for and active account_status
create or replace function public.spectre_can_view_moment(moment_id uuid)
returns boolean
language sql
security definer
stable
set search_path = public
as $$
  select exists (
    select 1 from public.statuses s
    join public.profiles p on p.id = s.user_id
    where s.id = moment_id
      and s.expires_at > now()
      and (s.user_id = auth.uid() or (
        p.account_status = 'active'
        and (s.scheduled_for is null or s.scheduled_for <= now())
        and not exists (
          select 1 from public.blocked_users b
          where (b.blocker_id = auth.uid() and b.blocked_id = s.user_id)
             or (b.blocker_id = s.user_id and b.blocked_id = auth.uid())
        )
        and (s.visibility = 'everyone'
          or (s.visibility = 'friends' and exists (
            select 1 from public.friendships f
            where f.status = 'accepted'
              and ((f.requester_id = auth.uid() and f.addressee_id = s.user_id)
                or (f.addressee_id = auth.uid() and f.requester_id = s.user_id))
          )))
      ))
  );
$$;
revoke all on function public.spectre_can_view_moment(uuid) from public, anon;
grant execute on function public.spectre_can_view_moment(uuid) to authenticated;

create or replace function public.spectre_list_moment_comments(moment_id uuid)
returns table (
  id uuid, status_id uuid, author_id uuid, author_username text, author_display_name text,
  author_avatar_url text, body text, is_hidden_from_public boolean,
  like_count bigint, liked_by_me boolean, created_at timestamptz
)
language sql
security definer
stable
set search_path = public
as $$
  select c.id, c.status_id, c.author_id, p.username, p.display_name, coalesce(p.avatar_url, ''),
         c.body, c.is_hidden_from_public,
         (select count(*) from public.status_comment_likes cl where cl.comment_id = c.id),
         exists (select 1 from public.status_comment_likes cl where cl.comment_id = c.id and cl.user_id = auth.uid()),
         c.created_at
  from public.status_comments c
  join public.statuses s on s.id = c.status_id
  join public.profiles p on p.id = c.author_id
  where auth.uid() is not null
    and public.spectre_can_view_moment(moment_id)
    and c.status_id = moment_id
    and (
      s.user_id = auth.uid()
      or c.author_id = auth.uid()
      or (s.comments_visibility = 'public' and not c.is_hidden_from_public)
    )
  order by c.created_at asc
  limit 200;
$$;
revoke all on function public.spectre_list_moment_comments(uuid) from public, anon;
grant execute on function public.spectre_list_moment_comments(uuid) to authenticated;

create or replace function public.spectre_add_moment_comment(moment_id uuid, comment_body text)
returns uuid
language plpgsql
security definer
set search_path = public
as $$
declare
  allowed boolean;
  new_id uuid;
begin
  if auth.uid() is null then raise exception 'Sign in is required.' using errcode = '42501'; end if;
  if not public.spectre_can_view_moment(moment_id) then
    raise exception 'This Moment is not available.' using errcode = '42501';
  end if;
  select allow_comments into allowed from public.statuses where id = moment_id;
  if not coalesce(allowed, true) then
    raise exception 'Comments are turned off for this Moment.' using errcode = '42501';
  end if;
  insert into public.status_comments (status_id, author_id, body)
  values (moment_id, auth.uid(), trim(comment_body))
  returning id into new_id;
  return new_id;
end;
$$;
revoke all on function public.spectre_add_moment_comment(uuid, text) from public, anon;
grant execute on function public.spectre_add_moment_comment(uuid, text) to authenticated;

create or replace function public.spectre_toggle_comment_hidden(target_comment_id uuid)
returns boolean
language plpgsql
security definer
set search_path = public
as $$
declare next_state boolean;
begin
  if auth.uid() is null then raise exception 'Sign in is required.' using errcode = '42501'; end if;
  update public.status_comments c
  set is_hidden_from_public = not c.is_hidden_from_public
  from public.statuses s
  where c.id = target_comment_id
    and s.id = c.status_id
    and s.user_id = auth.uid()
  returning c.is_hidden_from_public into next_state;
  if next_state is null then raise exception 'Only the Moment author can hide comments.' using errcode = '42501'; end if;
  return next_state;
end;
$$;
revoke all on function public.spectre_toggle_comment_hidden(uuid) from public, anon;
grant execute on function public.spectre_toggle_comment_hidden(uuid) to authenticated;

create or replace function public.spectre_toggle_comment_like(target_comment_id uuid)
returns boolean
language plpgsql
security definer
set search_path = public
as $$
begin
  if auth.uid() is null then raise exception 'Sign in is required.' using errcode = '42501'; end if;
  if exists (select 1 from public.status_comment_likes where comment_id = target_comment_id and user_id = auth.uid()) then
    delete from public.status_comment_likes where comment_id = target_comment_id and user_id = auth.uid();
    return false;
  end if;
  insert into public.status_comment_likes (comment_id, user_id) values (target_comment_id, auth.uid()) on conflict do nothing;
  return true;
end;
$$;
revoke all on function public.spectre_toggle_comment_like(uuid) from public, anon;
grant execute on function public.spectre_toggle_comment_like(uuid) to authenticated;

create or replace function public.spectre_delete_moment_comment(target_comment_id uuid)
returns boolean
language plpgsql
security definer
set search_path = public
as $$
declare deleted_count integer;
begin
  if auth.uid() is null then raise exception 'Sign in is required.' using errcode = '42501'; end if;
  delete from public.status_comments c
  using public.statuses s
  where c.id = target_comment_id
    and s.id = c.status_id
    and (c.author_id = auth.uid() or s.user_id = auth.uid());
  get diagnostics deleted_count = row_count;
  return deleted_count > 0;
end;
$$;
revoke all on function public.spectre_delete_moment_comment(uuid) from public, anon;
grant execute on function public.spectre_delete_moment_comment(uuid) to authenticated;

-- Extend spectre_list_moments with replies/comments/schedule fields
drop function if exists public.spectre_list_moments();
create function public.spectre_list_moments()
returns table (
  id uuid, user_id uuid, media_type text, content_text text, media_url text, visibility text,
  expires_at timestamptz, author_username text, author_display_name text, author_avatar_url text,
  like_count bigint, view_count bigint, liked_by_me boolean, viewed_by_me boolean,
  allow_download boolean, allow_reshare boolean,
  allow_replies boolean, allow_comments boolean, comments_visibility text,
  scheduled_for timestamptz, comment_count bigint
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
            and (s.user_id = auth.uid() or c.author_id = auth.uid() or (s.comments_visibility = 'public' and not c.is_hidden_from_public)))
  from public.statuses s
  join public.profiles p on p.id = s.user_id
  where auth.uid() is not null and public.spectre_can_view_moment(s.id)
  order by coalesce(s.scheduled_for, s.created_at) desc
  limit 100;
$$;
revoke all on function public.spectre_list_moments() from public, anon;
grant execute on function public.spectre_list_moments() to authenticated;

-- Cleanup expired moments & expired messages (called opportunistically)
create or replace function public.spectre_cleanup_expired()
returns integer
language plpgsql
security definer
set search_path = public
as $$
declare removed integer := 0;
begin
  delete from public.statuses where expires_at <= now();
  get diagnostics removed = row_count;
  delete from public.messages where expires_at is not null and expires_at <= now();
  return removed;
end;
$$;
revoke all on function public.spectre_cleanup_expired() from public, anon;
grant execute on function public.spectre_cleanup_expired() to authenticated;
