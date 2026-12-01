import { useEffect } from 'react';
import { create } from 'zustand';

export type QuickAddKind = 'contact' | 'company' | 'deal' | 'task' | 'quote' | 'patient' | 'enquiry' | 'caregiver' | 'assignment' | 'visit' | 'invoice' | 'applicant';

/** Ephemeral, never persisted — cross-page UI signals (quick-add requests, mobile nav). */
export const useUi = create<{
  requestNew: QuickAddKind | null;
  setRequestNew: (k: QuickAddKind | null) => void;
  mobileNavOpen: boolean;
  setMobileNavOpen: (v: boolean) => void;
  commandOpen: boolean;
  setCommandOpen: (v: boolean) => void;
  personalizeOpen: boolean;
  setPersonalizeOpen: (v: boolean) => void;
}>((set) => ({
  requestNew: null,
  setRequestNew: (requestNew) => set({ requestNew }),
  mobileNavOpen: false,
  setMobileNavOpen: (mobileNavOpen) => set({ mobileNavOpen }),
  commandOpen: false,
  setCommandOpen: (commandOpen) => set({ commandOpen }),
  personalizeOpen: false,
  setPersonalizeOpen: (personalizeOpen) => set({ personalizeOpen }),
}));

/** Opens a page's "new" form when quick-add asked for it, then clears the request. */
export function useQuickAdd(kind: QuickAddKind, open: () => void) {
  const requestNew = useUi((s) => s.requestNew);
  const setRequestNew = useUi((s) => s.setRequestNew);
  useEffect(() => {
    if (requestNew === kind) {
      open();
      setRequestNew(null);
    }
  }, [requestNew, kind, open, setRequestNew]);
}
