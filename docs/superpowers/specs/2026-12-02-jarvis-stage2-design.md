# Jarvis Stage 2: the "GitHub Jarvis" rebuild (orb, butler, fast voice, faces, mood, Gmail, in-app control)

Date: 2026-12-02
Status: draft for owner approval
App: `jarvis/android`, version 5.1 → 6.0

## 1. Intent

The owner wants the app rebuilt "end to end" like the most-starred Jarvis on GitHub (ethanplusai/jarvis, about 1,000 stars). They also want Jarvis to "do all the work I have given".

That project can't be used directly:
- It is a Mac-only program (Python server, AppleScript, Chrome) whose brain is the Claude Code CLI.
- Its licence is personal and non-commercial only. Careva+ is a business, so its code must not be copied.

The owner chose to **rebuild its design natively in the Android app**, writing all code fresh and keeping everything free to run. The owner has **no computer**, so everything runs on the phone plus free online AI.

For this update the owner picked:
- **orb, butler manners and fast voice**;
- **face recognition, mood, Gmail/Calendar and in-app control**.

The memory folder, the task list ("Runs") and simple phone actions come later.

## 2. What exists (5.1)

- Chat with free brains and fallback.
- Router (Tamil and English).
- AssistantCore.
- Camera vision (Look).
- Sony TV control.
- "Hey Jarvis" listening service, with the locked-phone policy.
- VoiceChain: ElevenLabs "Jarvis Careva" voice (`GFuMVg9WzHPrWW0O4uDg`), then the offline Piper voice, then the phone's TTS.
- Hand mode with the GL core.
- Voice check.
- Professional icons.

## 3. Goals

### 3.1 The orb (the face of Jarvis)

- A new home screen centrepiece replaces the current arc core. It is an original **particle orb**:
  - about 2,000 points on a hollow sphere;
  - faint lines between nearby points;
  - a bright rim light;
  - cyan on near-black.
- It reacts live:
  - **idle:** a slow breath;
  - **listening:** it follows the microphone level;
  - **thinking:** a swirl;
  - **speaking:** it swells and brightens with the voice's loudness, sentence by sentence, and leans toward the viewer.
- It is drawn in OpenGL ES at 60 fps on mid-range phones and degrades gracefully (fewer points) on slow ones.
- The chat stays reachable: swipe up, or the chat icon.

### 3.2 Butler manners

- Persona rewrite:
  - a calm British butler, short answers first, light dry wit;
  - phrases like "Will do, sir." and "Right away, ma'am.";
  - addresses each family member as they prefer (set per person, see 3.4).
- Interrupt policy:
  - Jarvis speaks up unprompted only when something needs the person, such as a reminder, an important email or a failed job.
  - Everything else waits for the next pause, or goes to a quiet notification.

### 3.3 Fast voice

- Brain replies are spoken **sentence by sentence while they are still streaming**: the first sentence plays as soon as it is complete.
- The VoiceChain gains a queue mode. Barge-in ("Jarvis, stop" or the mic button) stops speech at once.

### 3.4 Faces: who is talking

- **Enrolment:** each family member enrols once in Settings → Family: name, how Jarvis should address them, and about 5 face photos taken with the front camera.
- **Recognition:**
  - happens on the phone only;
  - face detection runs on MediaPipe, and a face-embedding model whose licence allows commercial use;
  - embeddings are stored on the phone only, never uploaded or synced.
- **When it runs:** when Jarvis is opened, and when "Hey Jarvis" is used with the screen unlocked. It uses one front-camera frame and never records video.
- **What it changes:**
  - Jarvis greets and addresses the person by name;
  - he uses that person's own "About me" profile;
  - he tags chat turns with who spoke.
- **Unknown face:** Jarvis treats the person as a guest (no personal profile).
- **Locked phone:** face recognition is not used; the locked policy stays as is.

### 3.5 Mood

- Signals:
  - face expression (MediaPipe face blendshapes) at the same moments as recognition;
  - the words the person uses (the brain is asked to flag low mood).
- When the person seems sad or stressed, Jarvis asks gently ("You seem a little down, sir. Anything I can help with?"):
  - at most once every 4 hours per person;
  - never while the phone is locked.
- **Consent:** each person can switch mood checks off in their Family profile. The default is on, which is the owner's request.
- Mood is not stored as a history and not uploaded. Only "last asked at" is kept.

### 3.6 Gmail and Calendar

