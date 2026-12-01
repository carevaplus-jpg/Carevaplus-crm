import { useState } from 'react';
import { ArrowDown, ArrowUp, Check, RotateCcw } from 'lucide-react';
import { useStore } from '@/store';
import { useCurrentProfile } from '@/store/selectors';
import { useModules, useSettings, useTerms } from '@/store/homecare';
import { MAX_QUICK_ACTIONS, usePrefs, type Density, type HomeSection, type MotionLevel, type QuickAction } from '@/store/prefs';
import { ACCENT_SWATCHES } from '@/industry/packs';
import { Button, Drawer, Input, Switch, cn } from '@/ui';
import { AccentPicker } from './workspace/CompanyMark';
import { homeSectionLabel, quickActionDefs } from './homecare/quickActions';

/** An iOS-style segmented control whose thumb glides to the chosen option. */
function Segmented<T extends string>({ value, options, onChange, label }: { value: T; options: { value: T; label: string }[]; onChange: (v: T) => void; label: string }) {
  const at = Math.max(0, options.findIndex((o) => o.value === value));
  return (
    <div role="radiogroup" aria-label={label} className="relative grid rounded-xl bg-black/[0.05] p-1" style={{ gridTemplateColumns: `repeat(${options.length}, minmax(0, 1fr))` }}>
      <span
        aria-hidden
        className="absolute top-1 bottom-1 left-1 rounded-[10px] bg-white shadow-[0_1px_3px_rgba(15,22,38,0.16)] transition-transform duration-300 ease-[cubic-bezier(.34,1.3,.64,1)]"
        style={{ width: `calc((100% - 8px) / ${options.length})`, transform: `translateX(${at * 100}%)` }}
      />
      {options.map((o) => (
        <button
          key={o.value}
          type="button"
          role="radio"
          aria-checked={o.value === value}
          onClick={() => onChange(o.value)}
          className={cn('relative z-[1] h-8 text-[13px] font-semibold transition-colors', o.value === value ? 'text-ink-900' : 'text-ink-500')}
        >
          {o.label}
        </button>
      ))}
    </div>
  );
}

function Group({ title, hint, children }: { title: string; hint?: string; children: React.ReactNode }) {
  return (
    <section className="mb-7">
      <p className="text-[13px] font-semibold text-ink-900">{title}</p>
      {hint && <p className="text-xs text-ink-500 mt-0.5 mb-3">{hint}</p>}
      {!hint && <div className="h-3" />}
      {children}
    </section>
  );
}

function ToggleRow({ label, hint, checked, onChange }: { label: string; hint: string; checked: boolean; onChange: (v: boolean) => void }) {
  return (
    <div className="flex items-center justify-between gap-4 py-2">
      <div className="min-w-0">
        <p className="text-sm font-medium text-ink-800">{label}</p>
        <p className="text-xs text-ink-500">{hint}</p>
      </div>
      <Switch checked={checked} onChange={onChange} label={label} />
    </div>
  );
}

/**
 * "Make it yours": how the home screen greets you, which shortcuts sit under
 * the greeting, which cards show and in what order, and how much motion the
 * app uses. Saved on this device only; nothing here changes anyone's data.
 */
