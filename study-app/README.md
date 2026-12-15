# Vidya: Study like it's an art

An immersive study companion for **CBSE students in Classes 8 and 9**, built around the new **NCERT** textbooks. Built with React Native and Expo (SDK 58) for Android and iOS, with a web build for previews.

> विद्या (*vidya*): knowledge.

## New in 2.0 and 2.1

- **Daily wisdom (திருக்குறள்):** a kural of the day on the Today screen, drawn from 14 chapters on learning, effort and courage (கல்வி, ஊக்கமுடைமை, ஆள்வினையுடைமை, இடுக்கண் அழியாமை…). Words rise into place one by one inside a living gold border. Full screen with transliteration, Pope's English verse and the Drew & Lazarus meaning; save, share, shuffle, and search all 1,330 kurals by Tamil, English or number. +5 XP the first time each day.
- **Saying of the day:** an Aathichudi line (ஆத்திசூடி, Avvaiyar) or a Tamil proverb (பழமொழி) with its meaning.
- **Daily challenge:** 5 questions a day from the student's own chapters (leaning on what they're learning now), 25-second timer, combo streaks, confetti, +25 XP bonus, then unlimited practice rounds.
- **Mistake book:** every wrong quiz or challenge answer is kept; get it right twice in a row and it leaves the book.
- **Syllabus 2026-27:** Class 9 Social Science (*Understanding Society: India and Beyond*, Part 1) and English (*Kaveri*) added as core subjects; Ganita Manjari Part 2 confirmed; 20 Social Science flashcards and 13 questions.
- **Motion:** confetti bursts, light sweeps across hero cards, count-up numbers, a breathing streak flame, shaking wrong answers and popping right ones, a spinning challenge orb, flip-in kurals.
- **NCERT Library:** every Class 8 and 9 NCERT textbook (23 books: Science, Maths, Social Science, English, Hindi, Sanskrit, Urdu, Arts, PE, Skill/Vocational) as animated covers that open the official free book on ncert.nic.in, plus an "NCERT book" button on each subject. The PDFs are NCERT's copyright, so they're linked, not bundled. Edit `src/data/books.ts` to change links.
- 4 new achievements: Valluvar's Student, Kural Collector, Daily Champion, Flawless.

## What's inside

| Area | Highlights |
|---|---|
| **Onboarding** | 5-step animated flow: name → class (8 or 9) → daily goal and exam countdown → personalised subject summary |
| **Today** | Daily-goal ring, streak, exam countdown, cards due, level/XP bar, "continue learning", today's plan, daily quote |
| **Learn** | Full NCERT chapter map for each subject, per-chapter status (Not started → Learning → Revising → Mastered), mastery rings, custom subjects (English, SST, Hindi, CS…) |
| **Chapter hub** | Status stepper, memory-strength meter, and one-tap Focus / Flashcards / Quiz / Ask-tutor, plus notes and cards for that chapter |
| **Focus mode** | Full-screen breathing orb, Pomodoro / Deep work / Flow presets, long break every 4th round, generated soundscapes (rain, brown noise, ocean, night), keep-awake, background audio, tab bar hidden while focusing |
| **Flashcards** | Spaced repetition (SM-2 family, Again/Hard/Good/Easy with interval previews), 3D flip, "again" cards come back in the same session, ~130 seeded Class 8–9 cards |
| **Quizzes** | Curated exam-style MCQ bank (~90 questions) plus questions generated from the student's own flashcards; instant feedback, explanations, mistake review |
| **AI Tutor** | Chat with markdown rendering, chapter context, starter prompts. **Demo mode** works offline from the built-in content; **Cloud mode** calls Claude through a secure Supabase Edge Function |
| **Planner** | Week strip, tasks (Learn / Revise / Practice / Homework / Test), **Smart plan** built from due cards, weakest subject and chapters being revised; extra exam countdowns |
| **Progress** | XP and 10 level titles, 12 achievements, streaks, 15-week heatmap, 7-day card forecast, time by subject, quiz accuracy |
| **Accounts & sync** | Optional Supabase email accounts with offline-first, last-write-wins sync across devices; JSON backup export |

## Design system: "Midnight Aurora"

