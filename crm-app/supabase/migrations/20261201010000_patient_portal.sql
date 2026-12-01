-- Patient portal: the daily duty sheet. One row per duty a staff member works
-- for a patient: date, staff, timing (12 or 24 hours with start and end time)
-- and shift (day or night), plus what the patient is charged and what the
-- staff member is paid, so each month can compare the two.

create table if not exists public.portal_entries (
  id uuid primary key default gen_random_uuid(),
  org_id uuid not null references public.organizations (id) on delete cascade,
  patient_id uuid not null references public.patients (id) on delete cascade,
  caregiver_id uuid references public.caregivers (id) on delete set null,
  date date not null,
  hours text not null default '24h' check (hours in ('12h', '24h')),
  shift text not null default 'day' check (shift in ('day', 'night')),
  start_time time not null default '08:00',
  end_time time not null default '08:00',
  patient_amount numeric(12, 2) not null default 0,
  staff_pay numeric(12, 2) not null default 0,
  notes text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create index if not exists portal_entries_patient_date on public.portal_entries (org_id, patient_id, date);
create index if not exists portal_entries_caregiver_date on public.portal_entries (org_id, caregiver_id, date);
call public.add_org_scoped_policies('public.portal_entries');
