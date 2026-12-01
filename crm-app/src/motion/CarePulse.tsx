import { cn } from '@/ui/cn';

/**
 * The Careva+ "care pulse": a heart with a heartbeat line through it.
 * It is the small, always-recognisable motion of the app (the way Claude's
 * spark pulses while it works): a soft lub-dub beat, and a bright pulse that
 * travels along the line.
 *
 * - `beat`  — gentle heartbeat loop (loading, working, live).
 * - `draw`  — the strokes draw themselves once, then beat.
 * - `still` — no motion (e.g. inside dense lists).
 */
export function CarePulse({
  size = 24,
  mode = 'beat',
  className,
  label,
}: {
  size?: number;
  mode?: 'beat' | 'draw' | 'still';
  className?: string;
  label?: string;
}) {
  return (
    <svg
      viewBox="0 0 48 48"
      width={size}
      height={size}
      className={cn('care-pulse shrink-0 overflow-visible', `care-pulse--${mode}`, className)}
      role={label ? 'img' : undefined}
      aria-label={label}
      aria-hidden={label ? undefined : true}
      fill="none"
      stroke="currentColor"
      strokeLinecap="round"
      strokeLinejoin="round"
    >
      <g className="care-pulse__heart">
        <path
          className="care-pulse__outline"
          pathLength={1}
          strokeWidth={3}
          d="M24 40.5C14.5 34 7 27.5 7 19.2 7 14 11 10 16 10c3.4 0 6.2 1.9 8 4.8C25.8 11.9 28.6 10 32 10c5 0 9 4 9 9.2 0 8.3-7.5 14.8-17 21.3Z"
        />
        <path className="care-pulse__line" pathLength={1} strokeWidth={2.6} d="M9.5 24h8l2.6-5.5 4.2 11 3.4-8 1.8 2.5h9" />
        <path className="care-pulse__spark" pathLength={1} strokeWidth={3.2} d="M9.5 24h8l2.6-5.5 4.2 11 3.4-8 1.8 2.5h9" />
      </g>
    </svg>
  );
}
