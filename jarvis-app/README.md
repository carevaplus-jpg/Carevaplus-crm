# JARVIS 0.6.0

A personal voice assistant for Android: wakes on "Hey Jarvis", talks in Tamil and English,
thinks with big open models on free cloud services, acts on the phone, and remembers you
privately. Personal use only.

## New in 0.6.0: mic fix, proactive, self-update, Siri-style glow

- **"Hey Jarvis" microphone fix:** if the phone gives JARVIS pure silence, it tries six microphone inputs in turn and remembers the one that works. It reopens the microphone each time you open JARVIS (Android only lets an app start hearing while it's open), and Settings › Test "Hey Jarvis" now shows the input in use, whether another app is recording, and a **Fix microphone** button. The mic meter is on a decibel scale, so quiet speech shows.
- **Very proactive (default):** the morning briefing on your first unlock after 5 am, a look at tomorrow on the first unlock after 7 pm, a heads-up 30 minutes before events (as well as 10), a rain warning, and a reminder to charge at night. Quiet when the phone is on silent. Settings › How JARVIS acts on its own: Quiet, Normal or Very proactive.
- **Updates itself:** every 6 hours JARVIS reads `jarvis/update.json` on the `jarvis-updates` branch, downloads a newer signed APK from this repository's GitHub releases (by itself on Wi-Fi), checks its SHA-256 and installs it with Android's installer. The first update asks for one tap; after that Android 12+ can update it quietly. Settings › Updates has Check now.
- **Siri-style glow:** while JARVIS listens, thinks or talks over another app, bands of colour flow round the screen edge and swell with the voice, with a small glass caption. Our own drawing. Needs "Display over other apps"; on a locked phone the full voice screen opens as before.

## New in 0.5.0: Liquid Glass

- **An Apple-style look in the manner of iOS 26 Liquid Glass** (the new default; Settings › Look switches back): clear glass panels with light rims and a sheen, a moving colour wallpaper behind them, big bold titles, springy buttons and a floating glass bar.
- **A glowing colour edge round the screen** while JARVIS listens, thinks or talks, swelling with its voice.
- **A glass orb** with colours swirling inside in place of the reactor.
- **Face-scan style animation** when the app opens and when "Hey Jarvis" lights the locked screen. It's an animation only, not a face lock.
- All drawn in code: no Apple icons, sounds or artwork.

## New in 0.4.0: voice first

- **A natural neural voice on the phone.** Settings › JARVIS's voice: download Alan (British, 67 MB, instant on any phone) or the studio pack (four British men: George, Lewis, Daniel, Fable; 132 MB; the most human-sounding, needs a quicker phone). Both run on the phone with sherpa-onnx, offline, with no limits. Tamil keeps the phone's Tamil voice. The app shows how fast the voice runs on your phone.
- **The HUD moves with the real sound** of JARVIS's voice, not a fake pulse.
- **"Hey Jarvis" with the screen off or locked.** It keeps listening in the dark and lights the screen with the voice mode over the lock screen. Anything that opens apps or reads messages still waits for you to unlock. A switched-off phone can't listen; after a restart, a notification asks for one tap.
- **God mode**: a full-screen voice interface with an energy field, a 96-bar sound ring, counter-rotating rings and a reactor heart. Typing hides behind a keyboard button, because talking comes first.

## New in 0.3.0: closer to the film JARVIS

- **Butler manner.** Calm, precise and dryly witty, in British English, calling you "sir" now and then (change it in Settings, or switch back to the friendly manner). All lines are original.
- **"Yes, sir?"** JARVIS answers out loud when woken, then listens (or just chimes, if you prefer).
- **Status briefings.** "Status report", "brief me" or "good morning" gives the time, weather, battery, today's calendar, waiting notifications and your next alarm, made on the phone. The first talk of the morning gets one automatically.
- **Heads-ups.** JARVIS speaks up when the battery reaches 20, 10 and 5 percent, when it's fully charged, and 10 minutes before a calendar event. It stays quiet when the phone is on silent, and hides event names while the phone is locked.
- **Arc HUD.** A new home screen: a reactor-style core with rings that follow your voice, sweep while thinking and ripple while talking, a battery arc, and live readouts for time, power, weather and agenda. A short start-up readout plays when JARVIS opens.
- **Talk like a conversation.** After each answer JARVIS listens for a few seconds, so you can carry on without saying its name. Say "Hey Jarvis" while it's talking to interrupt it.
- **More phone control.** Play, pause and skip music, set the volume, lock the phone, take a screenshot, Do Not Disturb, and the Wi-Fi, Bluetooth and internet panels.
- **Weather** from Open-Meteo, free with no key, for your rough location or a city you type.

What a phone can't do: there are no suits, house systems or real projected holograms to run (the pyramid view needs a plastic prism), the voice is a phone voice rather than any actor's, and calls, messages and anything that sends, pays or deletes still wait for your yes.

## What's inside

| Part | How it works |
| --- | --- |
| Wake word | openWakeWord's "hey jarvis" model, running on the phone in a foreground service. Audio never leaves the phone until it hears its name. |
| Listening | Android's speech recognizer, on-device when the phone supports it. English (India) or Tamil. |
| Brain | OpenAI-style chat with tools. Groq (gpt-oss-120b, Qwen, gpt-oss-20b) first, then Cerebras, OpenRouter and NVIDIA free tiers; your own model (e.g. on Modal) optional. When one free limit runs out, the next one takes over. |
| Speaking | The phone's own voices, Tamil or English per sentence, starting on the first sentence while the rest streams. |
| Actions | Open apps, call and message (always after your yes), alarms, timers, search, maps, music, flashlight, notifications, battery, and with Screen access: read, translate, tap, scroll and type. |
| Memory | Facts you tell it, encrypted with the Android Keystore. See and delete them in Settings › Memory. |
| 3D hologram | A real 3D point-cloud core with orbit rings, drawn in Compose. Full-screen view, plus a pyramid view (four copies) for a clear plastic phone hologram pyramid. |
| Camera vision | Back camera photo (max 1024 px JPEG) sent to Groq's free vision model `qwen/qwen3.8-27b`, or your own model. Say "what do you see" or tap the eye button. |
| Hand gestures | Google MediaPipe Gesture Recognizer on the front camera, on the phone: thumbs up = yes, thumbs down = no, open palm = stop, point up = talk, victory = camera. A thumb only answers a question that is on screen. |
| Eye control | MediaPipe Face Landmarker blendshapes: look up or down and hold to scroll, close both eyes about a second to talk. |
| Offline brain | Optional, off by default. llama.cpp built into the app; downloads Qwen2.5 0.5B (0.49 GB) or 1.5B (1.12 GB) from Qwen's Hugging Face page only when you tap Download. Used when the cloud can't answer, and for private questions. |
| Sounds | Chimes and haptic taps made in code; voice speed and pitch in Settings. |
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

- llama.cpp is fetched by the workflow at a fixed commit into `android/third_party/` and built with the NDK.
  `native-test/` runs the same C++ on a computer with the real small model.

## Limits

- Hands and eyes run only while the JARVIS screen is open (Android doesn't let apps use the camera in the background), and use extra battery.
- The offline models are small: fine for short answers, much weaker than the cloud brain, and weak at Tamil.
- Photos you ask about go to Groq (or your own model) to be read.

## Credits

Hands and eyes: [MediaPipe](https://ai.google.dev/edge/mediapipe) models by Google (Apache 2.0).
Offline brain: [llama.cpp](https://github.com/ggml-org/llama.cpp) (MIT) and Qwen2.5 models (Apache 2.0).
Wake word: [openWakeWord](https://github.com/dscripka/openWakeWord) by David Scripka. Code Apache 2.0;
pre-trained models CC BY-NC-SA 4.0 (non-commercial).
