import { useEffect, useState } from 'react';
import { useStore } from '@/store';
import { useOrgId } from '@/store/selectors';
import { useCaregivers, usePatients, useTerms } from '@/store/homecare';
import type { CareDocument } from '@/types';
import { uid, nowIso } from '@/lib/id';
import { Button, Drawer, Input, Select, Switch, Textarea, confirm } from '@/ui';
import { SuggestInput } from '../homecare/shared';
import { clean } from '../homecare/util';
import { DOC_KINDS } from '@/lib/careDocs';


/** Track a document for a patient or a caregiver: what it is, its number, expiry and a link to the file. */
export function DocumentFormDrawer({ open, onClose, doc, ownerType, ownerId }: { open: boolean; onClose: () => void; doc?: CareDocument; ownerType?: CareDocument['ownerType']; ownerId?: string }) {
  const upsert = useStore((s) => s.upsert);
  const remove = useStore((s) => s.remove);
  const notify = useStore((s) => s.notify);
  const orgId = useOrgId();
  const t = useTerms();
  const patients = usePatients();
  const caregivers = useCaregivers();
  const [type, setType] = useState<CareDocument['ownerType']>('patient');
  const [owner, setOwner] = useState('');
  const [kind, setKind] = useState('');
  const [number, setNumber] = useState('');
  const [expiresOn, setExpiresOn] = useState('');
  const [link, setLink] = useState('');
  const [verified, setVerified] = useState(false);
  const [notes, setNotes] = useState('');

  useEffect(() => {
    if (!open) return;
    setType(doc?.ownerType ?? ownerType ?? 'patient');
    setOwner(doc?.ownerId ?? ownerId ?? '');
    setKind(doc?.kind ?? '');
    setNumber(doc?.number ?? '');
    setExpiresOn(doc?.expiresOn ?? '');
    setLink(doc?.link ?? '');
    setVerified(doc?.verified ?? false);
    setNotes(doc?.notes ?? '');
  }, [open, doc, ownerType, ownerId]);

  const fixedOwner = !!ownerId || !!doc;
  const linkOk = !link.trim() || /^https:\/\//i.test(link.trim());
  const ok = !!owner && !!kind.trim() && linkOk;

  const save = () => {
    if (!ok) return;
    upsert('documents', {
      id: doc?.id ?? uid('doc_'),
      orgId,
      ownerType: type,
      ownerId: owner,
      kind: kind.trim(),
      number: clean(number),
      expiresOn: expiresOn || undefined,
      verified,
      link: clean(link),
      notes: clean(notes),
      createdAt: doc?.createdAt ?? nowIso(),
      updatedAt: nowIso(),
    });
    notify({ kind: 'success', title: doc ? 'Document updated' : 'Document added', subtitle: kind.trim() });
    onClose();
  };

  const del = async () => {
    if (!doc) return;
    if (await confirm({ title: 'Remove this document?', body: 'Only the record here is removed. The file itself stays where it is.', danger: true, confirmLabel: 'Remove' })) {
      remove('documents', doc.id);
      onClose();
    }
  };

  return (
    <Drawer
      open={open}
      onClose={onClose}
      width={460}
      title={doc ? 'Edit document' : 'Add document'}
      footer={
        <>
          {doc && <Button variant="ghost" onClick={del} className="mr-auto text-danger-600">Remove</Button>}
          <Button onClick={onClose}>Cancel</Button>
          <Button variant="primary" onClick={save} disabled={!ok}>Save</Button>
        </>
      }
    >
      <div className="space-y-4">
        {!fixedOwner && (
          <div className="grid grid-cols-2 gap-3">
            <Select label="For" value={type} onChange={(e) => { setType(e.target.value as CareDocument['ownerType']); setOwner(''); }}>
              <option value="patient">{t.client}</option>
              <option value="caregiver">{t.staff}</option>
            </Select>
            <Select label="Name" required value={owner} onChange={(e) => setOwner(e.target.value)}>
              <option value="">Choose…</option>
              {(type === 'patient' ? patients : caregivers).map((o) => <option key={o.id} value={o.id}>{o.name}</option>)}
            </Select>
          </div>
        )}
        <SuggestInput id="doc-kind" label="Document" value={kind} onChange={setKind} options={DOC_KINDS[type]} placeholder="Choose or type" />
        <div className="grid grid-cols-2 gap-3">
          <Input label="Number" value={number} onChange={(e) => setNumber(e.target.value)} hint="Leave blank for ID numbers you'd rather not keep on the phone" />
          <Input label="Expires on" type="date" value={expiresOn} onChange={(e) => setExpiresOn(e.target.value)} />
        </div>
        <Input label="Link to the file" type="url" value={link} onChange={(e) => setLink(e.target.value)} placeholder="https://drive.google.com/…" hint={linkOk ? 'Keep files in Google Drive and paste the link here.' : 'Use a link that starts with https://'} />
        <div className="flex items-center justify-between rounded-2xl bg-white ring-1 ring-surface-200 px-4 py-3">
          <span className="text-sm text-ink-800">Checked and verified</span>
          <Switch checked={verified} onChange={setVerified} label="Verified" />
        </div>
        <Textarea label="Notes" value={notes} onChange={(e) => setNotes(e.target.value)} />
      </div>
    </Drawer>
  );
}
