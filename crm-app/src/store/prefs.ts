import { create } from 'zustand';
import { persist } from 'zustand/middleware';

/** The cards on the home screen, in the order a person can rearrange. */
export type HomeSection = 'visits' | 'followUps' | 'money' | 'onDuty' | 'tasks' | 'documents';
export const HOME_SECTIONS: HomeSection[] = ['visits', 'followUps', 'money', 'onDuty', 'tasks', 'documents'];

/** One-tap shortcuts shown under the greeting. */
export type QuickAction = 'patient' | 'visit' | 'enquiry' | 'payment' | 'caregiver' | 'assignment' | 'task' | 'invoice' | 'applicant';
export const DEFAULT_QUICK_ACTIONS: QuickAction[] = ['patient', 'visit', 'enquiry', 'payment', 'caregiver', 'task'];
export const MAX_QUICK_ACTIONS = 6;

export type MotionLevel = 'full' | 'calm';
export type Density = 'comfortable' | 'compact';

interface Prefs {
  taskReminders: boolean;
  setTaskReminders: (v: boolean) => void;

  /** What the greeting calls this person. Empty means their first name. */
  nickname: string;
  setNickname: (v: string) => void;
  /** Full motion, or calm (no opening, no counting, gentle fades only). */
  motion: MotionLevel;
  setMotion: (v: MotionLevel) => void;
  /** Play the heartbeat opening when the app starts. */
  openingAnimation: boolean;
  setOpeningAnimation: (v: boolean) => void;
  /** Show the one-line summary of the day under the greeting. */
  showBrief: boolean;
  setShowBrief: (v: boolean) => void;
  density: Density;
  setDensity: (v: Density) => void;
  quickActions: QuickAction[];
  setQuickActions: (v: QuickAction[]) => void;
  /** Home cards in display order. */
  sectionOrder: HomeSection[];
  hiddenSections: HomeSection[];
  setSectionOrder: (v: HomeSection[]) => void;
  setSectionHidden: (s: HomeSection, hidden: boolean) => void;
  resetHome: () => void;
}

const HOME_DEFAULTS = {
  nickname: '',
  motion: 'full' as MotionLevel,
  openingAnimation: true,
  showBrief: true,
  density: 'comfortable' as Density,
  quickActions: DEFAULT_QUICK_ACTIONS,
  sectionOrder: HOME_SECTIONS,
  hiddenSections: [] as HomeSection[],
};

/** Small, separately-persisted store for device-local preferences (not synced, not org data). */
export const usePrefs = create<Prefs>()(
  persist(
    (set) => ({
      taskReminders: false,
      setTaskReminders: (taskReminders) => set({ taskReminders }),
      ...HOME_DEFAULTS,
      setNickname: (nickname) => set({ nickname: nickname.slice(0, 40) }),
      setMotion: (motion) => {
        applyMotionLevel(motion);
        set({ motion });
      },
      setOpeningAnimation: (openingAnimation) => set({ openingAnimation }),
      setShowBrief: (showBrief) => set({ showBrief }),
      setDensity: (density) => set({ density }),
      setQuickActions: (quickActions) => set({ quickActions: quickActions.slice(0, MAX_QUICK_ACTIONS) }),
      setSectionOrder: (sectionOrder) => set({ sectionOrder }),
      setSectionHidden: (s, hidden) => set((st) => ({ hiddenSections: hidden ? [...new Set([...st.hiddenSections, s])] : st.hiddenSections.filter((x) => x !== s) })),
      resetHome: () => {
        applyMotionLevel('full');
        set({ ...HOME_DEFAULTS });
      },
    }),
    {
      name: 'careva-crm-prefs-v1',
      // Keep the saved order valid if sections are added or removed later.
      merge: (saved, current) => {
        const s = { ...current, ...(saved as Partial<Prefs>) };
        const known = (s.sectionOrder ?? []).filter((x) => HOME_SECTIONS.includes(x));
        s.sectionOrder = [...known, ...HOME_SECTIONS.filter((x) => !known.includes(x))];
        return s;
      },
    },
  ),
);

/** Mirrors the motion choice onto <html> so CSS and the motion helpers can follow it. */
export function applyMotionLevel(level: MotionLevel) {
  if (typeof document === 'undefined') return;
  if (level === 'calm') document.documentElement.dataset.motion = 'calm';
  else delete document.documentElement.dataset.motion;
}
