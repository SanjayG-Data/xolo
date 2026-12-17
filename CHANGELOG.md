# Changelog

## 0.1: fixes from the first full phone test (17 December)
- Memory: the AI now decides what is worth keeping. When you mention your favourite colour,
  a birthday or a name, it adds a hidden `[remember: …]` note to its reply; the app checks the
  note (no instructions, no questions, not too long, privacy switch off) and saves it. It no
  longer says "I've remembered" when nothing was saved. "Remember that …" still works as before.
- Games: the AI starts a game with a hidden `[play: …]` note, so "yes" to a game it offered
  starts the game. The app still keeps the score and the secret number.
- Longer answers: the AI matches the length to the question. Everyday chat stays 1 or 2
  sentences; explanations, lessons, stories, lists and counting can run for a few minutes (up to
  1024 tokens, about 750 words) and are no longer promised for "later". A tap stops it. When
  the phone is hot, replies stay short as before.
- Clock: the AI is told its clock note is always right and never to say it doesn't know the day.
- Alarms: while something rings, "stop", "okay", "pause" or "snooze" work without the wake
  phrase; "Hi Nova, snooze" now snoozes (before, the wake phrase stopped the alarm first).
- Nothing in square brackets is spoken any more (copied notes like "[Alarm set for 13:38]").
- Chat notes: a one-line summary that isn't about the chat ("I will write that note now.") is
  no longer saved, and old ones are ignored.
- Looks when asked: for "what colour are my glasses?" the AI says "Let me look!" and adds a
  hidden `[look]` note; the app takes one photo with the front camera, shows it to Gemma 4 (its
  vision part, on the GPU), and the AI answers. The photo stays in memory and is dropped right
  away. Not with the privacy switch on or the camera off. The AI working memory is set to 4096
  tokens, as in Google's AI Edge Gallery.
- Looking, after the first phone test of it: the AI was adding `[look]` to almost every reply
  (even "what is SQL?"). The app now takes a photo only when the words asked about something to
  see (or a follow-up within 2 minutes); the AI is told to say only "Let me look!" before looking,
  and to answer as if seeing with its own eyes, without "let me look" again.
- Privacy: speech that wasn't for Xolo is never written to the log, not even in verbose mode
  (only its length). The debug panel warns before sharing a verbose log.
- Wake phrase: "High nova" / "Hai nova" (how speech-to-text sometimes writes "Hi Nova") count.
- Proximity: when the phone says "covered" but you tap or talk to Xolo, the reading is ignored
  until it changes (on the S23 it stayed "covered" for 15 minutes, keeping the camera off).
- Setup: a hint shows when "Your name" is empty (Xolo then calls you "friend"); names start
  with a capital letter.
- Topic kept: when a long chat is replaced by a new one, the last two exchanges are passed on
  (in memory only), so "and then?" in the middle of a lesson carries on.
- Honest and helpful: Xolo says its thinking comes from a small AI model in the phone, and
  explains things (gravity, SQL…) correctly and fully instead of playing dumb.

## 0.1: production review and QA
- Stability: the ears retry after a failure (5 s, 30 s, then every 5 minutes); the brain can
  no longer be loaded, unloaded and asked at the same time; long chats start a fresh
  conversation (with a summary) instead of overflowing; very long numbers no longer crash the
  voice; the camera retries after a failure; the brain loads when Xolo is opened, not at boot.
- Privacy: nothing is copied to Google backups or a new phone; logs no longer contain names,
  times or what you said; Xolo's own memory skips "facts" that look like instructions.
- Battery: notes search is pre-indexed and runs off the main thread; huge note imports are
  capped; the body's pan servo rests when still.
- Understanding (478 test phrases, all passing): "no wait, make it 10 minutes", "a couple
  of minutes", "set a timer for 5", "how long until my timer?", "cancel it", "cancel the
  last alarm", "bedtime", "I quit" in games, "absolutely not", "I like X" → "Sanjay likes X";
  alarms at "6 tomorrow" mean 6 am; timers longer than a day and reminders over a year
  ahead are refused.
