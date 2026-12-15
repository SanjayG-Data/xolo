// Xolo body: an ESP32-S3 that turns a pan-tilt stand with two hobby servos (SG90 / MG90S),
// controlled by the Xolo app over Bluetooth Low Energy. No Wi-Fi, no internet.
//
// Built for: arduino-esp32 core 3.3.13, library ESP32Servo 3.2.1 (see docs/BODY.md).
//
// Commands (short text written to the command characteristic, one per write):
//   L<x>,<y>   where the face is on the phone screen, -100..100 each (x: left..right, y: top..bottom)
//   E<emotion> happy, excited, sad, sleepy, surprised, curious, annoyed, love, dizzy,
//              overheated, thinking, neutral
//   N  nod     S  shake     C  look straight ahead     Z  go to sleep (head down)     W  wake up

#include <BLEDevice.h>
#include <BLEServer.h>
#include <BLEUtils.h>
#include <ESP32Servo.h>

// ---------- Settings you may change ----------
const int PAN_PIN = 4;    // left-right servo signal wire (orange/yellow)
const int TILT_PIN = 5;   // up-down servo signal wire
// If the head turns AWAY from you, change PAN_DIR to -1. If "look down" looks up, change TILT_DIR to -1.
const int PAN_DIR = 1;
const int TILT_DIR = 1;
// Safe angle limits (degrees). 90 = straight ahead. Keep them inside what your stand can do.
const float PAN_MIN = 30, PAN_MAX = 150;
const float TILT_MIN = 60, TILT_MAX = 120;
const float PAN_CENTER = 90, TILT_CENTER = 90;
// ---------------------------------------------

#define SERVICE_UUID "556e86db-3158-4d75-baf5-40c73388caa8"
#define COMMAND_UUID "bf94f6d7-4285-4ebf-bef8-e53812fa04b3"
#define INFO_UUID    "3b2e3653-0026-4ee0-b7b2-613ac24c9c17"
#define FIRMWARE_INFO "xolo-body 1.0"

const int TICK_MS = 20;                  // 50 updates per second
const unsigned long LOOK_LOST_MS = 30000; // no face for this long: drift back to straight ahead
const unsigned long DETACH_AFTER_MS = 1500; // the pan servo rests (no buzzing) when nothing moves

Servo panServo, tiltServo;
QueueHandle_t commands;                  // BLE callbacks run in another task: pass text through a queue
const int CMD_LEN = 24;
volatile bool connected = false;

// Where the head points: base pose (from looking at you) + an offset from a gesture.
float basePan = PAN_CENTER, baseTilt = TILT_CENTER;
float curPan = PAN_CENTER, curTilt = TILT_CENTER;
bool sleeping = false;
unsigned long lastLookAt = 0, lastMoveAt = 0;
bool attached = false;

// A gesture is a list of steps: offset (pan, tilt) reached over `ms`, then the next step.
struct Step { float pan; float tilt; int ms; };
const int MAX_STEPS = 12;
Step gesture[MAX_STEPS];
int gestureLen = 0, gestureIndex = 0;
unsigned long stepStartedAt = 0;
float stepFromPan = 0, stepFromTilt = 0, offPan = 0, offTilt = 0;

float clampf(float v, float lo, float hi) { return v < lo ? lo : (v > hi ? hi : v); }

void startGesture(const Step *steps, int n) {
  if (n > MAX_STEPS) n = MAX_STEPS;
  for (int i = 0; i < n; i++) gesture[i] = steps[i];
  gestureLen = n;
  gestureIndex = 0;
  stepStartedAt = millis();
  stepFromPan = offPan;
  stepFromTilt = offTilt;
}

