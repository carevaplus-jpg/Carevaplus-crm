import { useCallback, useMemo, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { ClipboardList, IndianRupee, Plus, Receipt, TrendingUp, Users } from 'lucide-react';
import { useStore } from '@/store';
import { useAssignments, useTerms, daysBetween } from '@/store/homecare';
import { useQuickAdd } from '@/store/ui';
import { fmtDate, money } from '@/lib/format';
import { ASSIGNMENT_STATUS, SHIFT_TYPE } from '@/lib/status';
import type { Assignment, AssignmentStatus } from '@/types';
import { Avatar, Badge, Button, EmptyState, KpiCard, PageHeader, PageShell, SearchField, Segmented } from '@/ui';
import { GroupedList, ListRow } from '../homecare/shared';
import { AssignmentFormDrawer } from './AssignmentFormDrawer';
import { InvoiceFormDrawer, type InvoicePreset } from '../invoices/InvoiceFormDrawer';

export function AssignmentsPage() {
  const t = useTerms();
  const assignments = useAssignments();
  const data = useStore((s) => s.data);
  const navigate = useNavigate();
  const [status, setStatus] = useState<AssignmentStatus | 'all'>('active');
  const [q, setQ] = useState('');
  const [editing, setEditing] = useState<Assignment | undefined>();
  const [formOpen, setFormOpen] = useState(false);
  const [billing, setBilling] = useState<InvoicePreset | undefined>();
  useQuickAdd('assignment', useCallback(() => { setEditing(undefined); setFormOpen(true); }, []));

  const active = assignments.filter((a) => a.status === 'active');
  const kpi = useMemo(() => {
    let revenue = 0;
    let cost = 0;
    const staff = new Set<string>();
    for (const a of active) {
      revenue += a.dailyRate;
      for (const id of a.caregiverIds) {
        cost += data.caregivers[id]?.dailyPay ?? 0;
        staff.add(id);
      }
    }
    return { revenue, margin: revenue - cost, staff: staff.size };
  }, [active, data.caregivers]);

  const rows = assignments.filter((a) => {
    if (status !== 'all' && a.status !== status) return false;
    const n = q.trim().toLowerCase();
    if (!n) return true;
    const p = data.patients[a.patientId];
    return `${a.code} ${p?.name ?? ''} ${a.service ?? ''} ${a.caregiverIds.map((id) => data.caregivers[id]?.name ?? '').join(' ')}`.toLowerCase().includes(n);
  });

  return (
    <PageShell>
      <PageHeader title={t.assignments} subtitle={`Who is placed where, at what rate`} action={<Button variant="primary" icon={<Plus className="size-4" />} onClick={() => { setEditing(undefined); setFormOpen(true); }}>New {t.assignment.toLowerCase()}</Button>} />

      <div className="grid grid-cols-1 sm:grid-cols-3 gap-3 mb-5">
        <KpiCard label="Billing per day" value={money(kpi.revenue)} icon={IndianRupee} tint="brand" />
        <KpiCard label="Margin per day" value={money(kpi.margin)} icon={TrendingUp} tint="success" />
        <KpiCard label={`${t.staffPlural} on duty`} value={String(kpi.staff)} icon={Users} tint="gold" />
      </div>

      <div className="flex flex-col sm:flex-row sm:items-center gap-3 mb-4">
        <SearchField value={q} onChange={setQ} placeholder={`Search ${t.client.toLowerCase()}, ${t.staff.toLowerCase()}, code…`} />
        <Segmented
          value={status}
          onChange={setStatus}
          options={[
            { value: 'active', label: 'Active', count: active.length },
            { value: 'paused', label: 'Paused' },
            { value: 'completed', label: 'Completed' },
            { value: 'all', label: 'All', count: assignments.length },
          ]}
        />
      </div>

      <GroupedList>
        {rows.length === 0 ? (
          <EmptyState icon={ClipboardList} title={`No ${t.assignments.toLowerCase()} here`} body={`Place a ${t.staff.toLowerCase()} with a ${t.client.toLowerCase()} to start billing by the day.`} />
        ) : (
          rows.map((a) => {
            const p = data.patients[a.patientId];
            const staff = a.caregiverIds.map((id) => data.caregivers[id]).filter(Boolean);
            const cost = staff.reduce((s, c) => s + (c?.dailyPay ?? 0), 0);
            return (
              <ListRow key={a.id} onClick={() => { setEditing(a); setFormOpen(true); }}>
                <div className="flex -space-x-2 shrink-0">
                  {staff.length === 0 ? <div className="h-10 w-10 rounded-full bg-warning-50 ring-2 ring-white flex items-center justify-center text-warning-600 text-xs font-bold">?</div> : staff.slice(0, 2).map((c) => <Avatar key={c!.id} name={c!.name} hue={c!.avatarHue} size={40} ring />)}
                </div>
                <div className="flex-1 min-w-0">
                  <p className="font-semibold text-[15px] text-ink-900 truncate">
                    <span className="text-brand-700 hover:underline" onClick={(e) => { e.stopPropagation(); if (p) navigate(`/patients/${p.id}`); }}>{p?.name ?? 'Unknown'}</span>
                    <span className="text-ink-400 font-normal"> · {a.code}</span>
                  </p>
                  <p className="text-[13px] text-ink-500 truncate">{[a.service, SHIFT_TYPE[a.shiftType].short, staff.length ? staff.map((c) => c!.name).join(', ') : `No ${t.staff.toLowerCase()} yet`].filter(Boolean).join(' · ')}</p>
                  <p className="text-[12px] text-ink-400">Since {fmtDate(a.startDate)}{a.endDate ? ` to ${fmtDate(a.endDate)}` : ''} · day {daysBetween(a.startDate, a.endDate)}</p>
                </div>
                <div className="text-right shrink-0">
                  <p className="font-semibold tabular-nums text-ink-900">{money(a.dailyRate)}<span className="text-xs text-ink-400 font-normal">/day</span></p>
                  {a.dailyRate > 0 && <p className="text-[12px] text-success-600 tabular-nums">+{money(a.dailyRate - cost)}</p>}
                </div>
                <Badge tone={ASSIGNMENT_STATUS[a.status].tone} className="hidden sm:inline-flex">{ASSIGNMENT_STATUS[a.status].label}</Badge>
                <button
                  onClick={(e) => { e.stopPropagation(); setBilling({ patientId: a.patientId, assignmentId: a.id }); }}
                  aria-label={`Bill ${a.code}`}
                  title="Bill this month"
                  className="h-9 w-9 rounded-full glass-lens flex items-center justify-center text-brand-600 shrink-0 press-scale"
                >
                  <Receipt className="size-4" />
                </button>
              </ListRow>
            );
          })
        )}
      </GroupedList>

      <AssignmentFormDrawer open={formOpen} onClose={() => setFormOpen(false)} assignment={editing} />
      <InvoiceFormDrawer open={!!billing} onClose={() => setBilling(undefined)} preset={billing} />
    </PageShell>
  );
}