- Alarms: "which one?" answers ("the first", "both", "never mind"); "snooze" (9 minutes);
  an alarm rings for about 10 minutes, speaking only the first few times; the tune uses the
  alarm volume.
- Screens: Models asks before deleting and keeps importing past a bad file; Memory explains
  what "Forget everything" deletes and why a restore failed; after two refusals Xolo opens
  its Android settings page; a first-start hint shows when the brain or voice is missing.
- README: direct download links for the brain files; more troubleshooting.

## 0.1 (Phase 7): robot body
- Firmware for an ESP32-S3 (`firmware/xolo_body`): a Bluetooth Low Energy service that
  drives two servos on a pan-tilt stand, with smooth eased movement, turning toward your
  face, and gestures for each emotion (nod, shake, droop, sway). Servos rest when still.
- CI compiles it (arduino-cli 1.6.0, arduino-esp32 3.3.13, ESP32Servo 3.2.1) and adds
  `xolo-body-<version>.bin` to every release; flash it from Chrome with Espressif's web flasher.
- App: debug panel → Robot body (Find and connect, Forget, Nod/Shake/Happy tests). It sends
  your face position at most 10 times a second and Xolo's emotions, and reconnects by itself.
- docs/BODY.md: parts list, wiring (servos on their own 5 V supply), flashing, fixes.
- Review fixes (phases 6 and 7): no crash on first start before permissions are given; an
  alarm that fires while Android had closed Xolo keeps the app awake until it has rung; a
  ringing alarm shows Xolo over the lock screen; switching off "keep running" no longer
  turns off the senses while you look at Xolo; a hot Xolo can still fall asleep and no longer
  gets stuck listening; the body turns toward you (not away), reconnects when Bluetooth
  comes back on, and retries a failed setup. docs/PHONE_TEST.md: one checklist for everything.

## 0.1 (Phase 6): background, alarms, heat, setup
- Runs in the background: a foreground service keeps the ears and eyes working with the
  screen off or another app open (a quiet "Xolo is awake" notification shows). Setting:
  debug panel → Phone. Fewer camera frames while the screen is off.
- Timers, alarms and reminders are handed to Android's alarm clock, so they ring even if
  Android closed Xolo, and again after a restart. A notification with **Stop** shows while
  something rings.
- Phone heat: warm = fewer camera frames and shorter replies; hot = sweaty face, camera off,
  no thinking ("I'm too hot to think right now"), then "Ahh, much better!".
- First-start setup page: names, wake phrase, language, permissions, a phone check that
  suggests a brain model, and the brain and voice files.
- The pet's and owner's names are settings now (were fixed in the code).
- About screen with the version and every license. Optional home-screen mode.
- The brain reloads once by itself if loading failed.
- docs/SOAK_TEST.md (24-hour checklist) and a troubleshooting table in the README.

## 0.1 (Phase 5c): routine, diary and notes
- Xolo works out your routine from its log (plain code): usual start and finish time on
  weekdays and at weekends, and how long you usually sit. It asks once before saving a
  habit ("You usually start around 9:05 on weekdays, right?"); a yes saves it as a
  "noticed" fact.
- Nightly diary: while asleep at night, Xolo writes a few lines about your day. Once a
  week it turns the diaries into an "about you" profile (about 250 words) that goes into
  every chat. Both are on the Memory screen (with Delete / Forget the profile).
- Routine behaviour: excited around your usual arrival time, a bit worried when you're an
  hour late (and "you're late today" when you arrive), a stretch nudge after 90 minutes
  of sitting, and "time for bed" when you work an hour past your usual finish.
- "Tell me about my week": days at the desk, hours, late days, earliest start, latest
  finish, longest sitting.
- Imported notes: Memory screen → Import notes… (text or Markdown, up to 1 MB each).
  They're split into pieces and searched with simple word matching; the best one or two
  matching pieces go into the prompt.
