# Phone Wheel PC Receiver

Receives 20-byte UDP control packets from the Phone Wheel Android app and drives a virtual Xbox 360 (or DualShock 4) controller via ViGEmBus.

## Setup & Usage

```powershell
# Skip vgamepad's bundled ViGEmBus installer if ViGEmBus 1.22.0 is already installed
$env:VGAMEPAD_SKIP_VIGEMBUS_INSTALL = "true"
pip install -r requirements.txt

python receiver.py
```

Options:
- `--port 5555` (override `config.json`)
- `--backend x360|ds4` (override `config.json`)
- `--code 123456` (use a fixed 6-digit pairing code)

### Testing Without a Phone

```powershell
python simulate_phone.py --code 123456 --duration 10
```

Open `joy.cpl` on Windows to watch the virtual Xbox 360 steering axis, triggers, and buttons move.

---

## Troubleshooting CPM 2 Steering / Controls (Section 9 Ladder)

Work through these steps in order if CPM 2 does not react or steers incorrectly:

1. **`joy.cpl` check**: Run `joy.cpl`, open **Controller (Xbox 360 For Windows) > Properties**. Confirm the X axis moves smoothly with tilt. If not, the issue is between the phone/receiver/ViGEmBus, not CPM 2.
2. **Remove vJoy / conflicting virtual HID devices**: Open **Device Manager > Human Interface Devices**, disable or uninstall `vJoy Device` (or any other virtual joystick/wheel driver), and reboot. `receiver.py` checks for vJoy at startup and prints a warning if found.
3. **In-game Controls**: Open CPM 2 **Settings > Controls > Gamepad**, check bindings and steering settings, and reset to defaults.
4. **Steam Input**: In **Steam > CPM 2 > Properties > Controller**, test **Enable Steam Input** vs **Disable Steam Input** and avoid having a physical controller connected at the same time.
5. **Launch via Steam Big Picture**: Some users report that launching CPM 2 from Steam Big Picture mode resolves stuck steering.
6. **Hide physical controllers with HidHide**: Use HidHide to hide any physical controllers from CPM 2 so only the virtual Xbox 360 pad is visible.
7. **Switch backend to DS4**: Set `"backend": "ds4"` in `config.json` (or run `python receiver.py --backend ds4`) and retest.
8. **Restart CPM 2**: Always restart CPM 2 after changing virtual controller backends or Steam Input settings. *(Note: Phone Wheel emulates a gamepad, not a Force Feedback racing wheel, so PXN/Logitech wheel threads do not apply.)*
