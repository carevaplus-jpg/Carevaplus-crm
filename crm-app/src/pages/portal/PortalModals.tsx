import { useMemo, useState } from 'react';
import { CalendarCheck, ChevronLeft, ChevronRight, Trash2 } from 'lucide-react';
import { useStore } from '@/store';
import { useOrgId } from '@/store/selectors';
import { useTerms } from '@/store/homecare';
import { localDate, money } from '@/lib/format';
import { uid, nowIso } from '@/lib/id';
import { hapticNotification } from '@/lib/native';
import {
  DUTY_HOURS,
  DUTY_SHIFT,
  SHIFT_START,
  defaultCaregiverId,
  defaultPatientAmount,
  defaultStaffPay,
  endTimeFor,
  monthDates,
  monthLabel,
  shiftMonth,
} from '@/lib/portal';
import type { Assignment, Caregiver, DutyHours, DutyShift, Patient, PortalEntry } from '@/types';
import { Button, Input, Modal, Select, Textarea, cn, confirm } from '@/ui';

interface DutyForm {
  caregiverId: string;
  hours: DutyHours;
  shift: DutyShift;
  startTime: string;
  endTime: string;
  patientAmount: string;
  staffPay: string;
  notes: string;
}

/** The shared fields: staff, timing (12 / 24 hours), shift (day / night), times and amounts. */
function DutyFields({
  f,
  setF,
  caregivers,
  onStaffOrHours,
  perDay,
}: {
  f: DutyForm;
  setF: (fn: (s: DutyForm) => DutyForm) => void;
  caregivers: Caregiver[];
  onStaffOrHours: (next: DutyForm, what: 'staff' | 'hours') => DutyForm;
  perDay?: boolean;
}) {
  const t = useTerms();
  const change = (patch: Partial<DutyForm>, recalc?: 'staff' | 'hours') =>
    setF((s) => {
      let next = { ...s, ...patch };
      if (patch.hours || patch.shift || patch.startTime) next.endTime = endTimeFor(next.startTime, next.hours);
      if (patch.shift) {
        next.startTime = SHIFT_START[next.shift];
        next.endTime = endTimeFor(next.startTime, next.hours);
      }
      if (recalc) next = onStaffOrHours(next, recalc);
      return next;
    });

  return (
    <div className="space-y-3">
      <Select label={t.staff} value={f.caregiverId} onChange={(e) => change({ caregiverId: e.target.value }, 'staff')}>
        <option value="">No one set</option>
        {caregivers.map((c) => (
          <option key={c.id} value={c.id}>
            {c.name}
            {c.role ? ` · ${c.role}` : ''}
          </option>
        ))}
      </Select>
      <div className="grid grid-cols-2 gap-3">
        <Select label="Timing" value={f.hours} onChange={(e) => change({ hours: e.target.value as DutyHours }, 'hours')}>
          {(Object.keys(DUTY_HOURS) as DutyHours[]).map((h) => (
            <option key={h} value={h}>{DUTY_HOURS[h].label}</option>
          ))}
        </Select>
        <Select label="Shift" value={f.shift} onChange={(e) => change({ shift: e.target.value as DutyShift })}>
          {(Object.keys(DUTY_SHIFT) as DutyShift[]).map((s) => (
            <option key={s} value={s}>{DUTY_SHIFT[s].label}</option>
          ))}
        </Select>
      </div>
      <div className="grid grid-cols-2 gap-3">
        <Input label="Starts" type="time" value={f.startTime} onChange={(e) => change({ startTime: e.target.value })} />
        <Input label="Ends" type="time" value={f.endTime} onChange={(e) => change({ endTime: e.target.value })} hint={f.hours === '24h' || f.endTime <= f.startTime ? 'Next day' : undefined} />
      </div>
      <div className="grid grid-cols-2 gap-3">
        <Input label={perDay ? `${t.client} amount (per day)` : `${t.client} amount`} type="number" inputMode="numeric" min={0} value={f.patientAmount} onChange={(e) => change({ patientAmount: e.target.value })} icon={<span className="text-[13px]">₹</span>} />
        <Input label={perDay ? `${t.staff} pay (per day)` : `${t.staff} pay`} type="number" inputMode="numeric" min={0} value={f.staffPay} onChange={(e) => change({ staffPay: e.target.value })} icon={<span className="text-[13px]">₹</span>} />
      </div>
    </div>
  );
}

