# Changelog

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
