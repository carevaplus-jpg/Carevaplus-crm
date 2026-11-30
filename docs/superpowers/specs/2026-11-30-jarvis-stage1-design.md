# Jarvis Stage 1: camera vision, voice, TV control, hand control

Date: 2026-11-30
Status: draft for owner approval (builder check done, owner answers added)
App: `jarvis/android` (Android app "Jarvis", package `com.carevaplus.jarvis`, version 4.0 today)

## 1. Intent: why this exists

The owner wants Jarvis to be a real personal assistant and close friend for their family, not just a chat app.
Four adults share **one Android phone**: the owner, their brother, their father and their mother.
Over several stages, Jarvis should:

- see through the cameras;
- talk in a fitting voice;
- control the family's Sony TV;
- respond to hand gestures in the air;
- later, recognise each family member, keep private per-person memories, notice moods, and work inside other apps.

The owner chose four features for **Stage 1**:

1. **Camera vision**: "Jarvis, what's in front of me?" answered out loud.
2. **Voice**: hands-free "Hey Jarvis", replies spoken in a custom Jarvis-style voice.
3. **TV control**: "Jarvis, turn on the TV" and similar commands for the Sony Google TV.
4. **Hand control**: mid-air hand gestures, seen by the front camera, operate a 3D Jarvis interface on screen, "like touching a hologram".

Everything must be **free to run**.

## 2. What exists today (build on it)

`jarvis/android` is a native Java Android app with no third-party Java libraries.
It is built by `android/build.sh` (aapt2, javac, d8, apksigner), with native llama.cpp libraries from `android/build-native.sh`.

- **Brains** (`Brain` interface, built by `BrainFactory`):
  - `OpenAICompatBrain`: Groq, NVIDIA and OpenRouter free models, streamed.
  - `GeminiBrain`, `ClaudeBrain` (paid; must not be used by default).
  - `LocalBrain`: Qwen 3.5 2B on the phone via the llama.cpp JNI bridge.
  - `JarvisClient`: OpenJarvis on the user's computer.
  - `FallbackBrain`: switches to a backup brain on rate limits or outages.
- **Persona**: `Persona.SOUL` holds the Careva+ persona; the "About you" profile is appended to it.
- **Brain commands**: `BrainCommands` handles "use the heavy model", "go offline", and so on.
- **Cloud sync**: `CloudSync` and `SyncManager` sync encrypted settings and chat to the `jarvis_sync` table in the careva-plus Supabase project.
- **UI**:
  - `MainActivity`: chat, quick-action chips, an animated `ArcView` core, spoken replies through Android's built-in TTS, and voice input through Android's speech recogniser launched by the 🎤 button.
  - `SettingsActivity`: provider cards, a Test button, the cloud account.
- **Platform**: minSdk 26, targetSdk 34. Native libraries are arm64-v8a only.

## 3. Goals (Stage 1)

### 3.1 Camera vision

- "What's in front of me?" and similar questions use the **back camera**. "What am I holding?" and "How do I look?" use the **front camera**. The user can also say which camera.
- Jarvis takes **one photo only when asked**, sends it with the question to a vision-capable brain, and speaks and shows the answer. **No continuous video is ever sent anywhere.**
- **Live camera view:** a full-screen viewfinder with Jarvis HUD overlays where the user can ask follow-ups about what's in view ("what's written on it?", "is this medicine expired?"). Each follow-up takes a fresh photo.
- **Brains for vision:**
  - Vision counts as a "general" request, so it may go to the free hosted vision-capable models: Gemini Flash (free tier), NVIDIA `nvidia/nemotron-3.5-super-vl-120b-a12b`, and OpenRouter free vision models.
  - It uses the same fallback chain idea: if one is rate-limited, try the next.
  - Medical questions get the existing persona rule: general information only, advise a nurse or doctor.

### 3.2 Voice

