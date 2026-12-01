import { useEffect, useState } from 'react';
import { useStore } from '@/store';
import { useOrgId } from '@/store/selectors';
import { useSettings } from '@/store/homecare';
import type { Caregiver, CaregiverAvailability, Gender, ShiftPreference } from '@/types';
import { uid, nowIso } from '@/lib/id';
import { nextCode } from '@/lib/workspace';
import { CAREGIVER_AVAILABILITY } from '@/lib/status';
import { Button, Drawer, Input, Select, Switch, Textarea } from '@/ui';
import { ChipPicker, SectionTitle, SuggestInput } from '../homecare/shared';
import { clean, num, randomHue } from '../homecare/util';

const LANGUAGES = ['Tamil', 'English', 'Hindi', 'Kannada', 'Telugu', 'Malayalam'];

export interface CaregiverPreset {
  name?: string;
  phone?: string;
  gender?: Gender;
  role?: string;
  qualification?: string;
  experienceYears?: number;
  area?: string;
  dailyPay?: number;
}

/** Create or edit a caregiver (nurse, caretaker, therapist). */
export function CaregiverFormDrawer({ open, onClose, caregiver, preset, onSaved }: { open: boolean; onClose: () => void; caregiver?: Caregiver; preset?: CaregiverPreset; onSaved?: (c: Caregiver) => void }) {
  const upsert = useStore((s) => s.upsert);
  const notify = useStore((s) => s.notify);
  const all = useStore((s) => s.data.caregivers);
  const orgId = useOrgId();
  const settings = useSettings();
  const t = settings.terms;

  const blank = {
    name: '', phone: '', gender: '' as Gender | '', role: settings.staffRoles[0] ?? '', qualification: '', experienceYears: '', area: '',
    availability: 'available' as CaregiverAvailability, shiftPreference: 'any' as ShiftPreference, dailyPay: '', joiningDate: '', rating: '', notes: '',
  };
  const [f, setF] = useState(blank);
  const [languages, setLanguages] = useState<string[]>([]);
  const [checks, setChecks] = useState({ idVerified: false, policeVerified: false, certificateVerified: false });
  const set = (k: keyof typeof f) => (e: { target: { value: string } }) => setF((s) => ({ ...s, [k]: e.target.value }));

  useEffect(() => {
    if (!open) return;
    const c = caregiver;
    const p = preset;
    setF({
      name: c?.name ?? p?.name ?? '',
      phone: c?.phone ?? p?.phone ?? '',
      gender: c?.gender ?? p?.gender ?? '',
      role: c?.role ?? p?.role ?? settings.staffRoles[0] ?? '',
      qualification: c?.qualification ?? p?.qualification ?? '',
      experienceYears: (c?.experienceYears ?? p?.experienceYears)?.toString() ?? '',
      area: c?.area ?? p?.area ?? '',
      availability: c?.availability ?? 'available',
      shiftPreference: c?.shiftPreference ?? 'any',
      dailyPay: (c?.dailyPay ?? p?.dailyPay)?.toString() ?? '',
      joiningDate: c?.joiningDate ?? '',
      rating: c?.rating?.toString() ?? '',
      notes: c?.notes ?? '',
    });
    setLanguages(c?.languages ?? []);
    setChecks({ idVerified: c?.idVerified ?? false, policeVerified: c?.policeVerified ?? false, certificateVerified: c?.certificateVerified ?? false });
  }, [open, caregiver, preset, settings.staffRoles]);

  const save = () => {
    if (!f.name.trim()) return;
    const rec: Caregiver = {
      id: caregiver?.id ?? uid('cg_'),
      orgId,
      code: caregiver?.code ?? nextCode(Object.values(all).map((c) => c.code), 'ST'),
      name: f.name.trim(),
      phone: clean(f.phone),
      gender: f.gender || undefined,
      role: f.role.trim() || 'Caretaker',
      qualification: clean(f.qualification),
      experienceYears: num(f.experienceYears),
      languages,
      area: clean(f.area),
      availability: f.availability,
      shiftPreference: f.shiftPreference,
      dailyPay: num(f.dailyPay),
      joiningDate: f.joiningDate || undefined,
      ...checks,
      rating: num(f.rating),
      notes: clean(f.notes),
      avatarHue: caregiver?.avatarHue ?? randomHue(),
      createdAt: caregiver?.createdAt ?? nowIso(),
      updatedAt: nowIso(),
    };
    upsert('caregivers', rec);
    notify({ kind: 'success', title: caregiver ? `${t.staff} updated` : `${t.staff} added`, subtitle: rec.name });
    onSaved?.(rec);
    onClose();
  };

  return (
    <Drawer
      open={open}
      onClose={onClose}
      width={540}
      title={caregiver ? `Edit ${t.staff.toLowerCase()}` : `New ${t.staff.toLowerCase()}`}
      footer={
        <>
          <Button onClick={onClose}>Cancel</Button>
          <Button variant="primary" onClick={save} disabled={!f.name.trim()}>{caregiver ? 'Save' : `Add ${t.staff.toLowerCase()}`}</Button>
        </>
      }
    >
      <div className="space-y-4">
        <SectionTitle>Profile</SectionTitle>
        <Input label="Full name" required value={f.name} onChange={set('name')} autoFocus />
        <div className="grid grid-cols-2 gap-3">
          <Input label="Phone" type="tel" value={f.phone} onChange={set('phone')} />
          <Select label="Gender" value={f.gender} onChange={set('gender')}>
            <option value="">—</option>
            <option value="female">Female</option>
            <option value="male">Male</option>
            <option value="other">Other</option>
          </Select>
          <SuggestInput id="cg-role" label="Role" value={f.role} onChange={(v) => setF((s) => ({ ...s, role: v }))} options={settings.staffRoles} />
          <Input label="Qualification" value={f.qualification} onChange={set('qualification')} placeholder="GNM, ANM, BPT…" />
          <Input label="Experience (years)" inputMode="numeric" value={f.experienceYears} onChange={set('experienceYears')} />
          <SuggestInput id="cg-area" label="Home area" value={f.area} onChange={(v) => setF((s) => ({ ...s, area: v }))} options={settings.serviceAreas} />
        </div>
        <ChipPicker label="Languages" options={LANGUAGES} value={languages} onChange={setLanguages} />

        <SectionTitle>Work</SectionTitle>
        <div className="grid grid-cols-2 gap-3">
          <Select label="Availability" value={f.availability} onChange={set('availability')}>
            {Object.entries(CAREGIVER_AVAILABILITY).map(([k, v]) => <option key={k} value={k}>{v.label}</option>)}
          </Select>
          <Select label="Shift preference" value={f.shiftPreference} onChange={set('shiftPreference')}>
            <option value="any">Any</option>
            <option value="24h">24-hour live-in</option>
            <option value="day">Day</option>
            <option value="night">Night</option>
          </Select>
          <Input label="Pay per day (₹)" inputMode="decimal" value={f.dailyPay} onChange={set('dailyPay')} />
          <Input label="Joined on" type="date" value={f.joiningDate} onChange={set('joiningDate')} />
        </div>

        <SectionTitle>Verification</SectionTitle>
        <div className="rounded-2xl bg-white ring-1 ring-surface-200 divide-y divide-surface-100">
          {([['idVerified', 'ID proof checked'], ['policeVerified', 'Police verification done'], ['certificateVerified', 'Certificates checked']] as const).map(([k, label]) => (
            <div key={k} className="flex items-center justify-between px-4 py-3">
              <span className="text-sm text-ink-800">{label}</span>
              <Switch checked={checks[k]} onChange={(v) => setChecks((s) => ({ ...s, [k]: v }))} label={label} />
            </div>
          ))}
        </div>
        <div className="grid grid-cols-2 gap-3">
          <Input label="Rating (1–5)" inputMode="decimal" value={f.rating} onChange={set('rating')} />
        </div>
        <Textarea label="Notes" value={f.notes} onChange={set('notes')} />
      </div>
    </Drawer>
  );
}
