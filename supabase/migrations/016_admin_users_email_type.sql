-- auth.users.email is varchar. RETURN QUERY requires the declared text type.
-- Keep the existing admin check, filters, projection and grants from 012.
begin;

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
  select p.id, p.username, p.display_name, coalesce(u.email, '')::text, coalesce(p.phone_number, ''),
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

commit;
