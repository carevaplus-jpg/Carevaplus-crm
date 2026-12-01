import { useEffect, useState } from 'react';
import { useStore } from '@/store';
import { useOrgId } from '@/store/selectors';
import { usePartners, useSettings } from '@/store/homecare';
import type { Enquiry, Gender, Mobility, Patient, PatientStatus } from '@/types';
import { uid, nowIso } from '@/lib/id';
import { nextCode } from '@/lib/workspace';
import { MOBILITY, PATIENT_STATUS } from '@/lib/status';
import { Button, Drawer, Input, Select, Textarea } from '@/ui';
import { ChipPicker, SectionTitle, SuggestInput } from '../homecare/shared';
import { clean, num, randomHue } from '../homecare/util';

/** Create or edit a patient. When `fromEnquiry` is given, the form starts from that enquiry. */
export function PatientFormDrawer({ open, onClose, patient, fromEnquiry, onSaved }: { open: boolean; onClose: () => void; patient?: Patient; fromEnquiry?: Enquiry; onSaved?: (p: Patient) => void }) {
  const upsert = useStore((s) => s.upsert);
  const notify = useStore((s) => s.notify);
  const patients = useStore((s) => s.data.patients);
  const orgId = useOrgId();
  const settings = useSettings();
  const partners = usePartners();
  const t = settings.terms;

  const [f, setF] = useState({
    name: '',
    gender: '' as Gender | '',
    age: '',
    phone: '',
    address: '',
    area: '',
    city: '',
    familyName: '',
    familyRelation: '',
    familyPhone: '',
    emergencyPhone: '',
    bloodGroup: '',
    conditions: '',
    allergies: '',
    mobility: '' as Mobility | '',
    referringDoctor: '',
    partnerId: '',
    status: 'active' as PatientStatus,
    notes: '',
  });
  const [services, setServices] = useState<string[]>([]);
  const set = (k: keyof typeof f) => (e: { target: { value: string } }) => setF((s) => ({ ...s, [k]: e.target.value }));

  useEffect(() => {
    if (!open) return;
    const p = patient;
    const q = fromEnquiry;
    setF({
      name: p?.name ?? q?.patientName ?? '',
      gender: p?.gender ?? '',
      age: p?.age?.toString() ?? '',
      phone: p?.phone ?? '',
      address: p?.address ?? '',
      area: p?.area ?? q?.location ?? '',
      city: p?.city ?? '',
      familyName: p?.familyName ?? q?.contactName ?? '',
      familyRelation: p?.familyRelation ?? q?.relation ?? '',
      familyPhone: p?.familyPhone ?? q?.phone ?? '',
      emergencyPhone: p?.emergencyPhone ?? '',
      bloodGroup: p?.bloodGroup ?? '',
      conditions: p?.conditions ?? '',
      allergies: p?.allergies ?? '',
      mobility: p?.mobility ?? '',
      referringDoctor: p?.referringDoctor ?? '',
      partnerId: p?.partnerId ?? q?.partnerId ?? '',
      status: p?.status ?? 'active',
      notes: p?.notes ?? q?.notes ?? '',
    });
    setServices(p?.services ?? (q?.service ? [q.service] : []));
  }, [open, patient, fromEnquiry]);

  const save = () => {
    if (!f.name.trim()) return;
    const rec: Patient = {
      id: patient?.id ?? uid('pat_'),
      orgId,
      code: patient?.code ?? nextCode(Object.values(patients).map((p) => p.code), 'PT'),
      name: f.name.trim(),
      gender: f.gender || undefined,
      age: num(f.age),
      phone: clean(f.phone),
      address: clean(f.address),
      area: clean(f.area),
      city: clean(f.city),
      familyName: clean(f.familyName),
      familyRelation: clean(f.familyRelation),
      familyPhone: clean(f.familyPhone),
      emergencyPhone: clean(f.emergencyPhone),
      bloodGroup: clean(f.bloodGroup),
      conditions: clean(f.conditions),
      allergies: clean(f.allergies),
      mobility: f.mobility || undefined,
      services,
      referringDoctor: clean(f.referringDoctor),
      partnerId: f.partnerId || undefined,
      enquiryId: patient?.enquiryId ?? fromEnquiry?.id,
      status: f.status,
      notes: clean(f.notes),
      tags: patient?.tags ?? [],
      avatarHue: patient?.avatarHue ?? randomHue(),
      createdAt: patient?.createdAt ?? nowIso(),
      updatedAt: nowIso(),
    };
    upsert('patients', rec);
    notify({ kind: 'success', title: patient ? `${t.client} updated` : `${t.client} added`, subtitle: rec.name });
    onSaved?.(rec);
    onClose();
  };

  return (
    <Drawer
      open={open}
      onClose={onClose}
      width={560}
      title={patient ? `Edit ${t.client.toLowerCase()}` : `New ${t.client.toLowerCase()}`}
      subtitle={fromEnquiry ? `From ${t.enquiry.toLowerCase()} ${fromEnquiry.code}` : undefined}
      footer={
        <>
          <Button onClick={onClose}>Cancel</Button>
          <Button variant="primary" onClick={save} disabled={!f.name.trim()}>{patient ? 'Save' : `Add ${t.client.toLowerCase()}`}</Button>
        </>
      }
    >
      <div className="space-y-4">
        <SectionTitle>{t.client}</SectionTitle>
        <Input label="Full name" required value={f.name} onChange={set('name')} autoFocus />
        <div className="grid grid-cols-3 gap-3">
          <Select label="Gender" value={f.gender} onChange={set('gender')}>
            <option value="">—</option>
            <option value="female">Female</option>
            <option value="male">Male</option>
            <option value="other">Other</option>
          </Select>
          <Input label="Age" inputMode="numeric" value={f.age} onChange={set('age')} />
          <Input label="Blood group" value={f.bloodGroup} onChange={set('bloodGroup')} placeholder="O+" />
        </div>
        <Input label="Phone" type="tel" value={f.phone} onChange={set('phone')} placeholder="Patient's own number, if any" />

        <SectionTitle>Home address</SectionTitle>
        <Textarea label="Address" value={f.address} onChange={set('address')} className="min-h-[64px]" />
        <div className="grid grid-cols-2 gap-3">
          <SuggestInput id="pt-area" label="Area" value={f.area} onChange={(v) => setF((s) => ({ ...s, area: v }))} options={settings.serviceAreas} />
          <Input label="City" value={f.city} onChange={set('city')} />
        </div>

        <SectionTitle>Family contact</SectionTitle>
        <div className="grid grid-cols-2 gap-3">
          <Input label="Name" value={f.familyName} onChange={set('familyName')} />
          <Input label="Relation" value={f.familyRelation} onChange={set('familyRelation')} placeholder="Son, daughter…" />
          <Input label="Phone" type="tel" value={f.familyPhone} onChange={set('familyPhone')} />
          <Input label="Emergency phone" type="tel" value={f.emergencyPhone} onChange={set('emergencyPhone')} />
        </div>

        <SectionTitle>Care needs</SectionTitle>
        <ChipPicker label="Services" options={settings.services} value={services} onChange={setServices} />
        <Textarea label="Conditions / diagnosis" value={f.conditions} onChange={set('conditions')} className="min-h-[64px]" />
        <div className="grid grid-cols-2 gap-3">
          <Input label="Allergies" value={f.allergies} onChange={set('allergies')} />
          <Select label="Mobility" value={f.mobility} onChange={set('mobility')}>
            <option value="">—</option>
            {Object.entries(MOBILITY).map(([k, v]) => (
              <option key={k} value={k}>{v}</option>
            ))}
          </Select>
          <Input label="Referring doctor" value={f.referringDoctor} onChange={set('referringDoctor')} />
          <Select label="Referral partner" value={f.partnerId} onChange={set('partnerId')}>
            <option value="">None</option>
            {partners.map((p) => (
              <option key={p.id} value={p.id}>{p.name}</option>
            ))}
          </Select>
        </div>

        <SectionTitle>Status</SectionTitle>
        <Select label="Status" value={f.status} onChange={set('status')}>
          {Object.entries(PATIENT_STATUS).map(([k, v]) => (
            <option key={k} value={k}>{v.label}</option>
          ))}
        </Select>
        <Textarea label="Notes" value={f.notes} onChange={set('notes')} />
      </div>
    </Drawer>
  );
}
