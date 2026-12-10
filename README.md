# ParkSense – ultrasonic parking assistant

A Java Swing desktop GUI that talks to an Arduino Uno over USB serial. The Arduino measures the
distance to an obstacle with an HC-SR04 sensor and warns with a traffic light (green / yellow / red)
and a buzzer that beeps faster as you get closer. The GUI shows the live distance, zone and a
30-second chart, and can take manual control of the light and buzzer.

**Report (GitHub Pages):** https://AGHA317.github.io/parksense/
**Course:** Course projects 2: Java – Course Paper (Java Swing + Arduino). Author: Abdulmalik Agha, 2026.

![ParkSense GUI](docs/screenshots/gui-auto-caution.png)

## Components

All parts are from the 5-101 robotics lab inventory (Keyestudio codes, box numbers as listed there).

| Part (name in the inventory) | Code | Box | Pin(s) |
|---|---|---|---|
| UNO R3 Board | KS0001 | 0 | USB to PC |
| HC-SR04 Ultrasonic | KS0328 | 3 B | TRIG → D9, ECHO → D10 |
| Traffic Light Module | KS6008 | 1 A | G → D5, Y → D6, R → D7 |
| Passive Buzzer Alarm Module | KS0019 | 3 A | S → D8 |
| Jumper wires, USB A-B cable | – | lab stock | 5V and GND shared by all modules |

Wiring diagram: [assets/wiring-diagram.svg](assets/wiring-diagram.svg).
In Wokwi the traffic-light module is three LEDs with 220 Ω resistors ([diagram.json](arduino/parksense/diagram.json)).

## Repository structure

```
arduino/parksense/     parksense.ino (sketch), diagram.json (Wokwi circuit)
java-app/              Java Swing application (src/main/java), tests (src/test/java), build scripts
  lib/                 jSerialComm 2.11.0 (serial port library)
docs/                  GitHub Pages report (index.html), protocol.md, screenshots, images,
                       wokwi-setup.md, defense-guide.md, proposal.md
assets/                wiring diagram
```

## How to run

### 1. Arduino sketch

**Real board:** open `arduino/parksense/parksense.ino` in the Arduino IDE → *Tools › Board › Arduino Uno*
→ *Tools › Port* → **Upload**. Close the IDE's Serial Monitor before starting the Java app (only one
program can use the port).

**Simulation on wokwi.com (no board, no account):** open
<https://wokwi.com/projects/new/arduino-uno>, paste `diagram.json` and `parksense.ino` into their tabs
and press ▶. Then link it to the Java app with the bridge (next section). Step by step:
[docs/wokwi-setup.md](docs/wokwi-setup.md).

### 2. Java application (JDK 11+; tested with JDK 17)

```powershell
cd java-app
.\build.ps1 run            # Windows   (./build.sh run on macOS/Linux)
```

Then choose where the Arduino is and press **Connect**:

| Choice | Use it for |
|---|---|
| Wokwi website (wokwi.com) | the simulation in your browser: press **Connect**, then **Copy bridge code**, paste it into the Wokwi tab's console (F12) and press Enter |
| USB serial port | real Arduino – pick the COM port (e.g. `COM3`) |
| Built-in simulator | testing the GUI with no board at all; a slider plays the obstacle |

Shortcuts: `.\build.ps1 run --wokwi`, `.\build.ps1 run --sim`, `.\build.ps1 run --port COM3`.
Tests: `.\build.ps1 test` (75 checks, no extra libraries needed). IntelliJ / Maven users can open
`java-app/pom.xml` instead.

## Serial protocol (summary)

115200 baud, one `KEY:VALUE` message per line. Java sends **verbs**, Arduino sends **nouns**.

| Java → Arduino | Arduino → Java |
|---|---|
| `SET_MODE:AUTO` / `SET_MODE:MANUAL` | `DIST:42` / `DIST:NONE` (5×/s) |
| `SET_LIGHT:RED\|YELLOW\|GREEN\|OFF` (manual) | `ZONE:SAFE\|CAUTION\|DANGER\|NONE` |
| `SET_BUZZER:ON\|OFF` (manual) | `LIGHT:…`, `BUZZER:…`, `MODE:…`, `MUTE:…` |
| `SET_MUTE:ON\|OFF` | `WARN:50`, `DANGER:20` |
| `SET_WARN:<cm>`, `SET_DANGER:<cm>` | `ACK:<cmd>`, `ERR:<code>` |
| `GET_STATE`, `PING` | `STATUS:READY`, `STATUS:HOST_TIMEOUT`, `PONG:<ms>` |

Full specification with error codes and an example session: [docs/protocol.md](docs/protocol.md).

## Known limitations

- Ultrasonic readings are unreliable on soft or angled surfaces (HC-SR04 limitation).
- Thresholds reset to 50 / 20 cm when the Arduino restarts (not stored in EEPROM).
- The Uno resets when a serial connection opens; the GUI waits for the first message (~2 s).
- On wokwi.com the link goes through the page's Serial Monitor (bridge script). The Wokwi tab must
  stay in the foreground, because browsers pause background tabs.
