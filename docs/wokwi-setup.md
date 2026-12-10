# Running ParkSense on wokwi.com (no Arduino, no Wokwi account)

The whole system runs with the free **wokwi.com** website: no sign-in, no saving, nothing to install
except Java. The simulated Arduino runs in the browser, and the Java app talks to it through a small
**bridge script** that relays the page's Serial Monitor.

```
 Java Swing app  ──(HTTP on 127.0.0.1:4001)──  bridge script in the Wokwi tab  ──Serial Monitor──  simulated Arduino
```

Why a bridge? The wokwi.com website has no way to hand the simulated serial port to a desktop
program. Wokwi's own TCP serial (RFC2217) only exists in *Wokwi for VS Code*, which needs an account
licence. The bridge does what a person at the Serial Monitor would do: it reads the lines the Arduino
prints and types the app's commands into the input box. The Arduino sketch is **exactly** the one that
runs on a real board.

## 1. Start the simulation

1. Open <https://wokwi.com/projects/new/arduino-uno> in **Chrome or Edge**. You do not need to sign in.
2. Open the **diagram.json** tab, select all (Ctrl+A) and paste the contents of
   [`arduino/parksense/diagram.json`](../arduino/parksense/diagram.json).
3. Open the **sketch.ino** tab, select all and paste
   [`arduino/parksense/parksense.ino`](../arduino/parksense/parksense.ino).
4. Press the green **▶**. The Serial Monitor shows `STATUS:READY`, then `DIST:120` every 0.2 s.
   You can already try the protocol by hand: type `SET_MODE:MANUAL`, Enter, then `SET_LIGHT:RED`.

Do not press Save. The project does not need to be stored on Wokwi: the files live in the GitHub repository.

## 2. Start the Java app

```powershell
cd java-app
.\build.ps1 run --wokwi
```

Or start it normally, choose **Arduino: Wokwi website (wokwi.com)**, leave the bridge port at
`4001` and press **Connect**. The status shows *Connecting / No data* until the bridge is running.

## 3. Link the two (once per page load)

1. In the app press **Copy bridge code**. This copies one line:
   `fetch('http://127.0.0.1:4001/bridge.js').then(r=>r.text()).then(eval)`
2. In the Wokwi tab press **F12** → **Console**, paste the line and press **Enter**.
   - Chrome may first ask you to type `allow pasting`. Type it, press Enter, then paste again.
   - Chrome may ask whether **wokwi.com may access other apps and services on this device**. Choose **Allow**.
     The bridge only talks to the ParkSense app on your own computer.
3. A blue badge **"ParkSense bridge: connected ↓ ↑"** appears in the bottom-right corner of Wokwi.
   The app turns **CONNECTED**, fills in the state and starts the heartbeat (round trip about 20–50 ms).

Now everything works like with a real board. The GUI buttons switch the LEDs in Wokwi. To move the
obstacle, click the HC-SR04 in Wokwi and drag its distance slider: the GUI's number, zone and chart
follow. Close the DevTools panel if you like; the bridge keeps running.

**Shortcut for later:** create a bookmark whose URL is
`javascript:fetch('http://127.0.0.1:4001/bridge.js').then(r=>r.text()).then(eval)`
and click it on the Wokwi page instead of using the console.

## Tested

Tested end to end on 2026-12-05 with Chrome 158 against wokwi.com. The Java app connected through
the bridge with a round trip of about 40–50 ms. The GUI switched the simulated LEDs (MANUAL → red,
AUTO → green). A `SET_WARN:150` turned the zone to CAUTION, and invalid commands returned the right
`ERR:` codes. That run found and fixed two firmware bugs; see "Results" in the report.

## Troubleshooting

| Problem | Fix |
|---|---|
| Badge says *waiting for the ParkSense app…* | Start the app and press **Connect** (Wokwi website, port 4001). The badge retries every second |
| Console shows `Failed to fetch` | The app is not running, or Chrome's local-access question was answered *Block*. Click the icon at the left of the address bar → Site settings → allow local network / apps on this device, then reload and repeat step 3 |
| Status turns **NO DATA** | The Wokwi tab is in the background or minimised, so the simulation is paused. Bring it to the front (you can put the app and the browser side by side) |
| Badge gone after reloading the Wokwi page | A reload removes the bridge; run step 3 again. Restarting only the simulation (↻) keeps it |
| "Port 4001 is already in use" | Another ParkSense window is open. Close it, or use another port in both the app and the bridge code |
| Two Wokwi tabs with the bridge | Use only one; commands are delivered to whichever tab asks first |

To remove the bridge, click the badge or reload the page.

## Other ways to connect (same app)

- **USB serial port**: a real lab Arduino (KS0001 + KS0328 + KS6008 + KS0019) with the same sketch.
- **Built-in simulator**: a Java copy of the sketch inside the app, for testing without any browser.

## Course policy reminder

The handbook (Chapter 10) says Wokwi is normally a development tool. The final defense uses real
hardware **unless the instructor explicitly approves an exception**. Ask early and in writing; a draft
message is in [instructor-request.md](instructor-request.md). The sketch, wiring and Java app are
identical for real hardware, so the project can be shown on a lab Arduino at any time: choose
**USB serial port** instead.
