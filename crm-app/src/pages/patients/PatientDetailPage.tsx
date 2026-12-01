import { useMemo, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { ArrowLeft, CalendarPlus, ClipboardCheck, ClipboardList, FilePlus2, FileText, HeartPulse, MoreHorizontal, Pencil, Pill, Plus, ReceiptIndianRupee, Trash2, UserPlus } from 'lucide-react';
import { useStore } from '@/store';
import { useAssignments, useCarePlans, useDocuments, usePatient, usePayments, useTerms, useVisits, derivedInvoiceStatus, invoiceBalance, invoiceTotal, daysBetween } from '@/store/homecare';
import { useInvoices } from '@/store/selectors';
import { fmtDate, fmtDateTime, localDate, money } from '@/lib/format';
import { ASSIGNMENT_STATUS, INVOICE_STATUS, MOBILITY, PATIENT_STATUS, PAYMENT_MODE, SHIFT_TYPE, VISIT_STATUS } from '@/lib/status';
import { vitalsSummary } from '@/lib/vitals';
import { daysToExpiry } from '@/lib/careDocs';
import type { Assignment, CareDocument, Visit } from '@/types';
import { Avatar, Badge, Button, Card, EmptyState, IconButton, Menu, PageShell, Segmented, confirm } from '@/ui';
import { ActivityTimeline } from '@/components/record/ActivityTimeline';
import { RecordTasks } from '@/components/record/RecordTasks';
import { CarePlanDrawer } from '@/components/homecare/CarePlanDrawer';
import { ContactButtons, GroupedList, InfoGrid, ListRow, SectionTitle, Stat } from '../homecare/shared';
import { PatientFormDrawer } from './PatientFormDrawer';
import { AssignmentFormDrawer } from '../assignments/AssignmentFormDrawer';
import { VisitFormDrawer } from '../schedule/VisitFormDrawer';
import { InvoiceFormDrawer } from '../invoices/InvoiceFormDrawer';
import { DocumentFormDrawer } from '../documents/DocumentFormDrawer';

type Tab = 'overview' | 'plan' | 'care' | 'visits' | 'billing' | 'docs' | 'notes';

export function PatientDetailPage() {
  const { id } = useParams();
  const navigate = useNavigate();
  const t = useTerms();
  const patient = usePatient(id);
  const data = useStore((s) => s.data);
  const remove = useStore((s) => s.remove);
  const assignments = useAssignments().filter((a) => a.patientId === id);
  const visits = useVisits().filter((v) => v.patientId === id);
  const plans = useCarePlans().filter((p) => p.patientId === id);
  const payments = usePayments();
  const invoices = useInvoices().filter((i) => i.patientId === id);
  const docs = useDocuments().filter((d) => d.ownerType === 'patient' && d.ownerId === id);
  const [tab, setTab] = useState<Tab>('overview');
  const [editOpen, setEditOpen] = useState(false);
  const [planOpen, setPlanOpen] = useState(false);
  const [assignOpen, setAssignOpen] = useState<{ a?: Assignment } | null>(null);
  const [visitOpen, setVisitOpen] = useState<{ v?: Visit } | null>(null);
  const [invoiceOpen, setInvoiceOpen] = useState(false);
  const [docOpen, setDocOpen] = useState<{ d?: CareDocument } | null>(null);
  const today = localDate();

  const money$ = useMemo(() => {
    let billed = 0;
    let due = 0;
    for (const inv of invoices) {
      if (inv.status === 'void' || inv.status === 'draft') continue;
      billed += invoiceTotal(inv);
      due += invoiceBalance(inv, payments);
    }
    return { billed, due, paid: payments.filter((p) => p.patientId === id).reduce((s, p) => s + p.amount, 0) };
  }, [invoices, payments, id]);

  if (!patient) {
    return (
      <PageShell>
        <EmptyState icon={HeartPulse} title={`${t.client} not found`} action={<Button onClick={() => navigate('/patients')}>Back to {t.clients.toLowerCase()}</Button>} />
      </PageShell>
    );
  }

  const active = assignments.filter((a) => a.status === 'active');
  const plan = plans.find((p) => p.status === 'active') ?? plans[0];
  const nextVisit = visits.find((v) => v.status === 'scheduled' && v.scheduledAt >= new Date().toISOString());
  const st = PATIENT_STATUS[patient.status];

  const del = async () => {
    if (await confirm({ title: `Delete ${patient.name}?`, body: `This removes the ${t.client.toLowerCase()} record. Invoices, ${t.visits.toLowerCase()} and ${t.assignments.toLowerCase()} stay, but lose the link.`, danger: true, confirmLabel: 'Delete' })) {
      remove('patients', patient.id);
      navigate('/patients');
    }
  };

  const tabs: { value: Tab; label: string; count?: number }[] = [
    { value: 'overview', label: 'Overview' },
    { value: 'plan', label: 'Care plan' },
    { value: 'care', label: t.assignments, count: assignments.length },
    { value: 'visits', label: t.visits, count: visits.length },
    { value: 'billing', label: 'Billing', count: invoices.length },
    { value: 'docs', label: 'Documents', count: docs.length },
    { value: 'notes', label: 'Notes' },
  ];

  return (
    <PageShell>
      <button onClick={() => navigate('/patients')} className="flex items-center gap-1 text-brand-600 text-[15px] font-medium mb-3 -ml-1 press-scale">
        <ArrowLeft className="size-4" /> {t.clients}
      </button>

      <Card className="mb-4">
        <div className="flex items-start gap-4">
          <Avatar name={patient.name} hue={patient.avatarHue} size={64} />
          <div className="flex-1 min-w-0">
            <div className="flex items-center gap-2 flex-wrap">
              <h1 className="font-display text-2xl font-bold tracking-tight text-ink-900">{patient.name}</h1>
              <Badge tone={st.tone}>{st.label}</Badge>
            </div>
            <p className="text-sm text-ink-500 mt-0.5">
              {[patient.code, patient.age ? `${patient.age} yrs` : '', patient.gender ? patient.gender[0].toUpperCase() + patient.gender.slice(1) : '', patient.bloodGroup, patient.area].filter(Boolean).join(' · ')}
            </p>
            {patient.familyName && (
              <p className="text-sm text-ink-700 mt-2">
                {patient.familyName}
                {patient.familyRelation ? <span className="text-ink-400"> ({patient.familyRelation})</span> : null}
              </p>
            )}
            <div className="mt-3 flex flex-wrap items-center gap-2">
              <ContactButtons phone={patient.familyPhone ?? patient.phone} />
              <Button size="sm" icon={<CalendarPlus className="size-3.5" />} onClick={() => setVisitOpen({})}>{t.visit}</Button>
              <Button size="sm" icon={<UserPlus className="size-3.5" />} onClick={() => setAssignOpen({})}>Assign {t.staff.toLowerCase()}</Button>
              <Button size="sm" icon={<ReceiptIndianRupee className="size-3.5" />} onClick={() => setInvoiceOpen(true)}>Bill</Button>
              <Button size="sm" icon={<ClipboardCheck className="size-3.5" />} onClick={() => navigate(`/portal?patient=${patient.id}`)}>Duty sheet</Button>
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
          <Stat label={`${t.staff} on duty`} value={active.reduce((n, a) => n + a.caregiverIds.length, 0)} tone="brand" />
          <Stat label={`Next ${t.visit.toLowerCase()}`} value={nextVisit ? fmtDate(nextVisit.scheduledAt) : '—'} />
          <Stat label="Billed" value={money(money$.billed)} />
          <Stat label="Still to collect" value={money(money$.due)} tone={money$.due > 0 ? 'warning' : 'success'} />
        </div>
      </Card>

      <div className="overflow-x-auto -mx-1 px-1 mb-4 no-scrollbar">
        <Segmented value={tab} onChange={setTab} options={tabs} />
      </div>

      {tab === 'overview' && (
        <div className="grid lg:grid-cols-2 gap-4">
          <Card>
            <SectionTitle>Care needs</SectionTitle>
            {patient.services.length > 0 && (
              <div className="flex flex-wrap gap-1.5 mb-3">{patient.services.map((s) => <Badge key={s} tone="brand">{s}</Badge>)}</div>
            )}
            <InfoGrid
              items={[
                { label: 'Conditions', value: patient.conditions },
                { label: 'Allergies', value: patient.allergies },
                { label: 'Mobility', value: patient.mobility && MOBILITY[patient.mobility] },
                { label: 'Referring doctor', value: patient.referringDoctor },
                { label: 'Referred by', value: patient.partnerId && data.partners[patient.partnerId]?.name },
              ]}
            />
          </Card>
          <Card>
            <SectionTitle>Home and family</SectionTitle>
            <InfoGrid
              items={[
                { label: 'Address', value: [patient.address, patient.area, patient.city].filter(Boolean).join(', ') },
                { label: 'Family contact', value: patient.familyName && `${patient.familyName}${patient.familyRelation ? ` (${patient.familyRelation})` : ''}` },
                { label: 'Family phone', value: patient.familyPhone },
                { label: 'Patient phone', value: patient.phone },
                { label: 'Emergency phone', value: patient.emergencyPhone },
                { label: 'Notes', value: patient.notes },
              ]}
            />
          </Card>
        </div>
      )}

      {tab === 'plan' && (
        plan ? (
          <Card>
            <div className="flex items-center justify-between mb-3">
              <div>
                <p className="font-semibold text-ink-900">Care plan</p>
                <p className="text-xs text-ink-500">Since {fmtDate(plan.startDate)}{plan.reviewDate ? ` · review ${fmtDate(plan.reviewDate)}` : ''}</p>
              </div>
              <div className="flex items-center gap-2">
                {plan.reviewDate && plan.reviewDate <= today && plan.status === 'active' && <Badge tone="warning">Review due</Badge>}
                <Button size="sm" icon={<Pencil className="size-3.5" />} onClick={() => setPlanOpen(true)}>Edit</Button>
              </div>
            </div>
            <InfoGrid items={[{ label: 'Diagnosis', value: plan.diagnosis }, { label: 'Goals', value: plan.goals }, { label: 'Diet', value: plan.diet }, { label: 'Precautions', value: plan.precautions }]} />
            {plan.medications.length > 0 && (
              <>
                <SectionTitle>Medicines</SectionTitle>
                <GroupedList>
                  {plan.medications.map((m) => (
                    <ListRow key={m.id}>
                      <Pill className="size-4 text-brand-600" />
                      <span className="flex-1 text-sm font-medium text-ink-900">{m.name}</span>
                      <span className="text-sm text-ink-500">{[m.dose, m.timing].filter(Boolean).join(' · ')}</span>
                    </ListRow>
                  ))}
                </GroupedList>
              </>
            )}
            {plan.activities.length > 0 && (
              <>
                <SectionTitle>Daily care</SectionTitle>
                <GroupedList>
                  {plan.activities.map((a) => (
                    <ListRow key={a.id}>
                      <ClipboardList className="size-4 text-brand-600" />
                      <span className="flex-1 text-sm text-ink-900">{a.label}</span>
                      <span className="text-sm text-ink-500">{a.frequency}</span>
                    </ListRow>
                  ))}
                </GroupedList>
              </>
            )}
          </Card>
        ) : (
          <GroupedList>
            <EmptyState icon={ClipboardList} title="No care plan yet" body="Write down the diagnosis, medicines, daily care and diet so every caregiver follows the same plan." action={<Button variant="primary" icon={<Plus className="size-4" />} onClick={() => setPlanOpen(true)}>Write care plan</Button>} />
          </GroupedList>
        )
      )}

      {tab === 'care' && (
        <>
          <div className="flex justify-end mb-2"><Button size="sm" icon={<Plus className="size-3.5" />} onClick={() => setAssignOpen({})}>Assign {t.staff.toLowerCase()}</Button></div>
          <GroupedList>
            {assignments.length === 0 ? (
              <EmptyState icon={UserPlus} title={`No ${t.assignments.toLowerCase()} yet`} body={`Place a ${t.staff.toLowerCase()} with ${patient.name} and set the daily rate.`} />
            ) : (
              assignments.map((a) => {
                const s = ASSIGNMENT_STATUS[a.status];
                const staff = a.caregiverIds.map((cid) => data.caregivers[cid]?.name).filter(Boolean).join(', ');
                return (
                  <ListRow key={a.id} onClick={() => setAssignOpen({ a })}>
                    <div className="flex-1 min-w-0">
                      <p className="font-semibold text-[15px] text-ink-900 truncate">{staff || `${t.staff} needed`}</p>
                      <p className="text-[13px] text-ink-500 truncate">{[a.code, SHIFT_TYPE[a.shiftType].label, a.service, `${fmtDate(a.startDate)}${a.endDate ? ` – ${fmtDate(a.endDate)}` : ' onwards'}`].filter(Boolean).join(' · ')}</p>
                      <p className="text-[12px] text-ink-400 mt-0.5">{money(a.dailyRate)} a day · {daysBetween(a.startDate, a.endDate && a.endDate < today ? a.endDate : today)} days so far</p>
                    </div>
                    <Badge tone={s.tone}>{s.label}</Badge>
                  </ListRow>
                );
              })
            )}
          </GroupedList>
        </>
      )}

      {tab === 'visits' && (
        <>
          <div className="flex justify-end mb-2"><Button size="sm" icon={<Plus className="size-3.5" />} onClick={() => setVisitOpen({})}>Schedule {t.visit.toLowerCase()}</Button></div>
          <GroupedList>
            {visits.length === 0 ? (
              <EmptyState icon={CalendarPlus} title={`No ${t.visits.toLowerCase()} yet`} body="Nursing, physio, doctor and lab visits show here with the vitals taken." />
            ) : (
              [...visits].reverse().map((v) => {
                const s = VISIT_STATUS[v.status];
                return (
                  <ListRow key={v.id} onClick={() => setVisitOpen({ v })}>
                    <div className="flex-1 min-w-0">
                      <p className="font-semibold text-[15px] text-ink-900 truncate">{fmtDateTime(v.scheduledAt)}</p>
                      <p className="text-[13px] text-ink-500 truncate">{[v.service, v.caregiverId && data.caregivers[v.caregiverId]?.name].filter(Boolean).join(' · ')}</p>
                      {v.vitals && <p className="text-[12px] text-brand-700 truncate mt-0.5">{vitalsSummary(v.vitals)}</p>}
                      {v.notes && <p className="text-[12px] text-ink-500 truncate">{v.notes}</p>}
                    </div>
                    <Badge tone={s.tone}>{s.label}</Badge>
                  </ListRow>
                );
              })
            )}
          </GroupedList>
        </>
      )}

      {tab === 'billing' && (
        <div className="space-y-4">
          <div className="flex justify-end"><Button size="sm" variant="primary" icon={<Plus className="size-3.5" />} onClick={() => setInvoiceOpen(true)}>New invoice</Button></div>
          <GroupedList>
            {invoices.length === 0 ? (
              <EmptyState icon={ReceiptIndianRupee} title="No invoices yet" body={`Bill days straight from an ${t.assignment.toLowerCase()}.`} />
            ) : (
              invoices.map((inv) => {
                const ds = derivedInvoiceStatus(inv, payments, today);
                const bal = invoiceBalance(inv, payments);
                return (
                  <ListRow key={inv.id} onClick={() => navigate(`/invoices/${inv.id}`)}>
                    <FileText className="size-5 text-ink-400" />
                    <div className="flex-1 min-w-0">
                      <p className="font-semibold text-[15px] text-ink-900">{inv.number}</p>
                      <p className="text-[13px] text-ink-500">{fmtDate(inv.createdAt)} · {money(invoiceTotal(inv))}{bal > 0 ? ` · ${money(bal)} due` : ''}</p>
                    </div>
                    <Badge tone={INVOICE_STATUS[ds].tone}>{INVOICE_STATUS[ds].label}</Badge>
                  </ListRow>
                );
              })
            )}
          </GroupedList>
          {payments.some((p) => p.patientId === id) && (
            <>
              <SectionTitle>Payments received</SectionTitle>
              <GroupedList>
                {payments.filter((p) => p.patientId === id).map((p) => (
                  <ListRow key={p.id}>
                    <div className="flex-1 min-w-0">
                      <p className="text-sm font-medium text-ink-900">{money(p.amount)}</p>
                      <p className="text-xs text-ink-500">{fmtDate(p.date)} · {PAYMENT_MODE[p.mode]}{p.reference ? ` · ${p.reference}` : ''}</p>
                    </div>
                  </ListRow>
                ))}
              </GroupedList>
            </>
          )}
        </div>
      )}

      {tab === 'docs' && (
        <>
          <div className="flex justify-end mb-2"><Button size="sm" icon={<FilePlus2 className="size-3.5" />} onClick={() => setDocOpen({})}>Add document</Button></div>
          <GroupedList>
            {docs.length === 0 ? (
              <EmptyState icon={FileText} title="No documents yet" body="Track prescriptions, discharge summaries, lab reports and consent forms, with a link to each file." />
            ) : (
              docs.map((d) => {
                const left = d.expiresOn ? daysToExpiry(d.expiresOn, today) : undefined;
                return (
                  <ListRow key={d.id} onClick={() => setDocOpen({ d })}>
                    <FileText className="size-5 text-ink-400" />
                    <div className="flex-1 min-w-0">
                      <p className="font-medium text-[15px] text-ink-900 truncate">{d.kind}</p>
                      <p className="text-[13px] text-ink-500 truncate">{[d.number, d.expiresOn && `Expires ${fmtDate(d.expiresOn)}`].filter(Boolean).join(' · ') || 'No expiry'}</p>
                    </div>
                    {left !== undefined && left < 0 ? <Badge tone="danger">Expired</Badge> : left !== undefined && left <= 30 ? <Badge tone="warning">Soon</Badge> : d.verified ? <Badge tone="success">Verified</Badge> : null}
                  </ListRow>
                );
              })
            )}
          </GroupedList>
        </>
      )}

      {tab === 'notes' && (
        <div className="grid lg:grid-cols-[1fr_340px] gap-4">
          <Card><ActivityTimeline patientId={patient.id} /></Card>
          <Card><RecordTasks patientId={patient.id} /></Card>
        </div>
      )}

      <PatientFormDrawer open={editOpen} onClose={() => setEditOpen(false)} patient={patient} />
      <CarePlanDrawer open={planOpen} onClose={() => setPlanOpen(false)} patientId={patient.id} plan={plan} />
      <AssignmentFormDrawer open={!!assignOpen} onClose={() => setAssignOpen(null)} assignment={assignOpen?.a} patientId={patient.id} service={patient.services[0]} />
      <VisitFormDrawer open={!!visitOpen} onClose={() => setVisitOpen(null)} visit={visitOpen?.v} patientId={patient.id} />
      <InvoiceFormDrawer open={invoiceOpen} onClose={() => setInvoiceOpen(false)} preset={{ patientId: patient.id, assignmentId: active[0]?.id }} />
      <DocumentFormDrawer open={!!docOpen} onClose={() => setDocOpen(null)} doc={docOpen?.d} ownerType="patient" ownerId={patient.id} />
    </PageShell>
  );
}
