import { useEffect, useState } from 'react';
import { useStore } from '@/store';
import { useOrgId } from '@/store/selectors';
import { usePartners, useSettings } from '@/store/homecare';
import type { Enquiry, EnquiryStatus, ShiftType } from '@/types';
import { uid, nowIso } from '@/lib/id';
import { localDate } from '@/lib/format';
import { nextCode } from '@/lib/workspace';
import { ENQUIRY_ORDER, ENQUIRY_STATUS, SHIFT_TYPE } from '@/lib/status';
import { Button, Drawer, Input, Select, Textarea, confirm } from '@/ui';
import { SectionTitle, SuggestInput } from '../homecare/shared';
import { clean, num } from '../homecare/util';

/** Log or edit an enquiry: who called, for whom, what care, and when to follow up. */
export function EnquiryFormDrawer({ open, onClose, enquiry, onSaved }: { open: boolean; onClose: () => void; enquiry?: Enquiry; onSaved?: (e: Enquiry) => void }) {
  const upsert = useStore((s) => s.upsert);
  const remove = useStore((s) => s.remove);
  const notify = useStore((s) => s.notify);
  const all = useStore((s) => s.data.enquiries);
  const orgId = useOrgId();
  const settings = useSettings();
  const partners = usePartners();
  const t = settings.terms;

  const blank = {
    enquiryDate: localDate(), contactName: '', phone: '', patientName: '', relation: '', service: '', shiftType: '' as ShiftType | '', location: '', source: '',
    partnerId: '', status: 'new' as EnquiryStatus, followUpAt: '', expectedStart: '', quotedRate: '', lostReason: '', notes: '',
  };
  const [f, setF] = useState(blank);
  const set = (k: keyof typeof f) => (e: { target: { value: string } }) => setF((s) => ({ ...s, [k]: e.target.value }));

  useEffect(() => {
    if (!open) return;
    const q = enquiry;
    setF({
      enquiryDate: q?.enquiryDate ?? localDate(),
      contactName: q?.contactName ?? '',
      phone: q?.phone ?? '',
      patientName: q?.patientName ?? '',
      relation: q?.relation ?? '',
      service: q?.service ?? '',
      shiftType: q?.shiftType ?? '',
      location: q?.location ?? '',
      source: q?.source ?? '',
      partnerId: q?.partnerId ?? '',
      status: q?.status ?? 'new',
      followUpAt: q?.followUpAt ?? '',
      expectedStart: q?.expectedStart ?? '',
      quotedRate: q?.quotedRate?.toString() ?? '',
      lostReason: q?.lostReason ?? '',
      notes: q?.notes ?? '',
    });
  }, [open, enquiry]);

  const save = () => {
    if (!f.contactName.trim()) return;
    const rec: Enquiry = {
      id: enquiry?.id ?? uid('enq_'),
      orgId,
      code: enquiry?.code ?? nextCode(Object.values(all).map((e) => e.code), 'L', 1001, 4),
      enquiryDate: f.enquiryDate || localDate(),
      contactName: f.contactName.trim(),
      phone: clean(f.phone),
      patientName: clean(f.patientName),
      relation: clean(f.relation),
      service: clean(f.service),
      shiftType: f.shiftType || undefined,
      location: clean(f.location),
      source: clean(f.source),
      partnerId: f.partnerId || undefined,
      status: f.status,
      followUpAt: f.followUpAt || undefined,
      expectedStart: f.expectedStart || undefined,
      quotedRate: num(f.quotedRate),
      ownerId: enquiry?.ownerId,
      patientId: enquiry?.patientId,
      lostReason: f.status === 'lost' ? clean(f.lostReason) : undefined,
      notes: clean(f.notes),
      createdAt: enquiry?.createdAt ?? nowIso(),
      updatedAt: nowIso(),
    };
    upsert('enquiries', rec);
    notify({ kind: 'success', title: enquiry ? `${t.enquiry} updated` : `${t.enquiry} logged`, subtitle: `${rec.code} · ${rec.contactName}` });
    onSaved?.(rec);
    onClose();
  };

  const del = async () => {
    if (!enquiry) return;
    if (await confirm({ title: `Delete ${enquiry.code}?`, body: `This removes the ${t.enquiry.toLowerCase()}.`, danger: true, confirmLabel: 'Delete' })) {
      remove('enquiries', enquiry.id);
      onClose();
    }
  };

  return (
    <Drawer
      open={open}
      onClose={onClose}
      width={540}
      title={enquiry ? `${enquiry.code}` : `New ${t.enquiry.toLowerCase()}`}
      subtitle={enquiry ? enquiry.contactName : 'A call, a WhatsApp message or a referral'}
      footer={
        <>
          {enquiry && <Button variant="ghost" onClick={del} className="mr-auto text-danger-600">Delete</Button>}
          <Button onClick={onClose}>Cancel</Button>
          <Button variant="primary" onClick={save} disabled={!f.contactName.trim()}>Save</Button>
        </>
      }
    >
      <div className="space-y-4">
        <SectionTitle>Who called</SectionTitle>
        <div className="grid grid-cols-2 gap-3">
          <Input label="Name" required value={f.contactName} onChange={set('contactName')} autoFocus />
          <Input label="Phone" type="tel" value={f.phone} onChange={set('phone')} />
          <Input label={`${t.client} name`} value={f.patientName} onChange={set('patientName')} />
          <Input label="Relation" value={f.relation} onChange={set('relation')} placeholder="Father, mother…" />
        </div>

        <SectionTitle>Care needed</SectionTitle>
        <div className="grid grid-cols-2 gap-3">
          <SuggestInput id="enq-service" label="Service" value={f.service} onChange={(v) => setF((s) => ({ ...s, service: v }))} options={settings.services} />
          <Select label="Shift" value={f.shiftType} onChange={set('shiftType')}>
            <option value="">—</option>
            {Object.entries(SHIFT_TYPE).map(([k, v]) => <option key={k} value={k}>{v.label}</option>)}
          </Select>
          <SuggestInput id="enq-area" label="Location" value={f.location} onChange={(v) => setF((s) => ({ ...s, location: v }))} options={settings.serviceAreas} />
          <Input label="Wants to start" type="date" value={f.expectedStart} onChange={set('expectedStart')} />
        </div>

        <SectionTitle>Where it came from</SectionTitle>
        <div className="grid grid-cols-2 gap-3">
          <Input label="Enquiry date" type="date" value={f.enquiryDate} onChange={set('enquiryDate')} />
          <SuggestInput id="enq-source" label="Source" value={f.source} onChange={(v) => setF((s) => ({ ...s, source: v }))} options={settings.leadSources} />
          <Select label="Referral partner" value={f.partnerId} onChange={set('partnerId')}>
            <option value="">None</option>
            {partners.map((p) => <option key={p.id} value={p.id}>{p.name}</option>)}
          </Select>
        </div>

        <SectionTitle>Progress</SectionTitle>
        <div className="grid grid-cols-2 gap-3">
          <Select label="Stage" value={f.status} onChange={set('status')}>
            {ENQUIRY_ORDER.map((k) => <option key={k} value={k}>{ENQUIRY_STATUS[k].label}</option>)}
          </Select>
          <Input label="Follow up on" type="date" value={f.followUpAt} onChange={set('followUpAt')} />
          <Input label="Rate quoted (₹/day)" inputMode="decimal" value={f.quotedRate} onChange={set('quotedRate')} />
          {f.status === 'lost' && <Input label="Why lost" value={f.lostReason} onChange={set('lostReason')} />}
        </div>
        <Textarea label="Notes" value={f.notes} onChange={set('notes')} />
      </div>
    </Drawer>
  );
}
