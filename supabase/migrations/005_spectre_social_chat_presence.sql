-- Message attachments, local-download acknowledgement, safe edits/replies,
-- Moment deletion, and opt-in online/last-seen visibility.

alter table public.profiles
  add column if not exists show_activity boolean not null default true,
  add column if not exists last_seen_at timestamptz not null default now();

alter table public.messages
  add column if not exists edited_at timestamptz;

alter table public.message_media
  add column if not exists remote_available boolean not null default true,
  add column if not exists downloaded_by uuid[] not null default '{}'::uuid[];

-- Only the author can edit a message, and the server enforces the 30-minute window.
drop policy if exists "messages_member_update" on public.messages;
drop policy if exists "messages_sender_edit_30m" on public.messages;
create policy "messages_sender_edit_30m" on public.messages
  for update to authenticated
  using (
    auth.uid() = sender_id
    and public.is_conversation_member(conversation_id)
    and created_at >= now() - interval '30 minutes'
  )
  with check (
    auth.uid() = sender_id
    and public.is_conversation_member(conversation_id)
    and created_at >= now() - interval '30 minutes'
  );

drop policy if exists "messages_sender_delete" on public.messages;
create policy "messages_sender_delete" on public.messages
  for delete to authenticated
  using (auth.uid() = sender_id and public.is_conversation_member(conversation_id));

-- Enforce the edit window and ensure a sender can change only the message body.
create or replace function public.enforce_spectre_message_edit_window()
returns trigger
language plpgsql
set search_path = public
as $$
begin
  -- Trusted server-side maintenance can still update rows.
  if auth.uid() is null then return new; end if;
  if auth.uid() <> old.sender_id or old.created_at < now() - interval '30 minutes' then
    raise exception 'Messages can only be edited by their sender during the first 30 minutes.'
      using errcode = '42501';
  end if;
  if (to_jsonb(new) - 'body' - 'edited_at') is distinct from (to_jsonb(old) - 'body' - 'edited_at') then
    raise exception 'Only the message text can be edited.' using errcode = '42501';
  end if;
  new.edited_at := now();
  return new;
end;
$$;
drop trigger if exists messages_enforce_spectre_edit_window on public.messages;
create trigger messages_enforce_spectre_edit_window
before update on public.messages
for each row execute function public.enforce_spectre_message_edit_window();

-- Private file relay. Recipients download to their own device; successful
-- recipient downloads remove the remote object and leave a small chat record.
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values (
  'spectre-chat', 'spectre-chat', false, 26214400,
  array[
    'image/jpeg','image/png','image/webp','image/gif',
    'audio/aac','audio/mp4','audio/mpeg','audio/ogg','audio/opus','audio/wav','audio/webm',
    'video/mp4','video/ogg','video/quicktime','video/webm',
    'application/pdf','text/plain','text/markdown','text/csv','application/rtf',
    'application/zip','application/x-7z-compressed','application/x-rar-compressed',
    'application/msword','application/vnd.ms-excel','application/vnd.ms-powerpoint',
    'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
    'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
    'application/vnd.openxmlformats-officedocument.presentationml.presentation',
    'application/vnd.oasis.opendocument.text','application/vnd.oasis.opendocument.spreadsheet',
    'application/vnd.oasis.opendocument.presentation','application/octet-stream'
  ]
)
on conflict (id) do update
  set public = false,
      file_size_limit = excluded.file_size_limit,
      allowed_mime_types = excluded.allowed_mime_types;

drop policy if exists "spectre_chat_member_insert" on storage.objects;
create policy "spectre_chat_member_insert" on storage.objects
  for insert to authenticated with check (
    bucket_id = 'spectre-chat'
    and exists (
      select 1 from public.conversation_members cm
      where cm.conversation_id::text = (storage.foldername(name))[1]
        and cm.user_id = auth.uid()
    )
  );

drop policy if exists "spectre_chat_member_read" on storage.objects;
create policy "spectre_chat_member_read" on storage.objects
  for select to authenticated using (
    bucket_id = 'spectre-chat'
    and exists (
      select 1 from public.conversation_members cm
      where cm.conversation_id::text = (storage.foldername(name))[1]
        and cm.user_id = auth.uid()
    )
  );

drop policy if exists "spectre_chat_recipient_delete" on storage.objects;
create policy "spectre_chat_recipient_delete" on storage.objects
  for delete to authenticated using (
    bucket_id = 'spectre-chat'
    and exists (
      select 1
      from public.message_media mm
      join public.messages m on m.id = mm.message_id
      join public.conversation_members cm on cm.conversation_id = m.conversation_id
      where mm.storage_path = storage.objects.name
        and cm.user_id = auth.uid()
        and (m.sender_id = auth.uid() or auth.uid() = any(mm.downloaded_by))
    )
  );

create or replace function public.spectre_update_presence(show_activity boolean default null)
returns boolean
language plpgsql
security definer
set search_path = public
as $$
declare visible boolean;
begin
  if auth.uid() is null then raise exception 'Sign in is required.' using errcode = '42501'; end if;
  update public.profiles p
  set show_activity = coalesce(spectre_update_presence.show_activity, p.show_activity),
      last_seen_at = now()
  where p.id = auth.uid()
  returning p.show_activity into visible;
  return coalesce(visible, true);
end;
$$;
revoke all on function public.spectre_update_presence(boolean) from public, anon;
grant execute on function public.spectre_update_presence(boolean) to authenticated;

