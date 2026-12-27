# JARVIS 4.1.0

A personal voice assistant for Android: wakes on "Hey Jarvis", talks in Tamil and English,
thinks with big open models on free cloud services, acts on the phone, and remembers you
privately. The code in this folder is under the MIT licence; see `NOTICE.md` for the parts that aren't.

## New in 4.1.0: quick and smooth

- **Jobs go on the moment the next thing is there** (`core/Ready.kt`). Before, every step waited for the whole screen to go quiet, which a
  page with anything moving on it never does. JARVIS now looks for what it needs next and presses it once it's there and stands still. The
  first step of an answer is taken while the rest is still arriving, and "done" is checked on the phone against what the page shows
  instead of being asked of a brain a second time. Jobs the owner taught it work the same way.
- **Settings pages have a door of their own** (`core/SettingsPages.kt`): "open the battery settings", in English or Tamil, goes straight to that page of the
  phone's Settings, and a longer job starts there instead of scrolling for the row. A maker may call the row what it likes.
- **It hears the end of a sentence by itself** (`core/TurnEnd.kt`): a whole order ends almost at once, one that hangs on "and" or
  "to" gets time, in Tamil too. The listener stays warm for a minute, tries again when Android's own one stumbles, and picks the name this phone has.
- **The voice starts sooner**: the line to the voice is opened while the owner still talks, and the first piece is short.
- **The brains** (`core/Brain.kt`): each one's usual pace is learnt, one that is nearly empty goes to the back, an answer that breaks off is
  carried on by the next, and "no connection" is said when that's what it is. The free services' model lists are as they are in December 2026.
- **Memory** (`core/Kin.kt`): things said before are found when they're asked for in other words, in Tamil and English and across spellings.
- **Drawing**: the core's thousand marks go to the graphics chip in some thirty calls, slow light is painted ten times a second on a sheet of its
  own, and how loud the owner talks no longer lays the page out anew. The character moves sixty times a second on a phone that can.
- **The first opening** (`ui/Opening.kt`): the home page's first picture comes in layers, one a frame, so a slow phone never holds the app up
  long enough for Android to close it.
- **Battery** (`WakeEar`): the "Hey Jarvis" detector rests while the room is quiet and hears the last second again when somebody starts to speak.
- **Underneath**: Kotlin 2.5, Gradle 9.9, Android's build tools 9.5, Compose of December 2026 and the other libraries at their newest stable versions, built for Android 16.
- **Timing it**: `android/scripts/lab` times two versions side by side on one test phone, with a stand-in ear and brain.

## New in 4.0.0: somebody to talk to

JARVIS has a character: a small person of its own design, with a face that listens, thinks, talks and feels. There are three to
pick from (the futurist, the gentleman, the bright one), all invented for this app.

- **It talks with JARVIS's real voice.** The mouth is read from the sound itself, fifty times a second (`core/persona/Lips.kt`), so it
  fits every voice and Tamil as well as English. The feelings come from the words by simple rules (`Heart.kt`), which costs nothing.
- **Anywhere on the phone.** Over other apps in place of the orb: drag it and it stays exactly there, pinch it bigger or smaller, tap to
  talk, tap twice for "what's this?", drop it on the cross to send it away for an hour. When JARVIS has to touch the place it stands on,
  it steps aside. On the home screen it stands in the middle of the rings.
- **On the TV too.** The TV app draws it on JARVIS's own screen and, once the owner allows it on the TV, over other TV apps. The remote's
  arrows move it, or the phone's Character page, or "stand on the left on the TV". It speaks there in the phone's voice when there is one.
- **What a TV may not allow.** "Display over other apps" is hidden on some TVs. Then the Accessibility page has "JARVIS character" as
  another way in (it asks for no reading and no pressing), or a computer: `adb shell appops set com.jithish.jarvis.tv SYSTEM_ALERT_WINDOW allow`.
  Without either it stays on JARVIS's own screen. Android's Settings and some protected screens hide every app's windows, this one's too.
- **How it's drawn.** Sculpted in code in `studio/`, baked into `people/`, and drawn with OpenGL ES 3 by one engine in `core/persona` on the
  phone, the TV and the studio computer. At rest it needs about sixteen pictures a second, and none with the screen off.