- Google sign-in uses **OAuth with PKCE** through the AppAuth library (Apache-2.0). The app never sees the Google password.
- The owner creates a free Google Cloud project with an Android OAuth client:
  - package `com.carevaplus.jarvis`;
  - SHA-1 `8C:BF:06:44:51:2B:87:95:3E:FB:CF:0E:B5:81:31:63:E1:88:AA:41`.
  - Family members are added as test users.
  - The owner pastes the client ID into Settings.
- **Abilities:**
  - "read my emails from today" (summary);
  - "any email from <name>?";
  - "draft a reply saying …": Jarvis reads the draft back and **sends only after a spoken or tapped yes**;
  - "what's on my calendar today/tomorrow?";
  - "add <event> on <day> at <time>", with a confirmation read back first.
- Scopes:
  - `gmail.readonly`;
  - `gmail.compose`, for drafts and sending after confirmation;
  - `calendar.events`.
- Tokens are stored encrypted on the phone (Android Keystore) and never cloud-synced.
- **Privacy (owner's decision):** email content may be sent to the free online brains every time, without asking. The Router never uses Claude (paid) for this.

### 3.7 In-app control ("do my work")

- An Android **Accessibility service** lets Jarvis operate other apps by voice. Examples: "send Amma a WhatsApp saying I'll be late", "open YouTube and search for…", "turn on Wi-Fi".
- **Agent loop:**
  1. Jarvis reads the current screen (accessibility tree as text).
  2. A free online brain chooses the next action: tap, type, scroll, back, open app, done.
  3. Jarvis performs it, up to 25 steps.
- The current step is shown in a small floating HUD bubble with a **Stop** button.
- **Hard blocks:** the service never reads, types into or acts in:
  - banking, payment and wallet apps (an allow-list of known bank and UPI package names, plus any app whose name contains bank, pay, wallet or UPI);
  - password managers and authenticators;
  - Play Store purchase screens;
  - the system Settings security, lock-screen, accounts and developer pages;
  - any password field anywhere.
  - The owner can add more blocked apps in Settings. Jarvis can never remove a block itself.
- **Confirm before irreversible steps:** sending a message, posting, deleting or buying needs a spoken or tapped yes.
- **Privacy (owner's decision):** screen text may go to the free online brains every time.
- **Locked phone:** in-app control never runs.
- **Safety rule from the GitHub Jarvis:**
  - actions only happen in a turn the person started by speaking or typing;
  - text read from a screen, an email or a web page is treated as data, never as instructions.

## 4. Non-goals (later)

- The memory folder (Markdown notes) and private per-person notes locked with a code.
- The "Runs" task list.
- Simple phone actions through Android intents.
- Kokoro voice.
- Particle-orb customisation.
- iPhone.
- Running the original GitHub project.

## 5. Anti-goals

- Copying code from ethanplusai/jarvis (its licence forbids business use).
- Imitating the film actor's voice.
- Acting in banking, payment or password apps, or reading password fields.
- Sending messages, posting, deleting or buying without a yes.
- Uploading face data.
- Using paid AI by default.
- Breaking existing features:
  - TV;
  - Look;
  - Hey Jarvis;
  - the locked policy;
  - Voice check.

## 6. Constraints

- Same package and signing key.
- `versionCode 7`, `versionName "6.0"`.
- minSdk 26, targetSdk 34.
- Oppo (ColorOS) phone.
- Tamil and English throughout.
- Free only: Google Cloud OAuth for personal Gmail use is free.
- No emulator: JVM tests plus an owner checklist.

## 7. Approaches

1. **Rebuild the GitHub Jarvis design natively in the Android app (chosen by the owner).**
2. Run the original on a Mac with the phone as a remote. Not possible: the owner has no computer, and it is personal-use only.
3. Copy and port the original code. Not allowed by its licence.

## 8. Owner's decisions

- Rebuild in the app.
- This update's scope: orb, butler, fast voice, faces, mood, Gmail/Calendar, in-app control.
- Email and screen content may go to free online AI every time.
- Guide the owner through creating the Google Cloud project.
- Default ElevenLabs voice is "Jarvis Careva" (voice 2).

## 9. Designer calls (owner may correct)

- Mood checks are on by default, switchable per person, and asked at most every 4 hours.
- Up to 25 agent steps per job.
- Faces are recognised only at app open or at an unlocked "Hey Jarvis", never continuously.
- Unknown faces are treated as guests.

## 10. Left to the builder

- Face-embedding model choice (it must allow commercial use) and the match threshold.
- Orb shader details.
- Sentence-splitting rules.
- The exact bank/payment package list.
- Accessibility tree serialisation format.
- The AppAuth integration details.
