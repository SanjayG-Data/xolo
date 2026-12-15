# Third-party notices

Libraries included in the app. The app shows this same list on its About screen
(a copy lives in `app/src/main/assets/`, and a unit test checks that the two copies match).

| Library | License |
|---|---|
| AndroidX (Core, Activity, Lifecycle, Lifecycle Service, Compose) | Apache License 2.0 |
| Kotlin standard library and coroutines | Apache License 2.0 |
| Google LiteRT-LM | Apache License 2.0 |
| Google Play AI delivery (added by LiteRT-LM; no network use by Xolo) | Play Core Software Development Kit Terms of Service |
| sherpa-onnx (k2-fsa) and the ONNX Runtime inside its AAR | Apache License 2.0 / MIT |
| Apache Commons Compress, Codec, IO, Lang3 | Apache License 2.0 |
| AndroidX CameraX | Apache License 2.0 |
| Google ML Kit Face Detection (bundled model) | ML Kit Terms of Service (Google APIs Terms) |

## Model files

Model files are **not** included in the app. You download them yourself and import them.

| Model | License |
|---|---|
| Silero VAD (voice activity) | MIT |
| Moonshine base (speech-to-text) | MIT |
| Kitten TTS nano (voice) | Apache License 2.0 |
| Piper LibriTTS-R (voice) | CC BY 4.0 |
| Qwen3 1.7B (brain) | Apache License 2.0 |
| Gemma 4 E2B / E4B (brain) | Gemma terms, see the model page |
| sherpa-onnx wake-word model, English pronunciation dictionary | Not stated by the publisher |

## Which licenses allow sharing

- **Apache 2.0, MIT, CC BY 4.0:** you may share and reuse, also commercially, as long as
  you keep the license and credit the authors.
- **Google terms (ML Kit, Play AI delivery, Gemma):** use is allowed under Google's terms;
  read them before redistributing.
- **Not stated:** fine for personal use; ask the publisher before sharing it further.

More details are in [docs/RESEARCH.md](docs/RESEARCH.md).
