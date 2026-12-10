# Live defense guide

The defense is pass/fail and you must be able to **explain your own code** and make a **small
change in 5–15 minutes**. Read every file at least once and practise the changes below.

## Before the defense (checklist)
- [ ] Laptop charged; JDK installed; `java-app\build.ps1 run` works offline.
- [ ] (If Wokwi) Chrome/Edge works with wokwi.com; you have practised the bridge steps in
      [wokwi-setup.md](wokwi-setup.md) and allowed wokwi.com to reach apps on this device. A bookmark with the
      bridge code saves time.
- [ ] (If real hardware) correct USB **data** cable; you know which COM port; Arduino IDE Serial Monitor closed.
- [ ] Repo pushed; GitHub Pages link opens; screenshots visible.
- [ ] Written approval for the Wokwi exception (if you are not using real hardware).

## 2-minute demo script
1. **Intro (15 s):** "ParkSense warns a driver how close the wall is: green, yellow, red and a buzzer.
   The Java app shows the data and can take control."
2. **Show hardware/circuit (15 s):** sensor on D9/D10, lights D5–D7, buzzer D8.
3. **Connect (15 s):** USB → Connect. Or: Wokwi website → Connect, then run the bridge code in the Wokwi tab
   (blue badge appears). Status turns green, log shows `STATUS`/`MODE` lines.
4. **Data from Arduino (30 s):** move the obstacle (hand / Wokwi slider) → number, zone badge and chart
   change; light and buzzer react. Point at `ZONE:CAUTION`, `LIGHT:YELLOW` in the log.
5. **Commands from Java (30 s):** MANUAL → Red / Green → Buzzer ON → AUTO. Try `SET_LIGHT:RED` in AUTO from
   the raw-command box to show `ERR:NOT_MANUAL`. Change caution to 80 cm → Apply.
6. **Protocol (15 s):** "One line per message, KEY:VALUE, Java sends verbs, Arduino sends nouns,
   every command is acknowledged or rejected with an error code."

Backup: the **Run demo scenario** button plays steps 4–5 automatically.

## Questions you should be able to answer
| Question | Short answer |
|---|---|
| How is distance measured? | 10 µs pulse on TRIG, `pulseIn` measures the ECHO pulse in µs; cm = µs / 58 (sound goes there and back at ~343 m/s). |
| Why no `delay()` in `loop()`? | So the Arduino can read commands, measure and beep at the same time; each task has its own `millis()` timer. |
| Why a median of 3? | Ultrasonic sensors give occasional wrong spikes; the median ignores one bad sample. |
| What if a message arrives in pieces? | `LineAssembler` buffers bytes until `\n`. |
| Why are Swing updates done with `invokeLater`? | Swing is single-threaded; serial data arrives on a reader thread. |
| What happens if the cable is pulled? | Reader thread detects it → status RECONNECTING → retries every 3 s. |
| What does the watchdog do? | In MANUAL, if the PC says nothing for 10 s, the Arduino returns to AUTO (`STATUS:HOST_TIMEOUT`). |
| How does Java reach wokwi.com? | The website cannot share its serial port with PC programs. `WokwiBridgeTransport` starts a small HTTP server on 127.0.0.1:4001; a bridge script in the Wokwi tab sends each Serial Monitor line to it (`POST /rx`) and types the app's commands into the Serial Monitor (`GET /tx`, long-poll). The sketch is unchanged. |
| Is that secure? | The server listens only on 127.0.0.1 and answers only pages from https://wokwi.com (origin check), so other sites and other computers cannot use it. |
| Did the live test find bugs? | Yes, two. (1) `loop()` read `millis()` before handling commands, so `now - lastHostMs` could wrap to a huge unsigned value and fire a false HOST_TIMEOUT. (2) Junk bytes at start-up broke the first command; the sketch now ignores non-printable bytes. |
| Why do buttons not change immediately? | The GUI waits for the Arduino to confirm (`LIGHT:RED`), so the screen always matches reality. |

## Practice "small changes" (do each once before the defense)
1. **Change a pin:** move the buzzer to D11 → change `PIN_BUZZER` in the sketch (and the wiring).
2. **New default thresholds:** 60 / 25 cm → `warnCm`/`dangerCm` in the sketch, `VirtualArduino`, `DeviceState`.
3. **New command `BLINK:ON|OFF`** (blink the current light in MANUAL):
   sketch → new `if (strcmp(cmd, "BLINK") == 0)` branch + a `millis()` toggle in `loop()`;
   Java → `Commands.blink(boolean)`, a `JToggleButton` in `MainFrame.buildControlsPanel()`;
   simulator → a `case "BLINK"` in `VirtualArduino.handleLine`; document it in `docs/protocol.md`.
4. **Faster reporting:** `REPORT_INTERVAL_MS = 100` (10 Hz).
5. **Show distance in metres in the GUI:** `MainFrame.onState` → `String.format("%.2f m", d / 100.0)`.
6. **Change the beep frequency:** `BUZZER_FREQ_HZ`.

After any Java change: `.\build.ps1 test` – all checks must still pass.
