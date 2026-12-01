import { useMemo } from 'react';
import { useNavigate } from 'react-router-dom';
import { AlarmClock, ArrowRight, BedDouble, CalendarClock, FileWarning, HeartPulse, IndianRupee, Inbox, UsersRound } from 'lucide-react';
import { useStore } from '@/store';
import { useCurrentProfile, useInvoices, useTasks } from '@/store/selectors';
import { useAssignments, useCaregivers, useDocuments, useEnquiries, usePatients, usePayments, useSettings, useVisits, derivedInvoiceStatus, invoiceBalance } from '@/store/homecare';
import { fmtDate, fmtTime, localDate, localMonth, money } from '@/lib/format';
import { isDueToday, isOverdue } from '@/lib/stats';
import { daysToExpiry } from '@/lib/careDocs';
import { ENQUIRY_OPEN, ENQUIRY_STATUS, VISIT_STATUS } from '@/lib/status';
import { Avatar, Badge, Card, cn } from '@/ui';
import { GetStarted } from '@/components/GetStarted';
import { CompanyMark } from '@/components/workspace/CompanyMark';
import { CountUp } from '@/motion';

function greetingWord() {
  const h = new Date().getHours();
  if (h < 12) return 'Good morning';
  if (h < 17) return 'Good afternoon';
  return 'Good evening';
}

function Tile({ label, value, sub, icon: Icon, tone, onClick, live }: { label: string; value: string | number; sub?: string; icon: typeof HeartPulse; tone: string; onClick?: () => void; live?: boolean }) {
  return (
    <button onClick={onClick} className="text-left rounded-[var(--radius-xl)] bg-white/80 backdrop-blur-xl ring-1 ring-black/[0.05] shadow-card p-4 hover-lift press-scale sheen-sweep">
      <div className={cn('h-9 w-9 rounded-2xl flex items-center justify-center mb-3', tone)}><Icon className={cn('size-[18px]', live && 'beat')} strokeWidth={2.2} /></div>
      <p className="font-display text-2xl font-bold tabular-nums text-ink-900 leading-none"><CountUp value={value} /></p>
      <p className="text-[13px] font-medium text-ink-600 mt-1.5">{label}</p>
      {sub && <p className="text-[11px] text-ink-400 mt-0.5">{sub}</p>}
    </button>
  );
}

function Section({ title, action, onAction, children }: { title: string; action?: string; onAction?: () => void; children: React.ReactNode }) {
  return (
    <Card className="!p-0 overflow-hidden">
      <div className="flex items-center justify-between px-4 pt-4 pb-2">
        <p className="font-semibold text-[15px] text-ink-900">{title}</p>
        {action && <button onClick={onAction} className="text-[13px] font-semibold text-brand-600 flex items-center gap-0.5">{action}<ArrowRight className="size-3.5" /></button>}
      </div>
      <div className="ios-list">{children}</div>
    </Card>
  );
}

const Empty = ({ children }: { children: React.ReactNode }) => <p className="px-4 pb-4 text-sm text-ink-400">{children}</p>;

