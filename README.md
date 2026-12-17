<p align="center">
  <img src="docs/images/xolo-banner.svg" alt="Xolo: an offline AI desk pet that lives on a phone" width="100%">
</p>

<p align="center">
  <img alt="Android 12+" src="https://img.shields.io/badge/Android-12%2B-3DDC84?style=flat-square&logo=android&logoColor=white">
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?style=flat-square&logo=kotlin&logoColor=white">
  <img alt="On-device AI: Gemma 4" src="https://img.shields.io/badge/On--device%20AI-Gemma%204-4FE3F0?style=flat-square">
  <img alt="Internet: none" src="https://img.shields.io/badge/Internet-none-111827?style=flat-square">
  <img alt="Body: ESP32" src="https://img.shields.io/badge/Body-ESP32-E7352C?style=flat-square&logo=espressif&logoColor=white">
</p>

# 🐾 Xolo: an offline AI desk pet that lives on a phone

Xolo turns a phone into a little robot pet for your desk. It has big animated eyes and
looks at you when you sit down. It wakes up when you call it, talks back in its own voice,
and remembers what you tell it. Over time it learns your routine: it gets excited when you
usually arrive, nudges you to stretch, and tells you to go to bed when you work late. And
it can get a body: a small motorised stand that turns to look at you and nods or shakes
its head.

🔒 **Everything runs on the phone.** The AI model, the speech recognition, the voice and the
memory are all on the device. The app doesn't even have permission to use the internet,
and the build checks for that on every change.

---

## 🎭 Its moods

<p align="center">
  <img src="docs/images/xolo-moods.svg" alt="Xolo's eyes in ten moods: happy, in love, curious, surprised, thinking, sad, annoyed, dizzy, too hot and asleep" width="100%">
</p>
<p align="center"><sub>Twelve emotions in all, drawn here with the same shapes and colours as the app's face code.</sub></p>

---

## ✨ What Xolo can do

