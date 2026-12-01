import { useCallback, useMemo, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { HeartPulse, Plus, ChevronRight } from 'lucide-react';
import { useStore } from '@/store';
import { useAssignments, usePatients, useTerms } from '@/store/homecare';
import { useQuickAdd } from '@/store/ui';
import { PATIENT_STATUS } from '@/lib/status';
import type { PatientStatus } from '@/types';
import { Avatar, Badge, Button, EmptyState, PageHeader, PageShell, SearchField, Segmented } from '@/ui';
import { ContactButtons, GroupedList, ListRow } from '../homecare/shared';
import { PatientFormDrawer } from './PatientFormDrawer';

export function PatientsPage() {
  const t = useTerms();
  const patients = usePatients();
  const assignments = useAssignments();
  const caregivers = useStore((s) => s.data.caregivers);
  const navigate = useNavigate();
  const [q, setQ] = useState('');
  const [status, setStatus] = useState<PatientStatus | 'all'>('active');
  const [formOpen, setFormOpen] = useState(false);
  useQuickAdd('patient', useCallback(() => setFormOpen(true), []));

  const onCase = useMemo(() => {
    const m = new Map<string, string[]>();
    for (const a of assignments) if (a.status === 'active') m.set(a.patientId, [...(m.get(a.patientId) ?? []), ...a.caregiverIds]);
    return m;
  }, [assignments]);

  const counts = useMemo(() => {
    const c: Record<string, number> = { all: patients.length };
    for (const p of patients) c[p.status] = (c[p.status] ?? 0) + 1;
    return c;
  }, [patients]);

  const rows = useMemo(() => {
    const needle = q.trim().toLowerCase();
    return patients.filter((p) => (status === 'all' || p.status === status) && (!needle || `${p.name} ${p.code} ${p.area ?? ''} ${p.familyName ?? ''} ${p.familyPhone ?? ''} ${p.phone ?? ''} ${p.services.join(' ')}`.toLowerCase().includes(needle)));
  }, [patients, q, status]);

  return (
    <PageShell>
      <PageHeader
        title={t.clients}
        subtitle={`${counts.active ?? 0} under care · ${patients.length} in total`}
        action={<Button variant="primary" icon={<Plus className="size-4" />} onClick={() => setFormOpen(true)}>New {t.client.toLowerCase()}</Button>}
      />

      <div className="flex flex-col sm:flex-row sm:items-center gap-3 mb-4">
        <SearchField value={q} onChange={setQ} placeholder={`Search name, area, family, phone…`} />
        <Segmented
          value={status}
          onChange={setStatus}
          options={[
            { value: 'active', label: 'Under care', count: counts.active ?? 0 },
            { value: 'on_hold', label: 'On hold', count: counts.on_hold ?? 0 },
            { value: 'discharged', label: 'Discharged', count: counts.discharged ?? 0 },
            { value: 'all', label: 'All', count: counts.all },
          ]}
        />
      </div>

      {rows.length === 0 ? (
        <GroupedList>
          <EmptyState
            icon={HeartPulse}
            title={patients.length === 0 ? `No ${t.clients.toLowerCase()} yet` : 'No matches'}
            body={patients.length === 0 ? `Add a ${t.client.toLowerCase()}, or convert a won ${t.enquiry.toLowerCase()} in one tap.` : 'Try another search or filter.'}
            action={patients.length === 0 && <Button variant="primary" icon={<Plus className="size-4" />} onClick={() => setFormOpen(true)}>New {t.client.toLowerCase()}</Button>}
          />
        </GroupedList>
      ) : (
        <GroupedList>
          {rows.map((p) => {
            const staff = (onCase.get(p.id) ?? []).map((id) => caregivers[id]?.name).filter(Boolean);
            return (
              <ListRow key={p.id} onClick={() => navigate(`/patients/${p.id}`)}>
                <Avatar name={p.name} hue={p.avatarHue} size={44} />
                <div className="flex-1 min-w-0">
                  <div className="flex items-center gap-2">
                    <p className="font-semibold text-[15px] text-ink-900 truncate">{p.name}</p>
                    {p.age && <span className="text-xs text-ink-400 shrink-0">{p.age} yrs</span>}
                  </div>
                  <p className="text-[13px] text-ink-500 truncate">
                    {[p.code, p.area, p.services.slice(0, 2).join(', ')].filter(Boolean).join(' · ')}
                  </p>
                  {staff.length > 0 && <p className="text-[12px] text-brand-700 truncate mt-0.5">With {staff.join(', ')}</p>}
                </div>
                <div className="hidden sm:block">
                  <ContactButtons phone={p.familyPhone ?? p.phone} size="sm" />
                </div>
                <Badge tone={PATIENT_STATUS[p.status].tone}>{PATIENT_STATUS[p.status].label}</Badge>
                <ChevronRight className="size-4 text-ink-300 shrink-0" />
              </ListRow>
            );
          })}
        </GroupedList>
      )}

      <PatientFormDrawer open={formOpen} onClose={() => setFormOpen(false)} onSaved={(p) => navigate(`/patients/${p.id}`)} />
    </PageShell>
  );
}
