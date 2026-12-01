import { useMemo } from 'react';
import { NavLink } from 'react-router-dom';
import { Settings } from 'lucide-react';
import { cn } from '@/ui';
import { useModules, useTerms } from '@/store/homecare';
import { buildNav } from './nav';
import { WorkspaceSwitcher } from './workspace/WorkspaceSwitcher';
import { useNavBadges } from './navBadges';


/** iPadOS 26-style sidebar: a floating Liquid Glass panel with grouped sections. */
export function Sidebar() {
  const modules = useModules();
  const terms = useTerms();
  const groups = useMemo(() => buildNav(modules, terms), [modules, terms]);
  const badges = useNavBadges();

  return (
    <aside className="relative z-20 hidden lg:flex w-[264px] shrink-0 flex-col h-screen sticky top-0 p-3 safe-top safe-bottom safe-x">
      <div className="glass-chrome flex flex-col h-full rounded-[var(--radius-3xl)] overflow-hidden">
        <div className="p-2.5 shrink-0">
          <WorkspaceSwitcher />
        </div>

        <nav className="flex-1 overflow-y-auto no-scrollbar px-2.5 pb-2" aria-label="Main">
          {groups.map((g) => (
            <div key={g.label || 'top'} className="mb-2">
              {g.label && <p className="px-3 pt-2.5 pb-1 text-[11px] font-semibold uppercase tracking-[0.06em] text-ink-400">{g.label}</p>}
              <div className="space-y-0.5">
                {g.items.map((item) => (
                  <NavLink
                    key={item.to}
                    to={item.to}
                    end={item.end}
                    className={({ isActive }) =>
                      cn(
                        'group flex items-center gap-3 px-3 rounded-[14px] text-[14px] font-medium transition-all duration-200',
                        isActive ? 'glass-lens text-brand-700' : 'text-ink-700 hover:bg-white/55',
                      )
                    }
                    style={{ height: 38 }}
                  >
                    {({ isActive }) => (
                      <>
                        <item.icon className={cn('size-[18px] shrink-0', isActive ? 'text-brand-600' : 'text-ink-500 group-hover:text-ink-700')} strokeWidth={isActive ? 2.3 : 1.9} />
                        <span className="flex-1 truncate">{item.label}</span>
                        {badges[item.to] > 0 && (
                          <span className="text-[11px] font-semibold bg-brand-600 text-white rounded-full min-w-[20px] h-[20px] flex items-center justify-center px-1.5">{badges[item.to]}</span>
                        )}
                      </>
                    )}
                  </NavLink>
                ))}
              </div>
            </div>
          ))}
        </nav>

        <div className="p-2.5 border-t border-black/5">
          <NavLink
            to="/settings"
            className={({ isActive }) => cn('flex items-center gap-3 px-3 rounded-[14px] text-[14px] font-medium transition-all', isActive ? 'glass-lens text-brand-700' : 'text-ink-700 hover:bg-white/55')}
            style={{ height: 38 }}
          >
            <Settings className="size-[18px] text-ink-500" strokeWidth={1.9} />
            Settings
          </NavLink>
        </div>
      </div>
    </aside>
  );
}