// Tilt: positive = look down. Pan: positive = turn to the robot's right.
void doEmotion(const String &e) {
  if (e == "happy")      { Step s[] = {{0, 8, 220}, {0, 0, 220}, {0, 8, 220}, {0, 0, 260}}; startGesture(s, 4); }
  else if (e == "excited")  { Step s[] = {{0, 10, 160}, {0, -4, 160}, {0, 10, 160}, {0, -4, 160}, {0, 10, 160}, {0, 0, 200}}; startGesture(s, 6); }
  else if (e == "sad")      { Step s[] = {{0, 20, 900}, {0, 20, 2500}, {0, 0, 1200}}; startGesture(s, 3); }
  else if (e == "sleepy")   { Step s[] = {{0, 15, 1500}, {0, 15, 2000}, {0, 0, 1500}}; startGesture(s, 3); }
  else if (e == "surprised"){ Step s[] = {{0, -15, 200}, {0, -15, 900}, {0, 0, 600}}; startGesture(s, 3); }
  else if (e == "curious")  { Step s[] = {{10, -8, 500}, {10, -8, 1500}, {0, 0, 600}}; startGesture(s, 3); }
  else if (e == "annoyed")  { Step s[] = {{-10, 0, 150}, {10, 0, 200}, {-10, 0, 200}, {10, 0, 200}, {0, 0, 150}}; startGesture(s, 5); }
  else if (e == "love")     { Step s[] = {{-8, 4, 600}, {8, 4, 900}, {-8, 4, 900}, {0, 0, 600}}; startGesture(s, 4); }
  else if (e == "dizzy")    { Step s[] = {{15, 8, 300}, {-15, -8, 400}, {15, -8, 400}, {-15, 8, 400}, {0, 0, 400}}; startGesture(s, 5); }
  else if (e == "overheated") { Step s[] = {{0, 15, 1000}, {0, 15, 3000}, {0, 0, 1000}}; startGesture(s, 3); }
  else if (e == "thinking") { Step s[] = {{6, -6, 500}, {6, -6, 1500}, {0, 0, 500}}; startGesture(s, 3); }
  // "neutral" and anything unknown: no gesture
}

void handle(const String &cmd) {
  if (cmd.length() == 0) return;
  char c = cmd.charAt(0);
  if (c == 'L') {
    int comma = cmd.indexOf(',');
    if (comma < 0 || sleeping) return;
    float x = clampf(cmd.substring(1, comma).toInt(), -100, 100) / 100.0f;
    float y = clampf(cmd.substring(comma + 1).toInt(), -100, 100) / 100.0f;
    // Closed loop: nudge the head toward the face; as it turns, the face moves to the middle of the picture.
    // You on the left of the screen (x < 0) = on the robot's right (bigger pan angle), so pan moves opposite to x.
    if (fabsf(x) > 0.1f) basePan = clampf(basePan - x * 4.0f, PAN_MIN, PAN_MAX);
    if (fabsf(y) > 0.1f) baseTilt = clampf(baseTilt + y * 3.0f, TILT_MIN, TILT_MAX);
    lastLookAt = millis();
  } else if (c == 'E') {
    if (!sleeping) doEmotion(cmd.substring(1));
  } else if (c == 'N') {
    Step s[] = {{0, 12, 200}, {0, -4, 200}, {0, 12, 200}, {0, 0, 250}}; startGesture(s, 4);
  } else if (c == 'S') {
    Step s[] = {{-15, 0, 200}, {15, 0, 250}, {-15, 0, 250}, {15, 0, 250}, {0, 0, 200}}; startGesture(s, 5);
  } else if (c == 'C') {
    basePan = PAN_CENTER; baseTilt = TILT_CENTER;
  } else if (c == 'Z') {
    sleeping = true; gestureLen = 0; offPan = offTilt = 0;
    basePan = PAN_CENTER; baseTilt = clampf(TILT_CENTER + 15, TILT_MIN, TILT_MAX);
  } else if (c == 'W') {
    sleeping = false; basePan = PAN_CENTER; baseTilt = TILT_CENTER;
  }
}

class ServerCallbacks : public BLEServerCallbacks {
  void onConnect(BLEServer *server) override { connected = true; }
  void onDisconnect(BLEServer *server) override {
    connected = false;
    BLEDevice::startAdvertising(); // let the phone find it again
  }
};

class CommandCallbacks : public BLECharacteristicCallbacks {
  void onWrite(BLECharacteristic *ch) override {
    String v = ch->getValue();
    char buf[CMD_LEN] = {0};
    v.toCharArray(buf, CMD_LEN);
    xQueueSend(commands, buf, 0); // drop it if the queue is full (the next look comes soon)
  }
};

