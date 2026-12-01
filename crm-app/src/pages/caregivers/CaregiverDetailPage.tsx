import { useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { ArrowLeft, BadgeCheck, CircleDashed, FilePlus2, FileText, MoreHorizontal, Pencil, Plus, Trash2, UserPlus, UsersRound } from 'lucide-react';
import { useStore } from '@/store';
import { useAssignments, useCaregiver, useDocuments, usePayroll, useTerms, useVisits, payrollNet } from '@/store/homecare';
import { fmtDate, localDate, localMonth, money } from '@/lib/format';
import { ASSIGNMENT_STATUS, CAREGIVER_AVAILABILITY, PAYROLL_STATUS, SHIFT_TYPE } from '@/lib/status';
import { assignmentDaysIn, monthRange } from '@/lib/billing';
import { daysToExpiry } from '@/lib/careDocs';
import type { Assignment, CareDocument } from '@/types';
import { Avatar, Badge, Button, Card, EmptyState, IconButton, Menu, PageShell, Segmented, confirm } from '@/ui';
import { ActivityTimeline } from '@/components/record/ActivityTimeline';
import { RecordTasks } from '@/components/record/RecordTasks';
import { ContactButtons, GroupedList, InfoGrid, ListRow, SectionTitle, Stat } from '../homecare/shared';
import { CaregiverFormDrawer } from './CaregiverFormDrawer';
import { AssignmentFormDrawer } from '../assignments/AssignmentFormDrawer';
import { DocumentFormDrawer } from '../documents/DocumentFormDrawer';

function Check({ ok, label }: { ok: boolean; label: string }) {
  return (
    <div className="flex items-center gap-2 text-sm">
      {ok ? <BadgeCheck className="size-4 text-success-600" /> : <CircleDashed className="size-4 text-ink-300" />}
      <span className={ok ? 'text-ink-800' : 'text-ink-400'}>{label}</span>
    </div>
  );
}


type Tab = 'profile' | 'cases' | 'docs' | 'pay' | 'notes';

export function CaregiverDetailPage() {
  const { id } = useParams();
  const navigate = useNavigate();
  const t = useTerms();
  const cg = useCaregiver(id);
  const data = useStore((s) => s.data);
  const remove = useStore((s) => s.remove);
  const assignments = useAssignments().filter((a) => id && a.caregiverIds.includes(id));
  const visits = useVisits().filter((v) => v.caregiverId === id);
  const docs = useDocuments().filter((d) => d.ownerType === 'caregiver' && d.ownerId === id);
  const payroll = usePayroll().filter((p) => p.caregiverId === id);
  const [tab, setTab] = useState<Tab>('profile');
  const [editOpen, setEditOpen] = useState(false);
  const [assignOpen, setAssignOpen] = useState<{ a?: Assignment } | null>(null);
  const [docOpen, setDocOpen] = useState<{ d?: CareDocument } | null>(null);
  const today = localDate();

  if (!cg) {
    return (
      <PageShell>
        <EmptyState icon={UsersRound} title={`${t.staff} not found`} action={<Button onClick={() => navigate('/caregivers')}>Back to {t.staffPlural.toLowerCase()}</Button>} />
      </PageShell>
    );
  }

  const { from, to } = monthRange(today);
  const daysThisMonth = assignments.reduce((n, a) => n + assignmentDaysIn(a, from, to < today ? to : today), 0);
  const current = assignments.find((a) => a.status === 'active');
  const av = CAREGIVER_AVAILABILITY[cg.availability];

  const del = async () => {
    if (await confirm({ title: `Delete ${cg.name}?`, body: `This removes the ${t.staff.toLowerCase()} record. Past ${t.assignments.toLowerCase()} and payroll stay.`, danger: true, confirmLabel: 'Delete' })) {
      remove('caregivers', cg.id);
      navigate('/caregivers');
    }
  };


  return (
    <PageShell>
      <button onClick={() => navigate('/caregivers')} className="flex items-center gap-1 text-brand-600 text-[15px] font-medium mb-3 -ml-1 press-scale">
        <ArrowLeft className="size-4" /> {t.staffPlural}
      </button>

      <Card className="mb-4">
        <div className="flex items-start gap-4">
          <Avatar name={cg.name} hue={cg.avatarHue} size={64} />
          <div className="flex-1 min-w-0">
            <div className="flex items-center gap-2 flex-wrap">
              <h1 className="font-display text-2xl font-bold tracking-tight text-ink-900">{cg.name}</h1>
              <Badge tone={av.tone}>{av.label}</Badge>
            </div>
            <p className="text-sm text-ink-500 mt-0.5">{[cg.code, cg.role, cg.qualification, cg.experienceYears ? `${cg.experienceYears} yrs` : '', cg.area].filter(Boolean).join(' · ')}</p>
            {current && <p className="text-sm text-brand-700 mt-2">With {data.patients[current.patientId]?.name} · {SHIFT_TYPE[current.shiftType].short}</p>}
            <div className="mt-3 flex flex-wrap items-center gap-2">
              <ContactButtons phone={cg.phone} />
              <Button size="sm" icon={<UserPlus className="size-3.5" />} onClick={() => setAssignOpen({})}>Assign to {t.client.toLowerCase()}</Button>
            </div>
          </div>
          <Menu
            trigger={<IconButton icon={<MoreHorizontal className="size-5" />} label="More" />}
            items={[
              { label: 'Edit details', icon: <Pencil className="size-4" />, onClick: () => setEditOpen(true) },
              { label: 'Delete', icon: <Trash2 className="size-4" />, onClick: del, danger: true },
            ]}
          />
        </div>
        <div className="grid grid-cols-2 sm:grid-cols-4 gap-2 mt-5">
          <Stat label="Pay per day" value={cg.dailyPay ? money(cg.dailyPay) : '—'} />
          <Stat label="Days this month" value={daysThisMonth} tone="brand" />
          <Stat label="Earned this month" value={cg.dailyPay ? money(daysThisMonth * cg.dailyPay) : '—'} />
          <Stat label={`${t.visits} done`} value={visits.filter((v) => v.status === 'completed').length} />
        </div>
      </Card>

      <div className="overflow-x-auto -mx-1 px-1 mb-4 no-scrollbar">
        <Segmented
          value={tab}
          onChange={setTab}
          options={[
            { value: 'profile', label: 'Profile' },
            { value: 'cases', label: t.assignments, count: assignments.length },
            { value: 'docs', label: 'Documents', count: docs.length },
            { value: 'pay', label: 'Payroll', count: payroll.length },
            { value: 'notes', label: 'Notes' },
          ]}
        />
      </div>

      {tab === 'profile' && (
        <div className="grid lg:grid-cols-2 gap-4">
          <Card>
            <SectionTitle>Verification</SectionTitle>
            <div className="space-y-2">
              <Check ok={cg.idVerified} label="ID proof checked" />
              <Check ok={cg.policeVerified} label="Police verification done" />
              <Check ok={cg.certificateVerified} label="Certificates checked" />
            </div>
          </Card>
          <Card>
            <SectionTitle>Work details</SectionTitle>
            <InfoGrid
              items={[
                { label: 'Phone', value: cg.phone },
                { label: 'Languages', value: cg.languages.join(', ') },
                { label: 'Shift preference', value: { any: 'Any', '24h': '24-hour live-in', day: 'Day', night: 'Night' }[cg.shiftPreference] },
                { label: 'Joined', value: cg.joiningDate && fmtDate(cg.joiningDate) },
                { label: 'Rating', value: cg.rating && `${cg.rating} / 5` },
                { label: 'Notes', value: cg.notes },
              ]}
            />
          </Card>
        </div>
      )}

      {tab === 'cases' && (
        <GroupedList>
          {assignments.length === 0 ? (
            <EmptyState icon={UserPlus} title={`No ${t.assignments.toLowerCase()} yet`} action={<Button variant="primary" icon={<Plus className="size-4" />} onClick={() => setAssignOpen({})}>Assign to {t.client.toLowerCase()}</Button>} />
          ) : (
            assignments.map((a) => (
              <ListRow key={a.id} onClick={() => setAssignOpen({ a })}>
                <div className="flex-1 min-w-0">
                  <p className="font-semibold text-[15px] text-ink-900 truncate">{data.patients[a.patientId]?.name ?? 'Unknown'}</p>
                  <p className="text-[13px] text-ink-500 truncate">{[a.code, SHIFT_TYPE[a.shiftType].label, `${fmtDate(a.startDate)}${a.endDate ? ` – ${fmtDate(a.endDate)}` : ' onwards'}`].join(' · ')}</p>
                </div>
                <Badge tone={ASSIGNMENT_STATUS[a.status].tone}>{ASSIGNMENT_STATUS[a.status].label}</Badge>
              </ListRow>
            ))
          )}
        </GroupedList>
      )}

      {tab === 'docs' && (
        <>
          <div className="flex justify-end mb-2"><Button size="sm" icon={<FilePlus2 className="size-3.5" />} onClick={() => setDocOpen({})}>Add document</Button></div>
          <GroupedList>
            {docs.length === 0 ? (
              <EmptyState icon={FileText} title="No documents yet" body="Track Aadhaar, police verification, nursing registration and certificates, with expiry reminders." />
            ) : (
              docs.map((d) => {
                const left = d.expiresOn ? daysToExpiry(d.expiresOn, today) : undefined;
                return (
                  <ListRow key={d.id} onClick={() => setDocOpen({ d })}>
                    <FileText className="size-5 text-ink-400" />
                    <div className="flex-1 min-w-0">
                      <p className="font-medium text-[15px] text-ink-900 truncate">{d.kind}</p>
                      <p className="text-[13px] text-ink-500 truncate">{d.expiresOn ? `Expires ${fmtDate(d.expiresOn)}` : 'No expiry'}</p>
                    </div>
                    {left !== undefined && left < 0 ? <Badge tone="danger">Expired</Badge> : left !== undefined && left <= 30 ? <Badge tone="warning">Soon</Badge> : d.verified ? <Badge tone="success">Verified</Badge> : null}
                  </ListRow>
                );
              })
            )}
          </GroupedList>
        </>
      )}

      {tab === 'pay' && (
        <GroupedList>
          {payroll.length === 0 ? (
            <EmptyState icon={FileText} title="No payroll yet" body={`Run payroll for ${localMonth()} from the Payroll page.`} action={<Button onClick={() => navigate('/payroll')}>Open payroll</Button>} />
          ) : (
            [...payroll].sort((a, b) => b.month.localeCompare(a.month)).map((p) => (
              <ListRow key={p.id}>
                <div className="flex-1 min-w-0">
                  <p className="font-semibold text-[15px] text-ink-900">{new Date(p.month + '-01T00:00:00').toLocaleDateString('en-IN', { month: 'long', year: 'numeric' })}</p>
                  <p className="text-[13px] text-ink-500">{p.workingDays} days × {money(p.dailyPay)}{p.advance ? ` − ${money(p.advance)} advance` : ''}</p>
                </div>
                <span className="font-semibold tabular-nums text-ink-900">{money(payrollNet(p))}</span>
                <Badge tone={PAYROLL_STATUS[p.status].tone}>{PAYROLL_STATUS[p.status].label}</Badge>
              </ListRow>
            ))
          )}
        </GroupedList>
      )}

      {tab === 'notes' && (
        <div className="grid lg:grid-cols-[1fr_340px] gap-4">
          <Card><ActivityTimeline caregiverId={cg.id} /></Card>
          <Card><RecordTasks caregiverId={cg.id} /></Card>
        </div>
      )}

      <CaregiverFormDrawer open={editOpen} onClose={() => setEditOpen(false)} caregiver={cg} />
      <AssignmentFormDrawer open={!!assignOpen} onClose={() => setAssignOpen(null)} assignment={assignOpen?.a} caregiverId={cg.id} />
      <DocumentFormDrawer open={!!docOpen} onClose={() => setDocOpen(null)} doc={docOpen?.d} ownerType="caregiver" ownerId={cg.id} />
    </PageShell>
  );
}
