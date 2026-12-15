-- Moment likes, privacy-aware view receipts, and creator-controlled sharing.

alter table public.profiles
  add column if not exists show_read_receipts boolean not null default true;

alter table public.statuses
  add column if not exists allow_download boolean not null default false,
  add column if not exists allow_reshare boolean not null default false;

create table if not exists public.status_likes (
  status_id uuid not null references public.statuses(id) on delete cascade,
  user_id uuid not null references public.profiles(id) on delete cascade,
  created_at timestamptz not null default now(),
  primary key (status_id, user_id)
);
alter table public.status_likes enable row level security;

create or replace function public.spectre_can_view_moment(moment_id uuid)
returns boolean
language sql
security definer
stable
set search_path = public
as $$
  select exists (
    select 1 from public.statuses s
    where s.id = moment_id and s.expires_at > now()
      and (s.user_id = auth.uid() or s.visibility = 'everyone'
        or (s.visibility = 'friends' and exists (
          select 1 from public.friendships f
          where f.status = 'accepted'
            and ((f.requester_id = auth.uid() and f.addressee_id = s.user_id)
              or (f.addressee_id = auth.uid() and f.requester_id = s.user_id))
        )))
  );
$$;
revoke all on function public.spectre_can_view_moment(uuid) from public, anon;
grant execute on function public.spectre_can_view_moment(uuid) to authenticated;

drop policy if exists "status_likes_visible_select" on public.status_likes;
create policy "status_likes_visible_select" on public.status_likes
  for select to authenticated using (public.spectre_can_view_moment(status_id));
drop policy if exists "status_likes_own_insert" on public.status_likes;
create policy "status_likes_own_insert" on public.status_likes
  for insert to authenticated with check (auth.uid() = user_id and public.spectre_can_view_moment(status_id));
drop policy if exists "status_likes_own_delete" on public.status_likes;
create policy "status_likes_own_delete" on public.status_likes
  for delete to authenticated using (auth.uid() = user_id);

create or replace function public.spectre_toggle_moment_like(moment_id uuid)
returns boolean
language plpgsql
security definer
set search_path = public
as $$
begin
  if auth.uid() is null then raise exception 'Sign in is required.' using errcode = '42501'; end if;
  if not public.spectre_can_view_moment(moment_id) then raise exception 'This Moment is not available.' using errcode = '42501'; end if;
  if exists (select 1 from public.status_likes l where l.status_id = moment_id and l.user_id = auth.uid()) then
    delete from public.status_likes l where l.status_id = moment_id and l.user_id = auth.uid();
    return false;
  end if;
  insert into public.status_likes(status_id, user_id) values (moment_id, auth.uid()) on conflict do nothing;
  return true;
end;
$$;
revoke all on function public.spectre_toggle_moment_like(uuid) from public, anon;
grant execute on function public.spectre_toggle_moment_like(uuid) to authenticated;

create or replace function public.spectre_record_moment_view(moment_id uuid)
returns boolean
language plpgsql
security definer
set search_path = public
as $$
declare receipts_enabled boolean;
begin
  if auth.uid() is null then raise exception 'Sign in is required.' using errcode = '42501'; end if;
  if not public.spectre_can_view_moment(moment_id) then return false; end if;
  select p.show_read_receipts into receipts_enabled from public.profiles p where p.id = auth.uid();
  if not coalesce(receipts_enabled, true) then return false; end if;
  insert into public.status_views(status_id, viewer_id, viewed_at)
  values (moment_id, auth.uid(), now())
  on conflict (status_id, viewer_id) do update set viewed_at = excluded.viewed_at;
  return true;
end;
$$;
revoke all on function public.spectre_record_moment_view(uuid) from public, anon;
grant execute on function public.spectre_record_moment_view(uuid) to authenticated;

create or replace function public.spectre_update_read_receipts(enabled boolean)
returns boolean
language plpgsql
security definer
set search_path = public
as $$
begin
  if auth.uid() is null then raise exception 'Sign in is required.' using errcode = '42501'; end if;
  update public.profiles set show_read_receipts = coalesce(enabled, true) where id = auth.uid();
  if not coalesce(enabled, true) then
    delete from public.status_views where viewer_id = auth.uid();
  end if;
  return coalesce(enabled, true);
end;
$$;
revoke all on function public.spectre_update_read_receipts(boolean) from public, anon;
grant execute on function public.spectre_update_read_receipts(boolean) to authenticated;

create or replace function public.spectre_moment_engagement(moment_id uuid)
returns table (user_id uuid, username text, display_name text, avatar_url text, viewed boolean, liked boolean)
language sql
security definer
stable
set search_path = public
as $$
  select p.id, p.username, p.display_name, coalesce(p.avatar_url, ''),
         v.viewer_id is not null, l.user_id is not null
  from public.profiles p
  left join public.status_views v on v.viewer_id = p.id and v.status_id = moment_id
  left join public.status_likes l on l.user_id = p.id and l.status_id = moment_id
  where auth.uid() is not null
    and exists (select 1 from public.statuses s where s.id = moment_id and s.user_id = auth.uid())
    and (v.viewer_id is not null or l.user_id is not null)
  order by l.user_id is not null desc, v.viewed_at desc nulls last, p.username;
$$;
revoke all on function public.spectre_moment_engagement(uuid) from public, anon;
grant execute on function public.spectre_moment_engagement(uuid) to authenticated;

-- Extend the feed result with engagement and author sharing preferences.
drop function if exists public.spectre_list_moments();
create function public.spectre_list_moments()
returns table (
  id uuid, user_id uuid, media_type text, content_text text, media_url text, visibility text,
  expires_at timestamptz, author_username text, author_display_name text, author_avatar_url text,
  like_count bigint, view_count bigint, liked_by_me boolean, viewed_by_me boolean,
  allow_download boolean, allow_reshare boolean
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
         s.allow_download, s.allow_reshare
  from public.statuses s
  join public.profiles p on p.id = s.user_id
  where auth.uid() is not null and public.spectre_can_view_moment(s.id)
  order by s.created_at desc
  limit 100;
$$;
revoke all on function public.spectre_list_moments() from public, anon;
grant execute on function public.spectre_list_moments() to authenticated;
