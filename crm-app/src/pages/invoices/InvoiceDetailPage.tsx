import { useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { ArrowLeft, Building2, User, Send, Receipt, IndianRupee, Printer, MessageCircle, Ban, Trash2 } from 'lucide-react';
import { useStore } from '@/store';
import { useCompany, useContact, useInvoices } from '@/store/selectors';
import { lineItemsTotal } from '@/store/selectors';
import { derivedInvoiceStatus, invoiceBalance, usePatient, usePayments, useSettings } from '@/store/homecare';
import { fmtDate, fullName, money } from '@/lib/format';
import { INVOICE_STATUS, PAYMENT_MODE } from '@/lib/status';
import { Badge, Button, Card, CardHeader, EmptyState, PageShell, confirm } from '@/ui';
import { nowIso } from '@/lib/id';
import type { InvoiceStatus } from '@/types';
import { RecordPaymentModal } from '@/components/homecare/RecordPaymentModal';
import { waNumber } from '../homecare/util';

export function InvoiceDetailPage() {
  const { id } = useParams();
  const navigate = useNavigate();
  const invoices = useInvoices();
  const invoice = invoices.find((i) => i.id === id);
  const company = useCompany(invoice?.companyId);
  const contact = useContact(invoice?.contactId);
  const patient = usePatient(invoice?.patientId);
  const settings = useSettings();
  const orgName = useStore((s) => s.orgName);
  const allPayments = usePayments();
  const upsert = useStore((s) => s.upsert);
  const remove = useStore((s) => s.remove);
  const notify = useStore((s) => s.notify);
  const [paying, setPaying] = useState(false);

  if (!invoice) {
    return (
      <PageShell>
        <EmptyState icon={Receipt} title="Invoice not found" action={<Button onClick={() => navigate('/invoices')}>Back to billing</Button>} />
      </PageShell>
    );
  }

  const payments = allPayments.filter((p) => p.invoiceId === invoice.id);
  const totals = lineItemsTotal(invoice.items, invoice.taxPct);
  const status = derivedInvoiceStatus(invoice, allPayments);
  const balance = invoiceBalance(invoice, allPayments);
  const paid = payments.reduce((s, p) => s + p.amount, 0);
  const phone = patient?.familyPhone ?? patient?.phone ?? contact?.phone;
  const shareText = `${orgName}\nInvoice ${invoice.number}${patient ? ` for ${patient.name}` : ''}\nTotal ${money(totals.total)}${paid > 0 ? `, paid ${money(paid)}` : ''}\nBalance due ${money(balance)} by ${fmtDate(invoice.dueDate)}${settings.business.phone ? `\nQuestions: ${settings.business.phone}` : ''}`;

  const setStatus = (s: InvoiceStatus) => {
    upsert('invoices', { ...invoice, status: s, updatedAt: nowIso() });
    notify({ kind: 'success', title: `Invoice ${INVOICE_STATUS[s].label.toLowerCase()}` });
  };

  const deletePayment = async (pid: string) => {
    if (!(await confirm({ title: 'Delete this payment?', body: 'The balance on this invoice goes back up by this amount.', danger: true, confirmLabel: 'Delete' }))) return;
    remove('payments', pid);
    const left = paid - (payments.find((p) => p.id === pid)?.amount ?? 0);
    upsert('invoices', { ...invoice, status: left > 0 ? 'partial' : 'sent', paidAt: undefined, updatedAt: nowIso() });
  };

  return (
    <PageShell>
      <button onClick={() => navigate('/invoices')} className="inline-flex items-center gap-1 text-[15px] text-brand-600 font-medium mb-3 press-scale print:hidden">
        <ArrowLeft className="size-4" /> Billing
      </button>

      <div className="flex flex-col lg:flex-row gap-5">
        <div className="flex-1 min-w-0 space-y-5">
          <Card className="print:shadow-none print:ring-0">
            <div className="flex flex-wrap items-start justify-between gap-4 mb-6">
              <div>
                <p className="text-xs font-semibold uppercase tracking-wide text-ink-400">{orgName}</p>
                <h1 className="large-title text-[28px] text-ink-900 mt-0.5">{invoice.number}</h1>
                <div className="flex items-center gap-2 mt-1.5">
                  <Badge tone={INVOICE_STATUS[status].tone}>{INVOICE_STATUS[status].label}</Badge>
                  <span className="text-xs text-ink-500">Issued {fmtDate(invoice.createdAt)} · due {fmtDate(invoice.dueDate)}</span>
                </div>
              </div>
              <div className="text-right text-sm">
                {patient && (
                  <button onClick={() => navigate(`/patients/${patient.id}`)} className="font-semibold text-ink-900 flex items-center justify-end gap-1.5 hover:text-brand-700">
                    <User className="size-3.5 text-ink-400" />{patient.name}
                  </button>
                )}
                {patient?.familyName && <p className="text-ink-500 text-xs mt-0.5">c/o {patient.familyName}</p>}
                {company && <p className="font-medium text-ink-900 flex items-center justify-end gap-1.5"><Building2 className="size-3.5 text-ink-400" />{company.name}</p>}
                {contact && <p className="text-ink-500 flex items-center justify-end gap-1.5 mt-0.5"><User className="size-3.5 text-ink-400" />{fullName(contact)}</p>}
              </div>
            </div>

            <div className="overflow-x-auto">
              <table className="w-full text-sm">
                <thead>
                  <tr className="text-xs text-ink-500 border-b border-surface-200">
                    <th className="text-left font-semibold pb-2">Item</th>
                    <th className="text-right font-semibold pb-2 pl-3 whitespace-nowrap">Qty</th>
                    <th className="text-right font-semibold pb-2 pl-3 whitespace-nowrap">Rate</th>
                    <th className="text-right font-semibold pb-2 pl-3 whitespace-nowrap">Amount</th>
                  </tr>
                </thead>
                <tbody>
                  {invoice.items.map((item) => (
                    <tr key={item.id} className="border-b border-surface-100">
                      <td className="py-2.5 text-ink-800">{item.name}</td>
                      <td className="py-2.5 pl-3 whitespace-nowrap text-right text-ink-600">{item.qty}</td>
                      <td className="py-2.5 pl-3 whitespace-nowrap text-right text-ink-600 tabular-nums">{money(item.unitPrice)}</td>
                      <td className="py-2.5 pl-3 whitespace-nowrap text-right font-medium text-ink-900 tabular-nums">{money(item.qty * item.unitPrice * (1 - item.discountPct / 100))}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>

            <div className="flex justify-end mt-4">
              <div className="w-60 space-y-1.5 text-sm">
                <div className="flex justify-between text-ink-500"><span>Subtotal</span><span className="tabular-nums">{money(totals.subtotal)}</span></div>
                {invoice.taxPct > 0 && <div className="flex justify-between text-ink-500"><span>Tax ({invoice.taxPct}%)</span><span className="tabular-nums">{money(totals.tax)}</span></div>}
                <div className="flex justify-between font-bold text-ink-900 pt-1.5 border-t border-surface-200 text-base"><span>Total</span><span className="tabular-nums">{money(totals.total)}</span></div>
                {paid > 0 && <div className="flex justify-between text-success-600"><span>Paid</span><span className="tabular-nums">− {money(paid)}</span></div>}
                {invoice.status !== 'void' && <div className="flex justify-between font-semibold text-ink-900"><span>Balance due</span><span className="tabular-nums">{money(balance)}</span></div>}
              </div>
            </div>
            {(settings.business.gstin || settings.business.address) && (
              <p className="text-[11px] text-ink-400 mt-6 whitespace-pre-wrap">{[settings.business.address, settings.business.gstin && `GSTIN ${settings.business.gstin}`].filter(Boolean).join('\n')}</p>
            )}
          </Card>

          <Card className="print:hidden">
            <CardHeader title="Payments" subtitle={payments.length ? `${payments.length} received` : 'None yet'} />
            {payments.length === 0 ? (
              <p className="text-sm text-ink-400">Log cash, UPI or bank payments here. Part payments are fine.</p>
            ) : (
              <div className="ios-list">
                {payments.map((p) => (
                  <div key={p.id} className="flex items-center gap-3 py-2.5 group">
                    <div className="h-9 w-9 rounded-full bg-success-50 text-success-600 flex items-center justify-center"><IndianRupee className="size-4" /></div>
                    <div className="flex-1 min-w-0">
                      <p className="text-sm font-medium text-ink-900">{money(p.amount)} · {PAYMENT_MODE[p.mode]}</p>
                      <p className="text-xs text-ink-500">{fmtDate(p.date)}{p.reference ? ` · ${p.reference}` : ''}</p>
                    </div>
                    <button onClick={() => deletePayment(p.id)} aria-label="Delete payment" className="p-1.5 text-ink-300 hover:text-danger-500 lg:opacity-0 lg:group-hover:opacity-100">
                      <Trash2 className="size-3.5" />
                    </button>
                  </div>
                ))}
              </div>
            )}
          </Card>
        </div>

        <div className="lg:w-[270px] shrink-0 print:hidden">
          <Card>
            <div className="space-y-2">
              {invoice.status !== 'void' && balance > 0 && (
                <Button variant="primary" icon={<IndianRupee className="size-4" />} className="w-full" onClick={() => setPaying(true)}>Record payment</Button>
              )}
              {invoice.status === 'draft' && <Button icon={<Send className="size-4" />} className="w-full" onClick={() => setStatus('sent')}>Mark as issued</Button>}
              {phone && (
                <a href={`https://wa.me/${waNumber(phone)}?text=${encodeURIComponent(shareText)}`} target="_blank" rel="noreferrer" className="w-full inline-flex items-center justify-center gap-2 h-9 px-4 text-sm font-medium rounded-lg bg-white text-ink-700 ring-1 ring-inset ring-surface-300 hover:bg-surface-50">
                  <MessageCircle className="size-4 text-success-600" /> Send on WhatsApp
                </a>
              )}
              <Button icon={<Printer className="size-4" />} className="w-full" onClick={() => window.print()}>Print or save PDF</Button>
              {invoice.status !== 'void' && paid === 0 && (
                <Button variant="ghost" icon={<Ban className="size-4" />} className="w-full" onClick={() => setStatus('void')}>Void invoice</Button>
              )}
            </div>
            {phone && <p className="text-[11px] text-ink-400 mt-3">WhatsApp opens a message to {patient?.familyName ?? 'the family'} for you to check and send.</p>}
          </Card>
        </div>
      </div>
      <RecordPaymentModal invoice={invoice} open={paying} onClose={() => setPaying(false)} />
    </PageShell>
  );
}