- **Updates.** A look for a new version that reaches nothing is tried again after a quarter of an hour instead of six hours, and GitHub's
  second address is used when the first doesn't answer. The Updates page says which version is here, which is the newest and when it looked.

## New in 3.7.0: it talks to customers, and fills the TV

**The front desk.** When a customer calls and nobody picks up, JARVIS answers on the owner's own SIM, says that it is an AI
assistant, asks in Tamil or English what is needed, for whom, where and from when, and keeps a note. New callers go into the
office's own list of enquiries once the office has allowed it; until then they wait on the phone.

- Off until it's switched on, and it can't be switched on before a **test call** from another phone has shown that this phone lets
  it hear and speak on a call. Android gives no ordinary app that right, so it goes through the free, open helper app
  [Shizuku](https://shizuku.rikka.app/) (`call/CallShell.kt`). Which way works differs between makers; the test call goes through
  them and keeps the one that does. On some phones none will.
- Every sentence that a caller can hear is written in `core/FrontDesk.kt`. The brain only sorts what they said into fields, so no
  price, promise or advice can be made up. Somebody in danger is told to call 108 first.
- The sound of a call goes to the owner's own Groq account to be written down and is not kept on the phone. The words are kept,
  encrypted, for thirty days.
- People in the owner's contacts just ring. "I'll take the call" hands a call over at any moment.
- Missed callers can get one WhatsApp message a day, sent when the phone is unlocked and free.

**The command centre on the TV.** A small app for Android TV and Google TV (`android/tv`) shows the jobs, the front desk and the
business in counts across the whole screen, and passes on what's said into the TV's remote (press OK).

- Joined once with a code of eight letters on the TV; everything between the two is locked (`core/TvLink.kt`). The phone goes to
  the TV, so nothing on the phone waits for connections.
- The TV never gets results, messages, contacts or callers' names. With "Names of jobs" off it shows only "Job 1".
- From the remote, JARVIS runs the TV, looks things up and handles jobs. Messages, calls and contacts stay shut unless the owner
  trusts the remote.

The server's part of the front desk is `server/careva/enquiry.sql` with its undo beside it; it isn't live until the owner says so.

## New in 3.6.0: many jobs at once, and a command centre

- **One big job, split up.** "Plan the opening of my shop", "Start a mission to ...", in English, Tamil or a mix. JARVIS splits it into up
  to 8 parts that say which others they build on. Whatever doesn't have to wait is worked on at the same time, up to 6 parts of
  one job. At the end the parts are put together into one document, list or answer, with "What I couldn't do" under it.
- **Several jobs.** Up to 4 at a time: "Start two jobs: ...; ...". Ask "how is the trip going", or say pause, continue, stop, or
  "change the trip: keep it under 20,000". Only the parts a change touches are done again.
- **Free brains share the work.** Every connected model is a lane with its own free limit, read from the service's own answers. When one is
  used up its part goes on in another, and the job says so. When all are, the job sleeps with no work for the phone, and an
  alarm wakes it when the first is back. Talking to JARVIS always comes first.
- **It goes on without you.** In other apps, with the screen off, and after Android closes JARVIS. A part that had already sent
  something isn't done a second time. The note in the shade shows how far it is, with Pause.
- **Your screen is yours.** A part that has to work inside another app waits for "Use my screen". Payments and permanent deletes
  still wait for one yes, and text from the web can't make a job write to anyone.
- **The command centre.** The jobs stand round the core as a ring, one piece for each part. A line of light runs from each brain to the part it
  is working on, and under it every job shows its parts on one clock, so you can see what ran together. Then the TV, the business totals (on the
  phone only, never sent to a brain), finished work and the daily routines. Nothing is drawn again while no job is at work.
- **Measured on a test phone with stand-in brains** (each answers after a fixed wait, so only the queue is measured): a job of 8 parts ran up to
  6 at once and took 28 s on four brains, 85 s on one. Idle, the command centre used about 1 % of the processor and 47 MB; a job sleeping
  through a used-up limit used 0.1 %, woke by its alarm and finished. Not yet tried with real brains' limits, or on the owner's own phone.

## New in 3.5.0: say a title, and it starts on the TV

- **By name.** "Play Naa Ready on the TV", "TV la Leo paattu podu", "Sun News podu". JARVIS finds the exact video and the
  TV opens it, so it starts instead of stopping at a search page. With a free YouTube key (TV page, 100 searches a day) that
  uses YouTube's own search; without one a web search finds the address, and YouTube is asked for its real title before
  it's sent, so a made-up address never reaches the TV. YouTube's search pages are never read by the program.
- **The paid apps.** "Play Stranger Things on Netflix on the TV" is said to the TV's own assistant over the same Wi-Fi line,
  silently, as a remote with a microphone does. Where that isn't possible the title's page is opened: on Netflix and
  JioHotstar Play is pressed too, on Prime Video it isn't, because that button can be Rent or Buy.
- **What's on the phone.** "Play this on the TV" goes on from the same place and pauses the phone (needs Notification access).
- **After it.** "Pause", "play", "next", "skip ad", "again" and the volume are about the TV for four minutes. Pause and play are
  buttons of their own now, not one that flips. Inside Netflix the TV's own buttons are used, as it ignores Google's remote.
- **It says what happened.** JARVIS looks at which app came to the front, and says when it only opened a search or an app. It
  can't see whether the video itself runs. "How it went" on the TV page lists each step with its time.
- **Pairing.** A TV that already knew another phone named only that phone's certificate, and then JARVIS showed none. It always
  shows its own now, in the form newer TVs expect.
- Tested on an emulator with a stand-in Google TV, Sony TV and YouTube search. Not yet on a real TV, and how Netflix, Prime Video
  and JioHotstar treat an address comes from other people's reports.

## New in 3.4.0: working in the open, whatever you ask

- **The light and the arrow for everything on the phone.** Opening an app, a message, a switch, an alarm, music, a search: each shows what JARVIS is doing beside the arrow, and how it went. The show runs beside the work and doesn't hold it up. With Screen access off it still comes up, from "Display over other apps".
- **It stays.** The light is up from the first moment of a job to the last word about it. A job that stops early says why on the panel, with Try again. If Android restarts Screen access in the middle of a job, the light and the panel come back with it; if Android takes it away, or closes JARVIS in the middle of a job, JARVIS says so.
- **Jobs from their own words.** "Open Settings, open Display and turn on Dark theme" is done step by step with no thought in between. When a page isn't as the words say, the brain goes on from there. "Open Instagram and follow ..." is one job now, not two apps to open.
- **Straight to work.** A job in an app you name starts at once instead of being talked over first, and an app is worked in as soon as its page is still. Fast is the usual speed; it's one tap to slow down.
- **A press by eye.** Where an app's buttons can't be read, a brain that can see says where to press, and the arrow goes there. Paying and deleting still wait for a yes.
- **Where Android doesn't let it work:** apps that hide their screen (many bank and payment apps), password and PIN boxes, the lock screen, and the Claude, ChatGPT and Figma apps, whose terms leave the inside to you. JARVIS says so instead of trying.
- Timed on the same test phone, 3.3 then 3.4.1, the middle of five: a simple job by words 17.0-17.7 s then 10.3-11.0 s, a longer
  job 21.5 s then 17.4 s, a quick-settings switch 28-29 s then 8.5-9.9 s.

## New in 3.3.0: a livelier cursor, and work that flows

- **The cursor.** It swings to its target on a slight bend, leans into the way, leaves a short trail of light and lands softly.
  A frame closes round what it's about to touch, a few words beside it say what it's doing, it becomes a text bar while it
  types, pulls the page when it scrolls, and breathes while JARVIS thinks.
- **Several steps on one thought.** The brain can hand over the next steps it's sure of. Each one is looked up on the real
  screen by its own words before it's done, and one that isn't plainly there sends JARVIS back to thinking. Paying, deleting,
  passwords and private boxes are held exactly as before.
- **It starts at once.** The app you named opens before the brain has answered; in a live session, while you're still talking.
- **Your hand comes first.** Touch the screen and JARVIS waits, then goes on from how you left it.
- **A breath before sending.** A ring runs down for two seconds before a message goes. It isn't a question: say "wait" or
  touch the screen to hold it. Settings has a switch.
- **Calm, steady or fast.** In Settings, or say "faster" or "slow down" in the middle of a job.
- **A small panel at the top** shows the step and what comes next, with Stop and a line to type in. Drag it where you like.
- **Screen access help.** When Android refuses to switch Screen access on, JARVIS opens its App info page and says where to tap.
- **No job left hanging.** When Android never says that a scroll or tap is over, JARVIS looks for itself after two seconds and goes on.
- **Jobs you showed it** wait for an app that opens slowly, and push a page again if it missed the first scroll.
- **"Reply to Ravi, I'll come at 6"** goes now. The time in the words of a reply is no longer taken for when to send it.
- **"Check for updates"** also asks GitHub directly, so a version published a minute ago is seen.
- **Measured** on the same test phone, 3.2.0 to 3.3.0, two rounds: a job in Settings 17.6 and 17.3 to 16.5 and 15.7 seconds. Opening,
  memory and rest are about the same.
- The way it works follows what OpenAI and reviewers have published about Skydive. No code, art or name of theirs is used.

## New in 3.2.0: your own plans, and you can watch it work

- **Connections without keys.** Calendar, ChatGPT, Claude, Gemini, Figma, ElevenLabs, Canva and Adobe each have one button.
  ChatGPT signs in with the plan you already have (OpenAI's own "Sign in with ChatGPT" for open apps): JARVIS thinks with it
  first and falls back to the free brains, never to anything billed. A weekly limit is yours to set. Claude has no such
  sign-in for other apps, so JARVIS opens Claude with your request ready. ElevenLabs signs in by its own page. Keys still
  work, folded away under Advanced.
- **To the last step, exactly as said.** Jobs in other apps go on until every part of what you said is done. If JARVIS needs
  to know something it asks, waits, and carries on. Before it says "done" it looks at the screen once more against your words.
- **It checks its own work.** Alarms, brightness, messages, events and more are read back after they're set.
  Check-up > What I did, and checked.
- **You see it working.** A purple light round the edge, and a black arrow that glides to what it touches. Both go the moment
  it stops, and neither gets in the way of your fingers. Settings > Show me working.
- **It writes on the screen.** "Circle the total", "underline the date", "write buy milk", "draw an arrow to Battery",
  "clear the screen".
- **Air keyboard.** "Open the air keyboard", or Air keys on the home screen: glowing keys, and the front camera follows your
  fingertips. Point at a key and tap or pinch in the air. It types into whatever box is open, or straight to JARVIS.
  The pictures are read on the phone and never kept or sent, and the camera is off the moment the keys close.
- **Live translator.** Put the phone between two people: Tamil on one side, English on the other, spoken aloud, with numbers
  checked twice. What's said goes to your online brain and isn't kept.
- **Lighter.** Measured against 3.1 on the same emulator with `scripts/measure.sh`: about a seventh of the processor while it
  rests, 12 MB less memory, a 26 MB smaller app. Opening and jobs take about as long as before. The light adds three seconds
  to a job on an emulator, which draws it without a graphics chip; how much on a real phone hasn't been measured.
- Tested on emulators with stand-ins for OpenAI and ElevenLabs. The first real sign-ins need the real phone and accounts.


## New in 3.1.0: it learns from you, and knows your business

- **Put it right once.** "No, I meant Ravi Shankar", "not 80, 20 percent" or "next time, reply in Tamil": it does it again
  your way and keeps it. "When I say good night, turn off the TV" gives your own words a meaning. Only your own voice or
  typing teaches it, never a message or a page. "What did you learn today?" lists it, and "forget that" takes it back.
- **Show it a job.** "Watch me send the daily report", do it once by hand, then tap Done. After that, say its name. A red
  "Watching" bar with Done and a cancel button is on the screen the whole time. Passwords, PINs, one-time codes and card
  numbers are never kept: it stops there and waits for you. Bank apps and password managers aren't watched. A shown job
  that pays or deletes for good still asks for one quick yes. If an app has moved things, it finishes by eye.
- **Your business in numbers.** Duties, patients in care, staff on duty, enquiries and bills from CarevaPlus; orders, sales
  and packing from Kojiba. Sign in once on the My business page; the app keeps only a key that can read totals and nothing
  else. No names, numbers or medical details ever leave the server. Answers are worked out on the phone, aren't sent to a
  brain, aren't kept in the talk and aren't said while the phone is locked.
- **Who still waits for your answer.** WhatsApp, SMS, Telegram, Instagram, Messenger and Signal messages that asked you
  something and got no answer, with a reply ready to change, send or skip. Nothing is sent until you say so. Groups, codes,
  banks and adverts are left out, and anything about health, patients or money stays on the phone.
- Three pages, from the home screen and from Settings, show all of it, to change or remove.
- The server side (`server/`) is one table of hashed keys and one read-only function on each server, with an undo script.
- Tested on emulators with stand-in servers and made-up messages. Real WhatsApp, real apps and the first real sign-in need
  the real phone.

## New in 3.0.0: it does what you say, works your TV and your apps, and knows you

- **No more "I'm afraid".** Orders in English, Tamil and mixed are understood on the phone and done at once, with no
  brain and no wait. Anything else goes to the brain with the few tools that fit; an excuse instead of an action is sent
  back to work, and every result is checked. If something can't be done, it says the real reason and the next step.
- **Acts without asking.** Messages are sent and calls ring as soon as you say so. One quick yes stays for paying and for
  deleting for good, each with its own switch under Check-up. Text it reads on a screen, in a message or in a connected
  app never starts anything; only your own words do. Passwords, card numbers and one-time codes stay yours to type.
- **The TV.** One page with a remote, a one-tap test that names the fault and fixes what it can, and the pairing code.
  It finds the TV again when the router gives it a new address, wakes it, and falls back between Sony's Simple IP
  control, the Google TV remote and Sony's older web control.
- **Connections.** Calendar (the phone's own), Gemini, ElevenLabs and Figma with a free key, Canva with a sign-in through
  your own Canva developer app, Claude, ChatGPT and Adobe through their apps on the screen, and any service with an MCP address. Each card
  says how it works, what it needs, and whether it works right now.
- **Knows you.** Picks up what you say about yourself, your people and how you like things done. A page shows all of it;
  change, confirm or delete any line. Kept encrypted on the phone; health, money, faith and politics are never kept.
- **Later.** "Turn off the TV in 20 minutes" is done by itself.
- **A voice mix-up blocks nothing ordinary.** On an unlocked phone Voice ID stops nothing; "that was me" teaches it.
- **Check-up.** Everything JARVIS needs, what's missing, and the button that puts it right.
- **A new icon**, also in one colour for tinted icons.
- Tested on emulators with stand-ins for the TV, the brain and a connected service. A real TV, WhatsApp, Canva's sign-in
  and the other apps need the real phone.

## New in 2.0.0: 3D studio, missions, routines, and a new look on every screen

- **3D studio.** One tap from the home screen, or "make my floor 3D". Choose a picture or take one. A floor plan
  (a scan, a sketch, a blueprint or a tilted phone photo) becomes solid walls and floors you can walk inside; a photo
  gets real depth, read on the phone; a logo is raised into a solid. It always ends in a model or says what was wrong
  with the picture and what to try. Change it by hand or by talking ("taller walls", "add another floor", "make the
  walls blue", "walk inside", "take it apart"). Saves as a .glb file in Downloads/JARVIS that other 3D apps open.
- **Missions.** Give JARVIS a big job. It writes a plan, works through the steps with its tools, checks the result and
  reports, and you can watch or stop it.
- **Daily routines.** "Every morning at 8, tell me the weather and my day." It runs at that time and speaks up.
- **PDF documents.** Letters, notes and quotations with sums worked out, saved in Downloads/JARVIS and ready to share.
- **A stronger engine.** When a brain is slow or fails, another one is asked at the same time and the first answer
  wins. Look-ups that don't depend on each other run together. The conversation is kept when JARVIS restarts.
- **The new look.** A living 3D core, deep glass and light on every screen, the reminder, the floating orb and the
  live bar. Updates build the core in light, step by step; Android's own "Update?" question can't be restyled.
- Tested on the emulator with a stand-in brain. Speed, the camera and air pinch need a real phone.

## New in 1.2.0: updates that finish, and TVs without Sony's web control

- **Updates always finish.** In 1.0 and 1.1 the update ran inside the Settings screen, so scrolling the Updates card away or leaving Settings stopped it right after the download: nothing installed and the card stayed on "Working on it" until JARVIS was restarted. The update now runs on its own, keeps Android's "Update?" screen for an **Install now** button, and always ends on Install now, Try again or a clear reason.
- **More ways to reach a TV.** Newer Sony Google TVs have no Sony web control (their IP control menu has only Simple IP control and Control4). JARVIS now tries, in order: Sony web control (4-digit PIN), **Sony Simple IP control** (TCP 20060, no pairing: power, volume, mute, inputs, remote keys) and the **Google TV remote** (the service Google's phone app uses: TLS on 6467 to pair with a 6-character code on the TV, then 6466 for keys, power, volume and opening apps).
- **The right box.** The search reads each answering device's maker and model, and also listens for Google TVs announcing themselves, so a set-top box isn't mistaken for the TV. With several, you tap or say which.
- **Typed codes.** The TV's code can be typed under Find and pair my TV as well as said.
- Tested against stand-in TVs for each protocol (unit tests and the emulator); not yet on a real TV.

## New in 1.1.0: live sessions, like Skydive on a Mac

- **Live session.** Turn on the "JARVIS Live" Quick Settings tile (or say "start a live
  session") and JARVIS listens all the time: just talk, no wake word between requests. It keeps
  listening while it works in your apps, so you can add "no, the other Ravi" mid-job. Updates
  are spoken only when you're not talking; while you talk they go on the bar. The session ends
  when you say "that's all", tap End, or after 10 quiet minutes.
- **Reflexes.** "Stop", "hold on", "carry on", "go back", "go home", "scroll down/up" and "what
  did you do?" act at once on the phone, with no wait for the brain.
- **Eyes on the free brain.** When an app shows little text (a game, a map, a web page), JARVIS
  also sends a picture of the screen to your free vision model.
- **Hands in the air.** On the workbench, pinch your thumb and finger in front of the camera to
  grab the hologram, move your hand to turn it, and pinch with both hands and spread them to
  zoom. The HANDS chip turns the camera on; nothing from it leaves the phone.
- **Pictures into holograms.** IMPORT on the workbench, or "make my floor 3D", opens your
  photos. A floor plan becomes 3D walls you can turn and pull apart; any other photo becomes a
  glowing 3D relief. JARVIS guesses which from the picture when you don't say.
- **The TV sets itself up.** Ask for anything on the TV before it's set up, or say "set up my
  TV", and JARVIS finds your Sony TV on the Wi-Fi and asks it to pair. The TV shows a 4-digit
  code; say it and you're done. No pre-shared key to type.
- **Tries instead of refusing.** Anything on the phone with no tool of its own goes to the live
  agent, which does it in the apps.

## New in 1.0.0: live agent, like a phone version of Skydive

- **JARVIS works your apps while you talk.** Ask for a job ("message Ravi on WhatsApp that I'm
  running late", "turn on the hotspot", "add milk to my list in Keep") and JARVIS does it step
  by step: it reads the screen, taps, types, scrolls and opens apps, then looks again, until the
  job is done. It says short updates as it goes and flashes a ring where it's about to tap.
- **You stay in charge.** A bar at the bottom shows each step with Stop. "Hey Jarvis, stop" stops
  it too, and anything else you say mid-job ("no, the other Ravi") is passed to it. It always
  asks (bar buttons or a spoken yes) before a tap that sends, pays, buys, orders, deletes, posts,
  shares, calls, books or installs, and before pressing enter after typing. It never types into
  password boxes, card numbers or codes. It gives up after 25 steps or when the screen stops
  changing.
- **Free brain by default.** Jobs use your free keys (Groq, Cerebras...) or your OpenJarvis
  server, reading the screen as a numbered list.
- **GPT-6.3 Astra for hard jobs (optional, paid).** Add an OpenAI API key and JARVIS sends hard
  jobs (or every job) to OpenAI's GPT-6.3 Astra through the Responses API, with a low-detail
  picture of the screen as well. Launch price $8 per million tokens in and $40 out, roughly
  2 to 6 US cents a step. Settings shows a running estimate. An API key is billed separately
  from a ChatGPT plan.
- Built from scratch for JARVIS; no code from Skydive, Joyride or Open Skydive is used.

## New in 0.9.0: the workbench, reminders and a desk window

- **Hologram workbench.** "Open the workshop" (or the WORKBENCH chip on the voice screen) shows a
  glowing disc table with a floating wireframe model, in the style of the film's workshop, with
  five original models (quad drone, engine, arm brace, globe, reactor core). Drag to turn, pinch
  to zoom, double-tap or say "take it apart" to pull it into labelled parts, "put it back",
  "next", "spin", "zoom in", "show me the engine". A wave pulls it apart; swipes turn it.
- **Ringing reminders.** "Remind me at 6 pm to call Ravi" or "in 20 minutes". At the time the
  phone wakes, JARVIS says what it's for, then it rings like an alarm until Done or Snooze
  (10 minutes). They survive a restart. Listed in Settings, with Remove.
- **Photos and PDFs.** "Find the electricity bill" then "read it": photos and the first three
  pages of a PDF go to the vision brain, which says what it is and reads out names, dates and
  amounts.
- **Live web answers.** Scores, news, prices and anything recent, from Groq's web search with
  your free Groq key.
- **Guide mode.** Ask "how do I turn on hotspot?" and JARVIS puts a glowing ring around the
  next thing to tap, with a short instruction, instead of tapping it. Turn on in Settings.
- **PC Link 0.9 and JARVIS Desk.** PC Link can now find and open files (never programs), type
  into the window in front, read the clipboard and say which window is in front. "Start JARVIS
  Desk" adds a Ctrl+/ window on Windows that knows which window you're in, can use your
  clipboard, thinks with OpenJarvis or Groq, and keeps your last 30 questions on that computer.
  Neither has been run on a real Windows computer yet.

## New in 0.8.0: voice first, with your own OpenJarvis brain

- **Voice screen (the new default):** only an original arc-reactor orb on a dark screen. Tap anywhere to talk, tap again to cut in while JARVIS speaks, double-tap for the conversation, hold for Settings. The core pulses with JARVIS's real voice, the rings brighten with yours and spin up while it thinks. "Hey Jarvis" over the lock screen shows the same screen and closes itself after 7 quiet seconds.
- **Faster answers:** quick turn-taking (the recognizer waits 0.9 s of silence, not 1.4 s), the connection to the brain is opened while you're still talking, the first clause of a reply is spoken as soon as it arrives instead of waiting for the full sentence, and short lines like "Yes, sir?" are made into sound ahead of time so they play instantly.
- **OpenJarvis as the brain** ([openjarvis.stanford.edu](https://openjarvis.stanford.edu/)): Settings › Brain · your OpenJarvis server. Type the computer's address, tap Test and connect: JARVIS lists the server's models, uses it first and falls back to the free cloud services when the computer is off (it gives up on the server after 1.5 s). Plain http is allowed only for home Wi-Fi and Tailscale addresses. See `OPENJARVIS.md`.
- **Plug-in voices:** Phone voice, On the phone (Kokoro George and friends, Piper Alan; free, offline), ElevenLabs (your key and the ID of a voice in your account; streamed with the fastest model, `eleven_flash_v2_5`) or My voice server (any OpenAI-style `/v1/audio/speech`, e.g. Kokoro next to OpenJarvis). Cloud voices stream raw sound and play while it arrives; if one fails, that sentence is spoken by the phone instead. Test the voice shows the time to first sound.
- **Butler manner by default again**, with voice-first replies: the answer in the first few words, usually one sentence, no lists or links read out, a single dry remark at most. All lines are our own; nothing is quoted from any film.
- **Speaks up when things arrive:** "Sir, Priya is calling." and "Sir, a WhatsApp from Ravi." (needs notification access). Several messages at once become one line. On a locked phone only the sender is said; the message itself is read only if you turn that on and the phone is unlocked. Bank and payment apps and anything that looks like a code are never read out. Quiet when the phone is on silent or in a call.
- **Across the phone:** new tools `find_files`, `read_file` and `open_file` ("find my power bill", "read my notes file"); with "Files on this phone" (Android's All files access) JARVIS searches Download, Documents, DCIM, Pictures, Movies, Music, Recordings and WhatsApp media; without it, only what the phone's media library lists. After each screen action (tap, scroll, type) JARVIS gets back what the screen shows now, so it can carry a longer task step by step. Taps on send, pay, delete and similar, and all typing, still wait for your yes.
- **Your own JARVIS voice:** an original British voice designed in your ElevenLabs account on Dec 21 ("JARVIS (original)", your pick of three) is preset as the ElevenLabs voice: choose ElevenLabs in Settings › The voice and paste an API key from the same account. It is not a copy of any actor's voice.
- **Double clap to wake:** two quick claps (0.15 to 0.7 s apart, quiet in between) wake JARVIS like "Hey Jarvis" does, from the same microphone. Speech, music and long sounds don't count. Tested on a computer with synthetic claps, single claps, far-apart claps and voice-like sounds.
- **"Daddy's home":** say "I'm home" or "Daddy's home", or just arrive: when the phone joins Wi-Fi after 30+ minutes away and your TV, computer or OpenJarvis server answers on it, JARVIS welcomes you with missed calls, who messaged, what's next on the calendar, and switches the Sony TV on (optional). Once every 3 hours at most; a note instead of speech when the phone is on silent.
- **Fixed:** Android blocks plain http by default, which would have stopped the 0.7 Sony TV and PC Link controls on a real phone. A network setting now allows it, and the app itself only uses plain http for home-network addresses.

## New in 0.7.0: alive and always on

- **Always-there orb:** a small living orb floats over any app (needs "Display over other apps"). It breathes in the colour of the hour, brightens while listening, spins while thinking and ripples with the voice. Tap to talk, double-tap for "what's this?", drag it anywhere (it settles at the edge), hold it to hide it for an hour.
- **Real memory, on the phone:** people (who they are, a note, birthdays), past conversations ("what did I say about the plumber?") and routines JARVIS notices (the same request around the same hour on 3+ days). New tools `remember_person` and `recall_memory`; only the few relevant lines go with each question; private messages are never kept. Memory screen shows and forgets each part.
- **Friend talk in Tamil and English:** the friend manner is the default after updating (Butler is one tap away). Replies follow the owner's mix: Tamil script for Tamil, English for English, Tanglish in English letters for mixed speech. Sentences that mix Tamil script and English are spoken in parts by the right voices. On Android 14+ the recognizer is asked to follow Tamil-English switches mid-sentence.
- **Screen sense:** "Hey Jarvis, what's this?" (or double-tap the orb) reads the screen's text and, on Android 11+, takes a picture of it through the accessibility permission for the vision brain: explains it, spots scams, translates. Only when asked; JARVIS's own glow and orb are hidden for the picture; it never acts on the screen without the owner's yes. Inside JARVIS, "what's this?" still opens the camera.
- **Voice ID:** a 30 MB speaker model (3D-Speaker CAM++, downloaded on request, SHA-256 checked) learns the owner's voice from five "Hey Jarvis" samples. Each "Hey Jarvis" is checked on the phone; when it isn't the owner, JARVIS still chats but keeps messages, notifications, calendar, memory, the screen, the TV and the computer to itself until the phone is unlocked. Only a fingerprint is kept, encrypted. Tested on a computer with 11 synthetic voices: no wrong matches in 660 tries.
- **Wave and swipe:** with the screen on, the front camera watches for a wave (wake JARVIS) and a hand swipe (next or previous song). Runs as a camera service that pauses when the screen is off or JARVIS's own camera screen is open. Off by default.
- **Moods through the day:** brisk in the morning, warm in the evening, calm and softer at night: voice pace and loudness, the orb's colour and breathing, and one line of the manner. The home orb drifts gently and a quiet line under it changes every few seconds, so JARVIS never looks frozen.
- **Your devices:** Sony TV through Sony's own IP control (no app on the TV; power, volume, mute, remote keys, open apps; Home brings up Aurora Home). Windows through **JARVIS PC Link** (`pc-link/`, a small PowerShell program the owner runs): lock, sleep, shutdown or restart (asked first on the phone, 30-second delay), volume and media keys, open a web page or a Start-menu app, search, show desktop, screenshot, battery, show a message. Home-network addresses only, each with its own code.
- **More proactive:** birthday heads-ups from memory, the day before and on the day; a routine offered once a day at its usual hour (say "Hey Jarvis, yes" and it runs); a quiet text note if the phone is still in use after 1 am.
- **Fixed:** the 0.6 "invisible glow" on the emulator was Android's Settings app hiding all overlays (it does that for security). The glow now draws without blur filters too.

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
Depth in photos: [MiDaS v2.1 small](https://github.com/isl-org/MiDaS) by Intel ISL (MIT).
Wake word: [openWakeWord](https://github.com/dscripka/openWakeWord) by David Scripka. Code Apache 2.0;
pre-trained models CC BY-NC-SA 4.0 (non-commercial).
