-- Specter CRM v1: owner-scoped records protected by Supabase Row Level Security.
-- Safe for the public anon key to ship in the OS because each request also uses
-- the signed-in user's access token and these policies enforce auth.uid().

create table if not exists public.crm_accounts (
  id uuid primary key default gen_random_uuid(),
  owner_id uuid not null default auth.uid() references auth.users(id) on delete cascade,
  name text not null check (length(trim(name)) between 1 and 200),
  website text not null default '',
  industry text not null default '',
  phone text not null default '',
  notes text not null default '',
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique (owner_id, id)
);

create table if not exists public.crm_contacts (
  id uuid primary key default gen_random_uuid(),
  owner_id uuid not null default auth.uid() references auth.users(id) on delete cascade,
  account_id uuid,
  first_name text not null check (length(trim(first_name)) between 1 and 120),
  last_name text not null default '',
  email text not null default '',
  phone text not null default '',
  title text not null default '',
  notes text not null default '',
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique (owner_id, id),
  foreign key (owner_id, account_id) references public.crm_accounts(owner_id, id) on delete set null (account_id)
);

create table if not exists public.crm_deals (
  id uuid primary key default gen_random_uuid(),
  owner_id uuid not null default auth.uid() references auth.users(id) on delete cascade,
  account_id uuid,
  contact_id uuid,
  name text not null check (length(trim(name)) between 1 and 200),
  amount numeric(14,2) not null default 0 check (amount >= 0),
  currency text not null default 'USD' check (currency ~ '^[A-Z]{3}$'),
  stage text not null default 'lead' check (stage in ('lead', 'qualified', 'proposal', 'negotiation', 'won', 'lost')),
  expected_close_date date,
  notes text not null default '',
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique (owner_id, id),
  foreign key (owner_id, account_id) references public.crm_accounts(owner_id, id) on delete set null (account_id),
  foreign key (owner_id, contact_id) references public.crm_contacts(owner_id, id) on delete set null (contact_id)
);

create table if not exists public.crm_tasks (
  id uuid primary key default gen_random_uuid(),
  owner_id uuid not null default auth.uid() references auth.users(id) on delete cascade,
  account_id uuid,
  contact_id uuid,
  deal_id uuid,
  title text not null check (length(trim(title)) between 1 and 200),
  description text not null default '',
  status text not null default 'open' check (status in ('open', 'done', 'cancelled')),
  priority text not null default 'normal' check (priority in ('low', 'normal', 'high')),
  due_at timestamptz,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique (owner_id, id),
  foreign key (owner_id, account_id) references public.crm_accounts(owner_id, id) on delete set null (account_id),
  foreign key (owner_id, contact_id) references public.crm_contacts(owner_id, id) on delete set null (contact_id),
  foreign key (owner_id, deal_id) references public.crm_deals(owner_id, id) on delete set null (deal_id)
);

create index if not exists crm_accounts_owner_updated_idx on public.crm_accounts (owner_id, updated_at desc);
create index if not exists crm_contacts_owner_updated_idx on public.crm_contacts (owner_id, updated_at desc);
create index if not exists crm_contacts_email_idx on public.crm_contacts (owner_id, lower(email));
create index if not exists crm_deals_owner_updated_idx on public.crm_deals (owner_id, updated_at desc);
create index if not exists crm_tasks_owner_due_idx on public.crm_tasks (owner_id, status, due_at);

create or replace function public.specter_crm_touch_updated_at()
returns trigger
language plpgsql
set search_path = public
as $$
begin
  new.updated_at = now();
  return new;
end;
$$;

drop trigger if exists crm_accounts_touch_updated_at on public.crm_accounts;
create trigger crm_accounts_touch_updated_at before update on public.crm_accounts
  for each row execute function public.specter_crm_touch_updated_at();
drop trigger if exists crm_contacts_touch_updated_at on public.crm_contacts;
create trigger crm_contacts_touch_updated_at before update on public.crm_contacts
  for each row execute function public.specter_crm_touch_updated_at();
drop trigger if exists crm_deals_touch_updated_at on public.crm_deals;
create trigger crm_deals_touch_updated_at before update on public.crm_deals
  for each row execute function public.specter_crm_touch_updated_at();
drop trigger if exists crm_tasks_touch_updated_at on public.crm_tasks;
create trigger crm_tasks_touch_updated_at before update on public.crm_tasks
  for each row execute function public.specter_crm_touch_updated_at();

do $$
declare
  table_name text;
begin
  foreach table_name in array array['crm_accounts', 'crm_contacts', 'crm_deals', 'crm_tasks'] loop
    execute format('alter table public.%I enable row level security', table_name);
    execute format('drop policy if exists %I on public.%I', table_name || '_owner_all', table_name);
    execute format(
      'create policy %I on public.%I for all to authenticated using (auth.uid() = owner_id) with check (auth.uid() = owner_id)',
      table_name || '_owner_all', table_name
    );
  end loop;
end;
$$;

grant usage on schema public to authenticated;
grant select, insert, update, delete on
  public.crm_accounts, public.crm_contacts, public.crm_deals, public.crm_tasks
  to authenticated;
revoke all on
  public.crm_accounts, public.crm_contacts, public.crm_deals, public.crm_tasks
  from anon;
