import { useCallback, useMemo, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { ChevronRight, Plus, ShieldCheck, Star, UsersRound } from 'lucide-react';
import { useStore } from '@/store';
import { useAssignments, useCaregivers, useTerms } from '@/store/homecare';
import { useQuickAdd } from '@/store/ui';
import { CAREGIVER_AVAILABILITY } from '@/lib/status';
import { money } from '@/lib/format';
import type { CaregiverAvailability } from '@/types';
import { Avatar, Badge, Button, EmptyState, PageHeader, PageShell, SearchField, Segmented } from '@/ui';
import { ContactButtons, GroupedList, ListRow } from '../homecare/shared';
import { CaregiverFormDrawer } from './CaregiverFormDrawer';

export function CaregiversPage() {
  const t = useTerms();
  const caregivers = useCaregivers();
  const assignments = useAssignments();
  const patients = useStore((s) => s.data.patients);
  const navigate = useNavigate();
  const [q, setQ] = useState('');
  const [filter, setFilter] = useState<CaregiverAvailability | 'all'>('all');
  const [formOpen, setFormOpen] = useState(false);
  useQuickAdd('caregiver', useCallback(() => setFormOpen(true), []));

  const caseOf = useMemo(() => {
    const m = new Map<string, string>();
    for (const a of assignments) if (a.status === 'active') for (const id of a.caregiverIds) m.set(id, patients[a.patientId]?.name ?? '');
    return m;
  }, [assignments, patients]);

  const counts = useMemo(() => {
    const c: Record<string, number> = { all: caregivers.length };
    for (const g of caregivers) c[g.availability] = (c[g.availability] ?? 0) + 1;
    return c;
  }, [caregivers]);

  const rows = useMemo(() => {
    const n = q.trim().toLowerCase();
    return caregivers.filter((c) => (filter === 'all' || c.availability === filter) && (!n || `${c.name} ${c.code} ${c.role} ${c.area ?? ''} ${c.phone ?? ''} ${c.qualification ?? ''} ${c.languages.join(' ')}`.toLowerCase().includes(n)));
  }, [caregivers, q, filter]);

  return (
    <PageShell>
      <PageHeader
        title={t.staffPlural}
        subtitle={`${counts.available ?? 0} available · ${counts.on_case ?? 0} on a case`}
        action={<Button variant="primary" icon={<Plus className="size-4" />} onClick={() => setFormOpen(true)}>New {t.staff.toLowerCase()}</Button>}
      />
      <div className="flex flex-col sm:flex-row sm:items-center gap-3 mb-4">
        <SearchField value={q} onChange={setQ} placeholder="Search name, role, area, language…" />
        <Segmented
          value={filter}
          onChange={setFilter}
          options={[
            { value: 'all', label: 'All', count: counts.all },
            { value: 'available', label: 'Available', count: counts.available ?? 0 },
            { value: 'on_case', label: 'On a case', count: counts.on_case ?? 0 },
            { value: 'on_leave', label: 'On leave', count: counts.on_leave ?? 0 },
          ]}
        />
      </div>

      <GroupedList>
        {rows.length === 0 ? (
          <EmptyState
            icon={UsersRound}
            title={caregivers.length === 0 ? `No ${t.staffPlural.toLowerCase()} yet` : 'No matches'}
            body={caregivers.length === 0 ? 'Add your nurses, caretakers and therapists, with their pay and verification.' : 'Try another search or filter.'}
            action={caregivers.length === 0 && <Button variant="primary" icon={<Plus className="size-4" />} onClick={() => setFormOpen(true)}>New {t.staff.toLowerCase()}</Button>}
          />
        ) : (
          rows.map((c) => {
            const verified = c.idVerified && c.policeVerified;
            const at = caseOf.get(c.id);
            return (
              <ListRow key={c.id} onClick={() => navigate(`/caregivers/${c.id}`)}>
                <Avatar name={c.name} hue={c.avatarHue} size={44} />
                <div className="flex-1 min-w-0">
                  <div className="flex items-center gap-1.5">
                    <p className="font-semibold text-[15px] text-ink-900 truncate">{c.name}</p>
                    {verified && <ShieldCheck className="size-4 text-success-600 shrink-0" aria-label="Verified" />}
                    {c.rating ? <span className="flex items-center gap-0.5 text-xs text-gold-700 shrink-0"><Star className="size-3 fill-current" />{c.rating}</span> : null}
                  </div>
                  <p className="text-[13px] text-ink-500 truncate">{[c.role, c.qualification, c.experienceYears ? `${c.experienceYears} yrs` : '', c.area].filter(Boolean).join(' · ')}</p>
                  {at ? <p className="text-[12px] text-brand-700 truncate mt-0.5">With {at}</p> : c.dailyPay ? <p className="text-[12px] text-ink-400 mt-0.5">{money(c.dailyPay)} a day</p> : null}
                </div>
                <div className="hidden sm:block"><ContactButtons phone={c.phone} size="sm" /></div>
                <Badge tone={CAREGIVER_AVAILABILITY[c.availability].tone}>{CAREGIVER_AVAILABILITY[c.availability].label}</Badge>
                <ChevronRight className="size-4 text-ink-300 shrink-0" />
              </ListRow>
            );
          })
        )}
      </GroupedList>

      <CaregiverFormDrawer open={formOpen} onClose={() => setFormOpen(false)} onSaved={(c) => navigate(`/caregivers/${c.id}`)} />
    </PageShell>
  );
}