- Xolo may ask about things coming up from earlier chats ("How did the exam go?").

## 0.1 (Phase 5b fixes): code review + QA
- Privacy: a conversation with any turn while the privacy switch was on is never summarised;
  "Forget everything" also drops a pending summary and pending reminders; a failed restore
  no longer writes the backup into the debug log; empty or newer backups are refused, and a
  bad row cancels the whole restore.
- Alarms: "stop the timer" right after the wake phrase stops the ringing instead of deleting
  the other timers; "cancel the alarm" asks which one when there are several ("the 7 o'clock
  alarm", "the 5 minute timer", "the reminder about mom", or "all of them"); "set a timer
  for 20 minutes to turn off the oven" sets a timer; "my alarm didn't go off" is just talk.
- Times: "twenty past six", "ten to seven", "half seven", "half past 6 am", "quarter to 1",
  "12 30" late at night, "tomorrow at 2" (= 14:00), "tomorrow" just after midnight, "good
  night"/"good morning" no longer read as times of day, "two hours from now", "half a
  minute", "a minute thirty", "a hundred".
- Reminders: "set a reminder to …", "remember to … at 6", "remind me in 10 minutes to …"
  (the label is kept); "remind me what …" is a question, not a reminder.
- After "how long?" / "what time?", the answer alone ("five minutes", "seven") sets it.
- Missed alarms (the app was closed): Xolo says sorry once it's awake, instead of nothing.
- Games: "stone" counts as rock; "what's the score?"; the number you meant ("one more
  guess, 64"); 20 questions only ends on a real "stop"/"I give up" and only wins on a
  real guess; "I guess the number is 40" no longer restarts the game.
- Facts: "okay remember that …", "remember, …", "don't forget that …", a lowercase "i";
  "remember when we …" is not saved; "remember that … and set a timer …" does both;
  facts are saved even before the brain has loaded.
- Presence: a long pause (night, privacy) ends your stay when you were last seen.

## 0.1 (Phase 5b): skills
- Timers ("set a timer for 5 minutes"), alarms ("wake me up at 7"), reminders ("remind me
  to call mom at 6 pm" / "in 20 minutes"); ask what's set, or cancel. When one is due,
  Xolo plays a tune and says it, up to 4 times; tap or say the wake phrase to stop it.
- Stopwatch: start, stop, "what's on the stopwatch".
- Games: rock-paper-scissors, guess the number, 20 questions (the app keeps the score
  and the secret, so Xolo can't cheat). Say "stop" to end a game.
- "Go to sleep" / "good night": Xolo falls asleep (wake phrase or touch wakes it).
- "How are you": answered from its mood and the phone's temperature and battery.
- Skills work even before the brain has loaded (plain short answers).
- Timers and alarms ring while Xolo is on screen; ringing in the background comes in Phase 6.
- Fixes: Xolo no longer claims to see you when the camera is off, or to remember while
  the privacy switch is on.

## 0.1 (Phase 5a): memory
- "Remember that …" saves a fact about you ("my sister is Priya" → "Sanjay's sister is
  Priya"); Xolo sees its memory with every message.
- Event log: when you come to the desk and leave (and how long you stayed), and a
  one-line summary of each conversation (written by Xolo 5 minutes after you stop
  talking). No pictures, sounds or full conversations are stored.
- Memory screen (debug panel → Memory…): everything Xolo remembers, Delete for each item,
  Forget everything, Back up… / Restore… to a file (to move Xolo to a new phone).
- Privacy switch: camera off and nothing new remembered while it is on.
- Memory survives app updates.

## 0.1 (Phase 4): the senses
- Eyes follow your face (front camera, ~5 frames per second, nothing saved).
- Sees you after 10 minutes away → happy eyes and a spoken greeting (at most every 30 min).
- Nobody around: bored after 5 min (looks around), sleepy after 15, asleep after 30.
  Your face wakes it again in the daytime.
- Night (23:00–07:00, change it in the debug panel): sleeps; only the wake phrase or a
  touch wakes it, and it dozes off again 2 minutes later.
- Tap → surprised ("Boop!"); 4 fast taps → annoyed; stroking the screen → happy, then love.
- Shaken → dizzy; picked up → dizzy for a moment; face-down or covered → sleeps.
- Dark room → sleepy eyes.
- Debug panel → Senses: what the camera and sensors see, camera switch, "little words"
  switch, night hours.
- New permission: camera.

## 0.1 (Phase 3): the voice
- Say the wake phrase (default "Xolo"; choose "Hi Nova", "Hey Buddy" and others in the
  debug panel): a short "bloop" plays, the eyes glow and pulse, and Xolo listens. After a short pause in your
  speech it turns what you said into text on the phone, thinks, and answers out loud.
  The first sentence is spoken while the rest is still being written.
- After an answer, Xolo keeps listening for 8 seconds, so you can reply without "Xolo".
- Hearing from across the room: automatic mic boost (1–8), and a second wake check that
  reads what was said with speech-to-text ("Hi Nova, what time is it?" in one go is
  answered straight away), plus a second, less strict listen for a short bare "Hi Nova".
  Both run only while someone talks; switch off in the debug panel to save battery.
- A falling tone when Xolo stops listening without hearing a question. Faint sounds at
  the start of listening, a bare wake word, and stuck speech-to-text output are ignored.
- Half-duplex: the microphone is ignored while Xolo thinks or talks. Tap the face to
  stop it talking, or to stop it listening.
- Two voices included (Kitten and Piper). Debug panel → Voice tester: choose engine,
  voice number, pitch and speed, and hear a test sentence.
- Ears switch and wake-word sensitivity (1–5) in the debug panel.
- Debug panel shows what was heard and the timings: speech → text, → first word,
  → first sound.
- Import several files at once; voice and hearing files are unpacked on the phone and
  checked (SHA-256 of the downloaded file).
- The personality now says what Xolo can and can't do (no games/timers yet), knows the
  owner's name, and knows its replies are spoken.
- New permission: microphone (asked on first start after the speech files are in).
  Audio is processed in memory only and never saved or logged.

## 0.1 (Phase 2): the brain
- Brain models screen: import a model file with the file picker; Xolo copies it into
  private storage, checks its size and SHA-256, and tells you when the download can be
  deleted. Choose which installed model to use (balanced / smart / small).
- Gemma 4 E2B via Google LiteRT-LM on the GPU (CPU fallback), loaded once at start.
- Type to Xolo in the debug panel: thinking face, streamed reply, emotion from the tag.
  Tap the face or Stop to interrupt.
- Debug panel shows brain status, time to first word, tokens/s and context size.
- Personality screen to edit the system prompt (with Reset to default).

## 0.1 (Phase 1): the face
- 12 emotions with springy transitions: neutral, happy, excited, sad, surprised,
  curious, sleepy, annoyed, love (hearts), dizzy (spirals), thinking (dots),
  overheated (sweat drop). Sleep face with floating Z's.
- Idle life: random blinks, glances, look-arounds, yawns when sleepy.
- Burn-in and battery care: face slowly drifts, screen dims after 1 minute idle,
  nearly off while asleep; the face only redraws while something moves.
- Debug overlay (triple-tap the top-left corner): version, state, RAM, battery
  temperature, thermal status, emotion buttons, typed input, verbose switch,
  Share debug log, Test crash. Closes itself after 2 minutes.
- Crash details shown on the next launch with a Share button.

## 0.1 (Phase 0): pipeline and test app
- Test app: two animated eyes on pure black, random blinks, glances, slow drift
  (burn-in protection), full screen, screen stays on, version shown for 5 seconds.
- No INTERNET permission (checked automatically on every build).
- GitHub Actions builds a signed APK on every push and publishes a GitHub Release.
- Research notes, architecture and beginner README.
