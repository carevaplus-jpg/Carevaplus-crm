import { useEffect, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { Check, ChevronsUpDown, Plus } from 'lucide-react';
import { useStore } from '@/store';
import { PACKS } from '@/industry/packs';
import { haptic } from '@/lib/native';
import { cn } from '@/ui';
import { CompanyMark } from './CompanyMark';
import { AddCompanyModal } from './AddCompanyModal';

/** The company switcher: tap the company at the top of the sidebar to change or add one. */
export function WorkspaceSwitcher({ compact = false }: { compact?: boolean }) {
  const orgId = useStore((s) => s.orgId);
  const orgName = useStore((s) => s.orgName);
  const settings = useStore((s) => s.settings);
  const others = useStore((s) => s.otherWorkspaces);
  const switchWorkspace = useStore((s) => s.switchWorkspace);
  const [open, setOpen] = useState(false);
  const [adding, setAdding] = useState(false);
  const [pos, setPos] = useState({ top: 0, left: 0, width: 240 });
  const btnRef = useRef<HTMLButtonElement>(null);
  const popRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (!open) return;
    const close = (e: MouseEvent) => {
      const t = e.target as Node;
      if (btnRef.current?.contains(t) || popRef.current?.contains(t)) return;
      setOpen(false);
    };
    const esc = (e: KeyboardEvent) => e.key === 'Escape' && setOpen(false);
    document.addEventListener('mousedown', close);
    document.addEventListener('keydown', esc);
    return () => {
      document.removeEventListener('mousedown', close);
      document.removeEventListener('keydown', esc);
    };
  }, [open]);

  const toggle = () => {
    haptic();
    if (!open && btnRef.current) {
      const r = btnRef.current.getBoundingClientRect();
      const width = Math.max(260, r.width);
      setPos({ top: r.bottom + 8, left: Math.min(r.left, window.innerWidth - width - 8), width });
    }
    setOpen((v) => !v);
  };

  const list = [{ orgId, orgName, settings, current: true }, ...Object.values(others).map((w) => ({ orgId: w.orgId, orgName: w.orgName, settings: w.settings, current: false }))];

  return (
    <>
      <button
        ref={btnRef}
        onClick={toggle}
        aria-haspopup="menu"
        aria-expanded={open}
        className={cn('w-full flex items-center gap-2.5 rounded-2xl text-left transition-colors press-scale', compact ? 'p-1' : 'p-2 hover:bg-white/60')}
      >
        <CompanyMark brand={settings.brand} name={orgName} size={compact ? 32 : 38} />
        {!compact && (
          <span className="flex-1 min-w-0 leading-tight">
            <span className="block font-display font-semibold text-[15px] text-ink-900 truncate tracking-[-0.01em]">{orgName}</span>
            <span className="block text-[11px] text-ink-500 truncate">{settings.brand.tagline || PACKS[settings.industry].label}</span>
          </span>
        )}
        {!compact && <ChevronsUpDown className="size-4 text-ink-400 shrink-0" />}
      </button>

      {open &&
        createPortal(
          <div ref={popRef} role="menu" className="glass-chrome fixed z-[75] rounded-[22px] p-1.5 animate-[pop_.2s_var(--ease-spring)]" style={{ top: pos.top, left: pos.left, width: pos.width }}>
            <p className="px-3 pt-1.5 pb-1 text-[11px] font-semibold uppercase tracking-wide text-ink-400">Companies</p>
            {list.map((w) => (
              <button
                key={w.orgId}
                role="menuitemradio"
                aria-checked={w.current}
                onClick={() => {
                  haptic();
                  setOpen(false);
                  if (!w.current) switchWorkspace(w.orgId);
                }}
                className="w-full flex items-center gap-2.5 p-2 rounded-2xl text-left hover:bg-white/70 transition-colors"
              >
                <CompanyMark brand={w.settings.brand} name={w.orgName} size={30} />
                <span className="flex-1 min-w-0 leading-tight">
                  <span className="block text-sm font-medium text-ink-900 truncate">{w.orgName}</span>
                  <span className="block text-[11px] text-ink-500 truncate">{PACKS[w.settings.industry]?.label}</span>
                </span>
                {w.current && <Check className="size-4 text-brand-600" strokeWidth={2.6} />}
              </button>
            ))}
            <div className="h-px bg-black/5 my-1 mx-2" />
            <button
              onClick={() => {
                setOpen(false);
                setAdding(true);
              }}
              className="w-full flex items-center gap-2.5 p-2 rounded-2xl text-left hover:bg-white/70 transition-colors text-sm font-medium text-brand-700"
            >
              <span className="h-[30px] w-[30px] rounded-[28%] bg-brand-50 ring-1 ring-brand-200 flex items-center justify-center">
                <Plus className="size-4" />
              </span>
              Add a company
            </button>
          </div>,
          document.body,
        )}
      <AddCompanyModal open={adding} onClose={() => setAdding(false)} />
    </>
  );
}
