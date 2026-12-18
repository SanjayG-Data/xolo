# Xolo architecture

Xolo is a single Android app (Kotlin + Jetpack Compose) that runs completely offline.
Library versions and model choices are in [docs/RESEARCH.md](docs/RESEARCH.md).

## Big picture

```
                 ┌──────────────────────────────────────────┐
  Microphone ──► │ EARS   VAD → wake word → speech-to-text  │──┐
  Camera     ──► │ VISION CameraX → ML Kit face detection   │──┤   events
  Sensors    ──► │ SENSES touch, motion, proximity, light   │──┤
  Clock/temp ──► │ HEALTH thermal, battery, night schedule  │──┤
                 └──────────────────────────────────────────┘  ▼
                                               ┌──────────────────────────┐
                                               │  PET BRAIN (state machine) │
                                               │  StateFlow<PetState>       │
                                               └──────────────────────────┘
                        ▲ memory lookups          │ commands
                 ┌──────┴───────┐        ┌────────┼───────────┬───────────┐
                 │ MEMORY (Room)│        ▼        ▼           ▼           ▼
                 │ events, facts│      FACE     VOICE        LLM        BODY
                 │ diary, notes │    (Canvas)  (TTS)    (LiteRT-LM)  (BLE, Phase 7)
                 └──────────────┘
```

* **One central state machine** (`PetBrain`) owns the current state
  (SLEEPING, IDLE, NOTICING, LISTENING, THINKING, SPEAKING, REACTING, OVERHEATED,
  LOW_POWER) and the current emotion. Everything else either sends it events or
  follows its state. It is exposed as a Kotlin `StateFlow`, so the face just redraws
  whenever the state changes.
* **Every AI part sits behind an interface** (`WakeWordDetector`, `SpeechToText`,
  `LanguageModel`, `TextToSpeech`, `FaceDetector`), so a model or library can be
  swapped without touching the rest.
* **A foreground service** (types `camera|microphone`) keeps ears and eyes running
  while the screen shows the face. Android only lets this start while the app is
  visible, which it always is (it is the face).

## Packages (planned)

| Package | What lives there | Phase |
|---|---|---|
| `app.xolo.face` | Eye drawing, emotions, idle life, burn-in drift | 0–1 |
| `app.xolo.debug` | Debug overlay, rotating log, crash report | 1 |
| `app.xolo.brain` | State machine, emotion tag parser, prompt builder | 1–2 |
| `app.xolo.llm` | `LanguageModel` interface, LiteRT-LM implementation | 2 |
| `app.xolo.models` | Import screen, file picker, size + SHA-256 checks | 2 |
| `app.xolo.ears` / `app.xolo.voice` | sherpa-onnx VAD, wake word, STT, TTS | 3 |
| `app.xolo.vision` / `app.xolo.senses` | CameraX + ML Kit, sensors | 4 |
| `app.xolo.memory` / `app.xolo.skills` | Room database, patterns, notes, skills | 5 |
| `app.xolo.health` / `app.xolo.setup` | Thermal, crash recovery, setup wizard, device check | 6 |

## Key decisions

| Decision | Why |
|---|---|
| **No INTERNET permission**, removed in the manifest with `tools:node="remove"` and checked on every CI build | Hard requirement: fully offline |
| **minSdk 31 (Android 12)** | The LLM needs a modern GPU driver and ~6–8 GB RAM, which in practice means phones from 2021 onwards. Android 12+ also gives us the newer foreground-service and thermal APIs, so less legacy code. Phones on Android 8–11 are too weak for an on-device LLM anyway. |
| **Model files imported, not bundled** | They are GBs in size, and the app can't download them (no internet). They are copied into the app's private storage, so they survive app updates. |
| **One fixed signing key** (GitHub secrets) | Updates install over the old app and keep the pet's memory. |
| **versionCode = GitHub Actions run number** | Always increases, so any newer build can install over an older one, from any branch. |
| **Gradle run directly on CI** (pinned 9.8.1 via `setup-gradle`), no wrapper jar | Nobody builds locally; avoids committing a binary jar. |
| **Half-duplex audio** | Mic input is ignored while Xolo speaks, so it never answers itself. |
| **Stream LLM output sentence by sentence into TTS** | First audio within ~2–3 s. |
| **VAD always on, wake-word detector only while someone speaks** | VAD is far cheaper than wake-word detection: saves battery and heat. |

## Privacy rules (enforced in code review)

* Camera frames and microphone audio are only in memory, never written to disk or logs.
* Looking when asked: the AI ends a reply with `[look]`; the app takes one frame (TGA, longest
  side 768 px), passes it to the model with the question, and drops it. Blocked by the privacy
  switch, a camera switched off or not allowed, or a model without vision.
* The debug log contains no audio, images or transcripts unless "verbose" is switched on.
* All memory stays in app-private storage; backup/restore only through the file picker.

## Release pipeline

`.github/workflows/build.yml` runs on every push:
1. Builds a signed release APK (key decoded from secrets into a temp file).
2. Checks: no INTERNET permission, signed with the Xolo key, 16 KB page alignment.
3. Creates a GitHub Release `v0.1.<run>` (main) or `v0.1.<run>-<branch>` (pre-release)
   with the APK attached.
