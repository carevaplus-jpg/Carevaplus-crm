import {
  BarChart3,
  Briefcase,
  Building2,
  CalendarClock,
  CalendarDays,
  CheckSquare,
  ClipboardCheck,
  ClipboardList,
  FileText,
  FolderLock,
  Handshake,
  HeartPulse,
  House,
  Inbox,
  KanbanSquare,
  Package,
  Receipt,
  Stethoscope,
  UserPlus,
  Users,
  Wallet,
  type LucideIcon,
} from 'lucide-react';
import type { ModuleKey, Terminology } from '@/types';

export interface NavItem {
  to: string;
  label: string;
  icon: LucideIcon;
  module?: ModuleKey;
  end?: boolean;
}

export interface NavGroup {
  label: string;
  items: NavItem[];
}

/**
 * The navigation, built from the active company's modules and words. Switching
 * company (or turning a module off in Settings) re-shapes the sidebar, the
 * phone tab bar, search and quick-add in one place.
 */
export function buildNav(modules: Record<ModuleKey, boolean>, t: Terminology): NavGroup[] {
  const groups: NavGroup[] = [
    { label: '', items: [{ to: '/', label: 'Home', icon: House, end: true }] },
    {
      label: 'Care',
      items: [
        { to: '/patients', label: t.clients, icon: HeartPulse, module: 'patients' },
        { to: '/portal', label: `${t.client} portal`, icon: ClipboardCheck, module: 'patients' },
        { to: '/enquiries', label: t.enquiries, icon: Inbox, module: 'enquiries' },
        { to: '/schedule', label: 'Schedule', icon: CalendarClock, module: 'schedule' },
        { to: '/assignments', label: t.assignments, icon: ClipboardList, module: 'assignments' },
      ],
    },
    {
      label: 'Team',
      items: [
        { to: '/caregivers', label: t.staffPlural, icon: Stethoscope, module: 'caregivers' },
        { to: '/payroll', label: 'Payroll', icon: Wallet, module: 'payroll' },
        { to: '/hiring', label: 'Hiring', icon: UserPlus, module: 'hiring' },
      ],
    },
    {
      label: 'Sales',
      items: [
        { to: '/contacts', label: t.contacts, icon: Users, module: 'contacts' },
        { to: '/companies', label: t.companies, icon: Building2, module: 'companies' },
        { to: '/deals', label: t.deals, icon: KanbanSquare, module: 'deals' },
        { to: '/quotes', label: 'Quotes', icon: FileText, module: 'quotes' },
      ],
    },
    {
      label: 'Business',
      items: [
        { to: '/invoices', label: 'Billing', icon: Receipt, module: 'invoices' },
        { to: '/products', label: t.products, icon: Package, module: 'products' },
        { to: '/partners', label: 'Referral partners', icon: Handshake, module: 'partners' },
        { to: '/documents', label: 'Documents', icon: FolderLock, module: 'documents' },
        { to: '/reports', label: 'Reports', icon: BarChart3, module: 'reports' },
      ],
    },
    {
      label: 'Planner',
      items: [
        { to: '/tasks', label: 'Tasks', icon: CheckSquare, module: 'tasks' },
        { to: '/calendar', label: 'Calendar', icon: CalendarDays, module: 'calendar' },
      ],
    },
  ];
  return groups
    .map((g) => ({ ...g, items: g.items.filter((i) => !i.module || modules[i.module]) }))
    .filter((g) => g.items.length > 0);
}

/** The four tabs on the phone tab bar; everything else is under "More". */
export function dockItems(groups: NavGroup[]): NavItem[] {
  const all = groups.flatMap((g) => g.items);
  const prefer = ['/', '/patients', '/schedule', '/enquiries', '/caregivers', '/contacts', '/deals', '/tasks', '/invoices'];
  const picked: NavItem[] = [];
  for (const to of prefer) {
    const it = all.find((i) => i.to === to);
    if (it && picked.length < 4) picked.push(it);
  }
  return picked;
}

export const WorkIcon = Briefcase;
