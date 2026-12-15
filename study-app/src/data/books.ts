/**
 * NCERT textbooks for Classes 8 and 9 (2026-27), linked to NCERT's own free e-textbook pages.
 *
 * NCERT holds the copyright in its textbooks and has warned against unauthorised copies, so
 * Vidya does not bundle the PDFs. Each book opens on ncert.nic.in, where it is free to read
 * and download chapter by chapter.
 *
 * Book page codes come from published lists (checked 15 Dec 2026): a Free Press Journal report
 * (Class 9 Science, Maths Part 1, English, Sanskrit), Future Topper (Class 9 Arts, PE, Skill,
 * Urdu), and school library lists (Class 8). NCERT's site could not be reached from the build
 * machines to test them. Books without a confirmed code open NCERT's book chooser with a hint.
 */
import type { ClassLevel } from './syllabus';

export interface NcertBook {
  id: string;
  classLevel: ClassLevel;
  subject: string;
  title: string;
  part?: string;
  /** NCERT book code and chapter count for textbook.php?<code>=0-<chapters>. */
  code?: string;
  chapters?: number;
  /** Syllabus subject this book belongs to, e.g. "c9-science". */
  subjectId?: string;
  /** Shown when the book opens NCERT's chooser instead of its own page. */
  hint?: string;
  icon: string;
  colors: [string, string];
}

export const NCERT_CHOOSER = 'https://ncert.nic.in/textbook.php';

const B = (b: NcertBook) => b;
const SCI: [string, string] = ['#3FE0B8', '#1E7F8C'];
const MATH: [string, string] = ['#A07CFF', '#5B47E0'];
const SST: [string, string] = ['#FFB84D', '#E0663D'];
const ENG: [string, string] = ['#FF7BA6', '#C2457A'];
const HIN: [string, string] = ['#FF8A5B', '#C24B2E'];
const SKT: [string, string] = ['#F5D36B', '#B8862F'];
const ART: [string, string] = ['#7BD3FF', '#3D7BE0'];
const PE: [string, string] = ['#6BE38A', '#2E9E58'];
const SKL: [string, string] = ['#B0B8D8', '#5D6890'];
const URD: [string, string] = ['#9BE0D0', '#3B8F84'];

