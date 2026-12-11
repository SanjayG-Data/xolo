# Changelog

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
