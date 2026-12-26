-- JARVIS 3.7: one more thing that the owner's phone may do on the Careva+ project: put a new caller in the
-- office's list of enquiries. It can't read, change or remove anything. Off for every phone until the
-- office switches it on for that phone's key:  update jarvis_keys set can_enquire = true where key_hash = '…';
alter table public.jarvis_keys add column if not exists can_enquire boolean not null default false;

-- Adds one enquiry to the list the office phones share. Safe to send twice: the same enquiry goes in once,
-- and one that the office has deleted stays deleted. A caller who already has an open enquiry from the last
-- thirty days gets a line added to it instead of a second one.
create or replace function public.jarvis_add_enquiry(lead jsonb) returns text language plpgsql security definer set search_path = '' as $$
declare d jsonb; l jsonb; i int; at bigint := (extract(epoch from clock_timestamp()) * 1000)::bigint; tel text; neu jsonb; line text;
begin
  if lead->>'id' !~ '^jv[0-9]{10,16}$' then raise exception 'bad enquiry'; end if;
  tel := right(regexp_replace(coalesce(lead->>'phone', ''), '\D', '', 'g'), 10);
  if length(tel) < 7 then raise exception 'bad enquiry'; end if;
  -- Only the fields an enquiry has, each cut to a sensible length.
  neu := jsonb_build_object('id', lead->>'id', 'name', left(coalesce(lead->>'name', 'Phone caller'), 60), 'phone', tel, 'city', left(coalesce(lead->>'city', ''), 60), 'svc', left(coalesce(lead->>'svc', ''), 40), 'plan', left(coalesce(lead->>'plan', ''), 80),
    'stage', 'new', 'src', 'Phone (JARVIS)', 't', least(coalesce((lead->>'t')::bigint, at), at), 'fu', '', 'note', left(coalesce(lead->>'note', ''), 700), 'lost', '', '_u', at);
  select data into d from public.crm_store where id = 'crm-v2' for update;
  if d is null then raise exception 'no list'; end if;
  if coalesce(d->'gone', '[]'::jsonb) ? (lead->>'id') then return 'gone'; end if;
  for i, l in select ord - 1, x from jsonb_array_elements(coalesce(d->'leads', '[]'::jsonb)) with ordinality as e(x, ord) loop
    if l->>'id' = lead->>'id' or coalesce(l->'jv', '[]'::jsonb) ? (lead->>'id') then return 'there'; end if;
  end loop;
  for i, l in select ord - 1, x from jsonb_array_elements(coalesce(d->'leads', '[]'::jsonb)) with ordinality as e(x, ord) loop
    if l->>'stage' = 'new' and right(regexp_replace(coalesce(l->>'phone', ''), '\D', '', 'g'), 10) = tel and coalesce((l->>'t')::numeric, 0) > at - 30::bigint * 86400000 then
      line := 'Called again ' || to_char(now() at time zone 'Asia/Kolkata', 'DD Mon HH12:MI AM') || case when neu->>'note' <> '' then ': ' || (neu->>'note') else '' end;
      l := l || jsonb_build_object('note', left(case when coalesce(l->>'note', '') = '' then line else (l->>'note') || E'\n' || line end, 2000), 'jv', coalesce(l->'jv', '[]'::jsonb) || to_jsonb(lead->>'id'), '_u', at)
        -- What wasn't known before is filled in; what the office wrote stays.
        || case when coalesce(l->>'svc', '') = '' then jsonb_build_object('svc', neu->'svc') else '{}'::jsonb end || case when coalesce(l->>'city', '') = '' then jsonb_build_object('city', neu->'city') else '{}'::jsonb end;
      update public.crm_store set data = jsonb_set(d, array['leads', i::text], l), version = version + 1, updated_at = now() where id = 'crm-v2';
      return 'joined';
    end if;
  end loop;
  update public.crm_store set data = jsonb_set(d, '{leads}', jsonb_build_array(neu) || coalesce(d->'leads', '[]'::jsonb), true), version = version + 1, updated_at = now() where id = 'crm-v2';
  return 'added';
end $$;
-- Only the jarvis-numbers function calls it.
revoke all on function public.jarvis_add_enquiry(jsonb) from public, anon, authenticated;
grant execute on function public.jarvis_add_enquiry(jsonb) to service_role;
