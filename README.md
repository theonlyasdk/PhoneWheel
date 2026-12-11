![Phone Wheel Banner](docs/assets/banner.png)

# Phone Wheel

[![License: MIT](https://img.shields.io/badge/License-MIT-3B82F6.svg)](LICENSE)
[![Website](https://img.shields.io/badge/Showcase-GitHub%20Pages-18181B.svg)](https://theonlyasdk.github.io/PhoneWheel/)
[![Latest Release](https://img.shields.io/github/v/release/theonlyasdk/PhoneWheel?color=3B82F6)](https://github.com/theonlyasdk/PhoneWheel/releases/latest)

Turn an Android phone into a low-latency steering wheel, analog pedals, and a virtual **Xbox 360** or **PlayStation DualShock 4 (PS4)** controller for Windows PC games. Built for **Car Parking Multiplayer 2** with instant switching to **Gamepad Mode** for general PC games.

No ads, no purchases, no accounts, and no analytics — only local Wi-Fi UDP packets straight to your PC.

**[Website & Interactive Gallery](https://theonlyasdk.github.io/PhoneWheel/)** · **[Download v1.2.4](https://github.com/theonlyasdk/PhoneWheel/releases/latest)**

---

## Features

- **Smooth Multi-Turn Steering & Linear 1:1 Tracking:** Samples gravity and rotation sensors at 200 Hz with continuous angle unwrapping (`40°–900°`), velocity-adaptive smoothing, soft-lock haptic bumps, uniform VSync tracking without center snaps, and smooth ease-out reset transitions.
- **Selectable DCT & Manual H-Shifter (4–8 Speed):** Switch between **DCT / Sequential** paddles and an interactive OLED wireframe **Manual H-Shifter** (`4` to `8` forward speeds + `R` & `N`) featuring rail detents and multi-stage synchro/lock haptics, synced to Windows via Xbox Right Stick sequential pulses or direct `1–8` / `R` scan-code keys.
- **Xbox 360 & PlayStation DualShock 4 Support:** Switch the Windows receiver between virtual **Xbox 360** and **DualShock 4 (PS4)** gamepads at any time because different PC games prefer different controller drivers.
- **Custom Button Mappings & Drag-to-Move Layout:** Reposition the steering wheel, gas and brake pedals, and every button slot directly on the screen, or remap any slot in Settings > **Layout & Mapping**.
- **Instant Wheel / Gamepad Switch:** Flip between **Driving Wheel Mode** (20-byte UDP stream) and full **Gamepad Mode** (24-byte UDP stream with dual thumbsticks, triggers, D-pad, face buttons, and optional gyro steering).
- **Zero-Hassle Pairing:** Connect over automatic LAN discovery, scan the desktop **Quick Pair QR** code, or enter a 6-digit code with a 300 ms failsafe neutral reset.
- **Tunable Haptics & 8-Tab Settings:** Customize vibration strength and pattern, pedal sensitivity curve, gas cap, auto-clutch on shift, volume-key quick-center, **Realistic 3D / Detailed Vector / Simple Ring** wheel styles with crisp Lucide icons, live wheel calibration, and the **About** tab.
- **Desktop Receiver App:** Dark `Inter`-styled Tkinter monitor showing live steering and pedal telemetry, editable CPM 2 bindings, one-click ViGEmBus 1.22.0 installation, and Windows Firewall configuration.

---

## Quick Start

1. Download **`PhoneWheelReceiver-v1.2.4.exe`** and **`PhoneWheel-v1.2.4.apk`** from [Releases](https://github.com/theonlyasdk/PhoneWheel/releases/latest).
2. Run **`PhoneWheelReceiver-v1.2.4.exe`** on Windows.
   - Click **Install ViGEmBus 1.22.0** when prompted. Don't install vJoy because active vJoy devices can lock CPM 2 steering.
   - Click **Allow Firewall (UDP)** in **Setup & Fixes** if Windows blocks incoming UDP `5555`.
   - Pick **X360** (Xbox 360) or **DS4** (PlayStation DualShock 4) in the bottom-left sidebar.
3. Install **`PhoneWheel-v1.2.4.apk`** on Android (Android 8.0+ / API 26+).
4. Open **Phone Wheel** and wait for Wi-Fi auto-connect or scan the desktop **Quick Pair QR** code.
5. Verify axes in `joy.cpl`, keep the receiver open, and launch **Car Parking Multiplayer 2** or any controller-supported PC game.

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
$env:VGAMEPAD_SKIP_VIGEMBUS_INSTALL = "true"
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
| `ACCESS_LOCAL_NETWORK` | Allow local LAN sockets on Android 17 (API 37+) |
| `WAKE_LOCK` | Hold `WIFI_MODE_FULL_LOW_LATENCY` while driving |
| `VIBRATE` | Provide configurable haptic feedback on pedals, buttons, and full lock |
| `ACCESS_NETWORK_STATE` | Support the bundled Google Play Services QR Code Scanner |

---

## License

Phone Wheel is open-source software licensed under the [MIT License](LICENSE).
