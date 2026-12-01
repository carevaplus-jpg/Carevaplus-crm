import type { ReactNode } from 'react';

export function PageHeader({ title, subtitle, action }: { title: ReactNode; subtitle?: ReactNode; action?: ReactNode }) {
  return (
    <div className="flex flex-wrap items-end justify-between gap-x-4 gap-y-3 mb-5 sm:mb-6">
      <div className="min-w-0">
        <h1 className="large-title text-[28px] sm:text-[32px] leading-tight text-ink-900">{title}</h1>
        {subtitle && <p className="text-[15px] text-ink-500 mt-0.5">{subtitle}</p>}
      </div>
      {action && <div className="flex flex-wrap items-center gap-2">{action}</div>}
    </div>
  );
}

export function PageShell({ children }: { children: ReactNode }) {
  return <div className="max-w-[1400px] mx-auto px-4 sm:px-6 pt-4 sm:pt-6 pb-6 animate-[riseIn_.35s_var(--ease-spring)]">{children}</div>;
}

/** iOS segmented control. */
export function Segmented<T extends string>({ value, options, onChange, className }: { value: T; options: { value: T; label: ReactNode; count?: number }[]; onChange: (v: T) => void; className?: string }) {
  return (
    <div role="tablist" className={`inline-flex items-center p-1 rounded-full bg-black/[0.06] overflow-x-auto no-scrollbar max-w-full ${className ?? ''}`}>
      {options.map((o) => {
        const on = o.value === value;
        return (
          <button
            key={o.value}
            role="tab"
            aria-selected={on}
            onClick={() => onChange(o.value)}
            className={`shrink-0 px-3.5 h-8 rounded-full text-[13px] font-semibold whitespace-nowrap transition-all ${on ? 'bg-white text-ink-900 shadow-[0_2px_8px_-2px_rgba(15,22,38,.18),0_0_0_.5px_rgba(15,22,38,.06)]' : 'text-ink-500 hover:text-ink-800'}`}
          >
            {o.label}
            {o.count !== undefined && <span className={`ml-1.5 text-[11px] ${on ? 'text-brand-600' : 'text-ink-400'}`}>{o.count}</span>}
          </button>
        );
      })}
    </div>
  );
}

/** A search field shaped like the iOS search bar. */
export function SearchField({ value, onChange, placeholder }: { value: string; onChange: (v: string) => void; placeholder: string }) {
  return (
    <label className="flex items-center gap-2 h-10 px-3.5 rounded-full bg-black/[0.05] focus-within:bg-white focus-within:ring-2 focus-within:ring-brand-300 transition-all w-full sm:w-72">
      <svg viewBox="0 0 24 24" className="size-4 text-ink-400 shrink-0" fill="none" stroke="currentColor" strokeWidth={2.2} strokeLinecap="round" aria-hidden><circle cx="11" cy="11" r="7" /><path d="m20 20-3.5-3.5" /></svg>
      <input value={value} onChange={(e) => onChange(e.target.value)} placeholder={placeholder} aria-label={placeholder} className="flex-1 min-w-0 bg-transparent outline-none text-sm placeholder:text-ink-400" />
    </label>
  );
}
