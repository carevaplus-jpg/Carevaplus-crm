import { useNavigate } from 'react-router-dom';
import { Search, Plus, Settings, UserPlus, Building2, KanbanSquare, CheckSquare, FileText, HeartPulse, Inbox, Stethoscope, ClipboardList, CalendarClock, Receipt, UserRoundPlus } from 'lucide-react';
import { useCurrentProfile } from '@/store/selectors';
import { useModules, useTerms } from '@/store/homecare';
import { useUi, type QuickAddKind } from '@/store/ui';
import { Avatar, Menu, type MenuItem } from '@/ui';
import { WorkspaceSwitcher } from './workspace/WorkspaceSwitcher';
import type { ModuleKey } from '@/types';

const CREATE_ROUTES: Record<QuickAddKind, string> = {
  contact: '/contacts',
  company: '/companies',
  deal: '/deals',
  task: '/tasks',
  quote: '/quotes',
  patient: '/patients',
  enquiry: '/enquiries',
  caregiver: '/caregivers',
  assignment: '/assignments',
  visit: '/schedule',
  invoice: '/invoices',
  applicant: '/hiring',
};

export function Topbar({ onOpenCommand }: { onOpenCommand: () => void }) {
  const profile = useCurrentProfile();
  const modules = useModules();
  const t = useTerms();
  const setRequestNew = useUi((s) => s.setRequestNew);
  const navigate = useNavigate();

  const quickAdd = (kind: QuickAddKind) => {
    navigate(CREATE_ROUTES[kind]);
    setRequestNew(kind);
  };

  const options: { module: ModuleKey; kind: QuickAddKind; label: string; icon: MenuItem['icon'] }[] = [
    { module: 'enquiries', kind: 'enquiry', label: t.enquiry, icon: <Inbox className="size-4" /> },
    { module: 'patients', kind: 'patient', label: t.client, icon: <HeartPulse className="size-4" /> },
    { module: 'schedule', kind: 'visit', label: t.visit, icon: <CalendarClock className="size-4" /> },
    { module: 'assignments', kind: 'assignment', label: t.assignment, icon: <ClipboardList className="size-4" /> },
    { module: 'caregivers', kind: 'caregiver', label: t.staff, icon: <Stethoscope className="size-4" /> },
    { module: 'hiring', kind: 'applicant', label: 'Applicant', icon: <UserRoundPlus className="size-4" /> },
    { module: 'contacts', kind: 'contact', label: t.contact, icon: <UserPlus className="size-4" /> },
    { module: 'companies', kind: 'company', label: t.company, icon: <Building2 className="size-4" /> },
    { module: 'deals', kind: 'deal', label: t.deal, icon: <KanbanSquare className="size-4" /> },
    { module: 'quotes', kind: 'quote', label: 'Quote', icon: <FileText className="size-4" /> },
    { module: 'invoices', kind: 'invoice', label: 'Invoice', icon: <Receipt className="size-4" /> },
    { module: 'tasks', kind: 'task', label: 'Task', icon: <CheckSquare className="size-4" /> },
  ];
  const items: MenuItem[] = options.filter((o) => modules[o.module]).map((o) => ({ label: o.label, icon: o.icon, onClick: () => quickAdd(o.kind) }));

  const searchHint = modules.patients ? `Search ${t.clients.toLowerCase()}, ${t.staffPlural.toLowerCase()}…` : 'Search contacts, deals…';

  return (
    <header className="safe-top safe-x sticky top-0 z-30 shrink-0 px-3 sm:px-4 lg:px-6 pt-2 lg:pt-3">
      <div className="glass-chrome rounded-full flex items-center gap-2 sm:gap-3 pl-1.5 pr-1.5 sm:pl-2" style={{ minHeight: 52 }}>
        <div className="lg:hidden shrink-0">
          <WorkspaceSwitcher compact />
        </div>

        <button
          onClick={onOpenCommand}
          className="flex flex-1 min-w-0 max-w-md items-center gap-2.5 px-3.5 rounded-full bg-black/[0.045] text-ink-500 text-sm hover:bg-black/[0.07] transition-colors press-scale"
          style={{ height: 38 }}
        >
          <Search className="size-4 shrink-0" />
          <span className="flex-1 min-w-0 text-left truncate">{searchHint}</span>
          <kbd className="hidden sm:inline-flex items-center gap-0.5 text-[10px] font-medium text-ink-400 bg-white/80 rounded-md px-1.5 py-0.5">⌘K</kbd>
        </button>

        <div className="hidden sm:block flex-1" />

        {items.length > 0 && (
          <Menu
            trigger={
              <button aria-label="Create" className="inline-flex shrink-0 items-center justify-center gap-1.5 h-[38px] w-[38px] sm:w-auto sm:px-4 rounded-full bg-brand-600 text-white text-sm font-semibold hover:bg-brand-700 transition-all shadow-float press-scale relative overflow-hidden before:absolute before:inset-x-0 before:top-0 before:h-1/2 before:bg-gradient-to-b before:from-white/30 before:to-transparent">
                <Plus className="size-[18px] relative" strokeWidth={2.4} /> <span className="hidden sm:inline relative">New</span>
              </button>
            }
            items={items}
          />
        )}

        {profile && (
          <Menu
            trigger={
              <button aria-label="Account menu" className="flex shrink-0 items-center">
                <Avatar name={profile.name} hue={profile.avatarHue} size={38} ring />
              </button>
            }
            items={[{ label: 'Settings', icon: <Settings className="size-4" />, onClick: () => navigate('/settings') }]}
          />
        )}
      </div>
    </header>
  );
}
