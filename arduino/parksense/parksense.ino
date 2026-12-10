// ParkSense - Arduino side. Author: Abdulmalik Agha, 2026.
// Measures distance with the HC-SR04, drives the traffic light + buzzer and talks to the
// Java app over serial. Protocol: docs/protocol.md (115200 baud, one KEY:VALUE per line).
// No delay() in loop(): every task runs on its own millis() timer.

// pins
const uint8_t PIN_TRIG   = 9;
const uint8_t PIN_ECHO   = 10;
const uint8_t PIN_GREEN  = 5;
const uint8_t PIN_YELLOW = 6;
const uint8_t PIN_RED    = 7;
const uint8_t PIN_BUZZER = 8;

// timing
const unsigned long MEASURE_INTERVAL_MS = 100;
const unsigned long REPORT_INTERVAL_MS  = 200;    // 5 Hz
const unsigned long ECHO_TIMEOUT_US     = 25000;  // ~4.3 m, keeps pulseIn() from blocking
const unsigned long HOST_TIMEOUT_MS     = 10000;  // MANUAL falls back to AUTO
const uint16_t      BUZZER_FREQ_HZ      = 2000;
const unsigned long BEEP_ON_MS          = 60;

// limits for thresholds (cm)
const int MIN_DANGER_CM = 5;
const int MAX_WARN_CM   = 300;
const int MIN_GAP_CM    = 5;      // WARN must be at least DANGER + 5
const int NO_READING    = -1;

// state
enum Mode   { MODE_AUTO, MODE_MANUAL };
enum Light  { LIGHT_OFF, LIGHT_GREEN, LIGHT_YELLOW, LIGHT_RED };
enum Zone   { ZONE_NONE, ZONE_SAFE, ZONE_CAUTION, ZONE_DANGER };

Mode  mode        = MODE_AUTO;
Light light       = LIGHT_OFF;
Zone  zone        = ZONE_NONE;
bool  buzzerOn    = false;
bool  muted       = false;
bool  beepHigh    = false;   // true while the continuous DANGER tone is playing
int   warnCm      = 50;
int   dangerCm    = 20;
int   distanceCm  = NO_READING;

// last 3 raw readings, used as a ring buffer
int   samples[3]  = { NO_READING, NO_READING, NO_READING };
uint8_t sampleIdx = 0;

unsigned long lastMeasureMs = 0;
unsigned long lastReportMs  = 0;
unsigned long lastBeepMs    = 0;
unsigned long lastHostMs    = 0;     // last time the PC sent anything

// incoming command is collected here until '\n'
char    lineBuf[32];
uint8_t lineLen      = 0;
bool    lineOverflow = false;

// names used in messages
const char *lightName(Light l) {
  switch (l) {
    case LIGHT_GREEN:  return "GREEN";
    case LIGHT_YELLOW: return "YELLOW";
    case LIGHT_RED:    return "RED";
    default:           return "OFF";
  }
}

const char *zoneName(Zone z) {
  switch (z) {
    case ZONE_SAFE:    return "SAFE";
    case ZONE_CAUTION: return "CAUTION";
    case ZONE_DANGER:  return "DANGER";
    default:           return "NONE";
  }
}

// outgoing messages
void send(const char *key, const char *value) {
  Serial.print(key);
  Serial.print(':');
  Serial.println(value);
}

void sendInt(const char *key, long value) {
  Serial.print(key);
  Serial.print(':');
  Serial.println(value);
}

// full snapshot - sent at boot and as the answer to GET_STATE
void reportState() {
  send("MODE", mode == MODE_AUTO ? "AUTO" : "MANUAL");
  send("LIGHT", lightName(light));
  send("BUZZER", buzzerOn ? "ON" : "OFF");
  send("MUTE", muted ? "ON" : "OFF");
  sendInt("WARN", warnCm);
  sendInt("DANGER", dangerCm);
  send("ZONE", zoneName(zone));
}

// outputs - only send a message when the value really changes
void setLight(Light l) {
  digitalWrite(PIN_GREEN,  l == LIGHT_GREEN);
  digitalWrite(PIN_YELLOW, l == LIGHT_YELLOW);
  digitalWrite(PIN_RED,    l == LIGHT_RED);
  if (l != light) {
    light = l;
    send("LIGHT", lightName(light));
  }
}

void setBuzzer(bool on) {
  if (!on) {
    noTone(PIN_BUZZER);
    beepHigh = false;
  }
  if (on != buzzerOn) {
    buzzerOn = on;
    lastBeepMs = 0;   // first beep right away
    send("BUZZER", buzzerOn ? "ON" : "OFF");
  }
}

// closer -> faster beeps, 0 = continuous tone
unsigned long beepPeriodMs() {
  if (mode == MODE_MANUAL) return 400;
  if (zone == ZONE_DANGER) return 0;
  long d = constrain(distanceCm, dangerCm, warnCm);
  return map(d, dangerCm, warnCm, 150, 700);
}

