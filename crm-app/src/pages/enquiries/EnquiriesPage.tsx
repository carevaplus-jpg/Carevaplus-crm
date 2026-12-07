import { useCallback, useEffect, useMemo, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { ArrowRightLeft, ChevronRight, Inbox, LayoutGrid, List, Plus, UserCheck } from 'lucide-react';
import { useStore } from '@/store';
import { useEnquiries, useTerms } from '@/store/homecare';
import { useQuickAdd } from '@/store/ui';
import { fmtDate, localDate, money } from '@/lib/format';
import { nowIso } from '@/lib/id';
import { haptic } from '@/lib/native';
import { ENQUIRY_OPEN, ENQUIRY_ORDER, ENQUIRY_STATUS, SHIFT_TYPE } from '@/lib/status';
import type { Enquiry, EnquiryStatus } from '@/types';
import { Badge, Button, EmptyState, IconButton, Menu, PageHeader, PageShell, SearchField, Segmented, cn } from '@/ui';
import { ContactButtons, GroupedList, ListRow } from '../homecare/shared';
import { EnquiryFormDrawer } from './EnquiryFormDrawer';
import { ImportEnquiriesButton } from './ImportEnquiriesButton';
import { PatientFormDrawer } from '../patients/PatientFormDrawer';

function FollowUp({ e, today }: { e: Enquiry; today: string }) {
  if (!e.followUpAt || !ENQUIRY_OPEN.includes(e.status)) return null;
  const tone = e.followUpAt < today ? 'danger' : e.followUpAt === today ? 'warning' : 'neutral';
  const label = e.followUpAt < today ? `Follow-up was ${fmtDate(e.followUpAt)}` : e.followUpAt === today ? 'Follow up today' : `Follow up ${fmtDate(e.followUpAt)}`;
  return <Badge tone={tone} dot>{label}</Badge>;
}

export function EnquiriesPage() {
  const t = useTerms();
  const enquiries = useEnquiries();
  const upsert = useStore((s) => s.upsert);
  const navigate = useNavigate();
  const [params, setParams] = useSearchParams();
  const today = localDate();
  const [view, setView] = useState<'board' | 'list'>(() => (window.innerWidth < 768 ? 'list' : 'board'));
  const [scope, setScope] = useState<'open' | 'due' | 'all'>('open');
  const [q, setQ] = useState('');
  const [editing, setEditing] = useState<Enquiry | undefined>();
  const [formOpen, setFormOpen] = useState(false);
  const [converting, setConverting] = useState<Enquiry | undefined>();
  useQuickAdd('enquiry', useCallback(() => { setEditing(undefined); setFormOpen(true); }, []));

  const openId = params.get('open');
  useEffect(() => {
    if (!openId) return;
    const e = enquiries.find((x) => x.id === openId);
    if (e) { setEditing(e); setFormOpen(true); }
    setParams({}, { replace: true });
  }, [openId, enquiries, setParams]);

  const due = enquiries.filter((e) => ENQUIRY_OPEN.includes(e.status) && e.followUpAt && e.followUpAt <= today);
  const rows = useMemo(() => {
    const n = q.trim().toLowerCase();
    return enquiries.filter((e) => {
      if (scope === 'open' && !ENQUIRY_OPEN.includes(e.status)) return false;
      if (scope === 'due' && !(ENQUIRY_OPEN.includes(e.status) && e.followUpAt && e.followUpAt <= today)) return false;
      return !n || `${e.code} ${e.contactName} ${e.patientName ?? ''} ${e.phone ?? ''} ${e.service ?? ''} ${e.location ?? ''} ${e.source ?? ''}`.toLowerCase().includes(n);
    });
  }, [enquiries, q, scope, today]);

  const move = (e: Enquiry, status: EnquiryStatus) => {
    haptic();
    upsert('enquiries', { ...e, status, updatedAt: nowIso() });
  };
  const openEdit = (e: Enquiry) => { setEditing(e); setFormOpen(true); };
  const won = enquiries.filter((e) => e.status === 'won').length;
  const closed = enquiries.filter((e) => ['won', 'lost', 'not_started'].includes(e.status)).length;

  const stageMenu = (e: Enquiry) => (
    <Menu
      trigger={<IconButton icon={<ArrowRightLeft className="size-4" />} label="Move to stage" />}
      items={[
        ...ENQUIRY_ORDER.filter((s) => s !== e.status).map((s) => ({ label: ENQUIRY_STATUS[s].label, onClick: () => move(e, s) })),
        ...(!e.patientId ? [{ label: `Start care (make ${t.client.toLowerCase()})`, icon: <UserCheck className="size-4" />, onClick: () => setConverting(e) }] : []),
      ]}
    />
  );

  const boardCols = scope === 'all' ? ENQUIRY_ORDER : ENQUIRY_OPEN;

  return (
    <PageShell>
      <PageHeader
        title={t.enquiries}
        subtitle={`${enquiries.filter((e) => ENQUIRY_OPEN.includes(e.status)).length} open · ${due.length} to follow up${closed ? ` · ${Math.round((won / closed) * 100)}% started` : ''}`}
        action={
          <div className="flex items-center gap-2">
            <ImportEnquiriesButton />
            <Button variant="primary" icon={<Plus className="size-4" />} onClick={() => { setEditing(undefined); setFormOpen(true); }}>New {t.enquiry.toLowerCase()}</Button>
          </div>
        }
      />

      <div className="flex flex-col md:flex-row md:items-center gap-3 mb-4">
        <SearchField value={q} onChange={setQ} placeholder="Search name, phone, service, area…" />
        <Segmented value={scope} onChange={setScope} options={[{ value: 'open', label: 'Open' }, { value: 'due', label: 'Follow up', count: due.length }, { value: 'all', label: 'All' }]} />
        <Segmented value={view} onChange={setView} options={[{ value: 'board', label: <LayoutGrid className="size-4" aria-label="Board" /> }, { value: 'list', label: <List className="size-4" aria-label="List" /> }]} />
      </div>

      {enquiries.length === 0 ? (
        <GroupedList>
          <EmptyState icon={Inbox} title={`No ${t.enquiries.toLowerCase()} yet`} body="Log every call and WhatsApp message here, set a follow-up date, and start care in one tap when the family says yes." action={<Button variant="primary" icon={<Plus className="size-4" />} onClick={() => setFormOpen(true)}>New {t.enquiry.toLowerCase()}</Button>} />
        </GroupedList>
      ) : view === 'list' || scope === 'due' ? (
        <GroupedList>
          {rows.length === 0 ? (
            <p className="px-4 py-6 text-sm text-ink-400 text-center">Nothing here.</p>
          ) : (
            rows.map((e) => (
              <ListRow key={e.id} onClick={() => openEdit(e)}>
                <div className="flex-1 min-w-0">
                  <div className="flex items-center gap-2">
                    <p className="font-semibold text-[15px] text-ink-900 truncate">{e.contactName}</p>
                    <span className="text-xs text-ink-400 shrink-0">{e.code}</span>
                  </div>
                  <p className="text-[13px] text-ink-500 truncate">{[e.patientName && `for ${e.patientName}`, e.service, e.shiftType && SHIFT_TYPE[e.shiftType].short, e.location].filter(Boolean).join(' · ')}</p>
                  <div className="flex flex-wrap gap-1.5 mt-1">
                    <Badge tone={ENQUIRY_STATUS[e.status].tone}>{ENQUIRY_STATUS[e.status].label}</Badge>
                    <FollowUp e={e} today={today} />
                  </div>
                </div>
                <div className="hidden sm:block"><ContactButtons phone={e.phone} size="sm" /></div>
                <div onClick={(ev) => ev.stopPropagation()}>{stageMenu(e)}</div>
                <ChevronRight className="size-4 text-ink-300 shrink-0" />
              </ListRow>
            ))
          )}
        </GroupedList>
      ) : (
        <div className="flex gap-3 overflow-x-auto pb-4 -mx-4 px-4 snap-x no-scrollbar">
          {boardCols.map((s) => {
            const col = rows.filter((e) => e.status === s);
            const st = ENQUIRY_STATUS[s];
            return (
              <div key={s} className="w-[280px] shrink-0 snap-start">
                <div className="flex items-center justify-between px-1 mb-2">
                  <div>
                    <p className="text-[13px] font-semibold text-ink-800">{st.label} <span className="text-ink-400 font-normal">{col.length}</span></p>
                    <p className="text-[11px] text-ink-400">{st.hint}</p>
                  </div>
                </div>
                <div className="space-y-2 min-h-[120px] rounded-[var(--radius-xl)] bg-black/[0.025] p-2">
                  {col.map((e) => (
                    <div key={e.id} className={cn('rounded-2xl bg-white/90 backdrop-blur ring-1 ring-black/[0.05] shadow-card p-3 hover-lift')}>
                      <button className="w-full text-left" onClick={() => openEdit(e)}>
                        <div className="flex items-center justify-between gap-2">
                          <p className="font-semibold text-sm text-ink-900 truncate">{e.contactName}</p>
                          <span className="text-[11px] text-ink-400 shrink-0">{e.code}</span>
                        </div>
                        <p className="text-xs text-ink-500 truncate mt-0.5">{[e.service, e.shiftType && SHIFT_TYPE[e.shiftType].short, e.location].filter(Boolean).join(' · ') || 'No details yet'}</p>
                        {e.quotedRate ? <p className="text-xs text-ink-700 mt-1 tabular-nums">{money(e.quotedRate)} / day</p> : null}
                      </button>
                      <div className="flex items-center justify-between mt-2 gap-1">
                        <FollowUp e={e} today={today} />
                        <div className="flex items-center gap-1 ml-auto">
                          <ContactButtons phone={e.phone} size="sm" />
                          {stageMenu(e)}
                        </div>
                      </div>
                      {e.patientId && (
                        <button onClick={() => navigate(`/patients/${e.patientId}`)} className="mt-2 text-xs font-semibold text-brand-600">Open {t.client.toLowerCase()} →</button>
                      )}
                    </div>
                  ))}
                </div>
              </div>
            );
          })}
        </div>
      )}

      <EnquiryFormDrawer open={formOpen} onClose={() => setFormOpen(false)} enquiry={editing} />
      <PatientFormDrawer
        open={!!converting}
        onClose={() => setConverting(undefined)}
        fromEnquiry={converting}
        onSaved={(p) => {
          if (converting) upsert('enquiries', { ...converting, status: 'won', patientId: p.id, updatedAt: nowIso() });
          navigate(`/patients/${p.id}`);
        }}
      />
    </PageShell>
  );
}