| | |
|---|---|
| 👀 **See you** | Its eyes follow your face. It notices when you arrive and greets you after you've been away. |
| 🗣️ **Talk** | Say the wake phrase ("Hi Nova") from across the room, ask anything, and it answers out loud. Keep talking for a few seconds without repeating the wake phrase. |
| 🐾 **React like a pet** | It giggles when poked, gets annoyed if you keep tapping, loves being stroked, and gets dizzy when shaken or picked up. It gets bored, then sleepy, when you leave, and sleeps at night. |
| 😴 **Nap when it should** | It falls asleep when covered, placed face down or left in a dark room. |
| 🧠 **Remember** | "Remember that my sister is called Priya." It saves facts about you and brings them up later. |
| 🗒️ **Keep a log** | It notes when you come and go, and writes a one-line summary of each chat. |
| 🔒 **Respect privacy** | A privacy switch turns the camera off and stops all remembering. A Memory screen shows everything it knows: delete any item, or forget everything. |
| 💾 **Move to a new phone** | Back up its memory to a file and restore it on another phone. |
| ⏰ **Help out** | Timers, alarms, reminders and a stopwatch. Three games: rock-paper-scissors, guess the number and 20 questions. "Go to sleep", and "how are you?" (answered from its mood and the phone's temperature). |
| 📅 **Learn your routine** | It notices when you usually start, how long you sit and when you go to bed, and how weekdays differ from weekends. It asks before saving a habit ("You usually start around 9, right?"). |
| 📔 **Keep a diary** | While it sleeps, it writes a short diary of your day. Once a week it turns the diaries into an "about you" profile, so it knows you better in every chat. |
| 💬 **Act on what it knows** | It gets excited around your usual arrival time and a bit worried if you're very late. After 90 minutes without a break it nudges you to stretch. It asks how the exam went, and tells you about your week ("you worked late three days this week"). |
| 📝 **Read your notes** | Import your schedule, to-do list or notes about yourself as text files. Xolo searches them when they're relevant. |
| 🌡️ **Look after the phone** | When the phone gets warm, it slows the camera and keeps answers short. When hot, it shows a sweaty face and rests its brain. |
| 📱 **Run 24/7, on any phone** | It runs in the background, rings alarms with the screen off and starts again after a reboot. A setup wizard checks the phone, suggests a model that fits, and asks for the pet's and owner's names. |
| 🤖 **Get a body** | An ESP32 board drives a pan-tilt stand with two small servos over Bluetooth. The stand turns to look at your face, and nods or shakes its head with Xolo's emotions. You flash it from the Chrome browser, with no drivers to install. |

---

## ⚙️ How it works

<p align="center">
  <img src="docs/images/xolo-how-it-works.svg" alt="How Xolo works: you say 'Hi Nova, set a timer for 5 minutes'; the ears detect the voice, the wake phrase and turn speech into text; plain code sets the timer exactly and sends a short note to the on-device AI (Gemma 4 E2B), which also reads memory on the phone and words the reply; the reply is spoken with an emotion on the face, plus head movement on the robot stand." width="100%">
</p>

💡 **The AI only does the talking. Plain code does everything that must be exact.**
A language model is good at sounding friendly, but bad at keeping score or doing time
maths. So the app itself keeps the alarm times, the game secrets, the facts and your
habits, and hands the model a short note ("you set a timer for 7:05, confirm it"). The
model can't cheat at 20 questions, and it can't claim it set an alarm that doesn't exist.

🧊 **The model never changes.** Xolo "learns" by saving facts, events and diaries in a small
database on the phone, and showing the relevant ones to the model with each message.
Your habits are spotted by ordinary code from the event log, not by the AI.

---

## 🏗️ Architecture

<p align="center">
  <img src="docs/images/xolo-architecture.svg" alt="Xolo architecture. Inside the phone: the microphone, camera, sensors and phone temperature feed the senses (ears, eyes, body senses, phone heat), which send events to the pet brain. The brain chats with the on-device AI (Gemma 4 E2B on LiteRT-LM) and recalls from memory (SQLite). Skills (plain code) send results to the brain and a short note to the AI; routine and notes send nudges. The brain drives the outputs: face, voice, alarms and the Bluetooth body link. Outside the phone there is only the optional ESP32 robot stand." width="100%">
</p>

Each box names the folder its code lives in, under `app/src/main/java/app/xolo/`.
More detail is in [ARCHITECTURE.md](ARCHITECTURE.md).

---

## 🗺️ The seven phases

Xolo is built in seven phases. Each one ends with a checklist tested on the real phone,
and the next starts only after the debug logs from that test have been reviewed.

### 🔬 Phase 0: Research and pipeline
* Checked current versions and APIs of every library and model against official sources.
* Automatic builds: every change is built in the cloud and becomes a signed, installable app.
* A tiny "two eyes" app proved that build → download → install works on the phone.

### 👀 Phase 1: Face
* Animated eyes with 12 emotions (happy, sad, curious, sleepy, annoyed, love, dizzy and
  more), smooth transitions, blinking and looking around.
* Screen burn-in protection: a pure black background, eyes that always drift a little,
  no fixed buttons, and a dimmed screen while sleeping.
* A hidden debug panel (triple-tap the top-left corner) with every emotion and live stats.

### 🧠 Phase 2: Brain
* Gemma 4 E2B runs on the phone's GPU through Google's LiteRT-LM.
* Every reply starts with an emotion tag, which drives the face.
* An editable personality: Xolo is curious, a little cheeky and kind. It says so when it
  can't know something (no internet, no news), and never pretends it did something it can't.

### 🗣️ Phase 3: Voice
* The full loop: wake phrase → speech-to-text → AI → spoken reply.
* Replies are spoken sentence by sentence, while the rest is still being written.
* It ignores the microphone while it talks, so it never answers itself. A tap stops it talking.
* A second, more careful listen catches a quiet "Hi Nova" from across the room.

### 🖐️ Phase 4: Senses
* Face tracking and greetings, touch (tap, many taps, stroking), and motion (shaken, picked up).
* Moods over time: bored → sleepy → asleep when you're away, and a night schedule.
* Naps when placed face down, covered (proximity sensor) or left in a dark room (light sensor).

### 📔 Phase 5: Memory, skills, routine and notes
* Facts, an arrive/leave log, one-line chat summaries, the Memory screen, the privacy
  switch, forget everything, backup and restore.
* Skills: timers, alarms, reminders, stopwatch, games, sleep on command, "how are you".
* Your routine, worked out in code: usual arrival time, session length, bedtime, and
  weekday vs weekend.
* A nightly diary, and a weekly "about you" profile (at most about 300 words) added to every chat.
* Habits it noticed, confirmed with you before they are saved.
* Behaviour based on your routine: excited at your usual time, worried if you're late,
  stretch nudges, go-to-bed nudges, asking about past topics, and "tell me about my week".
* Imported notes with a simple, light search.

### 🛡️ Phase 6: Hardening and sharing
* A foreground service, so ears, eyes and alarms keep working in the background and with
  the screen off.
* Phone health: lighter work when warm, and an "overheated" face and a paused brain when hot.
* Crash recovery: the brain reloads itself if it fails, and alarms survive a reboot. As the
  phone's home screen (optional), Xolo also comes back on its own after a restart.
* A first-run setup wizard: the pet's name, the owner's name, the wake phrase, the language,
  permissions and model import.
* A device check that recommends a "small and fast" or "smart and slower" model and warns
  if the phone is too weak.
* An About screen with the license of every model and library.
* A 24-hour soak test and a complete beginner-friendly guide.

### 🤖 Phase 7: A robot body (optional)
* ESP32 firmware over Bluetooth Low Energy, driving a pan-tilt stand with two small servos
  (SG90 / MG90S).
* Smooth movement, turning to look at your face, and nod or shake gestures that follow the
  emotions.
* Flashed from Chrome in a few clicks with Espressif's web flasher (Web Serial), with nothing to install.
* A parts list and wiring diagram. The servos get their own 5 V supply. See [docs/BODY.md](docs/BODY.md).

---

## ⚡ Measured on a Galaxy S23

| | |
|---|---|
| From the end of your question to the first spoken word | about 1 to 1.8 seconds |
| Speech-to-text | 50 to 230 ms |
| AI reply speed (on the phone's GPU) | about 30 tokens per second |
| Memory used by the app (AI model loaded) | about 2.4 GB |

## 🧰 Built with

| Part | What it uses |
|---|---|
| App | Kotlin, Jetpack Compose, Android 12+ |
| AI model | Gemma 4 E2B (2.6 GB) on Google's LiteRT-LM, on the GPU (Gemma 4 E4B for "smart and slower") |
| Ears | sherpa-onnx: Silero voice detection, a keyword spotter for the wake phrase, Moonshine speech-to-text |
| Voice | sherpa-onnx text-to-speech (Kitten or Piper voices) |
| Eyes | CameraX with ML Kit face detection (the model is inside the app; frames are never stored); one photo for Gemma 4's vision when you ask it to look |
| Memory | SQLite on the phone |
| Body (Phase 7) | ESP32 with native USB, Bluetooth Low Energy, two servos |
| Builds | GitHub Actions: tests, a signed APK and a release for every change |

---

## 🔒 Privacy by design

* **No internet permission.** It is removed from the app at build time, and the build fails
  if the finished app asks for it.
* **Camera and microphone data stay in memory.** Frames and sounds are processed and
  thrown away. They are never saved or logged.
* **It looks only when you ask.** All the time, the camera only checks whether a face is
  there. When you ask something only eyes can answer ("what colour are my glasses?"), the
  on-device AI takes one photo, looks at it, answers, and the photo is dropped. Not with the
  privacy switch on.
* **You can see and delete everything.** The Memory screen lists every fact and event.
  Full conversations are never stored: only a one-line summary, and none while the
  privacy switch is on.
* **Backups go only where you choose:** a file you pick yourself.
* **Coming later:** recognising its owner's face specifically, so other people at the desk
  aren't counted as you.

---

## 🛠️ How it was built

Xolo is built with **Claude Code** (Anthropic's AI coding agent), one phase at a time.

* **Tested on the real phone:** nothing counts as working until it has worked on the S23,
  confirmed with the debug logs.
* **Every change is built and tested in the cloud,** and becomes an installable release.
* **AI reviewers, twice:** in each round one AI agent reviewed the code and another acted
  as a tester. The first round found 16 code problems and 34 everyday phrasings Xolo
  misunderstood (like "wake me at twenty past six"). The second, a production review,
  checked stability, privacy and battery use, and tried 478 everyday phrases ("no wait,
  make it 10 minutes", "snooze", "cancel the last alarm"). Everything found was fixed, and
  all 478 phrases now run on every build.
* **Library facts come from official sources,** never from memory.

---

## 🚀 Setting up Xolo

**Importing the brain:** download one brain file in Chrome on the phone (the setup page
says which one suits your phone), then open the debug panel → **Brain models…** →
**Import files…** and pick it from Downloads.

| Brain | Size | Link |
|---|---|---|
| Gemma 4 E2B (best for 8 GB phones like the Galaxy S23) | 2.6 GB | https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm |
| Gemma 4 E4B (smarter, slower; 12 GB phones) | 3.7 GB | https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm/resolve/main/gemma-4-E4B-it.litertlm |
| Qwen3 1.7B (small and fast; 6 GB phones) | 1.0 GB | https://huggingface.co/litert-community/Qwen3-1.7B/resolve/main/Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm |

**Importing the voice and ears** (six files, about 205 MB in total). Download all six in
Chrome on the phone, then import them the same way (long-press to pick several at once):

| What | Link |
|---|---|
| Wake word | https://github.com/k2-fsa/sherpa-onnx/releases/download/kws-models/sherpa-onnx-kws-zipformer-zh-en-3M-2025-12-20.tar.bz2 |
| Voice detection | https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx |
| Speech-to-text | https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-moonshine-base-en-quantized-2026-02-27.tar.bz2 |
| Voice: Kitten | https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/kitten-nano-en-v0_8-int8.tar.bz2 |
| Voice: Piper | https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-en_US-libritts_r-medium-int8.tar.bz2 |
| Pronunciation dictionary | https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/lexicon-en-us.txt |

**Secret debug panel:** tap the **top-left corner of the screen three times quickly**.
Tap a sleeping Xolo anywhere to wake it up.

---

### 1. Install Xolo on your phone

You only need the phone and its web browser.

#### First time only: allow installing the app

Samsung phones block apps that don't come from an app store. Do this once:

1. Open **Settings** → **Security and privacy** → **Auto Blocker**.
   If it is **On**, turn it **Off**. (You can turn it back on after installing,
   but then you must turn it off again for each update.)

#### Download and install

1. On the phone, open **Chrome** (or Samsung Internet) and go to
   **github.com/SanjayG-Data/xolo/releases**.
2. The newest version is at the top. Under **Assets**, tap the file that ends in
   **`.apk`** (for example `xolo-0.1.5.apk`).
3. When the download finishes, tap **Open** (or open it from the **Downloads**
   notification / the **My Files** app → **Downloads**).
4. The first time, the phone says *"For your security, your phone is not allowed to
   install unknown apps from this source."* Tap **Settings**, switch on
   **Allow from this source**, then press **Back**.
5. Tap **Install**.
6. If **Google Play Protect** says the app is unknown or unsafe, tap
   **More details** → **Install anyway**. (It says this because the app is not
   from the Play Store; the app has no internet permission.)
7. Tap **Open**.

#### Updating

Download the newer `.apk` the same way and tap **Install** (it says **Update**).
Your pet's memory is kept, because every version is signed with the same key.
**Never uninstall** Xolo to update. Uninstalling deletes its memory.

---

### 2. Phone settings for a 24/7 desk pet

*(Menu names can differ slightly between One UI versions.)*

* **Protect the battery** (it is plugged in all day):
  Settings → **Battery** → **More battery settings** (or **Battery protection**) →
  choose **Maximum 80%** (called **Protect battery** on older One UI).
* **Never let Android put Xolo to sleep:**
  Settings → **Battery** → **Background usage limits** → **Never sleeping apps** →
  **+** → choose **Xolo** → **Add**.
* **Turn off battery optimization for Xolo:**
  Settings → **Apps** → **Xolo** → **Battery** → choose **Unrestricted**.

### 3. First start

Xolo opens a **setup page** the first time:

1. Type the pet's name and your name.
2. Pick a wake phrase (what you say to call it).
3. Tap **Allow** next to Microphone, Camera and Notifications, and answer **Allow** on
   each Android question. (Pick **While using the app** for the microphone and camera.)
4. Read the phone check: it says which brain file suits this phone.
5. Tap **Save and import files…** and import the files from the tables above.

You can open the setup again at any time: debug panel → **Phone** → **Setup…**.

**Running with the screen off:** while Xolo is running, a quiet notification
*"Xolo is awake"* shows. That is Android's rule for apps that listen in the background.
To switch it off: debug panel → **Phone** → *Keep listening and watching when the screen is off*.

**As the home screen (optional):** debug panel → **Phone** → *Use Xolo as the home screen*,
then pick **Xolo** in Android's list and tap **Set as default**. To undo it, switch it off
and pick **One UI Home** again.

### 🩺 Troubleshooting

| Problem | Try this |
|---|---|
| Xolo doesn't hear its name with the screen off | Open Xolo once after a restart (Android only lets it start the microphone while it is on screen). Check the *"Xolo is awake"* notification is there. |
| No *"Xolo is awake"* notification | Debug panel → Phone → **Allow notifications**, then switch *Keep listening…* off and on. |
| A timer rang late, or Xolo said it missed one | Do the *Never sleeping apps* and *Unrestricted* steps above. |
| Sweaty face and *"I'm too hot to think"* | The phone is hot. Take off its case, move it out of the sun, or unplug the charger for a while. Xolo thinks again when it cools down. |
| The brain shows *Failed* | Xolo tries once more after 2 minutes. If it still fails, restart the phone, or pick a smaller brain in **Brain models…**. |
| Xolo crashed | It shows the crash next time it opens. Tap **Share** and send it to the developer. |
| Nothing happens when I say the wake phrase | Debug panel → Voice: check the ears are on and the phrase is the one you picked. Try a higher *Wake sensitivity*. |
| Alarms after a phone restart | Unlock the phone once after it restarts: Android only lets Xolo set its alarms again after the first unlock. |
| I said "no" to a permission twice | Tap **Allow** again: Xolo opens its page in Android's settings. Tap **Permissions** and allow it there. |

The full 24-hour test is in [docs/SOAK_TEST.md](docs/SOAK_TEST.md).

---

## 📚 For the curious

* [ARCHITECTURE.md](ARCHITECTURE.md): how the app is built
* [docs/RESEARCH.md](docs/RESEARCH.md): libraries, models, sizes and licenses
* [CHANGELOG.md](CHANGELOG.md): what changed in each version

### How builds work

Every change pushed to GitHub is built automatically by **GitHub Actions**
(see the **Actions** tab). Each build becomes a **Release** with the `.apk` attached.
Builds from the `main` branch are normal releases; builds from other branches are
marked **Pre-release** (test versions).

### Signing key (important)

The app is signed with one fixed key. GitHub keeps it in three
**Settings → Secrets and variables → Actions** secrets:
`XOLO_KEYSTORE_BASE64`, `XOLO_KEYSTORE_PASSWORD`, `XOLO_KEY_PASSWORD` (the key alias is simply `xolo`).
GitHub never shows secrets again, so a backup copy of the key file and password must be
kept somewhere safe. If the key is lost, new versions can't update the installed app.