/** Home for a home-care company: today's visits, who's on duty, follow-ups, money to collect and expiring documents. */
export function HomeCareDashboard() {
  const navigate = useNavigate();
  const profile = useCurrentProfile();
  const settings = useSettings();
  const orgName = useStore((s) => s.orgName);
  const data = useStore((s) => s.data);
  const t = settings.terms;
  const patients = usePatients();
  const caregivers = useCaregivers();
  const enquiries = useEnquiries();
  const assignments = useAssignments();
  const visits = useVisits();
  const invoices = useInvoices();
  const payments = usePayments();
  const docs = useDocuments();
  const tasks = useTasks();
  const today = localDate();
  const month = localMonth();

  const todayVisits = visits.filter((v) => localDate(new Date(v.scheduledAt)) === today);
  const active = assignments.filter((a) => a.status === 'active');
  const onDuty = new Set(active.flatMap((a) => a.caregiverIds)).size;
  const followUps = enquiries.filter((e) => ENQUIRY_OPEN.includes(e.status) && e.followUpAt && e.followUpAt <= today).sort((a, b) => (a.followUpAt ?? '').localeCompare(b.followUpAt ?? ''));
  const unpaid = useMemo(
    () =>
      invoices
        .map((inv) => ({ inv, status: derivedInvoiceStatus(inv, payments, today), due: invoiceBalance(inv, payments) }))
        .filter((x) => x.due > 0 && x.status !== 'draft' && x.status !== 'void')
        .sort((a, b) => a.inv.dueDate.localeCompare(b.inv.dueDate)),
    [invoices, payments, today],
  );
  const toCollect = unpaid.reduce((s, x) => s + x.due, 0);
  const collected = payments.filter((p) => p.date.startsWith(month)).reduce((s, p) => s + p.amount, 0);
  const dailyBilling = active.reduce((s, a) => s + a.dailyRate, 0);
  const expiring = docs.filter((d) => d.expiresOn && daysToExpiry(d.expiresOn, today) <= 30).sort((a, b) => (a.expiresOn ?? '').localeCompare(b.expiresOn ?? ''));
  const myTasks = tasks.filter((x) => isDueToday(x) || isOverdue(x));
  const needStaff = active.filter((a) => a.caregiverIds.length === 0);
  const dateLine = new Date().toLocaleDateString('en-IN', { weekday: 'long', day: 'numeric', month: 'long' });

  return (
    <div className="px-4 sm:px-6 lg:px-8 py-5 max-w-[1400px] mx-auto">
      <div className="flex items-center gap-3 mb-5">
        <CompanyMark brand={settings.brand} name={orgName} size={44} />
        <div className="min-w-0">
          <p className="text-[13px] font-semibold uppercase tracking-wide text-ink-400">{dateLine}</p>
          <h1 className="large-title text-ink-900 truncate">{greetingWord()}{profile?.name ? `, ${profile.name.split(' ')[0]}` : ''}</h1>
        </div>
      </div>

      <GetStarted />

      <div className="grid grid-cols-2 lg:grid-cols-4 gap-3 mb-5 stagger">
        <Tile label={`${t.clients} under care`} value={patients.filter((p) => p.status === 'active').length} sub={`${onDuty} ${t.staffPlural.toLowerCase()} on duty`} icon={HeartPulse} live tone="bg-brand-50 text-brand-600" onClick={() => navigate('/patients')} />
        <Tile label={`${t.visits} today`} value={todayVisits.length} sub={`${todayVisits.filter((v) => v.status === 'completed').length} done`} icon={CalendarClock} tone="bg-sky-50 text-sky-600" onClick={() => navigate('/schedule')} />
        <Tile label="Still to collect" value={money(toCollect)} sub={`${money(collected)} collected this month`} icon={IndianRupee} tone="bg-warning-50 text-warning-600" onClick={() => navigate('/invoices')} />
        <Tile label="Billing per day" value={money(dailyBilling)} sub={`${active.length} running ${t.assignments.toLowerCase()}`} icon={BedDouble} tone="bg-success-50 text-success-600" onClick={() => navigate('/assignments')} />
      </div>

      <div className="grid lg:grid-cols-3 gap-4 stagger" style={{ ['--stagger-base' as string]: '240ms', ['--stagger-step' as string]: '60ms' }}>
        <Section title={`Today's ${t.visits.toLowerCase()}`} action="Schedule" onAction={() => navigate('/schedule')}>
          {todayVisits.length === 0 ? (
            <Empty>No {t.visits.toLowerCase()} scheduled today.</Empty>
          ) : (
            todayVisits.slice(0, 6).map((v) => (
              <button key={v.id} onClick={() => navigate('/schedule')} className="w-full flex items-center gap-3 px-4 py-2.5 text-left hover:bg-white">
                <span className="w-14 text-sm font-semibold tabular-nums text-ink-900">{fmtTime(v.scheduledAt)}</span>
                <div className="flex-1 min-w-0">
                  <p className="text-sm font-medium text-ink-900 truncate">{data.patients[v.patientId]?.name}</p>
                  <p className="text-xs text-ink-500 truncate">{[v.service, v.caregiverId && data.caregivers[v.caregiverId]?.name].filter(Boolean).join(' · ')}</p>
                </div>
                <Badge tone={VISIT_STATUS[v.status].tone}>{VISIT_STATUS[v.status].label}</Badge>
              </button>
            ))
          )}
        </Section>

        <Section title={`${t.enquiries} to follow up`} action={t.enquiries} onAction={() => navigate('/enquiries')}>
          {followUps.length === 0 ? (
            <Empty>Nothing due. New {t.enquiries.toLowerCase()} with a follow-up date land here.</Empty>
          ) : (
            followUps.slice(0, 6).map((e) => (
              <button key={e.id} onClick={() => navigate(`/enquiries?open=${e.id}`)} className="w-full flex items-center gap-3 px-4 py-2.5 text-left hover:bg-white">
                <Inbox className="size-4 text-ink-400 shrink-0" />
                <div className="flex-1 min-w-0">
                  <p className="text-sm font-medium text-ink-900 truncate">{e.contactName}</p>
                  <p className="text-xs text-ink-500 truncate">{[ENQUIRY_STATUS[e.status].label, e.service, e.location].filter(Boolean).join(' · ')}</p>
                </div>
                <Badge tone={e.followUpAt! < today ? 'danger' : 'warning'}>{e.followUpAt! < today ? fmtDate(e.followUpAt!) : 'Today'}</Badge>
              </button>
            ))
          )}
        </Section>

        <Section title="Money to collect" action="Billing" onAction={() => navigate('/invoices')}>
          {unpaid.length === 0 ? (
            <Empty>Every issued invoice is paid.</Empty>
          ) : (
            unpaid.slice(0, 6).map(({ inv, status, due }) => (
              <button key={inv.id} onClick={() => navigate(`/invoices/${inv.id}`)} className="w-full flex items-center gap-3 px-4 py-2.5 text-left hover:bg-white">
                <div className="flex-1 min-w-0">
                  <p className="text-sm font-medium text-ink-900 truncate">{(inv.patientId && data.patients[inv.patientId]?.name) || inv.number}</p>
                  <p className="text-xs text-ink-500">{inv.number} · due {fmtDate(inv.dueDate)}</p>
                </div>
                <span className={cn('text-sm font-semibold tabular-nums', status === 'overdue' ? 'text-danger-600' : 'text-ink-900')}>{money(due)}</span>
              </button>
            ))
          )}
        </Section>

        <Section title={`${t.staffPlural} on duty`} action={t.assignments} onAction={() => navigate('/assignments')}>
          {needStaff.length > 0 && (
            <p className="mx-4 mb-2 rounded-xl bg-warning-50 text-warning-700 text-xs font-medium px-3 py-2">{needStaff.length} {needStaff.length === 1 ? t.assignment.toLowerCase() : t.assignments.toLowerCase()} need a {t.staff.toLowerCase()}</p>
          )}
          {active.length === 0 ? (
            <Empty>No running {t.assignments.toLowerCase()}.</Empty>
          ) : (
            active.slice(0, 6).map((a) => {
              const c = a.caregiverIds[0] ? data.caregivers[a.caregiverIds[0]] : undefined;
              return (
                <button key={a.id} onClick={() => navigate(`/patients/${a.patientId}`)} className="w-full flex items-center gap-3 px-4 py-2.5 text-left hover:bg-white">
                  {c ? <Avatar name={c.name} hue={c.avatarHue} size={30} /> : <div className="h-[30px] w-[30px] rounded-full bg-warning-50" />}
                  <div className="flex-1 min-w-0">
                    <p className="text-sm font-medium text-ink-900 truncate">{a.caregiverIds.map((id) => data.caregivers[id]?.name).filter(Boolean).join(', ') || `${t.staff} needed`}</p>
                    <p className="text-xs text-ink-500 truncate">at {data.patients[a.patientId]?.name}</p>
                  </div>
                </button>
              );
            })
          )}
        </Section>

        <Section title="Your tasks" action="Tasks" onAction={() => navigate('/tasks')}>
          {myTasks.length === 0 ? (
            <Empty>Nothing due today.</Empty>
          ) : (
            myTasks.slice(0, 6).map((x) => (
              <button key={x.id} onClick={() => navigate('/tasks')} className="w-full flex items-center gap-3 px-4 py-2.5 text-left hover:bg-white">
                <AlarmClock className={cn('size-4 shrink-0', isOverdue(x) ? 'text-danger-500' : 'text-warning-500')} />
                <p className="flex-1 text-sm text-ink-900 truncate">{x.title}</p>
                <span className="text-xs text-ink-400">{fmtTime(x.dueAt)}</span>
              </button>
            ))
          )}
        </Section>

        <Section title="Documents to check" action="Documents" onAction={() => navigate('/documents')}>
          {expiring.length === 0 ? (
            <Empty>No documents expire in the next 30 days.</Empty>
          ) : (
            expiring.slice(0, 6).map((d) => {
              const left = daysToExpiry(d.expiresOn!, today);
              const who = d.ownerType === 'patient' ? data.patients[d.ownerId]?.name : data.caregivers[d.ownerId]?.name;
              return (
                <button key={d.id} onClick={() => navigate(d.ownerType === 'patient' ? `/patients/${d.ownerId}` : `/caregivers/${d.ownerId}`)} className="w-full flex items-center gap-3 px-4 py-2.5 text-left hover:bg-white">
                  <FileWarning className={cn('size-4 shrink-0', left < 0 ? 'text-danger-500' : 'text-warning-500')} />
                  <div className="flex-1 min-w-0">
                    <p className="text-sm font-medium text-ink-900 truncate">{d.kind}</p>
                    <p className="text-xs text-ink-500 truncate">{who}</p>
                  </div>
                  <Badge tone={left < 0 ? 'danger' : 'warning'}>{left < 0 ? 'Expired' : `${left}d`}</Badge>
                </button>
              );
            })
          )}
        </Section>
      </div>

      {caregivers.length === 0 && patients.length === 0 && (
        <p className="text-center text-sm text-ink-400 mt-6 flex items-center justify-center gap-1.5"><UsersRound className="size-4" /> Start by adding your {t.staffPlural.toLowerCase()} and your first {t.client.toLowerCase()}.</p>
      )}
    </div>
  );
}
