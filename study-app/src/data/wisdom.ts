/**
 * Daily wisdom: one Thirukkural (திருக்குறள்) and one motivating Tamil saying per day.
 *
 * - Kural text: all 1,330 couplets in `kural-rows.ts` (Tamil text spot-checked against
 *   Project Madurai). English verse by G. U. Pope (1886); explanation by Drew & Lazarus.
 * - The "kural of the day" comes from 14 chapters about learning, effort, courage and
 *   discipline, so every day's couplet speaks to a student.
 * - Sayings: lines from Avvaiyar's Aathichudi (ஆத்திசூடி) and well-known Tamil proverbs
 *   (பழமொழி). English meanings are short plain-language glosses.
 */
import { KURAL_ROWS } from './kural-rows';

export interface Kural {
  number: number;
  line1: string;
  line2: string;
  translit: string;
  verse: string; // Pope
  meaning: string; // Drew & Lazarus
  chapter: number; // அதிகாரம் 1..133
  paal: Paal;
}

export interface Paal {
  ta: string;
  en: string;
}

const PAALS: { upTo: number; paal: Paal }[] = [
  { upTo: 38, paal: { ta: 'அறத்துப்பால்', en: 'Virtue' } },
  { upTo: 108, paal: { ta: 'பொருட்பால்', en: 'Wealth' } },
  { upTo: 133, paal: { ta: 'காமத்துப்பால்', en: 'Love' } },
];

/** Chapters the daily kural is drawn from (all about study, effort and character). */
export const STUDY_CHAPTERS: Record<number, { ta: string; en: string }> = {
  13: { ta: 'அடக்கமுடைமை', en: 'Self-restraint' },
  14: { ta: 'ஒழுக்கமுடைமை', en: 'Good conduct' },
  40: { ta: 'கல்வி', en: 'Learning' },
  42: { ta: 'கேள்வி', en: 'Listening' },
  43: { ta: 'அறிவுடைமை', en: 'Wisdom' },
  47: { ta: 'தெரிந்துசெயல்வகை', en: 'Acting after thought' },
  49: { ta: 'காலமறிதல்', en: 'Knowing the right time' },
  54: { ta: 'பொச்சாவாமை', en: 'Never being careless' },
  60: { ta: 'ஊக்கமுடைமை', en: 'Energy' },
  61: { ta: 'மடியின்மை', en: 'Freedom from laziness' },
  62: { ta: 'ஆள்வினையுடைமை', en: 'Effort' },
  63: { ta: 'இடுக்கண் அழியாமை', en: 'Courage in trouble' },
  67: { ta: 'வினைத்திட்பம்', en: 'Firmness in action' },
  68: { ta: 'வினைசெயல்வகை', en: 'How to act' },
};

export const KURAL_COUNT = KURAL_ROWS.length;

export function getKural(n: number): Kural {
  const i = Math.min(KURAL_COUNT, Math.max(1, Math.round(n))) - 1;
  const [line1, line2, translit, verse, meaning] = KURAL_ROWS[i];
  const chapter = Math.floor(i / 10) + 1;
  const paal = PAALS.find((p) => chapter <= p.upTo)!.paal;
  return { number: i + 1, line1, line2, translit, verse, meaning, chapter, paal };
}

export function chapterName(chapter: number) {
  return STUDY_CHAPTERS[chapter];
}

const STUDY_POOL: number[] = Object.keys(STUDY_CHAPTERS)
  .map(Number)
  .flatMap((ch) => Array.from({ length: 10 }, (_, k) => (ch - 1) * 10 + k + 1));

/** Local calendar day number, so the kural changes at local midnight. */
export function dayNumber(d = new Date()) {
  return Math.floor(Date.UTC(d.getFullYear(), d.getMonth(), d.getDate()) / 86400000);
}

/** Kural of the day. 37 is coprime with the pool size, so all 140 appear before any repeats. */
export function kuralOfDay(d = new Date()): Kural {
  const idx = ((dayNumber(d) * 37) % STUDY_POOL.length + STUDY_POOL.length) % STUDY_POOL.length;
  return getKural(STUDY_POOL[idx]);
}

export function randomKural(exclude?: number): Kural {
  let n = 1 + Math.floor(Math.random() * KURAL_COUNT);
  if (n === exclude) n = (n % KURAL_COUNT) + 1;
  return getKural(n);
}

