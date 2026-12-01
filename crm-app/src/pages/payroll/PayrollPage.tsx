import { useMemo, useState } from 'react';
import { ChevronLeft, ChevronRight, CircleCheck, Sparkles, Wallet } from 'lucide-react';
import { useStore } from '@/store';
import { useOrgId } from '@/store/selectors';
import { useAssignments, useCaregivers, usePayroll, useTerms, payrollNet } from '@/store/homecare';
import { localDate, localMonth, money } from '@/lib/format';
import { uid, nowIso } from '@/lib/id';
import { assignmentDaysIn } from '@/lib/billing';
import { PAYROLL_STATUS } from '@/lib/status';
import { hapticNotification } from '@/lib/native';
import type { PayrollEntry } from '@/types';
import { Avatar, Badge, Button, EmptyState, Input, Modal, PageHeader, PageShell, Textarea } from '@/ui';
import { GroupedList, ListRow, Stat } from '../homecare/shared';

const shiftMonth = (m: string, n: number) => {
  const [y, mo] = m.split('-').map(Number);
  const d = new Date(y, mo - 1 + n, 1);
  return localMonth(d);
};
const monthBounds = (m: string) => {
  const [y, mo] = m.split('-').map(Number);
  return { from: `${m}-01`, to: localDate(new Date(y, mo, 0)) };
};

export function PayrollPage() {
  const t = useTerms();
  const orgId = useOrgId();
  const upsert = useStore((s) => s.upsert);
  const notify = useStore((s) => s.notify);
  const caregivers = useCaregivers();
  const assignments = useAssignments();
  const payroll = usePayroll();
  const [month, setMonth] = useState(localMonth());
  const [editing, setEditing] = useState<PayrollEntry | undefined>();
  const entries = payroll.filter((p) => p.month === month);
  const byId = useMemo(() => Object.fromEntries(caregivers.map((c) => [c.id, c])), [caregivers]);

  const { from, to } = monthBounds(month);
  const today = localDate();
  const until = to < today ? to : today;

  /** Days each caregiver worked this month, from their assignments. */
  const worked = useMemo(() => {
    const m = new Map<string, number>();
    if (from > today) return m;
    for (const a of assignments) {
      if (a.status === 'cancelled') continue;
      const d = assignmentDaysIn(a, from, until);
      if (!d) continue;
      for (const id of a.caregiverIds) m.set(id, (m.get(id) ?? 0) + d);
    }
    return m;
  }, [assignments, from, until, today]);

  const missing = [...worked.keys()].filter((id) => byId[id] && !entries.some((e) => e.caregiverId === id));

  const generate = () => {
    let n = 0;
    for (const id of missing) {
      const c = byId[id];
      upsert('payroll', { id: uid('pr_'), orgId, caregiverId: id, month, workingDays: worked.get(id) ?? 0, dailyPay: c.dailyPay ?? 0, advance: 0, deductions: 0, status: 'pending', createdAt: nowIso(), updatedAt: nowIso() });
      n++;
    }
    hapticNotification();
    notify({ kind: 'success', title: `Payroll ready for ${n} ${n === 1 ? t.staff.toLowerCase() : t.staffPlural.toLowerCase()}`, subtitle: 'Check days, advances and deductions before paying' });
  };

  const total = entries.reduce((s, e) => s + payrollNet(e), 0);
  const paid = entries.filter((e) => e.status === 'paid').reduce((s, e) => s + payrollNet(e), 0);
  const label = new Date(`${month}-01T00:00:00`).toLocaleDateString('en-IN', { month: 'long', year: 'numeric' });

  return (
    <PageShell>
      <PageHeader title="Payroll" subtitle={`${t.staff} pay worked out from days on duty`} />

      <div className="flex items-center justify-between gap-3 mb-4">
        <div className="flex items-center gap-1 glass-lens rounded-full px-1 h-10">
          <button onClick={() => setMonth(shiftMonth(month, -1))} aria-label="Previous month" className="h-8 w-8 rounded-full hover:bg-black/5 flex items-center justify-center text-brand-600"><ChevronLeft className="size-5" /></button>
          <span className="text-sm font-semibold text-ink-900 min-w-[120px] text-center">{label}</span>
          <button onClick={() => setMonth(shiftMonth(month, 1))} aria-label="Next month" className="h-8 w-8 rounded-full hover:bg-black/5 flex items-center justify-center text-brand-600"><ChevronRight className="size-5" /></button>
        </div>
        {missing.length > 0 && <Button variant="primary" icon={<Sparkles className="size-4" />} onClick={generate}>Work out pay for {missing.length}</Button>}
      </div>

      <div className="grid grid-cols-3 gap-2 mb-5">
        <Stat label="Total pay" value={money(total)} />
        <Stat label="Paid" value={money(paid)} tone="success" />
        <Stat label="To pay" value={money(total - paid)} tone={total - paid > 0 ? 'warning' : 'ink'} />
      </div>

      <GroupedList>
        {entries.length === 0 ? (
          <EmptyState
            icon={Wallet}
            title={`No payroll for ${label}`}
            body={missing.length ? `Tap “Work out pay” to fill in days for everyone who worked this month from their ${t.assignments.toLowerCase()}.` : `Nobody has days on an ${t.assignment.toLowerCase()} in this month yet.`}
          />
        ) : (
          entries.map((e) => {
            const c = byId[e.caregiverId];
            const st = PAYROLL_STATUS[e.status];
            return (
              <ListRow key={e.id} onClick={() => setEditing(e)}>
                {c ? <Avatar name={c.name} hue={c.avatarHue} size={40} /> : <div className="h-10 w-10 rounded-full bg-surface-100" />}
                <div className="flex-1 min-w-0">
                  <p className="font-semibold text-[15px] text-ink-900 truncate">{c?.name ?? 'Removed'}</p>
                  <p className="text-[13px] text-ink-500 truncate">
                    {e.workingDays} days × {money(e.dailyPay)}
                    {e.advance ? ` − ${money(e.advance)} advance` : ''}
                    {e.deductions ? ` − ${money(e.deductions)}` : ''}
                  </p>
                </div>
                <span className="font-semibold tabular-nums text-ink-900">{money(payrollNet(e))}</span>
                <Badge tone={st.tone}>{st.label}</Badge>
              </ListRow>
            );
          })
        )}
      </GroupedList>

      {editing && <PayrollModal entry={editing} name={byId[editing.caregiverId]?.name ?? ''} onClose={() => setEditing(undefined)} />}
    </PageShell>
  );
}

