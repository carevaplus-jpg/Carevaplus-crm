-- Takes JARVIS's way to add enquiries away again. Enquiries that are already in the list stay there.
drop function if exists public.jarvis_add_enquiry(jsonb);
alter table public.jarvis_keys drop column if exists can_enquire;
