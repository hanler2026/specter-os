-- Realtime delivery, private chat typing broadcasts, and message read cursors.

do $$
begin
  if exists (select 1 from pg_publication where pubname = 'supabase_realtime')
     and not exists (
       select 1 from pg_publication_tables
       where pubname = 'supabase_realtime' and schemaname = 'public' and tablename = 'messages'
     ) then
    alter publication supabase_realtime add table public.messages;
  end if;
  if exists (select 1 from pg_publication where pubname = 'supabase_realtime')
     and not exists (
       select 1 from pg_publication_tables
       where pubname = 'supabase_realtime' and schemaname = 'public' and tablename = 'conversation_members'
     ) then
    alter publication supabase_realtime add table public.conversation_members;
  end if;
end;
$$;

drop policy if exists "spectre_chat_broadcast_read" on realtime.messages;
create policy "spectre_chat_broadcast_read" on realtime.messages
  for select to authenticated using (
    extension = 'broadcast'
    and exists (
      select 1 from public.conversation_members cm
      where cm.conversation_id = split_part((select realtime.topic()), ':', 3)::uuid
        and cm.user_id = auth.uid()
    )
  );

drop policy if exists "spectre_chat_broadcast_send" on realtime.messages;
create policy "spectre_chat_broadcast_send" on realtime.messages
  for insert to authenticated with check (
    extension = 'broadcast'
    and exists (
      select 1 from public.conversation_members cm
      where cm.conversation_id = split_part((select realtime.topic()), ':', 3)::uuid
        and cm.user_id = auth.uid()
    )
  );

create or replace function public.spectre_mark_conversation_read(conversation_id uuid)
returns boolean
language plpgsql
security definer
set search_path = public
as $$
declare changed integer;
begin
  if auth.uid() is null then raise exception 'Sign in is required.' using errcode = '42501'; end if;
  update public.conversation_members cm
  set last_read_at = now()
  where cm.conversation_id = spectre_mark_conversation_read.conversation_id
    and cm.user_id = auth.uid();
  get diagnostics changed = row_count;
  return changed > 0;
end;
$$;
revoke all on function public.spectre_mark_conversation_read(uuid) from public, anon;
grant execute on function public.spectre_mark_conversation_read(uuid) to authenticated;

create or replace function public.spectre_get_conversation_read_state(conversation_id uuid)
returns table (peer_last_read_at timestamptz)
language sql
security definer
stable
set search_path = public
as $$
  select case when p.show_read_receipts then peer.last_read_at else null end
  from public.conversation_members mine
  join public.conversation_members peer on peer.conversation_id = mine.conversation_id and peer.user_id <> auth.uid()
  join public.profiles p on p.id = peer.user_id
  where auth.uid() is not null
    and mine.conversation_id = spectre_get_conversation_read_state.conversation_id
    and mine.user_id = auth.uid()
  order by peer.joined_at
  limit 1;
$$;
revoke all on function public.spectre_get_conversation_read_state(uuid) from public, anon;
grant execute on function public.spectre_get_conversation_read_state(uuid) to authenticated;
