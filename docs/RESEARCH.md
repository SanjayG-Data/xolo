# Phase 0 research (checked 2026-12-10)

All versions below were checked against official sources on 2026-12-10, not taken
from memory. "UNVERIFIED" means we could not confirm it and must test it ourselves.

## Build stack

| Item | Choice | Source |
|---|---|---|
| Android Gradle Plugin | 9.5.3 (latest stable; built-in Kotlin, so no `kotlin-android` plugin) | maven.google.com, developer.android.com/build/releases/gradle-plugin |
| Gradle | 9.8.1 (newest one Kotlin 2.5 officially supports; 9.9.3 exists) | gradle.org/release-checksums |
| Kotlin | 2.5.0 | kotlinlang.org/docs/releases.html |
| JDK on CI | 17 (Temurin) | AGP requirement |
| compileSdk / targetSdk | 37.2 / 37 (Android 17). Compose 1.13 needs 37.1+ to compile | dl.google.com repository2-3.xml |
| minSdk | **31 (Android 12)**, see ARCHITECTURE.md | |
| Compose BOM | 2026.12.00 | maven.google.com |
| CameraX | 1.7.0 | maven.google.com |
| ML Kit face detection (**bundled**, model inside APK, ~+6.9 MB) | `com.google.mlkit:face-detection:16.1.7` (NOT `play-services-mlkit-face-detection`, which downloads its model) | developers.google.com/ml-kit/vision/face-detection/android |
| GitHub Actions | checkout@v7, setup-java@v6, gradle/actions/setup-gradle@v6, `gh release create` | GitHub releases API |
| CI runner | ubuntu-latest = Ubuntu 26.04, Android SDK 37.x preinstalled | actions/runner-images |
| Galaxy S23 | One UI 9.0 / Android 17 (rolled out Oct 2026; likely its last major update) | sammobile.com, 9to5google.com (news sites) |

Android rule to remember: camera and microphone foreground services can only be
started while the app is visible (not from the background or right after boot).
This affects auto-start after reboot (Phase 6): we will use the "set as home app"
option so the activity is visible first.

## Brain (LLM)

| Item | Value |
|---|---|
| Library | LiteRT-LM Android `com.google.ai.edge.litertlm:litertlm-android:0.20.1`, Kotlin API marked **Stable**, Apache-2.0, minSdk 24 |
| API (0.20.1) | `Engine(EngineConfig(modelPath, backend = Backend.GPU(), cacheDir))`, `engine.initialize()` (slow, background thread), `engine.createConversation(ConversationConfig(systemInstruction = ...))`, `conversation.sendMessageAsync(text)` returns a Flow of streamed pieces. Newer docs rename it `sendMessageStream`. |
| GPU manifest entries | `<uses-native-library android:name="libOpenCL.so" android:required="false"/>` and `libvndksupport.so` |
| Function calling | Supported (`@Tool` / `ToolSet`), useful for skills in Phase 5 |
| Library permissions | AAR manifests declare no permissions (no INTERNET) |

Model files (all **Apache-2.0** and **not gated**, so no Hugging Face login needed):

| Option | File | Size | Link |
|---|---|---|---|
| **Default: Gemma 4 E2B** | `gemma-4-E2B-it.litertlm` | 2.59 GB | https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm |
| Smart / slower: Gemma 4 E4B | `gemma-4-E4B-it.litertlm` | 3.66 GB | https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm/resolve/main/gemma-4-E4B-it.litertlm |
| Small / fast: Qwen3 1.7B | `Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm` | 0.98 GB | https://huggingface.co/litert-community/Qwen3-1.7B/resolve/main/Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm |

Do NOT use the `...-gpu.litertlm` file in the Gemma repo: that one is for web browsers.

Official speed (Galaxy S26 Ultra, GPU): E2B ~52 tokens/s, first token ~0.3 s;
E4B ~22 tokens/s. **No numbers exist for the S23 (Snapdragon 8 Gen 2). Expect it
to be slower; we will measure in Phase 2.** Hindi/Tamil quality is UNVERIFIED (Gemma 4
claims 35+ languages but does not list them).

