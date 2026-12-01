import { useEffect, useLayoutEffect, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { useStore } from '@/store';
import { PACKS } from '@/industry/packs';
import { haptic, ImpactStyle } from '@/lib/native';
import { usePrefs } from '@/store/prefs';
import { CAREVA_LOGO, isCareva } from '@/lib/brandAssets';
import { prefersReducedMotion, setSplashActive } from './motion';

const SEEN_KEY = 'careva:splash-seen';
/** How long the opening plays before it lifts away (ms). */
const HOLD_MS = 2350;
const EXIT_MS = 620;

function alreadySeen(): boolean {
  try {
    return sessionStorage.getItem(SEEN_KEY) === '1';
  } catch {
    return false;
  }
}
function markSeen() {
  try {
    sessionStorage.setItem(SEEN_KEY, '1');
  } catch {
    /* private mode: it simply plays again next time */
  }
}

/**
 * The opening moment of the app: a heartbeat line runs across a calm sage
 * field, its pulse blooms into a heart, the heart beats twice, the company
 * name settles in, and the whole sheet lifts away like frosted glass to
 * reveal the day's dashboard. Plays once per session; a tap skips it; it
 * never plays for people who ask their device for less motion.
 */
export function CareSplash() {
  const hydrated = useStore((s) => s.hydrated);
  const orgName = useStore((s) => s.orgName);
  const industry = useStore((s) => s.settings.industry);
  const [phase, setPhase] = useState<'off' | 'play' | 'exit'>(() => (alreadySeen() || prefersReducedMotion() || !usePrefs.getState().openingAnimation ? 'off' : 'play'));
  const [held, setHeld] = useState(false);
  const exitTimer = useRef<number | undefined>(undefined);

  // Lift away once it has played and the data is ready underneath.
  const shown = phase === 'play' && held && hydrated ? 'exit' : phase;

  // Hold the app's own entrances while the opening plays.
  useLayoutEffect(() => {
    setSplashActive(shown === 'play');
    return () => setSplashActive(false);
  }, [shown]);

  // Let the opening play for its full length.
  useEffect(() => {
    if (phase !== 'play') return;
    markSeen();
    const beat1 = window.setTimeout(() => haptic(ImpactStyle.Light), 1440);
    const beat2 = window.setTimeout(() => haptic(ImpactStyle.Light), 1700);
    const t = window.setTimeout(() => setHeld(true), HOLD_MS);
    return () => {
      window.clearTimeout(beat1);
      window.clearTimeout(beat2);
      window.clearTimeout(t);
    };
  }, [phase]);

  useEffect(() => {
    if (shown !== 'exit') return;
    exitTimer.current = window.setTimeout(() => setPhase('off'), EXIT_MS);
    return () => window.clearTimeout(exitTimer.current);
  }, [shown]);

  if (shown === 'off') return null;

  const name = orgName?.trim() || 'Careva+';
  const tagline = PACKS[industry]?.label ?? 'Home health care';
  const skip = () => {
    if (hydrated) setPhase('exit');
  };

  return createPortal(
    <div
      className={shown === 'exit' ? 'care-splash care-splash--exit' : 'care-splash'}
      onClick={skip}
      role="presentation"
      aria-hidden="true"
    >
      <div className="care-splash__field">
        <span className="care-splash__glow" />
      </div>

      <div className="care-splash__stage">
        <div className="care-splash__art-wrap">
        <span className="care-splash__ring" style={{ animationDelay: '1.4s' }} />
        <span className="care-splash__ring" style={{ animationDelay: '1.66s' }} />
        <span className="care-splash__ring care-splash__ring--wide" style={{ animationDelay: '2.0s' }} />
        <svg viewBox="0 0 320 160" className="care-splash__art" fill="none" strokeLinecap="round" strokeLinejoin="round">
          <defs>
            <linearGradient id="cs-heart-fill" x1="0" y1="0" x2="0" y2="1">
              <stop offset="0" stopColor="var(--color-brand-300)" />
              <stop offset="1" stopColor="var(--color-brand-600)" />
            </linearGradient>
            <linearGradient id="cs-line" x1="0" y1="0" x2="1" y2="0">
              <stop offset="0" stopColor="var(--color-brand-400)" stopOpacity="0" />
              <stop offset=".18" stopColor="var(--color-brand-500)" />
              <stop offset=".82" stopColor="var(--color-brand-500)" />
              <stop offset="1" stopColor="var(--color-brand-400)" stopOpacity="0" />
            </linearGradient>
            <filter id="cs-glow" x="-20%" y="-50%" width="140%" height="200%">
              <feGaussianBlur stdDeviation="3.2" />
            </filter>
          </defs>

          {/* The heartbeat line across the screen */}
          <path
            className="care-splash__ecg"
            pathLength={1}
            stroke="url(#cs-line)"
            strokeWidth={3}
            d="M10 92H112l8-10 7 10h9l9-46 11 74 9-40 6 12h18l6-10 6 10H310"
          />
          {/* Its travelling bright pulse */}
          <path
            className="care-splash__ecg-head"
            pathLength={1}
            stroke="var(--color-brand-300)"
            strokeWidth={6}
            filter="url(#cs-glow)"
            d="M10 92H112l8-10 7 10h9l9-46 11 74 9-40 6 12h18l6-10 6 10H310"
          />

          {/* The heart that the pulse blooms into */}
          <g className="care-splash__heart">
            <path
              className="care-splash__heart-fill"
              fill="url(#cs-heart-fill)"
              d="M160 128c-23-15.6-41-31.4-41-51.4C119 64 128.6 54.4 140.6 54.4c8.2 0 14.9 4.6 19.4 11.6 4.5-7 11.2-11.6 19.4-11.6 12 0 21.6 9.6 21.6 22.2 0 20-18 35.8-41 51.4Z"
            />
            <path
              className="care-splash__heart-line"
              pathLength={1}
              stroke="var(--color-brand-600)"
              strokeWidth={3.4}
              d="M160 128c-23-15.6-41-31.4-41-51.4C119 64 128.6 54.4 140.6 54.4c8.2 0 14.9 4.6 19.4 11.6 4.5-7 11.2-11.6 19.4-11.6 12 0 21.6 9.6 21.6 22.2 0 20-18 35.8-41 51.4Z"
            />
            <path className="care-splash__heart-shine" stroke="white" strokeOpacity=".75" strokeWidth={3} d="M131 72.5c1.6-5 5.4-8.2 10.4-8.6" />
            <path className="care-splash__heart-ecg" pathLength={1} stroke="white" strokeWidth={3.2} d="M132 92h12l5-10 7 20 6-14 4 4h12" />
          </g>
        </svg>
        </div>

        <div className="care-splash__words">
          {isCareva(name) ? (
            <img className="care-splash__name care-splash__logo" src={CAREVA_LOGO} alt={name} />
          ) : (
            <p className="care-splash__name">{name}</p>
          )}
          <p className="care-splash__tag">{tagline}</p>
        </div>
      </div>
    </div>,
    document.body,
  );
}
