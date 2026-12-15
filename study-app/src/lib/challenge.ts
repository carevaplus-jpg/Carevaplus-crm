import { QUESTION_BANK, type QuizQuestion } from '@/data/content';
import type { Subject } from '@/data/syllabus';
import { dayNumber } from '@/data/wisdom';
import type { Collections } from '@/store/types';
import type { RunnerQuestion } from '@/ui/QuestionRunner';

/** Small deterministic PRNG (mulberry32), so everyone's challenge for a day stays the same on reload. */
export function seeded(seed: number) {
  let a = seed >>> 0;
  return () => {
    a = (a + 0x6d2b79f5) >>> 0;
    let t = a;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

function shuffleWith<X>(rand: () => number, a: X[]): X[] {
  const b = [...a];
  for (let i = b.length - 1; i > 0; i--) {
    const j = Math.floor(rand() * (i + 1));
    [b[i], b[j]] = [b[j], b[i]];
  }
  return b;
}

export const CHALLENGE_SIZE = 5;
export const CHALLENGE_SECONDS = 25;

/**
 * Today's challenge: 5 questions from the student's own subjects, leaning on chapters they are
 * learning or revising right now. Practice rounds use a fresh random seed.
 */
export function buildChallenge(subjects: Subject[], progress: Collections['progress'], practice = false, d = new Date()): RunnerQuestion[] {
  const rand = seeded(practice ? Math.floor(Math.random() * 1e9) : dayNumber(d) * 9973 + subjects.length);
  const where = new Map<string, { subject: Subject; number: number }>();
  subjects.forEach((s) => s.chapters.forEach((c) => where.set(c.id, { subject: s, number: c.number })));
  const pool = QUESTION_BANK.filter((q) => where.has(q.chapterId));
  const active = (q: QuizQuestion) => {
    const p = progress[q.chapterId];
    return !!p && !p.deleted && (p.status === 'learning' || p.status === 'revising');
  };
  const hot = shuffleWith(rand, pool.filter(active));
  const rest = shuffleWith(rand, pool.filter((q) => !active(q)));
  // up to 3 from what they're studying now, the rest from anywhere, one per chapter where possible
  const picked: QuizQuestion[] = [];
  const usedChapters = new Set<string>();
  const take = (list: QuizQuestion[], max: number) => {
    for (const q of list) {
      if (picked.length >= max) break;
      if (picked.includes(q) || usedChapters.has(q.chapterId)) continue;
      picked.push(q);
      usedChapters.add(q.chapterId);
    }
  };
  take(hot, 3);
  take(rest, CHALLENGE_SIZE);
  if (picked.length < CHALLENGE_SIZE) {
    usedChapters.clear();
    for (const q of [...hot, ...rest]) if (picked.length < CHALLENGE_SIZE && !picked.includes(q)) picked.push(q);
  }
  return shuffleWith(rand, picked).map((q) => {
    const order = shuffleWith(rand, q.options.map((_, i) => i));
    const w = where.get(q.chapterId)!;
    return {
      question: { ...q, options: order.map((i) => q.options[i]), answer: order.indexOf(q.answer) },
      subjectId: w.subject.id,
      label: `${w.subject.name} · Ch ${w.number}`,
      color: w.subject.color,
    };
  });
}
