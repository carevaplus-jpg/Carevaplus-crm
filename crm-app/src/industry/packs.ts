import type { IndustryId, ModuleKey, Terminology, WorkspaceSettings } from '@/types';

/**
 * Industry packs. A pack is the starting shape of a company workspace: the
 * modules it shows, the words it uses, its pick-lists and default colour.
 * Everything here can be changed later in Settings → Company.
 */

export interface PipelineSeed {
  name: string;
  probability: number;
  color: string;
  isWon?: boolean;
  isLost?: boolean;
}

export interface ServiceSeed {
  name: string;
  unit: string;
  description?: string;
}

export interface IndustryPack {
  id: IndustryId;
  label: string;
  description: string;
  accent: string;
  terms: Terminology;
  modules: ModuleKey[];
  services: string[];
  serviceAreas: string[];
  leadSources: string[];
  staffRoles: string[];
  pipelineName: string;
  stages: PipelineSeed[];
  catalog: ServiceSeed[];
  defaultTaxPct: number;
}

export const ALL_MODULES: ModuleKey[] = [
  'patients',
  'enquiries',
  'caregivers',
  'assignments',
  'schedule',
  'payroll',
  'hiring',
  'partners',
  'documents',
  'contacts',
  'companies',
  'deals',
  'quotes',
  'tasks',
  'calendar',
  'products',
  'invoices',
  'reports',
];

const SALES_TERMS: Terminology = {
  client: 'Customer',
  clients: 'Customers',
  staff: 'Staff member',
  staffPlural: 'Staff',
  enquiry: 'Lead',
  enquiries: 'Leads',
  assignment: 'Assignment',
  assignments: 'Assignments',
  visit: 'Visit',
  visits: 'Visits',
  product: 'Product',
  products: 'Products',
  contact: 'Contact',
  contacts: 'Contacts',
  company: 'Company',
  companies: 'Companies',
  deal: 'Deal',
  deals: 'Deals',
};

const DEFAULT_STAGES: PipelineSeed[] = [
  { name: 'New Lead', probability: 0.1, color: 'var(--color-stage-1)' },
  { name: 'Qualified', probability: 0.3, color: 'var(--color-stage-2)' },
  { name: 'Proposal Sent', probability: 0.5, color: 'var(--color-stage-4)' },
  { name: 'Negotiation', probability: 0.75, color: 'var(--color-stage-5)' },
  { name: 'Won', probability: 1, color: 'var(--color-stage-3)', isWon: true },
  { name: 'Lost', probability: 0, color: 'var(--color-stage-6)', isLost: true },
];

