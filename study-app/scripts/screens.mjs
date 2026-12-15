// Screen test for Vidya's web build: serves dist/, seeds a Class 9 student, visits the key
// screens at phone size, plays one challenge question, and fails on any page error.
// Usage: node scripts/screens.mjs <distDir> <outDir>
import { createServer } from 'node:http';
import { readFile, mkdir } from 'node:fs/promises';
import { extname, join } from 'node:path';
import { chromium } from 'playwright';

const [dist, out] = process.argv.slice(2);
await mkdir(out, { recursive: true });
const types = { '.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css', '.png': 'image/png', '.ttf': 'font/ttf', '.json': 'application/json', '.ico': 'image/x-icon', '.wav': 'audio/wav' };
const server = createServer(async (req, res) => {
  const path = decodeURIComponent(new URL(req.url, 'http://x').pathname);
  try {
    const body = await readFile(join(dist, path));
    res.writeHead(200, { 'content-type': types[extname(path)] ?? 'application/octet-stream' });
    res.end(body);
  } catch {
    res.writeHead(200, { 'content-type': 'text/html' });
    res.end(await readFile(join(dist, 'index.html')));
  }
}).listen(4173);

const now = Date.now();
const day = (d) => { const x = new Date(now + d * 86400000); return x.toISOString().slice(0, 10); };
const state = {
  state: {
    profile: { name: 'Student', classLevel: 9, dailyGoalMin: 60, examName: 'Half-yearly exams', examDate: day(40), hue: 260, createdAt: now - 9e8, updatedAt: now },
    data: {
      progress: { 'c9-maths-10': { id: 'c9-maths-10', status: 'learning', confidence: 2, lastStudied: now - 3e6, updatedAt: now } },
      days: { [day(-1)]: { id: day(-1), focusMin: 45, cards: 12, questions: 10, correct: 8, xp: 210, updatedAt: now } },
      favourites: { k391: { id: 'k391', number: 391, at: now, updatedAt: now } },
      mistakes: {
        'c9-social-3-q1': { id: 'c9-social-3-q1', chapterId: 'c9-social-3', subjectId: 'c9-social', q: 'Most weather happens in the', options: ['Stratosphere', 'Troposphere', 'Mesosphere', 'Thermosphere'], answer: 1, explain: 'The troposphere is the lowest layer and holds most water vapour.', wrong: 2, rightStreak: 0, lastAt: now, updatedAt: now },
      },
    },
  },
  version: 1,
};

const browser = await chromium.launch();
const page = await browser.newPage({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 2 });
const errors = [];
page.on('pageerror', (e) => errors.push(String(e)));
page.on('console', (m) => { if (m.type() === 'error' && !/favicon|Failed to load resource/.test(m.text())) errors.push(m.text()); });
await page.goto('http://localhost:4173/');
await page.evaluate((s) => localStorage.setItem('vidya-store-v1', JSON.stringify(s)), state);

const shots = [
  ['01-today', '/', 'Daily wisdom'],
  ['02-wisdom', '/wisdom', 'Saying of the day'],
  ['03-kural-391', '/kural/391', 'திருக்குறள் 391'],
  ['04-challenge', '/challenge', 'Start the challenge'],
  ['05-mistakes', '/mistakes', 'Mistake book'],
  ['06-learn', '/learn', 'Social Science'],
  ['09-library', '/library', 'NCERT Library'],
  ['10-subject-science', '/subject/c9-science', 'NCERT book'],
];
for (const [name, url, text] of shots) {
  await page.goto('http://localhost:4173' + url);
  await page.getByText(text, { exact: false }).first().waitFor({ timeout: 20000 });
  await page.waitForTimeout(2200);
  await page.screenshot({ path: join(out, name + '.png') });
  if (name === '01-today' || name === '02-wisdom') await page.screenshot({ path: join(out, name + '-full.png'), fullPage: true });
  console.log('shot', name);
}
// play: start the challenge and answer the first question
await page.goto('http://localhost:4173/challenge');
await page.getByText('Start the challenge').first().click();
await page.getByText('1/5').first().waitFor({ timeout: 10000 });
await page.waitForTimeout(900);
await page.screenshot({ path: join(out, '07-challenge-question.png') });
await page.getByText('A', { exact: true }).first().click();
await page.waitForTimeout(900);
await page.screenshot({ path: join(out, '08-challenge-answered.png') });
// search
await page.goto('http://localhost:4173/wisdom');
await page.getByPlaceholder('Search Tamil').fill('learning');
await page.waitForTimeout(800);
const rows = await page.getByText('Learning', { exact: false }).count();
console.log('search rows mentioning learning:', rows);

await browser.close();
server.close();
if (errors.length) {
  console.error('Page errors:\n' + errors.join('\n'));
  process.exit(1);
}
console.log('screens OK');
