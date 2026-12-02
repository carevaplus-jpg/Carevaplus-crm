# Jarvis — AI assistant for Careva+

Jarvis is a personal AI assistant built on [OpenJarvis](https://github.com/open-jarvis/OpenJarvis)
(Stanford's open-source, local-first assistant framework).
The computer version runs **on your own computer**: with it, nothing goes to a cloud AI service.
The Android app is different: it sends your messages to whichever online brain you choose, unless you choose **On this phone** or **My computer** (see Privacy below).

Jarvis is set up to help with Careva+ work:

- replying to new patient and family enquiries
- follow-up reminders and WhatsApp / SMS / email drafts
- nurse and caretaker shift planning
- quotations, invoices, simple accounts
- marketing posts, staff notices, reports
- web research and reading/writing files on your computer

It remembers useful facts from your chats and keeps them only on your computer.

<p align="center"><img src="docs/demo-phone.png" width="300" alt="Jarvis answering a caretaker enquiry on a phone-sized screen"></p>
<p align="center"><i>A real reply from Jarvis (qwen3.5:2b model), shown on a phone-sized screen.</i></p>

## Install (one time)

You need an internet connection and about 5 GB of free disk space.

**Mac, Linux, or Windows with WSL2.** Open Terminal in this `jarvis` folder and run:

```bash
bash install-jarvis.sh
```

**Windows.** Open PowerShell in this `jarvis` folder and run:

```powershell
powershell -ExecutionPolicy Bypass -File .\install-jarvis.ps1
```

The script:

1. Runs the official OpenJarvis installer. This installs Python tools, [Ollama](https://ollama.com) (which runs the AI model), and the `qwen3.5:2b` model. Usage analytics are turned off.
2. Copies the Careva+ Jarvis personality and settings into `~/.openjarvis/` (on Windows, `%USERPROFILE%\.openjarvis\`). Any old settings are saved as `config.toml.backup`.

## Tell Jarvis about yourself

Open `~/.openjarvis/USER.md` and fill it in: your name, how Jarvis should address you, your city, services and prices, and office hours.
Jarvis reads this file every time it starts.

## Use Jarvis

Open a **new** terminal window, then:

| Command | What it does |
|---|---|
| `jarvis chat` | Talk to Jarvis in the terminal |
| `jarvis gui` | Talk to Jarvis in your web browser (see note below) |
| `jarvis ask "..."` | Ask a single question |
| `jarvis doctor` | Check that everything is working |

Things to try:

```bash
jarvis ask "Draft a polite WhatsApp reply to a family asking for a 24-hour caretaker for their father after surgery"
jarvis ask "Make a shift plan for 3 nurses covering 5 patients this week"
jarvis ask "Write an Instagram post about our home nursing service"
```

**Browser app (`jarvis gui`)** needs [Node.js 22](https://nodejs.org) and npm 11.
Node 22 comes with npm 10, so run `npm install -g npm@11` once first.
When the app first opens it asks about sharing usage data. Choose **Continue without sharing**.

## Android app (APK)

<img src="android/icon.png" width="72" align="right" alt="Jarvis app icon">

<p align="center">
  <img src="docs/app-home.png" width="240" alt="Jarvis home screen with quick actions">
  <img src="docs/app-reply.png" width="240" alt="A formatted Jarvis reply with Copy, Share and Read buttons">
</p>
<p align="center"><i>Screenshots from an Android emulator. The reply on the right is a sample, used to show the formatting.</i></p>

The **Jarvis** Android app works **without your computer**. Open ⚙ **Settings** and choose Jarvis's "brain":

| Brain | Cost | Good for | What it runs |
|---|---|---|---|
| **Groq** | Free | Speed: replies in about a second | GPT-OSS 120B, Llama 3.3 70B |
| **NVIDIA** | Free | The biggest open models | Kimi K3.1 Pro, Mistral Large 4 (1T), Nemotron 3 Ultra 550B |
| **OpenRouter** | Free (about 50 messages a day) | More free models | Nemotron 3 Ultra 550B, Gemma 4 31B |
| **Google Gemini** | Free tier | Fast, solid answers | Newest Gemini Flash |
| **Claude** | Paid, a little per message | The strongest answers | Claude Opus 5.5 (or Sonnet / Haiku) |
| **On this phone** | Free | Privacy, no internet needed | Qwen 3.5 2B (1.3 GB download) |
| **My computer** | Free | Your OpenJarvis setup | Whatever your computer runs |

**Recommended:** set up **Groq** for speed and **NVIDIA** for heavy questions, both free.

Turn on **Backup**, which is on by default. When one brain is busy or reaches its free limit, Jarvis automatically answers with another one you've set up.

The free models are very capable, but none of them matches Claude's top models.
Use Claude when quality matters most.

**Getting a free key** (about a minute each):

1. In Settings, open a brain's card and tap **Get free key ↗**.
2. Sign up, create an API key, and copy it.
3. Paste the key into the card.
4. Tap **Test**. You should see "✓ Works" and how long the reply took.
5. Tap ↻ to see every model available to you. **Auto** uses the best one.

**In the chat:**

- Replies appear word by word, with bold text and bullet points.
- Under each reply you'll find **Copy**, **Share** (to WhatsApp, SMS or email) and **Read** (spoken aloud).
- **Quick actions** above the message box start common Careva+ tasks: reply to an enquiry, follow-up, shift plan, quotation, invoice, social post, staff notice. The first chips (Look, TV, Hand, Voice) open the Jarvis 5.0 screens below.
- Tap the status chip under the title to switch brains quickly. Tap ■ to stop a reply.
- The conversation is kept when you close the app. Tap **＋** to start a new one.
- Fill in **About you** in Settings (name, how to address you, city, services and prices). Every brain uses it.

**Cloud account (optional):** sign in once to back up everything to the cloud and restore it on any phone.

1. Open ⚙ Settings → **Cloud account**.
2. Enter your email and a password (8+ characters), then tap **Create account**.
3. Open the confirmation link in the email you receive, then tap **Sign in**.
4. On a new phone, install the app and sign in with the same email and password. Your brains, API keys, "About you" and chats come back.

How it works:

- **Encrypted before upload:** everything is encrypted on the phone with a key made from your password (AES-256-GCM).
  The cloud only stores scrambled data: not your keys, not your chats.
- **Where it's stored:** the Careva+ Supabase project, in a separate `jarvis_sync` table.
  Each account can read only its own row, and a Jarvis account has no access to CRM patient data.
- **After a password reset:** the old cloud copy can't be unlocked. The app offers to replace it with this phone's data.
- **Signing out:** your data stays on the phone.

**Switch brains by talking to Jarvis.** Type or say commands like these:

| You say | Jarvis switches to |
|---|---|
| "use the heavy model", "use NVIDIA" | NVIDIA (Kimi K3.1 Pro by default) |
| "use the fast model", "use Groq" | Groq (fastest) |
| "use Kimi" / "use Mistral" / "use Nemotron" / "use GLM" | That NVIDIA model |
| "use GPT-OSS" / "use Llama" | That Groq model |
| "use Gemini", "use OpenRouter", "use Gemma" | That brain |
| "use Claude" / "use Sonnet" / "use Haiku" / "use the best model" | Claude (paid) |
| "go offline", "use the phone model" | On this phone |
| "use my computer" | Your OpenJarvis computer |
| "which brain are you using?" | Jarvis tells you |

Add a task after the command and Jarvis does it with the new brain.
For example: "Jarvis, use Kimi and plan tomorrow's shifts for 3 nurses".

**Install:** on your Android phone (Android 8.0 or newer), download [`android/Jarvis-Careva.apk`](android/Jarvis-Careva.apk) and open it.
If Android asks, allow your browser to **install unknown apps**.
If you installed an older Jarvis app before, this one installs over it.

**Privacy:**

- Online brains (Groq, NVIDIA, OpenRouter, Gemini, Claude) send your messages to that company.
- Free tiers may keep prompts; OpenRouter's free models in particular may log them.
- **My computer** sends your messages over your Wi-Fi to your own computer (unencrypted, so only on Wi-Fi you trust). They do not go to an online AI company.
- For sensitive patient details, use **On this phone** or **My computer**.
- Spoken questions are turned into text by the phone's speech service. Unless the offline speech pack for your language is installed, that service (Google's) may send the audio online.
- Your keys and chats are stored only on the phone.

**Using the on-phone brain:**

1. In ⚙, choose **On this phone**.
2. Tap **Download model (1.3 GB)** while on Wi-Fi, and keep the app open.
   If the download stops, tap Download again and it continues where it left off.
3. After that it works with no internet at all.

The first reply takes a little longer while the model loads.
On a mid-range phone, expect a few words per second.
Always check prices and facts in its replies before sending them; small models make more mistakes.

**Using your computer as the brain (optional):**

1. On your computer, run `jarvis auth create-key` once.
2. Each time you want to use it, run `jarvis serve --host 0.0.0.0`.
3. In the app, choose **My computer** and enter the computer's address and the key.
   To find the address on Windows, run `ipconfig` and use the "IPv4 Address".

This only works on the same Wi-Fi.
Messages travel over your Wi-Fi without encryption, so use it only on Wi-Fi you trust.
After creating a key, paste the same key into the browser app's Settings (`jarvis gui`).

### What's new in Jarvis 5.0

Version 5.0 installs over version 4 (same app, same signature), so your chats, brains and keys stay.
The chips above the message box open the new screens: **Look · TV · Hand · Voice**.
Jarvis speaks and understands **English and Tamil**, and answers in the language you used.

#### Camera: "What's in front of me?"

1. Tap **Look**, or say or type "what's in front of me", "read this label" or "describe this".
2. Allow the camera the first time. Jarvis takes **one photo** for each question and answers in words, spoken aloud.
3. Use the flip button for the front camera. Ask follow-ups by typing or with the microphone.

The photo goes to a free online vision brain (Gemini, NVIDIA or OpenRouter, whichever you have set up).
Add a free key in Settings first. With **On this phone** or **My computer** selected, Jarvis asks "Send the photo?" before anything leaves the phone.
Claude (paid) is never used for photos. Photos are never saved on the phone and never added to cloud backup.

#### "Hey Jarvis": hands-free, even with the screen off

1. Settings, **Hey Jarvis**, switch on. Allow the microphone and notifications.
2. A notification, "Jarvis is listening for 'Hey Jarvis'", stays visible while it listens. It has a **Stop** button.
3. Say "Hey Jarvis" and then your question. A chime plays and Jarvis answers aloud, also with the screen off or the phone locked.
4. Voice language: Auto, English or Tamil (Settings, Hey Jarvis).

**While the phone is locked** Jarvis answers by voice and controls the TV, and nothing else.
The camera, your chat history, brain switching and settings reply "Please unlock the phone first."

Good to know:

- Listening uses a little battery, because the phone keeps the processor awake while it listens. Switch it off in Settings when you don't need it.
- After each spoken reply Jarvis waits (up to 20 seconds for a long reply) before it listens again, so it doesn't hear itself.
- While you are on a call or another app is using the microphone, the notification says "Microphone busy" and listening resumes when it is free.
- After a restart, the notification "Tap to start listening for 'Hey Jarvis'" appears. Android doesn't allow microphone listening to start by itself, so tap it once.

#### Oppo / ColorOS: keep Jarvis listening

Oppo phones stop background apps quickly. Open Settings, **Keep Jarvis listening on Oppo**, and follow the four steps:

1. Allow background use (battery optimisation off for Jarvis).
2. In the app info, turn on **Auto-launch** and **Allow background activity**.
3. Open the Recents screen and **lock** the Jarvis card (padlock).
4. Download offline speech for English (India) and Tamil in the phone's speech settings.

#### Voice

Settings, **Voice**:

- **ElevenLabs (natural voice):** paste your ElevenLabs API key and a voice ID from the same account, then tap **Test voice**. Jarvis only uses your free monthly credits. It never pays for more.
- **Offline voice:** tap **Download offline voice** (about 80 MB, use Wi-Fi). When the credits run out, or there's no internet, Jarvis speaks with this voice and says so once. Your usual voice comes back with next month's credits.
- Tamil replies use the phone's own Tamil (`ta-IN`) voice. Install it in Google's text-to-speech settings if it is missing.

No voice here copies any real person or actor.

#### Control the Sony TV

One-time setup:

1. On the TV, open **Settings, Network & Internet, Remote start** and turn it **On**. This lets Jarvis switch the TV on from standby.
2. The phone and TV must be on the same Wi-Fi.
3. In Jarvis, tap **TV** (or Settings, **TV**, **Pair a TV**). Pick your Sony TV from the list. A code appears on the TV. Type it into Jarvis.

After pairing, say or type:

| You say | What happens |
|---|---|
| "turn on the TV" / "turn off the TV" | Power, including from standby |
| "volume up 5", "mute" | Volume |
| "open YouTube" (also Netflix, Prime Video, Hotstar) | Opens the app |
| "go home", "go back", arrow keys, "next channel" | Navigation |

The TV screen in Jarvis has the same buttons and a D-pad. Settings, **TV**, **Forget TV** removes the pairing.
Pairing works with Android TV / Google TV sets such as most Sony Bravias. The key that identifies your phone to the TV stays in the phone's secure key store.

#### Hand mode: control Jarvis with your hand in the air

Tap **Hand** (or say "hand mode"). The front camera follows your hand and Jarvis shows a glowing core with four floating buttons.

- Move your index finger to move the cursor. **Pinch** thumb and finger to click, or pinch and move to drag.
- Swipe your hand sideways to go back.
- Stand about 30 cm away (near mode) or up to about 1.5 m away (far mode, bigger buttons).
- The camera is on only while this screen is open. Video is processed on the phone and never leaves it.

#### Privacy: what leaves the phone

| Feature | What leaves the phone |
|---|---|
| Chat | Your message goes to the brain you chose. With On this phone nothing leaves the phone; with My computer it goes over your Wi-Fi to your own computer. On a locked phone only the current question is sent, with no earlier chat and no "About you" profile |
| Look | One photo per question, to an online vision brain, only when you ask. Never stored, never synced |
| Hey Jarvis | Nothing before the wake word: that audio is processed on the phone and never stored. After it, your question is turned into text by the phone's speech service, which may use Google's online service unless the offline speech pack is installed |
| ElevenLabs voice | The text of the reply goes to ElevenLabs only when you have set an ElevenLabs key **and** chosen a free online brain. Never in private mode (On this phone or My computer), when offline, or without a key: then the offline voice on the phone speaks |
| TV | Nothing leaves your Wi-Fi |
| Hand mode | Nothing. Video stays on the phone |
| Cloud backup | Encrypted on the phone first. TV pairing, photos and other device-only settings are never uploaded |

#### Changelog

- **5.0** Camera vision (English and Tamil), "Hey Jarvis" wake word with screen-off and locked-phone answers, natural and offline voices, Sony TV control, hand-gesture mode, Oppo setup guide. Installs over 4.x.
- **4.x** Brain switching by voice, cloud backup, on-phone model, backup brains, chat history.

**Rebuilding the app from source:**

1. Run `android/scripts/fetch-native.sh` for the wake-word and offline-voice libraries (`android/build.sh` does this for you when they are missing).
2. Run `android/build-native.sh` to build the on-phone AI engine (llama.cpp, for 64-bit ARM phones). Without it the APK builds but has no "On this phone" brain, and `build.sh` warns you.
3. Run `android/build.sh` to build the signed APK. It needs your signing keystore (`JARVIS_KEYSTORE`) and never creates one.

## Use Jarvis on your phone (Telegram)

Works on Android and iPhone, at home or outside. Jarvis runs on your computer, and your phone talks to it through a private Telegram bot.

1. Install the free **Telegram** app on your phone.
2. On your computer, in this `jarvis` folder, run:
   - Mac / Linux: `bash setup-phone.sh`
   - Windows: `powershell -ExecutionPolicy Bypass -File .\setup-phone.ps1`

   The script tells you how to create your bot with **@BotFather** and find your ID with **@userinfobot**.
   Then it asks you to paste both.
3. Start Jarvis on your computer and leave it running:

   ```bash
   jarvis serve
   ```

4. On your phone, open your new bot in Telegram and type "Hi Jarvis".

Things to know:

- Only **your** Telegram account can talk to your Jarvis. Messages from anyone else are ignored.
- Your computer must stay switched on and awake, with `jarvis serve` running.
- The AI still runs on your computer, but messages travel through Telegram's servers.
  Avoid sending sensitive patient medical details over Telegram.
- To turn phone access off: `jarvis config set channel.enabled false`

## Make Jarvis smarter (optional)

The default model is small, so it runs on almost any laptop.
If your computer has 16 GB of RAM or more, switch to a bigger model:

```bash
ollama pull qwen3.5:9b
jarvis config set intelligence.default_model qwen3.5:9b
```

## Files in this folder

| File | Purpose |
|---|---|
| `home/SOUL.md` | Jarvis's personality and rules (edit to change how Jarvis behaves) |
| `home/USER.md` | Template for information about you |
| `home/config.toml` | Model, tools, memory and privacy settings |
| `install-jarvis.sh` / `install-jarvis.ps1` | One-command installers |
| `setup-phone.sh` / `setup-phone.ps1` | Connect Jarvis to Telegram for phone use |
| `android/Jarvis-Careva.apk` | Android app 5.0: chat with several brains, camera, "Hey Jarvis", TV control, hand mode (source in `android/app`) |

After you edit a file in `home/`, run the installer again to apply it.
It keeps your filled-in `USER.md`.
