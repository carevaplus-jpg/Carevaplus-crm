import { useMemo, useState, type ReactNode } from 'react';
import { useNavigate } from 'react-router-dom';
import { AlarmClock, ArrowRight, BedDouble, CalendarClock, ChevronRight, FileWarning, HandCoins, HeartPulse, IndianRupee, Inbox, SlidersHorizontal, Sparkles, UsersRound } from 'lucide-react';
import { useStore } from '@/store';
import { useCurrentProfile, useInvoices, useTasks } from '@/store/selectors';
import { useAssignments, useCaregivers, useDocuments, useEnquiries, useModules, usePatients, usePayments, useSettings, useVisits, derivedInvoiceStatus, invoiceBalance } from '@/store/homecare';
import { usePrefs, type HomeSection } from '@/store/prefs';
import { useUi } from '@/store/ui';
import { fmtDate, fmtTime, localDate, localMonth, money } from '@/lib/format';
import { isDueToday, isOverdue } from '@/lib/stats';
import { daysToExpiry } from '@/lib/careDocs';
import { ENQUIRY_OPEN, ENQUIRY_STATUS, VISIT_STATUS } from '@/lib/status';
import { CAREVA_LOGO, isCareva } from '@/lib/brandAssets';
import { haptic, ImpactStyle } from '@/lib/native';
import type { Invoice, Terminology } from '@/types';
import { Avatar, Badge, Card, Modal, cn } from '@/ui';
import { GetStarted } from '@/components/GetStarted';
import { CompanyMark } from '@/components/workspace/CompanyMark';
import { RecordPaymentModal } from '@/components/homecare/RecordPaymentModal';
import { CREATE_ROUTES, quickActionDefs, type QuickActionDef } from '@/components/homecare/quickActions';
import { CountUp, StreamText } from '@/motion';
import { ContactButtons } from './shared';

function greetingWord() {
  const h = new Date().getHours();
  if (h < 5) return 'Good night';
  if (h < 12) return 'Good morning';
  if (h < 17) return 'Good afternoon';
  return 'Good evening';
}

const plural = (n: number, one: string, many: string) => `${n} ${(n === 1 ? one : many).toLowerCase()}`;

