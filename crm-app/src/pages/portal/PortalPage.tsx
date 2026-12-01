import { useMemo, useState } from 'react';
import { useSearchParams, Link } from 'react-router-dom';
import { CalendarPlus, ChevronLeft, ChevronRight, ClipboardCheck, Plus, Scale } from 'lucide-react';
import { useAssignments, useCaregivers, usePatients, usePortalEntries, useTerms } from '@/store/homecare';
import { localDate, localMonth, money } from '@/lib/format';
import { DUTY_HOURS, DUTY_SHIFT, entriesFor, fmtTiming, monthDates, monthLabel, shiftMonth, summarize, weekdayShort } from '@/lib/portal';
import type { Caregiver, PortalEntry } from '@/types';
import { Avatar, Badge, Button, Card, CardHeader, EmptyState, PageHeader, PageShell, Select, cn } from '@/ui';
import { GroupedList, ListRow, Stat } from '../homecare/shared';
import { AddDatesModal, EntryModal } from './PortalModals';

const ALL = '__all__';

/**
 * Patient portal: a month sheet per patient with one row for every date —
 * who was on duty, the timing (12 or 24 hours) and the shift (day or night) —
 * plus the month's count of service days and what the patient is charged
 * against what the staff are paid.
 */
export function PortalPage() {
  const t = useTerms();
  const patients = usePatients();
  const caregivers = useCaregivers();
  const assignments = useAssignments();
  const entries = usePortalEntries();
  const [params, setParams] = useSearchParams();
  const [month, setMonth] = useState(localMonth());
  const [adding, setAdding] = useState(false);
  const [editing, setEditing] = useState<{ entry?: PortalEntry; date: string } | undefined>();

  const listed = useMemo(() => patients.filter((p) => p.status !== 'discharged' || entries.some((e) => e.patientId === p.id)), [patients, entries]);
  const requested = params.get('patient');
  const patientId = requested === ALL ? ALL : (requested && patients.some((p) => p.id === requested) ? requested : listed[0]?.id) ?? ALL;
  const patient = patients.find((p) => p.id === patientId);
  const staffById = useMemo(() => Object.fromEntries(caregivers.map((c) => [c.id, c])), [caregivers]);

  const pick = (id: string) => setParams(id ? { patient: id } : {}, { replace: true });

  if (patients.length === 0) {
    return (
      <PageShell>
        <PageHeader title={`${t.client} portal`} subtitle="Daily duty sheet for each month" />
        <EmptyState
          icon={ClipboardCheck}
          title={`Add a ${t.client.toLowerCase()} first`}
          body={`The portal keeps a month sheet for each ${t.client.toLowerCase()}: date, ${t.staff.toLowerCase()}, timing and shift.`}
          action={<Link to="/patients"><Button variant="primary">Go to {t.clients.toLowerCase()}</Button></Link>}
        />
      </PageShell>
    );
  }

  return (
    <PageShell>
      <PageHeader
        title={`${t.client} portal`}
        subtitle={`Date, ${t.staff.toLowerCase()}, timing and shift for every day of service`}
        action={patient && <Button variant="primary" icon={<CalendarPlus className="size-4" />} onClick={() => setAdding(true)}>Add dates</Button>}
      />

      <div className="flex flex-col sm:flex-row sm:items-end gap-3 mb-4">
        <div className="sm:w-72">
          <Select label={t.client} value={patientId} onChange={(e) => pick(e.target.value)}>
            <option value={ALL}>All {t.clients.toLowerCase()}: monthly comparison</option>
            {listed.map((p) => (
              <option key={p.id} value={p.id}>
                {p.name}
                {p.code ? ` (${p.code})` : ''}
              </option>
            ))}
          </Select>
        </div>
        <MonthSwitcher month={month} onChange={setMonth} />
      </div>

      {patient ? (
        <PatientSheet
          patientId={patient.id}
          month={month}
          entries={entriesFor(entries, month, patient.id)}
          staffById={staffById}
          staffWord={t.staff}
          clientWord={t.client}
          onEdit={(entry, date) => setEditing({ entry, date })}
        />
      ) : (
        <AllPatients clientWord={t.client} staffWord={t.staff} month={month} entries={entriesFor(entries, month)} names={Object.fromEntries(patients.map((p) => [p.id, p]))} onOpen={pick} />
      )}

      {adding && patient && <AddDatesModal patient={patient} month={month} entries={entries} assignments={assignments} caregivers={caregivers} onClose={() => setAdding(false)} />}
      {editing && patient && <EntryModal patient={patient} date={editing.date} entry={editing.entry} entries={entries} assignments={assignments} caregivers={caregivers} onClose={() => setEditing(undefined)} />}
    </PageShell>
  );
}