Fallback (only if LiteRT-LM fails on the S23): llama.cpp's official Android module
(`examples/llama.android`, built from source, CPU only, minSdk 33) with
`Qwen3-4B-Q4_K_M.gguf` (2.50 GB, Apache-2.0, https://huggingface.co/Qwen/Qwen3-4B-GGUF).

## Ears and voice (sherpa-onnx)

Library: sherpa-onnx **v2.0.4** (Apache-2.0). Official prebuilt Android AAR on the GitHub
release page (`sherpa-onnx-2.0.4.aar`, 58 MB, includes arm64 libraries already aligned
for 16 KB pages). We will ship arm64-v8a only.

Model download prefix: `https://github.com/k2-fsa/sherpa-onnx/releases/download/<folder>/`

| Job | Recommended model | Size | License | Notes |
|---|---|---|---|---|
| Wake word | `kws-models/sherpa-onnx-kws-zipformer-zh-en-3M-2025-12-20.tar.bz2` | 33 MB | UNVERIFIED (not stated) | Open vocabulary: "Xolo" is written as sounds (`Z OW1 L OW2`, `SH OW1 L OW2`). English/Chinese model only. Accuracy for a made-up word must be tuned. |
| Voice activity | `asr-models/silero_vad.onnx` | 0.6 MB | MIT | Very cheap (<1 ms per 30 ms chunk) |
| Speech-to-text, English | `asr-models/sherpa-onnx-moonshine-base-en-quantized-2026-02-27.tar.bz2` | 111 MB | MIT | Runs after you stop talking (VAD), fast |
| Speech-to-text, Hindi + Tamil (not planned for now) | `asr-models/sherpa-onnx-dolphin-base-ctc-multi-lang-int8-2025-04-02.tar.bz2` | 81 MB | Apache-2.0 | Quality UNVERIFIED. Better but bigger: community Whisper-small Hindi/Tamil packs (~358 MB each, UNVERIFIED) |
| Voice, English | `tts-models/kitten-nano-en-v0_8-int8.tar.bz2` or Piper `vits-piper-en_US-libritts_r-medium-int8` | 31 / 23 MB | Apache-2.0 / CC BY 4.0 | You pick the voice in Phase 3 |
| Voice, Hindi (not planned for now) | Piper `vits-piper-hi_IN-rohan-medium-int8` | 21 MB | IndicTTS licence (check) | `pratham`/`priyamvada` are CC-BY-NC-SA (non-commercial) |
| Voice, Tamil (not planned for now) | **No official sherpa-onnx Tamil voice.** Options: Android's built-in offline Tamil voice (Samsung/Google TTS), or MMS `mms-tts-tam` (CC-BY-NC) | — | | |

- sherpa-onnx has **no pitch setting**; for a cuter voice we raise the pitch on playback.
- No battery measurements exist; we will measure. Plan: always-on VAD (cheap) wakes the
  wake-word detector only when someone is speaking.

## Decisions made with the owner (2026-12-10)

- **Language: English only** for now. Hindi/Tamil may be added later as experimental.
  This means: English speech-to-text (Moonshine base), English voice, English prompt.
- **Wake word pronunciation: "ZO-lo"**, so the wake-word phonemes are `Z OW1 L OW2`
  (we may add near variants like `Z OW1 L AH0` while tuning in Phase 3).
- **Owner's name: Sanjay.** The starting system prompt (added in Phase 2 as an editable
  file) will read "...a small, playful robot who lives on Sanjay's desk..." (the spec's
  "Home Office" was a leftover placeholder).

## Phase 3 notes (voice)

- **No GPL in the app.** sherpa-onnx 2.0 removed espeak-ng from its core; English voices
  now need either `piper-phonemize` (contains espeak-ng, GPL-3.0) or a pronunciation
  dictionary. We use the dictionary `tts-models/lexicon-en-us.txt` (168,662 words,
  format `word || IPA`). Words that are not in it are **silently skipped**, so the app:
  - turns numbers, times, ordinals, decimals and symbols into words first
    (`TextForSpeech`, unit-tested: "13:54" → "thirteen fifty four"),
  - adds a tiny extra dictionary with "xolo" (`SpeechCatalog.EXTRA_LEXICON`).
- The dictionary's license is not stated in the file (it looks CMUdict-based): UNVERIFIED.
- sherpa-onnx APIs were checked against the Kotlin sources of v2.0.4 (`KeywordSpotter.kt`,
  `Vad.kt`, `OfflineRecognizer.kt`, `Tts.kt`). The AAR is downloaded by CI from the
  official release and checked with SHA-256 `1a0408dd…0efc` (too big for git).
- Archives (`.tar.bz2`) are unpacked on the phone with Apache Commons Compress 1.28.0.
  Only the needed files are kept (no test WAVs, no espeak data). The SHA-256 is computed
  over the downloaded file while unpacking.