export function PersonalizeDrawer({ open, onClose }: { open: boolean; onClose: () => void }) {
  const t = useTerms();
  const modules = useModules();
  const settings = useSettings();
  const profile = useCurrentProfile();
  const updateSettings = useStore((s) => s.updateSettings);
  const notify = useStore((s) => s.notify);
  const p = usePrefs();
  const [moved, setMoved] = useState<HomeSection | null>(null);

  const defs = quickActionDefs(t).filter((d) => modules[d.module]);
  const isAdmin = profile?.role === 'admin';

  const toggleAction = (k: QuickAction) => {
    if (p.quickActions.includes(k)) p.setQuickActions(p.quickActions.filter((x) => x !== k));
    else if (p.quickActions.length < MAX_QUICK_ACTIONS) p.setQuickActions([...p.quickActions, k]);
    else notify({ kind: 'info', title: `Up to ${MAX_QUICK_ACTIONS} shortcuts`, subtitle: 'Turn one off to add another.' });
  };

  const move = (s: HomeSection, dir: -1 | 1) => {
    const order = [...p.sectionOrder];
    const i = order.indexOf(s);
    const j = i + dir;
    if (j < 0 || j >= order.length) return;
    [order[i], order[j]] = [order[j], order[i]];
    p.setSectionOrder(order);
    setMoved(s);
  };

  const reset = () => {
    p.resetHome();
    notify({ kind: 'success', title: 'Home screen reset' });
  };

  return (
    <Drawer
      open={open}
      onClose={onClose}
      title="Personalize"
      subtitle="Saved on this phone. Your data stays the same."
      width={460}
      footer={
        <>
          <Button variant="ghost" icon={<RotateCcw className="size-4" />} onClick={reset}>Reset</Button>
          <Button variant="primary" onClick={onClose}>Done</Button>
        </>
      }
    >
      <Group title="What should I call you?" hint="Used in the greeting on your home screen.">
        <Input value={p.nickname} onChange={(e) => p.setNickname(e.target.value)} placeholder={profile?.name?.split(' ')[0] || 'Your name'} aria-label="Name for the greeting" />
      </Group>

      <Group title="Shortcuts" hint={`Pick up to ${MAX_QUICK_ACTIONS}. They sit under the greeting, in the order you pick them.`}>
        <div className="flex flex-wrap gap-2">
          {defs.map((d) => {
            const on = p.quickActions.includes(d.key);
            const Icon = d.icon;
            return (
              <button
                key={d.key}
                type="button"
                aria-pressed={on}
                onClick={() => toggleAction(d.key)}
                className={cn(
                  'chip inline-flex items-center gap-2 h-9 pl-1.5 pr-3 rounded-full text-[13px] font-medium ring-1',
                  on ? 'bg-brand-50 ring-brand-300 text-brand-800' : 'bg-white/80 ring-black/[0.06] text-ink-600',
                )}
              >
                <span className={cn('chip__icon h-6 w-6 rounded-full flex items-center justify-center', d.tone)}>
                  {on ? <Check key="on" className="size-3.5 pop-in" strokeWidth={2.6} /> : <Icon className="size-3.5" strokeWidth={2.2} />}
                </span>
                {d.label}
              </button>
            );
          })}
        </div>
      </Group>

      <Group title="Home cards" hint="Show the ones you use and move them into your order.">
        <div className="rounded-2xl bg-white/70 ring-1 ring-black/[0.05] divide-y divide-black/[0.05]">
          {p.sectionOrder.map((s, i) => {
            const hidden = p.hiddenSections.includes(s);
            return (
              <div key={s} onAnimationEnd={() => setMoved(null)} className={cn('flex items-center gap-2 pl-3.5 pr-2 py-2 rounded-2xl', moved === s && 'reorder-flash')}>
                <span className={cn('flex-1 text-sm font-medium transition-colors', hidden ? 'text-ink-400' : 'text-ink-800')}>{homeSectionLabel(s, t)}</span>
                <button type="button" aria-label="Move up" disabled={i === 0} onClick={() => move(s, -1)} className="h-8 w-8 rounded-full flex items-center justify-center text-ink-500 hover:bg-black/[0.05] disabled:opacity-25 press-scale">
                  <ArrowUp className="size-4" />
                </button>
                <button type="button" aria-label="Move down" disabled={i === p.sectionOrder.length - 1} onClick={() => move(s, 1)} className="h-8 w-8 rounded-full flex items-center justify-center text-ink-500 hover:bg-black/[0.05] disabled:opacity-25 press-scale">
                  <ArrowDown className="size-4" />
                </button>
                <Switch checked={!hidden} onChange={(v) => p.setSectionHidden(s, !v)} label={`Show ${homeSectionLabel(s, t)}`} />
              </div>
            );
          })}
        </div>
      </Group>

      <Group title="Home screen">
        <ToggleRow label="Today's brief" hint="One line under the greeting that sums up your day." checked={p.showBrief} onChange={p.setShowBrief} />
        <div className="flex items-center justify-between gap-4 py-2">
          <div>
            <p className="text-sm font-medium text-ink-800">Layout</p>
            <p className="text-xs text-ink-500">Compact fits more on a small phone.</p>
          </div>
          <div className="w-48">
            <Segmented<Density> label="Layout" value={p.density} onChange={p.setDensity} options={[{ value: 'comfortable', label: 'Roomy' }, { value: 'compact', label: 'Compact' }]} />
          </div>
        </div>
      </Group>

      <Group title="Motion">
        <div className="flex items-center justify-between gap-4 py-2">
          <div>
            <p className="text-sm font-medium text-ink-800">Animations</p>
            <p className="text-xs text-ink-500">Calm keeps only gentle fades.</p>
          </div>
          <div className="w-48">
            <Segmented<MotionLevel> label="Animations" value={p.motion} onChange={p.setMotion} options={[{ value: 'full', label: 'Full' }, { value: 'calm', label: 'Calm' }]} />
          </div>
        </div>
        <ToggleRow label="Opening heartbeat" hint="Plays when you open the app." checked={p.openingAnimation} onChange={p.setOpeningAnimation} />
      </Group>

      <Group title="Company colour" hint={isAdmin ? 'Changes the colour for everyone in this company.' : 'Only an admin can change the company colour.'}>
        <div className={cn(!isAdmin && 'opacity-50 pointer-events-none')}>
          <AccentPicker value={settings.brand.accent} onChange={(hex) => isAdmin && updateSettings({ brand: { ...settings.brand, accent: hex } })} swatches={ACCENT_SWATCHES} />
        </div>
      </Group>
    </Drawer>
  );
}