function PayrollModal({ entry, name, onClose }: { entry: PayrollEntry; name: string; onClose: () => void }) {
  const upsert = useStore((s) => s.upsert);
  const remove = useStore((s) => s.remove);
  const [f, setF] = useState({ workingDays: String(entry.workingDays), dailyPay: String(entry.dailyPay), advance: String(entry.advance || ''), deductions: String(entry.deductions || ''), notes: entry.notes ?? '' });
  const set = (k: keyof typeof f) => (e: { target: { value: string } }) => setF((s) => ({ ...s, [k]: e.target.value }));
  const draft: PayrollEntry = { ...entry, workingDays: Number(f.workingDays) || 0, dailyPay: Number(f.dailyPay) || 0, advance: Number(f.advance) || 0, deductions: Number(f.deductions) || 0, notes: f.notes.trim() || undefined };

  const save = (status: PayrollEntry['status']) => {
    upsert('payroll', { ...draft, status, paidAt: status === 'paid' ? entry.paidAt ?? localDate() : undefined, updatedAt: nowIso() });
    if (status === 'paid' && entry.status !== 'paid') hapticNotification();
    onClose();
  };

  return (
    <Modal
      open
      onClose={onClose}
      title={name}
      footer={
        <>
          <Button variant="ghost" className="mr-auto text-danger-600" onClick={() => { remove('payroll', entry.id); onClose(); }}>Remove</Button>
          {entry.status === 'paid' ? <Button onClick={() => save('pending')}>Mark not paid</Button> : <Button onClick={() => save('pending')}>Save</Button>}
          <Button variant="primary" icon={<CircleCheck className="size-4" />} onClick={() => save('paid')}>{entry.status === 'paid' ? 'Save' : 'Mark paid'}</Button>
        </>
      }
    >
      <div className="space-y-3">
        <div className="grid grid-cols-2 gap-3">
          <Input label="Days worked" inputMode="numeric" value={f.workingDays} onChange={set('workingDays')} />
          <Input label="Pay per day (₹)" inputMode="decimal" value={f.dailyPay} onChange={set('dailyPay')} />
          <Input label="Advance given (₹)" inputMode="decimal" value={f.advance} onChange={set('advance')} />
          <Input label="Other deductions (₹)" inputMode="decimal" value={f.deductions} onChange={set('deductions')} />
        </div>
        <Textarea label="Notes" value={f.notes} onChange={set('notes')} />
        <div className="flex items-center justify-between rounded-2xl bg-brand-50 px-4 py-3">
          <span className="text-sm font-medium text-brand-800">Net pay</span>
          <span className="font-display text-xl font-bold tabular-nums text-brand-800">{money(payrollNet(draft))}</span>
        </div>
        <p className="text-xs text-ink-400">Marking as paid only records it here. Pay the {name ? name.split(' ')[0] : 'caregiver'} through your bank or UPI as usual.</p>
      </div>
    </Modal>
  );
}
