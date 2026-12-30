# TelloFlo

An Android FPV controller for the Ryze Tello drone, forked from
[TelloNO](https://github.com/Monks103/TelloNO) by MusanaINC (Monks103).

TelloFlo keeps TelloNO's architecture and features. For the feature list, gamepad mapping,
requirements, technical details and the laptop companion, see the
[original README](https://github.com/Monks103/TelloNO#readme). This page only covers what
this fork changes.

## Changes in this fork

### Safety
- **Emergency stop confirmation** — the on-screen STOP button now opens a dialog
  ("STOP MOTORS" / "Cancel") before sending `emergency`, since cutting the motors makes the
  drone fall. (The gamepad Select button still sends `emergency` immediately.)
- **Neutral RC on stick release** — when the sticks are released, a few neutral `rc` commands
  are sent so the drone stops moving even if some UDP packets are dropped.

### Connectivity
- **Wi-Fi binding** — the Tello access point has no internet, so Android marks it unvalidated
  and may route traffic over cellular. The app now binds the process to the Wi-Fi network and
  recreates the UDP client when Wi-Fi becomes available.
- **Automatic reconnect** — the connection is retried every 5 seconds, and the video stream
  is re-requested on connect.

### Video and media
- **SPS/PPS detection** — SPS/PPS are detected from the incoming stream instead of being
  hardcoded.
- **4:3 aspect ratio** — video and photos keep the Tello's 4:3 aspect ratio.
- **Media location** — photos and recordings are saved to `DCIM/TelloNO`.

### Controls
- **Joystick fix** — improved multi-touch pointer handling for the on-screen joysticks.

## Build

```bash
git clone https://github.com/floubaresse/TelloFlo.git
cd TelloFlo
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Requires Android SDK 34 and Java 17+. Connect the phone to the Tello Wi-Fi before launching.

## Credits

- [TelloNO](https://github.com/Monks103/TelloNO) by MusanaINC (Monks103) — the original app
  this fork is based on.
- TelloNO was itself inspired by
  [duvitech-llc/Tello-SDK-Android](https://github.com/duvitech-llc/Tello-SDK-Android).

## License

MIT — see [LICENSE](LICENSE). © 2026 MusanaINC
