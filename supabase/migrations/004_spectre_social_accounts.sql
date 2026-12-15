-- Spectre Social account lifecycle, profile photos, safe profile discovery and chat.
-- Run after 002_spectre_social_schema.sql and 003_private_profiles.sql.

-- Keep all usernames canonical and Instagram-style. The case-insensitive unique
-- index from migration 002 remains the final race-safe uniqueness authority.
create or replace function public.normalize_spectre_username()
returns trigger
language plpgsql
set search_path = public
as $$
begin
  new.username := lower(trim(both from coalesce(new.username, '')));
  if char_length(new.username) < 3
     or char_length(new.username) > 24
     or new.username !~ '^[a-z0-9][a-z0-9._]*[a-z0-9]$'
     or new.username ~ '[._]{2}' then
    raise exception 'Use 3–24 lowercase letters or numbers, with single dots or underscores between them.'
      using errcode = '23514';
  end if;
  return new;
end;
$$;

drop trigger if exists profiles_normalize_spectre_username on public.profiles;
create trigger profiles_normalize_spectre_username
before insert or update of username on public.profiles
for each row execute function public.normalize_spectre_username();

-- Auth signup and profile claim are one database transaction. A username race
-- fails the Auth signup itself instead of leaving an orphaned account.
create or replace function public.create_spectre_profile_for_auth_user()
returns trigger
language plpgsql
security definer
set search_path = public, auth
as $$
declare
  chosen_username text;
  chosen_name text;
begin
  chosen_username := lower(trim(both from coalesce(new.raw_user_meta_data->>'username', '')));
  if chosen_username = '' then
    chosen_username := 'spectre_' || left(replace(new.id::text, '-', ''), 12);
  end if;
  chosen_name := trim(coalesce(new.raw_user_meta_data->>'display_name', ''));
  if chosen_name = '' then
    chosen_name := chosen_username;
  end if;

  insert into public.profiles (id, username, display_name, avatar_url)
  values (new.id, chosen_username, chosen_name, '')
  on conflict (id) do update
    set username = excluded.username,
        display_name = excluded.display_name,
        updated_at = now();
  return new;
end;
$$;

drop trigger if exists on_auth_user_created_spectre_profile on auth.users;
create trigger on_auth_user_created_spectre_profile
after insert on auth.users
for each row execute function public.create_spectre_profile_for_auth_user();

-- Read-only public identity surface. Email and account preferences stay private.
create or replace view public.spectre_public_profiles as
  select id, username, display_name, about, avatar_url
  from public.profiles;
grant select on public.spectre_public_profiles to authenticated;

create or replace function public.spectre_search_profiles(search_term text)
returns table (id uuid, username text, display_name text, about text, avatar_url text)
language sql
security definer
stable
set search_path = public
as $$
  select p.id, p.username, p.display_name, coalesce(p.about, ''), coalesce(p.avatar_url, '')
  from public.profiles p
  where auth.uid() is not null
    and p.id <> auth.uid()
    and char_length(trim(coalesce(search_term, ''))) between 1 and 24
    and position(lower(trim(both '@' from trim(search_term))) in lower(p.username)) > 0
  order by p.username
  limit 20;
$$;
revoke all on function public.spectre_search_profiles(text) from public, anon;
grant execute on function public.spectre_search_profiles(text) to authenticated;

create or replace function public.spectre_username_available(candidate text)
returns boolean
language sql
security definer
stable
set search_path = public
as $$
  select char_length(lower(trim(coalesce(candidate, '')))) between 3 and 24
    and lower(trim(candidate)) ~ '^[a-z0-9][a-z0-9._]*[a-z0-9]$'
    and lower(trim(candidate)) !~ '[._]{2}'
    and not exists (select 1 from public.profiles p where lower(p.username) = lower(trim(candidate)));
$$;
revoke all on function public.spectre_username_available(text) from public;
grant execute on function public.spectre_username_available(text) to anon, authenticated;

create or replace function public.spectre_list_moments()
returns table (
  id uuid, user_id uuid, media_type text, content_text text, media_url text, visibility text,
  expires_at timestamptz, author_username text, author_display_name text, author_avatar_url text
)
language sql
security definer
stable
set search_path = public
as $$
  select s.id, s.user_id, s.media_type, coalesce(s.content_text, ''), coalesce(s.media_url, ''), s.visibility, s.expires_at,
         p.username, p.display_name, coalesce(p.avatar_url, '')
  from public.statuses s
  join public.profiles p on p.id = s.user_id
  where auth.uid() is not null
    and s.expires_at > now()
    and (
      s.user_id = auth.uid()
      or s.visibility = 'everyone'
      or (s.visibility = 'friends' and exists (
        select 1 from public.friendships f
        where f.status = 'accepted'
          and ((f.requester_id = auth.uid() and f.addressee_id = s.user_id)
            or (f.addressee_id = auth.uid() and f.requester_id = s.user_id))
      ))
    )
  order by s.created_at desc
  limit 100;
$$;
revoke all on function public.spectre_list_moments() from public, anon;
grant execute on function public.spectre_list_moments() to authenticated;

-- Atomic direct conversation creation prevents partially-created chats and
-- prevents clients from adding arbitrary third parties to an existing thread.
create or replace function public.spectre_create_direct_conversation(peer_id uuid, private_mode boolean default false)
returns setof public.conversations
language plpgsql
security definer
set search_path = public
as $$
declare
  caller_id uuid := auth.uid();
  created public.conversations;
