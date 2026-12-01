import { CarePulse } from './CarePulse';

/**
 * A line of text that writes itself in word by word, the way an assistant's
 * answer streams in: each word arrives soft and blurred and settles into
 * focus, with a small care pulse riding at the end until the last word lands.
 * Pure CSS, so it costs nothing after it has played; screen readers get the
 * whole sentence at once.
 */
export function StreamText({ text, delay = 0, step = 34, tail = true, className }: { text: string; delay?: number; step?: number; tail?: boolean; className?: string }) {
  const words = text.split(/(\s+)/).filter(Boolean);
  const count = words.filter((w) => !/^\s+$/.test(w)).length;
  let n = 0;
  return (
    <span
      key={text}
      className={className}
      style={{ ['--stream-base' as string]: `${delay}ms`, ['--stream-step' as string]: `${step}ms`, ['--words' as string]: count }}
    >
      <span className="sr-only">{text}</span>
      {words.map((w, i) =>
        /^\s+$/.test(w) ? (
          <span key={i} aria-hidden>
            {' '}
          </span>
        ) : (
          <span key={i} aria-hidden className="stream-word" style={{ ['--w' as string]: n++ }}>
            {w}
          </span>
        ),
      )}
      {tail && (
        <span className="stream-tail text-brand-500" aria-hidden>
          <CarePulse size={15} />
        </span>
      )}
    </span>
  );
}

/** A status line with light running through it, for moments of waiting. */
export function ShimmerText({ children, className }: { children: React.ReactNode; className?: string }) {
  return <span className={['shimmer-text', className].filter(Boolean).join(' ')}>{children}</span>;
}
