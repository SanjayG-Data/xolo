# Xolo

Xolo is a small robot pet that lives on your phone. It sits on your desk with animated
eyes, listens for its name, talks back, and learns your daily routine. It runs **100%
offline**: the app does not even have permission to use the internet.

> Status: **Phase 4** (face + brain + voice + senses: it sees you, greets you, and reacts to touch and movement).

**Importing the brain:** download the model file (see docs/RESEARCH.md), then open the
debug panel → **Brain models…** → **Import files…** and pick it from Downloads.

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

## 1. Install Xolo on your phone

You only need the phone and its web browser.

### First time only: allow installing the app

Samsung phones block apps that don't come from an app store. Do this once:

1. Open **Settings** → **Security and privacy** → **Auto Blocker**.
   If it is **On**, turn it **Off**. (You can turn it back on after installing,
   but then you must turn it off again for each update.)

### Download and install

1. On the phone, open **Chrome** (or Samsung Internet) and go to
   **github.com/SanjayG-Data/xolo/releases**. Make sure you are logged in to GitHub
   (the repository is private).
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

### Updating

Download the newer `.apk` the same way and tap **Install** (it says **Update**).
Your pet's memory is kept, because every version is signed with the same key.
**Never uninstall** Xolo to update. Uninstalling deletes its memory.

---

## 2. Phone settings for a 24/7 desk pet

*(These become important from Phase 3 on. Menu names can differ slightly between One UI versions; if you cannot find one, tell me what you see.)*

* **Protect the battery** (it is plugged in all day):
  Settings → **Battery** → **More battery settings** (or **Battery protection**) →
  choose **Maximum 80%** (called **Protect battery** on older One UI).
* **Never let Android put Xolo to sleep:**
  Settings → **Battery** → **Background usage limits** → **Never sleeping apps** →
  **+** → choose **Xolo** → **Add**.
* **Turn off battery optimization for Xolo:**
  Settings → **Apps** → **Xolo** → **Battery** → choose **Unrestricted**.

---

## 3. For the curious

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
