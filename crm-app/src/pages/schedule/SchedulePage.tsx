import { useCallback, useMemo, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { CalendarClock, ChevronLeft, ChevronRight, Clock, LogIn, LogOut, Plus, BedDouble } from 'lucide-react';
import { useStore } from '@/store';
import { useAssignments, useTerms, useVisits } from '@/store/homecare';
import { useQuickAdd } from '@/store/ui';
import { fmtTime, localDate } from '@/lib/format';
import { nowIso } from '@/lib/id';
import { SHIFT_TYPE, VISIT_STATUS } from '@/lib/status';
import { vitalsSummary } from '@/lib/vitals';
import { haptic } from '@/lib/native';
import type { Visit } from '@/types';
import { Avatar, Badge, Button, Card, EmptyState, PageHeader, PageShell, cn } from '@/ui';
import { GroupedList } from '../homecare/shared';
import { VisitFormDrawer } from './VisitFormDrawer';
import { VisitCheckModal } from '@/components/homecare/VisitCheckModal';

const addDays = (iso: string, n: number) => {
  const d = new Date(iso + 'T00:00:00');
  d.setDate(d.getDate() + n);
  return localDate(d);
};
const weekStart = (iso: string) => {
  const d = new Date(iso + 'T00:00:00');
  const dow = (d.getDay() + 6) % 7; // Monday first
  return addDays(iso, -dow);
};

export function SchedulePage() {
  const t = useTerms();
  const visits = useVisits();
  const assignments = useAssignments();
  const data = useStore((s) => s.data);
  const upsert = useStore((s) => s.upsert);
  const navigate = useNavigate();
  const today = localDate();
  const [day, setDay] = useState(today);
  const [formOpen, setFormOpen] = useState(false);
  const [editing, setEditing] = useState<Visit | undefined>();
  const [checking, setChecking] = useState<Visit | undefined>();
  useQuickAdd('visit', useCallback(() => { setEditing(undefined); setFormOpen(true); }, []));

  const start = weekStart(day);
  const week = Array.from({ length: 7 }, (_, i) => addDays(start, i));
  const byDay = useMemo(() => {
    const m = new Map<string, Visit[]>();
    for (const v of visits) {
      const k = localDate(new Date(v.scheduledAt));
      m.set(k, [...(m.get(k) ?? []), v]);
    }
    return m;
  }, [visits]);
  const list = byDay.get(day) ?? [];
  const liveIn = assignments.filter((a) => a.status === 'active' && a.startDate <= day && (!a.endDate || a.endDate >= day) && a.shiftType !== 'visit');

  const checkIn = (v: Visit) => {
    haptic();
    upsert('visits', { ...v, status: 'checked_in', checkInAt: nowIso(), updatedAt: nowIso() });
  };
  const missed = (v: Visit) => upsert('visits', { ...v, status: 'missed', updatedAt: nowIso() });

  const dayLabel = new Date(day + 'T00:00:00').toLocaleDateString('en-IN', { weekday: 'long', day: 'numeric', month: 'long' });

  return (
    <PageShell>
      <PageHeader title="Schedule" subtitle={dayLabel} action={<Button variant="primary" icon={<Plus className="size-4" />} onClick={() => { setEditing(undefined); setFormOpen(true); }}>New {t.visit.toLowerCase()}</Button>} />

      <Card className="mb-5 !p-3">
        <div className="flex items-center gap-1">
          <button onClick={() => setDay(addDays(day, -7))} aria-label="Previous week" className="h-9 w-9 rounded-full hover:bg-black/5 flex items-center justify-center text-brand-600"><ChevronLeft className="size-5" /></button>
          <div className="flex-1 grid grid-cols-7 gap-1">
            {week.map((d) => {
              const date = new Date(d + 'T00:00:00');
              const sel = d === day;
              const isToday = d === today;
              const count = byDay.get(d)?.length ?? 0;
              return (
                <button key={d} onClick={() => setDay(d)} className={cn('flex flex-col items-center py-1.5 rounded-2xl transition-all press-scale', sel ? 'bg-brand-600 text-white shadow-float' : 'hover:bg-black/[0.04]')}>
                  <span className={cn('text-[11px] font-semibold uppercase', sel ? 'text-white/80' : 'text-ink-400')}>{date.toLocaleDateString('en-IN', { weekday: 'short' })}</span>
                  <span className={cn('text-lg font-semibold tabular-nums', !sel && isToday && 'text-brand-600')}>{date.getDate()}</span>
                  <span className={cn('h-1.5 w-1.5 rounded-full', count ? (sel ? 'bg-white' : 'bg-brand-500') : 'bg-transparent')} />
                </button>
              );
            })}
          </div>
          <button onClick={() => setDay(addDays(day, 7))} aria-label="Next week" className="h-9 w-9 rounded-full hover:bg-black/5 flex items-center justify-center text-brand-600"><ChevronRight className="size-5" /></button>
        </div>
        {day !== today && (
          <div className="text-center mt-1">
            <button onClick={() => setDay(today)} className="text-xs font-semibold text-brand-600">Today</button>
          </div>
        )}
      </Card>

      <div className="grid lg:grid-cols-[1fr_320px] gap-5">
        <div>
          <p className="text-[12px] font-semibold uppercase tracking-[0.06em] text-ink-400 mb-2 px-1">{t.visits}</p>
          <GroupedList>
            {list.length === 0 ? (
              <EmptyState icon={CalendarClock} title={`No ${t.visits.toLowerCase()} this day`} body="Nursing, physio, doctor and lab visits you schedule show up here." />
            ) : (
              list.map((v) => {
                const p = data.patients[v.patientId];
                const c = v.caregiverId ? data.caregivers[v.caregiverId] : undefined;
                const st = VISIT_STATUS[v.status];
                return (
                  <div key={v.id} className="flex items-start gap-3 px-4 py-3">
                    <div className="w-14 shrink-0 text-right pt-0.5">
                      <p className="text-sm font-semibold tabular-nums text-ink-900">{fmtTime(v.scheduledAt)}</p>
                      <p className="text-[11px] text-ink-400">{v.durationMins < 60 ? `${v.durationMins}m` : `${v.durationMins / 60}h`}</p>
                    </div>
                    <div className={cn('w-1 self-stretch rounded-full', v.status === 'completed' ? 'bg-success-500' : v.status === 'missed' ? 'bg-danger-500' : v.status === 'checked_in' ? 'bg-warning-500' : 'bg-brand-400')} />
                    <button className="flex-1 min-w-0 text-left" onClick={() => { setEditing(v); setFormOpen(true); }}>
                      <p className="font-semibold text-[15px] text-ink-900 truncate">{p?.name ?? 'Unknown'}</p>
                      <p className="text-[13px] text-ink-500 truncate">{[v.service, c ? c.name : `No ${t.staff.toLowerCase()}`, p?.area].filter(Boolean).join(' · ')}</p>
                      {v.vitals && <p className="text-[12px] text-brand-700 truncate mt-0.5">{vitalsSummary(v.vitals)}</p>}
                      <Badge tone={st.tone} className="mt-1.5">{st.label}</Badge>
                    </button>
                    <div className="flex flex-col gap-1.5 shrink-0">
                      {v.status === 'scheduled' && (
                        <>
                          <Button size="sm" variant="primary" icon={<LogIn className="size-3.5" />} onClick={() => checkIn(v)}>Check in</Button>
                          <Button size="sm" variant="ghost" onClick={() => missed(v)}>Missed</Button>
                        </>
                      )}
                      {v.status === 'checked_in' && <Button size="sm" variant="primary" icon={<LogOut className="size-3.5" />} onClick={() => setChecking(v)}>Check out</Button>}
                      {v.status === 'completed' && <Button size="sm" variant="ghost" onClick={() => setChecking(v)}>Vitals</Button>}
                    </div>
                  </div>
                );
              })
            )}
          </GroupedList>
        </div>

        <div>
          <p className="text-[12px] font-semibold uppercase tracking-[0.06em] text-ink-400 mb-2 px-1">On duty ({liveIn.length})</p>
          <GroupedList>
            {liveIn.length === 0 ? (
              <p className="text-sm text-ink-400 px-4 py-4">No shift {t.assignments.toLowerCase()} running this day.</p>
            ) : (
              liveIn.map((a) => {
                const p = data.patients[a.patientId];
                const staff = a.caregiverIds.map((id) => data.caregivers[id]).filter(Boolean);
                return (
                  <button key={a.id} onClick={() => p && navigate(`/patients/${p.id}`)} className="w-full flex items-center gap-3 px-4 py-3 text-left hover:bg-white">
                    {staff[0] ? <Avatar name={staff[0].name} hue={staff[0].avatarHue} size={34} /> : <div className="h-[34px] w-[34px] rounded-full bg-warning-50 text-warning-600 flex items-center justify-center"><BedDouble className="size-4" /></div>}
                    <div className="flex-1 min-w-0">
                      <p className="text-sm font-medium text-ink-900 truncate">{staff.map((c) => c!.name).join(', ') || `${t.staff} needed`}</p>
                      <p className="text-xs text-ink-500 truncate">at {p?.name} · {SHIFT_TYPE[a.shiftType].short}</p>
                    </div>
                    <Clock className="size-3.5 text-ink-300" />
                  </button>
                );
              })
            )}
          </GroupedList>
        </div>
      </div>

      <VisitFormDrawer open={formOpen} onClose={() => setFormOpen(false)} visit={editing} date={day} />
      {checking && <VisitCheckModal visit={checking} open={!!checking} onClose={() => setChecking(undefined)} />}
    </PageShell>
  );
}