function useDefaults(patient: Patient, entries: PortalEntry[], assignments: Assignment[], caregivers: Caregiver[], date: string) {
  const byId = useMemo(() => Object.fromEntries(caregivers.map((c) => [c.id, c])), [caregivers]);
  /** Fill in amounts for the chosen staff member and timing. */
  const recalc = (f: DutyForm, what: 'staff' | 'hours' = 'hours'): DutyForm => ({
    ...f,
    patientAmount: what === 'hours' ? String(defaultPatientAmount(entries, assignments, patient.id, date, f.hours) || '') : f.patientAmount,
    staffPay: String(defaultStaffPay(entries, byId[f.caregiverId], f.hours) || ''),
  });
  const initial = (): DutyForm => {
    const last = [...entries].filter((e) => e.patientId === patient.id).sort((a, b) => b.date.localeCompare(a.date))[0];
    const hours: DutyHours = last?.hours ?? '24h';
    const shift: DutyShift = last?.shift ?? 'day';
    const startTime = last?.startTime ?? SHIFT_START[shift];
    const caregiverId = last?.caregiverId ?? defaultCaregiverId(assignments, patient.id, date) ?? '';
    return recalc({ caregiverId, hours, shift, startTime, endTime: endTimeFor(startTime, hours), patientAmount: '', staffPay: '', notes: '' });
  };
  return { recalc, initial };
}

const toEntry = (f: DutyForm, base: { id: string; orgId: string; patientId: string; date: string; createdAt?: string }): PortalEntry => ({
  ...base,
  caregiverId: f.caregiverId || undefined,
  hours: f.hours,
  shift: f.shift,
  startTime: f.startTime,
  endTime: f.endTime,
  patientAmount: Number(f.patientAmount) || 0,
  staffPay: Number(f.staffPay) || 0,
  notes: f.notes.trim() || undefined,
  createdAt: base.createdAt ?? nowIso(),
  updatedAt: nowIso(),
});

// ── Add many dates from a calendar ────────────────────────────────────────

export function AddDatesModal({ patient, month: startMonth, entries, assignments, caregivers, onClose }: { patient: Patient; month: string; entries: PortalEntry[]; assignments: Assignment[]; caregivers: Caregiver[]; onClose: () => void }) {
  const orgId = useOrgId();
  const upsert = useStore((s) => s.upsert);
  const notify = useStore((s) => s.notify);
  const [month, setMonth] = useState(startMonth);
  const [picked, setPicked] = useState<Set<string>>(new Set());
  const { recalc, initial } = useDefaults(patient, entries, assignments, caregivers, `${startMonth}-01`);
  const [f, setF] = useState<DutyForm>(initial);

  const dates = monthDates(month);
  const logged = useMemo(() => new Set(entries.filter((e) => e.patientId === patient.id).map((e) => e.date)), [entries, patient.id]);
  const loggedThisMonth = dates.filter((d) => logged.has(d)).length;
  const newDays = [...picked].filter((d) => d.startsWith(month) && !logged.has(d)).length;
  const firstWeekday = new Date(`${month}-01T00:00:00`).getDay(); // 0 = Sunday
  const today = localDate();

  const toggle = (d: string) =>
    setPicked((s) => {
      const n = new Set(s);
      if (n.has(d)) n.delete(d);
      else n.add(d);
      return n;
    });
  const selectAll = () => setPicked((s) => new Set([...s, ...dates.filter((d) => !logged.has(d))]));
  const clearMonth = () => setPicked((s) => new Set([...s].filter((d) => !d.startsWith(month))));

  const add = () => {
    const list = [...picked].sort();
    for (const date of list) upsert('portalEntries', toEntry(f, { id: uid('pe_'), orgId, patientId: patient.id, date }));
    hapticNotification();
    notify({ kind: 'success', title: `Added ${list.length} ${list.length === 1 ? 'day' : 'days'} for ${patient.name}`, subtitle: `${DUTY_HOURS[f.hours].label} · ${DUTY_SHIFT[f.shift].label}` });
    onClose();
  };

  const total = picked.size;
  const amount = (Number(f.patientAmount) || 0) * total;
  const pay = (Number(f.staffPay) || 0) * total;

  return (
    <Modal
      open
      onClose={onClose}
      width={480}
      title={`Add dates · ${patient.name}`}
      footer={
        <>
          <Button variant="ghost" className="mr-auto" onClick={onClose}>Cancel</Button>
          <Button variant="primary" icon={<CalendarCheck className="size-4" />} disabled={total === 0} onClick={add}>
            Add {total} {total === 1 ? 'day' : 'days'}
          </Button>
        </>
      }
    >
      <div className="flex items-center justify-between mb-2">
        <button onClick={() => setMonth(shiftMonth(month, -1))} aria-label="Previous month" className="h-8 w-8 rounded-full hover:bg-black/5 flex items-center justify-center text-brand-600"><ChevronLeft className="size-5" /></button>
        <span className="text-sm font-semibold text-ink-900">{monthLabel(month)}</span>
        <button onClick={() => setMonth(shiftMonth(month, 1))} aria-label="Next month" className="h-8 w-8 rounded-full hover:bg-black/5 flex items-center justify-center text-brand-600"><ChevronRight className="size-5" /></button>
      </div>

      <div className="grid grid-cols-7 gap-1 text-center text-[11px] font-semibold text-ink-400 mb-1">
        {['S', 'M', 'T', 'W', 'T', 'F', 'S'].map((d, i) => (
          <span key={i}>{d}</span>
        ))}
      </div>
      <div className="grid grid-cols-7 gap-1">
        {Array.from({ length: firstWeekday }, (_, i) => (
          <span key={`b${i}`} />
        ))}
        {dates.map((d) => {
          const on = picked.has(d);
          const has = logged.has(d);
          return (
            <button
              key={d}
              type="button"
              aria-pressed={on}
              aria-label={`${d}${has ? ', already has a duty' : ''}`}
              onClick={() => toggle(d)}
              className={cn(
                'relative h-10 rounded-xl text-[14px] font-semibold tabular-nums transition-all press-scale',
                on ? 'bg-brand-600 text-white shadow-card' : has ? 'bg-brand-50 text-brand-700 ring-1 ring-inset ring-brand-200' : 'bg-white/70 text-ink-800 ring-1 ring-inset ring-black/[0.06] hover:bg-white',
                d === today && !on && 'ring-2 ring-brand-400',
              )}
            >
              {Number(d.slice(8))}
              {has && <span className={cn('absolute bottom-1 left-1/2 -translate-x-1/2 h-1 w-1 rounded-full', on ? 'bg-white' : 'bg-brand-500')} />}
            </button>
          );
        })}
      </div>

      <div className="flex items-center justify-between gap-2 mt-2 mb-4 text-[12px]">
        <span className="text-ink-500">
          {loggedThisMonth} service {loggedThisMonth === 1 ? 'day' : 'days'} logged · {newDays} new picked · {loggedThisMonth + newDays} after adding
        </span>
        <span className="flex gap-2 shrink-0">
          <button className="text-brand-600 font-semibold" onClick={selectAll}>Whole month</button>
          <button className="text-ink-500 font-semibold" onClick={clearMonth}>Clear</button>
        </span>
      </div>

      <DutyFields f={f} setF={setF} caregivers={caregivers} onStaffOrHours={recalc} perDay />

      {total > 0 && (
        <p className="text-[13px] text-ink-600 mt-3">
          {total} {total === 1 ? 'day' : 'days'}: patient {money(amount)} · staff {money(pay)} · difference <span className={cn('font-semibold', amount - pay >= 0 ? 'text-success-600' : 'text-danger-600')}>{money(amount - pay)}</span>
        </p>
      )}
    </Modal>
  );
}

