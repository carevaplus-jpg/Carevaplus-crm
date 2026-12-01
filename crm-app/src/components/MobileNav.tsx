import { useMemo } from 'react';
import { createPortal } from 'react-dom';
import { NavLink, useLocation } from 'react-router-dom';
import { LayoutGrid, Settings } from 'lucide-react';
import { cn } from '@/ui';
import { haptic } from '@/lib/native';
import { useModules, useTerms } from '@/store/homecare';
import { buildNav, dockItems } from './nav';
import { useNavBadges } from './navBadges';
import { WorkspaceSwitcher } from './workspace/WorkspaceSwitcher';

/** iOS 26 floating tab bar for phones: four tabs and "More". */
export function BottomDock({ onMore }: { onMore: () => void }) {
  const modules = useModules();
  const terms = useTerms();
  const groups = useMemo(() => buildNav(modules, terms), [modules, terms]);
  const tabs = dockItems(groups);
  const badges = useNavBadges();
  const { pathname } = useLocation();
  const activeTab = tabs.findIndex((t) => (t.end ? pathname === t.to : pathname.startsWith(t.to)));
  const inTabs = activeTab >= 0;
  const at = inTabs ? activeTab : tabs.length;

  return (
    <nav aria-label="Tabs" className="lg:hidden fixed inset-x-0 bottom-0 z-40 px-3 pb-[max(10px,env(safe-area-inset-bottom))] pointer-events-none">
      <div className="glass-dock pointer-events-auto relative mx-auto max-w-md rounded-full flex items-stretch p-1.5">
        {/* One glass lens that glides to the selected tab, with a little liquid squish. */}
        <div className="dock-lens" style={{ ['--tabs' as string]: tabs.length + 1, ['--at' as string]: at }} aria-hidden>
          <span key={at} className="glass-lens" />
        </div>
        {tabs.map((t) => (
          <NavLink
            key={t.to}
            to={t.to}
            end={t.end}
            onClick={() => haptic()}
            className={({ isActive }) => cn('relative flex-1 flex flex-col items-center justify-center gap-0.5 rounded-full h-[54px] text-[10px] font-semibold transition-colors duration-300', isActive ? 'text-brand-600' : 'text-ink-500')}
          >
            {({ isActive }) => (
              <>
                <t.icon className={cn('size-[21px]', isActive && 'tab-pop')} strokeWidth={isActive ? 2.3 : 2} />
                <span className="truncate max-w-[72px]">{t.label}</span>
                {badges[t.to] > 0 && <span className="absolute top-1.5 right-[calc(50%-20px)] h-2 w-2 rounded-full bg-danger-500 ring-2 ring-white" />}
              </>
            )}
          </NavLink>
        ))}
        <button
          onClick={() => {
            haptic();
            onMore();
          }}
          className={cn('relative flex-1 flex flex-col items-center justify-center gap-0.5 rounded-full h-[54px] text-[10px] font-semibold transition-colors duration-300', !inTabs ? 'text-brand-600' : 'text-ink-500')}
        >
          <LayoutGrid className={cn('size-[21px]', !inTabs && 'tab-pop')} strokeWidth={!inTabs ? 2.3 : 2} />
          More
        </button>
      </div>
    </nav>
  );
}

/** The "More" sheet on phones: every section as an iOS app grid, plus the company switcher. */
export function MobileNav({ open, onClose }: { open: boolean; onClose: () => void }) {
  const modules = useModules();
  const terms = useTerms();
  const groups = useMemo(() => buildNav(modules, terms), [modules, terms]);
  if (!open) return null;
  return createPortal(
    <div className="fixed inset-0 z-[65] lg:hidden flex items-end">
      <div className="absolute inset-0 bg-navy-950/30 backdrop-blur-[4px] animate-[fadeIn_.18s_ease-out]" onClick={onClose} />
      <div className="glass-chrome relative w-full max-h-[86vh] overflow-y-auto rounded-t-[var(--radius-3xl)] px-4 pt-2 pb-[max(20px,env(safe-area-inset-bottom))] animate-[sheetUp_.32s_var(--ease-spring)]">
        <div className="mx-auto h-1.5 w-10 rounded-full bg-ink-300/60 mb-3" aria-hidden />
        <div className="glass-lens rounded-3xl p-1 mb-4">
          <WorkspaceSwitcher />
        </div>
        {groups.map((g) => (
          <div key={g.label || 'top'} className="mb-4">
            {g.label && <p className="px-1 pb-2 text-[12px] font-semibold uppercase tracking-[0.06em] text-ink-400">{g.label}</p>}
            <div className="grid grid-cols-4 gap-3 stagger" style={{ ['--stagger-step' as string]: '22ms', ['--stagger-base' as string]: '40ms' }}>
              {g.items.map((item) => (
                <NavLink
                  key={item.to}
                  to={item.to}
                  end={item.end}
                  onClick={() => {
                    haptic();
                    onClose();
                  }}
                  className="flex flex-col items-center gap-1.5 text-center"
                >
                  {({ isActive }) => (
                    <>
                      <span className={cn('h-14 w-14 rounded-[18px] flex items-center justify-center transition-transform active:scale-95', isActive ? 'bg-brand-600 text-white shadow-float' : 'glass-lens text-brand-600')}>
                        <item.icon className="size-6" strokeWidth={1.9} />
                      </span>
                      <span className="text-[11px] font-medium text-ink-700 leading-tight line-clamp-2">{item.label}</span>
                    </>
                  )}
                </NavLink>
              ))}
              {g === groups[groups.length - 1] && (
                <NavLink to="/settings" onClick={onClose} className="flex flex-col items-center gap-1.5 text-center">
                  <span className="h-14 w-14 rounded-[18px] flex items-center justify-center glass-lens text-ink-600">
                    <Settings className="size-6" strokeWidth={1.9} />
                  </span>
                  <span className="text-[11px] font-medium text-ink-700">Settings</span>
                </NavLink>
              )}
            </div>
          </div>
        ))}
      </div>
      <style>{`@keyframes sheetUp { from { transform: translateY(60px); opacity: 0 } to { transform: translateY(0); opacity: 1 } }`}</style>
    </div>,
    document.body,
  );
}