/** Plain-text search over Tamil, transliteration and English. Returns kural numbers. */
export function searchKurals(query: string, limit = 60): number[] {
  const q = query.trim().toLowerCase();
  if (!q) return [];
  const asNum = Number(q);
  if (Number.isInteger(asNum) && asNum >= 1 && asNum <= KURAL_COUNT) return [asNum];
  const out: number[] = [];
  for (let i = 0; i < KURAL_COUNT && out.length < limit; i++) {
    const r = KURAL_ROWS[i];
    if (r[0].includes(query.trim()) || r[1].includes(query.trim()) || r[2].toLowerCase().includes(q) || r[3].toLowerCase().includes(q) || r[4].toLowerCase().includes(q)) {
      out.push(i + 1);
    }
  }
  return out;
}

export function shareText(k: Kural) {
  return `திருக்குறள் ${k.number}\n\n${k.line1}\n${k.line2}\n\n${k.meaning}\n\n— Thiruvalluvar · via Vidya`;
}

// ── Sayings ────────────────────────────────────────────────────────────────

export interface Saying {
  ta: string;
  en: string;
  source: 'aathichudi' | 'proverb';
}

const A = (ta: string, en: string): Saying => ({ ta, en, source: 'aathichudi' });
const P = (ta: string, en: string): Saying => ({ ta, en, source: 'proverb' });

export const SAYINGS: Saying[] = [
  A('ஊக்கமது கைவிடேல்', 'Never let go of your enthusiasm.'),
  P('எறும்பு ஊறக் கல்லும் தேயும்', 'Where ants keep crawling, even a stone wears away. Steady effort wins.'),
  A('ஓதுவது ஒழியேல்', 'Never stop learning.'),
  A('இளமையில் கல்', 'Learn while you are young.'),
  P('சிறுதுளி பெரு வெள்ளம்', 'Small drops make a great flood. Little daily efforts add up.'),
  A('எண் எழுத்து இகழேல்', 'Never look down on numbers and letters.'),
  A('செய்வன திருந்தச் செய்', 'Whatever you do, do it well.'),
  P('கற்றது கைமண் அளவு, கல்லாதது உலகளவு', 'What we have learned is a handful of sand; what we have not is the size of the world.'),
  A('சோம்பித் திரியேல்', 'Do not wander about lazily.'),
  A('கேள்வி முயல்', 'Make the effort to learn by listening and asking.'),
  P('அறிவே ஆற்றல்', 'Knowledge is power.'),
  A('நூல் பல கல்', 'Read many books.'),
  A('பருவத்தே பயிர் செய்', 'Sow in the right season. Do each thing at its right time.'),
  P('யானைக்கும் அடி சறுக்கும்', 'Even an elephant slips. One mistake does not make you weak; get up and carry on.'),
  A('தூக்கி வினை செய்', 'Think it through, then act.'),
  A('பேதைமை அகற்று', 'Remove ignorance.'),
  P('ஏட்டுச் சுரக்காய் கறிக்கு ஆகுமா?', 'Can a pumpkin written on paper make a curry? Practise what you learn.'),
  A('மனம் தடுமாறேல்', 'Do not let your mind waver.'),
  A('அனந்தல் ஆடேல்', 'Do not oversleep.'),
  A('நன்மை கடைப்பிடி', 'Hold on to what is good.'),
  A('அறம் செய விரும்பு', 'Love to do what is right.'),
  A('ஆறுவது சினம்', 'Anger is meant to cool down.'),
  A('கண்டொன்று சொல்லேல்', 'Do not say anything other than what you saw.'),
  A('ஞயம்பட உரை', 'Speak pleasantly.'),
  A('தந்தை தாய்ப் பேண்', 'Care for your father and mother.'),
  A('நன்றி மறவேல்', 'Never forget a kindness done to you.'),
  A('குணமது கைவிடேல்', 'Never give up good character.'),
  A('சான்றோர் இனத்து இரு', 'Stay in the company of the wise.'),
  A('சேரிடம் அறிந்து சேர்', 'Choose carefully the company you join.'),
  A('தொன்மை மறவேல்', 'Do not forget your heritage.'),
  A('நேர்பட ஒழுகு', 'Live straight and honest.'),
  A('நோய்க்கு இடம் கொடேல்', 'Give no room to illness. Look after your health.'),
  A('பெரியாரைத் துணைக் கொள்', 'Seek the support of wise elders.'),
  A('மேன்மக்கள் சொல் கேள்', 'Listen to the words of noble people.'),
  A('மொழிவது அற மொழி', 'Speak clearly and without doubt.'),
];

export const SAYING_SOURCE: Record<Saying['source'], string> = {
  aathichudi: 'ஆத்திசூடி · Avvaiyar',
  proverb: 'பழமொழி · Tamil proverb',
};

/** Saying of the day. 8 is coprime with the list length (35), so all appear before a repeat. */
export function sayingOfDay(d = new Date()): Saying {
  const n = SAYINGS.length;
  return SAYINGS[((dayNumber(d) * 8) % n + n) % n];
}
