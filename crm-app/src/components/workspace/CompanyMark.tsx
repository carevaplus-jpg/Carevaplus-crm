import { initials } from '@/lib/format';
import { cn } from '@/ui';
import type { Brand } from '@/types';
import { CAREVA_MARK, isCareva } from '@/lib/brandAssets';

/** The company's logo, or its initials on a glass tile in the brand colour. */
export function CompanyMark({ brand, name, size = 36, className }: { brand: Brand; name: string; size?: number; className?: string }) {
  if (brand.logoDataUrl) {
    return (
      <img
        src={brand.logoDataUrl}
        alt=""
        className={cn('shrink-0 rounded-[28%] object-cover bg-white ring-1 ring-black/5 shadow-sm', className)}
        style={{ width: size, height: size }}
      />
    );
  }
  if (isCareva(name)) {
    return (
      <img
        src={CAREVA_MARK}
        alt=""
        className={cn('shrink-0 rounded-[28%] object-contain bg-white ring-1 ring-black/5 shadow-sm', className)}
        style={{ width: size, height: size, padding: Math.round(size * 0.08) }}
      />
    );
  }
  return (
    <div
      className={cn('shrink-0 rounded-[28%] flex items-center justify-center font-display font-bold text-white shadow-sm relative overflow-hidden', className)}
      style={{ width: size, height: size, fontSize: size * 0.38, background: `linear-gradient(160deg, color-mix(in oklab, ${brand.accent} 70%, white), ${brand.accent})` }}
      aria-hidden
    >
      <span className="absolute inset-x-0 top-0 h-1/2 bg-gradient-to-b from-white/35 to-transparent" />
      <span className="relative">{initials(name)}</span>
    </div>
  );
}

export function AccentPicker({ value, onChange, swatches }: { value: string; onChange: (hex: string) => void; swatches: { name: string; hex: string }[] }) {
  const custom = !swatches.some((s) => s.hex.toLowerCase() === value.toLowerCase());
  return (
    <div className="flex flex-wrap items-center gap-2.5">
      {swatches.map((s) => {
        const on = s.hex.toLowerCase() === value.toLowerCase();
        return (
          <button
            key={s.hex}
            type="button"
            title={s.name}
            aria-label={s.name}
            aria-pressed={on}
            onClick={() => onChange(s.hex)}
            className={cn('h-8 w-8 rounded-full transition-transform press-scale ring-offset-2 ring-offset-white/80', on ? 'ring-2 ring-ink-900/70 scale-110' : 'hover:scale-105')}
            style={{ background: `linear-gradient(160deg, color-mix(in oklab, ${s.hex} 70%, white), ${s.hex})` }}
          />
        );
      })}
      <label
        title="Custom colour"
        className={cn('relative h-8 w-8 rounded-full cursor-pointer ring-offset-2 ring-offset-white/80 overflow-hidden', custom && 'ring-2 ring-ink-900/70 scale-110')}
        style={{ background: 'conic-gradient(#f43f5e, #f59e0b, #22c55e, #06b6d4, #6366f1, #d946ef, #f43f5e)' }}
      >
        <input type="color" value={value} onChange={(e) => onChange(e.target.value)} className="absolute inset-0 opacity-0 cursor-pointer" aria-label="Custom colour" />
      </label>
    </div>
  );
}