// ── Add or change one duty ────────────────────────────────────────────────

export function EntryModal({ patient, date: startDate, entry, entries, assignments, caregivers, onClose }: { patient: Patient; date: string; entry?: PortalEntry; entries: PortalEntry[]; assignments: Assignment[]; caregivers: Caregiver[]; onClose: () => void }) {
  const orgId = useOrgId();
  const upsert = useStore((s) => s.upsert);
  const remove = useStore((s) => s.remove);
  const [date, setDate] = useState(entry?.date ?? startDate);
  const { recalc, initial } = useDefaults(patient, entries, assignments, caregivers, date);
  const [f, setF] = useState<DutyForm>(() =>
    entry
      ? { caregiverId: entry.caregiverId ?? '', hours: entry.hours, shift: entry.shift, startTime: entry.startTime, endTime: entry.endTime, patientAmount: String(entry.patientAmount || ''), staffPay: String(entry.staffPay || ''), notes: entry.notes ?? '' }
      : initial(),
  );

  const save = () => {
    upsert('portalEntries', toEntry(f, { id: entry?.id ?? uid('pe_'), orgId, patientId: patient.id, date, createdAt: entry?.createdAt }));
    onClose();
  };

  const del = async () => {
    if (!entry) return;
    if (await confirm({ title: 'Remove this duty?', body: 'It comes off the month sheet and the totals.', danger: true, confirmLabel: 'Remove' })) {
      remove('portalEntries', entry.id);
      onClose();
    }
  };

  return (
    <Modal
      open
      onClose={onClose}
      title={entry ? 'Duty' : 'Add duty'}
      footer={
        <>
          {entry && <Button variant="ghost" className="mr-auto text-danger-600" icon={<Trash2 className="size-4" />} onClick={del}>Remove</Button>}
          <Button onClick={onClose}>Cancel</Button>
          <Button variant="primary" onClick={save} disabled={!date}>Save</Button>
        </>
      }
    >
      <div className="space-y-3">
        <Input label="Date" type="date" value={date} onChange={(e) => setDate(e.target.value)} />
        <DutyFields f={f} setF={setF} caregivers={caregivers} onStaffOrHours={recalc} />
        <Textarea label="Notes" value={f.notes} onChange={(e) => setF((s) => ({ ...s, notes: e.target.value }))} placeholder="Leave, swap, extra hours…" className="min-h-[64px]" />
      </div>
    </Modal>
  );
}
