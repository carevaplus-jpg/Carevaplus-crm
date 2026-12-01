import { useEffect, useMemo, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { useStore } from '@/store';
import { useCompanies, useContacts, useOrgId } from '@/store/selectors';
import { useAssignments, useModule, usePatients, useSettings } from '@/store/homecare';
import type { LineItem } from '@/types';
import { uid, nowIso } from '@/lib/id';
import { localDate } from '@/lib/format';
import { assignmentLine, monthRange, nextInvoiceNumber } from '@/lib/billing';
import { Button, Drawer, Input, Select } from '@/ui';
import { LineItemsEditor } from '@/components/billing/LineItemsEditor';

export interface InvoicePreset {
  patientId?: string;
  assignmentId?: string;
}

export function InvoiceFormDrawer({ open, onClose, preset }: { open: boolean; onClose: () => void; preset?: InvoicePreset }) {
  const upsert = useStore((s) => s.upsert);
  const notify = useStore((s) => s.notify);
  const allInvoices = useStore((s) => s.data.invoices);
  const orgId = useOrgId();
  const settings = useSettings();
  const homeCare = useModule('patients');
  const companies = useCompanies();
  const contacts = useContacts();
  const patients = usePatients();
  const assignments = useAssignments();
  const navigate = useNavigate();

  const [patientId, setPatientId] = useState('');
  const [assignmentId, setAssignmentId] = useState('');
  const [companyId, setCompanyId] = useState('');
  const [contactId, setContactId] = useState('');
  const [items, setItems] = useState<LineItem[]>([]);
  const [taxPct, setTaxPct] = useState(settings.defaultTaxPct);
  const [dueDate, setDueDate] = useState('');
  const [from, setFrom] = useState('');
  const [to, setTo] = useState('');

  useEffect(() => {
    if (!open) return;
    const { from: f, to: t } = monthRange();
    setFrom(f);
    setTo(t);
    setPatientId(preset?.patientId ?? '');
    setAssignmentId(preset?.assignmentId ?? '');
    setCompanyId('');
    setContactId('');
    setTaxPct(settings.defaultTaxPct);
    const d = new Date();
    d.setDate(d.getDate() + 7);
    setDueDate(localDate(d));
    const a = preset?.assignmentId ? assignments.find((x) => x.id === preset.assignmentId) : undefined;
    setItems(a ? [assignmentLine(a, f, t)] : []);
    // Runs only when the drawer opens, so edits in progress are never reset.
  }, [open]);

  const patientAssignments = useMemo(() => assignments.filter((a) => a.patientId === patientId), [assignments, patientId]);
  const contactsForCompany = useMemo(() => contacts.filter((c) => !companyId || c.companyId === companyId), [contacts, companyId]);

  const addAssignmentDays = () => {
    const a = assignments.find((x) => x.id === assignmentId);
    if (!a || !from || !to) return;
    setItems((cur) => [...cur, assignmentLine(a, from, to)]);
  };

  const save = (issue: boolean) => {
    if (items.length === 0 || !dueDate) return;
    const id = uid('inv_');
    upsert('invoices', {
      id,
      orgId,
      number: nextInvoiceNumber(allInvoices),
      patientId: patientId || undefined,
      assignmentId: assignmentId || undefined,
      companyId: companyId || undefined,
      contactId: contactId || undefined,
      status: issue ? 'sent' : 'draft',
      items,
      taxPct,
      dueDate: new Date(dueDate + 'T12:00:00').toISOString(),
      createdAt: nowIso(),
      updatedAt: nowIso(),
    });
    notify({ kind: 'success', title: issue ? 'Invoice issued' : 'Invoice saved as draft' });
    onClose();
    navigate(`/invoices/${id}`);
  };

  return (
    <Drawer
      open={open}
      onClose={onClose}
      title="New invoice"
      width={660}
      footer={
        <>
          <Button onClick={() => save(false)} disabled={items.length === 0 || !dueDate}>Save draft</Button>
          <Button variant="primary" onClick={() => save(true)} disabled={items.length === 0 || !dueDate}>Issue invoice</Button>
        </>
      }
    >
      <div className="space-y-4">
        {homeCare ? (
          <>
            <Select label={`Bill to (${settings.terms.client.toLowerCase()})`} value={patientId} onChange={(e) => { setPatientId(e.target.value); setAssignmentId(''); }}>
              <option value="">Choose…</option>
              {patients.map((p) => (
                <option key={p.id} value={p.id}>{p.name} · {p.code}</option>
              ))}
            </Select>
            {patientAssignments.length > 0 && (
              <div className="rounded-2xl bg-brand-50/60 ring-1 ring-brand-100 p-3 space-y-3">
                <p className="text-xs font-semibold text-brand-800">Bill days from an {settings.terms.assignment.toLowerCase()}</p>
                <Select value={assignmentId} onChange={(e) => setAssignmentId(e.target.value)} aria-label={settings.terms.assignment}>
                  <option value="">Choose…</option>
                  {patientAssignments.map((a) => (
                    <option key={a.id} value={a.id}>{a.code} · {a.service ?? 'Care'} · ₹{a.dailyRate}/day</option>
                  ))}
                </Select>
                <div className="grid grid-cols-[1fr_1fr_auto] gap-2 items-end">
                  <Input label="From" type="date" value={from} onChange={(e) => setFrom(e.target.value)} />
                  <Input label="To" type="date" value={to} onChange={(e) => setTo(e.target.value)} />
                  <Button onClick={addAssignmentDays} disabled={!assignmentId}>Add days</Button>
                </div>
              </div>
            )}
          </>
        ) : (
          <div className="grid grid-cols-2 gap-3">
            <Select label={settings.terms.company} value={companyId} onChange={(e) => { setCompanyId(e.target.value); setContactId(''); }}>
              <option value="">—</option>
              {companies.map((c) => (
                <option key={c.id} value={c.id}>{c.name}</option>
              ))}
            </Select>
            <Select label={settings.terms.contact} value={contactId} onChange={(e) => setContactId(e.target.value)}>
              <option value="">—</option>
              {contactsForCompany.map((c) => (
                <option key={c.id} value={c.id}>{c.firstName} {c.lastName}</option>
              ))}
            </Select>
          </div>
        )}
        <Input label="Due date" type="date" required value={dueDate} onChange={(e) => setDueDate(e.target.value)} />
        <div>
          <p className="text-xs font-medium text-ink-600 mb-1.5">Line items</p>
          <LineItemsEditor items={items} onChange={setItems} taxPct={taxPct} onTaxChange={setTaxPct} />
        </div>
      </div>
    </Drawer>
  );
}
