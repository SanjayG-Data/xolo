# Xolo's robot body (optional)

A small pan-tilt stand that holds the phone and turns it to look at you, nods when Xolo is
happy, droops when it's sad and lowers its head when it sleeps. It talks to the app over
Bluetooth Low Energy. No Wi-Fi, no internet.

## Parts

| Part | Notes |
|---|---|
| ESP32-S3 board with a USB-C port, e.g. ESP32-S3-DevKitC-1 | Any ESP32-S3 board with native USB works |
| Pan-tilt bracket for two SG90 / MG90S servos | Pick one that can carry a phone (about 170 g for a Galaxy S23); **MG90S** (metal gears) is stronger |
| 2 × MG90S (or SG90) servos | 180° hobby servos, 3-wire |
| 5 V power supply, at least 2 A, with a barrel jack or terminal adapter | **Only for the servos** |
| A phone holder that screws onto the bracket | |
| Jumper wires (female–female) | |
| USB-C cable | For flashing, and to power the ESP32 |

## Wiring

```
5 V supply (+) ───────┬──────────── red wire, PAN servo
                      └──────────── red wire, TILT servo

5 V supply (–) ───────┬──────────── brown wire, PAN servo
                      ├──────────── brown wire, TILT servo
                      └──────────── GND pin on the ESP32   (shared ground: needed!)

ESP32 GPIO 4  ───────────────────── orange wire, PAN servo   (left–right)
ESP32 GPIO 5  ───────────────────── orange wire, TILT servo  (up–down)

ESP32 USB-C   ───────────────────── phone charger or computer (powers the ESP32 only)
```

- **Never power the servos from the ESP32's 5 V or 3.3 V pin.** Two servos with a phone on
  top pull more current than the board can give, and the board resets or gets damaged.
- The ground of the servo supply and the ESP32 **must** be connected, or the servos twitch.
- Wire colours: brown/black = ground, red = +5 V, orange/yellow = signal.

## Flashing the firmware (from Chrome, no software to install)

1. On the computer, go to the repository's **Releases** page and download the file
   `xolo-body-<version>.bin` from the newest release.
2. Plug the ESP32 into the computer with the USB-C cable. (On boards with two USB ports,
   use the one marked **USB**, not **UART**.)
3. Open **Chrome** or **Edge** and go to **https://espressif.github.io/esptool-js/**
   (Espressif's official web flasher).
4. Leave the baud rate as it is, click **Connect**, pick the port that appears
   (for example "USB JTAG/serial debug unit") and click **Connect** in the pop-up.
   - If no port appears: hold the **BOOT** button on the board, press and release **RESET**,
     then let go of **BOOT**, and try again.
5. In the flash table, set **Flash Address** to `0x0` and choose the `.bin` file.
6. Click **Program** and wait until it says it is done (about a minute).
7. Press **RESET** on the board. The servos move to "straight ahead".

## Connecting the app

1. Power the servos and the ESP32.
2. In Xolo, open the debug panel (triple-tap the top-left corner) → **Robot body**.
3. Tap **Allow Nearby devices**, then **Allow**.
4. Tap **Find and connect**. The status says **connected** within a few seconds.
5. Try **Nod**, **Shake** and **Happy**. From now on Xolo reconnects by itself when the body
   is switched on.

## If something is wrong

| Problem | Fix |
|---|---|
| The head turns **away** from you | Change `PAN_DIR` to `-1` near the top of `firmware/xolo_body/xolo_body.ino` and rebuild, or turn the pan servo horn round |
| "Look down" looks up | Change `TILT_DIR` to `-1` |
| The head hits the stand | Make `PAN_MIN`/`PAN_MAX` or `TILT_MIN`/`TILT_MAX` narrower |
| Servos twitch or buzz | Check the shared ground; use a stronger 5 V supply |
| "no body found" | Is the ESP32 powered? Keep it within a few metres; switch Bluetooth on |
| The ESP32 restarts when the servos move | The servos are powered from the board: use the separate 5 V supply |

## How it works

- The app sends short text commands over BLE (see the top of `xolo_body.ino`):
  where your face is on the screen (`L<x>,<y>`, at most 10 times a second), emotions
  (`Ehappy`), nod (`N`), shake (`S`), sleep (`Z`) and wake (`W`).
- The firmware nudges the head toward your face a little at a time (as the head turns, your
  face moves to the middle of the picture), and adds gesture movements on top.
- Movement is smoothed (eased, at most about 150° a second). The pan servo is switched off
  when nothing moves for 1.5 s, so it doesn't buzz or get warm. The tilt servo stays on,
  because it holds the phone's weight.
- While the body is connected, the app ignores "picked up" and "shaken" from the phone's
  motion sensor (the body's own moves would trigger them).
- The body has no Bluetooth pairing code: a phone nearby running a BLE tool could move it,
  but only within the angle limits.
- If it loses you for 30 s, it slowly looks straight ahead again.
- Built with arduino-esp32 3.3.13 and the ESP32Servo 3.2.1 library; CI compiles it with
  arduino-cli 1.6.0 and attaches the single merged `.bin` (flash at address 0) to each release.
