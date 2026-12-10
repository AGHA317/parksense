# M1 Proposal – ParkSense

**Student:** Abdulmalik Agha · **Course:** Course projects 2: Java · **Date:** 1 December 2026

## Idea (one sentence)
An ultrasonic parking assistant: the Arduino measures the distance to an obstacle and shows it as a
traffic light and a buzzer; a Java Swing GUI shows the live distance and can control the outputs.

## Why it fits the scope (Handbook ch. 03)
- Listed by the handbook as a well-scoped example ("Ultrasonic sensor + traffic light + buzzer").
- 1 sensor, 2 outputs, 5 GUI controls, simple text protocol, demo under 2 minutes.
- All parts are in the 5-101 lab inventory: KS0001 Uno, KS0328 HC-SR04, KS6008 traffic light, KS0019 buzzer.

## Inputs / outputs / visible effect
| Input | Output | Visible effect |
|---|---|---|
| HC-SR04 distance | Traffic light, passive buzzer | Light changes green → yellow → red, beep rate rises as the obstacle gets closer |

## GUI controls (≥ 2 required)
AUTO/MANUAL mode · manual light (R/Y/G/off) · buzzer on/off · mute · caution/danger thresholds · demo scenario.

## Data shown in GUI
Distance (number + 30 s chart), zone, current light, buzzer state, mode, connection status, message log.

## Draft protocol
`Java → Arduino`: `SET_MODE:AUTO|MANUAL`, `SET_LIGHT:RED|YELLOW|GREEN|OFF`, `SET_BUZZER:ON|OFF`,
`SET_MUTE:ON|OFF`, `SET_WARN:<cm>`, `SET_DANGER:<cm>`, `GET_STATE`, `PING`

`Arduino → Java`: `DIST:<cm>|NONE`, `ZONE:…`, `LIGHT:…`, `BUZZER:…`, `MODE:…`, `ACK:<cmd>`, `ERR:<code>`,
`STATUS:READY`, `PONG:<ms>` — full version in [protocol.md](protocol.md).

## Milestones
| # | Milestone | Target date |
|---|---|---|
| 1 | Idea + draft protocol approved | 1 December 2026 |
| 2 | Arduino prototype (sensor + light + buzzer, stable messages) – Wokwi first | 3 December 2026 |
| 3 | Java GUI draft (connect, show DIST, 2 controls) | 5 December 2026 |
| 4 | Integration Java ↔ Arduino working end-to-end | 7 December 2026 |
| 5 | Repo, README, screenshots, GitHub Pages report | 9 December 2026 |

## Risks
- No access to hardware → develop in Wokwi, ask for approval early (see [instructor-request.md](instructor-request.md)).
- Noisy ultrasonic readings → median filter of 3 samples.
- Serial port busy / wrong port → clear error messages, port refresh, reconnect.
