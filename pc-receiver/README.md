# Phone Wheel PC Receiver

Receives low-latency UDP control packets from the Phone Wheel Android app and drives a virtual **Xbox 360** or **PlayStation DualShock 4 (PS4)** controller through ViGEmBus.

## Setup & Usage

```powershell
# Skip vgamepad's bundled ViGEmBus installer if ViGEmBus 1.22.0 is already installed
$env:VGAMEPAD_SKIP_VIGEMBUS_INSTALL = "true"
pip install -r requirements.txt

python receiver.py
```

Options:
- `--port 5555` to override the UDP listen port from `config.json`
- `--backend x360|ds4` to switch between virtual Xbox 360 and DualShock 4 controllers
- `--code 123456` to set a fixed 6-digit pairing code

### Testing Without a Phone

```powershell
python simulate_phone.py --code 123456 --duration 10
```

Open `joy.cpl` on Windows to watch the virtual Xbox 360 or DualShock 4 steering axis, triggers, and buttons move.

---

## Troubleshooting CPM 2 Steering and Controls

Work through these steps in order if Car Parking Multiplayer 2 ignores input or steers poorly:

1. **Verify `joy.cpl`**: Run `joy.cpl` and open **Properties** on the active virtual controller so you can confirm the X axis moves smoothly when tilting the phone. When `joy.cpl` stays still, check Wi-Fi pairing or ViGEmBus instead of game bindings.
2. **Disable or remove vJoy**: Open **Device Manager > Human Interface Devices**, disable or uninstall `vJoy Device`, and reboot your PC. Don't install vJoy because active vJoy devices can lock CPM 2 steering. `receiver.py` checks for vJoy at startup and warns you automatically when found.
3. **Reset in-game controls**: Open CPM 2 **Settings > Controls > Gamepad**, inspect bindings and steering curves, and reset to defaults.
4. **Test Steam Input**: Open **Steam > CPM 2 > Properties > Controller**, toggle between **Enable Steam Input** and **Disable Steam Input**, and unplug physical controllers while testing.
5. **Launch through Steam Big Picture**: Start CPM 2 from Steam Big Picture mode if in-game steering stays unresponsive.
6. **Mask other controllers with HidHide**: Hide physical gamepads with HidHide so CPM 2 sees only the Phone Wheel virtual controller.
7. **Switch between Xbox 360 and DualShock 4**: Click **DS4** (or **X360**) in the left sidebar or run `python receiver.py --backend ds4` and test again.
8. **Restart CPM 2**: Restart the game after changing virtual controller backends or Steam Input settings because CPM 2 initializes controllers only at launch.