- **Wake word "Hey Jarvis"**, detected **on the phone, offline**:
  - It works while the app is open, **and** while the phone is on but locked or the screen is off (owner's explicit choice).
  - Screen-off listening runs as an Android foreground service with its required ongoing notification ("Jarvis is listening for 'Hey Jarvis'").
  - It can be switched off in Settings.
  - Audio before the wake word never leaves the phone and is not stored.
- **Locked phone (owner's choice):** while the phone is locked, Jarvis **answers out loud and controls the TV only**. The camera, the chat history and settings need the phone unlocked; if asked for them, Jarvis says "Please unlock the phone first." This runs inside the listening service; no screen is shown over the lock screen.
- **Languages (owner's choice): Tamil and English.** Jarvis understands both, including mixed Tamil-English speech, and replies in the language it was spoken to in. TV and brain commands work in both languages (e.g. "TV-ஐ ஆன் பண்ணு", "turn on the TV").
- **Speech to text** after the wake word uses Android's speech recogniser (free), Tamil (ta-IN) and English (en-IN).
- **Spoken replies:**
  - **Primary voice: ElevenLabs.** A custom-designed voice: calm, warm, British, butler-like, with light dry humour. It must **not** clone or imitate any real actor's voice. It uses the owner's ElevenLabs **free monthly credits**, and a multilingual model so the same voice speaks Tamil too.
  - **When the credits run out**, Jarvis switches automatically to a **free, open-source, offline British male voice running on the phone** for English, and a free offline Tamil voice for Tamil (the phone's own Tamil voice is acceptable if no good open-source one fits). It tells the user once ("I've switched to my offline voice until next month's credits"), and switches back when credits renew.
  - Android's built-in voice remains the last resort.
- Voice commands reuse the existing chat pipeline and `BrainCommands`. TV commands are added (section 3.3).

### 3.3 TV control (Sony, Google TV, same Wi-Fi)

- Control the Sony TV over the home Wi-Fi with the **Android TV Remote protocol (v2)**, the protocol Google's own TV remote app uses.
- **One-time pairing:**
  1. Jarvis finds the TV on the Wi-Fi.
  2. The TV shows a code.
  3. The user types it into Jarvis.
  4. Jarvis keeps its pairing certificate on the phone.
- **Commands, by voice or by tapping or gesturing in the UI:**
  - power on and off, volume up/down/mute;
  - channel up/down, Home, Back;
  - D-pad (up/down/left/right/OK), play/pause;
  - **open an app** (YouTube, Netflix, Prime Video and similar).
- "Turn on the TV" from standby requires the TV's network standby setting (Sony: "Remote start" or "Network standby"). The setup guide tells the user to turn it on.
- If the TV is unreachable (off the Wi-Fi, fully unplugged), Jarvis says so plainly.

### 3.4 Hand control (the "hologram")

- A **hand-control mode**, opened from the UI or with "Jarvis, hand mode", turns on the **front camera** and tracks one hand on the phone (no cloud).
- **Distance (owner's choice): both.** It must work with the phone held and the hand 30-50 cm away, **and** with the phone propped up and the user 1-2 m away (e.g. on the sofa working the TV). Jarvis adapts to the hand's size in the frame: further away means bigger targets, more smoothing and a more forgiving pinch.
- **On screen:** a 3D Jarvis core plus floating 3D buttons:
  - **Camera** (opens vision);
  - **TV** (opens a TV remote panel that is also hand-operable);
  - **Memory**, a placeholder for Stage 2 that says "coming in the next update";
  - **Settings**.
- **Gestures:**
  - a glowing cursor follows the hand;
  - **pinch** (thumb plus index finger) selects;
  - **pinch-and-hold, then move**, grabs and rotates the 3D core or object;
  - **swipe** across goes back.
- The camera is on **only** in this mode; leaving the mode stops it. A small indicator shows the camera is active.

### 3.5 Look and feel

All new screens follow the Jarvis HUD style already in the app:

- dark gradient background, cyan accent, the animated core;
- animated transitions between chat, live camera, hand mode and the TV panel;
- HUD-style overlays on the camera view.

The look must be original; no Marvel or Iron Man logos or assets.

## 4. Non-goals for Stage 1 (later stages)

These come in later stages. They must not block or be half-built into Stage 1:

- Face recognition of the four family members, per-person private memories locked with each person's own secret (PIN, code or password), and the shared "Family" memory. **Stage 2.**
- The user-openable "Jarvis" folder holding memories. **Stage 2.** Stage 1 keeps its few new items (TV pairing certificate, voice choice) in app-private storage.
- Mood/sadness detection and personality analysis. **Later**, with each person's consent.
- Working inside other apps (Accessibility), with an allow-list that excludes banking, payments and password apps. **Later.**
- Google sign-in / OAuth for Gmail and Calendar. **Later.**
- The owner's own free Oracle Cloud server running a mid-size open model. **Later.**
- Listening when the phone is fully switched off, or a Jarvis app on the TV itself. **Not wanted** (the owner chose screen-off listening only).
- iPhone support. **Not needed.**

## 5. Anti-goals: failure even if it "works"

- Any recurring cost to run (paid model, paid voice beyond the free credits, paid server).
- Sending continuous video, or audio from before the wake word, off the phone.
- Sending private or family details to hosted models (the owner's split: personal → phone or own server; general → free hosted models). Stage 1 features are all "general", but the plumbing must not attach memories or profile secrets to vision or TV requests beyond the existing persona and "About you".
- A voice that imitates a real actor.
- Breaking existing features: chat, brains, brain commands, cloud sync, settings.
- Listening in the background without a visible notification, or with no way to turn it off.

## 6. Constraints

- **Device:** one shared **Oppo** phone (ColorOS; exact model and Android version to be read from the phone at install), arm64. The app keeps minSdk 26 but must behave correctly on Android 10-15. ColorOS stops background apps aggressively, so the setup guide must walk through Oppo's settings (allow auto-launch, allow background activity, no battery optimisation, lock Jarvis in recent apps). The TV is a Sony on Google TV, on the same Wi-Fi.
- **Cost:** free only. ElevenLabs is limited to the owner's free monthly credits.
- **Network:** the vision brains and ElevenLabs need internet. Wake word, hand tracking, TV control (local Wi-Fi) and the fallback voice must work **without internet**.
- **Privacy:** camera and microphone are used only as described above.
- **Existing app:** keep it as one native Android app (Java). Keep the existing brain and fallback architecture.

## 7. Approaches considered

| | Approach | Trade-offs |
|---|---|---|
| **A (chosen)** | Upgrade the existing native Android app. Add hand tracking (Google MediaPipe, on the phone), a 3D renderer, an offline wake-word detector, the Android TV Remote v2 protocol, ElevenLabs plus an offline TTS fallback. Move the build to the standard Android build system (Gradle) so these libraries can be included. | Reuses everything already built. Best battery, speed and background behaviour; can listen with the screen off. Needs a one-time build-system change. |
| B | Rebuild cross-platform (Flutter or React Native) | iPhone support isn't needed. Full rewrite. Screen-off listening and TV pairing are harder. |
| C | Web app (PWA) with MediaPipe JS and three.js | Easiest 3D, but can't listen with the screen off and can't pair with the TV (needs raw TLS sockets). Fails two requirements. |

The owner picked **A**.

## 8. Decided details (owner's decisions)

- Users: owner, brother, father, mother; all adults; one shared phone. Stage 1 behaves as one shared Jarvis.
- Brain policy: free open-source. Personal or private topics go only to the phone or the owner's own server (later). General topics, including camera vision, go to the free hosted big open models.
- Voice: ElevenLabs while free credits last, then the free offline phone voice.
- Wake word: "Hey Jarvis", while the app is open and while the phone is locked or the screen is off.
- TV: Sony Google TV, same Wi-Fi, controlled from the phone.
- Stage 1 scope: camera vision, voice, TV control, hand control.

## 9. Calls made by the designer (owner may correct)

- **Camera selection:** back camera for "in front of me" and front camera for "holding / how do I look", with explicit override. Rationale: matches how people hold a phone.
- **Hand mode:** the camera runs only in hand mode and stops when it's left. Rationale: battery and privacy on a shared phone.
- **Speech to text:** Android's built-in recogniser. Rationale: free and already used by the 🎤 button.
- **Pairing certificate:** stored in app-private storage in Stage 1, moved into the Jarvis folder in Stage 2. It is **never cloud-synced** (excluded like the other `cloud_*` local-only keys).
- **Vision when a private brain is chosen:** if the user has picked "On this phone", "My computer" or "go offline", Jarvis **asks before a photo leaves the phone** ("This needs an online vision model. Send the photo?"). Paid Claude is never used for vision. Photos are not stored or synced. Rationale: someone who chose the private brain expects nothing to leave the phone.
- **Voice without internet:** tapping and hand gestures always work offline, including for the TV. Spoken commands use Android's recogniser, which works offline only if the phone has the offline English speech pack; the setup guide shows how to download it. No extra offline recogniser in Stage 1.
- **After the phone restarts:** Android doesn't let an app start the microphone at boot, so Jarvis shows a notification ("Tap to start listening for 'Hey Jarvis'"), and listening resumes once it's tapped or the app is opened.
- **Locked-phone replies** are saved to the chat history like any other conversation but are never read back while locked. Rationale: keeps the history complete without exposing it to whoever is in the room.
- **Updates install over the current app:** same package name and signing key as version 4.0, so chats and settings are kept.

## 10. Left to the builder

- Exact libraries and versions:
  - hand tracking: MediaPipe Tasks Hand Landmarker or equivalent;
  - wake-word engine: e.g. openWakeWord or another free offline engine with a "hey jarvis" model;
  - offline TTS engine and voice: e.g. Kokoro or Piper via sherpa-onnx;
  - 3D rendering: OpenGL ES or a scene engine;
  - Android TV Remote v2 implementation details.
- Gesture thresholds and smoothing.
- How ElevenLabs credit usage is checked (subscription/usage endpoint) and cached.
- Whether to also build an offline vision fallback (small vision model on the phone). Nice to have, not required in Stage 1.
- How the Gradle build includes the existing native llama.cpp libraries.