// called every loop(): plays short beeps at beepPeriodMs()
void updateBuzzer(unsigned long now) {
  if (!buzzerOn) return;
  unsigned long period = beepPeriodMs();
  if (period == 0) {
    if (!beepHigh) { tone(PIN_BUZZER, BUZZER_FREQ_HZ); beepHigh = true; }
    return;
  }
  if (lastBeepMs == 0 || now - lastBeepMs >= period) {
    lastBeepMs = now;
    tone(PIN_BUZZER, BUZZER_FREQ_HZ, BEEP_ON_MS);
    beepHigh = false;
  }
}

// sensor
// 10 us pulse on TRIG starts a ping, ECHO stays HIGH as long as the sound travels
int readDistanceCm() {
  digitalWrite(PIN_TRIG, LOW);
  delayMicroseconds(2);
  digitalWrite(PIN_TRIG, HIGH);
  delayMicroseconds(10);
  digitalWrite(PIN_TRIG, LOW);
  unsigned long us = pulseIn(PIN_ECHO, HIGH, ECHO_TIMEOUT_US);
  if (us == 0) return NO_READING;
  int cm = (int)(us / 58UL);                    // 58 us per cm there and back
  if (cm < 2 || cm > 400) return NO_READING;
  return cm;
}

// median of 3 kills single-sample spikes
int medianOf3(int a, int b, int c) {
  if (a > b) { int t = a; a = b; b = t; }
  if (b > c) { int t = b; b = c; c = t; }
  if (a > b) { int t = a; a = b; b = t; }
  return b;
}

// filter whatever valid samples we have (sensor can miss a ping)
int filteredDistance() {
  int valid[3];
  uint8_t n = 0;
  for (uint8_t i = 0; i < 3; i++) {
    if (samples[i] != NO_READING) valid[n++] = samples[i];
  }
  if (n == 0) return NO_READING;
  if (n == 1) return valid[0];
  if (n == 2) return (valid[0] + valid[1]) / 2;
  return medianOf3(valid[0], valid[1], valid[2]);
}

Zone zoneFor(int cm) {
  if (cm == NO_READING) return ZONE_NONE;
  if (cm < dangerCm)    return ZONE_DANGER;
  if (cm < warnCm)      return ZONE_CAUTION;
  return ZONE_SAFE;
}

// AUTO mode: the zone decides the light and the buzzer
void applyAuto() {
  switch (zone) {
    case ZONE_SAFE:    setLight(LIGHT_GREEN);  setBuzzer(false);  break;
    case ZONE_CAUTION: setLight(LIGHT_YELLOW); setBuzzer(!muted); break;
    case ZONE_DANGER:  setLight(LIGHT_RED);    setBuzzer(!muted); break;
    default:           setLight(LIGHT_OFF);    setBuzzer(false);  break;
  }
}

// one sensor sample -> new filtered distance -> zone
void measure() {
  samples[sampleIdx] = readDistanceCm();
  sampleIdx = (sampleIdx + 1) % 3;
  distanceCm = filteredDistance();

  Zone z = zoneFor(distanceCm);
  if (z != zone) {
    zone = z;
    send("ZONE", zoneName(zone));
  }
  if (mode == MODE_AUTO) applyAuto();
}

void reportDistance() {
  if (distanceCm == NO_READING) send("DIST", "NONE");
  else sendInt("DIST", distanceCm);
}

// incoming commands
void setMode(Mode m) {
  if (m == mode) return;
  mode = m;
  send("MODE", mode == MODE_AUTO ? "AUTO" : "MANUAL");
  if (mode == MODE_AUTO) applyAuto();
  else setBuzzer(false);
}

// digits only; capped so a long number can't overflow
bool parseInt(const char *s, int &out) {
  if (*s == '\0') return false;
  long v = 0;
  for (const char *p = s; *p; p++) {
    if (*p < '0' || *p > '9') return false;
    v = v * 10 + (*p - '0');
    if (v > 10000) return false;
  }
  out = (int)v;
  return true;
}

void ack(const char *cmd) { send("ACK", cmd); }
void err(const char *why) { send("ERR", why); }

