# Phone Wheel

Turn an Android phone into a low-latency steering wheel, analog pedals, and virtual Xbox 360 controller for Windows PC games — built for **Car Parking Multiplayer 2** with full **Xbox 360 Gamepad Mode** for all PC games.

No ads. No purchases. No accounts. No analytics. Only local Wi-Fi traffic to your PC.

**[Website & Showcase](https://theonlyasdk.github.io/PhoneWheel/)** · **[Latest Release](https://github.com/theonlyasdk/PhoneWheel/releases/latest)**

![Phone Wheel Driving Screen](docs/assets/android-drive.png)

---

## Features

- **Smooth Multi-Turn Steering:** 200 Hz sensor fusion (`TYPE_GRAVITY` with fallbacks), continuous angle unwrapping (`40°–900°`), velocity-adaptive smoothing, and soft-lock haptic bumps.
- **Multi-Touch Analog Pedals & Controls:** Independent `pointerInput` per pedal and button for simultaneous steering, throttle, brake, clutch, handbrake, horn, lights, camera, and shifting.
- **Instant Mode Switch:** Switch between **Driving Wheel Mode** (20-byte UDP stream) and full **Xbox 360 Gamepad Mode** (24-byte UDP stream with dual analog thumbsticks, triggers, D-pad, ABXY, and optional gyro left stick).
- **Zero-Hassle Pairing:** Automatic LAN discovery, quick-pair QR code scanning, or 6-digit pairing code with 300 ms failsafe reset.
- **Configurable Haptics & 6-Tab Settings:** Tune haptic strength and pattern, pedal curve, max gas cap, auto-clutch on shift, volume-key quick-center, and live wheel calibration.
- **Desktop Receiver GUI:** Dark Material-inspired Tkinter desktop monitor with live steering/pedal telemetry, QR pairing, editable CPM 2 bindings, one-click ViGEmBus 1.22.0 installer, and firewall setup.

---

## Quick Start

1. Download **`PhoneWheelReceiver-v1.0.0.exe`** and **`PhoneWheel-v1.0.0.apk`** from [Releases](https://github.com/theonlyasdk/PhoneWheel/releases/latest).
2. Run **`PhoneWheelReceiver-v1.0.0.exe`** on Windows.
   - Click **Install ViGEmBus 1.22.0** if prompted (do not install vJoy; active vJoy devices can lock CPM 2 steering).
   - Click **Allow Firewall (UDP)** in **Setup & Fixes** if your Wi-Fi network blocks incoming UDP `5555`.
3. Install **`PhoneWheel-v1.0.0.apk`** on Android (Android 8.0+ / API 26+).
4. Open **Phone Wheel** — wait for Wi-Fi auto-connect or scan the desktop **Quick Pair QR** code.
5. Verify axes in `joy.cpl`, keep the receiver running, and launch **Car Parking Multiplayer 2** or any controller-supported PC game.

---

## Building from Source

### Android App
```powershell
cd android-app
.\gradlew.bat testDebugUnitTest lintDebug assembleRelease
```

### Windows Receiver
```powershell
cd pc-receiver
set VGAMEPAD_SKIP_VIGEMBUS_INSTALL=true
pip install -r requirements.txt
python receiver.py
```

Run tests and headless diagnostics:
```powershell
python -m pytest tests\test_receiver.py -v
python tools\headless_test.py
```

---

## Android Permissions

| Permission | Purpose |
|---|---|
| `INTERNET` | Stream UDP control packets over local Wi-Fi |
| `ACCESS_LOCAL_NETWORK` | Required on Android 17 (API 37+) for local LAN sockets |
| `WAKE_LOCK` | Hold `WIFI_MODE_FULL_LOW_LATENCY` while driving |
| `VIBRATE` | Configurable haptic feedback on pedals, buttons, and full lock |
| `ACCESS_NETWORK_STATE` | Merged by Google Play Services QR Code Scanner |
