# Careva+ CRM

A home health care CRM for Careva+ that adapts to any company you add — patients, enquiries, caregivers, visits, care plans, billing and payroll, plus contacts, a sales pipeline, quotes and reporting. Built with React 19, TypeScript, Tailwind CSS and Supabase; installable as a full offline-capable **PWA**, and packaged as a native Android app with Capacitor. The interface uses an Apple-style "liquid glass" look — frosted, translucent panels with soft motion throughout.

## Built for home health care, and for any company you add

Careva+ CRM is a home health care CRM first: patients, enquiries, caregivers, shifts, visits, care plans, billing and payroll in one place. Each **company** on the device has its own industry, colour, logo, words and modules, so the whole interface changes when you switch company. Pick **Home health care**, **Cosmetics & retail** or **General sales CRM** when you add a company, and change anything later in Settings.

## What's inside

### Home health care

| Module | Highlights |
|---|---|
| **Home** | Today's visits, patients under care, money to collect, billing per day, enquiries to follow up, staff on duty, tasks, documents about to expire |
| **Patients** | Full patient record (age, blood group, conditions, allergies, mobility, family contact, referring doctor), with tabs for care plan, assignments, visits with vitals, billing, documents and notes. Call and WhatsApp in one tap |
| **Enquiries** | Lead IDs from L-1001, board and list views, follow-up dates with overdue badges, quoted rate, source and referral partner, and **Start care** to turn an enquiry into a patient |
| **Schedule** | Week strip and day agenda of nursing, physio, doctor and lab visits; check in, check out with vitals (BP, pulse, temperature, SpO₂, sugar, weight), mark missed; live-in shifts on duty |
| **Assignments** | A caregiver (or a pair for 24-hour care) placed with a patient: shift type, dates, daily rate, and the margin against the caregiver's pay |
| **Care plans** | Diagnosis, goals, medicines with dose and timing, daily care activities, diet, precautions and a review date |
| **Caregivers** | Nurses, caretakers and therapists with role, qualification, languages, pay per day, availability and ID / police / certificate verification |
| **Billing** | Bill days straight from an assignment, issue, record part or full payments (UPI, cash, bank, card, cheque), overdue tracking, print, and a WhatsApp summary to the family |
| **Payroll** | Works out each caregiver's days for the month from their assignments, with advances and deductions, then mark paid |
| **Hiring** | Applicants from WorkIndia, referrals and walk-ins on a stage board; **Hire** adds them to caregivers |
| **Referral partners** | Doctors, hospitals, pharmacies and networks, with how many enquiries each sends and how many start care |
| **Documents** | Prescriptions, discharge summaries, Aadhaar, police verification and certificates tracked with expiry dates and a link to the file in Google Drive |

### Sales and everything else

| Module | Highlights |
|---|---|
| **Contacts, Companies, Deals** | Directory, record pages with activity timeline and tasks, drag-and-drop pipeline |
| **Tasks & Calendar** | Calls, visits and follow-ups with priorities and a month view |
| **Products, Quotes & Invoices** | Price catalog, quote builder, quote → invoice |
| **Email, WhatsApp & SMS** | Messages open in the phone's own apps and are logged on the record |
| **Reports** | Revenue trend and team performance |
| **Settings** | Company and branding (name, tagline, logo, colour), industry, modules on or off, the words used on screen, pick-lists (services, areas, sources, roles), business details and GSTIN for invoices, team roles, and the list of companies on this device |
| **Backup & Restore** | One-tap backup of the open company to a JSON file, restore on any device |
| **Search** | <kbd>⌘K</kbd> / <kbd>Ctrl K</kbd> Spotlight-style search across patients, caregivers, enquiries and more |

## Design system

An Apple iOS 26 style **Liquid Glass** interface: a floating glass sidebar on desktop, a floating capsule tab bar on phones, bottom sheets with a grabber, large titles, segmented controls, inset grouped lists and the system San Francisco font where available. The whole palette is derived from the company's accent colour at runtime (`src/lib/theme.ts`), so every company looks like its own app. Tokens and glass materials live in `src/index.css` (`.glass-chrome`, `.glass-dock`, `.glass-lens`, `.ios-list`, `.large-title`); the UI kit is in `src/ui/`. Respects `prefers-reduced-motion`.

### How companies and industries work

- `src/types/workspace.ts` — the settings each company carries.
- `src/industry/packs.ts` — the three industry packs (words, modules, services, areas, sources, roles, default colour and tax).
- `src/store/index.ts` — the open company plus the others on the device; switching swaps them whole. Stored data from earlier versions is moved into a home health company automatically.
- `src/components/nav.ts` — the sidebar, tab bar, search and "New" menu are built from the open company's modules and words.
- `supabase/migrations/20261201000000_home_health.sql` — the matching cloud tables for when sync is switched on (not applied anywhere yet).

## Install as a PWA

The app is a fully offline-capable Progressive Web App (via `vite-plugin-pwa`): the production build precaches the app shell, so after the first load it keeps working with no connection (on top of its local-first data store). Open the deployed site in Chrome/Edge/Safari and use "Install app" / "Add to Home Screen" — or accept the in-app install banner that appears automatically once the browser considers the app installable. The service worker auto-updates and prompts to refresh when a new version is deployed. It is skipped entirely inside the native Android shell below, which ships the bundle directly.

## Run it