- A dark, low-glare palette with slowly drifting aurora light fields, frosted-glass cards and a gradient accent per subject.
- **Sora** for headings and **Inter** for body text.
- Spring physics on every press, with haptics (tick, soft, firm, success).
- Reanimated layout and entrance animations, and celebration toasts for XP, level-ups and achievements.
- Tokens live in `src/theme/tokens.ts`, components in `src/ui/`.

## Install the Android app (APK)

Download `Vidya-2.1.0.apk` (built by the *Vidya app* GitHub workflow) and open it on an Android phone (Android 7.0+). Allow "Install unknown apps" for your browser or file manager when asked.

To build it yourself:

```bash
npx expo prebuild --platform android
cd android && ./gradlew assembleRelease   # → android/app/build/outputs/apk/release/app-release.apk
```

For Play Store releases, use EAS: `npx eas-cli@latest build -p android --profile production` (signs with your own upload key).

## Run it

```bash
cd study-app
npm install
npx expo start          # press i / a for simulator, or scan with a dev build
npm run check           # typecheck + lint
```

The app uses native modules beyond Expo Go's set (audio background mode, etc.), so use a **development build**: `npx expo run:ios` / `npx expo run:android`, or `npx eas-cli@latest build --profile development`.

## Enable accounts, sync and the cloud tutor (optional)

1. Create a Supabase project (Mumbai `ap-south-1` is closest to students in India).
2. Apply the schema: `supabase db push`, or paste `supabase/migrations/20261122000000_vidya_init.sql` into the SQL editor. It creates `profiles`, `sync_records` and `tutor_usage` with row-level security, plus the `push_records()` and `bump_tutor_usage()` functions.
3. Copy `.env.example` to `.env.local` and set `EXPO_PUBLIC_SUPABASE_URL` and `EXPO_PUBLIC_SUPABASE_ANON_KEY`.
4. Deploy the AI tutor:
   ```bash
   supabase secrets set ANTHROPIC_API_KEY=sk-ant-...
   supabase functions deploy tutor
   ```
   Optional secrets: `TUTOR_MODEL` (default `claude-opus-5-5`), `TUTOR_EFFORT` (`low` / `medium` / `high`, default `medium`), `TUTOR_DAILY_LIMIT` (default 60 messages per student per day).
5. In the app: **Settings → AI Tutor → Cloud AI**.

The AI key never ships inside the app. The function verifies the student's Supabase session, rate-limits per student, and caches its system prompt. It also enables server-side refusal fallbacks (`fallbacks: "default"`), so a safety refusal is retried on a fallback model. Remove that parameter in `supabase/functions/tutor/index.ts` if you don't want it.

## Syllabus notes

- **Class 8:** new NCF-2023 books, *Curiosity* (Science) and *Ganita Prakash* Parts 1–2 (Maths).
- **Class 9:** new 2026-27 books (checked 15 Dec 2026): *Exploration* (Science, 13 chapters), *Ganita Manjari* Parts 1–2 (Maths, 14 chapters), *Understanding Society: India and Beyond* Part 1 (Social Science, 9 chapters) and *Kaveri* (English, 8 units). Social Science Part 2 came out in late September 2026 but its chapter list couldn't be confirmed, so students add those chapters with **Add subject**. Chapter 6 of Social Science is marked **"Verify syllabus"** because sources name it differently.
- **Thirukkural:** Tamil text from the open tk120404/thirukkural dataset, spot-checked against Project Madurai. English verse by G. U. Pope (1886) and meanings by Drew & Lazarus, both public domain. Regenerate with `python3 scripts/gen_kural.py thirukkural.json src/data/kural-rows.ts`.
- New collections (wisdom, favourites, mistakes, challenges) stay on the device; cloud sync covers the original ones.
- Exam dates are tentative defaults. Students can edit them anytime.

Edit `src/data/syllabus.ts` to update chapters. Flashcards and quiz questions are in `src/data/content.ts`.

## Project map

```
src/app/            screens (Expo Router): (tabs)/, onboarding, chapter, review, quiz, planner, settings…
src/ui/             design-system components (Glass, Button, Ring, Aurora, Celebrations…)
src/theme/          design tokens
src/store/          zustand store (persisted, offline-first) + selectors
src/lib/            srs, progress/XP, planner, sync, tutor, supabase, dates
src/data/           NCERT syllabus + seed content
supabase/           SQL migration + tutor Edge Function
scripts/            procedural app-icon and soundscape generators
```
