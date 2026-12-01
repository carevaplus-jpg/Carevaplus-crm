import { useCallback, useMemo, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { Plus, Receipt, ChevronRight, Wallet, AlertCircle, CheckCircle2 } from 'lucide-react';
import { useStore } from '@/store';
import { useInvoices } from '@/store/selectors';
import { derivedInvoiceStatus, invoiceBalance, invoiceTotal, usePayments } from '@/store/homecare';
import { useQuickAdd } from '@/store/ui';
import { fmtDate, fullName, localMonth, money } from '@/lib/format';
import { INVOICE_STATUS } from '@/lib/status';
import { Badge, Button, EmptyState, KpiCard, PageHeader, PageShell, SearchField, Segmented, cn } from '@/ui';
import { GroupedList, ListRow } from '../homecare/shared';
import { InvoiceFormDrawer } from './InvoiceFormDrawer';

type Filter = 'unpaid' | 'overdue' | 'paid' | 'all';

export function InvoicesPage() {
  const invoices = useInvoices();
  const payments = usePayments();
  const data = useStore((s) => s.data);
  const navigate = useNavigate();
  const [formOpen, setFormOpen] = useState(false);
  const [filter, setFilter] = useState<Filter>('unpaid');
  const [q, setQ] = useState('');
  useQuickAdd('invoice', useCallback(() => setFormOpen(true), []));

  const billedTo = useCallback(
    (inv: (typeof invoices)[number]) => {
      if (inv.patientId) return data.patients[inv.patientId]?.name;
      if (inv.companyId) return data.companies[inv.companyId]?.name;
      if (inv.contactId && data.contacts[inv.contactId]) return fullName(data.contacts[inv.contactId]);
      return undefined;
    },
    [data],
  );

  const rows = useMemo(
    () =>
      invoices.map((inv) => ({ inv, status: derivedInvoiceStatus(inv, payments), total: invoiceTotal(inv), balance: invoiceBalance(inv, payments), to: billedTo(inv) })),
    [invoices, payments, billedTo],
  );

  const kpi = useMemo(() => {
    const month = localMonth();
    let outstanding = 0;
    let overdue = 0;
    for (const r of rows) {
      outstanding += r.balance;
      if (r.status === 'overdue') overdue += r.balance;
    }
    const collected = payments.filter((p) => p.date.slice(0, 7) === month).reduce((s, p) => s + p.amount, 0);
    return { outstanding, overdue, collected };
  }, [rows, payments]);

  const shown = rows.filter((r) => {
    const okFilter = filter === 'all' || (filter === 'paid' ? r.status === 'paid' : filter === 'overdue' ? r.status === 'overdue' : r.balance > 0 || r.status === 'draft');
    const needle = q.trim().toLowerCase();
    return okFilter && (!needle || `${r.inv.number} ${r.to ?? ''}`.toLowerCase().includes(needle));
  });

  return (
    <PageShell>
      <PageHeader title="Billing" subtitle="Invoices, part payments and what's still due" action={<Button variant="primary" icon={<Plus className="size-4" />} onClick={() => setFormOpen(true)}>New invoice</Button>} />

      <div className="grid grid-cols-1 sm:grid-cols-3 gap-3 mb-5">
        <KpiCard label="Still to collect" value={money(kpi.outstanding)} icon={Wallet} tint="brand" />
        <KpiCard label="Overdue" value={money(kpi.overdue)} icon={AlertCircle} tint="gold" />
        <KpiCard label="Collected this month" value={money(kpi.collected)} icon={CheckCircle2} tint="success" />
      </div>

      <div className="flex flex-col sm:flex-row sm:items-center gap-3 mb-4">
        <SearchField value={q} onChange={setQ} placeholder="Search invoice or name…" />
        <Segmented
          value={filter}
          onChange={setFilter}
          options={[
            { value: 'unpaid', label: 'To collect' },
            { value: 'overdue', label: 'Overdue' },
            { value: 'paid', label: 'Paid' },
            { value: 'all', label: 'All' },
          ]}
        />
      </div>

      <GroupedList>
        {shown.length === 0 ? (
          <EmptyState icon={Receipt} title={invoices.length === 0 ? 'No invoices yet' : 'Nothing here'} body={invoices.length === 0 ? 'Bill an assignment by the day, or add items by hand.' : 'Try another filter.'} action={invoices.length === 0 && <Button variant="primary" icon={<Plus className="size-4" />} onClick={() => setFormOpen(true)}>New invoice</Button>} />
        ) : (
          shown.map(({ inv, status, total, balance, to }) => (
            <ListRow key={inv.id} onClick={() => navigate(`/invoices/${inv.id}`)}>
              <div className="h-11 w-11 rounded-2xl bg-brand-50 text-brand-600 flex items-center justify-center shrink-0 ring-1 ring-brand-100">
                <Receipt className="size-5" />
              </div>
              <div className="flex-1 min-w-0">
                <p className="font-semibold text-[15px] text-ink-900 truncate">{to ?? 'No name'}</p>
                <p className="text-[13px] text-ink-500 truncate">{inv.number} · due {fmtDate(inv.dueDate)}</p>
              </div>
              <div className="text-right shrink-0">
                <p className="font-semibold tabular-nums text-ink-900">{money(total)}</p>
                {balance > 0 && balance < total && <p className="text-[12px] text-warning-600 tabular-nums">{money(balance)} due</p>}
              </div>
              <Badge tone={INVOICE_STATUS[status].tone} className={cn('hidden sm:inline-flex')}>{INVOICE_STATUS[status].label}</Badge>
              <ChevronRight className="size-4 text-ink-300 shrink-0" />
            </ListRow>
          ))
        )}
      </GroupedList>
      <InvoiceFormDrawer open={formOpen} onClose={() => setFormOpen(false)} />
    </PageShell>
  );
}
