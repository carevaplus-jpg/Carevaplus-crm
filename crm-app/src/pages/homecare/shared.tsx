import type { ReactNode } from 'react';
import { MessageCircle, Phone } from 'lucide-react';
import { waNumber } from './util';
import { cn } from '@/ui';

/** Round call and WhatsApp buttons, like the iOS contact card. */
export function ContactButtons({ phone, size = 'md' }: { phone?: string; size?: 'sm' | 'md' }) {
  if (!phone) return null;
  const dim = size === 'sm' ? 'h-8 w-8' : 'h-10 w-10';
  return (
    <div className="flex items-center gap-2">
      <a href={`tel:${phone.replace(/\s+/g, '')}`} onClick={(e) => e.stopPropagation()} aria-label={`Call ${phone}`} className={cn(dim, 'rounded-full glass-lens flex items-center justify-center text-brand-600 press-scale')}>
        <Phone className="size-4" strokeWidth={2.2} />
      </a>
      <a href={`https://wa.me/${waNumber(phone)}`} target="_blank" rel="noreferrer" onClick={(e) => e.stopPropagation()} aria-label={`WhatsApp ${phone}`} className={cn(dim, 'rounded-full glass-lens flex items-center justify-center text-success-600 press-scale')}>
        <MessageCircle className="size-4" strokeWidth={2.2} />
      </a>
    </div>
  );
}

/** An iOS inset grouped list. */
export function GroupedList({ children, className }: { children: ReactNode; className?: string }) {
  return <div className={cn('ios-list rounded-[var(--radius-xl)] bg-white/80 backdrop-blur-xl ring-1 ring-black/[0.05] shadow-card overflow-hidden', className)}>{children}</div>;
}

export function ListRow({ children, onClick, className }: { children: ReactNode; onClick?: () => void; className?: string }) {
  const Tag = onClick ? 'button' : 'div';
  return (
    <Tag onClick={onClick} className={cn('w-full text-left flex items-center gap-3 px-4 py-3 transition-colors', onClick && 'hover:bg-white active:bg-black/[0.03]', className)}>
      {children}
    </Tag>
  );
}

export function InfoGrid({ items }: { items: { label: string; value?: ReactNode }[] }) {
  const shown = items.filter((i) => i.value !== undefined && i.value !== null && i.value !== '');
  if (shown.length === 0) return <p className="text-sm text-ink-400">Nothing added yet.</p>;
  return (
    <dl className="grid grid-cols-1 sm:grid-cols-2 gap-x-6 gap-y-3">
      {shown.map((i) => (
        <div key={i.label} className="min-w-0">
          <dt className="text-[11px] font-semibold uppercase tracking-wide text-ink-400">{i.label}</dt>
          <dd className="text-sm text-ink-800 mt-0.5 break-words whitespace-pre-wrap">{i.value}</dd>
        </div>
      ))}
    </dl>
  );
}

/** A compact stat tile used on detail pages. */
export function Stat({ label, value, tone = 'ink' }: { label: string; value: ReactNode; tone?: 'ink' | 'brand' | 'success' | 'warning' | 'danger' }) {
  const color = { ink: 'text-ink-900', brand: 'text-brand-700', success: 'text-success-600', warning: 'text-warning-600', danger: 'text-danger-600' }[tone];
  return (
    <div className="rounded-2xl bg-white/70 ring-1 ring-black/[0.05] px-4 py-3 min-w-0">
      <p className="text-[11px] font-semibold uppercase tracking-wide text-ink-400 truncate">{label}</p>
      <p className={cn('font-display text-xl font-bold tabular-nums mt-0.5 truncate', color)}>{value}</p>
    </div>
  );
}

/** Tappable chips for picking several values from a list (services, languages). */
export function ChipPicker({ options, value, onChange, label }: { options: string[]; value: string[]; onChange: (v: string[]) => void; label?: string }) {
  const toggle = (o: string) => onChange(value.includes(o) ? value.filter((x) => x !== o) : [...value, o]);
  const extras = value.filter((v) => !options.includes(v));
  return (
    <div>
      {label && <p className="block text-xs font-medium text-ink-600 mb-1.5">{label}</p>}
      <div className="flex flex-wrap gap-1.5">
        {[...options, ...extras].map((o) => {
          const on = value.includes(o);
          return (
            <button
              key={o}
              type="button"
              aria-pressed={on}
              onClick={() => toggle(o)}
              className={cn('px-3 h-8 rounded-full text-[13px] font-medium transition-all press-scale', on ? 'bg-brand-600 text-white shadow-card' : 'bg-white ring-1 ring-inset ring-surface-300 text-ink-700 hover:bg-surface-50')}
            >
              {o}
            </button>
          );
        })}
      </div>
    </div>
  );
}

/** A text input with suggestions from a company pick-list. */
export function SuggestInput({ id, label, value, onChange, options, placeholder }: { id: string; label: string; value: string; onChange: (v: string) => void; options: string[]; placeholder?: string }) {
  return (
    <div>
      <label htmlFor={id} className="block text-xs font-medium text-ink-600 mb-1.5">{label}</label>
      <input
        id={id}
        list={`${id}-list`}
        value={value}
        onChange={(e) => onChange(e.target.value)}
        placeholder={placeholder}
        className="w-full rounded-lg bg-white ring-1 ring-inset ring-surface-300 text-ink-900 text-sm px-3 placeholder:text-ink-400 focus:ring-2 focus:ring-brand-400 outline-none"
        style={{ height: 38 }}
      />
      <datalist id={`${id}-list`}>
        {options.map((o) => (
          <option key={o} value={o} />
        ))}
      </datalist>
    </div>
  );
}

export function SectionTitle({ children }: { children: ReactNode }) {
  return <p className="text-[12px] font-semibold uppercase tracking-[0.06em] text-ink-400 pt-2">{children}</p>;
}
