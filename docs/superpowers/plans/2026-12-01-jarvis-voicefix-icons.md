# Jarvis 5.1 Implementation Plan: voice check, visible errors, icons

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:subagent-driven-development. Steps use checkbox (`- [ ]`) syntax.

**Goal:** Diagnose and fix Jarvis not speaking or listening on the owner's Oppo, set the designed ElevenLabs voice as the default, and replace every emoji with professional vector icons.

**Architecture:**
- A pure `VoiceCheck` model plus Android probes feed a new `VoiceCheckActivity`.
- A process-wide `VoiceStatus` collects speaker and recogniser failures, and the screens observe it.
- The mic-input fallback logic lives in pure `SttFallback`.
- Icons are VectorDrawables in `res/drawable/ic_*.xml`, applied through `Ui` helpers.

**Tech Stack:** existing Gradle Android app (Java), JUnit 4.

**Spec:** `docs/superpowers/specs/2026-12-01-jarvis-voicefix-icons-design.md`

## Global Constraints

- Package `com.carevaplus.jarvis`, same signing key (`JARVIS_KEYSTORE`, alias `jarvis`, password `jarvis-careva`).
- `versionCode 6`, `versionName "5.1"`, minSdk 26, targetSdk 34.
- Default `eleven_voice` is exactly `GFuMVg9WzHPrWW0O4uDg`.
- No emoji or pictographic Unicode symbol may remain in UI strings under `app/src/main/java` or `res`:
  - covered ranges: U+1F300–1FAFF, U+2600–27BF, U+2190–21FF, U+25A0–25FF, U+2300–23FF, U+2B50, plus ✓ ✗ ✕;
  - "•" bullets in Markdown are allowed.
- No device or emulator is available. Use JVM tests, plus an owner checklist in the report.

## Review Focus

1. The phone has no TTS engine: the Voice check shows a fail row with the install fix, and chat shows the one-time note. Test: `VoiceCheckTest.noEngineFailsWithInstallFix` (Task 1).
2. The recogniser rejects the language extras: the second attempt is plain. Test: `SttFallbackTest.quickCancelRetriesPlainOnce` (Task 1).
3. The same error is not shown repeatedly. Test: `VoiceStatusTest.sameReasonReportedOnce` (Task 1).
4. A chat history stored with the old "📷 " prefix still renders with the camera icon. Test: `ChatIconsTest.legacyPhotoPrefix` (Task 2).
5. A guard fails the build if any emoji creeps back in. Test: `NoEmojiTest` scans the source tree (Task 2).

---

### Task 1: Voice check, visible voice errors, mic fallback, default voice

**Files:**
- Create: `VoiceCheck.java` (pure), `VoiceCheckActivity.java`, `VoiceStatus.java` (pure singleton with listener), `SttFallback.java` (pure)
- Modify: `AndroidSpeaker.java` (create the engine on the main looper; report init failure), `voice/VoiceChain.java` and `voice/OfflineVoice.java` (report failures to VoiceStatus), `MainActivity.java` and `LookActivity.java` (observe VoiceStatus; mic fallback), `SettingsActivity.java` (Voice check entry; default voice id), `AndroidManifest.xml`, `app/build.gradle.kts` (version 6 / 5.1)
- Test: `VoiceCheckTest.java`, `VoiceStatusTest.java`, `SttFallbackTest.java`

**Interfaces (produces):**
- `VoiceCheck.Item { String id; String title; boolean ok; String detail; String fixAction; }`, with fixAction ids `tts_settings`, `install_tts`, `install_google`, `grant_mic`, `grant_notifications`, `enable_wake`, `oppo_guide`, `download_voice`, `open_voice_card`, or null.
- `static List<VoiceCheck.Item> VoiceCheck.evaluate(VoiceCheck.Facts f)`. `Facts` holds:
  - `ttsEngines` (List<String>), `ttsInitOk`, `ukAvailable`, `taAvailable`;
  - `sttAvailable`, `micGranted`, `notifGranted` (true below 33);
  - `wakeEnabled`, `wakeRunning`, `wakeEngineOk`;
  - `offlineVoiceReady`, `elevenKey`, `elevenVoice`.
- `static String VoiceCheck.report(List<Item>)`: a plain-text report.
- `VoiceStatus.get().report(String reason)`, `.listen(Consumer<String>)`, `.unlisten(...)`. Each distinct reason is delivered once per process.
- `SttFallback.decide(boolean usedExtras, int resultCode, boolean hasResults, long elapsedMs)` returns `RETRY_PLAIN | DONE | GIVE_UP` (String constants). RETRY_PLAIN happens only when `usedExtras && !hasResults && (elapsedMs < 1500 || resultCode is an error code)`.

- [ ] **Step 1: Write the failing tests.**
  - `VoiceCheckTest.noEngineFailsWithInstallFix`: no engines → the speaker row fails, fix `install_tts`.
  - `VoiceCheckTest.allGoodAllPass`.
  - `VoiceCheckTest.micDeniedOffersGrant`.
  - `VoiceCheckTest.wakeOffOffersEnable`.
  - `VoiceCheckTest.reportListsFailures`.
  - `VoiceStatusTest.sameReasonReportedOnce` and `differentReasonsBothDelivered`.
  - `SttFallbackTest.quickCancelRetriesPlainOnce`: extras, RESULT_CANCELED, no results, 400 ms → RETRY_PLAIN; already plain → GIVE_UP.
  - `SttFallbackTest.normalResultDone`.
  - `SttFallbackTest.slowUserCancelIsDone`: extras, CANCELED, 6000 ms → DONE.
