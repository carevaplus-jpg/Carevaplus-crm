# Jarvis 5.1: voice check, visible voice errors, professional icons

Date: 2026-12-01. Status: approved by owner (asked for the emoji change and the voice fix; picked ElevenLabs voice 2).

## Why

The owner reports that Jarvis 5.0 on their Oppo is "not at all speaking and not listening". No device is available to debug on, and every failure path today is silent. The owner also wants the app to look professional: no emojis anywhere.

## Goals

1. **Voice check screen** (Settings → "Voice check", also opened from any voice error). It runs these checks and shows a pass/fail row for each, with a one-tap fix:
   - **Speaker engine:** a text-to-speech engine is installed and starts. List the engine names.
     - Fixes: open the phone's text-to-speech settings; install "Speech Services by Google" (Play Store `com.google.android.tts`).
   - **British English voice** and **Tamil voice** are available in that engine.
     - Fix: open the text-to-speech settings so the user can install the voice data.
   - **Speech recogniser** is available (`SpeechRecognizer.isRecognitionAvailable` and something resolves `RECOGNIZE_SPEECH`).
     - Fix: install or open the Google app (`com.google.android.googlequicksearchbox`).
   - **Microphone permission.** Fix: request it.
   - **Notification permission** (Android 13+). Fix: request it.
   - **"Hey Jarvis":** the switch is on, the service is running, and the wake-word engine loaded.
     - Fixes: turn it on; open the Oppo guide.
   - **Offline voice** downloaded. Fix: start the download.
   - **ElevenLabs key and voice id** set. Fix: open the Voice card.
   - Buttons:
     - **Test speaking** says "Good evening. Jarvis voice check." through the shared speaker. It reports which voice was used: ElevenLabs, offline or phone.
     - **Test listening** opens the recogniser and shows what was heard.
   - **Copy report** copies a plain-text summary the owner can paste to Claude.
2. **No more silent voice failures:**
   - The shared speaker reports when it can't speak (no engine, init error, ElevenLabs error, offline engine failure) to a single `VoiceStatus` the screens observe. MainActivity shows one note: "I can't speak right now: <reason>. Open Voice check." It is shown at most once per app start for the same reason.
   - The phone speaker (`AndroidSpeaker`) is created on the main thread.
3. **Mic button fallback:**
   - The first voice input uses the Tamil/English language extras.
   - If the recogniser returns no result within 1.5 s, or with an error result code, retry once with a plain intent (free form, `en-IN`) and remember it (`dev_stt_plain=true`).
   - If nothing can be resolved, show "Voice input isn't available on this phone. Open Voice check."
4. **Default ElevenLabs voice:** `eleven_voice` defaults to `GFuMVg9WzHPrWW0O4uDg` ("Jarvis Careva", designed in the owner's ElevenLabs account). The owner still enters their API key from the same account.
5. **Professional icons:**
   - Replace every emoji and pictographic symbol in the app UI with thin-line vector icons, tinted with `Ui.ACCENT` or `Ui.TEXT`. Icons come from Google Material Symbols (Outlined, Apache-2.0), saved as `res/drawable/ic_*.xml`, with the licence noted in `NOTICE`.
   - This covers chips, buttons, Settings cards and status ticks, the TV remote panel, hand-mode buttons, Look, the TV screen, the Oppo guide and the welcome text.
   - Chat messages stored with a leading "📷 " are rendered with a camera icon span. New photo questions are stored as "[Photo] " and rendered the same way.
   - Typographic bullets ("•") in Markdown rendering stay.

## Non-goals

- New features beyond the above.
- The "do my work for me" phone actions (waiting on the owner's answer).
- The particle-orb UI.
- Kokoro.

## Constraints

Same as Stage 1:
- same package and signing key;
- versionCode 6, versionName "5.1";
- free only;
- no device available (JVM tests plus owner checklist).

## Approaches

1. **Instrument and fix the likely causes in one update (chosen).** The owner can't run adb, so the app must diagnose itself.
2. **Guess one cause and ship.** Rejected: there are three plausible causes and no evidence to pick one.
3. **Ask the owner to collect logcat.** Rejected: impractical on the phone alone.

## Left to the builder

Layout of the Voice check screen in the existing HUD style, exact icon choices per spot, and how VoiceStatus is observed.
