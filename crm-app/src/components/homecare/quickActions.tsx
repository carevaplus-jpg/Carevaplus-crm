import { CalendarPlus, CheckSquare, ClipboardList, HandCoins, HeartPulse, Inbox, Receipt, Stethoscope, UserRoundPlus } from 'lucide-react';
import type { ModuleKey, Terminology } from '@/types';
import type { QuickAddKind } from '@/store/ui';
import type { HomeSection, QuickAction } from '@/store/prefs';

export interface QuickActionDef {
  key: QuickAction;
  label: string;
  icon: typeof HeartPulse;
  /** Icon tint, from the app's own palette. */
  tone: string;
  module: ModuleKey;
  /** The record form it opens; payments have their own picker. */
  kind?: QuickAddKind;
}

/** Every shortcut a person can pin to the home screen, worded in the company's own terms. */
export function quickActionDefs(t: Terminology): QuickActionDef[] {
  return [
    { key: 'patient', label: `Add ${t.client.toLowerCase()}`, icon: HeartPulse, tone: 'bg-brand-50 text-brand-600', module: 'patients', kind: 'patient' },
    { key: 'visit', label: `Schedule ${t.visit.toLowerCase()}`, icon: CalendarPlus, tone: 'bg-sky-50 text-sky-600', module: 'schedule', kind: 'visit' },
    { key: 'enquiry', label: `New ${t.enquiry.toLowerCase()}`, icon: Inbox, tone: 'bg-violet-50 text-violet-600', module: 'enquiries', kind: 'enquiry' },
    { key: 'payment', label: 'Record payment', icon: HandCoins, tone: 'bg-success-50 text-success-600', module: 'invoices' },
    { key: 'caregiver', label: `Add ${t.staff.toLowerCase()}`, icon: Stethoscope, tone: 'bg-teal-50 text-teal-600', module: 'caregivers', kind: 'caregiver' },
    { key: 'assignment', label: `Start ${t.assignment.toLowerCase()}`, icon: ClipboardList, tone: 'bg-amber-50 text-amber-600', module: 'assignments', kind: 'assignment' },
    { key: 'task', label: 'Add task', icon: CheckSquare, tone: 'bg-rose-50 text-rose-600', module: 'tasks', kind: 'task' },
    { key: 'invoice', label: 'New invoice', icon: Receipt, tone: 'bg-warning-50 text-warning-600', module: 'invoices', kind: 'invoice' },
    { key: 'applicant', label: 'Add applicant', icon: UserRoundPlus, tone: 'bg-indigo-50 text-indigo-600', module: 'hiring', kind: 'applicant' },
  ];
}

/** Where each "new" form lives, matching the + menu in the top bar. */
export const CREATE_ROUTES: Record<QuickAddKind, string> = {
  contact: '/contacts',
  company: '/companies',
  deal: '/deals',
  task: '/tasks',
  quote: '/quotes',
  patient: '/patients',
  enquiry: '/enquiries',
  caregiver: '/caregivers',
  assignment: '/assignments',
  visit: '/schedule',
  invoice: '/invoices',
  applicant: '/hiring',
};

/** Names for the home cards, used in Personalize. */
export function homeSectionLabel(s: HomeSection, t: Terminology): string {
  switch (s) {
    case 'visits':
      return `Today's ${t.visits.toLowerCase()}`;
    case 'followUps':
      return `${t.enquiries} to follow up`;
    case 'money':
      return 'Money to collect';
    case 'onDuty':
      return `${t.staffPlural} on duty`;
    case 'tasks':
      return 'Your tasks';
    case 'documents':
      return 'Documents to check';
  }
}
