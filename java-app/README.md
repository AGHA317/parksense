# ParkSense Java app

Swing desktop app for the ParkSense Arduino. Needs JDK 11+ (tested on JDK 17).

```powershell
.\build.ps1          # build out\parksense.jar
.\build.ps1 test     # run the 75-check self-test suite
.\build.ps1 run      # start the GUI (add --wokwi, --sim or --port COM3)
```
macOS/Linux: `./build.sh`, `./build.sh test`, `./build.sh run`.

## Code structure

| Package | Classes | Responsibility |
|---|---|---|
| `parksense` | `App` | entry point, command-line options |
| `parksense.ui` | `MainFrame`, `TrafficLightView`, `DistanceChart`, `Theme` | presentation only |
| `parksense.app` | `ParkSenseController`, `DemoScenario` | connection lifecycle, heartbeat, reconnect, demo mode |
| `parksense.protocol` | `Message`, `Commands`, `DeviceState` | parsing, command building + validation, device model |
| `parksense.transport` | `Transport`, `WokwiBridgeTransport`, `SerialPortTransport`, `SimulatorTransport`, `VirtualArduino`, `LineAssembler` | the three ways to reach the Arduino |

Threading: transports read on their own daemon threads; the controller moves every event to the
Swing event thread with `SwingUtilities.invokeLater`. Opening ports and writing happen on a single
background I/O thread so the GUI never freezes.

`WokwiBridgeTransport` runs a small HTTP server on `127.0.0.1:4001` (the JDK's built-in
`com.sun.net.httpserver`). The bridge script it serves
(`src/main/resources/parksense/transport/wokwi-bridge.js`) runs in the wokwi.com tab. It POSTs Serial
Monitor lines to `/rx` and long-polls `/tx` for commands, which it types into the Serial Monitor. Only
`https://wokwi.com` pages get an answer (origin check + CORS).

`src/test/java/parksense/ui/ScreenshotTool.java` regenerates the report screenshots in `docs/screenshots`.
