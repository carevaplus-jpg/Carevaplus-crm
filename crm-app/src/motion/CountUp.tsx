import { useEffect, useRef, useState } from 'react';
import { afterSplash, easeOutExpo, prefersReducedMotion } from './motion';

const NUMBER = /-?\d[\d,]*(?:\.\d+)?/;

/** Splits "₹12,400.50" into "₹", 12400.5 and "" so only the number moves. */
function split(value: string | number): { pre: string; n: number; post: string; decimals: number } | null {
  const text = String(value);
  const m = text.match(NUMBER);
  if (!m || m.index === undefined) return null;
  const raw = m[0];
  const decimals = raw.includes('.') ? raw.split('.')[1].length : 0;
  return { pre: text.slice(0, m.index), n: Number(raw.replace(/,/g, '')), post: text.slice(m.index + raw.length), decimals };
}

const fmt = (n: number, decimals: number) => n.toLocaleString('en-IN', { minimumFractionDigits: decimals, maximumFractionDigits: decimals });

/**
 * A figure that counts up to its value when it first appears, and glides to
 * a new value when it changes. Formatting (₹, commas, suffixes) is kept.
 */
export function CountUp({ value, duration = 900, className }: { value: string | number; duration?: number; className?: string }) {
  const parts = split(value);
  const target = parts?.n ?? 0;
  const [shown, setShown] = useState(() => (prefersReducedMotion() ? target : 0));
  const from = useRef(prefersReducedMotion() ? target : 0);

  useEffect(() => {
    if (!parts) return;
    if (prefersReducedMotion() || from.current === target) {
      from.current = target;
      setShown(target);
      return;
    }
    const origin = from.current;
    let raf = 0;
    let start = 0;
    const tick = (now: number) => {
      if (!start) start = now;
      const t = Math.min(1, (now - start) / duration);
      const v = origin + (target - origin) * easeOutExpo(t);
      from.current = v;
      setShown(v);
      if (t < 1) raf = requestAnimationFrame(tick);
    };
    const cancelWait = afterSplash(() => {
      raf = requestAnimationFrame(tick);
    });
    return () => {
      cancelWait();
      cancelAnimationFrame(raf);
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [target, duration]);

  if (!parts) return <span className={className}>{value}</span>;
  const n = parts.decimals ? shown : Math.round(shown);
  return (
    <span className={className} aria-label={String(value)}>
      <span aria-hidden>
        {parts.pre}
        {fmt(n, parts.decimals)}
        {parts.post}
      </span>
    </span>
  );
}