function MonthSwitcher({ month, onChange }: { month: string; onChange: (m: string) => void }) {
  return (
    <div className="flex items-center gap-1 glass-lens rounded-full px-1 h-10 self-start sm:self-auto">
      <button onClick={() => onChange(shiftMonth(month, -1))} aria-label="Previous month" className="h-8 w-8 rounded-full hover:bg-black/5 flex items-center justify-center text-brand-600"><ChevronLeft className="size-5" /></button>
      <span className="text-sm font-semibold text-ink-900 min-w-[130px] text-center">{monthLabel(month)}</span>
      <button onClick={() => onChange(shiftMonth(month, 1))} aria-label="Next month" className="h-8 w-8 rounded-full hover:bg-black/5 flex items-center justify-center text-brand-600"><ChevronRight className="size-5" /></button>
    </div>
  );
}

// ── One patient's month sheet ─────────────────────────────────────────────

function PatientSheet({
  patientId,
  month,
  entries,
  staffById,
  staffWord,
  clientWord,
  onEdit,
}: {
  patientId: string;
  month: string;
  entries: PortalEntry[];
  staffById: Record<string, Caregiver>;
  staffWord: string;
  clientWord: string;
  onEdit: (entry: PortalEntry | undefined, date: string) => void;
}) {
  const sum = useMemo(() => summarize(entries), [entries]);
  const dates = monthDates(month);
  const today = localDate();
  const byDate = useMemo(() => {
    const m = new Map<string, PortalEntry[]>();
    for (const e of entries) m.set(e.date, [...(m.get(e.date) ?? []), e]);
    return m;
  }, [entries]);

  return (
    <div key={patientId}>
      <div className="grid grid-cols-2 lg:grid-cols-4 gap-2 mb-5">
        <Stat label="Service days" value={`${sum.serviceDays} / ${dates.length}`} tone="brand" />
        <Stat label={`${clientWord} amount`} value={money(sum.patientAmount)} />
        <Stat label={`${staffWord} salary`} value={money(sum.staffSalary)} />
        <Stat label="Difference" value={money(sum.difference)} tone={sum.difference > 0 ? 'success' : sum.difference < 0 ? 'danger' : 'ink'} />
      </div>

      <GroupedList className="mb-5">
        {/* Column titles, shown on wider screens where the sheet lays out as a table. */}
        <div className="hidden md:grid grid-cols-[88px_56px_minmax(0,1.4fr)_minmax(0,1.3fr)_96px_110px_110px] gap-3 px-4 py-2.5 text-[11px] font-semibold uppercase tracking-wide text-ink-400 bg-white/60">
          <span>Date</span>
          <span>Day</span>
          <span>{staffWord}</span>
          <span>Timing</span>
          <span>Shift</span>
          <span className="text-right">{clientWord}</span>
          <span className="text-right">{staffWord} pay</span>
        </div>
        {dates.map((date) => {
          const list = byDate.get(date) ?? [];
          const day = new Date(date + 'T00:00:00');
          const dateCell = (
            <div className={cn('flex items-baseline gap-1.5 md:block', date === today && 'text-brand-700')}>
              <span className="font-display text-[17px] font-bold tabular-nums leading-none">{day.getDate()}</span>
              <span className="text-[12px] text-ink-500 md:ml-1">{weekdayShort(date)}</span>
            </div>
          );
          if (list.length === 0) {
            return (
              <ListRow key={date} onClick={() => onEdit(undefined, date)} className="py-2 md:grid md:grid-cols-[88px_56px_minmax(0,1fr)] md:gap-3">
                <div className="w-16 md:w-auto shrink-0">{dateCell}</div>
                <span className="hidden md:block text-ink-300">–</span>
                <span className="flex-1 text-[13px] text-ink-400 flex items-center gap-1"><Plus className="size-3.5" /> Add duty</span>
              </ListRow>
            );
          }
          return list.map((e, i) => {
            const c = e.caregiverId ? staffById[e.caregiverId] : undefined;
            return (
              <ListRow key={e.id} onClick={() => onEdit(e, date)} className="items-start md:items-center md:grid md:grid-cols-[88px_56px_minmax(0,1.4fr)_minmax(0,1.3fr)_96px_110px_110px] md:gap-3">
                <div className="w-16 md:w-auto shrink-0 pt-0.5 md:pt-0">{i === 0 ? dateCell : <span className="text-[12px] text-ink-400">same day</span>}</div>
                <span className="hidden md:block text-[13px] font-semibold text-brand-700 tabular-nums">{i === 0 ? `Day ${sum.dayNumber[date]}` : ''}</span>
                {/* Phone layout: staff, timing and shift stacked; amounts on the right. */}
                <div className="flex-1 min-w-0 md:contents">
                  <div className="flex items-center gap-2 min-w-0">
                    {c && <Avatar name={c.name} hue={c.avatarHue} size={26} />}
                    <span className={cn('text-[14px] font-semibold truncate', c ? 'text-ink-900' : 'text-ink-400')}>{c?.name ?? 'No one set'}</span>
                    {i === 0 && <span className="md:hidden text-[11px] font-semibold text-brand-700 shrink-0">Day {sum.dayNumber[date]}</span>}
                  </div>
                  {/* On a phone the hours and the timing take a line each and may wrap, so the end time and "next day" always show. */}
                  <p className="text-[13px] leading-snug text-ink-600 mt-0.5 md:mt-0 break-words">
                    <span className="font-medium text-ink-800">{DUTY_HOURS[e.hours].label}</span>
                    <span className="hidden md:inline"> · </span>
                    <span className="block md:inline">{fmtTiming(e)}</span>
                  </p>
                  <div className="mt-1 md:mt-0">
                    <Badge tone={e.shift === 'day' ? 'gold' : 'brand'}>{DUTY_SHIFT[e.shift].label}</Badge>
                  </div>
                </div>
                <div className="text-right shrink-0 md:contents">
                  <p className="text-[13px] font-semibold tabular-nums text-ink-900 md:text-right">{money(e.patientAmount)}</p>
                  <p className="text-[12px] tabular-nums text-ink-500 md:text-[13px] md:text-right md:text-ink-700">
                    <span className="md:hidden">pay </span>
                    {money(e.staffPay)}
                  </p>
                </div>
              </ListRow>
            );
          });
        })}
        <div className="flex items-center justify-between gap-3 px-4 py-3 bg-white/70 text-[13px] md:grid md:grid-cols-[88px_56px_minmax(0,1.4fr)_minmax(0,1.3fr)_96px_110px_110px]">
          <span className="font-semibold text-ink-900 md:col-span-2">Total</span>
          <span className="text-ink-600 md:col-span-3">
            {sum.serviceDays} service {sum.serviceDays === 1 ? 'day' : 'days'} · {sum.duties} {sum.duties === 1 ? 'duty' : 'duties'} · {sum.hours} hours
          </span>
          <span className="hidden md:block text-right font-semibold tabular-nums text-ink-900">{money(sum.patientAmount)}</span>
          <span className="hidden md:block text-right font-semibold tabular-nums text-ink-900">{money(sum.staffSalary)}</span>
        </div>
      </GroupedList>

      <Card>
        <CardHeader title={`${clientWord} amount vs ${staffWord.toLowerCase()} salary`} subtitle={monthLabel(month)} action={<Scale className="size-5 text-brand-500" />} />
        {sum.duties === 0 ? (
          <p className="text-sm text-ink-400">No duties logged this month yet. Tap “Add dates” to fill the sheet.</p>
        ) : (
          <>
            <CompareBar patient={sum.patientAmount} staff={sum.staffSalary} clientWord={clientWord} staffWord={staffWord} />
            <div className="mt-4 divide-y divide-black/[0.05]">
              {sum.byStaff.map((s) => {
                const c = s.caregiverId ? staffById[s.caregiverId] : undefined;
                return (
                  <div key={s.caregiverId ?? 'none'} className="flex items-center gap-3 py-2.5">
                    {c ? <Avatar name={c.name} hue={c.avatarHue} size={32} /> : <div className="h-8 w-8 rounded-full bg-surface-100" />}
                    <div className="flex-1 min-w-0">
                      <p className="text-[14px] font-semibold text-ink-900 truncate">{c?.name ?? 'No one set'}</p>
                      <p className="text-[12px] text-ink-500">
                        {s.days} {s.days === 1 ? 'day' : 'days'} · {s.duties} {s.duties === 1 ? 'duty' : 'duties'}
                      </p>
                    </div>
                    <span className="text-[14px] font-semibold tabular-nums text-ink-900">{money(s.pay)}</span>
                  </div>
                );
              })}
            </div>
          </>
        )}
      </Card>
    </div>
  );
}