- Wake word: KWS model `zh-en-3M`, keywords `Z OW1 L OW2`, `Z OW1 L OW0`, `Z OW1 L AH0`.
  The KWS only runs while Silero VAD hears speech (plus 1 s of audio from before), which
  keeps the CPU mostly idle when the room is quiet. Thresholds per sensitivity level:
  0.40 / 0.32 / 0.25 / 0.18 / 0.12. Needs tuning on the real phone.
- Pitch: raised with `AudioTrack` playback parameters (default 1.15).
- Microphone only while Xolo is on screen (Android blocks background recording without
  a foreground service; that comes in Phase 6).

## Phase 4 notes

- CameraX **1.7.0** (stable, 2026-11-18) from the AndroidX release page; ML Kit
  `com.google.mlkit:face-detection` **16.1.7** (the BUNDLED model, still the latest on the
  ML Kit release notes of 2026-12-08). The bundled model is linked into the app, so it
  works without a network connection; the Play services variant (which downloads its
  model) is not used.
- APIs checked on the official reference pages: `ProcessCameraProvider.getInstance` and
  `bindToLifecycle(owner, selector, useCase)`, `ImageAnalysis` with `ResolutionSelector`
  and `STRATEGY_KEEP_ONLY_LATEST`, `ImageProxy.getImage()` (still `@ExperimentalGetImage`,
  so the call is opted in), `InputImage.fromMediaImage(image, rotationDegrees)`, and
  `FaceDetectorOptions` (fast mode, `setMinFaceSize`). camera-core exposes
  `annotation-experimental` and `listenablefuture` as API dependencies (checked in its
  Gradle module file on Google Maven).
- Camera: front camera, about 960×720, ~5 analysed frames per second (2 while dozing),
  closed while asleep at night, covered or face-down. Frames are never stored.
- Accelerometer at ~50 samples/s; proximity and light at the normal rate. The motion
  rules (shake, pick-up, face-down) are in `MotionDetector.kt` and unit-tested.
- Battery cost of the camera still to be measured on the S23 (Phase 6 soak test).

## Phase 2 notes

- LiteRT-LM 0.20.1 API was checked against the library's own sources at tag v0.20.1
  (`Config.kt`, `Conversation.kt`, `Engine.kt`, `Message.kt`): `ThinkingConfig(enableThinking = false)`,
  `maxOutputToken`, `sendMessageAsync(String): Flow<Message>`, `cancelProcess()`, `getTokenCount()`.
- Model checksums (SHA-256) and sizes in `ModelCatalog.kt` come from the Hugging Face API
  (`/api/models/<repo>/tree/main`, LFS oid) on 2026-12-10.
- "Tokens/s" in the debug overlay counts streamed reply pieces per second; each piece is
  usually one token, so it is a close estimate, not an exact token count.
- **TODO (Phase 6):** LiteRT's `litert-api` pulls in `com.google.android.play:ai-delivery`
  (Play Store model delivery), which adds FOREGROUND_SERVICE(_DATA_SYNC), WAKE_LOCK and
  RECEIVE_BOOT_COMPLETED permissions. Xolo does not use Play delivery. Try excluding it
  and re-test model loading on the S23. (INTERNET stays removed and is checked by CI.)

## Phase 6 notes (background, alarms, heat)

- **Foreground service** (`microphone|camera` types, `androidx.lifecycle:lifecycle-service`
  2.11.1). Android 14+ only lets an app start a microphone or camera service while it is
  on screen, and never from `BOOT_COMPLETED`, so the service starts when Xolo is opened and
  is not restarted by Android on its own (`START_NOT_STICKY`).
- **Alarms:** `AlarmManager.setAlarmClock()` when exact alarms are allowed (`USE_EXACT_ALARM`
  on Android 13+, `SCHEDULE_EXACT_ALARM` on Android 12), otherwise `setAndAllowWhileIdle()`.
  The ringing notification uses a full-screen intent, like alarm-clock apps.
- **Heat:** `PowerManager` thermal status (listener) plus the battery temperature every
  minute. Warm = thermal MODERATE or 42 °C; hot = SEVERE or 46 °C; 2 °C gap before cooling
  counts. These limits are starting values; tune them after the soak test.
- **Play AI delivery is kept.** LiteRT-LM 0.20.1 brings in
  `com.google.android.play:ai-delivery`, which adds FOREGROUND_SERVICE_DATA_SYNC,
  WAKE_LOCK and RECEIVE_BOOT_COMPLETED to the merged manifest. It adds no INTERNET
  permission (CI checks the final APK). Removing it was not done, because whether
  LiteRT-LM still loads models without it can only be checked on a phone.

