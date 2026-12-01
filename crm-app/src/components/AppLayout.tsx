import { useEffect, useState } from 'react';
import { Outlet, useLocation } from 'react-router-dom';
import { Sidebar } from './Sidebar';
import { Topbar } from './Topbar';
import { BottomDock, MobileNav } from './MobileNav';
import { CommandPalette } from './CommandPalette';
import { InstallPrompt } from './InstallPrompt';
import { useUi } from '@/store/ui';
import { usePrefs } from '@/store/prefs';
import { useTaskReminders } from '@/lib/notifications';

export function AppLayout() {
  const [commandOpen, setCommandOpen] = useState(false);
  const mobileNavOpen = useUi((s) => s.mobileNavOpen);
  const setMobileNavOpen = useUi((s) => s.setMobileNavOpen);
  const taskReminders = usePrefs((s) => s.taskReminders);
  const { pathname } = useLocation();
  useTaskReminders(taskReminders);

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === 'k') {
        e.preventDefault();
        setCommandOpen(true);
      }
    };
    document.addEventListener('keydown', onKey);
    return () => document.removeEventListener('keydown', onKey);
  }, []);

  // Each screen opens at the top, like a native app.
  useEffect(() => {
    window.scrollTo({ top: 0 });
  }, [pathname]);

  return (
    <div className="relative flex min-h-screen">
      <div className="aurora-bg" aria-hidden="true">
        <i />
      </div>
      <Sidebar />
      <MobileNav open={mobileNavOpen} onClose={() => setMobileNavOpen(false)} />
      <div className="relative z-10 flex-1 min-w-0 flex flex-col">
        <Topbar onOpenCommand={() => setCommandOpen(true)} />
        <main className="flex-1 min-w-0 pb-28 lg:pb-6">
          <div key={pathname} className="page-enter">
            <Outlet />
          </div>
        </main>
      </div>
      <BottomDock onMore={() => setMobileNavOpen(true)} />
      <CommandPalette open={commandOpen} onClose={() => setCommandOpen(false)} />
      <InstallPrompt />
    </div>
  );
}
