-- Spectre Social + Universal Spectre ID Schema (PostgreSQL / Supabase)
-- Enforces case-insensitive unique @usernames, disappearing messages, 24h Moments, and strict RLS.

-- 1. Extend existing universal `profiles` table
alter table public.profiles add column if not exists about text not null default '';
alter table public.profiles add column if not exists last_username_change timestamptz;
alter table public.profiles add column if not exists created_at timestamptz not null default now();

-- Case-insensitive unique username enforced at the PostgreSQL index level
create unique index if not exists profiles_username_lower_uidx
  on public.profiles (lower(username));

-- 2. Friendships (bidirectional requests & accepted friends)
create table if not exists public.friendships (
  id uuid primary key default gen_random_uuid(),
  requester_id uuid not null references public.profiles(id) on delete cascade,
  addressee_id uuid not null references public.profiles(id) on delete cascade,
  status text not null default 'pending' check (status in ('pending', 'accepted', 'declined')),
  created_at timestamptz not null default now(),
  unique (requester_id, addressee_id),
  check (requester_id <> addressee_id)
);

-- 3. Conversations (1-to-1 private & group chats, optional Private Mode)
create table if not exists public.conversations (
  id uuid primary key default gen_random_uuid(),
  is_group boolean not null default false,
  title text default '',
  avatar_url text default '',
  is_private_mode boolean not null default false,
  default_expiry_seconds integer, -- null = never expires; e.g. 300, 3600, 86400
  created_by uuid references public.profiles(id) on delete set null,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

-- 4. Conversation members
create table if not exists public.conversation_members (
  conversation_id uuid not null references public.conversations(id) on delete cascade,
  user_id uuid not null references public.profiles(id) on delete cascade,
  role text not null default 'member' check (role in ('owner', 'admin', 'member')),
  joined_at timestamptz not null default now(),
  last_read_at timestamptz,
  primary key (conversation_id, user_id)
);

-- Helper function to avoid RLS recursion on conversation_members
create or replace function public.is_conversation_member(conv_id uuid)
returns boolean
language sql
security definer
stable
as $$
  select exists (
    select 1 from public.conversation_members
    where conversation_id = conv_id and user_id = auth.uid()
  );
$$;

-- 5. Messages (with replies, reactions, disappearing expiry, view-once)
create table if not exists public.messages (
  id uuid primary key default gen_random_uuid(),
  conversation_id uuid not null references public.conversations(id) on delete cascade,
  sender_id uuid not null references public.profiles(id) on delete cascade,
  body text not null default '',
  message_type text not null default 'text' check (message_type in ('text', 'image', 'video', 'file', 'voice')),
  reply_to_id uuid references public.messages(id) on delete set null,
  reactions jsonb not null default '{}'::jsonb,
  view_once boolean not null default false,
  viewed_at timestamptz,
  expires_at timestamptz,
  created_at timestamptz not null default now()
);
create index if not exists messages_conv_created_idx on public.messages (conversation_id, created_at desc);
create index if not exists messages_expires_idx on public.messages (expires_at) where expires_at is not null;

-- 6. Message Media
create table if not exists public.message_media (
  id uuid primary key default gen_random_uuid(),
  message_id uuid not null references public.messages(id) on delete cascade,
  storage_path text not null,
  mime_type text not null default 'application/octet-stream',
  size_bytes bigint not null default 0,
  created_at timestamptz not null default now()
);

-- 7. Statuses (Moments — 24h disappearing stories)
create table if not exists public.statuses (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references public.profiles(id) on delete cascade,
  media_type text not null default 'text' check (media_type in ('text', 'image', 'video')),
  content_text text default '',
  media_url text default '',
  visibility text not null default 'friends' check (visibility in ('everyone', 'friends', 'private')),
  expires_at timestamptz not null default (now() + interval '24 hours'),
  created_at timestamptz not null default now()
);
create index if not exists statuses_expires_idx on public.statuses (expires_at);

-- 8. Status Views (Viewers list)
create table if not exists public.status_views (
  status_id uuid not null references public.statuses(id) on delete cascade,
  viewer_id uuid not null references public.profiles(id) on delete cascade,
  viewed_at timestamptz not null default now(),
  primary key (status_id, viewer_id)
);

-- 9. Blocked Users
create table if not exists public.blocked_users (
  blocker_id uuid not null references public.profiles(id) on delete cascade,
  blocked_id uuid not null references public.profiles(id) on delete cascade,
  reason text default '',
  created_at timestamptz not null default now(),
  primary key (blocker_id, blocked_id),
  check (blocker_id <> blocked_id)
);

-- 10. Notifications
create table if not exists public.notifications (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references public.profiles(id) on delete cascade,
  kind text not null default 'message',
  title text not null,
  body text not null default '',
  payload jsonb not null default '{}'::jsonb,
  is_read boolean not null default false,
  created_at timestamptz not null default now()
);

-- 11. Extend existing `devices` table with FCM push token
alter table public.devices add column if not exists push_token text default '';

-- Server-side cleanup function for expired disappearing messages & 24h Moments
create or replace function public.cleanup_expired_content()
returns void
language plpgsql
security definer
as $$
begin
  delete from public.messages where expires_at is not null and expires_at <= now();
  delete from public.statuses where expires_at <= now();
end;
$$;

-- ==================== STRICT ROW-LEVEL SECURITY ====================
alter table public.friendships enable row level security;
alter table public.conversations enable row level security;
alter table public.conversation_members enable row level security;
alter table public.messages enable row level security;
alter table public.message_media enable row level security;
alter table public.statuses enable row level security;
alter table public.status_views enable row level security;
alter table public.blocked_users enable row level security;
alter table public.notifications enable row level security;

-- Friendships
drop policy if exists "friendships_own_select" on public.friendships;
create policy "friendships_own_select" on public.friendships
  for select to authenticated using (auth.uid() = requester_id or auth.uid() = addressee_id);
drop policy if exists "friendships_insert" on public.friendships;
create policy "friendships_insert" on public.friendships
  for insert to authenticated with check (auth.uid() = requester_id);
drop policy if exists "friendships_update" on public.friendships;
create policy "friendships_update" on public.friendships
  for update to authenticated using (auth.uid() = requester_id or auth.uid() = addressee_id);

-- Conversations & Members
drop policy if exists "conversations_member_select" on public.conversations;
create policy "conversations_member_select" on public.conversations
  for select to authenticated using (public.is_conversation_member(id));
drop policy if exists "conversations_create" on public.conversations;
create policy "conversations_create" on public.conversations
  for insert to authenticated with check (auth.uid() = created_by);
drop policy if exists "conversations_member_update" on public.conversations;
create policy "conversations_member_update" on public.conversations
  for update to authenticated using (public.is_conversation_member(id));

drop policy if exists "conv_members_select" on public.conversation_members;
create policy "conv_members_select" on public.conversation_members
  for select to authenticated using (public.is_conversation_member(conversation_id));
drop policy if exists "conv_members_insert" on public.conversation_members;
create policy "conv_members_insert" on public.conversation_members
  for insert to authenticated with check (auth.uid() = user_id or public.is_conversation_member(conversation_id));

-- Messages & Media (only active non-expired messages visible to conversation members)
drop policy if exists "messages_member_select" on public.messages;
create policy "messages_member_select" on public.messages
  for select to authenticated using (
    public.is_conversation_member(conversation_id)
    and (expires_at is null or expires_at > now())
  );
drop policy if exists "messages_member_insert" on public.messages;
create policy "messages_member_insert" on public.messages
  for insert to authenticated with check (
    auth.uid() = sender_id and public.is_conversation_member(conversation_id)
  );
drop policy if exists "messages_member_update" on public.messages;
create policy "messages_member_update" on public.messages
  for update to authenticated using (public.is_conversation_member(conversation_id));

drop policy if exists "media_member_select" on public.message_media;
create policy "media_member_select" on public.message_media
  for select to authenticated using (
    exists (
      select 1 from public.messages m
      where m.id = message_id and public.is_conversation_member(m.conversation_id)
    )
  );
drop policy if exists "media_sender_insert" on public.message_media;
create policy "media_sender_insert" on public.message_media
  for insert to authenticated with check (
    exists (
      select 1 from public.messages m
      where m.id = message_id and m.sender_id = auth.uid()
    )
  );

-- Statuses (Moments) & Views
drop policy if exists "statuses_active_select" on public.statuses;
create policy "statuses_active_select" on public.statuses
  for select to authenticated using (
    expires_at > now() and (
      user_id = auth.uid()
      or visibility = 'everyone'
      or (visibility = 'friends' and exists (
        select 1 from public.friendships f
        where f.status = 'accepted'
          and ((f.requester_id = auth.uid() and f.addressee_id = statuses.user_id)
            or (f.addressee_id = auth.uid() and f.requester_id = statuses.user_id))
      ))
    )
  );
drop policy if exists "statuses_own_insert" on public.statuses;
create policy "statuses_own_insert" on public.statuses
  for insert to authenticated with check (auth.uid() = user_id);
drop policy if exists "statuses_own_delete" on public.statuses;
create policy "statuses_own_delete" on public.statuses
  for delete to authenticated using (auth.uid() = user_id);

drop policy if exists "status_views_select" on public.status_views;
create policy "status_views_select" on public.status_views
  for select to authenticated using (
    viewer_id = auth.uid() or exists (select 1 from public.statuses s where s.id = status_id and s.user_id = auth.uid())
  );
drop policy if exists "status_views_insert" on public.status_views;
create policy "status_views_insert" on public.status_views
  for insert to authenticated with check (auth.uid() = viewer_id);

-- Blocked Users & Notifications
drop policy if exists "blocked_own_all" on public.blocked_users;
create policy "blocked_own_all" on public.blocked_users
  for all to authenticated using (auth.uid() = blocker_id) with check (auth.uid() = blocker_id);

drop policy if exists "notifications_own_all" on public.notifications;
create policy "notifications_own_all" on public.notifications
  for all to authenticated using (auth.uid() = user_id) with check (auth.uid() = user_id);
