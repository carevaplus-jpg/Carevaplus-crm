-- JARVIS 3.1: fingerprints of the numbers-only keys. The same small table in both projects.
-- Nobody reaches it from outside: row level security is on and there are no policies, so only the
-- jarvis-numbers function can use it.
create table if not exists public.jarvis_keys (
  key_hash text primary key,
  who uuid not null,
  created_at timestamptz not null default now(),
  last_seen timestamptz,
  revoked boolean not null default false
);
alter table public.jarvis_keys enable row level security;
revoke all on public.jarvis_keys from anon, authenticated;
comment on table public.jarvis_keys is 'JARVIS phone keys that can only read business counts and totals. Used only by the jarvis-numbers function.';