- [ ] **Step 2: Run them to make sure they fail.** `./gradlew :app:testDebugUnitTest --tests '*VoiceCheckTest' --tests '*VoiceStatusTest' --tests '*SttFallbackTest'`. Expected: compile failure.
- [ ] **Step 3: Implement.**
  - The Android probes are in VoiceCheckActivity:
    - TextToSpeech `getEngines()` and init status, then `isLanguageAvailable` for UK and ta-IN;
    - SpeechRecognizer availability;
    - permissions and prefs;
    - ListenService state;
    - VoiceFiles readiness.
  - VoiceCheckActivity has the HUD style, rows with a pass or fail icon and a Fix button, Test speaking, Test listening and Copy report.
  - AndroidSpeaker is constructed on the main looper. A blocking hand-off from the worker is fine, with a 2 s timeout. It reports "no_tts_engine" or "tts_init_failed" to VoiceStatus.
  - MainActivity and LookActivity show the note "I can't speak right now: <plain reason>. Open Voice check." with a button that opens VoiceCheckActivity.
  - Mic fallback, using SttFallback and the `dev_stt_plain` pref, in MainActivity and LookActivity.
  - Default voice id.
- [ ] **Step 4: Verify.** `./gradlew :app:testDebugUnitTest :app:assembleDebug`. Expected: all pass.
- [ ] **Step 5: Commit.** `git commit -m "Jarvis 5.1: voice check screen, visible voice errors, mic fallback, Jarvis Careva default voice"`

### Task 2: Professional icons instead of emojis

**Files:**
- Create:
  - `res/drawable/ic_*.xml` (Material Symbols Outlined, 24dp viewport, path data from Google's material-design-icons / Material Symbols SVGs, Apache-2.0)
  - `ChatIcons.java` (pure: detects a leading "📷 " or "[Photo] " prefix and returns the label kind plus the remaining text)
  - `app/src/test/.../NoEmojiTest.java`
- Modify: every file with emojis. The scan found 31 in MainActivity, 26 in SettingsActivity, 11 in TvPanelView, 7 in HandModeActivity, plus Markdown, OpenAICompatBrain, TvActivity, LookActivity, GeminiBrain, AndroidSpeaker, VoicePolicy, ClaudeBrain, JarvisClient, OppoGuideActivity, Assistant, CloudSync, AssistantCore and LocalBrain. Also `Ui.java` (icon helpers) and `NOTICE`.
- Test: `ChatIconsTest.java`, `NoEmojiTest.java`

**Interfaces (produces):**
- `Ui.icon(Context, int drawableRes, int colour, int sizeDp)` returns a Drawable.
- `Ui.iconButton(...)` and `Ui.iconText(TextView, drawableRes)` for a leading compound drawable.
- `ChatIcons.parse(String)` returns `{String kind /* "photo" or null */, String text}`.
- AssistantCore and LookActivity store new photo questions as "[Photo] " + q.

- [ ] **Step 1: Write the failing tests.**
  - `ChatIconsTest.legacyPhotoPrefix`: "📷 what is this" → photo, "what is this".
  - `ChatIconsTest.newPhotoPrefix`.
  - `ChatIconsTest.plainText`.
  - `NoEmojiTest`: walks `app/src/main/java` and `app/src/main/res`, and fails listing file:line for any character in the banned ranges. Allowed: "•" and the ChatIcons legacy-prefix constant, which must be written as a `📷` escape in one place.
- [ ] **Step 2: Run them to make sure they fail.** `./gradlew :app:testDebugUnitTest --tests '*ChatIconsTest' --tests '*NoEmojiTest'`. Expected: FAIL. NoEmojiTest lists about 120 hits.
- [ ] **Step 3: Implement.** Replace every hit with the matching icon:
  - mic, photo_camera or visibility, tv, back_hand, settings;
  - send, arrow_back, close, cloud, check_circle, cancel/error, warning;
  - refresh, power_settings_new, volume_up/down/off, play_pause;
  - keyboard arrows, home, notifications, calendar, payments, receipt, campaign, content_copy, star, expand_more/less, open_in_new.
  - Status ticks become icons. Text-only spots (log strings, the brain prompt) lose the symbol or use plain words.
- [ ] **Step 4: Verify.** `./gradlew :app:testDebugUnitTest :app:assembleDebug`. Expected: all pass, NoEmojiTest green.
- [ ] **Step 5: Commit, then build the release.**
  - Commit: `git commit -m "Jarvis 5.1: professional vector icons instead of emojis"`.
  - Run `bash build.sh` and check the certificate SHA-256 is `7d0d30d1a86421232f59e2a09524bfc782d4a2d92f6f749f541d3ed786d0a301`.
  - Commit the APK.