```bash
cd crm-app
npm install
npm run dev        # http://localhost:5173
npm run build      # production build
npm run lint        # oxlint
```

There is **no demo data**. On first launch a short welcome screen asks for your name and company name, then creates an empty workspace with you as Admin and a ready-made 6-stage sales pipeline (or restores a backup file instead). A **Get started** checklist on the dashboard walks through adding the first contact, company, deal and products. Everything is stored on the device (local-first, fully offline); Settings → **Back up now** exports the whole workspace so it can be restored on another phone.

## Enable multi-user accounts & cloud sync (optional)

1. Create a Supabase project.
2. Apply the schema: `supabase db push`, or paste `supabase/migrations/20261123000000_careva_crm_init.sql` into the SQL editor. It creates `organizations`, `profiles` and every business table (companies, contacts, pipelines, stages, deals, tasks, activities, products, quotes, invoices, message_log) — all row-level-security-scoped to one organization per company account, with roles (`admin` / `executive` / `sales_rep`) enforced in policy.
3. Copy `.env.example` to `.env.local` and set `VITE_SUPABASE_URL` / `VITE_SUPABASE_ANON_KEY`.
4. The first person to sign up calls `bootstrap_organization(org_name, your_name)` — this creates their organization, makes them its Admin, and seeds a default 6-stage pipeline. Admins invite teammates by adding a row to `invites` (`org_id`, `email`, `role`); the moment that email signs up, a trigger attaches them to the right organization and role automatically — no email-sending infrastructure required.

The current build code (`src/store`) runs fully offline-first against local storage; wiring the UI to Supabase reads/writes is the next step once a project is provisioned — the schema, RLS and bootstrap/invite flow above are ready and tested (validated with PGlite: multi-tenant isolation, the bootstrap flow and the invite trigger all verified).

## Install the Android app (APK)

Download `careva-crm-1.0.0.apk` and open it on an Android phone (Android 7.0+). Allow "Install unknown apps" for your browser or file manager when asked. If a pre-release test build is installed, uninstall it first.

This is a real native app, not a bookmarked website: edge-to-edge status bar, the hardware/gesture back button navigates the app (and exits on the root screen), task-due reminders fire as real OS notifications scheduled with `@capacitor/local-notifications` (they arrive even if the app is closed), key actions get a light haptic tap, the keyboard resizes the layout instead of covering inputs, and there's no pinch-to-zoom, pull-to-refresh or browser-style text-selection on buttons/nav. All of this (`src/lib/native.ts`, `src/lib/notifications.ts`) is gated behind a Capacitor native-platform check, so the same codebase still behaves like a normal installable PWA in a browser.

To build it yourself (uses [Capacitor](https://capacitorjs.com), which wraps the web build in a native WebView shell):

```bash
npm run build
npx cap sync android     # copies dist/ into the native project
cd android && ./gradlew assembleRelease
# → android/app/build/outputs/apk/release/app-release.apk
```

The native `android/` project (and its generated icons/splash) is not committed — it's regenerated on demand:

```bash
npx cap add android
python3 scripts/generate-icon.py          # writes assets-src/*.png and public/icons/*.png (PWA + native)
cp assets-src/icon-1024.png resources/icon.png
cp assets-src/android-foreground.png resources/icon-foreground.png
cp assets-src/android-background.png resources/icon-background.png
cp assets-src/splash.png resources/splash.png resources/splash-dark.png
npx @capacitor/assets generate --android
```

## Google Play release

The Play Store upload is an Android App Bundle signed with the **upload key** (`android-sign/careva-crm-upload.jks`, alias `upload` — never committed; keep it and its password safe, Play App Signing re-signs the app for distribution):

```bash
npm run build && npx cap sync android
# bump versionCode (+1 every upload) and versionName in android/app/build.gradle
cd android && ./gradlew bundleRelease assembleRelease
jarsigner -keystore ../android-sign/careva-crm-upload.jks -sigalg SHA256withRSA -digestalg SHA-256 \
  app/build/outputs/bundle/release/app-release.aab upload
```

Store listing assets live in `store-listing/` (512×512 icon, 1024×500 feature graphic, six 1080×1920 phone screenshots; `store-listing/source/feature-graphic.html` is the editable source). The privacy policy is [`PRIVACY.md`](PRIVACY.md). The full feature walkthrough and step-by-step Play Console guide (listing text, Data safety and content-rating answers) is in [`docs/Careva-CRM-Features-Guide-Thanglish.pdf`](docs/Careva-CRM-Features-Guide-Thanglish.pdf).

## Project map

```
src/
  App.tsx              router
  components/           app shell (sidebar, topbar, command palette), shared record widgets
  ui/                    design-system kit (Button, Card, DataTable, Drawer, Modal, Toasts…)
  pages/                one folder per module (contacts, companies, deals, tasks, calendar,
                         products, quotes, invoices, reports, settings)
  store/                 zustand store (persisted, offline-first) + selectors
  lib/                   formatting, ids, workspace setup, backup/restore, native shell, stats, status maps
  types/                 the whole CRM data model
supabase/
  migrations/             SQL schema + RLS + bootstrap/invite flow for cloud accounts
scripts/
  generate-icon.py        procedural app-icon generator (navy/gold crown)
store-listing/            Play Store icon, feature graphic, screenshots
docs/                     Thanglish features & Play Store publishing guide (PDF + HTML source)
PRIVACY.md                privacy policy (linked from Settings and the Play listing)
```
