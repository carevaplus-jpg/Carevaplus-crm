import { useState } from 'react';
import { Check } from 'lucide-react';
import { useStore } from '@/store';
import { useCurrentProfile } from '@/store/selectors';
import { ACCENT_SWATCHES, PACK_LIST, PACKS } from '@/industry/packs';
import type { IndustryId } from '@/types';
import { Button, Input, Modal, cn } from '@/ui';
import { AccentPicker } from './CompanyMark';

/** Adds another company to this device. The whole app re-shapes to its industry and colour. */
export function AddCompanyModal({ open, onClose }: { open: boolean; onClose: () => void }) {
  const addWorkspace = useStore((s) => s.addWorkspace);
  const notify = useStore((s) => s.notify);
  const me = useCurrentProfile();
  const [name, setName] = useState('');
  const [industry, setIndustry] = useState<IndustryId>('beauty_retail');
  const [accent, setAccent] = useState(PACKS.beauty_retail.accent);

  const pick = (id: IndustryId) => {
    setIndustry(id);
    setAccent(PACKS[id].accent);
  };

  const create = () => {
    if (!name.trim()) return;
    addWorkspace({ companyName: name.trim(), industry, accent, ownerName: me?.name ?? 'Owner', ownerEmail: me?.email ?? '', ownerTitle: me?.title ?? '' });
    notify({ kind: 'success', title: `${name.trim()} is ready`, subtitle: `Switched to ${PACKS[industry].label.toLowerCase()}` });
    setName('');
    onClose();
  };

  return (
    <Modal
      open={open}
      onClose={onClose}
      title="Add a company"
      width={520}
      footer={
        <>
          <Button onClick={onClose}>Cancel</Button>
          <Button variant="primary" onClick={create} disabled={!name.trim()}>Create and switch</Button>
        </>
      }
    >
      <div className="space-y-5">
        <Input label="Company name" required value={name} onChange={(e) => setName(e.target.value)} placeholder="e.g. Auravelle Cosmetics" autoFocus />
        <div>
          <p className="text-xs font-medium text-ink-600 mb-2">What does it do?</p>
          <div className="space-y-2">
            {PACK_LIST.map((p) => (
              <button
                key={p.id}
                type="button"
                onClick={() => pick(p.id)}
                className={cn('w-full text-left flex items-start gap-3 p-3 rounded-2xl ring-1 transition-all press-scale', industry === p.id ? 'bg-white ring-brand-400 shadow-card' : 'bg-white/50 ring-black/5 hover:bg-white/80')}
              >
                <span className="h-5 w-5 mt-0.5 shrink-0 rounded-full flex items-center justify-center" style={{ background: industry === p.id ? p.accent : 'transparent', boxShadow: industry === p.id ? 'none' : 'inset 0 0 0 1.5px rgba(60,60,67,.3)' }}>
                  {industry === p.id && <Check className="size-3 text-white" strokeWidth={3} />}
                </span>
                <span>
                  <span className="block text-sm font-semibold text-ink-900">{p.label}</span>
                  <span className="block text-xs text-ink-500 mt-0.5">{p.description}</span>
                </span>
              </button>
            ))}
          </div>
        </div>
        <div>
          <p className="text-xs font-medium text-ink-600 mb-2">Brand colour</p>
          <AccentPicker value={accent} onChange={setAccent} swatches={ACCENT_SWATCHES} />
        </div>
        <p className="text-xs text-ink-500">Each company keeps its own records, words and colours. Switch between them from the top of the sidebar.</p>
      </div>
    </Modal>
  );
}
