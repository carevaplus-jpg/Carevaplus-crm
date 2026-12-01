import { useMemo } from 'react';
import { useStore } from './index';
import { values, lineItemsTotal } from './selectors';
import { localDate } from '@/lib/format';
import type {
  Applicant,
  Assignment,
  CareDocument,
  Caregiver,
  CarePlan,
  Enquiry,
  Invoice,
  ModuleKey,
  Partner,
  Patient,
  Payment,
  PayrollEntry,
  PortalEntry,
  Terminology,
  Visit,
  WorkspaceSettings,
} from '@/types';

const byUpdated = <T extends { updatedAt: string }>(a: T, b: T) => b.updatedAt.localeCompare(a.updatedAt);

// ── Company settings ──────────────────────────────────────────────────────

export function useSettings(): WorkspaceSettings {
  return useStore((s) => s.settings);
}
export function useTerms(): Terminology {
  return useStore((s) => s.settings.terms);
}
export function useModules(): Record<ModuleKey, boolean> {
  return useStore((s) => s.settings.modules);
}
export function useModule(key: ModuleKey): boolean {
  return useStore((s) => s.settings.modules[key] === true);
}
export function useIsHomeCare(): boolean {
  return useStore((s) => s.settings.modules.patients === true);
}

// ── Collections ───────────────────────────────────────────────────────────

export function usePatients(): Patient[] {
  const r = useStore((s) => s.data.patients);
  return useMemo(() => values(r).sort(byUpdated), [r]);
}
export function usePatient(id?: string): Patient | undefined {
  return useStore((s) => (id ? s.data.patients[id] : undefined));
}

export function useEnquiries(): Enquiry[] {
  const r = useStore((s) => s.data.enquiries);
  return useMemo(() => values(r).sort((a, b) => b.enquiryDate.localeCompare(a.enquiryDate) || byUpdated(a, b)), [r]);
}
export function useEnquiry(id?: string): Enquiry | undefined {
  return useStore((s) => (id ? s.data.enquiries[id] : undefined));
}

export function useCaregivers(): Caregiver[] {
  const r = useStore((s) => s.data.caregivers);
  return useMemo(() => values(r).sort((a, b) => a.name.localeCompare(b.name)), [r]);
}
export function useCaregiver(id?: string): Caregiver | undefined {
  return useStore((s) => (id ? s.data.caregivers[id] : undefined));
}

export function useAssignments(): Assignment[] {
  const r = useStore((s) => s.data.assignments);
  return useMemo(() => values(r).sort((a, b) => b.startDate.localeCompare(a.startDate)), [r]);
}
export function useAssignment(id?: string): Assignment | undefined {
  return useStore((s) => (id ? s.data.assignments[id] : undefined));
}

export function useVisits(): Visit[] {
  const r = useStore((s) => s.data.visits);
  return useMemo(() => values(r).sort((a, b) => a.scheduledAt.localeCompare(b.scheduledAt)), [r]);
}

export function useCarePlans(): CarePlan[] {
  const r = useStore((s) => s.data.carePlans);
  return useMemo(() => values(r).sort(byUpdated), [r]);
}

export function usePayments(): Payment[] {
  const r = useStore((s) => s.data.payments);
  return useMemo(() => values(r).sort((a, b) => b.date.localeCompare(a.date)), [r]);
}

export function usePayroll(): PayrollEntry[] {
  const r = useStore((s) => s.data.payroll);
  return useMemo(() => values(r).sort((a, b) => b.month.localeCompare(a.month) || byUpdated(a, b)), [r]);
}

export function useApplicants(): Applicant[] {
  const r = useStore((s) => s.data.applicants);
  return useMemo(() => values(r).sort(byUpdated), [r]);
}

export function usePartners(): Partner[] {
  const r = useStore((s) => s.data.partners);
  return useMemo(() => values(r).sort((a, b) => a.name.localeCompare(b.name)), [r]);
}

export function useDocuments(): CareDocument[] {
  const r = useStore((s) => s.data.documents);
  return useMemo(() => values(r).sort(byUpdated), [r]);
}

export function usePortalEntries(): PortalEntry[] {
  const r = useStore((s) => s.data.portalEntries);
  return useMemo(() => values(r ?? {}).sort((a, b) => a.date.localeCompare(b.date) || a.startTime.localeCompare(b.startTime)), [r]);
}

// ── Money helpers ─────────────────────────────────────────────────────────

export function invoiceTotal(inv: Invoice): number {
  return lineItemsTotal(inv.items, inv.taxPct).total;
}

export function paidOn(invoiceId: string, payments: Payment[]): number {
  return payments.filter((p) => p.invoiceId === invoiceId).reduce((s, p) => s + p.amount, 0);
}

/** Balance still owed on an invoice; void invoices owe nothing. */
export function invoiceBalance(inv: Invoice, payments: Payment[]): number {
  if (inv.status === 'void' || inv.status === 'draft') return 0;
  return Math.max(0, invoiceTotal(inv) - paidOn(inv.id, payments));
}

/** Status after payments: paid in full, part paid, overdue, or as set. */
export function derivedInvoiceStatus(inv: Invoice, payments: Payment[], today = localDate()): Invoice['status'] {
  if (inv.status === 'void' || inv.status === 'draft') return inv.status;
  const total = invoiceTotal(inv);
  const paid = paidOn(inv.id, payments);
  if (total > 0 && paid >= total) return 'paid';
  if (inv.status === 'paid' && payments.every((p) => p.invoiceId !== inv.id)) return 'paid'; // marked paid before payments were logged
  if (inv.dueDate.slice(0, 10) < today) return 'overdue';
  if (paid > 0) return 'partial';
  return inv.status;
}

/** Inclusive day count between two ISO dates (or start → today when open). */
export function daysBetween(start: string, end?: string): number {
  const a = new Date(start.slice(0, 10) + 'T00:00:00');
  const b = end ? new Date(end.slice(0, 10) + 'T00:00:00') : new Date(localDate() + 'T00:00:00');
  return Math.max(0, Math.round((b.getTime() - a.getTime()) / 86400000) + 1);
}

export function assignmentCost(a: Assignment, caregivers: Record<string, Caregiver>): number {
  return a.caregiverIds.reduce((s, id) => s + (caregivers[id]?.dailyPay ?? 0), 0);
}

export function payrollNet(p: PayrollEntry): number {
  return Math.max(0, p.workingDays * p.dailyPay - p.advance - p.deductions);
}
