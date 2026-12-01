import { useCallback, useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { ArrowRightLeft, BriefcaseMedical, Plus, UserRoundCheck } from 'lucide-react';
import { useStore } from '@/store';
import { useOrgId } from '@/store/selectors';
import { useApplicants, useSettings } from '@/store/homecare';
import { useQuickAdd } from '@/store/ui';
import { fmtDateTime, localDate, money } from '@/lib/format';
import { uid, nowIso } from '@/lib/id';
import { APPLICANT_ORDER, APPLICANT_STAGE } from '@/lib/status';
import type { Applicant, ApplicantStage, Caregiver, Gender } from '@/types';
import { Badge, Button, Drawer, EmptyState, IconButton, Input, Menu, PageHeader, PageShell, SearchField, Select, Textarea, confirm } from '@/ui';
import { ContactButtons, GroupedList, SectionTitle, SuggestInput } from '../homecare/shared';
import { clean, num } from '../homecare/util';
import { CaregiverFormDrawer } from '../caregivers/CaregiverFormDrawer';

/** ISO time → the value a datetime-local box expects, in the phone's own time zone. */
const localInput = (iso: string) => {
  const d = new Date(iso);
  return `${localDate(d)}T${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`;
};

const HIRING_SOURCES = ['WorkIndia', 'Referral', 'Walk-in', 'Nursing college', 'Indeed', 'Facebook', 'WhatsApp'];

export function HiringPage() {
  const settings = useSettings();
  const t = settings.terms;
  const applicants = useApplicants();
  const upsert = useStore((s) => s.upsert);
  const navigate = useNavigate();
  const [q, setQ] = useState('');
  const [editing, setEditing] = useState<Applicant | undefined>();
  const [formOpen, setFormOpen] = useState(false);
  const [hiring, setHiring] = useState<Applicant | undefined>();
  useQuickAdd('applicant', useCallback(() => { setEditing(undefined); setFormOpen(true); }, []));

  const n = q.trim().toLowerCase();
  const rows = applicants.filter((a) => !n || `${a.name} ${a.phone ?? ''} ${a.role} ${a.area ?? ''} ${a.source ?? ''}`.toLowerCase().includes(n));
  const move = (a: Applicant, stage: ApplicantStage) => {
    if (stage === 'hired' && !a.caregiverId) return setHiring(a);
    upsert('applicants', { ...a, stage, updatedAt: nowIso() });
  };
  const inFlow = applicants.filter((a) => !['hired', 'rejected'].includes(a.stage)).length;

  return (
    <PageShell>
      <PageHeader
        title="Hiring"
        subtitle={`${inFlow} in progress · ${applicants.filter((a) => a.stage === 'hired').length} hired`}
        action={<Button variant="primary" icon={<Plus className="size-4" />} onClick={() => { setEditing(undefined); setFormOpen(true); }}>New applicant</Button>}
      />
      <div className="mb-4 max-w-md"><SearchField value={q} onChange={setQ} placeholder="Search name, role, area, source…" /></div>

      {applicants.length === 0 ? (
        <GroupedList>
          <EmptyState icon={BriefcaseMedical} title="No applicants yet" body={`Track nurses and caretakers from WorkIndia, referrals and walk-ins through to hired. Hiring one adds them to ${t.staffPlural.toLowerCase()}.`} action={<Button variant="primary" icon={<Plus className="size-4" />} onClick={() => setFormOpen(true)}>New applicant</Button>} />
        </GroupedList>
      ) : (
        <div className="flex gap-3 overflow-x-auto pb-4 -mx-4 px-4 snap-x no-scrollbar">
          {APPLICANT_ORDER.map((stage) => {
            const col = rows.filter((a) => a.stage === stage);
            return (
              <div key={stage} className="w-[264px] shrink-0 snap-start">
                <p className="text-[13px] font-semibold text-ink-800 px-1 mb-2">{APPLICANT_STAGE[stage].label} <span className="text-ink-400 font-normal">{col.length}</span></p>
                <div className="space-y-2 min-h-[100px] rounded-[var(--radius-xl)] bg-black/[0.025] p-2">
                  {col.map((a) => (
                    <div key={a.id} className="rounded-2xl bg-white/90 ring-1 ring-black/[0.05] shadow-card p-3">
                      <button className="w-full text-left" onClick={() => { setEditing(a); setFormOpen(true); }}>
                        <p className="font-semibold text-sm text-ink-900 truncate">{a.name}</p>
                        <p className="text-xs text-ink-500 truncate">{[a.role, a.qualification, a.experienceYears ? `${a.experienceYears} yrs` : '', a.area].filter(Boolean).join(' · ')}</p>
                        {a.interviewAt && stage === 'interview' && <p className="text-xs text-warning-700 mt-1">Interview {fmtDateTime(a.interviewAt)}</p>}
                        {a.expectedPay ? <p className="text-xs text-ink-600 mt-1">Expects {money(a.expectedPay)} / day</p> : null}
                      </button>
                      <div className="flex items-center justify-between mt-2">
                        {a.source ? <Badge>{a.source}</Badge> : <span />}
                        <div className="flex items-center gap-1">
                          <ContactButtons phone={a.phone} size="sm" />
                          <Menu
                            trigger={<IconButton icon={<ArrowRightLeft className="size-4" />} label="Move" />}
                            items={APPLICANT_ORDER.filter((s) => s !== a.stage).map((s) => ({ label: s === 'hired' ? `Hire (add to ${t.staffPlural.toLowerCase()})` : APPLICANT_STAGE[s].label, icon: s === 'hired' ? <UserRoundCheck className="size-4" /> : undefined, onClick: () => move(a, s) }))}
                          />
                        </div>
                      </div>
                      {a.caregiverId && <button onClick={() => navigate(`/caregivers/${a.caregiverId}`)} className="mt-2 text-xs font-semibold text-brand-600">Open {t.staff.toLowerCase()} profile →</button>}
                    </div>
                  ))}
                </div>
              </div>
            );
          })}
        </div>
      )}

      <ApplicantDrawer open={formOpen} onClose={() => setFormOpen(false)} applicant={editing} roles={settings.staffRoles} areas={settings.serviceAreas} />
      <CaregiverFormDrawer
        open={!!hiring}
        onClose={() => setHiring(undefined)}
        preset={hiring && { name: hiring.name, phone: hiring.phone, gender: hiring.gender, role: hiring.role, qualification: hiring.qualification, experienceYears: hiring.experienceYears, area: hiring.area, dailyPay: hiring.expectedPay }}
        onSaved={(c: Caregiver) => {
          if (hiring) upsert('applicants', { ...hiring, stage: 'hired', caregiverId: c.id, updatedAt: nowIso() });
        }}
      />
    </PageShell>
  );
}

function ApplicantDrawer({ open, onClose, applicant, roles, areas }: { open: boolean; onClose: () => void; applicant?: Applicant; roles: string[]; areas: string[] }) {
  const upsert = useStore((s) => s.upsert);
  const remove = useStore((s) => s.remove);
  const orgId = useOrgId();
  const blank = { name: '', phone: '', gender: '' as Gender | '', role: roles[0] ?? '', qualification: '', experienceYears: '', area: '', source: '', stage: 'applied' as ApplicantStage, interviewAt: '', expectedPay: '', notes: '' };
  const [f, setF] = useState(blank);
  const set = (k: keyof typeof f) => (e: { target: { value: string } }) => setF((s) => ({ ...s, [k]: e.target.value }));

  useEffect(() => {
    if (!open) return;
    const a = applicant;
    setF({
      name: a?.name ?? '', phone: a?.phone ?? '', gender: a?.gender ?? '', role: a?.role ?? roles[0] ?? '', qualification: a?.qualification ?? '', experienceYears: a?.experienceYears?.toString() ?? '',
      area: a?.area ?? '', source: a?.source ?? '', stage: a?.stage ?? 'applied', interviewAt: a?.interviewAt ? localInput(a.interviewAt) : '', expectedPay: a?.expectedPay?.toString() ?? '', notes: a?.notes ?? '',
    });
  }, [open, applicant, roles]);

  const save = () => {
    if (!f.name.trim()) return;
    upsert('applicants', {
      id: applicant?.id ?? uid('app_'), orgId, name: f.name.trim(), phone: clean(f.phone), gender: f.gender || undefined, role: f.role.trim() || 'Caretaker', qualification: clean(f.qualification),
      experienceYears: num(f.experienceYears), area: clean(f.area), source: clean(f.source), stage: f.stage, interviewAt: f.interviewAt ? new Date(f.interviewAt).toISOString() : undefined,
      expectedPay: num(f.expectedPay), caregiverId: applicant?.caregiverId, notes: clean(f.notes), createdAt: applicant?.createdAt ?? nowIso(), updatedAt: nowIso(),
    });
    onClose();
  };
  const del = async () => {
    if (applicant && (await confirm({ title: `Remove ${applicant.name}?`, body: 'This removes the applicant from hiring.', danger: true, confirmLabel: 'Remove' }))) {
      remove('applicants', applicant.id);
      onClose();
    }
  };

  return (
    <Drawer
      open={open}
      onClose={onClose}
      width={500}
      title={applicant ? applicant.name : 'New applicant'}
      footer={
        <>
          {applicant && <Button variant="ghost" onClick={del} className="mr-auto text-danger-600">Remove</Button>}
          <Button onClick={onClose}>Cancel</Button>
          <Button variant="primary" onClick={save} disabled={!f.name.trim()}>Save</Button>
        </>
      }
    >
      <div className="space-y-4">
        <Input label="Full name" required value={f.name} onChange={set('name')} autoFocus />
        <div className="grid grid-cols-2 gap-3">
          <Input label="Phone" type="tel" value={f.phone} onChange={set('phone')} />
          <Select label="Gender" value={f.gender} onChange={set('gender')}>
            <option value="">—</option>
            <option value="female">Female</option>
            <option value="male">Male</option>
            <option value="other">Other</option>
          </Select>
          <SuggestInput id="app-role" label="Role" value={f.role} onChange={(v) => setF((s) => ({ ...s, role: v }))} options={roles} />
          <Input label="Qualification" value={f.qualification} onChange={set('qualification')} />
          <Input label="Experience (years)" inputMode="numeric" value={f.experienceYears} onChange={set('experienceYears')} />
          <SuggestInput id="app-area" label="Area" value={f.area} onChange={(v) => setF((s) => ({ ...s, area: v }))} options={areas} />
          <SuggestInput id="app-src" label="Source" value={f.source} onChange={(v) => setF((s) => ({ ...s, source: v }))} options={HIRING_SOURCES} />
          <Input label="Expected pay (₹/day)" inputMode="decimal" value={f.expectedPay} onChange={set('expectedPay')} />
        </div>
        <SectionTitle>Progress</SectionTitle>
        <div className="grid grid-cols-2 gap-3">
          <Select label="Stage" value={f.stage} onChange={set('stage')}>
            {APPLICANT_ORDER.filter((s) => s !== 'hired' || f.stage === 'hired').map((s) => <option key={s} value={s}>{APPLICANT_STAGE[s].label}</option>)}
          </Select>
          <Input label="Interview" type="datetime-local" value={f.interviewAt} onChange={set('interviewAt')} />
        </div>
        <Textarea label="Notes" value={f.notes} onChange={set('notes')} />
      </div>
    </Drawer>
  );
}
