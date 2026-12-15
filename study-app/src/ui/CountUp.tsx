import { useEffect, useRef, useState } from 'react';
import type { TextStyle } from 'react-native';

import { T } from './Text';

/** A number that counts up to its value with an ease-out, for stats that feel alive. */
export function CountUp({ value, duration = 900, style, suffix = '' }: { value: number; duration?: number; style?: TextStyle; suffix?: string }) {
  const [shown, setShown] = useState(0);
  const from = useRef(0);
  useEffect(() => {
    const start = Date.now();
    const a = from.current;
    let raf = 0;
    const step = () => {
      const p = Math.min(1, (Date.now() - start) / duration);
      const v = Math.round(a + (value - a) * (1 - Math.pow(1 - p, 3)));
      setShown(v);
      if (p < 1) raf = requestAnimationFrame(step);
      else from.current = value;
    };
    raf = requestAnimationFrame(step);
    return () => cancelAnimationFrame(raf);
  }, [value, duration]);
  return <T style={style}>{shown}{suffix}</T>;
}
