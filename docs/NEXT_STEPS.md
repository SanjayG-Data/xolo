# Where we left off (handover)

Last updated: 18 December 2026. Read this first when resuming work on Xolo, on any computer.

## State right now

- **Pull request #27 "Fixes from the 17 December phone test"** (branch `phone-test-fixes`):
  all checks green, **not merged yet**. It holds every fix from the first full phone test.
  - The AI decides, the app checks: `[remember: …]`, `[play: …]` and `[look]` notes
    (`brain/ReplyActions.kt`).
  - Look when asked: one photo for Gemma 4's vision, memory only.
  - Long answers when needed (up to 1024 tokens; working memory 4096 tokens).
  - The topic carries over between conversations.
  - Stop, okay, pause and snooze work while an alarm rings, with no wake phrase.
  - A stale proximity "covered" reading is ignored once you tap or talk to Xolo.
  - Speech that wasn't for Xolo is never logged.
  - "High nova" counts as the wake phrase.
- **Newest test build:** pre-release **Xolo 0.1.59-phone-test-fixes** on the Releases page.
- **Phone test of 0.1.59: not done yet.** Use section G2 in [PHONE_TEST.md](PHONE_TEST.md).
- **Tested so far on the Galaxy S23 (0.1.57):**
  - Vision loads ("vision on"), and a photo takes about 30 ms.
  - The AI overused `[look]`; that is fixed in 0.1.59.
- **Owner to-do:**
  - Delete the old public issues #25, #26, #28 and #29. They contain chat text and overheard
    speech from before the logging fix.
  - Post future logs only after checking them, because the repo is public.

## Next steps, in order

1. Owner: install 0.1.59 and run section G2 of PHONE_TEST.md:
   - looking: glasses colour, fingers, and that "What is SQL?" takes **no** photo;
   - facts saved without "remember that";
   - a game started by "yes";
   - counting to 100 and a long explanation;
   - the SQL lesson with "and then";
   - "stop" while an alarm rings.
2. Owner: merge PR #27 if the test is fine.
3. **Batch 1 (small jobs, big effect).** Next work, as one new pull request:
   1. Respect phone calls and other audio. Use audio focus (`AudioFocusRequest`,
      `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`) and stay silent during calls (`AudioManager.mode`).
      Speak alarm text with `USAGE_ALARM` (Speaker.kt, Behaviors.kt, RoutineKeeper.kt).
   2. Camera: limit capture to 5–10 fps (`Camera2Interop` with `CONTROL_AE_TARGET_FPS_RANGE`)
      and analyse at about 640×480 (Eyesight.kt). It currently streams about 30 fps all day.
   3. Mood bug: `brain.thinking()` runs before the prompt is built (ChatController.kt), so the AI
      always hears "mood: thinking". Read the mood first. Same in Skills "how are you".
   4. Replace the guilt lines in Lines.kt ("You're late today. I was a bit worried") with warm
      ones ("Yay, you made it!").
   5. The diary prompt hard-codes "Xolo" (RoutineKeeper.kt `DIARY_SYSTEM`): use the pet's name.
   6. Log native crashes and system kills at start-up
      (`ActivityManager.getHistoricalProcessExitReasons`).
   7. Setup page: check and fix full-screen alarms (`canUseFullScreenIntent`) and battery
      optimisation (`isIgnoringBatteryOptimizations`), and refresh after returning from Settings
      (MainActivity onStart).
   8. versionCode = run number + a fixed offset (build.gradle.kts), so it can never go down.
4. **Batch 2 (medium jobs):**
   - Alarms after a restart: direct-boot-aware receiver, `LOCKED_BOOT_COMPLETED`, the next alarm
     mirrored in device-protected storage.
   - Smarter memory: send memory once per conversation instead of with every message; always
     include pinned facts (names, birthdays); `[remember: key = value]` so a new value replaces
     the old one; "forget that…" by voice; never save passwords, PINs or long numbers.
   - Calmer sampler: chat temperature about 0.65 and topP 0.9; diary, summary and profile
     temperature about 0.3.
   - Replace long rule lists in system_prompt.txt with about 6 tiny example exchanges.
   - Family use: the prompt says "the one talking to you is always <owner>". Allow others, and
     don't save facts about them.
5. **Batch 3 (making it lovable):**
   - Nightly AI-written personal greetings and an opening question, checked by the app.
   - An emotion per sentence while talking; smile back using ML Kit face classification.
   - Rituals: a morning "what's on today?", the evening diary read aloud, a Friday recap.
   - A friendship level that unlocks eye colours, tricks and games.
   - Camera games: show-and-tell, I spy, "how do I look?".
   - A privacy Quick Settings tile; "Pause listening 1 h" on the notification.
   - Family/kid mode, captions and type-to-talk (accessibility), a 60 Hz screen cap.
   - Later: Play Store (AAB, privacy policy, Data safety, policy declarations), R8 with keep rules
     for sherpa-onnx and LiteRT-LM, Lint in CI, actions pinned to commit SHAs.

These lists come from two reviews on 17 December (an Android engineer and an AI-pet product
designer). Their claims were spot-checked against the code.

## How we work (rules for whoever continues, including Claude)

- **Never push to `main`.** It is protected (ruleset "Protect Main"). Work on a branch, open a
  pull request, wait for the `build` and `firmware` checks, and the owner merges.
- Every push builds a signed APK and a release. Branches make pre-releases; main makes "Latest".
- Commit as the GitHub account **SanjayG-Data** with its GitHub noreply e-mail address, never a
  work account or e-mail. Don't name the owner's employer anywhere in this public repo.
- No INTERNET permission, ever. Camera and microphone data stay in memory. Everything stays on
  the phone.
- The owner's design preference: **let the AI decide behaviour** (prompt, plus notes such as
  `[remember: …]`), and use app code only to check and act where exactness, safety or privacy
  matter.
- Explain things to the owner in plain English, tap by tap; the owner is not a developer.
- Unit tests: CI runs `gradle :app:testDebugUnitTest`. Pure-logic tests can also run locally with
  kotlinc and JUnit (see the CI workflow for the full set).
- **The app signing key is not in this repo and must never be.** CI signs with GitHub secrets.
  Keep the owner's offline copy of the key safe (back it up when changing computers).

## Resuming on a new computer

1. Install Git, the GitHub CLI (`gh`) and Claude Code.
2. Run `gh auth login` and log in as **SanjayG-Data**.
3. Run `gh repo clone SanjayG-Data/xolo`, then `cd xolo`.
4. Start Claude Code in that folder and say: *"Read docs/NEXT_STEPS.md and continue from where we
   left off."*
