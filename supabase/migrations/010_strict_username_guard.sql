-- Migration 010: Strict atomic username uniqueness guard on Auth signup
-- + username-or-email login resolution RPC.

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
  chosen_username := lower(trim(both '@' from trim(both from coalesce(new.raw_user_meta_data->>'username', ''))));
  if chosen_username = '' then
    chosen_username := 'spectre_' || left(replace(new.id::text, '-', ''), 12);
  end if;

  if char_length(chosen_username) < 3
     or char_length(chosen_username) > 24
     or chosen_username !~ '^[a-z0-9][a-z0-9._]*[a-z0-9]$'
     or chosen_username ~ '[._]{2}' then
    raise exception 'Use 3 to 24 lowercase letters or numbers, with single dots or underscores.'
      using errcode = '23514';
  end if;

  if exists (select 1 from public.profiles p where lower(p.username) = chosen_username and p.id <> new.id) then
    raise exception 'Username @% is already taken. Choose another.', chosen_username
      using errcode = '23505';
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

-- Resolve a Spectre username to its auth email during sign-in so users can
-- sign in with either their username or email address.
create or replace function public.spectre_resolve_login_email(identifier text)
returns text
language plpgsql
security definer
stable
set search_path = public, auth
as $$
declare
  cleaned text := lower(trim(coalesce(identifier, '')));
  resolved text;
begin
  if cleaned = '' then return null; end if;
  if cleaned ~ '^[^@\s]+@[^@\s]+\.[^@\s]+$' then
    return cleaned;
  end if;
  cleaned := regexp_replace(cleaned, '^@', '');
  select u.email into resolved
  from public.profiles p
  join auth.users u on u.id = p.id
  where lower(p.username) = cleaned
  limit 1;
  return resolved;
end;
$$;
revoke all on function public.spectre_resolve_login_email(text) from public;
grant execute on function public.spectre_resolve_login_email(text) to anon, authenticated;
