import { useEffect, useState } from 'react';
import { Plus, X } from 'lucide-react';
import { useStore } from '@/store';
import { useOrgId } from '@/store/selectors';
import type { CareActivity, CarePlan, Medication } from '@/types';
import { uid, nowIso } from '@/lib/id';
import { localDate } from '@/lib/format';
import { Button, Drawer, Input, Select, Textarea } from '@/ui';
import { SectionTitle } from '@/pages/homecare/shared';

const ACTIVITY_IDEAS = ['Vitals check', 'Medication on time', 'Bed bath', 'Position change every 2 hours', 'Walking practice', 'Physio exercises', 'Feeding', 'Diaper change', 'Wound dressing', 'Sugar check'];

/** The care plan: diagnosis, goals, medicines, daily activities, diet, precautions and review date. */
export function CarePlanDrawer({ open, onClose, patientId, plan }: { open: boolean; onClose: () => void; patientId: string; plan?: CarePlan }) {
  const upsert = useStore((s) => s.upsert);
  const notify = useStore((s) => s.notify);
  const orgId = useOrgId();
  const [f, setF] = useState({ diagnosis: '', goals: '', diet: '', precautions: '', startDate: '', reviewDate: '', status: 'active' as CarePlan['status'] });
  const [meds, setMeds] = useState<Medication[]>([]);
  const [acts, setActs] = useState<CareActivity[]>([]);
  const set = (k: keyof typeof f) => (e: { target: { value: string } }) => setF((s) => ({ ...s, [k]: e.target.value }));

  useEffect(() => {
    if (!open) return;
    setF({
      diagnosis: plan?.diagnosis ?? '',
      goals: plan?.goals ?? '',
      diet: plan?.diet ?? '',
      precautions: plan?.precautions ?? '',
      startDate: plan?.startDate ?? localDate(),
      reviewDate: plan?.reviewDate ?? '',
      status: plan?.status ?? 'active',
    });
    setMeds(plan?.medications ?? []);
    setActs(plan?.activities ?? []);
  }, [open, plan]);

  const save = () => {
    upsert('carePlans', {
      id: plan?.id ?? uid('cp_'),
      orgId,
      patientId,
      diagnosis: f.diagnosis.trim() || undefined,
      goals: f.goals.trim() || undefined,
      medications: meds.filter((m) => m.name.trim()),
      activities: acts.filter((a) => a.label.trim()),
      diet: f.diet.trim() || undefined,
      precautions: f.precautions.trim() || undefined,
      startDate: f.startDate || localDate(),
      reviewDate: f.reviewDate || undefined,
      status: f.status,
      createdAt: plan?.createdAt ?? nowIso(),
      updatedAt: nowIso(),
    });
    notify({ kind: 'success', title: 'Care plan saved' });
    onClose();
  };

  const addActivity = (label = '') => setActs((s) => [...s, { id: uid('act_'), label, frequency: '' }]);

  return (
    <Drawer
      open={open}
      onClose={onClose}
      width={580}
      title={plan ? 'Edit care plan' : 'New care plan'}
      footer={
        <>
          <Button onClick={onClose}>Cancel</Button>
          <Button variant="primary" onClick={save}>Save plan</Button>
        </>
      }
    >
      <div className="space-y-4">
        <Textarea label="Diagnosis" value={f.diagnosis} onChange={set('diagnosis')} className="min-h-[60px]" />
        <Textarea label="Goals of care" value={f.goals} onChange={set('goals')} className="min-h-[60px]" placeholder="e.g. Walk with support in 4 weeks, heal pressure sore" />

        <SectionTitle>Medicines</SectionTitle>
        <div className="space-y-2">
          {meds.map((m, i) => (
            <div key={m.id} className="grid grid-cols-[1fr_90px_110px_auto] gap-2 items-end">
              <Input label={i === 0 ? 'Medicine' : undefined} value={m.name} onChange={(e) => setMeds((s) => s.map((x) => (x.id === m.id ? { ...x, name: e.target.value } : x)))} />
              <Input label={i === 0 ? 'Dose' : undefined} value={m.dose ?? ''} onChange={(e) => setMeds((s) => s.map((x) => (x.id === m.id ? { ...x, dose: e.target.value } : x)))} placeholder="500 mg" />
              <Input label={i === 0 ? 'When' : undefined} value={m.timing ?? ''} onChange={(e) => setMeds((s) => s.map((x) => (x.id === m.id ? { ...x, timing: e.target.value } : x)))} placeholder="1-0-1" />
              <button type="button" aria-label="Remove medicine" onClick={() => setMeds((s) => s.filter((x) => x.id !== m.id))} className="h-10 w-9 flex items-center justify-center text-ink-400 hover:text-danger-600"><X className="size-4" /></button>
            </div>
          ))}
          <Button size="sm" icon={<Plus className="size-3.5" />} onClick={() => setMeds((s) => [...s, { id: uid('med_'), name: '', dose: '', timing: '' }])}>Add medicine</Button>
        </div>

        <SectionTitle>Daily care</SectionTitle>
        <div className="space-y-2">
          {acts.map((a, i) => (
            <div key={a.id} className="grid grid-cols-[1fr_140px_auto] gap-2 items-end">
              <Input label={i === 0 ? 'Activity' : undefined} value={a.label} onChange={(e) => setActs((s) => s.map((x) => (x.id === a.id ? { ...x, label: e.target.value } : x)))} />
              <Input label={i === 0 ? 'How often' : undefined} value={a.frequency ?? ''} onChange={(e) => setActs((s) => s.map((x) => (x.id === a.id ? { ...x, frequency: e.target.value } : x)))} placeholder="Twice a day" />
              <button type="button" aria-label="Remove activity" onClick={() => setActs((s) => s.filter((x) => x.id !== a.id))} className="h-10 w-9 flex items-center justify-center text-ink-400 hover:text-danger-600"><X className="size-4" /></button>
            </div>
          ))}
          <div className="flex flex-wrap gap-1.5">
            {ACTIVITY_IDEAS.filter((idea) => !acts.some((a) => a.label === idea)).slice(0, 6).map((idea) => (
              <button key={idea} type="button" onClick={() => addActivity(idea)} className="px-3 h-8 rounded-full text-[13px] bg-white ring-1 ring-inset ring-surface-300 text-ink-700 hover:bg-surface-50 press-scale">+ {idea}</button>
            ))}
            <Button size="sm" icon={<Plus className="size-3.5" />} onClick={() => addActivity()}>Other</Button>
          </div>
        </div>

        <SectionTitle>Diet and precautions</SectionTitle>
        <Textarea label="Diet" value={f.diet} onChange={set('diet')} className="min-h-[60px]" placeholder="Soft diet, low salt, diabetic…" />
        <Textarea label="Precautions" value={f.precautions} onChange={set('precautions')} className="min-h-[60px]" placeholder="Fall risk, no stairs, watch for fever…" />
        <div className="grid grid-cols-3 gap-3">
          <Input label="Started" type="date" value={f.startDate} onChange={set('startDate')} />
          <Input label="Review on" type="date" value={f.reviewDate} onChange={set('reviewDate')} />
          <Select label="Status" value={f.status} onChange={set('status')}>
            <option value="active">Active</option>
            <option value="completed">Completed</option>
          </Select>
        </div>
      </div>
    </Drawer>
  );
}
