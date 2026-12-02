# Jarvis 5.0: your on-phone checklist

None of this could be tried on a real phone while building (there was no phone or emulator), so these checks are yours.
Each line says what to do and what should happen. If something fails, note which line and what you saw.

Install `Jarvis-Careva.apk` over your current Jarvis. Allow the camera, microphone and notifications when asked.

## 1. Install and old data

- [ ] First: pair the TV, then say or press **Volume up**. If it says the TV is not paired, tell Claude.
- [ ] Install the APK over version 4 (do not uninstall first). Open it: your old chats, brain choice and keys are still there.
- [ ] Send "hi": a reply streams in and is spoken (if "Speak replies" is on). The chips above the message box read **Look, TV, Hand, Voice** and then the work chips.
- [ ] Send "use groq": a note confirms the switch and the status chip changes. "Which brain are you using?" answers.
- [ ] Close and reopen the app: the chat is kept. Stop (■) works during a reply, Retry works on an error, ＋ starts a new chat.
- [ ] Signed in to the cloud account: sync still says "Synced". (Photos and TV pairing are never uploaded.)

## 2. Pair the Sony TV (do this first: the most likely thing to fail on the real phone)

The phone must prove its identity to the TV using the phone's secure key store, and only a real TV can confirm that works.

- [ ] On the TV: Settings, Network & Internet, **Remote start**, **On**. Phone and TV on the same Wi-Fi.
- [ ] In Jarvis: tap **TV** (or Settings, TV, Pair a TV). Your Sony appears in the list. Tap it: a code appears on the TV. Type the code: the remote panel appears.
- [ ] If pairing fails, note exactly what the app said, and whether the TV showed a code. Do not worry about the other TV lines until this works.
- [ ] Volume up, mute, Home, Back and the arrow keys work from the panel. Say or type "volume up 5": volume rises.
- [ ] Put the TV in standby, then say or type "turn on the TV": it wakes and Jarvis says "Done." Say it again while on: "The TV is already on."
- [ ] "Turn off the TV" turns it off. Saying it again: "The TV is already off." The panel's power button always works as a toggle, even from standby.
- [ ] "Open YouTube": YouTube opens on the TV. Try Netflix and Prime Video too.
- [ ] Unplug the TV, then "turn on the TV": a quick "I can't reach the TV..." message. After the router gives the TV a new address, the next command should still find it.
- [ ] Settings, TV, **Forget TV**, then "turn on the TV": "The TV isn't paired yet..."

## 3. Camera ("what's in front of me")

- [ ] Add a free Gemini key in Settings and choose Gemini or Groq. Type "what's in front of me?": the Look screen opens with a circular reveal, asks for the camera once, then shows "Looking..." and an answer that is spoken. Going back shows the question and answer in the chat.
- [ ] In Look: type a follow-up, and use the microphone. Each question takes a fresh photo. The flip button switches front and back cameras.
- [ ] Ask a Tamil question: the answer comes back in Tamil.
- [ ] Switch the brain to "On this phone": asking again shows "This needs an online vision model. Send the photo?". **No** sends nothing.
- [ ] Remove all free keys: the message says to add a free Gemini, NVIDIA or OpenRouter key.
- [ ] Switch "Speak replies" off: the answer shows but is silent.
- [ ] Leave Look (back, Home, lock the phone): the camera indicator goes away.
- [ ] Privacy: no photo files appear in the Gallery or in the phone's Pictures/DCIM folders after using Look.

## 4. "Hey Jarvis" (listening)

- [ ] Settings, **Hey Jarvis**, switch on, allow microphone and notifications. The notification "Jarvis is listening for 'Hey Jarvis'" appears with a Stop button, and Settings shows the same text.
- [ ] Turn the screen off. Say "Hey Jarvis, tell me a joke": a rising chime, then a spoken joke. Next time you open the app, the question and answer are in the chat.
- [ ] Lock the phone (PIN or pattern). Say "Hey Jarvis, tell me a joke": it still answers aloud. "Hey Jarvis, turn on the TV": the TV works while locked.
- [ ] Still locked: "Hey Jarvis, what's in front of me" and "Hey Jarvis, what did I ask you earlier" both answer "Please unlock the phone first." (The camera, chat history, brain switching and settings stay closed while locked.) Also locked: ask "What did we discuss yesterday" or "Summarise our conversation": Jarvis answers without any past conversation (it cannot recall earlier chats while locked).
- [ ] Say a Tamil question after "Hey Jarvis" (voice language: Auto): the reply is in Tamil. If the first Tamil try answers in English, set the voice language to தமிழ் once, or ask once with the Voice chip. On Android 13 or older, Auto follows the last language you spoke.
- [ ] Start a phone or WhatsApp call: within a few seconds the notification says "Microphone busy - Jarvis will listen again when it's free". After the call it goes back to listening within about 5 seconds.
- [ ] With the Jarvis chat open, say "Hey Jarvis": a chime, the phone's speech dialog opens, and the answer appears in the chat. Tapping the Voice chip by hand works too, and listening resumes afterwards.
- [ ] Leave the TV news on for 30 minutes with Hey Jarvis enabled: there should be no false wakes (no chime, no answer).
- [ ] Battery note: while listening, Jarvis keeps the phone's processor awake, which uses some battery. Look at Settings, Battery after a few hours and decide if you want it on all day.
- [ ] After Jarvis speaks a long reply, it waits (up to 20 seconds) before it listens again, so a "Hey Jarvis" said right after a long answer can be missed. Wait a moment and say it again. That is expected.
- [ ] Tap **Stop** on the notification: it disappears and the Settings switch turns off.
- [ ] Restart the phone with Hey Jarvis on: a notification "Tap to start listening for 'Hey Jarvis'" appears. Tap it: Jarvis opens and the normal listening notification comes back.

