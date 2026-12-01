/**
 * Patient portal helpers: duty timings, default amounts and the monthly
 * sheet maths (service-day count, patient amount vs staff salary).
 * Kept free of React so the numbers are easy to check.
 */
import type { Assignment, Caregiver, DutyHours, DutyShift, PortalEntry, ShiftType } from '@/types';

export const DUTY_HOURS: Record<DutyHours, { label: string; hours: number }> = {
  '12h': { label: '12 hours', hours: 12 },
  '24h': { label: '24 hours', hours: 24 },
};

export const DUTY_SHIFT: Record<DutyShift, { label: string; short: string }> = {
  day: { label: 'Day shift', short: 'Day' },
  night: { label: 'Night shift', short: 'Night' },
};

/** Usual start time for a shift: day duty from 8 AM, night duty from 8 PM. */
export const SHIFT_START: Record<DutyShift, string> = { day: '08:00', night: '20:00' };

/** End time for a duty that starts at `start` and runs `hours` hours. */
export function endTimeFor(start: string, hours: DutyHours): string {
  const [h, m] = start.split(':').map(Number);
  if (Number.isNaN(h)) return start;
  const end = (h + DUTY_HOURS[hours].hours) % 24;
  return `${String(end).padStart(2, '0')}:${String(m || 0).padStart(2, '0')}`;
}

/** "8:00 AM" from "08:00". */
export function fmtClock(hhmm: string): string {
  const [h, m] = hhmm.split(':').map(Number);
  if (Number.isNaN(h)) return hhmm;
  const ampm = h >= 12 ? 'PM' : 'AM';
  const h12 = h % 12 === 0 ? 12 : h % 12;
  return `${h12}:${String(m || 0).padStart(2, '0')}\u00a0${ampm}`; // non-breaking, so a time never splits across lines
}

/** "8:00 AM – 8:00 PM", or "8:00 PM – 8:00 AM next day" for a night duty. */
export function fmtTiming(e: Pick<PortalEntry, 'startTime' | 'endTime' | 'hours'>): string {
  // A 24-hour duty plainly ends the next day; flag only a shorter one that crosses midnight.
  const crosses = e.hours !== '24h' && e.endTime <= e.startTime;
  return `${fmtClock(e.startTime)} – ${fmtClock(e.endTime)}${crosses ? ' next day' : ''}`;
}

// ── Dates ─────────────────────────────────────────────────────────────────

export function daysInMonth(month: string): number {
  const [y, m] = month.split('-').map(Number);
  return new Date(y, m, 0).getDate();
}

/** Every date of a month, YYYY-MM-DD. */
export function monthDates(month: string): string[] {
  const n = daysInMonth(month);
  return Array.from({ length: n }, (_, i) => `${month}-${String(i + 1).padStart(2, '0')}`);
}

export function weekdayShort(date: string): string {
  return new Date(date + 'T00:00:00').toLocaleDateString('en-IN', { weekday: 'short' });
}