create or replace function public.spectre_get_presence(peer_id uuid)
returns table (is_online boolean, last_seen_at timestamptz, is_hidden boolean)
language sql
security definer
stable
set search_path = public
as $$
  select
    case when p.show_activity then p.last_seen_at >= now() - interval '90 seconds' else false end,
    case when p.show_activity then p.last_seen_at else null end,
    not p.show_activity
  from public.profiles p
  where auth.uid() is not null and p.id = peer_id;
$$;
revoke all on function public.spectre_get_presence(uuid) from public, anon;
grant execute on function public.spectre_get_presence(uuid) to authenticated;

create or replace function public.spectre_ack_attachment_download(message_id uuid)
returns boolean
language plpgsql
security definer
set search_path = public
as $$
declare changed integer;
begin
  if auth.uid() is null then raise exception 'Sign in is required.' using errcode = '42501'; end if;
  update public.message_media mm
  set downloaded_by = case when auth.uid() = any(mm.downloaded_by) then mm.downloaded_by else array_append(mm.downloaded_by, auth.uid()) end,
      remote_available = false
  where mm.message_id = spectre_ack_attachment_download.message_id
    and exists (
      select 1 from public.messages m
      where m.id = mm.message_id
        and m.sender_id <> auth.uid()
        and public.is_conversation_member(m.conversation_id)
    );
  get diagnostics changed = row_count;
  return changed > 0;
end;
$$;
revoke all on function public.spectre_ack_attachment_download(uuid) from public, anon;
grant execute on function public.spectre_ack_attachment_download(uuid) to authenticated;

-- Show only public username/display-name/avatar fields and presence state in
-- the conversation list. The existing profile RLS continues to hide email/settings.
drop function if exists public.spectre_list_conversations();
create function public.spectre_list_conversations()
returns table (
  id uuid, title text, is_group boolean, is_private_mode boolean,
  default_expiry_seconds integer, last_message text, updated_at timestamptz,
  peer_id uuid, peer_avatar_url text, peer_show_activity boolean, peer_last_seen_at timestamptz
)
language sql
security definer
stable
set search_path = public
as $$
  select c.id,
         case when c.is_group then coalesce(nullif(c.title, ''), 'Group conversation')
              else coalesce('@' || peer.username, nullif(c.title, ''), 'Conversation') end,
         c.is_group, c.is_private_mode, c.default_expiry_seconds,
         coalesce((select m.body from public.messages m
                   where m.conversation_id = c.id and (m.expires_at is null or m.expires_at > now())
                   order by m.created_at desc limit 1), ''),
         c.updated_at, peer.id, coalesce(peer.avatar_url, ''), coalesce(peer.show_activity, false),
         case when peer.show_activity then peer.last_seen_at else null end
  from public.conversations c
  join public.conversation_members mine on mine.conversation_id = c.id and mine.user_id = auth.uid()
  left join lateral (
    select p.id, p.username, p.avatar_url, p.show_activity, p.last_seen_at
    from public.conversation_members other_member
    join public.profiles p on p.id = other_member.user_id
    where other_member.conversation_id = c.id and other_member.user_id <> auth.uid()
    order by other_member.joined_at limit 1
  ) peer on true
  where auth.uid() is not null
  order by c.updated_at desc
  limit 100;
$$;
revoke all on function public.spectre_list_conversations() from public, anon;
grant execute on function public.spectre_list_conversations() to authenticated;

-- Return an existing direct thread when one already exists, so tapping a
-- search result repeatedly does not create duplicate chats. The advisory lock
-- closes the race when both participants start a thread at the same time.
create or replace function public.spectre_create_direct_conversation(peer_id uuid, private_mode boolean default false)
returns setof public.conversations
language plpgsql
security definer
set search_path = public
as $$
declare
  caller_id uuid := auth.uid();
  existing public.conversations;
  created public.conversations;
begin
  if caller_id is null then
    raise exception 'Sign in is required.' using errcode = '42501';
  end if;
  if peer_id is null or peer_id = caller_id then
    raise exception 'Choose another Spectre user to start a conversation.' using errcode = '22023';
  end if;
  if not exists (select 1 from public.profiles p where p.id = peer_id) then
    raise exception 'That Spectre ID could not be found.' using errcode = 'P0002';
  end if;

  perform pg_advisory_xact_lock(hashtextextended(
    least(caller_id::text, peer_id::text) || ':' || greatest(caller_id::text, peer_id::text) || ':' || coalesce(private_mode, false)::text,
    0
  ));

  select c.* into existing
  from public.conversations c
  where not c.is_group
    and c.is_private_mode = coalesce(spectre_create_direct_conversation.private_mode, false)
    and exists (select 1 from public.conversation_members m where m.conversation_id = c.id and m.user_id = caller_id)
    and exists (select 1 from public.conversation_members m where m.conversation_id = c.id and m.user_id = peer_id)
    and (select count(*) from public.conversation_members m where m.conversation_id = c.id) = 2
  order by c.created_at
  limit 1;
  if found then
    return next existing;
    return;
  end if;

  insert into public.conversations (is_group, title, is_private_mode, default_expiry_seconds, created_by)
  values (false, '', coalesce(private_mode, false), case when coalesce(private_mode, false) then 3600 else null end, caller_id)
  returning * into created;
  insert into public.conversation_members (conversation_id, user_id, role)
  values (created.id, caller_id, 'owner'), (created.id, peer_id, 'member');
  return next created;
end;
$$;
revoke all on function public.spectre_create_direct_conversation(uuid, boolean) from public, anon;
grant execute on function public.spectre_create_direct_conversation(uuid, boolean) to authenticated;
