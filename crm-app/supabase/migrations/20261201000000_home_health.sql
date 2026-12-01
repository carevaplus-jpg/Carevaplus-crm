-- Careva+ CRM — home health care and multi-company settings.
--
-- Adds the company settings (industry, brand, words, modules, pick-lists) to
-- each organisation, and the home-care tables: patients, enquiries,
-- caregivers, assignments, visits, care plans, payments, payroll, applicants,
-- referral partners and documents. Every table is org-scoped with the same
-- row-level security as the rest of the schema.
--
-- This file is in the repo only. It has not been applied to any database.

-- ── Company settings ──────────────────────────────────────────────────────

alter table public.organizations
  add column if not exists industry text not null default 'sales'
    check (industry in ('home_health', 'beauty_retail', 'sales')),
  add column if not exists settings jsonb not null default '{}'::jsonb;

-- ── Referral partners ─────────────────────────────────────────────────────

create table if not exists public.partners (
  id uuid primary key default gen_random_uuid(),
  org_id uuid not null references public.organizations (id) on delete cascade,
  name text not null check (char_length(name) between 1 and 160),
  type text not null default 'other' check (type in ('doctor', 'hospital', 'clinic', 'pharmacy', 'network', 'other')),
  organization text,
  phone text,
  email text,
  city text,
  notes text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
call public.add_org_scoped_policies('public.partners');

-- ── Patients & enquiries ──────────────────────────────────────────────────

create table if not exists public.enquiries (
  id uuid primary key default gen_random_uuid(),
  org_id uuid not null references public.organizations (id) on delete cascade,
  code text not null,
  enquiry_date date not null default current_date,
  contact_name text not null check (char_length(contact_name) between 1 and 160),
  phone text,
  patient_name text,
  relation text,
  service text,
  shift_type text check (shift_type in ('24h', '12h_day', '12h_night', '8h', 'visit')),
  location text,
  source text,
  partner_id uuid references public.partners (id) on delete set null,
  status text not null default 'new' check (status in ('new', 'contacted', 'assessment', 'quoted', 'won', 'not_started', 'lost')),
  follow_up_at date,
  expected_start date,
  quoted_rate numeric(12, 2),
  owner_id uuid references public.profiles (id) on delete set null,
  patient_id uuid,
  lost_reason text,
  notes text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique (org_id, code)
);
call public.add_org_scoped_policies('public.enquiries');
create index if not exists enquiries_follow_up_idx on public.enquiries (org_id, follow_up_at) where status in ('new', 'contacted', 'assessment', 'quoted');

create table if not exists public.patients (
  id uuid primary key default gen_random_uuid(),
  org_id uuid not null references public.organizations (id) on delete cascade,
  code text not null,
  name text not null check (char_length(name) between 1 and 160),
  gender text check (gender in ('female', 'male', 'other')),
  age smallint check (age between 0 and 130),
  dob date,
  phone text,
  address text,
  area text,
  city text,
  family_name text,
  family_relation text,
  family_phone text,
  emergency_phone text,
  blood_group text,
  conditions text,
  allergies text,
  mobility text check (mobility in ('independent', 'assisted', 'wheelchair', 'bedridden')),
  services text[] not null default '{}',
  referring_doctor text,
  partner_id uuid references public.partners (id) on delete set null,
  enquiry_id uuid references public.enquiries (id) on delete set null,
  status text not null default 'active' check (status in ('active', 'on_hold', 'discharged')),
  notes text,
  tags text[] not null default '{}',
  avatar_hue smallint not null default 220 check (avatar_hue between 0 and 359),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique (org_id, code)
);
call public.add_org_scoped_policies('public.patients');

alter table public.enquiries
  drop constraint if exists enquiries_patient_id_fkey,
  add constraint enquiries_patient_id_fkey foreign key (patient_id) references public.patients (id) on delete set null;

-- ── Caregivers & hiring ───────────────────────────────────────────────────

create table if not exists public.caregivers (
  id uuid primary key default gen_random_uuid(),
  org_id uuid not null references public.organizations (id) on delete cascade,
  code text not null,
  name text not null check (char_length(name) between 1 and 160),
  phone text,
  gender text check (gender in ('female', 'male', 'other')),
  role text not null default 'Caretaker',
  qualification text,
  experience_years numeric(4, 1),
  languages text[] not null default '{}',
  area text,
  availability text not null default 'available' check (availability in ('available', 'on_case', 'on_leave', 'inactive')),
  shift_preference text not null default 'any' check (shift_preference in ('any', '24h', 'day', 'night')),
  daily_pay numeric(12, 2),
  joining_date date,
  id_verified boolean not null default false,
  police_verified boolean not null default false,
  certificate_verified boolean not null default false,
  rating numeric(2, 1) check (rating between 0 and 5),
  notes text,
  avatar_hue smallint not null default 220 check (avatar_hue between 0 and 359),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique (org_id, code)
);
call public.add_org_scoped_policies('public.caregivers');

create table if not exists public.applicants (
  id uuid primary key default gen_random_uuid(),
  org_id uuid not null references public.organizations (id) on delete cascade,
  name text not null check (char_length(name) between 1 and 160),
  phone text,
  gender text check (gender in ('female', 'male', 'other')),
  role text not null default 'Caretaker',
  qualification text,
  experience_years numeric(4, 1),
  area text,
  source text,
  stage text not null default 'applied' check (stage in ('applied', 'screening', 'interview', 'verification', 'offer', 'hired', 'rejected')),
  interview_at timestamptz,
  expected_pay numeric(12, 2),
  caregiver_id uuid references public.caregivers (id) on delete set null,
  notes text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
call public.add_org_scoped_policies('public.applicants');

-- ── Assignments, visits & care plans ──────────────────────────────────────

create table if not exists public.assignments (
  id uuid primary key default gen_random_uuid(),
  org_id uuid not null references public.organizations (id) on delete cascade,
  code text not null,
  patient_id uuid not null references public.patients (id) on delete cascade,
  caregiver_ids uuid[] not null default '{}',
  service text,
  shift_type text not null default '24h' check (shift_type in ('24h', '12h_day', '12h_night', '8h', 'visit')),
  start_date date not null,
  end_date date check (end_date is null or end_date >= start_date),
  daily_rate numeric(12, 2) not null default 0 check (daily_rate >= 0),
  status text not null default 'active' check (status in ('active', 'paused', 'completed', 'cancelled')),
  notes text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique (org_id, code)
);
call public.add_org_scoped_policies('public.assignments');

create table if not exists public.visits (
  id uuid primary key default gen_random_uuid(),
  org_id uuid not null references public.organizations (id) on delete cascade,
  patient_id uuid not null references public.patients (id) on delete cascade,
  caregiver_id uuid references public.caregivers (id) on delete set null,
  assignment_id uuid references public.assignments (id) on delete set null,
  service text,
  scheduled_at timestamptz not null,
  duration_mins integer not null default 60 check (duration_mins between 5 and 1440),
  status text not null default 'scheduled' check (status in ('scheduled', 'checked_in', 'completed', 'missed', 'cancelled')),
  check_in_at timestamptz,
  check_out_at timestamptz,
  vitals jsonb,
  notes text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
call public.add_org_scoped_policies('public.visits');
create index if not exists visits_day_idx on public.visits (org_id, scheduled_at);

create table if not exists public.care_plans (
  id uuid primary key default gen_random_uuid(),
  org_id uuid not null references public.organizations (id) on delete cascade,
  patient_id uuid not null references public.patients (id) on delete cascade,
  diagnosis text,
  goals text,
  medications jsonb not null default '[]',
  activities jsonb not null default '[]',
  diet text,
  precautions text,
  start_date date not null default current_date,
  review_date date,
  status text not null default 'active' check (status in ('active', 'completed')),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
call public.add_org_scoped_policies('public.care_plans');

-- ── Billing, payments & payroll ───────────────────────────────────────────

alter table public.invoices
  add column if not exists patient_id uuid references public.patients (id) on delete set null,
  add column if not exists assignment_id uuid references public.assignments (id) on delete set null;
alter table public.invoices drop constraint if exists invoices_status_check;
alter table public.invoices add constraint invoices_status_check check (status in ('draft', 'sent', 'partial', 'paid', 'overdue', 'void'));

create table if not exists public.payments (
  id uuid primary key default gen_random_uuid(),
  org_id uuid not null references public.organizations (id) on delete cascade,
  invoice_id uuid not null references public.invoices (id) on delete cascade,
  patient_id uuid references public.patients (id) on delete set null,
  amount numeric(12, 2) not null check (amount > 0),
  mode text not null default 'upi' check (mode in ('cash', 'upi', 'bank', 'card', 'cheque')),
  date date not null default current_date,
  reference text,
  notes text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
call public.add_org_scoped_policies('public.payments');

create table if not exists public.payroll (
  id uuid primary key default gen_random_uuid(),
  org_id uuid not null references public.organizations (id) on delete cascade,
  caregiver_id uuid not null references public.caregivers (id) on delete cascade,
  month text not null check (month ~ '^\d{4}-\d{2}$'),
  working_days numeric(5, 1) not null default 0,
  daily_pay numeric(12, 2) not null default 0,
  advance numeric(12, 2) not null default 0,
  deductions numeric(12, 2) not null default 0,
  status text not null default 'pending' check (status in ('pending', 'paid')),
  paid_at date,
  notes text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique (org_id, caregiver_id, month)
);
call public.add_org_scoped_policies('public.payroll');

-- ── Documents (records only; files stay in Google Drive) ──────────────────

create table if not exists public.care_documents (
  id uuid primary key default gen_random_uuid(),
  org_id uuid not null references public.organizations (id) on delete cascade,
  owner_type text not null check (owner_type in ('patient', 'caregiver')),
  owner_id uuid not null,
  kind text not null,
  number text,
  expires_on date,
  verified boolean not null default false,
  link text check (link is null or link ~* '^https://'),
  notes text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
call public.add_org_scoped_policies('public.care_documents');

-- ── Links from tasks, activities and messages to home-care records ───────

alter table public.tasks
  add column if not exists patient_id uuid references public.patients (id) on delete cascade,
  add column if not exists enquiry_id uuid references public.enquiries (id) on delete cascade,
  add column if not exists caregiver_id uuid references public.caregivers (id) on delete cascade;
alter table public.activities
  add column if not exists patient_id uuid references public.patients (id) on delete cascade,
  add column if not exists enquiry_id uuid references public.enquiries (id) on delete cascade,
  add column if not exists caregiver_id uuid references public.caregivers (id) on delete cascade;
alter table public.message_log
  add column if not exists patient_id uuid references public.patients (id) on delete set null,
  add column if not exists enquiry_id uuid references public.enquiries (id) on delete set null,
  add column if not exists caregiver_id uuid references public.caregivers (id) on delete set null;
