-- Tried on an empty scratch database only:  psql -f enquiry_test.sql
\set ON_ERROR_STOP 1
\set QUIET 1
drop table if exists crm_store, jarvis_keys; do $$ begin create role anon; create role authenticated; create role service_role; exception when duplicate_object then null; end $$;
create table crm_store(id text primary key, data jsonb, version int, updated_at timestamptz, updated_by uuid);
create table jarvis_keys(key_hash text primary key, who uuid);
insert into crm_store values ('crm-v2', jsonb_build_object('leads', jsonb_build_array(jsonb_build_object('id','a','phone','90000 00002','stage','new','t',(extract(epoch from now())*1000-86400000)::bigint,'note','Office wrote this','svc','','city','Erode'), jsonb_build_object('id','b','phone','9000000003','stage','won','t',(extract(epoch from now())*1000)::bigint)), 'patients', '[{"id":"p"}]'::jsonb, 'gone', '["jv1798000000009"]'::jsonb), 7);
\ir enquiry.sql
create or replace function lead(id text, phone text) returns jsonb language sql as $$ select jsonb_build_object('id',id,'phone',phone,'name','Test','svc','Home Nursing Care','city','Salem','note','For: mother, 72','t',1798000000000,'evil','x') $$;
do $$ declare d jsonb; begin
 assert jarvis_add_enquiry(lead('jv1798000000001','9000000001'))='added';
 assert jarvis_add_enquiry(lead('jv1798000000001','9000000001'))='there';
 assert jarvis_add_enquiry(lead('jv1798000000009','9000000001'))='gone';
 assert jarvis_add_enquiry(lead('jv1798000000002','+91 9000000002'))='joined';
 assert jarvis_add_enquiry(lead('jv1798000000002','+91 9000000002'))='there';
 assert jarvis_add_enquiry(lead('jv1798000000003','9000000003'))='added';
 select data into d from crm_store; assert jsonb_array_length(d->'leads')=4; assert (select version from crm_store)=10; assert d->'patients'='[{"id":"p"}]'; assert not (d->'leads'->0 ? 'evil');
 assert d->'leads'->2->>'note' like E'Office wrote this\nCalled again%'; assert d->'leads'->2->>'city'='Erode'; assert d->'leads'->2->>'svc'='Home Nursing Care';
 begin perform jarvis_add_enquiry(lead('x','9000000003')); assert false; exception when raise_exception then null; end;
 assert not has_function_privilege('anon','jarvis_add_enquiry(jsonb)','execute') and not has_function_privilege('authenticated','jarvis_add_enquiry(jsonb)','execute') and has_function_privilege('service_role','jarvis_add_enquiry(jsonb)','execute');
end $$;
\ir enquiry_undo.sql
select 'sql: all good';
