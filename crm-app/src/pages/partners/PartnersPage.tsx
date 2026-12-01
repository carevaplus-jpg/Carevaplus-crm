import { useEffect, useMemo, useState } from 'react';
import { Handshake, Plus } from 'lucide-react';
import { useStore } from '@/store';
import { useOrgId } from '@/store/selectors';
import { useEnquiries, usePartners, usePatients, useTerms } from '@/store/homecare';
import { uid, nowIso } from '@/lib/id';
import { PARTNER_TYPE } from '@/lib/status';
import type { Partner, PartnerType } from '@/types';
import { Avatar, Badge, Button, Drawer, EmptyState, Input, PageHeader, PageShell, SearchField, Select, Textarea, confirm } from '@/ui';
import { ContactButtons, GroupedList, ListRow } from '../homecare/shared';
import { clean } from '../homecare/util';

export function PartnersPage() {
  const t = useTerms();
  const partners = usePartners();
  const enquiries = useEnquiries();
  const patients = usePatients();
  const [q, setQ] = useState('');
  const [editing, setEditing] = useState<Partner | undefined>();
  const [open, setOpen] = useState(false);

  const counts = useMemo(() => {
    const m = new Map<string, { enq: number; started: number }>();
    for (const e of enquiries) if (e.partnerId) {
      const c = m.get(e.partnerId) ?? { enq: 0, started: 0 };
      c.enq++;
      if (e.status === 'won') c.started++;
      m.set(e.partnerId, c);
    }
    for (const p of patients) if (p.partnerId && !p.enquiryId) {
      const c = m.get(p.partnerId) ?? { enq: 0, started: 0 };
      c.started++;
      m.set(p.partnerId, c);
    }
    return m;
  }, [enquiries, patients]);

  const n = q.trim().toLowerCase();
  const rows = partners
    .filter((p) => !n || `${p.name} ${p.organization ?? ''} ${p.city ?? ''} ${PARTNER_TYPE[p.type]}`.toLowerCase().includes(n))
    .sort((a, b) => (counts.get(b.id)?.enq ?? 0) - (counts.get(a.id)?.enq ?? 0));

  return (
    <PageShell>
      <PageHeader
        title="Referral partners"
        subtitle={`Doctors, hospitals and networks that send you ${t.clients.toLowerCase()}`}
        action={<Button variant="primary" icon={<Plus className="size-4" />} onClick={() => { setEditing(undefined); setOpen(true); }}>New partner</Button>}
      />
      <div className="mb-4 max-w-md"><SearchField value={q} onChange={setQ} placeholder="Search name, hospital, city…" /></div>
      <GroupedList>
        {rows.length === 0 ? (
          <EmptyState icon={Handshake} title={partners.length ? 'No matches' : 'No partners yet'} body="Add the doctors, hospitals, pharmacies and BNI members who refer families, then pick them on each enquiry to see who sends the most." />
        ) : (
          rows.map((p) => {
            const c = counts.get(p.id);
            return (
              <ListRow key={p.id} onClick={() => { setEditing(p); setOpen(true); }}>
                <Avatar name={p.name} hue={(p.name.charCodeAt(0) * 37) % 360} size={40} />
                <div className="flex-1 min-w-0">
                  <p className="font-semibold text-[15px] text-ink-900 truncate">{p.name}</p>
                  <p className="text-[13px] text-ink-500 truncate">{[PARTNER_TYPE[p.type], p.organization, p.city].filter(Boolean).join(' · ')}</p>
                </div>
                <div className="hidden sm:block"><ContactButtons phone={p.phone} size="sm" /></div>
                <div className="text-right shrink-0">
                  <p className="text-sm font-semibold tabular-nums text-ink-900">{c?.enq ?? 0}</p>
                  <p className="text-[11px] text-ink-400">referrals</p>
                </div>
                {c?.started ? <Badge tone="success">{c.started} started</Badge> : null}
              </ListRow>
            );
          })
        )}
      </GroupedList>
      <PartnerDrawer open={open} onClose={() => setOpen(false)} partner={editing} />
    </PageShell>
  );
}

function PartnerDrawer({ open, onClose, partner }: { open: boolean; onClose: () => void; partner?: Partner }) {
  const upsert = useStore((s) => s.upsert);
  const remove = useStore((s) => s.remove);
  const orgId = useOrgId();
  const [f, setF] = useState({ name: '', type: 'doctor' as PartnerType, organization: '', phone: '', email: '', city: '', notes: '' });
  const set = (k: keyof typeof f) => (e: { target: { value: string } }) => setF((s) => ({ ...s, [k]: e.target.value }));
  useEffect(() => {
    if (!open) return;
    setF({ name: partner?.name ?? '', type: partner?.type ?? 'doctor', organization: partner?.organization ?? '', phone: partner?.phone ?? '', email: partner?.email ?? '', city: partner?.city ?? '', notes: partner?.notes ?? '' });
  }, [open, partner]);

  const save = () => {
    if (!f.name.trim()) return;
    upsert('partners', { id: partner?.id ?? uid('ptn_'), orgId, name: f.name.trim(), type: f.type, organization: clean(f.organization), phone: clean(f.phone), email: clean(f.email), city: clean(f.city), notes: clean(f.notes), createdAt: partner?.createdAt ?? nowIso(), updatedAt: nowIso() });
    onClose();
  };
  const del = async () => {
    if (partner && (await confirm({ title: `Remove ${partner.name}?`, body: 'Enquiries keep their details but lose the link to this partner.', danger: true, confirmLabel: 'Remove' }))) {
      remove('partners', partner.id);
      onClose();
    }
  };

  return (
    <Drawer
      open={open}
      onClose={onClose}
      width={460}
      title={partner ? partner.name : 'New partner'}
      footer={
        <>
          {partner && <Button variant="ghost" onClick={del} className="mr-auto text-danger-600">Remove</Button>}
          <Button onClick={onClose}>Cancel</Button>
          <Button variant="primary" onClick={save} disabled={!f.name.trim()}>Save</Button>
        </>
      }
    >
      <div className="space-y-4">
        <Input label="Name" required value={f.name} onChange={set('name')} autoFocus />
        <div className="grid grid-cols-2 gap-3">
          <Select label="Type" value={f.type} onChange={set('type')}>
            {Object.entries(PARTNER_TYPE).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
          </Select>
          <Input label="Hospital / organisation" value={f.organization} onChange={set('organization')} />
          <Input label="Phone" type="tel" value={f.phone} onChange={set('phone')} />
          <Input label="Email" type="email" value={f.email} onChange={set('email')} />
          <Input label="City" value={f.city} onChange={set('city')} />
        </div>
        <Textarea label="Notes" value={f.notes} onChange={set('notes')} />
      </div>
    </Drawer>
  );
}