function CompareBar({ patient, staff, clientWord, staffWord }: { patient: number; staff: number; clientWord: string; staffWord: string }) {
  const max = Math.max(patient, staff, 1);
  const diff = patient - staff;
  const margin = patient > 0 ? Math.round((diff / patient) * 100) : 0;
  return (
    <div className="space-y-3">
      {[
        { label: `${clientWord} amount`, value: patient, cls: 'bg-brand-500' },
        { label: `${staffWord} salary`, value: staff, cls: 'bg-gold-500' },
      ].map((r) => (
        <div key={r.label}>
          <div className="flex justify-between text-[13px] mb-1">
            <span className="text-ink-600">{r.label}</span>
            <span className="font-semibold tabular-nums text-ink-900">{money(r.value)}</span>
          </div>
          <div className="h-2.5 rounded-full bg-black/[0.05] overflow-hidden">
            <div className={cn('h-full rounded-full transition-all duration-500', r.cls)} style={{ width: `${(r.value / max) * 100}%` }} />
          </div>
        </div>
      ))}
      <p className={cn('text-[14px] font-semibold', diff > 0 ? 'text-success-600' : diff < 0 ? 'text-danger-600' : 'text-ink-700')}>
        {diff >= 0 ? 'Company keeps ' : 'Short by '}
        {money(Math.abs(diff))}
        {patient > 0 ? ` (${margin}% of the ${clientWord.toLowerCase()} amount)` : ''}
      </p>
    </div>
  );
}

