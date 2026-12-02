# Jarvis Stage 1 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Upgrade the Jarvis Android app (v4.0 → v5.0) with camera vision, "Hey Jarvis" voice with an ElevenLabs/offline voice, Sony Google TV control and mid-air hand control, in Tamil and English.

**Architecture:**
- The app moves to Gradle so it can use CameraX, MediaPipe, protobuf and sherpa-onnx.
- The chat pipeline moves out of `MainActivity` into a testable `AssistantCore`. The screens and a new microphone foreground service both drive it.
- Pure-Java pieces carry the logic and are unit-tested on the JVM: command parsing, language detection, voice policy, the gesture engine and the TV protocol. Android classes stay thin.

**Tech Stack:**
- Build: Gradle 8.14 wrapper, Android Gradle Plugin 8.13.2, Java 17 source level, Kotlin plugin only for the sherpa-onnx API files.
- Libraries:
  - CameraX 1.7.0 (camera-camera2, camera-lifecycle, camera-view);
  - MediaPipe tasks-vision 1.2.3;
  - protobuf-javalite (latest stable 4.x, no RC) with com.google.protobuf plugin 0.10.1;
  - sherpa-onnx v1.12.21 Android libs (KWS and TTS);
  - androidx.activity.
- Tests: JUnit 4, org.json:json (the JVM stand-in for Android's org.json), bcpkix-jdk18on 1.87 (test certificates).

**Spec:** `docs/superpowers/specs/2026-11-30-jarvis-stage1-design.md`. Read it before every task.

## Global Constraints

- Free to run. Paid Claude is never a default and **never used for vision**. ElevenLabs only within the owner's free monthly credits.
- Package name and signing stay as before, so v5 installs over v4:
  - package `com.carevaplus.jarvis`; `versionCode 5`, `versionName "5.0"`; `minSdk 26`, `targetSdk 34`;
  - keystore `$JARVIS_KEYSTORE` (default `~/.jarvis-android.keystore`), alias `jarvis`, store and key password `jarvis-careva`.
- Native code for `arm64-v8a` only.
- No continuous video leaves the phone. One photo per question, sent only when asked. Photos are never written to storage or synced.
- Audio before the wake word never leaves the phone and is never stored.
- Listening runs only as a foreground service with a visible notification ("Jarvis is listening for 'Hey Jarvis'"), and can be switched off in Settings.
- **Locked phone:** answer by voice and control the TV only. Camera, chat history, brain switching and settings reply "Please unlock the phone first."
- **Languages:** Tamil (`ta-IN`) and English (`en-IN`). Reply in the language the user spoke.
- **Device-only preferences** start with `dev_` and are never cloud-synced (`SyncManager.isLocalOnly`). The TV identity lives in AndroidKeyStore alias `jarvis_tv`.
- Look: the existing HUD style (`Ui` colours: dark gradient, cyan accent, `ArcView`-style core). No Marvel or Iron Man names, logos or assets. The voice must not imitate any real actor.
- Existing features keep working: chat, brains and fallback, brain commands, cloud sync, settings, on-phone model.
- Device: Oppo (ColorOS). The app must behave on Android 10–15.

## Review Focus

1. **Microphone busy** (phone call, WhatsApp voice note, another recorder): the wake-word service must release the mic, retry every 5 s, and show "Microphone busy" in its notification. It must never crash or listen silently. *Test: `ListenStateMachineTest` (Task 10).*
2. **TV off the network or its IP changed:** the command answers within 4 s with the plain "can't reach the TV" phrase. It retries discovery once by the saved TV name before giving up. *Test: `TvRemoteTest.unreachableHostFailsFast` and `TvControllerLogicTest.rediscoversByName` (Task 7).*
3. **Internet drops during an ElevenLabs reply:** that reply falls back to the offline voice. Credits are **not** marked exhausted and no "switched voice" note is said. *Test: `VoicePolicyTest.networkErrorIsNotExhaustion` (Task 9).*
4. **Mixed Tamil and English text** (Tanglish, English app names inside Tamil sentences): language detection picks the majority script. TV commands still parse. *Test: `LangTest.mixedScript` and `TvCommandsTest.tanglish` (Task 2).*
5. **Hand leaves the frame mid-pinch, or two hands:** no click fires, the press is released, the cursor freezes, and only the first-detected hand is tracked. *Test: `GestureEngineTest.handLostWhilePressedReleasesWithoutClick` (Task 11).*

---

### Task 1: Move the build to Gradle (same app, same key)

**Files:**
- Move (`git mv`): `jarvis/android/src/com/carevaplus/jarvis/*.java` → `jarvis/android/app/src/main/java/com/carevaplus/jarvis/`; `jarvis/android/res` → `jarvis/android/app/src/main/res`; `jarvis/android/AndroidManifest.xml` → `jarvis/android/app/src/main/AndroidManifest.xml`; `jarvis/android/jni` → `jarvis/android/app/src/main/cpp`
- Create: `jarvis/android/settings.gradle.kts`, `jarvis/android/build.gradle.kts`, `jarvis/android/app/build.gradle.kts`, `jarvis/android/gradle.properties`, Gradle wrapper (`gradle wrapper --gradle-version 8.14.3`)
- Modify: `jarvis/android/build.sh` (becomes a wrapper), `jarvis/android/build-native.sh` (output to `app/src/main/jniLibs/arm64-v8a/`), `jarvis/android/.gitignore` (add `app/src/main/jniLibs/`, `.gradle/`, `app/build/`, `local.properties`)
- Test: `jarvis/android/app/src/test/java/com/carevaplus/jarvis/BrainCommandsTest.java`

**Interfaces:**
- Produces: `./gradlew :app:testDebugUnitTest` and `bash build.sh` (→ `Jarvis-Careva.apk`) for all later tasks. `testImplementation("org.json:json:20260814")` is present for JVM tests that touch `org.json`.

- [ ] **Step 1: Write `BrainCommandsTest`.** Port the existing behaviour as tests:
  - `parse("use the heavy model")` → kind `SWITCH`, provider `nvidia`;
  - `parse("Jarvis, switch to Groq and plan tomorrow's shifts")` → `groq`, remainder `"plan tomorrow's shifts"`;
  - `parse("go offline")` → `local`;
  - `parse("which brain are you using?")` → `STATUS`;
  - `parse("use the fast lane entrance")` → `null`;
  - `parse("use Google Maps")` → `null`;
  - `parse("use kimi for now, draft a reply")` → `nvidia`, remainder `"draft a reply"`.
- [ ] **Step 2: Move the files and write the Gradle scripts.**
  - Settings: `namespace = "com.carevaplus.jarvis"`, `applicationId` the same, `versionCode 5`, `versionName "5.0"`, `minSdk 26`, `targetSdk 34`. Set `compileSdk` to the highest level the dependencies of later tasks require; install it with `sdkmanager "platforms;android-NN"` if missing.
  - `ndk { abiFilters += "arm64-v8a" }`; Java 17 source/target.
  - `signingConfigs.release` reads `JARVIS_KEYSTORE` (default `~/.jarvis-android.keystore`), alias `jarvis`, password `jarvis-careva`.
  - Release build: `minifyEnabled false`.
  - In the manifest, remove the `package=`, `versionCode` and `<uses-sdk>` lines (Gradle owns them).
- [ ] **Step 3: Run the tests.** `cd jarvis/android && ./gradlew :app:testDebugUnitTest`. Expected: `BrainCommandsTest` passes (7 tests).
- [ ] **Step 4: Build the APK and check the signature.**
  - `build.sh` runs `./gradlew :app:assembleRelease` and copies `app/build/outputs/apk/release/app-release.apk` to `Jarvis-Careva.apk`.
  - Run `bash build.sh`, then `apksigner verify --print-certs Jarvis-Careva.apk`. Expected: the certificate SHA-256 equals the v4 APK's (`git show HEAD:jarvis/android/Jarvis-Careva.apk > /tmp/v4.apk` in the scratchpad and compare).
  - Install over v4 on the emulator with `adb install -r` and check that the existing chat is still shown.
- [ ] **Step 5: Commit.** `git commit -m "Jarvis: move Android build to Gradle (v5.0, same signing key)"`

---

### Task 2: Language, phrases and the command router (Tamil + English)

**Files:**
- Create: `app/src/main/java/com/carevaplus/jarvis/Lang.java`, `Phrases.java`, `TvCommands.java`, `Router.java`
- Modify: `Persona.java` (language rule)
- Test: `app/src/test/java/com/carevaplus/jarvis/LangTest.java`, `TvCommandsTest.java`, `RouterTest.java`, `PersonaTest.java`

**Interfaces:**
- Produces:
  - `Lang.EN = "en"`, `Lang.TA = "ta"`; `static String Lang.detect(String text)`. Returns `"ta"` when Tamil-block letters (U+0B80–U+0BFF) are ≥ 30% of all letters; otherwise `"en"`. Null or empty gives `"en"`.
  - `Phrases.get(String key, String lang)`. Keys and exact text:

    | key | en | ta |
    |---|---|---|
    | `unlock` | Please unlock the phone first. | முதலில் போனை அன்லாக் செய்யுங்கள். |
    | `done` | Done. | சரி, முடிந்தது. |
    | `tv_on_already` | The TV is already on. | டிவி ஏற்கனவே ஆன் ஆக உள்ளது. |
    | `tv_unreachable` | I can't reach the TV. Is it switched on and on the same Wi-Fi? | டிவியை அணுக முடியவில்லை. அது ஆன் ஆகி, அதே Wi-Fi-யில் இருக்கிறதா? |
    | `tv_not_paired` | The TV isn't paired yet. Open Jarvis and tap TV to pair it. | டிவி இன்னும் இணைக்கப்படவில்லை. Jarvis-ஐத் திறந்து TV-ஐத் தட்டி இணைக்கவும். |
    | `open_for_camera` | Open Jarvis to use the camera. | கேமராவைப் பயன்படுத்த Jarvis-ஐத் திறக்கவும். |
    | `voice_offline` | I've switched to my offline voice until next month's credits. | அடுத்த மாத கிரெடிட் வரும் வரை என் ஆஃப்லைன் குரலுக்கு மாறிவிட்டேன். |
    | `voice_back` | My usual voice is back. | என் வழக்கமான குரல் மீண்டும் வந்துவிட்டது. |
    | `send_photo_q` | This needs an online vision model. Send the photo? | இதற்கு ஆன்லைன் மாடல் தேவை. புகைப்படத்தை அனுப்பலாமா? |
    | `memory_soon` | Memory is coming in the next update. | நினைவகம் அடுத்த அப்டேட்டில் வரும். |

  - `TvCommands.parse(String text)` returns `TvCommand` or `null`. `TvCommand { final String action; final String arg; }`.
    - Actions: `POWER_ON, POWER_OFF, VOL_UP, VOL_DOWN, MUTE, CH_UP, CH_DOWN, HOME, BACK, UP, DOWN, LEFT, RIGHT, OK, PLAY_PAUSE, OPEN_APP`, as String constants in `TvCommand.Action`.
    - `arg` is the step count for volume or channel (default `"1"`, max 20), or the app id (`youtube|netflix|prime|hotstar|spotify`) for `OPEN_APP`.
    - An app opens only when the phrase mentions the TV (`tv|telly|television|டிவி`). Volume, channel, mute and D-pad commands need no TV word.
  - `Router.route(String text, boolean locked)` returns `Route`. `Route { String kind; BrainCommands.Command brain; TvCommand tv; String camera; String question; }`.
    - Kinds: `CHAT, BRAIN, STATUS, TV, VISION, LIVE_CAMERA, HAND_MODE, NEEDS_UNLOCK`.
    - Order: strip the "hey jarvis/jarvis" prefix → TV → brain/status (`BrainCommands.parse`) → hand mode → live camera → vision → history request → chat.
    - When `locked`: `BRAIN, VISION, LIVE_CAMERA, HAND_MODE` and history requests become `NEEDS_UNLOCK`. `TV, STATUS, CHAT` pass through.
    - `camera` is `"back"` or `"front"`; an explicit "front camera" / "back camera" / "முன் கேமரா" / "பின் கேமரா" overrides the default.
  - `Persona.systemPrompt(profile)` gains a `LANGUAGE` section: "Reply in the language of the user's last message: Tamil in Tamil script, English in English. If the message mixes Tamil and English, reply in Tamil. Keep spoken replies short." `Persona.visionPrompt()` returns `SOUL` plus the vision rules ("Describe what the photo shows that answers the question. Read visible text exactly. If unsure, say so. Medical questions: general information only, advise a nurse or doctor."), **without** the profile.

- [ ] **Step 1: Write the failing tests.** Each line is `input → expected`.
  - `LangTest`:
    - `"turn on the TV"→en`; `"டிவி ஆன் பண்ணு"→ta`;
    - `mixedScript`: `"YouTube டிவியில் போடு"→ta`, `"open யூடியூப் on the TV please now"→en`;
    - `""→en`.
  - `TvCommandsTest`:
    - English:
      - `"turn on the TV"→POWER_ON`; `"switch off the telly"→POWER_OFF`;
      - `"volume up"→VOL_UP,"1"`; `"turn the volume up by 5"→VOL_UP,"5"`; `"volume down 30"→VOL_DOWN,"20"`;
      - `"mute the TV"→MUTE`; `"next channel"→CH_UP`; `"pause the TV"→PLAY_PAUSE`;
      - `"open YouTube on the TV"→OPEN_APP,"youtube"`; `"play Netflix on TV"→OPEN_APP,"netflix"`;
      - `"go home on the TV"→HOME`; `"press OK"→OK`.
    - Tamil:
      - `"டிவி ஆன் பண்ணு"→POWER_ON`; `"டிவியை ஆஃப் பண்ணு"→POWER_OFF`;
      - `"சத்தத்தை கூட்டு"→VOL_UP`; `"சவுண்ட் குறை"→VOL_DOWN`;
      - `"டிவியில் யூடியூப் போடு"→OPEN_APP,"youtube"`; `"டிவியில் நெட்ஃபிளிக்ஸ் திற"→OPEN_APP,"netflix"`.
    - `tanglish`: `"tv on pannu"→POWER_ON`; `"volume kammi pannu"→VOL_DOWN`.
    - Must be null: `"turn on the lights"`, `"open YouTube"`, `"what's on TV tonight?"`, `"use the heavy model"`.
  - `RouterTest`:
    - Unlocked:
      - `"Hey Jarvis, what's in front of me?"→VISION,"back"`; `"what am I holding"→VISION,"front"`; `"how do I look?"→VISION,"front"`;
      - `"what is this, use the front camera"→VISION,"front"`; `"என் முன்னாடி என்ன இருக்கு"→VISION,"back"`; `"நான் எப்படி இருக்கேன்"→VISION,"front"`;
      - `"open the camera"→LIVE_CAMERA`; `"hand mode"→HAND_MODE`; `"turn on the TV"→TV`;
      - `"use groq"→BRAIN`; `"which brain are you using"→STATUS`; `"tell me a joke"→CHAT`.
    - Locked: `"what's in front of me"→NEEDS_UNLOCK`; `"use groq"→NEEDS_UNLOCK`; `"read my chats"→NEEDS_UNLOCK`; `"what did I say yesterday"→NEEDS_UNLOCK`; `"turn on the TV"→TV`; `"tell me a joke"→CHAT`; `"which brain are you using"→STATUS`.
  - `PersonaTest`: `systemPrompt("x")` contains `"LANGUAGE"` and `"ABOUT THE USER"`; `visionPrompt()` does not contain `"ABOUT THE USER"`.
- [ ] **Step 2: Run them to make sure they fail.** `./gradlew :app:testDebugUnitTest --tests '*LangTest' --tests '*TvCommandsTest' --tests '*RouterTest' --tests '*PersonaTest'`. Expected: compilation failure (classes missing).
- [ ] **Step 3: Implement `Lang`, `Phrases`, `TvCommands`, `Router` and the `Persona` change.** Use case-insensitive regexes on the lowercased text, like `BrainCommands`. Compare Tamil text after Unicode NFC normalisation.
- [ ] **Step 4: Run the tests until they pass.** Same command. Expected: PASS.
- [ ] **Step 5: Commit.** `git commit -m "Jarvis: Tamil/English command router, TV command parser, language detection"`

---

### Task 3: Extract the chat pipeline into `AssistantCore`

**Files:**
- Create: `AssistantCore.java` (pure Java), `Assistant.java` (Android wiring), `Speaker.java`, `AndroidSpeaker.java`
- Modify: `MainActivity.java` (uses `Assistant`; send, retry, `runCommand`, `ask` and `speak` move out), `SyncManager.java` (`isLocalOnly` also true for keys starting `dev_`)
- Test: `AssistantCoreTest.java`, `SyncManagerLocalOnlyTest.java`

**Interfaces:**
- Consumes: `Router.route`, `Phrases.get`, `Lang.detect`, existing `Brain`, `ChatStore.Msg`, `ChatStore.history`.
- Produces:
  - `interface Speaker { void say(String text, String lang); void stop(); }`. `AndroidSpeaker(Context)` wraps `TextToSpeech`: `ta` → `Locale("ta","IN")`, `en` → `Locale.UK`, falling back to the default voice.
  - `AssistantCore(ChatLog log, BrainSource brains, Actions actions, View view, Executor background, Executor main)`.
    - `interface ChatLog { List<ChatStore.Msg> load(); void save(List<ChatStore.Msg> msgs); }`
    - `interface BrainSource { Brain create(); String switchTo(BrainCommands.Command c); String status(); }` (`switchTo` returns the confirmation text that `runCommand` builds today).
    - `interface Actions { void tv(TvCommand c, String lang, Consumer<String> spokenResult); void vision(String camera, String question, String lang); void liveCamera(); void handMode(); }`
    - `interface View { void onMessage(ChatStore.Msg m); void onPartial(String soFar); void onBusy(boolean busy); void onSpeak(String text, String lang); }`
    - Methods: `void submit(String text, boolean locked)`, `void retry()`, `void stop()`, `void addNote(String role, String text)` (adds a `user`/`assistant`/`note` message, used by vision answers), `List<ChatStore.Msg> messages()`.
    - Behaviour per route:
      - `NEEDS_UNLOCK` → spoken and shown `Phrases.get("unlock", lang)`, nothing else;
      - `TV` → `actions.tv`, then the result is shown and spoken;
      - `BRAIN` / `STATUS` → as today;
      - `VISION`, `LIVE_CAMERA`, `HAND_MODE` → the matching action;
      - `CHAT` → streamed brain reply, saved through `log`, spoken with the reply's `Lang.detect`.
  - `Assistant.create(Context c, AssistantCore.View v, AssistantCore.Actions a)` returns `AssistantCore` with prefs-backed `ChatLog` (`ChatStore`) and `BrainSource` (`BrainFactory.createWithBackups`), a single-thread background executor and the main-thread executor.
  - In this task, `MainActivity`'s `Actions` says "Coming soon" for vision, live camera, hand mode and TV. Later tasks replace each.

- [ ] **Step 1: Write the failing tests.** `AssistantCoreTest`, with a fake `Brain` returning `"hello"`, direct executors and an in-memory `ChatLog`:
  - `chatReplyIsSavedAndSpoken`: `submit("hi", false)` → log has `user:hi`, `assistant:hello`; `onSpeak("hello","en")`.
  - `lockedVisionAsksToUnlock`: `submit("what's in front of me", true)` → `onSpeak("Please unlock the phone first.","en")`; `actions.vision` not called; the brain is not called.
  - `tamilUnlockPhrase`: `submit("என் முன்னாடி என்ன இருக்கு", true)` → spoken text equals `Phrases.get("unlock","ta")`.
  - `tvRouteCallsAction`: `submit("turn on the TV", true)` → `actions.tv` receives `POWER_ON`; its result `"Done."` is shown and spoken.
  - `brainErrorShowsError`: the brain throws `JarvisException("down")` → an `error` message containing `"down"`.

  `SyncManagerLocalOnlyTest`: `isLocalOnly("dev_tv_host")` is true, `isLocalOnly("cloud_key")` is true, `isLocalOnly("groq_key")` is false.
- [ ] **Step 2: Run them to make sure they fail.** `./gradlew :app:testDebugUnitTest --tests '*AssistantCoreTest' --tests '*SyncManagerLocalOnlyTest'`. Expected: FAIL (classes missing / `dev_` not local).
- [ ] **Step 3: Implement `AssistantCore`, `Assistant`, `Speaker`, `AndroidSpeaker`; change `SyncManager.isLocalOnly`; slim `MainActivity` to UI only.** Keep `MainActivity`'s look and the streaming bubble behaviour unchanged.
- [ ] **Step 4: Run all unit tests, then check by hand on the emulator.** `./gradlew :app:testDebugUnitTest`: all PASS. Then on the emulator:
  1. Send "hi" (a reply streams in).
  2. Send "use groq" (confirmation appears).
  3. Restart the app (the chat is kept).
  4. Sign in to the cloud account and confirm sync still says "Synced".
- [ ] **Step 5: Commit.** `git commit -m "Jarvis: move chat pipeline into testable AssistantCore"`

---

### Task 4: Vision brains

**Files:**
- Create: `VisionBrain.java`, `VisionChain.java`
- Modify: `GeminiBrain.java`, `OpenAICompatBrain.java` (implement `VisionBrain`), `BrainFactory.java` (`createVision`)
- Test: `VisionRequestTest.java`, `VisionChainTest.java`

**Interfaces:**
- Produces:
  - `interface VisionBrain { String see(String question, byte[] jpeg, String lang) throws JarvisClient.JarvisException; String label(); }`
  - `static JSONObject GeminiBrain.visionBody(String system, String question, String base64Jpeg)`: one user turn with parts `[{text: question}, {inline_data: {mime_type: "image/jpeg", data: base64}}]`, plus `systemInstruction`.
  - `static JSONObject OpenAICompatBrain.visionBody(String model, String system, String question, String base64Jpeg)`: messages `[system, {role: user, content: [{type: "text", text: question}, {type: "image_url", image_url: {url: "data:image/jpeg;base64,…"}}]}]`, `stream: false`, `max_tokens: 600`.
  - `static String OpenAICompatBrain.pickFreeVisionModel(JSONArray models, List<String> preferred)`: the first preferred id present, else the first id ending `:free` whose `architecture.input_modalities` contains `"image"`, else `null`.
  - `VisionChain(List<VisionBrain>)` tries each in order; it moves to the next on `JarvisException.retryable` (same rule as `FallbackBrain`).
  - `BrainFactory.createVision(Context c)` returns a `VisionBrain`, or `null` when no free provider has a key. Order:
    1. Gemini (newest flash via the existing chooser);
    2. NVIDIA `nvidia/nemotron-3.5-super-vl-120b-a12b`;
    3. OpenRouter (preferred `nvidia/nemotron-3.5-super-vl:free`, else `pickFreeVisionModel` over `GET /models`).

    Never Claude. The system prompt is `Persona.visionPrompt()` plus "Reply in Tamil." when `lang` is `ta`.

- [ ] **Step 1: Write the failing tests.**
  - `VisionRequestTest`: both body builders produce the JSON shapes above (assert paths, the `data:image/jpeg;base64,` prefix, `inline_data.mime_type`).
  - `pickFreeVisionModel`: given `[{id:"a:free", architecture:{input_modalities:["text"]}}, {id:"b:free", architecture:{input_modalities:["text","image"]}}]` and no preferred → `"b:free"`; with `["c"]` preferred and absent → `"b:free"`.
  - `VisionChainTest`: the first brain throws a retryable error and the second returns `"a cup"` → `"a cup"`; a non-retryable error stops the chain.
- [ ] **Step 2: Run them to make sure they fail.** `./gradlew :app:testDebugUnitTest --tests '*Vision*'`. Expected: FAIL.
- [ ] **Step 3: Implement.** `see()` posts the body with the existing HTTP helpers (no streaming) and parses the reply like `reply()`.
- [ ] **Step 4: Run the tests until they pass.** Same command. Expected: PASS.
- [ ] **Step 5: Commit.** `git commit -m "Jarvis: free vision brains with fallback (Gemini, NVIDIA VL, OpenRouter)"`

---

### Task 5: Look screen (live camera, photo on request, follow-ups)

**Files:**
- Create: `LookActivity.java` (`ComponentActivity`), `HudOverlay.java` (custom View), `PhotoTaker.java`, `Jpeg.java`
- Modify: `MainActivity.java` (`Actions.vision` / `liveCamera` open `LookActivity`), `AndroidManifest.xml` (`CAMERA` permission, `LookActivity`), `app/build.gradle.kts` (CameraX, androidx.activity)
- Test: `JpegTest.java` (scaling maths only)

**Interfaces:**
- Consumes: `BrainFactory.createVision`, `AssistantCore.addNote`, `Speaker`, `Phrases`.
- Produces:
  - `LookActivity` intent extras: `"camera"` (`"back"` or `"front"`, default `"back"`) and `"question"` (nullable; when set, a photo is taken 800 ms after the preview starts and the question is answered).
  - `static int[] Jpeg.targetSize(int w, int h, int maxEdge)`: the long edge is scaled down to `maxEdge`, never up. `static byte[] Jpeg.shrink(byte[] jpeg, int maxEdge, int quality)` uses `maxEdge 1024` and `quality 80`, and honours EXIF rotation.
  - `PhotoTaker.take(Consumer<byte[]> ok, Consumer<String> err)` uses CameraX `ImageCapture.takePicture` with an **in-memory** callback (no file output).
- Behaviour:
  - Full-screen `PreviewView` with `HudOverlay`: corner brackets, a slow scan line, and a pulsing "● CAMERA ON" dot.
  - Bottom answer card, 🎤 and text box for follow-ups, flip-camera button, and a back arrow.
  - Each question takes a fresh photo.
  - If the chosen brain is `local` or `computer`, show `Phrases.get("send_photo_q")` as a Yes/No dialog before every send.
  - With no vision brain configured, say "Add a free Gemini, NVIDIA or OpenRouter key in Settings to use the camera."
  - Each Q&A is added to the chat as `user: "📷 " + question` and `assistant: answer`. It is spoken in the question's language.
  - The camera unbinds in `onStop`.
  - Enter with a circular reveal from the screen centre (300 ms); exit with the reverse.

- [ ] **Step 1: Write the failing `JpegTest`.** `targetSize(4000,3000,1024)` → `{1024,768}`; `targetSize(3000,4000,1024)` → `{768,1024}`; `targetSize(800,600,1024)` → `{800,600}`.
- [ ] **Step 2: Run it to make sure it fails.** `./gradlew :app:testDebugUnitTest --tests '*JpegTest'`. Expected: FAIL.
- [ ] **Step 3: Implement `Jpeg`, `PhotoTaker`, `HudOverlay` and `LookActivity`, and wire up `MainActivity`'s actions.**
- [ ] **Step 4: Verify.**
  - Unit tests: PASS.
  - On the emulator (its virtual back camera shows a 3D room scene), with a real free Gemini or OpenRouter key if one is available in the session, otherwise a local stand-in server like the v4 tests:
    1. Type "what's in front of me?". `LookActivity` opens, takes a photo, and shows and speaks an answer.
    2. Switch the brain to "On this phone" and ask again. The consent dialog appears.
    3. Check `adb shell run-as com.carevaplus.jarvis find . -name '*.jpg'`: no files.
  - Take screenshots.
- [ ] **Step 5: Commit.** `git commit -m "Jarvis: Look screen - camera vision with HUD, follow-ups, consent in private mode"`

---

### Task 6: TV protocol (Android TV Remote v2)

**Files:**
- Create:
  - `app/src/main/proto/polo.proto` and `app/src/main/proto/remotemessage.proto`, copied from `github.com/tronikos/androidtvremote2` (`src/androidtvremote2/`) at a pinned commit (record the hash and the Apache-2.0 notice in a header comment). Add `option java_package = "com.carevaplus.jarvis.tv.proto";`.
  - `tv/TvKeys.java`, `tv/TvPairing.java`, `tv/TvRemote.java`, `tv/TvException.java`, `tv/Framing.java`
- Modify: `app/build.gradle.kts` (protobuf plugin, `javalite` generation, `protobuf-javalite`; `testImplementation` bcpkix)
- Test: `tv/TvPairingTest.java`, `tv/TvRemoteTest.java`, `tv/FramingTest.java`, `tv/FakeTv.java` (test helper)

**Interfaces:**
- Produces:
  - `Framing.write(OutputStream, MessageLite)` / `Framing.read(InputStream, Parser<T>)`: protobuf messages each prefixed by a varint length, as androidtvremote2 does. Confirm against its `pairing.py` / `remote.py` at the pinned commit.
  - `static byte[] TvPairing.secret(RSAPublicKey client, RSAPublicKey server, String code)`, with `code` the 6 hex characters shown by the TV. It is SHA-256 over client modulus, client exponent, server modulus, server exponent, and the bytes of `code[2..6]`, with the exact byte encodings from androidtvremote2 `pairing.py`. `static boolean TvPairing.codeMatches(byte[] secret, String code)` checks `secret[0] == code[0..2]` as hex.
  - `TvPairing(SSLSocketFactory f, String host)`: `void start()` sends PairingRequest(service_name `"atvremote"`, client_name `"Jarvis"`) → Options (HEXADECIMAL, 6 symbols, role INPUT) → Configuration, then waits for ConfigurationAck (the TV now shows the code). `void finish(String code)` sends Secret and expects SecretAck; a wrong code throws `TvException("wrong_code")`. The server certificate is read from the TLS session.
  - `TvRemote(SSLSocketFactory f, String host, int timeoutMs)`. `void connect()` uses port 6466:
    - answers RemoteConfigure with code1 `622` and device_info (model `"Jarvis"`, vendor `"Careva+"`, unknown1 `1`, unknown2 `"1"`, package_name `"com.carevaplus.jarvis"`, app_version `"5.0"`);
    - answers RemoteSetActive with active `622`;
    - answers every RemotePingRequest with RemotePingResponse(val1 = request val1);
    - tracks RemoteStart.started into `boolean isOn()`.

    Also `void key(int keyCode)` (RemoteKeyInject, direction SHORT), `void launch(String appLink)` (RemoteAppLinkLaunchRequest), `void close()`. A reader thread handles incoming messages.
  - `TvException(String reason)`, with reason one of `unreachable | not_paired | wrong_code | identity_changed | protocol`.
  - `TvKeys.forAction(String action)` maps `TvCommand.Action` to `android.view.KeyEvent` codes: `POWER_ON→26, POWER_OFF→26, VOL_UP→24, VOL_DOWN→25, MUTE→164, CH_UP→166, CH_DOWN→167, HOME→3, BACK→4, UP→19, DOWN→20, LEFT→21, RIGHT→22, OK→23, PLAY_PAUSE→85`. `TvKeys.appLink(String appId)` maps `youtube→"https://www.youtube.com", netflix→"https://www.netflix.com/title", prime→"https://app.primevideo.com", hotstar→"https://www.hotstar.com", spotify→"spotify://"`.

- [ ] **Step 1: Write the failing tests.**
  - `FramingTest`: write then read a `RemoteKeyInject` and the message round-trips. A 300-byte message gets a 2-byte varint prefix.
  - `TvPairingTest`:
    - A golden vector: two fixed RSA public keys (from bcpkix-generated test keys saved as hex constants) plus code `"A1B2C3"`, with the expected secret.
    - Produce it on the host with `pip install androidtvremote2` and its own pairing-secret code path (script kept at `app/src/test/resources/tv/golden.py`).
    - `codeMatches` is true for that code and false for `"00B2C3"`.
  - `TvRemoteTest`, using `FakeTv` (an `SSLServerSocket` with a bcpkix self-signed cert speaking the generated protos):
    - `handshakeAnswersConfigureAndSetActive`;
    - `answersPing` (fake sends val1 = 77, expects a response with 77);
    - `keySendsShortPress` (`key(24)` arrives as key_code 24, direction SHORT);
    - `launchSendsAppLink`;
    - `tracksPowerState` (fake sends RemoteStart started = false → `isOn()` is false);
    - `unreachableHostFailsFast` (`connect()` to a closed port throws `TvException("unreachable")` within 4000 ms).
- [ ] **Step 2: Run them to make sure they fail.** `./gradlew :app:testDebugUnitTest --tests '*.tv.*'`. Expected: FAIL.
- [ ] **Step 3: Implement `Framing`, `TvPairing`, `TvRemote`, `TvKeys` and `TvException`.** Copy the protos first and generate the Java classes.
- [ ] **Step 4: Run the tests until they pass.** Same command. Expected: PASS.
- [ ] **Step 5: Commit.** `git commit -m "Jarvis: Android TV Remote v2 protocol (pairing, keys, app launch) with fake-TV tests"`

---

### Task 7: TV pairing screen, remote panel and voice control

**Files:**
- Create: `tv/TvIdentity.java`, `tv/TvDiscovery.java`, `tv/TvController.java`, `tv/TvControllerLogic.java` (pure), `TvActivity.java`, `TvPanelView.java`
- Modify: `MainActivity.java` (`Actions.tv` → `TvController`; a "TV" quick chip), `SettingsActivity.java` (TV card: paired TV name, "Pair a TV", "Forget TV"), `AndroidManifest.xml` (`TvActivity`, `ACCESS_NETWORK_STATE`, `CHANGE_WIFI_MULTICAST_STATE`)
- Test: `tv/TvControllerLogicTest.java`

**Interfaces:**
- Consumes: `TvPairing`, `TvRemote`, `TvKeys`, `TvCommand`, `Phrases`.
- Produces:
  - `TvIdentity.sslFactory(Context)`:
    - Creates the client key on first use: AndroidKeyStore alias `jarvis_tv`, RSA 2048, self-signed by the KeyStore, purposes SIGN, digests SHA-256/384/512, paddings PKCS1 and PSS.
    - Returns an `SSLSocketFactory` whose KeyManager uses that key.
    - Its TrustManager accepts the TV's self-signed certificate. After pairing it **pins** the SHA-256 stored in pref `dev_tv_cert`; a mismatch throws `TvException("identity_changed")`.
  - `TvDiscovery.find(Context, int timeoutMs, Consumer<List<FoundTv>>)` uses `NsdManager` for `_androidtvremote2._tcp`. `FoundTv { String name; String host; }`.
  - Prefs: `dev_tv_name`, `dev_tv_host`, `dev_tv_cert`. All device-only, so never synced.
  - `TvControllerLogic.plan(TvCommand c, boolean isOn)` returns `List<Step>`:
    - `POWER_ON` when already on → `[say tv_on_already]`;
    - `POWER_ON`/`POWER_OFF` otherwise → `[key 26, say done]`;
    - `VOL_UP` with arg n → n × `[key 24]` then `say done`;
    - `OPEN_APP` → `[launch link, say done]`.

    `Step { String kind /*key|launch|say*/; int key; String text; }`. `TvControllerLogic.reasonToPhrase(String reason)` maps `unreachable→tv_unreachable`, `not_paired→tv_not_paired`, `identity_changed→tv_not_paired`.
  - `TvController.get(Context).run(TvCommand c, String lang, Consumer<String> spoken)`:
    - Runs off the main thread with one shared `TvRemote`, closed after 120 s idle.
    - If `connect()` fails as `unreachable` and `dev_tv_name` is set, it rediscovers once by name (3 s), updates `dev_tv_host` and retries.
    - It always answers with a `Phrases` text in `lang`.
  - `TvActivity`:
    1. Step 1 "Looking for your TV…": the discovery list.
    2. Step 2 "Enter the code shown on your TV": a 6-character hex field (auto-caps).
    3. Done: shows the remote panel.

    Help text: "On your Sony TV: Settings → Network & Internet → Remote start → On, so Jarvis can turn it on from standby."
  - `TvPanelView`:
    - Big round HUD buttons: power, vol ±, mute, ch ±, D-pad with OK, back, home, play/pause, and app tiles (YouTube, Netflix, Prime Video, Hotstar).
    - `List<View> hitTargets()` for hand mode.
    - Every press goes through `TvController`.

- [ ] **Step 1: Write the failing `TvControllerLogicTest`.**
  - `alreadyOn`: `plan(POWER_ON, true)` → one `say tv_on_already`.
  - `powerOff`: `plan(POWER_OFF, true)` → `key 26`, `say done`.
  - `volumeFive`: `plan(VOL_UP "5", true)` → 5 `key 24` steps.
  - `openYoutube`: `plan(OPEN_APP "youtube", true)` → `launch https://www.youtube.com`.
  - `rediscoversByName` (Review Focus 2): with a fake connector that fails `unreachable` on the old host and succeeds on the rediscovered host, `runWith(fakeConnector, fakeDiscovery, POWER_OFF)` sends `key 26` to the new host and saves it.
  - `reasonToPhrase("unreachable")` → `"tv_unreachable"`.
- [ ] **Step 2: Run it to make sure it fails.** `./gradlew :app:testDebugUnitTest --tests '*TvControllerLogicTest'`. Expected: FAIL.
- [ ] **Step 3: Implement `TvControllerLogic`, `TvIdentity`, `TvDiscovery`, `TvController`, `TvPanelView` and `TvActivity`, and wire up `MainActivity` and Settings.**
- [ ] **Step 4: Verify.**
  - Unit tests: PASS.
  - On the emulator:
    1. Open TV. It shows "Looking for your TV…", then "No TV found. Make sure the phone and TV are on the same Wi-Fi." after 5 s.
    2. Type "turn on the TV". The reply is `tv_not_paired`.
  - Real pairing can only be checked on the owner's Sony. Add it to the hand-over checklist in Task 13.
- [ ] **Step 5: Commit.** `git commit -m "Jarvis: pair and control the Sony Google TV by voice, text and remote panel"`

---

### Task 8: sherpa-onnx native integration and model assets

**Files:**
- Create:
  - `app/src/main/java/com/k2fsa/sherpa/onnx/*.kt`: the Kotlin API files needed for `OfflineTts` and `KeywordSpotter` (and the config classes they reference), copied from `github.com/k2-fsa/sherpa-onnx` tag `v1.12.21`, folder `sherpa-onnx/kotlin-api/`, with the Apache-2.0 header kept.
  - `app/src/main/assets/kws/` holding `encoder-*.int8.onnx`, `decoder-*.onnx`, `joiner-*.int8.onnx`, `tokens.txt`, `keywords.txt`, `SOURCE.txt`.
  - `app/src/main/assets/hand_landmarker.task` plus `app/src/main/assets/SOURCES.txt`.
  - `scripts/fetch-native.sh` (downloads and verifies everything below into place; idempotent).
  - `scripts/kws_check.py` (host verification).
- Modify: `app/build.gradle.kts` (`org.jetbrains.kotlin.android` plugin 2.0.21; `androidResources { noCompress += "onnx" }`), `.gitignore` (`app/src/main/jniLibs/`)

**Interfaces:**
- Produces:
  - `libsherpa-onnx-jni.so` and `libonnxruntime.so` in `jniLibs/arm64-v8a`, taken from `https://huggingface.co/csukuangfj/sherpa-onnx-libs/resolve/main/sherpa-onnx-v1.12.21-android.tar.bz2`.
  - KWS model from `https://huggingface.co/mobilebytesensei/sherpa-onnx-kws-zipformer-gigaspeech-3.3M` (a mirror of the official k2-fsa gigaspeech 3.3M KWS release, because GitHub release downloads are blocked here). Record the SHA-256 of every file in `assets/kws/SOURCE.txt`.
  - `keywords.txt` holds the line for `HEY JARVIS` with `:1.5 #0.25` (boost and threshold), tokenised with the model's `bpe.model` via `sherpa-onnx-cli text2token` on the host (`pip install sherpa-onnx sentencepiece`).
  - Hand model from `https://storage.googleapis.com/mediapipe-models/hand_landmarker/hand_landmarker/float16/latest/hand_landmarker.task`; record its SHA-256.
  - Offline English voice (downloaded at run time in Task 9, not bundled): `https://huggingface.co/csukuangfj/vits-piper-en_GB-alan-medium` (`en_GB-alan-medium.onnx`, `tokens.txt`, `espeak-ng-data/`).

- [ ] **Step 1: Write `scripts/kws_check.py`.**
  - It uses PyPI `sherpa-onnx` with the same KWS files.
  - Positives: synthesise "Hey Jarvis" with the Piper alan voice and with two other Piper English voices at normal speed.
  - Negatives: 60 s of other speech ("Hey Travis", "a service", "hey there, what time is it", and a paragraph of news-style text).
  - It prints the positives detected and the false triggers.
- [ ] **Step 2: Run it before tuning to get a baseline.** `python3 -I scripts/kws_check.py app/src/main/assets/kws`. Record the numbers.
- [ ] **Step 3: Tune until the check passes.** Adjust only the `keywords.txt` boost and threshold until positives are 3/3 and false triggers 0. Then write `fetch-native.sh` and run it.
- [ ] **Step 4: Verify the build.** `./gradlew :app:assembleRelease`; `unzip -l app/build/outputs/apk/release/app-release.apk | grep -E "libsherpa-onnx-jni|libonnxruntime|libjarvis_llama|kws/|hand_landmarker"`. Expected: all present, arm64-v8a only. Re-run `kws_check.py`: 3/3 and 0.
- [ ] **Step 5: Commit.** Commit the scripts, assets, Kotlin API and build changes; the `.so` files stay ignored. `git commit -m "Jarvis: bundle sherpa-onnx (wake word, offline voice) and hand-tracking model"`

---

### Task 9: Voice output — ElevenLabs first, offline voice when credits run out

**Files:**
- Create: `voice/ElevenLabsTts.java`, `voice/VoicePolicy.java` (pure), `voice/OfflineVoice.java`, `voice/VoiceChain.java` (implements `Speaker`), `voice/PcmPlayer.java`
- Modify:
  - `SettingsActivity.java` ("Voice" card: ElevenLabs key with a "Get free key" link to `https://elevenlabs.io/app/settings/api-keys`, voice id, a "Test voice" button, a "Download offline voice (about 70 MB)" button);
  - `Assistant.java` (uses `VoiceChain`);
  - `ModelDownloads.java` (generalise to also fetch the offline voice files into `filesDir/voice/`).
- Test: `voice/VoicePolicyTest.java`, `voice/ElevenLabsRequestTest.java`

**Interfaces:**
- Consumes: `Speaker`, `Phrases`, `Lang`.
- Produces:
  - Prefs: `eleven_key` and `eleven_voice` (synced); `dev_eleven_used`, `dev_eleven_limit`, `dev_eleven_reset` (epoch s), `dev_voice_offline_announced` (device-only).
  - `ElevenLabsTts(String key, String voiceId)`:
    - `static JSONObject body(String text)` → `{text, model_id: "eleven_flash_v2_5", voice_settings: {stability: 0.55, similarity_boost: 0.75, style: 0.15}}`.
    - `void speak(String text, PcmPlayer out)` posts to `https://api.elevenlabs.io/v1/text-to-speech/{voiceId}/stream?output_format=pcm_22050` with header `xi-api-key` and streams the PCM into `PcmPlayer` (AudioTrack, 22050 Hz, mono, 16-bit).
    - `Usage usage()` reads `GET https://api.elevenlabs.io/v1/user/subscription` into `character_count`, `character_limit`, `next_character_count_reset_unix`.
    - `class ElevenException extends Exception { final boolean quota; }`: `quota` is true for HTTP 401 with `quota_exceeded`, or 429 with a quota message.
  - `VoicePolicy`:
    - `static String choose(boolean hasKey, long nowSec, long used, long limit, long resetSec, int textLen)` → `"eleven"` or `"offline"`. Offline when there is no key, or when `used + textLen > limit` and `nowSec < resetSec`.
    - `static boolean shouldAnnounceOffline(boolean announced)`.
    - `static boolean shouldAnnounceBack(boolean announced, long nowSec, long resetSec)`.
    - `static boolean isExhaustion(ElevenException e)` → `e.quota`.
  - `OfflineVoice(Context)`: `say(text, lang)`. `en` → sherpa-onnx `OfflineTts` with the Piper alan voice when downloaded, else `AndroidSpeaker` (en-GB). `ta` → `AndroidSpeaker` with `ta-IN`.
  - `VoiceChain(Context) implements Speaker`:
    - It refreshes usage at most every 10 min and before the first reply of the day.
    - Chosen `"eleven"`: try ElevenLabs. On a quota error, mark exhausted, say `voice_offline` once, then use offline. On a network error, use offline for this reply only.
    - Chosen `"offline"`: say `voice_offline` once per cycle; after `resetSec`, say `voice_back` once.
    - `stop()` stops whichever is playing.
  - **The Jarvis voice:**
    - Before this task's Step 3, **ask the owner** to confirm spending ElevenLabs credits on designing the voice.
    - Then use the ElevenLabs MCP: `creative_design_voice` with the description "Calm, warm, articulate British English male butler in his fifties; measured pace, light dry humour, polished received pronunciation; not an imitation of any real person", the line "Good evening. The television is on, and I've taken the liberty of lowering the volume.", language English.
    - Let the owner pick a preview, then `creative_save_designed_voice` as "Jarvis Careva".
    - Put that voice id as the default for `eleven_voice`.
    - The owner's API key must come from the same ElevenLabs account. Say so in the Settings help text.

- [ ] **Step 1: Write the failing tests.**
  - `VoicePolicyTest`:
    - `noKeyIsOffline`;
    - `withinCreditsIsEleven` (used 1000, limit 10000, text 200);
    - `overCreditsBeforeResetIsOffline`;
    - `afterResetIsEleven`;
    - `networkErrorIsNotExhaustion` (`isExhaustion(new ElevenException(false))` is false; Review Focus 3);
    - `announceOnlyOnce`.
  - `ElevenLabsRequestTest`: `body("hi")` has `model_id` `"eleven_flash_v2_5"` and the three voice settings above.
- [ ] **Step 2: Run them to make sure they fail.** `./gradlew :app:testDebugUnitTest --tests '*.voice.*'`. Expected: FAIL.
- [ ] **Step 3: Design the voice (with the owner's OK), then implement the classes and the Settings card.**
- [ ] **Step 4: Verify.**
  - Unit tests: PASS.
  - On the emulator with an ElevenLabs key if the owner provided one:
    1. "Test voice" plays the Jarvis voice.
    2. Without a key, the offline voice speaks.
    3. A Tamil reply speaks through Android `ta-IN` (the emulator may lack Tamil TTS; then check the logcat line `OfflineVoice: ta unavailable, using default`).
- [ ] **Step 5: Commit.** `git commit -m "Jarvis: ElevenLabs voice with automatic offline fallback (English + Tamil)"`

---

### Task 10: "Hey Jarvis" listening service (screen off and locked)

**Files:**
- Create: `voice/WakeWord.java`, `voice/ListenStateMachine.java` (pure), `voice/ListenService.java`, `voice/HeadlessTurn.java`, `voice/VoiceLang.java` (pure), `voice/BootReceiver.java`, `AppVisibility.java`, `OppoGuideActivity.java`
- Modify:
  - `AndroidManifest.xml`:
    - permissions `RECORD_AUDIO`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MICROPHONE`, `POST_NOTIFICATIONS`, `RECEIVE_BOOT_COMPLETED`, `WAKE_LOCK`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`;
    - the service with `foregroundServiceType="microphone"`;
    - the receiver for `BOOT_COMPLETED`;
    - `OppoGuideActivity`.
  - `SettingsActivity.java` ("Hey Jarvis" card: on/off switch, voice language Auto / English / தமிழ், "Keep Jarvis listening on Oppo" button).
  - `MainActivity.java` (starts the service when enabled; handles the wake hand-off by opening speech input; mic button uses `VoiceLang` extras; handles the `start_listening` extra).
- Test: `voice/ListenStateMachineTest.java`, `voice/VoiceLangTest.java`

**Interfaces:**
- Consumes: `AssistantCore`, `Router`, `VoiceChain`, `TvController`, `Phrases`, sherpa-onnx `KeywordSpotter`.
- Produces:
  - Prefs: `wake_enabled` (synced, default false), `voice_lang` (synced: `auto|en|ta`, default `auto`), `dev_last_lang`.
  - `WakeWord(Context, Runnable onWake)`:
    - `start()` reads `AudioRecord` at 16 kHz mono through the spotter. Audio is never stored and never sent anywhere.
    - `stop()` releases the mic.
    - `start()` throws `IllegalStateException("mic_busy")` when AudioRecord fails to initialise.
  - `ListenStateMachine`:
    - States: `OFF, LISTENING, HANDOFF, MIC_BUSY`.
    - Events: `enable, disable, wake, turnDone, micFailed, retryTick`.
    - `String notificationText()`: `LISTENING`/`HANDOFF` → "Jarvis is listening for 'Hey Jarvis'"; `MIC_BUSY` → "Microphone busy - Jarvis will listen again when it's free".
    - `long retryDelayMs()` → 5000 in `MIC_BUSY`.
  - `VoiceLang.extras(int sdkInt, String setting, String lastLang)` → `Map<String,Object>` for the RecognizerIntent:
    - `auto` on API ≥ 34: `EXTRA_LANGUAGE="en-IN"`, `EXTRA_ENABLE_LANGUAGE_DETECTION=true`, `EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES=["en-IN","ta-IN"]`.
    - `auto` below 34: `EXTRA_LANGUAGE` = `ta-IN` if `lastLang` is `ta`, else `en-IN`.
    - `en`/`ta`: the fixed language.
    - Use the constant **string values**, so the code compiles against `compileSdk` and runs on older phones.
  - `ListenService`:
    - Foreground service with notification channel `listening`, low importance. The notification has a "Stop" action that sets `wake_enabled=false`, and tapping it opens `MainActivity`.
    - On wake, it plays a short rising chime (`ToneGenerator`), pauses `WakeWord`, then:
      - if `AppVisibility.foreground()` → hands off to the visible activity;
      - else runs `HeadlessTurn`.
    - Afterwards it resumes listening.
  - `HeadlessTurn(Context, Runnable done)`:
    - Uses `SpeechRecognizer` on the main thread with `VoiceLang` extras and an 8 s silence timeout.
    - Calls `AssistantCore.submit(text, keyguard.isKeyguardLocked())`. Its `View` speaks through `VoiceChain`.
    - Its `Actions`: `tv` → `TvController`; `vision`/`liveCamera`/`handMode` → speak `unlock` when locked, else `open_for_camera`.
    - Saves `dev_last_lang`.
  - `BootReceiver`: if `wake_enabled`, posts the notification "Tap to start listening for 'Hey Jarvis'" opening `MainActivity` with extra `start_listening=true`. Android blocks starting the mic at boot.
  - `OppoGuideActivity`: plain HUD page with 4 steps and buttons:
    1. "Allow Jarvis to run in the background" → `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`;
    2. "Open Jarvis app info" → `ACTION_APPLICATION_DETAILS_SETTINGS` (text: turn on Auto-launch and Allow background activity);
    3. "Lock Jarvis in Recents" (text: open Recents, pull Jarvis's card down to lock it);
    4. "Download offline speech for English and Tamil" → `Settings.ACTION_VOICE_INPUT_SETTINGS`.

- [ ] **Step 1: Write the failing tests.**
  - `ListenStateMachineTest`:
    - `wakeThenDoneResumes` (LISTENING → wake → HANDOFF → turnDone → LISTENING);
    - `micBusyRetries` (micFailed → MIC_BUSY, notification text as above, retryDelayMs 5000, retryTick → LISTENING);
    - `disableStops` (any state → OFF).
  - `VoiceLangTest`:
    - API 34 auto → detection on with both languages;
    - API 30 auto with last `ta` → `ta-IN`;
    - API 30 `en` → `en-IN`;
    - `ta` → `ta-IN`.
- [ ] **Step 2: Run them to make sure they fail.** `./gradlew :app:testDebugUnitTest --tests '*ListenStateMachineTest' --tests '*VoiceLangTest'`. Expected: FAIL.
- [ ] **Step 3: Implement the classes, the manifest entries and the Settings card.**
- [ ] **Step 4: Verify on the emulator** (API 34 image; the host mic is fed with `-allow-host-audio` or by `adb emu` audio injection of a WAV).
  1. Enable Hey Jarvis. The notification shows.
  2. Lock the emulator (`adb shell input keyevent 26`), play a "Hey Jarvis, tell me a joke" WAV made with the Piper voice. A spoken reply appears in logcat (`HeadlessTurn: reply`).
  3. Play "Hey Jarvis, what's in front of me". The spoken text is "Please unlock the phone first."
  4. Start another app recording (`adb shell cmd media.audio_policy` or a recorder app). The notification shows "Microphone busy".
  5. Reboot the emulator. The "Tap to start listening" notification appears.
- [ ] **Step 5: Commit.** `git commit -m "Jarvis: offline 'Hey Jarvis' wake word with screen-off and locked-phone voice answers"`

---

### Task 11: Gesture engine (pure Java)

**Files:**
- Create: `hand/HandFrame.java`, `hand/OneEuroFilter.java`, `hand/GestureEvent.java`, `hand/GestureEngine.java`
- Test: `hand/OneEuroFilterTest.java`, `hand/GestureEngineTest.java`

**Interfaces:**
- Produces:
  - `HandFrame { final float[] x, y; /* 21 MediaPipe landmarks, normalised 0..1, x already mirrored for the front camera */ final long tMs; }`. `null` means no hand.
  - `OneEuroFilter(double minCutoff, double beta, double dCutoff)`; `double filter(double value, double tSec)`. Defaults used by the engine: near mode `(1.0, 0.02, 1.0)`, far mode `(0.6, 0.01, 1.0)`.
  - `GestureEvent { String type; float x, y, dx, dy; }`. Types are String constants `CURSOR, PRESS, RELEASE, CLICK, DRAG, SWIPE_BACK, HAND_LOST`.
  - `GestureEngine`: `List<GestureEvent> update(HandFrame f)`; `boolean farMode()`. Rules (all numbers fixed here):
    - **Scale:** `scale = dist(landmark 0, landmark 9)`. Far mode when `scale < 0.16`, near when `scale > 0.20`; in between, keep the current mode.
    - **Cursor, near:** index tip (landmark 8) mapped from the box `[0.15, 0.85]` to `[0, 1]` on both axes, clamped.
    - **Cursor, far:** `anchor` = wrist position on the first frame after the hand appears; `gain = clamp(0.35 / scale, 1.5, 4.0)`; `cursor = clamp(0.5 + (tip − anchor) × gain)`.
    - **Pinch:** `ratio = dist(4, 8) / scale`. Press after 2 consecutive frames below 0.30 (far 0.35); release above 0.45 (far 0.50).
    - **Click:** press and release within 400 ms with cursor travel < 0.04.
    - **Drag:** after press, once held > 400 ms or travel ≥ 0.04, emit `DRAG` with per-frame dx/dy each frame until release. No `CLICK` after a drag.
    - **Swipe back:** not pressed, wrist x moves by ≤ −0.35 within ≤ 300 ms with |dy| < 0.15. At most one per 800 ms.
    - **Hand lost** (`null` frame): emit `HAND_LOST`; if pressed, also `RELEASE` without `CLICK`. The cursor stays where it was (no `CURSOR` events). The far-mode anchor resets.

- [ ] **Step 1: Write the failing tests** with a helper `frame(t, wristX, wristY, scale, tipX, tipY, pinchRatio)` that builds 21 landmarks with those properties.
  - `OneEuroFilterTest`: a constant input converges to itself; jitter of ±0.01 is reduced by at least 50% at rest.
  - `GestureEngineTest`:
    - `nearCursorMapsBox` (tip 0.15 → 0, 0.85 → 1, 0.5 → 0.5);
    - `farModeAmplifiesMotion` (scale 0.10: a tip move of 0.05 moves the cursor ≥ 0.15);
    - `modeHysteresis` (0.18 keeps the previous mode);
    - `quickPinchClicks`;
    - `longPinchDragsNoClick`;
    - `swipeLeftGoesBack` and `swipeRateLimited`;
    - `handLostWhilePressedReleasesWithoutClick` (Review Focus 5);
    - `singleFramePinchIgnored`.
- [ ] **Step 2: Run them to make sure they fail.** `./gradlew :app:testDebugUnitTest --tests '*.hand.*'`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run the tests until they pass.** Same command. Expected: PASS.
- [ ] **Step 5: Commit.** `git commit -m "Jarvis: gesture engine - cursor, pinch click/drag, swipe back, near/far modes"`

---

### Task 12: Hand mode screen (the "hologram")

**Files:**
- Create: `hand/HandTracker.java`, `hand/CoreRenderer.java` (GLSurfaceView renderer, GLES 2.0), `hand/HoloButton.java`, `hand/CursorView.java`, `HandModeActivity.java` (`ComponentActivity`)
- Modify: `MainActivity.java` (`Actions.handMode` and a "Hand" quick chip open `HandModeActivity`), `AndroidManifest.xml`, `app/build.gradle.kts` (`com.google.mediapipe:tasks-vision:1.2.3`)

**Interfaces:**
- Consumes: `GestureEngine`, `HandFrame`, `TvPanelView.hitTargets()`, `TvController`, `Phrases`.
- Produces:
  - `HandTracker(ComponentActivity a, Consumer<HandFrame> out)`:
    - CameraX front camera `ImageAnalysis` 640×480, `OUTPUT_IMAGE_FORMAT_RGBA_8888`, `STRATEGY_KEEP_ONLY_LATEST`.
    - MediaPipe `HandLandmarker` in `LIVE_STREAM` mode: `numHands 1`, detection, presence and tracking confidence `0.5`, GPU delegate with CPU fallback on error, model asset `hand_landmarker.task`.
    - Emits mirrored `HandFrame`s on the main thread, `null` when no hand.
    - `start()` / `stop()` bind and unbind the camera.
  - `CoreRenderer`:
    - Wireframe icosphere (subdivision 2) and 3 tilted orbit rings, additive cyan `#2FE6FF` glow on a transparent background.
    - Idle spin 12°/s.
    - `void rotateBy(float dxDeg, float dyDeg)` (drag) and `void pulse()` (click flash, 250 ms).
  - `HoloButton` (View):
    - Label plus icon glyph, cyan rim, `translationZ` 8 dp.
    - Idle float of ±4 dp over 3 s; a tilt `rotationY` following the cursor, max 12°.
    - `setHovered(boolean)` scales to 1.12 and brightens.
  - `HandModeActivity`:
    - Full-screen: the GL core in the centre; buttons **Camera, TV, Memory, Settings** on an arc below it; `CursorView` on top; "● CAMERA ON" indicator in the top-left.
    - Far mode scales the buttons ×1.4 and the cursor ×1.5.
    - Events:
      - `CURSOR` → move the cursor and hover the button under it;
      - `CLICK` → activate the hovered button, else `CoreRenderer.pulse()`;
      - `DRAG` → `rotateBy` when not over a button;
      - `SWIPE_BACK` → close the TV panel if open, else finish;
      - `HAND_LOST` → cursor fades to 30%.
    - Buttons:
      - Camera → `LookActivity`;
      - TV → slide in `TvPanelView` (its `hitTargets()` join hover and click);
      - Memory → speak and show `memory_soon`;
      - Settings → `SettingsActivity`.
    - Touch still works as a fallback.
    - The camera is on only while this screen is visible (`onStart`/`onStop`).
    - Needs the CAMERA permission; on refusal show "Hand mode needs the camera".
    - Enter with a 400 ms scale-and-fade from the chat's core; exit with the reverse.

- [ ] **Step 1: Verify the model loads.** Instrumented smoke test `app/src/androidTest/java/com/carevaplus/jarvis/hand/HandTrackerSmokeTest.java`: create a `HandLandmarker` from the asset in `IMAGE` mode and run it on a bundled test image `androidTest/assets/hand.jpg` (an open hand, photographed or rendered). Expect 1 hand with 21 landmarks.
- [ ] **Step 2: Run it to make sure it fails.** `./gradlew :app:connectedDebugAndroidTest --tests '*HandTrackerSmokeTest'` on the emulator (an x86_64 image needs the MediaPipe x86_64 libs, so run this test with a debug ABI filter that includes `x86_64`). Expected: FAIL (classes missing).
- [ ] **Step 3: Implement `HandTracker`, `CoreRenderer`, `HoloButton`, `CursorView` and `HandModeActivity`.**
- [ ] **Step 4: Verify.**
  - The smoke test passes.
  - Open hand mode on the emulator. It renders the core and the 4 buttons; the indicator shows; touch on TV opens the panel; leaving stops the camera (logcat `HandTracker: stopped`). Take screenshots.
  - Real gesture feel is checked on the owner's phone: add it to the Task 13 checklist.
- [ ] **Step 5: Commit.** `git commit -m "Jarvis: hand mode - 3D core and floating buttons controlled by mid-air gestures"`

---

### Task 13: Polish, docs, release build and hand-over

**Files:**
- Modify:
  - `MainActivity.java`: quick chips **Look · TV · Hand · Voice**; welcome text lists the new abilities in English with a Tamil line; transitions are a circular reveal to Look, a scale-fade to Hand and a slide to TV.
  - `jarvis/README.md`: new sections for camera, Hey Jarvis, voice, TV pairing (Sony "Remote start"), hand mode, the Oppo setup steps, privacy (what leaves the phone), and the APK changelog.
  - `jarvis/android/Jarvis-Careva.apk` (rebuilt).
- Create: `docs/superpowers/plans/2026-11-30-jarvis-stage1-checklist.md` (the owner's on-phone checklist).

- [ ] **Step 1: Write the checklist.** One line per check:
  1. install over v4 keeps chats;
  2. "Hey Jarvis" with the screen off;
  3. locked: TV works and the camera refuses;
  4. Tamil question gets a Tamil reply;
  5. "what's in front of me";
  6. pair the Sony;
  7. "turn on the TV" from standby;
  8. open YouTube on the TV;
  9. hand mode held and from 1.5 m;
  10. offline voice after credits (simulate by clearing the key);
  11. reboot shows the "Tap to start listening" notification;
  12. Oppo settings keep listening after 1 hour.
- [ ] **Step 2: Run every test and build the APK.** `./gradlew :app:testDebugUnitTest :app:lint` and `bash build.sh`. Expected: all tests PASS; lint has no errors; `apksigner verify` OK; the certificate matches v4; APK under 150 MB.
- [ ] **Step 3: Emulator walkthrough.** Chat, Look, TV (not-paired state), Hand, Settings (Voice, Hey Jarvis, TV cards). Take screenshots into `jarvis/docs/` (`app-v5-*.png`).
- [ ] **Step 4: Commit and push.** `git commit -m "Jarvis 5.0: camera vision, Hey Jarvis voice, TV control, hand mode"`. Push to `ccr-d47afbdd-rnt60s` and update PR #4's description.
- [ ] **Step 5: Hand over.** Send the APK and the checklist to the owner.
