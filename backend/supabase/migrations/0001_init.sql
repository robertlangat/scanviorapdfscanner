-- Scanviora cloud schema (Supabase / Postgres). UNTESTED SCAFFOLD — review before production.
-- Every table is protected by row-level security keyed to auth.uid().

create extension if not exists pgcrypto;

create table public.documents (
  id            uuid primary key default gen_random_uuid(),
  owner_id      uuid not null references auth.users(id) on delete cascade,
  client_id     text not null,                 -- device-local id, for idempotent upserts
  title         text not null,
  folder        text,
  tags          text[] not null default '{}',
  favorite      boolean not null default false,
  revision      bigint not null default 1,     -- incremented on every accepted write
  deleted_at    timestamptz,                   -- tombstone so other devices learn about deletes
  updated_at    timestamptz not null default now(),
  unique (owner_id, client_id)
);

create table public.pages (
  id            uuid primary key default gen_random_uuid(),
  document_id   uuid not null references public.documents(id) on delete cascade,
  owner_id      uuid not null references auth.users(id) on delete cascade,
  position      int not null,
  original_path text not null,   -- storage object key: <owner_id>/<document_id>/<page>.jpg
  processed_path text not null,
  settings      jsonb not null default '{}',   -- crop quad, filter, brightness, contrast, rotation
  edits         jsonb,                         -- annotations
  ocr_text      text,
  revision      bigint not null default 1,
  updated_at    timestamptz not null default now()
);

-- Conflict copies: when two devices edit the same revision, the loser is kept here, never dropped.
create table public.conflicts (
  id            uuid primary key default gen_random_uuid(),
  owner_id      uuid not null references auth.users(id) on delete cascade,
  document_id   uuid not null references public.documents(id) on delete cascade,
  payload       jsonb not null,
  device        text,
  created_at    timestamptz not null default now()
);

create table public.share_links (
  id            uuid primary key default gen_random_uuid(),
  owner_id      uuid not null references auth.users(id) on delete cascade,
  document_id   uuid not null references public.documents(id) on delete cascade,
  token_hash    text not null unique,          -- sha256 of the URL token; raw token never stored
  password_hash text,                          -- pbkdf2$iterations$salt$hash, set by the edge function
  expires_at    timestamptz,
  revoked_at    timestamptz,
  created_at    timestamptz not null default now()
);

alter table public.documents  enable row level security;
alter table public.pages      enable row level security;
alter table public.conflicts  enable row level security;
alter table public.share_links enable row level security;

create policy "own documents" on public.documents for all using (owner_id = auth.uid()) with check (owner_id = auth.uid());
create policy "own pages"     on public.pages     for all using (owner_id = auth.uid()) with check (owner_id = auth.uid());
create policy "own conflicts" on public.conflicts for all using (owner_id = auth.uid()) with check (owner_id = auth.uid());
-- Owners manage their links; anonymous viewers never touch this table directly (only via the edge function).
create policy "own links"     on public.share_links for all using (owner_id = auth.uid()) with check (owner_id = auth.uid());

-- Optimistic concurrency: a write must name the revision it was based on.
create or replace function public.bump_revision() returns trigger language plpgsql as $$
begin
  if tg_op = 'UPDATE' and new.revision <> old.revision then
    raise exception 'stale revision' using errcode = '40001';
  end if;
  new.revision := coalesce(old.revision, 0) + 1;
  new.updated_at := now();
  return new;
end $$;
create trigger documents_rev before update on public.documents for each row execute function public.bump_revision();
create trigger pages_rev     before update on public.pages     for each row execute function public.bump_revision();

-- Private storage bucket; objects live under <owner_id>/...
insert into storage.buckets (id, name, public) values ('scans', 'scans', false) on conflict do nothing;
create policy "own scan objects" on storage.objects for all
  using (bucket_id = 'scans' and (storage.foldername(name))[1] = auth.uid()::text)
  with check (bucket_id = 'scans' and (storage.foldername(name))[1] = auth.uid()::text);