export function shiftMonth(month: string, n: number): string {
  const [y, m] = month.split('-').map(Number);
  const d = new Date(y, m - 1 + n, 1);
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}`;
}

export function monthLabel(month: string): string {
  return new Date(`${month}-01T00:00:00`).toLocaleDateString('en-IN', { month: 'long', year: 'numeric' });
}

// ── Default amounts ───────────────────────────────────────────────────────

const ASSIGNMENT_HOURS: Partial<Record<ShiftType, number>> = { '24h': 24, '12h_day': 12, '12h_night': 12, '8h': 8 };

/** The patient's assignment that covers `date`, preferring an active one. */
export function assignmentOn(assignments: Assignment[], patientId: string, date: string): Assignment | undefined {
  const covering = assignments.filter(
    (a) => a.patientId === patientId && a.status !== 'cancelled' && a.startDate.slice(0, 10) <= date && (!a.endDate || a.endDate.slice(0, 10) >= date),
  );
  return covering.find((a) => a.status === 'active') ?? covering[0] ?? assignments.find((a) => a.patientId === patientId && a.status === 'active');
}

/**
 * What to charge the patient for one duty, before the user changes it:
 * the last amount used for this patient and timing, else the assignment's
 * daily rate scaled to the duty's hours (a 24-hour rate halves for 12 hours).
 */
export function defaultPatientAmount(entries: PortalEntry[], assignments: Assignment[], patientId: string, date: string, hours: DutyHours): number {
  const last = latest(entries.filter((e) => e.patientId === patientId && e.hours === hours));
  if (last) return last.patientAmount;
  const a = assignmentOn(assignments, patientId, date);
  if (!a) return 0;
  const base = ASSIGNMENT_HOURS[a.shiftType];
  if (!base) return a.dailyRate;
  return Math.round((a.dailyRate / base) * DUTY_HOURS[hours].hours);
}

/** What to pay the staff member for one duty: the last amount used for them at this timing, else their daily pay. */
export function defaultStaffPay(entries: PortalEntry[], caregiver: Caregiver | undefined, hours: DutyHours): number {
  if (!caregiver) return 0;
  const last = latest(entries.filter((e) => e.caregiverId === caregiver.id && e.hours === hours));
  if (last) return last.staffPay;
  return caregiver.dailyPay ?? 0;
}

/** The staff member on the patient's assignment that day, if there is one. */
export function defaultCaregiverId(assignments: Assignment[], patientId: string, date: string): string | undefined {
  return assignmentOn(assignments, patientId, date)?.caregiverIds[0];
}

function latest(list: PortalEntry[]): PortalEntry | undefined {
  return list.reduce<PortalEntry | undefined>((best, e) => (!best || e.date > best.date || (e.date === best.date && e.updatedAt > best.updatedAt) ? e : best), undefined);
}

// ── Month sheet maths ─────────────────────────────────────────────────────

export interface StaffLine {
  caregiverId?: string;
  duties: number;
  days: number;
  pay: number;
}

export interface MonthSummary {
  /** Dates in the month with at least one duty. */
  serviceDays: number;
  /** Number of duty lines (two 12-hour shifts on one date count as two). */
  duties: number;
  hours: number;
  patientAmount: number;
  staffSalary: number;
  /** Patient amount minus staff salary. */
  difference: number;
  /** Day number for each date that has service: the 1st service day, the 2nd… */
  dayNumber: Record<string, number>;
  byStaff: StaffLine[];
}

export function summarize(entries: PortalEntry[]): MonthSummary {
  const dates = [...new Set(entries.map((e) => e.date))].sort();
  const dayNumber: Record<string, number> = {};
  dates.forEach((d, i) => (dayNumber[d] = i + 1));

  const staff = new Map<string, { caregiverId?: string; duties: number; dates: Set<string>; pay: number }>();
  for (const e of entries) {
    const key = e.caregiverId ?? '';
    const s = staff.get(key) ?? { caregiverId: e.caregiverId, duties: 0, dates: new Set<string>(), pay: 0 };
    s.duties += 1;
    s.dates.add(e.date);
    s.pay += e.staffPay;
    staff.set(key, s);
  }

  const patientAmount = entries.reduce((s, e) => s + e.patientAmount, 0);
  const staffSalary = entries.reduce((s, e) => s + e.staffPay, 0);
  return {
    serviceDays: dates.length,
    duties: entries.length,
    hours: entries.reduce((s, e) => s + DUTY_HOURS[e.hours].hours, 0),
    patientAmount,
    staffSalary,
    difference: patientAmount - staffSalary,
    dayNumber,
    byStaff: [...staff.values()].map((s) => ({ caregiverId: s.caregiverId, duties: s.duties, days: s.dates.size, pay: s.pay })).sort((a, b) => b.pay - a.pay),
  };
}

/** Entries of one month (YYYY-MM), optionally for one patient, in date then start-time order. */
export function entriesFor(entries: PortalEntry[], month: string, patientId?: string): PortalEntry[] {
  return entries
    .filter((e) => e.date.startsWith(month) && (!patientId || e.patientId === patientId))
    .sort((a, b) => a.date.localeCompare(b.date) || a.startTime.localeCompare(b.startTime));
}
