import { useEffect, useState, type FormEvent } from 'react';
import { ArrowRight, Check, ShieldCheck } from 'lucide-react';
import { useStore } from '@/store';
import { ACCENT_SWATCHES, PACKS, PACK_LIST } from '@/industry/packs';
import { applyBrandTheme } from '@/lib/theme';
import type { IndustryId } from '@/types';
import { Button, Input, cn } from '@/ui';
import { AccentPicker } from '@/components/workspace/CompanyMark';
import { RestoreBackupButton } from '@/components/BackupButtons';

export function OnboardingPage() {
  const setupWorkspace = useStore((s) => s.setupWorkspace);
  const [ownerName, setOwnerName] = useState('');
  const [ownerTitle, setOwnerTitle] = useState('');
  const [ownerEmail, setOwnerEmail] = useState('');
  const [companyName, setCompanyName] = useState('');
  const [industry, setIndustry] = useState<IndustryId>('home_health');
  const [accent, setAccent] = useState(PACKS.home_health.accent);

  // Preview the colour live while choosing.
  useEffect(() => applyBrandTheme(accent), [accent]);

  const pick = (id: IndustryId) => {
    setIndustry(id);
    setAccent(PACKS[id].accent);
  };

  const ready = ownerName.trim() && companyName.trim();
  const submit = (e: FormEvent) => {
    e.preventDefault();
    if (!ready) return;
    setupWorkspace({ ownerName, ownerTitle, ownerEmail, companyName, industry, accent });
  };

  const pack = PACKS[industry];

  return (
    <div className="relative min-h-screen flex items-center justify-center px-4 py-10 safe-top safe-bottom">
      <div className="aurora-bg" aria-hidden="true"><i /></div>
      <form onSubmit={submit} className="glass-chrome relative z-10 w-full max-w-lg rounded-[var(--radius-3xl)] p-6 sm:p-8 animate-[pop_.4s_var(--ease-spring)]">
        <div className="h-14 w-14 rounded-[18px] bg-gradient-to-br from-brand-400 to-brand-700 flex items-center justify-center shadow-float text-white font-display text-2xl font-bold">
          {(companyName.trim()[0] ?? 'C').toUpperCase()}
        </div>
        <h1 className="large-title text-ink-900 mt-5">Welcome</h1>
        <p className="text-[15px] text-ink-500 mt-1">Set up your company. The app shapes itself around the kind of business you run.</p>

        <p className="text-xs font-semibold uppercase tracking-wide text-ink-400 mt-6 mb-2">Your business</p>
        <div className="grid grid-cols-1 sm:grid-cols-3 gap-2">
          {PACK_LIST.map((p) => {
            const on = p.id === industry;
            return (
              <button key={p.id} type="button" onClick={() => pick(p.id)} className={cn('text-left rounded-2xl p-3 ring-1 transition-all press-scale', on ? 'ring-2 ring-brand-500 bg-white' : 'ring-black/[0.06] bg-white/60 hover:bg-white')}>
                <div className="flex items-center justify-between">
                  <span className="h-3 w-3 rounded-full" style={{ background: p.accent }} />
                  {on && <Check className="size-4 text-brand-600" />}
                </div>
                <p className="text-sm font-semibold text-ink-900 mt-2">{p.label}</p>
              </button>
            );
          })}
        </div>
        <p className="text-xs text-ink-500 mt-2">{pack.description}</p>

        <div className="space-y-4 mt-5">
          <Input label="Company name" required value={companyName} onChange={(e) => setCompanyName(e.target.value)} placeholder={industry === 'home_health' ? 'e.g. CarevaPlus' : industry === 'beauty_retail' ? 'e.g. Auravelle Cosmetics' : 'e.g. Acme Pvt Ltd'} autoComplete="organization" />
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
            <Input label="Your name" required value={ownerName} onChange={(e) => setOwnerName(e.target.value)} autoComplete="name" />
            <Input label="Your role" value={ownerTitle} onChange={(e) => setOwnerTitle(e.target.value)} placeholder="e.g. Founder" autoComplete="organization-title" />
          </div>
          <Input label="Your email" type="email" value={ownerEmail} onChange={(e) => setOwnerEmail(e.target.value)} placeholder="you@company.com" autoComplete="email" />
          <div>
            <p className="text-xs font-medium text-ink-600 mb-1.5">Colour</p>
            <AccentPicker value={accent} onChange={setAccent} swatches={ACCENT_SWATCHES} />
          </div>
        </div>

        <Button type="submit" variant="primary" size="lg" className="w-full mt-6" disabled={!ready} iconRight={<ArrowRight className="size-4" />}>
          Create my company
        </Button>

        <div className="flex items-center gap-3 my-4 text-xs text-ink-400">
          <span className="h-px flex-1 bg-black/10" /> or <span className="h-px flex-1 bg-black/10" />
        </div>
        <RestoreBackupButton variant="secondary" className="w-full" />

        <p className="flex items-start gap-2 text-xs text-ink-500 mt-5">
          <ShieldCheck className="size-4 shrink-0 text-success-600" />
          Your data stays on this device. You can add more companies later, each with its own look and records.
        </p>
      </form>
    </div>
  );
}