export const NCERT_BOOKS: NcertBook[] = [
  // ── Class 9 ──
  B({ id: 'c9-exploration', classLevel: 9, subject: 'Science', title: 'Exploration', code: 'iesc1', chapters: 13, subjectId: 'c9-science', icon: 'flask', colors: SCI }),
  B({ id: 'c9-gm1', classLevel: 9, subject: 'Mathematics', title: 'Ganita Manjari', part: 'Part 1', code: 'iemh1', chapters: 8, subjectId: 'c9-maths', icon: 'shapes', colors: MATH }),
  B({ id: 'c9-gm2', classLevel: 9, subject: 'Mathematics', title: 'Ganita Manjari', part: 'Part 2', subjectId: 'c9-maths', hint: 'Class 9 › Mathematics › Ganita Manjari Part 2', icon: 'shapes', colors: MATH }),
  B({ id: 'c9-us1', classLevel: 9, subject: 'Social Science', title: 'Understanding Society: India and Beyond', part: 'Part 1', subjectId: 'c9-social', hint: 'Class 9 › Social Science › Part 1', icon: 'earth', colors: SST }),
  B({ id: 'c9-us2', classLevel: 9, subject: 'Social Science', title: 'Understanding Society: India and Beyond', part: 'Part 2', subjectId: 'c9-social', hint: 'Class 9 › Social Science › Part 2', icon: 'earth', colors: SST }),
  B({ id: 'c9-kaveri', classLevel: 9, subject: 'English', title: 'Kaveri', code: 'iebe1', chapters: 8, subjectId: 'c9-english', icon: 'reader', colors: ENG }),
  B({ id: 'c9-ganga', classLevel: 9, subject: 'Hindi', title: 'Ganga', hint: 'Class 9 › Hindi › Ganga', icon: 'language', colors: HIN }),
  B({ id: 'c9-sharada', classLevel: 9, subject: 'Sanskrit', title: 'Sharada', code: 'ihsh1', chapters: 16, icon: 'book', colors: SKT }),
  B({ id: 'c9-madhurima', classLevel: 9, subject: 'Arts', title: 'Madhurima', code: 'iemr1', chapters: 17, icon: 'color-palette', colors: ART }),
  B({ id: 'c9-khel', classLevel: 9, subject: 'Physical Education', title: 'Khel Praveen', code: 'iehp1', chapters: 6, icon: 'football', colors: PE }),
  B({ id: 'c9-kaushal', classLevel: 9, subject: 'Skill Education', title: 'Kaushal Vikas', code: 'iekv1', chapters: 12, icon: 'construct', colors: SKL }),
  B({ id: 'c9-jamuna', classLevel: 9, subject: 'Urdu', title: 'Jamuna', code: 'iuju1', chapters: 15, icon: 'language', colors: URD }),
  // ── Class 8 ──
  B({ id: 'c8-curiosity', classLevel: 8, subject: 'Science', title: 'Curiosity', code: 'hecu1', chapters: 13, subjectId: 'c8-science', icon: 'flask', colors: SCI }),
  B({ id: 'c8-gp1', classLevel: 8, subject: 'Mathematics', title: 'Ganita Prakash', part: 'Part 1', code: 'hegp1', chapters: 7, subjectId: 'c8-maths', icon: 'shapes', colors: MATH }),
  B({ id: 'c8-gp2', classLevel: 8, subject: 'Mathematics', title: 'Ganita Prakash', part: 'Part 2', code: 'hegp2', chapters: 7, subjectId: 'c8-maths', icon: 'shapes', colors: MATH }),
  B({ id: 'c8-es1', classLevel: 8, subject: 'Social Science', title: 'Exploring Society: India and Beyond', part: 'Part 1', code: 'hees1', chapters: 7, icon: 'earth', colors: SST }),
  B({ id: 'c8-es2', classLevel: 8, subject: 'Social Science', title: 'Exploring Society: India and Beyond', part: 'Part 2', hint: 'Class 8 › Social Science › Part 2', icon: 'earth', colors: SST }),
  B({ id: 'c8-poorvi', classLevel: 8, subject: 'English', title: 'Poorvi', code: 'hepr1', chapters: 5, icon: 'reader', colors: ENG }),
  B({ id: 'c8-malhar', classLevel: 8, subject: 'Hindi', title: 'Malhar', code: 'hhml1', chapters: 10, icon: 'language', colors: HIN }),
  B({ id: 'c8-deepakam', classLevel: 8, subject: 'Sanskrit', title: 'Deepakam', code: 'hsde1', chapters: 17, icon: 'book', colors: SKT }),
  B({ id: 'c8-khel', classLevel: 8, subject: 'Physical Education', title: 'Khel Yatra', code: 'heky1', chapters: 6, icon: 'football', colors: PE }),
  B({ id: 'c8-kaushal', classLevel: 8, subject: 'Vocational Education', title: 'Kaushal Bodh', code: 'hekb1', chapters: 8, icon: 'construct', colors: SKL }),
  B({ id: 'c8-khayal', classLevel: 8, subject: 'Urdu', title: 'Khayal', code: 'huky1', chapters: 14, icon: 'language', colors: URD }),
];

export function bookUrl(b: NcertBook) {
  return b.code && b.chapters ? `${NCERT_CHOOSER}?${b.code}=0-${b.chapters}` : NCERT_CHOOSER;
}

export function booksFor(level: ClassLevel) {
  return NCERT_BOOKS.filter((b) => b.classLevel === level);
}

export function booksForSubject(subjectId: string) {
  return NCERT_BOOKS.filter((b) => b.subjectId === subjectId);
}
