-- Spectre Social connection requests and a private connections directory.
-- Accepted requests are mutual connections and control the existing "friends"
-- Moments audience.

create or replace function public.spectre_connection_state(peer_id uuid)
returns text
language sql
security definer
stable
set search_path = public
as $$
  select case
    when auth.uid() is null or peer_id is null then 'none'
    when exists (
      select 1 from public.friendships f where f.status = 'accepted'
        and ((f.requester_id = auth.uid() and f.addressee_id = peer_id)
          or (f.addressee_id = auth.uid() and f.requester_id = peer_id))
    ) then 'connected'
    when exists (select 1 from public.friendships f where f.requester_id = auth.uid() and f.addressee_id = peer_id and f.status = 'pending') then 'outgoing'
    when exists (select 1 from public.friendships f where f.addressee_id = auth.uid() and f.requester_id = peer_id and f.status = 'pending') then 'incoming'
    else 'none'
  end;
$$;
revoke all on function public.spectre_connection_state(uuid) from public, anon;
grant execute on function public.spectre_connection_state(uuid) to authenticated;

-- Replace the profile search response with a connection state for its caller.
drop function if exists public.spectre_search_profiles(text);
create function public.spectre_search_profiles(search_term text)
returns table (id uuid, username text, display_name text, about text, avatar_url text, connection_state text)
language sql
security definer
stable
set search_path = public
as $$
  select p.id, p.username, p.display_name, coalesce(p.about, ''), coalesce(p.avatar_url, ''),
         public.spectre_connection_state(p.id)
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

create or replace function public.spectre_request_connection(peer_id uuid)
returns text
language plpgsql
security definer
set search_path = public
as $$
declare
  caller_id uuid := auth.uid();
  caller_name text;
begin
  if caller_id is null then raise exception 'Sign in is required.' using errcode = '42501'; end if;
  if peer_id is null or peer_id = caller_id then raise exception 'Choose another Spectre user.' using errcode = '22023'; end if;
  if not exists (select 1 from public.profiles p where p.id = peer_id) then raise exception 'That Spectre ID could not be found.' using errcode = 'P0002'; end if;
  if exists (select 1 from public.blocked_users b where (b.blocker_id = caller_id and b.blocked_id = peer_id) or (b.blocker_id = peer_id and b.blocked_id = caller_id)) then
    raise exception 'This connection is unavailable.' using errcode = '42501';
  end if;

  if exists (select 1 from public.friendships f where f.status = 'accepted'
      and ((f.requester_id = caller_id and f.addressee_id = peer_id) or (f.addressee_id = caller_id and f.requester_id = peer_id))) then
    return 'connected';
  end if;

  -- Accept an incoming request when the user adds the requester back.
  update public.friendships f set status = 'accepted'
  where f.requester_id = peer_id and f.addressee_id = caller_id and f.status = 'pending';
  if found then
    select p.username into caller_name from public.profiles p where p.id = caller_id;
    insert into public.notifications(user_id, kind, title, body, payload)
    values (peer_id, 'connection_accepted', 'Connection accepted', '@' || caller_name || ' connected with you.', jsonb_build_object('user_id', caller_id));
    return 'connected';
  end if;

  insert into public.friendships(requester_id, addressee_id, status)
  values (caller_id, peer_id, 'pending')
  on conflict (requester_id, addressee_id) do update set status = 'pending', created_at = now();
  select p.username into caller_name from public.profiles p where p.id = caller_id;
  insert into public.notifications(user_id, kind, title, body, payload)
  values (peer_id, 'connection_request', 'New connection request', '@' || caller_name || ' wants to connect.', jsonb_build_object('user_id', caller_id));
  return 'outgoing';
end;
$$;
revoke all on function public.spectre_request_connection(uuid) from public, anon;
grant execute on function public.spectre_request_connection(uuid) to authenticated;

create or replace function public.spectre_respond_connection(requester_id uuid, accept_request boolean)
returns boolean
language plpgsql
security definer
set search_path = public
as $$
declare
  changed integer;
  recipient_name text;
begin
  if auth.uid() is null then raise exception 'Sign in is required.' using errcode = '42501'; end if;
  update public.friendships f
    set status = case when coalesce(accept_request, false) then 'accepted' else 'declined' end
  where f.requester_id = spectre_respond_connection.requester_id and f.addressee_id = auth.uid() and f.status = 'pending';
  get diagnostics changed = row_count;
  if changed > 0 and coalesce(accept_request, false) then
    select p.username into recipient_name from public.profiles p where p.id = auth.uid();
    insert into public.notifications(user_id, kind, title, body, payload)
    values (requester_id, 'connection_accepted', 'Connection accepted', '@' || recipient_name || ' accepted your request.', jsonb_build_object('user_id', auth.uid()));
  end if;
  return changed > 0;
end;
$$;
revoke all on function public.spectre_respond_connection(uuid, boolean) from public, anon;
grant execute on function public.spectre_respond_connection(uuid, boolean) to authenticated;

create or replace function public.spectre_list_connections()
returns table (id uuid, username text, display_name text, about text, avatar_url text)
language sql
security definer
stable
set search_path = public
as $$
  select distinct p.id, p.username, p.display_name, coalesce(p.about, ''), coalesce(p.avatar_url, '')
  from public.friendships f
  join public.profiles p on p.id = case when f.requester_id = auth.uid() then f.addressee_id else f.requester_id end
  where auth.uid() is not null and f.status = 'accepted'
    and (f.requester_id = auth.uid() or f.addressee_id = auth.uid())
  order by p.username;
$$;
revoke all on function public.spectre_list_connections() from public, anon;
grant execute on function public.spectre_list_connections() to authenticated;

create or replace function public.spectre_list_connection_requests()
returns table (id uuid, username text, display_name text, about text, avatar_url text, created_at timestamptz)
language sql
security definer
stable
set search_path = public
as $$
  select p.id, p.username, p.display_name, coalesce(p.about, ''), coalesce(p.avatar_url, ''), f.created_at
  from public.friendships f join public.profiles p on p.id = f.requester_id
  where auth.uid() is not null and f.addressee_id = auth.uid() and f.status = 'pending'
  order by f.created_at desc
  limit 100;
$$;
revoke all on function public.spectre_list_connection_requests() from public, anon;
grant execute on function public.spectre_list_connection_requests() to authenticated;