// every command is answered with ACK:<cmd> or ERR:<reason>
void handleCommand(char *line) {
  lastHostMs = millis();

  // split "KEY:VALUE" in place, value is "" if there is no ':'
  char *value = strchr(line, ':');
  if (value) *value++ = '\0';
  else value = line + strlen(line);
  const char *cmd = line;

  if (strcmp(cmd, "PING") == 0) {
    sendInt("PONG", (long)(millis() & 0x7FFFFFFF));   // keep it positive
    return;
  }
  if (strcmp(cmd, "GET_STATE") == 0) {
    ack(cmd);
    reportState();
    reportDistance();
    return;
  }
  if (strcmp(cmd, "SET_MODE") == 0) {
    if      (strcmp(value, "AUTO") == 0)   setMode(MODE_AUTO);
    else if (strcmp(value, "MANUAL") == 0) setMode(MODE_MANUAL);
    else { err("BAD_VALUE"); return; }
    ack(cmd);
    return;
  }
  if (strcmp(cmd, "SET_LIGHT") == 0) {
    if (mode != MODE_MANUAL) { err("NOT_MANUAL"); return; }
    if      (strcmp(value, "GREEN") == 0)  setLight(LIGHT_GREEN);
    else if (strcmp(value, "YELLOW") == 0) setLight(LIGHT_YELLOW);
    else if (strcmp(value, "RED") == 0)    setLight(LIGHT_RED);
    else if (strcmp(value, "OFF") == 0)    setLight(LIGHT_OFF);
    else { err("BAD_VALUE"); return; }
    ack(cmd);
    return;
  }
  if (strcmp(cmd, "SET_BUZZER") == 0) {
    if (mode != MODE_MANUAL) { err("NOT_MANUAL"); return; }
    if      (strcmp(value, "ON") == 0)  setBuzzer(true);
    else if (strcmp(value, "OFF") == 0) setBuzzer(false);
    else { err("BAD_VALUE"); return; }
    ack(cmd);
    return;
  }
  if (strcmp(cmd, "SET_MUTE") == 0) {
    if      (strcmp(value, "ON") == 0)  muted = true;
    else if (strcmp(value, "OFF") == 0) muted = false;
    else { err("BAD_VALUE"); return; }
    send("MUTE", muted ? "ON" : "OFF");
    if (mode == MODE_AUTO) applyAuto();
    ack(cmd);
    return;
  }
  if (strcmp(cmd, "SET_WARN") == 0 || strcmp(cmd, "SET_DANGER") == 0) {
    int v;
    if (!parseInt(value, v)) { err("BAD_VALUE"); return; }
    bool isWarn = cmd[4] == 'W';   // "SET_W..." vs "SET_D..."
    int newWarn   = isWarn ? v : warnCm;
    int newDanger = isWarn ? dangerCm : v;
    if (newDanger < MIN_DANGER_CM || newWarn > MAX_WARN_CM ||
        newWarn < newDanger + MIN_GAP_CM) {
      err("OUT_OF_RANGE");
      return;
    }
    warnCm = newWarn;
    dangerCm = newDanger;
    if (isWarn) sendInt("WARN", warnCm);
    else        sendInt("DANGER", dangerCm);
    zone = ZONE_NONE;   // forces the next measure() to recheck the zone
    ack(cmd);
    return;
  }
  err("UNKNOWN_CMD");
}

// collects bytes into lineBuf, runs handleCommand() on each full line
void readSerial() {
  while (Serial.available() > 0) {
    char c = (char)Serial.read();
    if (c == '\n') {
      if (lineOverflow) {
        err("TOO_LONG");
      } else if (lineLen > 0) {
        lineBuf[lineLen] = '\0';
        handleCommand(lineBuf);
      }
      lineLen = 0;
      lineOverflow = false;
      continue;
    }
    // ascii only - drops \r and the junk bytes that show up right after boot
    if (c < ' ' || c > '~') continue;
    if (lineLen < sizeof(lineBuf) - 1) lineBuf[lineLen++] = c;
    else lineOverflow = true;
  }
}

// GUI gone while in MANUAL -> go back to AUTO so the light can't get stuck
void checkHostWatchdog(unsigned long now) {
  if (mode == MODE_MANUAL && now - lastHostMs > HOST_TIMEOUT_MS) {
    send("STATUS", "HOST_TIMEOUT");
    setMode(MODE_AUTO);
  }
}

// arduino entry points
void setup() {
  pinMode(PIN_TRIG, OUTPUT);
  pinMode(PIN_ECHO, INPUT);
  pinMode(PIN_GREEN, OUTPUT);
  pinMode(PIN_YELLOW, OUTPUT);
  pinMode(PIN_RED, OUTPUT);
  pinMode(PIN_BUZZER, OUTPUT);
  digitalWrite(PIN_TRIG, LOW);

  Serial.begin(115200);

  // quick lamp test at boot (only delay() in the sketch)
  const uint8_t pins[] = { PIN_RED, PIN_YELLOW, PIN_GREEN };
  for (uint8_t i = 0; i < 3; i++) {
    digitalWrite(pins[i], HIGH);
    delay(150);
    digitalWrite(pins[i], LOW);
  }

  lastHostMs = millis();
  send("STATUS", "READY");
  reportState();
}

void loop() {
  readSerial();

  // read millis() after readSerial(), otherwise now - lastHostMs can underflow
  // and fire a false HOST_TIMEOUT
  unsigned long now = millis();

  if (now - lastMeasureMs >= MEASURE_INTERVAL_MS) {
    lastMeasureMs = now;
    measure();
  }
  if (now - lastReportMs >= REPORT_INTERVAL_MS) {
    lastReportMs = now;
    reportDistance();
  }
  updateBuzzer(now);
  checkHostWatchdog(now);
}
