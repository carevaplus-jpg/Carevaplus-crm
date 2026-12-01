import type { Assignment, Invoice, LineItem } from '@/types';
import { SHIFT_TYPE } from './status';
import { nextCode } from './workspace';
import { uid } from './id';
import { localDate } from './format';

export function nextInvoiceNumber(invoices: Record<string, Invoice> | Invoice[]): string {
  const list = Array.isArray(invoices) ? invoices : Object.values(invoices);
  return nextCode(list.map((i) => i.number), 'INV');
}

/** Days of an assignment that fall inside [from, to], both inclusive. */
export function assignmentDaysIn(a: Assignment, from: string, to: string): number {
  const start = a.startDate.slice(0, 10) > from ? a.startDate.slice(0, 10) : from;
  const endCap = a.endDate ? a.endDate.slice(0, 10) : to;
  const end = endCap < to ? endCap : to;
  if (end < start) return 0;
  const ms = new Date(end + 'T00:00:00').getTime() - new Date(start + 'T00:00:00').getTime();
  return Math.round(ms / 86400000) + 1;
}

/** The first and last day of the month holding `date` (YYYY-MM-DD). */
export function monthRange(date = localDate()): { from: string; to: string } {
  const [y, m] = date.split('-').map(Number);
  const last = new Date(y, m, 0).getDate();
  return { from: `${y}-${String(m).padStart(2, '0')}-01`, to: `${y}-${String(m).padStart(2, '0')}-${String(last).padStart(2, '0')}` };
}

/** A bill line for an assignment over a period: days × daily rate. */
export function assignmentLine(a: Assignment, from: string, to: string): LineItem {
  const days = assignmentDaysIn(a, from, to);
  const fmt = (d: string) => new Date(d + 'T00:00:00').toLocaleDateString('en-IN', { day: 'numeric', month: 'short' });
  return {
    id: uid('li_'),
    name: `${a.service ?? 'Home care'} · ${SHIFT_TYPE[a.shiftType].label} (${fmt(from)} – ${fmt(to)})`,
    qty: days,
    unitPrice: a.dailyRate,
    discountPct: 0,
  };
}
