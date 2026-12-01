import { useCallback, useMemo, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { ExternalLink, FilePlus2, FileText } from 'lucide-react';
import { useStore } from '@/store';
import { useDocuments, useTerms } from '@/store/homecare';
import { fmtDate, localDate } from '@/lib/format';
import { daysToExpiry } from '@/lib/careDocs';
import type { CareDocument } from '@/types';
import { Badge, Button, EmptyState, PageHeader, PageShell, SearchField, Segmented } from '@/ui';
import { GroupedList, ListRow } from '../homecare/shared';
import { DocumentFormDrawer } from './DocumentFormDrawer';

export function DocumentsPage() {
  const t = useTerms();
  const docs = useDocuments();
  const data = useStore((s) => s.data);
  const navigate = useNavigate();
  const today = localDate();
  const [scope, setScope] = useState<'attention' | 'patient' | 'caregiver' | 'all'>('all');
  const [q, setQ] = useState('');
  const [open, setOpen] = useState<{ d?: CareDocument } | null>(null);

  const ownerName = useCallback((d: CareDocument) => (d.ownerType === 'patient' ? data.patients[d.ownerId]?.name : data.caregivers[d.ownerId]?.name) ?? 'Removed', [data]);
  const needsAttention = useCallback((d: CareDocument) => !d.verified || (d.expiresOn !== undefined && daysToExpiry(d.expiresOn, today) <= 30), [today]);

  const rows = useMemo(() => {
    const n = q.trim().toLowerCase();
    return docs
      .filter((d) => (scope === 'all' || (scope === 'attention' ? needsAttention(d) : d.ownerType === scope)))
      .filter((d) => !n || `${d.kind} ${ownerName(d)} ${d.number ?? ''}`.toLowerCase().includes(n))
      .sort((a, b) => (a.expiresOn ?? '9999').localeCompare(b.expiresOn ?? '9999'));
  }, [docs, q, scope, ownerName, needsAttention]);

  const attention = docs.filter(needsAttention).length;

  return (
    <PageShell>
      <PageHeader
        title="Documents"
        subtitle={`${docs.length} tracked · ${attention} need a look`}
        action={<Button variant="primary" icon={<FilePlus2 className="size-4" />} onClick={() => setOpen({})}>Add document</Button>}
      />
      <div className="flex flex-col sm:flex-row sm:items-center gap-3 mb-4">
        <SearchField value={q} onChange={setQ} placeholder="Search document or name…" />
        <Segmented
          value={scope}
          onChange={setScope}
          options={[
            { value: 'all', label: 'All', count: docs.length },
            { value: 'attention', label: 'Needs a look', count: attention },
            { value: 'patient', label: t.clients },
            { value: 'caregiver', label: t.staffPlural },
          ]}
        />
      </div>
      <GroupedList>
        {rows.length === 0 ? (
          <EmptyState icon={FileText} title={docs.length ? 'Nothing here' : 'No documents yet'} body="Keep files in Google Drive and track them here: what each one is, whether it's verified, and when it runs out." />
        ) : (
          rows.map((d) => {
            const left = d.expiresOn ? daysToExpiry(d.expiresOn, today) : undefined;
            return (
              <ListRow key={d.id} onClick={() => setOpen({ d })}>
                <FileText className="size-5 text-ink-400 shrink-0" />
                <div className="flex-1 min-w-0">
                  <p className="font-medium text-[15px] text-ink-900 truncate">{d.kind}</p>
                  <p className="text-[13px] text-ink-500 truncate">
                    <button className="text-brand-600 hover:underline" onClick={(e) => { e.stopPropagation(); navigate(d.ownerType === 'patient' ? `/patients/${d.ownerId}` : `/caregivers/${d.ownerId}`); }}>{ownerName(d)}</button>
                    {d.expiresOn ? ` · expires ${fmtDate(d.expiresOn)}` : ''}
                  </p>
                </div>
                {d.link && (
                  <a href={d.link} target="_blank" rel="noreferrer" onClick={(e) => e.stopPropagation()} aria-label="Open file" className="h-8 w-8 rounded-full glass-lens flex items-center justify-center text-brand-600"><ExternalLink className="size-4" /></a>
                )}
                {left !== undefined && left < 0 ? <Badge tone="danger">Expired</Badge> : left !== undefined && left <= 30 ? <Badge tone="warning">In {left} days</Badge> : d.verified ? <Badge tone="success">Verified</Badge> : <Badge>Not verified</Badge>}
              </ListRow>
            );
          })
        )}
      </GroupedList>
      <DocumentFormDrawer open={!!open} onClose={() => setOpen(null)} doc={open?.d} />
    </PageShell>
  );
}
