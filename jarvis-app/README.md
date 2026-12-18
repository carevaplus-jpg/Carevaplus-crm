# JARVIS 0.1.0

A personal voice assistant for Android: wakes on "Hey Jarvis", talks in Tamil and English,
thinks with big open models on free cloud services, acts on the phone, and remembers you
privately. Personal use only.

## What's inside

| Part | How it works |
| --- | --- |
| Wake word | openWakeWord's "hey jarvis" model, running on the phone in a foreground service. Audio never leaves the phone until it hears its name. |
| Listening | Android's speech recognizer, on-device when the phone supports it. English (India) or Tamil. |
| Brain | OpenAI-style chat with tools. Groq (gpt-oss-120b, Qwen, gpt-oss-20b) first, then Cerebras, OpenRouter and NVIDIA free tiers; your own model (e.g. on Modal) optional. When one free limit runs out, the next one takes over. |
| Speaking | The phone's own voices, Tamil or English per sentence, starting on the first sentence while the rest streams. |
| Actions | Open apps, call and message (always after your yes), alarms, timers, search, maps, music, flashlight, notifications, battery, and with Screen access: read, translate, tap, scroll and type. |
| Memory | Facts you tell it, encrypted with the Android Keystore. See and delete them in Settings › Memory. |
| Privacy | Passwords, codes, bank, card and Aadhaar numbers and your own health or money are never sent to the cloud. While the phone is locked it won't read notifications or make calls. |

## Set up on the phone

1. Install the APK (allow installs from your file manager or browser when Android asks).
2. Open JARVIS › Settings › Brain › Groq › **Get free key**, make a key, paste it, tap **Test my brain**.
   Backups (Cerebras, OpenRouter, NVIDIA) are optional but give more free questions a day.
3. Tap the orb and allow the microphone.
4. Settings › Hey Jarvis › turn it on. Then under "What I can reach", allow Contacts, Phone calls,
   Notification access, Screen access, Display over other apps and Keep running as you like.
   For Notification and Screen access, Android may first ask you to open App info › ⋮ › Allow restricted settings.
5. Optional: Quick Settings › edit › add the "Talk to JARVIS" tile.

## Build

- `core/` is plain Kotlin and runs its tests anywhere: `cd core && gradle test`.
- `android/` is the app. GitHub Actions (`.github/workflows/jarvis.yml`) builds it and puts the
  unsigned APK on the `claude/jarvis-app-build` branch. It is signed with the owner's JARVIS key
  outside the build, so every update installs over the last one.

## Not in 0.1.0 yet

On-phone offline brain, camera vision, hand gestures, eye tracking and the 3D hologram view
are planned for later versions (see the plan doc).

## Credits

Wake word: [openWakeWord](https://github.com/dscripka/openWakeWord) by David Scripka. Code Apache 2.0;
pre-trained models CC BY-NC-SA 4.0 (non-commercial).
