# ParkSense serial protocol

Plain-text, line-based protocol between the Java Swing app and the Arduino.

| Setting | Value |
|---|---|
| Link | USB serial (COM port); on wokwi.com the browser Serial Monitor, relayed by the bridge script |
| Speed | 115200 baud, 8 data bits, no parity, 1 stop bit |
| Framing | **one message per line**, terminated by `\n` (Arduino sends `\r\n`; `\r` is ignored) |
| Format | `KEY:VALUE` or just `KEY`. Keys are upper-case. Max command length 31 characters |
| Direction rule | Java → Arduino messages are **verbs** (`SET_…`, `GET_…`, `PING`). Arduino → Java messages are **nouns** (`DIST`, `ZONE`, `LIGHT` …), so commands and data can never be confused |

## Java → Arduino (commands)

| Command | Values | Allowed in | Arduino replies |
|---|---|---|---|
| `PING` | – | any mode | `PONG:<uptime ms>` (heartbeat, sent by the GUI every 2 s) |
| `GET_STATE` | – | any mode | `ACK:GET_STATE`, then `MODE`, `LIGHT`, `BUZZER`, `MUTE`, `WARN`, `DANGER`, `ZONE`, `DIST` |
| `SET_MODE` | `AUTO` \| `MANUAL` | any mode | `MODE:<new>` (if changed), `ACK:SET_MODE` |
| `SET_LIGHT` | `RED` \| `YELLOW` \| `GREEN` \| `OFF` | MANUAL only | `LIGHT:<new>` (if changed), `ACK:SET_LIGHT` |
| `SET_BUZZER` | `ON` \| `OFF` | MANUAL only | `BUZZER:<new>` (if changed), `ACK:SET_BUZZER` |
| `SET_MUTE` | `ON` \| `OFF` | any mode | `MUTE:<new>`, `ACK:SET_MUTE` (silences the AUTO buzzer, lights keep working) |
| `SET_WARN` | `<cm>` | any mode | `WARN:<cm>`, `ACK:SET_WARN` |
| `SET_DANGER` | `<cm>` | any mode | `DANGER:<cm>`, `ACK:SET_DANGER` |

Threshold rules (checked in Java **and** on the Arduino): `DANGER ≥ 5`, `WARN ≤ 300`, `WARN ≥ DANGER + 5`.

## Arduino → Java (data and status)

| Message | Values | When |
|---|---|---|
| `STATUS:READY` | – | once after boot / reset |
| `STATUS:HOST_TIMEOUT` | – | MANUAL mode and no command for 10 s: the Arduino returns to AUTO (fail-safe) |
| `DIST:<cm>` | `2`…`400` | every 200 ms (5 Hz), median of the last 3 samples |
| `DIST:NONE` | – | no echo / out of range |
| `ZONE:<zone>` | `NONE` \| `SAFE` \| `CAUTION` \| `DANGER` | when the zone changes |
| `LIGHT:<light>` | `OFF` \| `GREEN` \| `YELLOW` \| `RED` | when the light changes |
| `BUZZER:<state>` | `ON` \| `OFF` | when the alarm starts / stops |
| `MODE:<mode>` | `AUTO` \| `MANUAL` | when the mode changes |
| `MUTE:<state>` | `ON` \| `OFF` | after `SET_MUTE` |
| `WARN:<cm>`, `DANGER:<cm>` | number | after a threshold change |
| `ACK:<command>` | command name | a command was accepted |
| `ERR:<code>` | see below | a command was rejected |
| `PONG:<ms>` | Arduino uptime | answer to `PING` |

### Error codes

| Code | Meaning |
|---|---|
| `UNKNOWN_CMD` | the command name is not known |
| `BAD_VALUE` | the value is not allowed for this command (e.g. `SET_LIGHT:BLUE`) |
| `NOT_MANUAL` | `SET_LIGHT` / `SET_BUZZER` sent while in AUTO mode |
| `OUT_OF_RANGE` | threshold breaks the rules above |
| `TOO_LONG` | line longer than 31 characters (discarded) |

## Zone logic (AUTO mode)

| Distance | Zone | Light | Buzzer |
|---|---|---|---|
| `≥ WARN` (default 50 cm) | SAFE | green | off |
| `DANGER … WARN` | CAUTION | yellow | beeps, faster as the car gets closer (700 → 150 ms) |
| `< DANGER` (default 20 cm) | DANGER | red | continuous tone |
| no echo | NONE | off | off |

## Example session

```
<- STATUS:READY
<- MODE:AUTO
<- ...
-> GET_STATE
<- ACK:GET_STATE
<- DIST:120
<- ZONE:CAUTION          (car is approaching)
<- LIGHT:YELLOW
<- BUZZER:ON
-> SET_LIGHT:RED
<- ERR:NOT_MANUAL        (must switch to MANUAL first)
-> SET_MODE:MANUAL
<- MODE:MANUAL
<- BUZZER:OFF
<- ACK:SET_MODE
-> SET_LIGHT:RED
<- LIGHT:RED
<- ACK:SET_LIGHT
-> PING
<- PONG:6886
```

The GUI never assumes a command worked: buttons and the traffic-light drawing only change
when the Arduino reports the new state (`LIGHT:RED`), so the screen always shows what the
hardware is really doing.
