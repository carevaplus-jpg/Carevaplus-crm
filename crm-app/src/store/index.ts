import { create } from 'zustand';
import { createJSONStorage, persist } from 'zustand/middleware';

import { nowIso, uid } from '@/lib/id';
import { createWorkspace, emptyCollections, type WorkspaceInput, type WorkspaceSnapshot } from '@/lib/workspace';
import { applyBrandTheme } from '@/lib/theme';
import { normalizeSettings, PACKS, settingsFromPack } from '@/industry/packs';
import type { Collections, CollectionName, IndustryId, WorkspaceSettings } from '@/types';

type Base = { id: string; createdAt?: string; updatedAt?: string };

export interface Toast {
  id: string;
  kind: 'success' | 'info' | 'warning' | 'danger';
  title: string;
  subtitle?: string;
}

export interface StoreState {
  hydrated: boolean;
  // ── The active company workspace ──
  orgId: string;
  orgName: string;
  /** The workspace owner on this device; null until first-run setup is done. */
  currentProfileId: string | null;
  settings: WorkspaceSettings;
  data: Collections;
  /** Every other company on this device, kept whole so switching is instant. */
  otherWorkspaces: Record<string, WorkspaceSnapshot>;
  toasts: Toast[];

  setupWorkspace: (input: WorkspaceInput) => void;
  renameWorkspace: (name: string) => void;
  updateSettings: (patch: Partial<WorkspaceSettings>) => void;
  /** Re-shapes the active company for another industry: words, modules and lists. Brand and data are kept. */
  changeIndustry: (industry: IndustryId) => void;
  addWorkspace: (input: WorkspaceInput) => void;
  switchWorkspace: (orgId: string) => void;
  deleteWorkspace: (orgId: string) => void;

  upsert: <K extends CollectionName>(col: K, rec: Collections[K][string]) => void;
  /** Adds or replaces many records in one save. */
  upsertMany: <K extends CollectionName>(col: K, recs: Collections[K][string][]) => void;
  remove: (col: CollectionName, id: string) => void;
  notify: (t: Omit<Toast, 'id'>) => void;
  dismissToast: (id: string) => void;
  eraseAllData: () => void;
  restoreBackup: (b: { orgId: string; orgName: string; currentProfileId: string | null; data: Collections; settings?: Partial<WorkspaceSettings> }) => void;
}

function withTimestamps<T extends Base>(rec: T): T {
  const existingCreatedAt = rec.createdAt;
  return { ...rec, createdAt: existingCreatedAt ?? nowIso(), updatedAt: nowIso() };
}

function snapshotOf(s: StoreState): WorkspaceSnapshot {
  return { orgId: s.orgId, orgName: s.orgName, currentProfileId: s.currentProfileId, settings: s.settings, data: s.data };
}

const EMPTY_ACTIVE = () => ({ orgId: '', orgName: '', currentProfileId: null, settings: settingsFromPack('home_health'), data: emptyCollections() });

// The pre-release builds stored a seeded demo dataset under this key; drop it so
// an updated install starts clean instead of carrying sample records forward.
try {
  localStorage.removeItem('careva-crm-store-v1');
} catch {
  // storage unavailable — nothing to clean up
}