## 5. Oppo settings (keep listening)

- [ ] Settings, **Keep Jarvis listening on Oppo**. Do steps 1 to 4: allow background use (it then shows "Allowed"), turn on Auto-launch and Allow background activity in app info, lock the Jarvis card in Recents, download offline speech for English (India) and Tamil.
- [ ] Leave the phone locked for an hour, then say "Hey Jarvis, what time is it": it still answers.

## 6. Voice

- [ ] Settings, **Voice**: paste the ElevenLabs key and a voice ID from the same account, tap **Test voice**. It shows the credits used and speaks a sample.
- [ ] Tap **Download offline voice** (about 80 MB, use Wi-Fi). Progress shows. Kill the app halfway and try again: it continues. After it finishes, English replies use the offline voice when needed.
- [ ] Clear the ElevenLabs key (this simulates the credits running out): replies are spoken in the offline voice and Jarvis says once that it switched to the offline voice.
- [ ] Tamil replies are spoken in Tamil. If you hear English-sounding Tamil, install the Tamil voice in Google's text-to-speech settings.
- [ ] Send a new message while Jarvis is speaking: the old speech stops promptly. The stop button in chat and in Look also stops speech.

## 7. Hand mode

- [ ] Tap **Hand** (or say "hand mode"): the screen scales in, a spinning cyan core with rings shows, four buttons float around it, and "CAMERA ON" shows top left.
- [ ] At about 30 cm: the cursor follows your index fingertip. Pinch a finger to your thumb on a button: it activates. Pinch on empty space: the core flashes. Pinch and move on empty space: the core rotates.
- [ ] From about 1.5 m: the buttons and cursor are bigger and still usable. Pinching from far away can be read as a drag instead of a click. If that happens, note it: it is a known weak spot.
- [ ] Swipe your hand sideways: it closes the TV panel if open, otherwise leaves hand mode.
- [ ] The **TV** button opens the TV panel (hover and click by hand and by touch, and a Close button). Camera, Settings and Memory buttons work; Memory speaks its text.
- [ ] Leave the screen (back, Home): the camera indicator goes away. Deny the camera permission once: it says hand mode needs the camera, and touch still works.
- [ ] Use hand mode for five minutes: note any heat or fast battery drain.
- [ ] Hand test needs a real photo: put a clear photo of an open hand (palm to the camera, plain background) at `jarvis/android/app/src/androidTest/assets/hand.jpg`, plug in the phone and run `./gradlew :app:connectedDebugAndroidTest --tests '*HandTrackerSmokeTest'`. It should find 1 hand with 21 points. (Only needed if you want the automatic hand test.)

## 8. Tamil wording: please read these aloud and tell me if any sounds wrong

These are the fixed Tamil replies in `app/src/main/java/com/carevaplus/jarvis/Phrases.java`. The ones most worth checking:

- needs_setup: "முதலில் Jarvis-ஐத் திறந்து அதை அமைக்கவும்." (open Jarvis and set up its brain first)
- tv_off_already: "டிவி ஏற்கனவே ஆஃப் ஆக உள்ளது." (the TV is already off)
- tv_cant: "மன்னிக்கவும், டிவியில் அதைச் செய்ய முடியவில்லை." (sorry, I can't do that on the TV)
- Also: unlock, done, tv_on_already, tv_unreachable, tv_not_paired, open_for_camera, voice_offline, voice_back, send_photo_q, memory_soon.
- Ask the TV questions in Tamil too ("டிவியை ஆன் பண்ணு", "டிவி சத்தம் கூட்டு") and check Jarvis understands.
