/** True when the person has asked their device, or this app, for less motion. */
export function prefersReducedMotion(): boolean {
  if (typeof window === 'undefined') return false;
  if (document.documentElement.dataset.motion === 'calm') return true;
  return !!window.matchMedia?.('(prefers-reduced-motion: reduce)').matches;
}

/** Fast at first, settling softly: the curve used for counting numbers up. */
export const easeOutExpo = (t: number) => (t >= 1 ? 1 : 1 - Math.pow(2, -10 * t));

// While the opening plays, entrances wait so they happen as it lifts away.
let splashActive = false;
const waiting = new Set<() => void>();

export function setSplashActive(on: boolean): void {
  splashActive = on;
  if (on) document.documentElement.dataset.splash = '';
  else {
    delete document.documentElement.dataset.splash;
    waiting.forEach((cb) => cb());
    waiting.clear();
  }
}

/** Runs `cb` now, or as soon as the opening starts lifting away. Returns a cancel function. */
export function afterSplash(cb: () => void): () => void {
  if (!splashActive) {
    cb();
    return () => {};
  }
  waiting.add(cb);
  return () => waiting.delete(cb);
}
