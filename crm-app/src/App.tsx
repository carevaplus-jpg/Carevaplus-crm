import { BrowserRouter, HashRouter, Route, Routes } from 'react-router-dom';
import { AppLayout } from '@/components/AppLayout';
import { DashboardPage } from '@/pages/DashboardPage';
import { ContactsPage } from '@/pages/contacts/ContactsPage';
import { ContactDetailPage } from '@/pages/contacts/ContactDetailPage';
import { CompaniesPage } from '@/pages/companies/CompaniesPage';
import { CompanyDetailPage } from '@/pages/companies/CompanyDetailPage';
import { DealsPage } from '@/pages/deals/DealsPage';
import { DealDetailPage } from '@/pages/deals/DealDetailPage';
import { TasksPage } from '@/pages/tasks/TasksPage';
import { CalendarPage } from '@/pages/calendar/CalendarPage';
import { ProductsPage } from '@/pages/products/ProductsPage';
import { QuotesPage } from '@/pages/quotes/QuotesPage';
import { QuoteDetailPage } from '@/pages/quotes/QuoteDetailPage';
import { InvoicesPage } from '@/pages/invoices/InvoicesPage';
import { InvoiceDetailPage } from '@/pages/invoices/InvoiceDetailPage';
import { ReportsPage } from '@/pages/reports/ReportsPage';
import { SettingsPage } from '@/pages/settings/SettingsPage';
import { PatientsPage } from '@/pages/patients/PatientsPage';
import { PatientDetailPage } from '@/pages/patients/PatientDetailPage';
import { EnquiriesPage } from '@/pages/enquiries/EnquiriesPage';
import { CaregiversPage } from '@/pages/caregivers/CaregiversPage';
import { CaregiverDetailPage } from '@/pages/caregivers/CaregiverDetailPage';
import { AssignmentsPage } from '@/pages/assignments/AssignmentsPage';
import { SchedulePage } from '@/pages/schedule/SchedulePage';
import { PayrollPage } from '@/pages/payroll/PayrollPage';
import { HiringPage } from '@/pages/hiring/HiringPage';
import { PartnersPage } from '@/pages/partners/PartnersPage';
import { DocumentsPage } from '@/pages/documents/DocumentsPage';
import { PortalPage } from '@/pages/portal/PortalPage';
import { useEffect } from 'react';
import { useStore } from '@/store';
import { Toasts, ConfirmHost } from '@/ui';
import { hideNativeSplash } from '@/lib/native';
import { OnboardingPage } from '@/pages/OnboardingPage';
import { CarePulse, CareSplash } from '@/motion';

// Static previews (no server rewrites) use #/ routes; the real app keeps clean URLs.
const Router = import.meta.env.VITE_HASH_ROUTER ? HashRouter : BrowserRouter;

function LoadingScreen() {
  return (
    <div className="h-screen flex items-center justify-center bg-surface-50 text-brand-600">
      <CarePulse size={56} mode="draw" label="Loading" />
    </div>
  );
}

export default function App() {
  const hydrated = useStore((s) => s.hydrated);
  const hasOwner = useStore((s) => !!s.currentProfileId && !!s.data.profiles[s.currentProfileId]);

  useEffect(() => {
    if (hydrated) hideNativeSplash();
  }, [hydrated]);

  // The opening animation sits outside every branch so it keeps playing
  // while the app finishes loading underneath it.
  return (
    <>
      <AppBody hydrated={hydrated} hasOwner={hasOwner} />
      <CareSplash />
    </>
  );
}

function AppBody({ hydrated, hasOwner }: { hydrated: boolean; hasOwner: boolean }) {
  if (!hydrated) return <LoadingScreen />;
  if (!hasOwner)
    return (
      <>
        <OnboardingPage />
        <Toasts />
        <ConfirmHost />
      </>
    );

  return (
    <Router>
      <Routes>
        <Route element={<AppLayout />}>
          <Route path="/" element={<DashboardPage />} />
          <Route path="/patients" element={<PatientsPage />} />
          <Route path="/patients/:id" element={<PatientDetailPage />} />
          <Route path="/portal" element={<PortalPage />} />
          <Route path="/enquiries" element={<EnquiriesPage />} />
          <Route path="/caregivers" element={<CaregiversPage />} />
          <Route path="/caregivers/:id" element={<CaregiverDetailPage />} />
          <Route path="/assignments" element={<AssignmentsPage />} />
          <Route path="/schedule" element={<SchedulePage />} />
          <Route path="/payroll" element={<PayrollPage />} />
          <Route path="/hiring" element={<HiringPage />} />
          <Route path="/partners" element={<PartnersPage />} />
          <Route path="/documents" element={<DocumentsPage />} />
          <Route path="/contacts" element={<ContactsPage />} />
          <Route path="/contacts/:id" element={<ContactDetailPage />} />
          <Route path="/companies" element={<CompaniesPage />} />
          <Route path="/companies/:id" element={<CompanyDetailPage />} />
          <Route path="/deals" element={<DealsPage />} />
          <Route path="/deals/:id" element={<DealDetailPage />} />
          <Route path="/tasks" element={<TasksPage />} />
          <Route path="/calendar" element={<CalendarPage />} />
          <Route path="/products" element={<ProductsPage />} />
          <Route path="/quotes" element={<QuotesPage />} />
          <Route path="/quotes/:id" element={<QuoteDetailPage />} />
          <Route path="/invoices" element={<InvoicesPage />} />
          <Route path="/invoices/:id" element={<InvoiceDetailPage />} />
          <Route path="/reports" element={<ReportsPage />} />
          <Route path="/settings" element={<SettingsPage />} />
        </Route>
      </Routes>
      <Toasts />
      <ConfirmHost />
    </Router>
  );
}
