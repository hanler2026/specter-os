-- Keep the newest support messages, returned in display order.
-- Preserve the existing RPC signatures, per-user scope and admin role checks.
begin;

create or replace function public.spectre_list_my_support_messages()
returns table (id uuid, from_admin boolean, sender_label text, body text, created_at timestamptz)
language sql
security definer
stable
set search_path = public
as $$
  select recent.id, recent.from_admin, recent.sender_label, recent.body, recent.created_at
  from (
    select s.id, s.from_admin, s.sender_label, s.body, s.created_at
    from public.support_messages s
    where s.user_id = auth.uid()
    order by s.created_at desc, s.id desc
    limit 100
  ) as recent
  order by recent.created_at asc, recent.id asc;
$$;
revoke all on function public.spectre_list_my_support_messages() from public, anon;
grant execute on function public.spectre_list_my_support_messages() to authenticated;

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
  select recent.id, recent.from_admin, recent.sender_label, recent.body, recent.created_at
  from (
    select s.id, s.from_admin, s.sender_label, s.body, s.created_at
    from public.support_messages s
    where s.user_id = target_user_id
    order by s.created_at desc, s.id desc
    limit 150
  ) as recent
  order by recent.created_at asc, recent.id asc;
end;
$$;
revoke all on function public.spectre_admin_get_support_messages(uuid) from public, anon;
grant execute on function public.spectre_admin_get_support_messages(uuid) to authenticated;

commit;
