# Draft: request for a simulation exception

*Handbook Chapter 10 says a Wokwi-based project is accepted only if the instructor explicitly
approves it, the problem was communicated early, and the limitation is documented. Send this
(edited to your real situation) as soon as possible and keep the reply. Do not send it if you can
get the lab hardware – the project runs unchanged on a real Arduino.*

---

**Subject:** Course paper (Java Swing + Arduino) – request to use Wokwi simulation

Dear [instructor name],

I am working on my course paper "ParkSense – ultrasonic parking assistant" (Java Swing GUI ↔
Arduino Uno over serial; HC-SR04 sensor, traffic light module and passive buzzer).

[Explain the reason honestly, e.g.: I am not able to be in the lab / I do not have access to an
Arduino kit until … .] I would therefore like to ask for permission to develop and demonstrate the
project with the Wokwi simulator.

What I can show:

- the same Arduino sketch that would run on the lab board, running on wokwi.com (no account needed);
- my Java Swing application connected to the simulated Arduino. A small bridge script relays
  wokwi.com's Serial Monitor to the app, so every message really goes through the Arduino's serial
  port, using the same protocol as over USB;
- live changes of the simulated distance, commands sent from the GUI, and the protocol in the log;
- GitHub repository and GitHub Pages report, with the simulation limitation clearly documented.

The design uses only parts from the 5-101 lab inventory (KS0001, KS0328, KS6008, KS0019), so I can
move to real hardware whenever it becomes possible – the Java app already supports a USB COM port.

Could you confirm whether this is acceptable, or tell me what I should do instead?

Kind regards,
Abdulmalik Agha
