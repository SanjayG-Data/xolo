# 24-hour soak test

Run this after every bigger change. It checks that Xolo can stay on a desk all day.

## Before you start

1. Phone charged to 80 % and plugged in, *Protect battery* on.
2. Xolo set up (brain, ears and voice installed), *Keep listening and watching when the
   screen is off* on, notifications allowed.
3. Debug panel → **Debug log** → *Verbose log* **off** (so nothing you say is written down).
4. Write down the time, the battery temperature and the app's RAM (debug panel → top numbers).

## During the day (tick each one)

- [ ] Morning: Xolo greets you when you sit down.
- [ ] Say the wake phrase from across the desk: it answers.
- [ ] Turn the screen off (power button). Say the wake phrase: it still answers.
- [ ] Open another app for 10 minutes, then say the wake phrase: it still answers.
- [ ] Set a 2-minute timer, turn the screen off: it rings, the notification shows **Stop**, and Stop works.
- [ ] Set an alarm for 1 hour later, close Xolo from the recent-apps list: it still rings.
- [ ] Set a reminder, restart the phone, open Xolo: the reminder still rings on time.
- [ ] Leave the desk for 30 minutes: it gets bored, then sleepy, then sleeps.
- [ ] Come back: it wakes up and says hello.
- [ ] Play a game, ask the time, ask "tell me about my week".
- [ ] At night: it sleeps and the screen goes nearly black.

## Heat (only if the phone gets warm on its own; don't heat it on purpose)

- [ ] Debug panel → Phone shows *Heat: warm* or *hot* when the phone is warm.
- [ ] Hot: sweaty face, *"I'm too hot to think"*, then *"Ahh, much better!"* when it cools.

## After 24 hours

- [ ] Xolo is still running (no crash dialog on opening).
- [ ] App RAM is about the same as in the morning (not growing all the time).
- [ ] Battery temperature stayed under about 40 °C most of the time.
- [ ] Share the debug log (debug panel → **Share debug log**) and look for lines with `E/`.

Write down anything odd with the time it happened, so it can be found in the log.