export const useStore = create<StoreState>()(
  persist(
    (set, get) => ({
      hydrated: false,
      ...EMPTY_ACTIVE(),
      otherWorkspaces: {},
      toasts: [],

      setupWorkspace: (input) => set({ ...createWorkspace(input) }),

      renameWorkspace: (orgName) => set({ orgName }),

      updateSettings: (patch) =>
        set((s) => ({
          settings: {
            ...s.settings,
            ...patch,
            brand: { ...s.settings.brand, ...(patch.brand ?? {}) },
            terms: { ...s.settings.terms, ...(patch.terms ?? {}) },
            modules: { ...s.settings.modules, ...(patch.modules ?? {}) },
            business: { ...s.settings.business, ...(patch.business ?? {}) },
          },
        })),

      changeIndustry: (industry) =>
        set((s) => {
          const next = settingsFromPack(industry);
          return { settings: { ...next, brand: s.settings.brand, business: s.settings.business } };
        }),

      addWorkspace: (input) =>
        set((s) => {
          const others = { ...s.otherWorkspaces };
          if (s.orgId) others[s.orgId] = snapshotOf(s);
          return { ...createWorkspace(input), otherWorkspaces: others };
        }),

      switchWorkspace: (orgId) =>
        set((s) => {
          const target = s.otherWorkspaces[orgId];
          if (!target || orgId === s.orgId) return {};
          const others = { ...s.otherWorkspaces };
          delete others[orgId];
          if (s.orgId) others[s.orgId] = snapshotOf(s);
          return { ...target, settings: normalizeSettings(target.settings), data: { ...emptyCollections(), ...target.data }, otherWorkspaces: others };
        }),

      deleteWorkspace: (orgId) =>
        set((s) => {
          if (orgId === s.orgId) return {};
          const others = { ...s.otherWorkspaces };
          delete others[orgId];
          return { otherWorkspaces: others };
        }),

      upsert: (col, rec) =>
        set((s) => ({
          data: { ...s.data, [col]: { ...s.data[col], [rec.id]: withTimestamps(rec as Base) as never } },
        })),

      upsertMany: (col, recs) =>
        set((s) => {
          const next = { ...s.data[col] };
          for (const rec of recs) next[(rec as Base).id] = withTimestamps(rec as Base) as never;
          return { data: { ...s.data, [col]: next } };
        }),

      remove: (col, id) =>
        set((s) => {
          const next = { ...s.data[col] };
          delete next[id];
          return { data: { ...s.data, [col]: next } };
        }),

      notify: (t) => set((s) => ({ toasts: [...s.toasts, { ...t, id: uid('toast_') }].slice(-4) })),
      dismissToast: (id) => set((s) => ({ toasts: s.toasts.filter((t) => t.id !== id) })),

      /** Erases the active company. If other companies exist on this device, the next one opens. */
      eraseAllData: () => {
        const others = { ...get().otherWorkspaces };
        const nextId = Object.keys(others)[0];
        if (!nextId) return set({ ...EMPTY_ACTIVE() });
        const next = others[nextId];
        delete others[nextId];
        set({ ...next, settings: normalizeSettings(next.settings), data: { ...emptyCollections(), ...next.data }, otherWorkspaces: others });
      },

      restoreBackup: (b) => {
        const profiles = Object.values(b.data.profiles);
        const owner = (b.currentProfileId && b.data.profiles[b.currentProfileId]) || profiles.find((p) => p.role === 'admin') || profiles[0];
        set((s) => {
          const others = { ...s.otherWorkspaces };
          // Restoring a different company keeps the one that's open now.
          if (s.orgId && s.orgId !== b.orgId && s.currentProfileId) others[s.orgId] = snapshotOf(s);
          delete others[b.orgId];
          return {
            orgId: b.orgId,
            orgName: b.orgName,
            currentProfileId: owner?.id ?? null,
            settings: normalizeSettings(b.settings, b.settings ? undefined : inferIndustry(b.data)),
            data: b.data,
            otherWorkspaces: others,
          };
        });
      },
    }),
    {
      name: 'careva-crm-workspace-v1',
      version: 2,
      storage: createJSONStorage(() => localStorage),
      partialize: (s) => ({
        orgId: s.orgId,
        orgName: s.orgName,
        currentProfileId: s.currentProfileId,
        settings: s.settings,
        data: s.data,
        otherWorkspaces: s.otherWorkspaces,
      }),
      // v1 had no company settings: Careva+ installs become a home health workspace,
      // keeping any sales modules that already hold records switched on.
      migrate: (persisted, version) => {
        const p = (persisted ?? {}) as Partial<StoreState>;
        if (version < 2 && !p.settings) {
          p.settings = settingsFromPack('home_health');
          const d = p.data as Partial<Collections> | undefined;
          const has = (c: keyof Collections) => Object.keys(d?.[c] ?? {}).length > 0;
          if (has('contacts')) p.settings.modules.contacts = true;
          if (has('companies')) p.settings.modules.companies = true;
          if (has('deals')) p.settings.modules.deals = true;
          if (has('quotes')) p.settings.modules.quotes = true;
        }
        return p as StoreState;
      },
      // Collections added in later versions arrive empty instead of undefined.
      merge: (persisted, current) => {
        const p = (persisted ?? {}) as Partial<StoreState>;
        return {
          ...current,
          ...p,
          settings: normalizeSettings(p.settings, 'home_health'),
          data: { ...emptyCollections(), ...(p.data ?? {}) },
          otherWorkspaces: p.otherWorkspaces ?? {},
        };
      },
    },
  ),
);

/** Backups from before company settings existed: guess the industry from what they hold. */
function inferIndustry(data: Collections): IndustryId {
  const homecare = Object.keys(data.patients ?? {}).length + Object.keys(data.caregivers ?? {}).length + Object.keys(data.enquiries ?? {}).length;
  return homecare > 0 || Object.keys(data.deals ?? {}).length === 0 ? 'home_health' : 'sales';
}

export { PACKS };

// Keep the brand colours in step with the active company.
let lastAccent = '';
const syncTheme = (s: StoreState) => {
  const accent = s.settings?.brand?.accent;
  if (accent && accent !== lastAccent) {
    lastAccent = accent;
    applyBrandTheme(accent);
  }
};
useStore.subscribe(syncTheme);

// Mark hydrated *after* `useStore` itself has been assigned (persist can rehydrate
// synchronously from localStorage, which would otherwise run while `useStore` is
// still in its temporal dead zone).
if (useStore.persist.hasHydrated()) {
  syncTheme(useStore.getState());
  useStore.setState({ hydrated: true });
} else {
  useStore.persist.onFinishHydration(() => {
    syncTheme(useStore.getState());
    useStore.setState({ hydrated: true });
  });
}
