import { useEffect, useState } from 'react';
import { useStore } from '@/store';
import { useOrgId } from '@/store/selectors';
import { usePayments, invoiceBalance, invoiceTotal, paidOn } from '@/store/homecare';
import type { Invoice, PaymentMode } from '@/types';
import { uid, nowIso } from '@/lib/id';
import { localDate, money } from '@/lib/format';
import { PAYMENT_MODE } from '@/lib/status';
import { Button, Input, Modal, Select } from '@/ui';
import { hapticNotification } from '@/lib/native';

/** Logs money received against an invoice; the invoice becomes part paid or paid by itself. */
export function RecordPaymentModal({ invoice, open, onClose }: { invoice: Invoice; open: boolean; onClose: () => void }) {
  const upsert = useStore((s) => s.upsert);
  const notify = useStore((s) => s.notify);
  const orgId = useOrgId();
  const payments = usePayments();
  const balance = invoiceBalance({ ...invoice, status: invoice.status === 'draft' ? 'sent' : invoice.status }, payments);
  const [amount, setAmount] = useState('');
  const [mode, setMode] = useState<PaymentMode>('upi');
  const [date, setDate] = useState(localDate());
  const [reference, setReference] = useState('');

  useEffect(() => {
    if (!open) return;
    setAmount(balance > 0 ? String(Math.round(balance)) : '');
    setMode('upi');
    setDate(localDate());
    setReference('');
  }, [open, balance]);

  const value = Number(amount);
  const ok = value > 0 && !!date;

  const save = () => {
    if (!ok) return;
    upsert('payments', { id: uid('pay_'), orgId, invoiceId: invoice.id, patientId: invoice.patientId, amount: value, mode, date, reference: reference.trim() || undefined, createdAt: nowIso(), updatedAt: nowIso() });
    const total = invoiceTotal(invoice);
    const paid = paidOn(invoice.id, payments) + value;
    const status = paid >= total ? 'paid' : 'partial';
    upsert('invoices', { ...invoice, status, paidAt: status === 'paid' ? new Date(date + 'T12:00:00').toISOString() : invoice.paidAt, updatedAt: nowIso() });
    hapticNotification();
    notify({ kind: 'success', title: `${money(value)} received`, subtitle: status === 'paid' ? `${invoice.number} is paid in full` : `${money(total - paid)} still due on ${invoice.number}` });
    onClose();
  };

  return (
    <Modal
      open={open}
      onClose={onClose}
      title="Record payment"
      footer={
        <>
          <Button onClick={onClose}>Cancel</Button>
          <Button variant="primary" onClick={save} disabled={!ok}>Save payment</Button>
        </>
      }
    >
      <div className="space-y-4">
        <p className="text-sm text-ink-500">{invoice.number} · balance {money(balance)}</p>
        <Input label="Amount (₹)" inputMode="decimal" required value={amount} onChange={(e) => setAmount(e.target.value)} autoFocus />
        <div className="grid grid-cols-2 gap-3">
          <Select label="Paid by" value={mode} onChange={(e) => setMode(e.target.value as PaymentMode)}>
            {Object.entries(PAYMENT_MODE).map(([k, v]) => (
              <option key={k} value={k}>{v}</option>
            ))}
          </Select>
          <Input label="Date" type="date" required value={date} onChange={(e) => setDate(e.target.value)} />
        </div>
        <Input label="Reference" value={reference} onChange={(e) => setReference(e.target.value)} placeholder="UPI ref, cheque no. (optional)" />
      </div>
    </Modal>
  );
}