begin
  if caller_id is null then
    raise exception 'Sign in is required.' using errcode = '42501';
  end if;
  if peer_id is null or peer_id = caller_id then
    raise exception 'Choose another Spectre user to start a conversation.' using errcode = '22023';
  end if;
  if not exists (select 1 from public.profiles where id = peer_id) then
    raise exception 'That Spectre ID could not be found.' using errcode = 'P0002';
  end if;

  insert into public.conversations (is_group, title, is_private_mode, default_expiry_seconds, created_by)
  values (false, '', coalesce(private_mode, false),
          case when coalesce(private_mode, false) then 3600 else null end, caller_id)
  returning * into created;

  insert into public.conversation_members (conversation_id, user_id, role)
  values (created.id, caller_id, 'owner'), (created.id, peer_id, 'member');

  return next created;
end;
$$;
revoke all on function public.spectre_create_direct_conversation(uuid, boolean) from public, anon;
grant execute on function public.spectre_create_direct_conversation(uuid, boolean) to authenticated;

create or replace function public.spectre_list_conversations()
returns table (
  id uuid, title text, is_group boolean, is_private_mode boolean,
  default_expiry_seconds integer, last_message text, updated_at timestamptz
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
         c.updated_at
  from public.conversations c
  join public.conversation_members mine on mine.conversation_id = c.id and mine.user_id = auth.uid()
  left join public.conversation_members other_member
    on other_member.conversation_id = c.id and other_member.user_id <> auth.uid()
  left join public.profiles peer on peer.id = other_member.user_id
  where auth.uid() is not null
  order by c.updated_at desc
  limit 100;
$$;
revoke all on function public.spectre_list_conversations() from public, anon;
grant execute on function public.spectre_list_conversations() to authenticated;

create or replace function public.touch_spectre_conversation_on_message()
returns trigger language plpgsql set search_path = public as $$
begin
  update public.conversations set updated_at = now() where id = new.conversation_id;
  return new;
end;
$$;
drop trigger if exists messages_touch_conversation on public.messages;
create trigger messages_touch_conversation after insert on public.messages
for each row execute function public.touch_spectre_conversation_on_message();

drop policy if exists "conv_members_insert" on public.conversation_members;
create policy "conv_members_insert" on public.conversation_members
  for insert to authenticated with check (auth.uid() = user_id);

-- Public profile photos are served from a dedicated bucket; writes are limited
-- to the authenticated user's own uid folder.
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('spectre-avatars', 'spectre-avatars', true, 5242880, array['image/jpeg', 'image/png', 'image/webp'])
on conflict (id) do update
  set public = excluded.public,
      file_size_limit = excluded.file_size_limit,
      allowed_mime_types = excluded.allowed_mime_types;

drop policy if exists "spectre_avatar_public_read" on storage.objects;
create policy "spectre_avatar_public_read" on storage.objects
  for select to public using (bucket_id = 'spectre-avatars');
drop policy if exists "spectre_avatar_own_insert" on storage.objects;
create policy "spectre_avatar_own_insert" on storage.objects
  for insert to authenticated with check (
    bucket_id = 'spectre-avatars' and (storage.foldername(name))[1] = auth.uid()::text
  );
drop policy if exists "spectre_avatar_own_update" on storage.objects;
create policy "spectre_avatar_own_update" on storage.objects
  for update to authenticated using (
    bucket_id = 'spectre-avatars' and (storage.foldername(name))[1] = auth.uid()::text
  ) with check (
    bucket_id = 'spectre-avatars' and (storage.foldername(name))[1] = auth.uid()::text
  );

-- Moments media stays private. Object reads follow the Moment's own visibility.
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('spectre-moments', 'spectre-moments', false, 10485760, array['image/jpeg', 'image/png', 'image/webp'])
on conflict (id) do update
  set public = false,
      file_size_limit = excluded.file_size_limit,
      allowed_mime_types = excluded.allowed_mime_types;

drop policy if exists "spectre_moment_media_read" on storage.objects;
create policy "spectre_moment_media_read" on storage.objects
  for select to authenticated using (
    bucket_id = 'spectre-moments' and exists (
      select 1 from public.statuses s
      where s.media_url = storage.objects.name and s.expires_at > now()
        and (
          s.user_id = auth.uid()
          or s.visibility = 'everyone'
          or (s.visibility = 'friends' and exists (
            select 1 from public.friendships f
            where f.status = 'accepted'
              and ((f.requester_id = auth.uid() and f.addressee_id = s.user_id)
                or (f.addressee_id = auth.uid() and f.requester_id = s.user_id))
          ))
        )
    )
  );
drop policy if exists "spectre_moment_media_own_insert" on storage.objects;
create policy "spectre_moment_media_own_insert" on storage.objects
  for insert to authenticated with check (
    bucket_id = 'spectre-moments' and (storage.foldername(name))[1] = auth.uid()::text
  );
drop policy if exists "spectre_moment_media_own_delete" on storage.objects;
create policy "spectre_moment_media_own_delete" on storage.objects
  for delete to authenticated using (
    bucket_id = 'spectre-moments' and (storage.foldername(name))[1] = auth.uid()::text
  );
