import { useEffect, useRef, useState, type ReactNode } from 'react';
import { createPortal } from 'react-dom';
import { cn } from './cn';

export interface MenuItem {
  label: string;
  icon?: ReactNode;
  onClick: () => void;
  danger?: boolean;
}

export function Menu({ trigger, items }: { trigger: ReactNode; items: MenuItem[] }) {
  const [open, setOpen] = useState(false);
  const [pos, setPos] = useState({ top: 0, left: 0 });
  const btnRef = useRef<HTMLDivElement>(null);
  const menuRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (!open) return;
    const close = (e: MouseEvent) => {
      const t = e.target as Node;
      if (btnRef.current?.contains(t) || menuRef.current?.contains(t)) return;
      setOpen(false);
    };
    document.addEventListener('mousedown', close);
    return () => document.removeEventListener('mousedown', close);
  }, [open]);

  const toggle = () => {
    if (!open && btnRef.current) {
      const r = btnRef.current.getBoundingClientRect();
      setPos({ top: Math.min(r.bottom + 6, window.innerHeight - 8 - 44 * items.length), left: Math.min(Math.max(8, r.right - 208), window.innerWidth - 216) });
    }
    setOpen((v) => !v);
  };

  return (
    <div ref={btnRef} className="inline-block">
      <div onClick={toggle}>{trigger}</div>
      {open &&
        createPortal(
          <div ref={menuRef} className="glass-panel glass-sheen fixed z-[70] w-52 rounded-2xl p-1.5 animate-[menuIn_.16s_var(--ease-spring)]" style={{ top: pos.top, left: pos.left }}>
            {items.map((item) => (
              <button
                key={item.label}
                onClick={() => {
                  setOpen(false);
                  item.onClick();
                }}
                className={cn('w-full flex items-center gap-2.5 px-3 py-2 rounded-xl text-sm text-left transition-colors hover:bg-white/70', item.danger ? 'text-danger-600' : 'text-ink-700')}
              >
                {item.icon}
                {item.label}
              </button>
            ))}
            <style>{`@keyframes menuIn { from { opacity: 0; transform: translateY(-4px) scale(.98) } to { opacity: 1; transform: translateY(0) scale(1) } }`}</style>
          </div>,
          document.body,
        )}
    </div>
  );
}
