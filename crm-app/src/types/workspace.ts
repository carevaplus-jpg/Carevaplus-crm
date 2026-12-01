/**
 * Company (workspace) settings. Everything that makes the CRM look and speak
 * like a particular business lives here: the industry pack, brand colour and
 * logo, the words used for records ("Patient" vs "Customer"), which modules
 * are switched on, and the pick-lists (services, areas, lead sources, roles).
 * Switching company swaps the whole object, so the interface changes with it.
 */

export type IndustryId = 'home_health' | 'beauty_retail' | 'sales';

export type ModuleKey =
  | 'patients'
  | 'enquiries'
  | 'caregivers'
  | 'assignments'
  | 'schedule'
  | 'payroll'
  | 'hiring'
  | 'partners'
  | 'documents'
  | 'contacts'
  | 'companies'
  | 'deals'
  | 'quotes'
  | 'tasks'
  | 'calendar'
  | 'products'
  | 'invoices'
  | 'reports';

export interface Terminology {
  client: string;
  clients: string;
  staff: string;
  staffPlural: string;
  enquiry: string;
  enquiries: string;
  assignment: string;
  assignments: string;
  visit: string;
  visits: string;
  product: string;
  products: string;
  contact: string;
  contacts: string;
  company: string;
  companies: string;
  deal: string;
  deals: string;
}

export interface Brand {
  /** Primary accent colour (hex). The whole UI palette is derived from it. */
  accent: string;
  /** Small square logo, stored as a data URL (resized on upload). */
  logoDataUrl?: string;
  tagline?: string;
}

export interface BusinessDetails {
  phone?: string;
  email?: string;
  address?: string;
  gstin?: string;
}

export interface WorkspaceSettings {
  industry: IndustryId;
  brand: Brand;
  terms: Terminology;
  modules: Record<ModuleKey, boolean>;
  services: string[];
  serviceAreas: string[];
  leadSources: string[];
  staffRoles: string[];
  defaultTaxPct: number;
  business: BusinessDetails;
}
