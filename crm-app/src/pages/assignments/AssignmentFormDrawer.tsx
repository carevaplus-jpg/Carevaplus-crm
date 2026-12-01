import { useEffect, useMemo, useState } from 'react';
import { useStore } from '@/store';
import { useOrgId } from '@/store/selectors';
import { useCaregivers, usePatients, useSettings } from '@/store/homecare';
import type { Assignment, AssignmentStatus, ShiftType } from '@/types';
import { uid, nowIso } from '@/lib/id';
import { nextCode } from '@/lib/workspace';
import { money } from '@/lib/format';
import { ASSIGNMENT_STATUS, CAREGIVER_AVAILABILITY, SHIFT_TYPE } from '@/lib/status';
import { Badge, Button, Drawer, Input, Select, Textarea, cn } from '@/ui';
import { SuggestInput } from '../homecare/shared';
import { clean, todayIso } from '../homecare/util';

/** Places one or more caregivers with a patient at a daily rate. */
export function AssignmentFormDrawer({ open, onClose, assignment, patientId: presetPatient, caregiverId: presetCaregiver, rate: presetRate, service: presetService }: { open: boolean; onClose: () => void; assignment?: Assignment; patientId?: string; caregiverId?: string; rate?: number; service?: string }) {
  const upsert = useStore((s) => s.upsert);
  const notify = useStore((s) => s.notify);
  const all = useStore((s) => s.data.assignments);
  const orgId = useOrgId();
  const settings = useSettings();
  const patients = usePatients();
  const caregivers = useCaregivers();
  const t = settings.terms;

  const [patientId, setPatientId] = useState('');
  const [staff, setStaff] = useState<string[]>([]);
  const [service, setService] = useState('');
  const [shiftType, setShiftType] = useState<ShiftType>('24h');
  const [startDate, setStartDate] = useState('');
  const [endDate, setEndDate] = useState('');
  const [dailyRate, setDailyRate] = useState('');
  const [status, setStatus] = useState<AssignmentStatus>('active');
  const [notes, setNotes] = useState('');
  const [staffQuery, setStaffQuery] = useState('');

  useEffect(() => {
    if (!open) return;
    const a = assignment;
    setPatientId(a?.patientId ?? presetPatient ?? '');
    setStaff(a?.caregiverIds ?? (presetCaregiver ? [presetCaregiver] : []));
    setService(a?.service ?? presetService ?? '');
    setShiftType(a?.shiftType ?? '24h');
    setStartDate(a?.startDate ?? todayIso());
    setEndDate(a?.endDate ?? '');
    setDailyRate(a?.dailyRate?.toString() ?? presetRate?.toString() ?? '');
    setStatus(a?.status ?? 'active');
    setNotes(a?.notes ?? '');
    setStaffQuery('');
  }, [open, assignment, presetPatient, presetCaregiver, presetRate, presetService]);

  const cost = staff.reduce((s, id) => s + (caregivers.find((c) => c.id === id)?.dailyPay ?? 0), 0);
  const rate = Number(dailyRate) || 0;
  const margin = rate - cost;
  const pickable = useMemo(() => {
    const q = staffQuery.trim().toLowerCase();
    return caregivers
      .filter((c) => c.availability !== 'inactive' || staff.includes(c.id))
      .filter((c) => !q || `${c.name} ${c.role} ${c.area ?? ''}`.toLowerCase().includes(q))
      .sort((a, b) => Number(b.availability === 'available') - Number(a.availability === 'available'));
  }, [caregivers, staff, staffQuery]);

  const ok = !!patientId && !!startDate && rate >= 0;

  const save = () => {
    if (!ok) return;
    const rec: Assignment = {
      id: assignment?.id ?? uid('asg_'),
      orgId,
      code: assignment?.code ?? nextCode(Object.values(all).map((a) => a.code), 'AS'),
      patientId,
      caregiverIds: staff,
      service: clean(service),
      shiftType,
      startDate,
      endDate: endDate || undefined,
      dailyRate: rate,
      status,
      notes: clean(notes),
      createdAt: assignment?.createdAt ?? nowIso(),
      updatedAt: nowIso(),
    };
    upsert('assignments', rec);
    // Placing a caregiver marks them as on a case; ending the assignment frees them.
    const freed = assignment?.caregiverIds.filter((id) => !staff.includes(id)) ?? [];
    for (const c of caregivers) {
      if (staff.includes(c.id) && status === 'active' && c.availability === 'available') upsert('caregivers', { ...c, availability: 'on_case', updatedAt: nowIso() });
      if ((freed.includes(c.id) || (staff.includes(c.id) && status !== 'active')) && c.availability === 'on_case') upsert('caregivers', { ...c, availability: 'available', updatedAt: nowIso() });
    }
    notify({ kind: 'success', title: assignment ? `${t.assignment} updated` : `${t.assignment} created`, subtitle: rec.code });
    onClose();
  };

  return (
    <Drawer
      open={open}
      onClose={onClose}
      width={560}
      title={assignment ? `Edit ${t.assignment.toLowerCase()} ${assignment.code}` : `New ${t.assignment.toLowerCase()}`}
      subtitle={`Place ${t.staffPlural.toLowerCase()} with a ${t.client.toLowerCase()} at a daily rate`}
      footer={
        <>
          <Button onClick={onClose}>Cancel</Button>
          <Button variant="primary" onClick={save} disabled={!ok}>{assignment ? 'Save' : 'Create'}</Button>
        </>
      }
    >
      <div className="space-y-4">
        <Select label={t.client} required value={patientId} onChange={(e) => setPatientId(e.target.value)}>
          <option value="">Choose…</option>
          {patients.filter((p) => p.status !== 'discharged' || p.id === patientId).map((p) => (
            <option key={p.id} value={p.id}>{p.name} · {p.code}{p.area ? ` · ${p.area}` : ''}</option>
          ))}
        </Select>
        <div className="grid grid-cols-2 gap-3">
          <SuggestInput id="as-service" label="Service" value={service} onChange={setService} options={settings.services} />
          <Select label="Shift" value={shiftType} onChange={(e) => setShiftType(e.target.value as ShiftType)}>
            {Object.entries(SHIFT_TYPE).map(([k, v]) => (
              <option key={k} value={k}>{v.label}</option>
            ))}
          </Select>
          <Input label="Start" type="date" required value={startDate} onChange={(e) => setStartDate(e.target.value)} />
          <Input label="End (if known)" type="date" value={endDate} onChange={(e) => setEndDate(e.target.value)} />
        </div>

        <div>
          <p className="block text-xs font-medium text-ink-600 mb-1.5">{t.staffPlural}</p>
          <Input value={staffQuery} onChange={(e) => setStaffQuery(e.target.value)} placeholder={`Search ${t.staffPlural.toLowerCase()} by name, role or area`} />
          <div className="mt-2 max-h-56 overflow-y-auto rounded-2xl ring-1 ring-black/5 bg-white/70 ios-list">
            {pickable.length === 0 && <p className="text-sm text-ink-400 px-3 py-3">No {t.staffPlural.toLowerCase()} yet. Add them under {t.staffPlural}.</p>}
            {pickable.map((c) => {
              const on = staff.includes(c.id);
              return (
                <button key={c.id} type="button" onClick={() => setStaff((s) => (on ? s.filter((x) => x !== c.id) : [...s, c.id]))} className={cn('w-full flex items-center gap-3 px-3 py-2.5 text-left', on && 'bg-brand-50/70')}>
                  <span className={cn('h-5 w-5 rounded-full shrink-0 flex items-center justify-center text-[11px] font-bold', on ? 'bg-brand-600 text-white' : 'ring-[1.5px] ring-inset ring-ink-300')}>{on ? '✓' : ''}</span>
                  <span className="flex-1 min-w-0">
                    <span className="block text-sm font-medium text-ink-900 truncate">{c.name}</span>
                    <span className="block text-xs text-ink-500 truncate">{[c.role, c.area, c.dailyPay ? `${money(c.dailyPay)}/day` : undefined].filter(Boolean).join(' · ')}</span>
                  </span>
                  <Badge tone={CAREGIVER_AVAILABILITY[c.availability].tone}>{CAREGIVER_AVAILABILITY[c.availability].label}</Badge>
                </button>
              );
            })}
          </div>
        </div>

        <div className="grid grid-cols-2 gap-3">
          <Input label="Daily rate charged (₹)" inputMode="decimal" value={dailyRate} onChange={(e) => setDailyRate(e.target.value)} />
          <Select label="Status" value={status} onChange={(e) => setStatus(e.target.value as AssignmentStatus)}>
            {Object.entries(ASSIGNMENT_STATUS).map(([k, v]) => (
              <option key={k} value={k}>{v.label}</option>
            ))}
          </Select>
        </div>
        {rate > 0 && (
          <div className="grid grid-cols-3 gap-2 text-center">
            <div className="rounded-2xl bg-white/70 ring-1 ring-black/5 py-2"><p className="text-[11px] text-ink-400">Charged / day</p><p className="font-semibold tabular-nums">{money(rate)}</p></div>
            <div className="rounded-2xl bg-white/70 ring-1 ring-black/5 py-2"><p className="text-[11px] text-ink-400">Staff pay / day</p><p className="font-semibold tabular-nums">{money(cost)}</p></div>
            <div className="rounded-2xl bg-white/70 ring-1 ring-black/5 py-2"><p className="text-[11px] text-ink-400">Margin / day</p><p className={cn('font-semibold tabular-nums', margin < 0 ? 'text-danger-600' : 'text-success-600')}>{money(margin)}</p></div>
          </div>
        )}
        <Textarea label="Notes" value={notes} onChange={(e) => setNotes(e.target.value)} placeholder="Duties, timings, handover notes…" />
      </div>
    </Drawer>
  );
}