export const PACKS: Record<IndustryId, IndustryPack> = {
  home_health: {
    id: 'home_health',
    label: 'Home health care',
    description: 'Patients, enquiries, nurses and caretakers, 24-hour assignments, home visits with vitals, care plans, billing, payroll and hiring.',
    accent: '#2f6a5b',
    terms: {
      ...SALES_TERMS,
      client: 'Patient',
      clients: 'Patients',
      staff: 'Caregiver',
      staffPlural: 'Caregivers',
      enquiry: 'Enquiry',
      enquiries: 'Enquiries',
      assignment: 'Assignment',
      assignments: 'Assignments',
      visit: 'Visit',
      visits: 'Visits',
      product: 'Service',
      products: 'Services',
      contact: 'Family contact',
      contacts: 'Family contacts',
      company: 'Organisation',
      companies: 'Organisations',
    },
    modules: ['patients', 'enquiries', 'caregivers', 'assignments', 'schedule', 'payroll', 'hiring', 'partners', 'documents', 'tasks', 'calendar', 'products', 'invoices', 'reports'],
    services: [
      'Caretaker',
      'Nursing care',
      'Elderly care',
      'Physiotherapy',
      'Post-surgery care',
      'ICU setup at home',
      'Doctor visit',
      'Lab tests at home',
      'Mother & baby care',
      'Dementia care',
      'Palliative care',
    ],
    serviceAreas: ['Salem', 'Hosur', 'Krishnagiri'],
    leadSources: ['Phone call', 'WhatsApp', 'Website', 'Office visit', 'Doctor referral', 'Hospital referral', 'BNI referral', 'Google', 'Social media', 'Existing family'],
    staffRoles: ['Staff Nurse', 'GNM Nurse', 'ANM Nurse', 'Caretaker', 'Attendant', 'Physiotherapist', 'Doctor'],
    pipelineName: 'Sales Pipeline',
    stages: DEFAULT_STAGES,
    catalog: [
      { name: 'Caretaker — 24-hour shift', unit: 'day' },
      { name: 'Caretaker — 12-hour shift', unit: 'day' },
      { name: 'Staff nurse — 24-hour shift', unit: 'day' },
      { name: 'Staff nurse — 12-hour shift', unit: 'day' },
      { name: 'Nursing visit', unit: 'visit' },
      { name: 'Physiotherapy session', unit: 'session' },
      { name: 'Doctor home visit', unit: 'visit' },
      { name: 'Lab sample collection', unit: 'visit' },
      { name: 'ICU setup at home', unit: 'day' },
    ],
    defaultTaxPct: 0,
  },
  beauty_retail: {
    id: 'beauty_retail',
    label: 'Cosmetics & retail',
    description: 'Customers, retailers and distributors, an order pipeline, a product catalogue, quotes and invoices.',
    accent: '#b4537a',
    terms: {
      ...SALES_TERMS,
      contact: 'Customer',
      contacts: 'Customers',
      company: 'Retailer',
      companies: 'Retailers & distributors',
      deal: 'Order',
      deals: 'Orders',
    },
    modules: ['contacts', 'companies', 'deals', 'tasks', 'calendar', 'products', 'quotes', 'invoices', 'reports'],
    services: [],
    serviceAreas: [],
    leadSources: ['Instagram', 'WhatsApp', 'Website', 'Retail store', 'Distributor', 'Exhibition', 'Referral'],
    staffRoles: ['Sales executive', 'Store manager', 'Distributor'],
    pipelineName: 'Order Pipeline',
    stages: [
      { name: 'Enquiry', probability: 0.1, color: 'var(--color-stage-1)' },
      { name: 'Sample sent', probability: 0.3, color: 'var(--color-stage-2)' },
      { name: 'Negotiation', probability: 0.6, color: 'var(--color-stage-4)' },
      { name: 'Order confirmed', probability: 0.9, color: 'var(--color-stage-5)' },
      { name: 'Delivered', probability: 1, color: 'var(--color-stage-3)', isWon: true },
      { name: 'Lost', probability: 0, color: 'var(--color-stage-6)', isLost: true },
    ],
    catalog: [],
    defaultTaxPct: 18,
  },
  sales: {
    id: 'sales',
    label: 'General sales CRM',
    description: 'Contacts, companies, a deal pipeline, tasks, quotes and invoices — for any business that sells.',
    accent: '#2347d6',
    terms: SALES_TERMS,
    modules: ['contacts', 'companies', 'deals', 'tasks', 'calendar', 'products', 'quotes', 'invoices', 'reports'],
    services: [],
    serviceAreas: [],
    leadSources: ['Website', 'Referral', 'Phone call', 'Email', 'Event', 'Social media'],
    staffRoles: ['Sales rep', 'Account manager'],
    pipelineName: 'Sales Pipeline',
    stages: DEFAULT_STAGES,
    catalog: [],
    defaultTaxPct: 18,
  },
};

export const PACK_LIST: IndustryPack[] = [PACKS.home_health, PACKS.beauty_retail, PACKS.sales];

export function modulesRecord(enabled: ModuleKey[]): Record<ModuleKey, boolean> {
  return Object.fromEntries(ALL_MODULES.map((m) => [m, enabled.includes(m)])) as Record<ModuleKey, boolean>;
}

export function settingsFromPack(id: IndustryId, overrides?: { accent?: string }): WorkspaceSettings {
  const p = PACKS[id];
  return {
    industry: id,
    brand: { accent: overrides?.accent ?? p.accent },
    terms: { ...p.terms },
    modules: modulesRecord(p.modules),
    services: [...p.services],
    serviceAreas: [...p.serviceAreas],
    leadSources: [...p.leadSources],
    staffRoles: [...p.staffRoles],
    defaultTaxPct: p.defaultTaxPct,
    business: {},
  };
}

/** Fills in anything a saved settings object is missing (older backups, new fields). */
export function normalizeSettings(s: Partial<WorkspaceSettings> | undefined, fallback: IndustryId = 'sales'): WorkspaceSettings {
  const base = settingsFromPack(s?.industry ?? fallback);
  return {
    ...base,
    ...s,
    brand: { ...base.brand, ...(s?.brand ?? {}) },
    terms: { ...base.terms, ...(s?.terms ?? {}) },
    modules: { ...base.modules, ...(s?.modules ?? {}) },
    business: { ...base.business, ...(s?.business ?? {}) },
  } as WorkspaceSettings;
}

export const ACCENT_SWATCHES: { name: string; hex: string }[] = [
  { name: 'Sage', hex: '#2f6a5b' },
  { name: 'Teal', hex: '#0f8a8a' },
  { name: 'Ocean', hex: '#2563eb' },
  { name: 'Royal', hex: '#2347d6' },
  { name: 'Indigo', hex: '#5b46d6' },
  { name: 'Rose', hex: '#b4537a' },
  { name: 'Coral', hex: '#d9583b' },
  { name: 'Amber', hex: '#b7791f' },
  { name: 'Graphite', hex: '#3d4a5c' },
];
