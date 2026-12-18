# Phone test checklist (phases 4 leftovers, 5, 6 and 7)

Install the newest **phase-7** APK from the Releases page (it contains everything below).
Tick each line. If something fails, write down the time, then debug panel → **Share debug log**.

Debug panel = triple-tap the top-left corner of the screen.

## A. First start (Phase 6)
- [ ] After updating, the **setup page** opens.
- [ ] Type the pet's name and your name, pick a wake phrase, tap **Allow** for microphone,
      camera and notifications.
- [ ] The phone check says *Gemma 4 E2B is the best fit* (Galaxy S23).
- [ ] Tap **Done**: the face appears. Say *"Hi"* to it: it uses **your name**.
- [ ] Debug panel → Phone → **About and licenses…** shows the version and the license list.

## B. Senses left over from Phase 4
- [ ] Put the phone **face down**: Xolo falls asleep. Pick it up: it wakes.
- [ ] **Cover** the top of the screen with your hand for a few seconds: it naps.
- [ ] Turn the room light off: it gets sleepy and sleeps.

## C. Memory (Phase 5)
- [ ] *"Remember that my sister's birthday is on 3 May"*. Then *"When is my sister's birthday?"*
- [ ] Debug panel → **Memory…** shows the fact, the arrive/leave log and a one-line chat
      summary (it appears about 5 minutes after a chat).
- [ ] Privacy switch on: *"remember that I like tea"* → it says it can't save it.
- [ ] **Back up…** to a file, **Forget everything**, then **Restore…** that file: the facts are back.

## D. Skills (Phase 5b)
- [ ] *"Set a timer for 1 minute"* → it rings after a minute. Tap the face to stop it.
- [ ] *"Set an alarm for* (2 minutes from now)*"* → it rings at that time.
- [ ] *"Remind me to drink water in 2 minutes"* → it rings and says *drink water*.
- [ ] Set two timers, then *"cancel the timer"* → it asks which one. Answer *"the first one"*,
      *"both"* or *"never mind"*.
- [ ] While an alarm rings, say *"snooze"* → it stops and rings again 9 minutes later.
- [ ] *"Set a timer for 5"* → a 5-minute timer. *"How long until my timer?"* → it tells you.
- [ ] *"Remember that I like mangoes"* → Memory screen shows *(your name) likes mangoes*.
      Say it again: it is not added twice.
- [ ] *"What timers do I have?"*
- [ ] *"Start the stopwatch"* … *"stop the stopwatch"*.
- [ ] *"Let's play rock paper scissors"*, *"let's play 20 questions"*, *"guess the number"*.
- [ ] *"Go to sleep"* → it sleeps. *"How are you?"* → it answers with the phone's state.

## E. Routine (Phase 5c), needs a few days of use
- [ ] After 3+ days: Memory screen shows *Your routine* with your usual start time.
- [ ] Next morning: Memory screen → **Diary** has an entry for yesterday.
- [ ] *"Tell me about my week"*.
- [ ] After 90 minutes at the desk: a stretch nudge.
- [ ] Memory → **Import notes…** a small text file, then ask something that is in it.

## F. Background and alarms (Phase 6)
- [ ] A quiet notification *"Xolo is awake"* shows while Xolo runs.
- [ ] Press the power button (screen off), say the wake phrase: it answers.
- [ ] Open another app for a few minutes, say the wake phrase: it answers.
- [ ] Set a 2-minute timer, turn the screen off: it rings, the screen shows Xolo, and the
      notification's **Stop** button stops it.
- [ ] Set a 5-minute timer, swipe Xolo away in the recent-apps list: it still rings.
- [ ] Set a reminder 10 minutes ahead, restart the phone, wait: it still rings (open Xolo
      after the restart so it can listen again).
- [ ] Lock the phone, let a timer ring: Xolo shows over the lock screen and rings for up to
      about 10 minutes if nobody stops it.
- [ ] Refuse the microphone permission twice: Xolo opens its settings page with a short note.
- [ ] Debug panel → Phone shows *Heat: cool* and *Background: running*.
- [ ] (Optional) **Use Xolo as the home screen**, pick Xolo in the list, press the Home button:
      Xolo appears. Switch it off again afterwards if you prefer.

## G. Robot body (Phase 7), only if you build it
- [ ] Flash the `xolo-body-….bin` file (see docs/BODY.md): the servos move to straight ahead.
- [ ] Debug panel → Robot body → **Allow Nearby devices** → **Find and connect** → *connected*.
- [ ] **Nod**, **Shake**, **Happy** buttons move the head.
- [ ] Move left and right in front of the phone: the head follows you.
- [ ] Switch the body off and on again: the app reconnects by itself.

## G2. Fixes from the 17 December test
- [ ] Setup… with the name box empty shows the hint; type your name: Xolo uses it.
- [ ] *"My favourite colour is orange"* (no "remember that"). Memory screen shows the fact.
- [ ] *"What's my favourite colour?"* later, in a new chat: it knows.
- [ ] Privacy switch on, *"my favourite food is pizza"*: nothing is saved and it doesn't promise.
- [ ] *"Can we play a game?"*, then *"yes"* / *"rock paper scissors"* to its offer: the game starts.
- [ ] *"Count from 1 to 100"*: it counts in the same reply. Tap the face to stop it.
- [ ] *"Which day is it today?"*: it tells the day.
- [ ] While an alarm rings, say just *"stop"* (no wake phrase): it stops. Next one: *"snooze"*.
- [ ] *"What colour are my glasses?"* / *"How many fingers am I holding up?"*: it says it will
      look, then answers from one photo. Debug log shows "photo for the AI … (memory only)".
- [ ] Privacy switch on, ask the same: it says it can't look right now.
- [ ] Cover the top of the screen until it naps, uncover, then talk to it: camera comes back on.
- [ ] *"Can you help me learn SQL?"* … keep saying *"and then"* for 10+ turns: it keeps teaching.
- [ ] *"Do you have an AI inside you?"*: it says yes, a small AI model in the phone.
- [ ] *"Explain gravity to a five-year-old"*: a real, simple explanation.
- [ ] Debug panel → Share debug log, and check there's no "conversation summary dropped" spam.

## H. A full day
- [ ] Run the 24-hour test in [SOAK_TEST.md](SOAK_TEST.md).