// Everything above thinks "bigger pan angle = robot turns right, bigger tilt angle = looks down"; PAN_DIR / TILT_DIR
// flip that here for a servo that is mounted the other way round.
void writeServos() {
  panServo.write((int)lroundf(PAN_CENTER + PAN_DIR * (curPan - PAN_CENTER)));
  tiltServo.write((int)lroundf(TILT_CENTER + TILT_DIR * (curTilt - TILT_CENTER)));
}

void moveServos() {
  float wantPan = clampf(basePan + offPan, PAN_MIN, PAN_MAX);
  float wantTilt = clampf(baseTilt + offTilt, TILT_MIN, TILT_MAX);
  // Smooth: move a part of the way each tick, but never faster than about 150 degrees a second.
  float dp = clampf((wantPan - curPan) * 0.25f, -3.0f, 3.0f);
  float dt = clampf((wantTilt - curTilt) * 0.25f, -3.0f, 3.0f);
  bool moving = fabsf(wantPan - curPan) > 0.4f || fabsf(wantTilt - curTilt) > 0.4f;
  if (moving) {
    curPan += dp; curTilt += dt;
    lastMoveAt = millis();
    if (!attached) {
      panServo.attach(PAN_PIN, 500, 2400);
      attached = true;
    }
    writeServos();
  } else if (attached && millis() - lastMoveAt > DETACH_AFTER_MS) {
    // The pan servo rests (no buzzing, no heat). The tilt servo stays on: it carries the phone,
    // which would otherwise slowly push the head down.
    panServo.detach();
    attached = false;
  }
}

void updateGesture() {
  if (gestureLen == 0) return;
  Step &s = gesture[gestureIndex];
  unsigned long t = millis() - stepStartedAt;
  float k = s.ms <= 0 ? 1.0f : clampf((float)t / s.ms, 0, 1);
  k = k * k * (3 - 2 * k); // ease in and out
  offPan = stepFromPan + (s.pan - stepFromPan) * k;
  offTilt = stepFromTilt + (s.tilt - stepFromTilt) * k;
  if (t >= (unsigned long)s.ms) {
    stepFromPan = s.pan; stepFromTilt = s.tilt;
    stepStartedAt = millis();
    if (++gestureIndex >= gestureLen) { gestureLen = 0; offPan = s.pan; offTilt = s.tilt; }
  }
}

void setup() {
  Serial.begin(115200);
  commands = xQueueCreate(8, CMD_LEN);
  ESP32PWM::allocateTimer(0);
  ESP32PWM::allocateTimer(1);
  panServo.setPeriodHertz(50);
  tiltServo.setPeriodHertz(50);
  // Start straight ahead.
  panServo.attach(PAN_PIN, 500, 2400);
  tiltServo.attach(TILT_PIN, 500, 2400);
  attached = true;
  panServo.write((int)PAN_CENTER);
  tiltServo.write((int)TILT_CENTER);
  lastMoveAt = millis();

  BLEDevice::init("Xolo Body");
  BLEServer *server = BLEDevice::createServer();
  server->setCallbacks(new ServerCallbacks());
  BLEService *service = server->createService(SERVICE_UUID);
  BLECharacteristic *command = service->createCharacteristic(
      COMMAND_UUID, BLECharacteristic::PROPERTY_WRITE | BLECharacteristic::PROPERTY_WRITE_NR);
  command->setCallbacks(new CommandCallbacks());
  BLECharacteristic *info = service->createCharacteristic(INFO_UUID, BLECharacteristic::PROPERTY_READ);
  info->setValue(FIRMWARE_INFO);
  service->start();
  BLEAdvertising *adv = BLEDevice::getAdvertising();
  adv->addServiceUUID(SERVICE_UUID);
  adv->setScanResponse(true);
  BLEDevice::startAdvertising();
  Serial.println(FIRMWARE_INFO " ready, waiting for the Xolo app");
}

void loop() {
  char buf[CMD_LEN];
  while (xQueueReceive(commands, buf, 0) == pdTRUE) {
    buf[CMD_LEN - 1] = 0;
    handle(String(buf));
  }
  // Lost you for a while (or the phone went away): slowly look straight ahead again.
  if (!sleeping && millis() - lastLookAt > LOOK_LOST_MS) {
    basePan += (PAN_CENTER - basePan) * 0.01f;
    baseTilt += (TILT_CENTER - baseTilt) * 0.01f;
  }
  updateGesture();
  moveServos();
  delay(TICK_MS);
}