/** The day in one sentence, like an assistant would say it. */
function dayBrief(x: { visits: number; done: number; followUps: number; toCollect: number; docs: number; needStaff: number }, t: Terminology): string {
  const parts: string[] = [];
  if (x.visits) parts.push(`${plural(x.visits, t.visit, t.visits)} today${x.done ? ` (${x.done} done)` : ''}`);
  if (x.followUps) parts.push(`${plural(x.followUps, t.enquiry, t.enquiries)} to follow up`);
  if (x.toCollect > 0) parts.push(`${money(x.toCollect)} to collect`);
  if (x.needStaff) parts.push(`${plural(x.needStaff, t.assignment, t.assignments)} waiting for a ${t.staff.toLowerCase()}`);
  if (x.docs) parts.push(`${plural(x.docs, 'document', 'documents')} to check`);
  if (parts.length === 0) return 'A calm day. Nothing needs you right now.';
  const list = parts.length === 1 ? parts[0] : `${parts.slice(0, -1).join(', ')} and ${parts[parts.length - 1]}`;
  return `You have ${list}.`;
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

function Section({ title, action, onAction, children }: { title: string; action?: string; onAction?: () => void; children: ReactNode }) {
  return (
    <Card className="!p-0 overflow-hidden">
      <div className="flex items-center justify-between px-4 pt-4 pb-2">
        <p className="font-semibold text-[15px] text-ink-900">{title}</p>
        {action && (
          <button onClick={onAction} className="group text-[13px] font-semibold text-brand-600 flex items-center gap-0.5 rounded-full px-2 py-1 -mr-2 hover:bg-brand-50 transition-colors">
            {action}
            <ArrowRight className="size-3.5 transition-transform group-hover:translate-x-0.5" />
          </button>
        )}
      </div>
      <div className="ios-list stagger-rows">{children}</div>
    </Card>
  );
}

/** A list row: the main part opens the record, buttons on the right act on it. */
function Row({ onOpen, children, actions }: { onOpen: () => void; children: ReactNode; actions?: ReactNode }) {
  return (
    <div className="row-hover flex items-center gap-2 pr-3 hover:bg-white">
      <button onClick={onOpen} className="flex-1 min-w-0 flex items-center gap-3 pl-4 py-2.5 text-left">
        {children}
        {!actions && <ChevronRight className="row-go size-4 text-ink-300 shrink-0" />}
      </button>
      {actions}
    </div>
  );
}

const Empty = ({ children }: { children: ReactNode }) => <p className="px-4 pb-4 text-sm text-ink-400">{children}</p>;

/** Shortcuts under the greeting, styled like an assistant's composer with suggestion chips. */
function Composer({ actions, onAction, onEdit }: { actions: QuickActionDef[]; onAction: (a: QuickActionDef) => void; onEdit: () => void }) {
  return (
    <div className="composer mb-5 rounded-[22px] bg-white/85 backdrop-blur-xl ring-1 ring-black/[0.06] shadow-card p-2">
      <div className="flex items-center justify-between gap-2 pl-2.5 pr-1 pt-1">
        <p className="flex items-center gap-1.5 text-[13px] font-semibold text-ink-500">
          <Sparkles className="size-3.5 text-brand-500" />
          Quick actions
        </p>
        <button onClick={onEdit} className="h-7 px-2.5 rounded-full text-[12px] font-semibold text-brand-600 hover:bg-brand-50 transition-colors">
          Edit
        </button>
      </div>
      {actions.length === 0 && <p className="px-2.5 pb-2 pt-1 text-sm text-ink-400">No shortcuts pinned. Tap Edit to pick some.</p>}
      {actions.length > 0 && (
        <div className="flex gap-2 overflow-x-auto no-scrollbar px-1 pt-1.5 pb-1 stagger" style={{ ['--stagger-base' as string]: '160ms', ['--stagger-step' as string]: '40ms' }}>
          {actions.map((a) => {
            const Icon = a.icon;
            return (
              <button
                key={a.key}
                onClick={() => onAction(a)}
                className="chip shrink-0 inline-flex items-center gap-2 h-9 pl-1.5 pr-3.5 rounded-full bg-white ring-1 ring-black/[0.07] text-[13px] font-medium text-ink-700 hover:bg-surface-50"
              >
                <span className={cn('chip__icon h-6 w-6 rounded-full flex items-center justify-center', a.tone)}>
                  <Icon className="size-3.5" strokeWidth={2.3} />
                </span>
                {a.label}
              </button>
            );
          })}
        </div>
      )}
    </div>
  );
}

/** Picks which bill a payment is for, then opens the usual payment form. */
function CollectPicker({ open, onClose, unpaid, names, onPick }: { open: boolean; onClose: () => void; unpaid: { inv: Invoice; due: number; status: string }[]; names: (inv: Invoice) => string; onPick: (inv: Invoice) => void }) {
  return (
    <Modal open={open} onClose={onClose} title="Record a payment">
      {unpaid.length === 0 ? (
        <p className="text-sm text-ink-500">Every issued invoice is paid. Nothing to collect.</p>
      ) : (
        <div className="-mx-2 stagger-rows">
          {unpaid.map(({ inv, due, status }) => (
            <button key={inv.id} onClick={() => onPick(inv)} className="row-hover w-full flex items-center gap-3 px-2 py-2.5 rounded-xl text-left hover:bg-white">
              <span className="h-9 w-9 rounded-full bg-success-50 text-success-600 flex items-center justify-center shrink-0"><HandCoins className="size-4" /></span>
              <div className="flex-1 min-w-0">
                <p className="text-sm font-medium text-ink-900 truncate">{names(inv)}</p>
                <p className="text-xs text-ink-500">{inv.number} · due {fmtDate(inv.dueDate)}</p>
              </div>
              <span className={cn('text-sm font-semibold tabular-nums', status === 'overdue' ? 'text-danger-600' : 'text-ink-900')}>{money(due)}</span>
              <ChevronRight className="row-go size-4 text-ink-300" />
            </button>
          ))}
        </div>
      )}
    </Modal>
  );
}

/** Home for a home-care company: today's visits, who's on duty, follow-ups, money to collect and expiring documents. */
export function HomeCareDashboard() {
  const navigate = useNavigate();
  const profile = useCurrentProfile();
  const settings = useSettings();
  const modules = useModules();
  const orgName = useStore((s) => s.orgName);
  const data = useStore((s) => s.data);
  const setRequestNew = useUi((s) => s.setRequestNew);
  const openPersonalize = useUi((s) => s.setPersonalizeOpen);
  const prefs = usePrefs();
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
  const [picking, setPicking] = useState(false);
  const [paying, setPaying] = useState<Invoice | null>(null);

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

  const careva = isCareva(orgName);
  const compact = prefs.density === 'compact';
  const rows = compact ? 4 : 6;
  const name = prefs.nickname.trim() || profile?.name?.split(' ')[0] || '';
  const greeting = `${greetingWord()}${name ? `, ${name}` : ''}`;
  const brief = dayBrief({ visits: todayVisits.length, done: todayVisits.filter((v) => v.status === 'completed').length, followUps: followUps.length, toCollect, docs: expiring.length, needStaff: needStaff.length }, t);
  const billName = (inv: Invoice) => (inv.patientId && data.patients[inv.patientId]?.name) || inv.number;

  const defs = quickActionDefs(t).filter((d) => modules[d.module]);
  const shortcuts = prefs.quickActions.map((k) => defs.find((d) => d.key === k)).filter((d): d is QuickActionDef => !!d);
  const runAction = (a: QuickActionDef) => {
    haptic(ImpactStyle.Light);
    if (a.key === 'payment') return setPicking(true);
    if (a.kind) {
      navigate(CREATE_ROUTES[a.kind]);
      setRequestNew(a.kind);
    }
  };

  const sections: Record<HomeSection, ReactNode> = {
    visits: (
      <Section key="visits" title={`Today's ${t.visits.toLowerCase()}`} action="Schedule" onAction={() => navigate('/schedule')}>
        {todayVisits.length === 0 ? (
          <Empty>No {t.visits.toLowerCase()} scheduled today.</Empty>
        ) : (
          todayVisits.slice(0, rows).map((v) => (
            <Row key={v.id} onOpen={() => navigate('/schedule')}>
              <span className="w-[4.25rem] shrink-0 whitespace-nowrap text-sm font-semibold tabular-nums text-ink-900">{fmtTime(v.scheduledAt)}</span>
              <div className="flex-1 min-w-0">
                <p className="text-sm font-medium text-ink-900 truncate">{data.patients[v.patientId]?.name}</p>
                <p className="text-xs text-ink-500 truncate">{[v.service, v.caregiverId && data.caregivers[v.caregiverId]?.name].filter(Boolean).join(' · ')}</p>
              </div>
              <Badge tone={VISIT_STATUS[v.status].tone}>{VISIT_STATUS[v.status].label}</Badge>
            </Row>
          ))
        )}
      </Section>
    ),
    followUps: (
      <Section key="followUps" title={`${t.enquiries} to follow up`} action={t.enquiries} onAction={() => navigate('/enquiries')}>
        {followUps.length === 0 ? (
          <Empty>Nothing due. New {t.enquiries.toLowerCase()} with a follow-up date land here.</Empty>
        ) : (
          followUps.slice(0, rows).map((e) => (
            <Row key={e.id} onOpen={() => navigate(`/enquiries?open=${e.id}`)} actions={e.phone ? <ContactButtons phone={e.phone} size="sm" /> : undefined}>
              <Inbox className="size-4 text-ink-400 shrink-0" />
              <div className="flex-1 min-w-0">
                <p className="text-sm font-medium text-ink-900 truncate">{e.contactName}</p>
                <p className="text-xs text-ink-500 truncate">{[ENQUIRY_STATUS[e.status].label, e.service, e.location].filter(Boolean).join(' · ')}</p>
              </div>
              <Badge tone={e.followUpAt! < today ? 'danger' : 'warning'}>{e.followUpAt! < today ? fmtDate(e.followUpAt!) : 'Today'}</Badge>
            </Row>
          ))
        )}
      </Section>
    ),
    money: (
      <Section key="money" title="Money to collect" action="Billing" onAction={() => navigate('/invoices')}>
        {unpaid.length === 0 ? (
          <Empty>Every issued invoice is paid.</Empty>
        ) : (
          unpaid.slice(0, rows).map(({ inv, status, due }) => (
            <Row
              key={inv.id}
              onOpen={() => navigate(`/invoices/${inv.id}`)}
              actions={
                <button onClick={() => setPaying(inv)} className="h-8 px-3 rounded-full bg-success-50 text-success-700 text-xs font-semibold press-scale hover:brightness-95 transition">
                  Collect
                </button>
              }
            >
              <div className="flex-1 min-w-0">
                <p className="text-sm font-medium text-ink-900 truncate">{billName(inv)}</p>
                <p className="text-xs text-ink-500">{inv.number} · due {fmtDate(inv.dueDate)}</p>
              </div>
              <span className={cn('text-sm font-semibold tabular-nums', status === 'overdue' ? 'text-danger-600' : 'text-ink-900')}>{money(due)}</span>
            </Row>
          ))
        )}
      </Section>
    ),
    onDuty: (
      <Section key="onDuty" title={`${t.staffPlural} on duty`} action={t.assignments} onAction={() => navigate('/assignments')}>
        {needStaff.length > 0 && (
          <p className="mx-4 mb-2 rounded-xl bg-warning-50 text-warning-700 text-xs font-medium px-3 py-2">{needStaff.length} {needStaff.length === 1 ? `${t.assignment.toLowerCase()} needs` : `${t.assignments.toLowerCase()} need`} a {t.staff.toLowerCase()}</p>
        )}
        {active.length === 0 ? (
          <Empty>No running {t.assignments.toLowerCase()}.</Empty>
        ) : (
          active.slice(0, rows).map((a) => {
            const c = a.caregiverIds[0] ? data.caregivers[a.caregiverIds[0]] : undefined;
            return (
              <Row key={a.id} onOpen={() => navigate(`/patients/${a.patientId}`)} actions={c?.phone ? <ContactButtons phone={c.phone} size="sm" /> : undefined}>
                {c ? <Avatar name={c.name} hue={c.avatarHue} size={30} /> : <div className="h-[30px] w-[30px] rounded-full bg-warning-50" />}
                <div className="flex-1 min-w-0">
                  <p className="text-sm font-medium text-ink-900 truncate">{a.caregiverIds.map((id) => data.caregivers[id]?.name).filter(Boolean).join(', ') || `${t.staff} needed`}</p>
                  <p className="text-xs text-ink-500 truncate">at {data.patients[a.patientId]?.name}</p>
                </div>
              </Row>
            );
          })
        )}
      </Section>
    ),
    tasks: (
      <Section key="tasks" title="Your tasks" action="Tasks" onAction={() => navigate('/tasks')}>
        {myTasks.length === 0 ? (
          <Empty>Nothing due today.</Empty>
        ) : (
          myTasks.slice(0, rows).map((x) => (
            <Row key={x.id} onOpen={() => navigate('/tasks')}>
              <AlarmClock className={cn('size-4 shrink-0', isOverdue(x) ? 'text-danger-500' : 'text-warning-500')} />
              <p className="flex-1 text-sm text-ink-900 truncate">{x.title}</p>
              <span className="text-xs text-ink-400">{fmtTime(x.dueAt)}</span>
            </Row>
          ))
        )}
      </Section>
    ),
    documents: (
      <Section key="documents" title="Documents to check" action="Documents" onAction={() => navigate('/documents')}>
        {expiring.length === 0 ? (
          <Empty>No documents expire in the next 30 days.</Empty>
        ) : (
          expiring.slice(0, rows).map((d) => {
            const left = daysToExpiry(d.expiresOn!, today);
            const who = d.ownerType === 'patient' ? data.patients[d.ownerId]?.name : data.caregivers[d.ownerId]?.name;
            return (
              <Row key={d.id} onOpen={() => navigate(d.ownerType === 'patient' ? `/patients/${d.ownerId}` : `/caregivers/${d.ownerId}`)}>
                <FileWarning className={cn('size-4 shrink-0', left < 0 ? 'text-danger-500' : 'text-warning-500')} />
                <div className="flex-1 min-w-0">
                  <p className="text-sm font-medium text-ink-900 truncate">{d.kind}</p>
                  <p className="text-xs text-ink-500 truncate">{who}</p>
                </div>
                <Badge tone={left < 0 ? 'danger' : 'warning'}>{left < 0 ? 'Expired' : `${left}d`}</Badge>
              </Row>
            );
          })
        )}
      </Section>
    ),
  };
  const shownSections = prefs.sectionOrder.filter((s) => !prefs.hiddenSections.includes(s));

  const personalizeButton = (
    <button onClick={() => openPersonalize(true)} aria-label="Personalize" className="shrink-0 inline-flex items-center gap-1.5 h-9 px-3 rounded-full bg-white/80 ring-1 ring-black/[0.06] text-[13px] font-semibold text-ink-700 hover:bg-white press-scale transition-colors">
      <SlidersHorizontal className="size-4" />
      <span className="hidden sm:inline">Personalize</span>
    </button>
  );

  const greetingBlock = (
    <div className="min-w-0">
      <p className="text-[13px] font-semibold uppercase tracking-wide text-ink-400">{dateLine}</p>
      <h1 className="large-title text-[26px] sm:text-[30px] leading-[1.15] text-ink-900 mt-0.5">
        <StreamText key={greeting} text={greeting} tail={false} step={60} />
      </h1>
      {prefs.showBrief && (
        <p className="mt-1.5 text-[15px] leading-snug text-ink-600 max-w-2xl">
          <StreamText key={brief} text={brief} delay={260} />
        </p>
      )}
    </div>
  );

  return (
    <div className={cn('px-4 sm:px-6 lg:px-8 max-w-[1400px] mx-auto', compact ? 'py-3' : 'py-5')}>
      {careva ? (
        <div className={cn('brand-hero rounded-[26px] bg-white/85 backdrop-blur-xl ring-1 ring-black/[0.05] shadow-card', compact ? 'p-4 mb-4' : 'p-5 sm:p-6 mb-5')}>
          <span className="brand-hero__halo" aria-hidden />
          <span className="brand-hero__halo brand-hero__halo--b" aria-hidden />
          <div className="flex items-start justify-between gap-3 mb-4">
            <img src={CAREVA_LOGO} alt="Careva Plus" className="brand-hero__logo h-12 sm:h-14 w-auto" width={640} height={195} />
            {personalizeButton}
          </div>
          {greetingBlock}
        </div>
      ) : (
        <div className="flex items-start gap-3 mb-5">
          <CompanyMark brand={settings.brand} name={orgName} size={44} className="mt-1" />
          <div className="flex-1 min-w-0">{greetingBlock}</div>
          {personalizeButton}
        </div>
      )}

      <Composer actions={shortcuts} onAction={runAction} onEdit={() => openPersonalize(true)} />

      <GetStarted />

      <div className={cn('grid grid-cols-2 lg:grid-cols-4 stagger', compact ? 'gap-2 mb-4' : 'gap-3 mb-5')}>
        <Tile label={`${t.clients} under care`} value={patients.filter((p) => p.status === 'active').length} sub={`${onDuty} ${t.staffPlural.toLowerCase()} on duty`} icon={HeartPulse} live tone="bg-brand-50 text-brand-600" onClick={() => navigate('/patients')} />
        <Tile label={`${t.visits} today`} value={todayVisits.length} sub={`${todayVisits.filter((v) => v.status === 'completed').length} done`} icon={CalendarClock} tone="bg-sky-50 text-sky-600" onClick={() => navigate('/schedule')} />
        <Tile label="Still to collect" value={money(toCollect)} sub={`${money(collected)} collected this month`} icon={IndianRupee} tone="bg-warning-50 text-warning-600" onClick={() => navigate('/invoices')} />
        <Tile label="Billing per day" value={money(dailyBilling)} sub={`${active.length} running ${t.assignments.toLowerCase()}`} icon={BedDouble} tone="bg-success-50 text-success-600" onClick={() => navigate('/assignments')} />
      </div>

      <div className={cn('grid lg:grid-cols-3 stagger', compact ? 'gap-3' : 'gap-4')} style={{ ['--stagger-base' as string]: '240ms', ['--stagger-step' as string]: '60ms' }}>
        {shownSections.map((s) => sections[s])}
      </div>

      {shownSections.length === 0 && (
        <p className="text-center text-sm text-ink-400 mt-2">
          All home cards are hidden. <button onClick={() => openPersonalize(true)} className="font-semibold text-brand-600">Personalize</button> to bring some back.
        </p>
      )}

      {caregivers.length === 0 && patients.length === 0 && (
        <p className="text-center text-sm text-ink-400 mt-6 flex items-center justify-center gap-1.5"><UsersRound className="size-4" /> Start by adding your {t.staffPlural.toLowerCase()} and your first {t.client.toLowerCase()}.</p>
      )}

      <CollectPicker
        open={picking}
        onClose={() => setPicking(false)}
        unpaid={unpaid}
        names={billName}
        onPick={(inv) => {
          setPicking(false);
          setPaying(inv);
        }}
      />
      {paying && <RecordPaymentModal invoice={paying} open onClose={() => setPaying(null)} />}
    </div>
  );
}