// ── Every patient for the month, side by side ─────────────────────────────

function AllPatients({ clientWord, staffWord, month, entries, names, onOpen }: { clientWord: string; staffWord: string; month: string; entries: PortalEntry[]; names: Record<string, { name: string; code?: string; avatarHue: number }>; onOpen: (id: string) => void }) {
  const rows = useMemo(() => {
    const groups = new Map<string, PortalEntry[]>();
    for (const e of entries) groups.set(e.patientId, [...(groups.get(e.patientId) ?? []), e]);
    return [...groups.entries()].map(([id, list]) => ({ id, sum: summarize(list) })).sort((a, b) => b.sum.patientAmount - a.sum.patientAmount);
  }, [entries]);
  const total = summarize(entries);

  return (
    <>
      <div className="grid grid-cols-2 lg:grid-cols-4 gap-2 mb-5">
        <Stat label={`${clientWord} days`} value={String(rows.reduce((s, r) => s + r.sum.serviceDays, 0))} tone="brand" />
        <Stat label={`${clientWord} amount`} value={money(total.patientAmount)} />
        <Stat label={`${staffWord} salary`} value={money(total.staffSalary)} />
        <Stat label="Difference" value={money(total.difference)} tone={total.difference > 0 ? 'success' : total.difference < 0 ? 'danger' : 'ink'} />
      </div>
      <GroupedList>
        {rows.length === 0 ? (
          <EmptyState icon={Scale} title={`Nothing logged for ${monthLabel(month)}`} body={`Pick a ${clientWord.toLowerCase()} above and add their dates to see the comparison here.`} />
        ) : (
          rows.map(({ id, sum }) => {
            const p = names[id];
            return (
              <ListRow key={id} onClick={() => onOpen(id)}>
                {p ? <Avatar name={p.name} hue={p.avatarHue} size={36} /> : <div className="h-9 w-9 rounded-full bg-surface-100" />}
                <div className="flex-1 min-w-0">
                  <p className="font-semibold text-[15px] text-ink-900 truncate">{p?.name ?? 'Removed'}</p>
                  <p className="text-[12px] text-ink-500 truncate">
                    {sum.serviceDays} days · billed {money(sum.patientAmount)} · salary {money(sum.staffSalary)}
                  </p>
                </div>
                <span className={cn('font-semibold tabular-nums text-[14px]', sum.difference >= 0 ? 'text-success-600' : 'text-danger-600')}>
                  {sum.difference >= 0 ? '+' : '−'}
                  {money(Math.abs(sum.difference))}
                </span>
              </ListRow>
            );
          })
        )}
      </GroupedList>
    </>
  );
}
