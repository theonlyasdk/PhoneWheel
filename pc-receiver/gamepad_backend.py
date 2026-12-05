"""Virtual gamepad backend abstraction (ViGEmBus via vgamepad)."""

from __future__ import annotations

import ctypes
import sys
from abc import ABC, abstractmethod
from typing import Any, Mapping

from protocol import (
    BTN_CAMERA,
    BTN_CLUTCH,
    BTN_ENGINE,
    BTN_EXIT_CAR,
    BTN_HANDBRAKE,
    BTN_HANDBRAKE_LOCK,
    BTN_HORN,
    BTN_LIGHTS,
    BTN_MENU,
    GP_A,
    GP_B,
    GP_BACK,
    GP_DPAD_DOWN,
    GP_DPAD_LEFT,
    GP_DPAD_RIGHT,
    GP_DPAD_UP,
    GP_LB,
    GP_LS,
    GP_RB,
    GP_RS,
    GP_START,
    GP_X,
    GP_Y,
)

XUSB_BUTTON_CHOICES: tuple[str, ...] = (
    "XUSB_GAMEPAD_A",
    "XUSB_GAMEPAD_B",
    "XUSB_GAMEPAD_X",
    "XUSB_GAMEPAD_Y",
    "XUSB_GAMEPAD_LEFT_SHOULDER",
    "XUSB_GAMEPAD_RIGHT_SHOULDER",
    "XUSB_GAMEPAD_LEFT_THUMB",
    "XUSB_GAMEPAD_RIGHT_THUMB",
    "XUSB_GAMEPAD_DPAD_UP",
    "XUSB_GAMEPAD_DPAD_DOWN",
    "XUSB_GAMEPAD_DPAD_LEFT",
    "XUSB_GAMEPAD_DPAD_RIGHT",
    "XUSB_GAMEPAD_BACK",
    "XUSB_GAMEPAD_START",
)


class GamepadBackend(ABC):
    """Minimal interface so virtual controller backends can be swapped cleanly."""

    @abstractmethod
    def set_state(
        self,
        steer: int,
        gas: int,
        brake: int,
        buttons: int,
        shift: int,
    ) -> None:
        """Apply Driving mode inputs and flush to the virtual device."""

    @abstractmethod
    def set_gamepad_state(
        self,
        lx: int,
        ly: int,
        rx: int,
        ry: int,
        lt: int,
        rt: int,
        buttons: int,
    ) -> None:
        """Apply full standard Xbox 360 gamepad inputs and flush to the virtual device."""

    @abstractmethod
    def reset(self) -> None:
        """Return all axes, triggers, and buttons to neutral."""

    def close(self) -> None:
        """Release resources on shutdown."""
        self.reset()


class MonitorOnlyBackend(GamepadBackend):
    """Fallback backend when ViGEmBus is unavailable so UI/telemetry still works."""

    def set_state(self, steer: int, gas: int, brake: int, buttons: int, shift: int) -> None:
        pass

    def set_gamepad_state(
        self, lx: int, ly: int, rx: int, ry: int, lt: int, rt: int, buttons: int
    ) -> None:
        pass

    def reset(self) -> None:
        pass


_NAME_TO_BIT: dict[str, int] = {
    "handbrake": BTN_HANDBRAKE,
    "horn": BTN_HORN,
    "engine": BTN_ENGINE,
    "exit_car": BTN_EXIT_CAR,
    "clutch": BTN_CLUTCH,
    "handbrake_lock": BTN_HANDBRAKE_LOCK,
    "lights": BTN_LIGHTS,
    "camera": BTN_CAMERA,
    "menu": BTN_MENU,
}


class VirtualGamepadError(RuntimeError):
    """Raised when the ViGEmBus virtual gamepad driver is missing or unavailable."""


def _import_vgamepad() -> Any:
    try:
        import vgamepad as vg  # Lazy import so module import works even without ViGEmBus active

        return vg
    except Exception as exc:
        msg = str(exc)
        if "VIGEM_ERROR_BUS_NOT_FOUND" in msg:
            raise VirtualGamepadError(
                "ViGEmBus driver not found or not running (VIGEM_ERROR_BUS_NOT_FOUND). "
                "Install ViGEmBus 1.22.0 and reboot if recently changed."
            ) from exc
        raise VirtualGamepadError(f"Virtual gamepad driver error: {msg}") from exc


def _axis_norm(val: int) -> float:
    return max(-1.0, min(1.0, val / 32767.0 if val >= 0 else val / 32768.0))


def _build_x360_button_map(
    vg: Any,
    custom_map: Mapping[str, str] | None,
) -> dict[int, Any]:
    result: dict[int, Any] = {
        BTN_HANDBRAKE: vg.XUSB_BUTTON.XUSB_GAMEPAD_B,
        BTN_HORN: vg.XUSB_BUTTON.XUSB_GAMEPAD_LEFT_THUMB,
        BTN_ENGINE: vg.XUSB_BUTTON.XUSB_GAMEPAD_X,
        BTN_EXIT_CAR: vg.XUSB_BUTTON.XUSB_GAMEPAD_Y,
        BTN_CLUTCH: vg.XUSB_BUTTON.XUSB_GAMEPAD_RIGHT_SHOULDER,
        BTN_HANDBRAKE_LOCK: vg.XUSB_BUTTON.XUSB_GAMEPAD_LEFT_SHOULDER,
        BTN_LIGHTS: vg.XUSB_BUTTON.XUSB_GAMEPAD_DPAD_LEFT,
        BTN_CAMERA: vg.XUSB_BUTTON.XUSB_GAMEPAD_BACK,
        BTN_MENU: vg.XUSB_BUTTON.XUSB_GAMEPAD_START,
    }
    if not custom_map:
        return result
    for name, xusb_name in custom_map.items():
        bit = _NAME_TO_BIT.get(name)
        btn = getattr(vg.XUSB_BUTTON, xusb_name, None)
        if bit is not None and btn is not None:
            result[bit] = btn
    return result


class X360Backend(GamepadBackend):
    """Virtual Xbox 360 controller backed by ViGEmBus."""

    def __init__(self, button_map: Mapping[str, str] | None = None) -> None:
        vg = _import_vgamepad()
        self._vg = vg
        try:
            self._pad = vg.VX360Gamepad()
        except Exception as exc:
            raise VirtualGamepadError(f"Failed to create virtual Xbox 360 pad: {exc}") from exc
        self._button_map = _build_x360_button_map(vg, button_map)
        self._gp_map: dict[int, Any] = {
            GP_A: vg.XUSB_BUTTON.XUSB_GAMEPAD_A,
            GP_B: vg.XUSB_BUTTON.XUSB_GAMEPAD_B,
            GP_X: vg.XUSB_BUTTON.XUSB_GAMEPAD_X,
            GP_Y: vg.XUSB_BUTTON.XUSB_GAMEPAD_Y,
            GP_LB: vg.XUSB_BUTTON.XUSB_GAMEPAD_LEFT_SHOULDER,
            GP_RB: vg.XUSB_BUTTON.XUSB_GAMEPAD_RIGHT_SHOULDER,
            GP_BACK: vg.XUSB_BUTTON.XUSB_GAMEPAD_BACK,
            GP_START: vg.XUSB_BUTTON.XUSB_GAMEPAD_START,
            GP_LS: vg.XUSB_BUTTON.XUSB_GAMEPAD_LEFT_THUMB,
            GP_RS: vg.XUSB_BUTTON.XUSB_GAMEPAD_RIGHT_THUMB,
            GP_DPAD_UP: vg.XUSB_BUTTON.XUSB_GAMEPAD_DPAD_UP,
            GP_DPAD_DOWN: vg.XUSB_BUTTON.XUSB_GAMEPAD_DPAD_DOWN,
            GP_DPAD_LEFT: vg.XUSB_BUTTON.XUSB_GAMEPAD_DPAD_LEFT,
            GP_DPAD_RIGHT: vg.XUSB_BUTTON.XUSB_GAMEPAD_DPAD_RIGHT,
        }
        self.reset()

    def update_button_map(self, custom_map: Mapping[str, str]) -> None:
        self._button_map = _build_x360_button_map(self._vg, custom_map)

    def pulse_xusb_button(self, xusb_name: str, duration_s: float = 0.12) -> None:
        import time

        btn = getattr(self._vg.XUSB_BUTTON, xusb_name, None)
        if btn is None:
            return
        self._pad.press_button(button=btn)
        self._pad.update()
        time.sleep(duration_s)
        self._pad.release_button(button=btn)
        self._pad.update()

    def set_state(
        self,
        steer: int,
        gas: int,
        brake: int,
        buttons: int,
        shift: int,
    ) -> None:
        steer_f = _axis_norm(steer)
        gas_f = max(0.0, min(1.0, gas / 255.0))
        brake_f = max(0.0, min(1.0, brake / 255.0))
        shift_f = 1.0 if shift > 0 else (-1.0 if shift < 0 else 0.0)

        self._pad.left_joystick_float(x_value_float=steer_f, y_value_float=0.0)
        self._pad.right_joystick_float(x_value_float=0.0, y_value_float=shift_f)
        self._pad.right_trigger_float(value_float=gas_f)
        self._pad.left_trigger_float(value_float=brake_f)

        active_xusb = {xusb_btn for bit, xusb_btn in self._button_map.items() if buttons & bit}
        for xusb_name in XUSB_BUTTON_CHOICES:
            xusb_btn = getattr(self._vg.XUSB_BUTTON, xusb_name)
            if xusb_btn in active_xusb:
                self._pad.press_button(button=xusb_btn)
            else:
                self._pad.release_button(button=xusb_btn)

        self._pad.update()

    def set_gamepad_state(
        self,
        lx: int,
        ly: int,
        rx: int,
        ry: int,
        lt: int,
        rt: int,
        buttons: int,
    ) -> None:
        self._pad.left_joystick_float(x_value_float=_axis_norm(lx), y_value_float=_axis_norm(ly))
        self._pad.right_joystick_float(x_value_float=_axis_norm(rx), y_value_float=_axis_norm(ry))
        self._pad.left_trigger_float(value_float=max(0.0, min(1.0, lt / 255.0)))
        self._pad.right_trigger_float(value_float=max(0.0, min(1.0, rt / 255.0)))

        for bit, xusb_btn in self._gp_map.items():
            if buttons & bit:
                self._pad.press_button(button=xusb_btn)
            else:
                self._pad.release_button(button=xusb_btn)

        self._pad.update()

    def reset(self) -> None:
        self._pad.reset()
        self._pad.update()


class DS4Backend(GamepadBackend):
    """Virtual DualShock 4 controller backed by ViGEmBus (fallback for CPM 2)."""

    def __init__(self) -> None:
        vg = _import_vgamepad()
        self._vg = vg
        try:
            self._pad = vg.VDS4Gamepad()
        except Exception as exc:
            raise VirtualGamepadError(f"Failed to create virtual DS4 pad: {exc}") from exc
        self._ds4_map: dict[int, Any] = {
            BTN_HANDBRAKE: vg.DS4_BUTTONS.DS4_BUTTON_CIRCLE,
            BTN_HORN: vg.DS4_BUTTONS.DS4_BUTTON_THUMB_LEFT,
            BTN_ENGINE: vg.DS4_BUTTONS.DS4_BUTTON_SQUARE,
            BTN_EXIT_CAR: vg.DS4_BUTTONS.DS4_BUTTON_TRIANGLE,
            BTN_CLUTCH: vg.DS4_BUTTONS.DS4_BUTTON_SHOULDER_RIGHT,
            BTN_HANDBRAKE_LOCK: vg.DS4_BUTTONS.DS4_BUTTON_SHOULDER_LEFT,
            BTN_CAMERA: vg.DS4_BUTTONS.DS4_BUTTON_SHARE,
            BTN_MENU: vg.DS4_BUTTONS.DS4_BUTTON_OPTIONS,
        }
        self._gp_map: dict[int, Any] = {
            GP_A: vg.DS4_BUTTONS.DS4_BUTTON_CROSS,
            GP_B: vg.DS4_BUTTONS.DS4_BUTTON_CIRCLE,
            GP_X: vg.DS4_BUTTONS.DS4_BUTTON_SQUARE,
            GP_Y: vg.DS4_BUTTONS.DS4_BUTTON_TRIANGLE,
            GP_LB: vg.DS4_BUTTONS.DS4_BUTTON_SHOULDER_LEFT,
            GP_RB: vg.DS4_BUTTONS.DS4_BUTTON_SHOULDER_RIGHT,
            GP_BACK: vg.DS4_BUTTONS.DS4_BUTTON_SHARE,
            GP_START: vg.DS4_BUTTONS.DS4_BUTTON_OPTIONS,
            GP_LS: vg.DS4_BUTTONS.DS4_BUTTON_THUMB_LEFT,
            GP_RS: vg.DS4_BUTTONS.DS4_BUTTON_THUMB_RIGHT,
        }
        self.reset()

    def set_state(
        self,
        steer: int,
        gas: int,
        brake: int,
        buttons: int,
        shift: int,
    ) -> None:
        steer_f = _axis_norm(steer)
        gas_f = max(0.0, min(1.0, gas / 255.0))
        brake_f = max(0.0, min(1.0, brake / 255.0))
        shift_f = 1.0 if shift > 0 else (-1.0 if shift < 0 else 0.0)

        self._pad.left_joystick_float(x_value_float=steer_f, y_value_float=0.0)
        self._pad.right_joystick_float(x_value_float=0.0, y_value_float=shift_f)
        self._pad.right_trigger_float(value_float=gas_f)
        self._pad.left_trigger_float(value_float=brake_f)

        for bit, ds4_btn in self._ds4_map.items():
            if buttons & bit:
                self._pad.press_button(button=ds4_btn)
            else:
                self._pad.release_button(button=ds4_btn)

        if buttons & BTN_LIGHTS:
            self._pad.directional_pad(direction=self._vg.DS4_DPAD_DIRECTIONS.DS4_BUTTON_DPAD_WEST)
        else:
            self._pad.directional_pad(direction=self._vg.DS4_DPAD_DIRECTIONS.DS4_BUTTON_DPAD_NONE)

        self._pad.update()

    def set_gamepad_state(
        self,
        lx: int,
        ly: int,
        rx: int,
        ry: int,
        lt: int,
        rt: int,
        buttons: int,
    ) -> None:
        self._pad.left_joystick_float(x_value_float=_axis_norm(lx), y_value_float=_axis_norm(ly))
        self._pad.right_joystick_float(x_value_float=_axis_norm(rx), y_value_float=_axis_norm(ry))
        self._pad.left_trigger_float(value_float=max(0.0, min(1.0, lt / 255.0)))
        self._pad.right_trigger_float(value_float=max(0.0, min(1.0, rt / 255.0)))

        for bit, ds4_btn in self._gp_map.items():
            if buttons & bit:
                self._pad.press_button(button=ds4_btn)
            else:
                self._pad.release_button(button=ds4_btn)

        up = bool(buttons & GP_DPAD_UP)
        down = bool(buttons & GP_DPAD_DOWN)
        left = bool(buttons & GP_DPAD_LEFT)
        right = bool(buttons & GP_DPAD_RIGHT)
        d = self._vg.DS4_DPAD_DIRECTIONS
        if up and right:
            dpad = d.DS4_BUTTON_DPAD_NORTHEAST
        elif up and left:
            dpad = d.DS4_BUTTON_DPAD_NORTHWEST
        elif down and right:
            dpad = d.DS4_BUTTON_DPAD_SOUTHEAST
        elif down and left:
            dpad = d.DS4_BUTTON_DPAD_SOUTHWEST
        elif up:
            dpad = d.DS4_BUTTON_DPAD_NORTH
        elif down:
            dpad = d.DS4_BUTTON_DPAD_SOUTH
        elif right:
            dpad = d.DS4_BUTTON_DPAD_EAST
        elif left:
            dpad = d.DS4_BUTTON_DPAD_WEST
        else:
            dpad = d.DS4_BUTTON_DPAD_NONE
        self._pad.directional_pad(direction=dpad)
        self._pad.update()

    def reset(self) -> None:
        self._pad.reset()
        self._pad.update()


def create_backend(
    name: str,
    x360_button_map: Mapping[str, str] | None = None,
) -> GamepadBackend:
    """Instantiate the configured virtual gamepad backend."""
    normalized = name.strip().lower()
    if normalized == "x360":
        return X360Backend(button_map=x360_button_map)
    if normalized == "ds4":
        return DS4Backend()
    if normalized == "monitor":
        return MonitorOnlyBackend()
    raise ValueError(f"Unsupported gamepad backend: {name!r} (expected 'x360' or 'ds4')")


_INPUT_KEYBOARD = 1
_KEYEVENTF_SCANCODE = 0x0008
_KEYEVENTF_KEYUP = 0x0002

if sys.platform == "win32":
    class _KEYBDINPUT(ctypes.Structure):
        _fields_ = [
            ("wVk", ctypes.c_ushort),
            ("wScan", ctypes.c_ushort),
            ("dwFlags", ctypes.c_uint),
            ("time", ctypes.c_uint),
            ("dwExtraInfo", ctypes.c_size_t),
        ]

    class _INPUT_UNION(ctypes.Union):
        _fields_ = [
            ("ki", _KEYBDINPUT),
            ("_pad", ctypes.c_byte * 32),
        ]

    class _INPUT(ctypes.Structure):
        _fields_ = [
            ("type", ctypes.c_uint),
            ("u", _INPUT_UNION),
        ]


def send_windows_key(key_char: str, pressed: bool) -> bool:
    """Send a low-level hardware scan code keyboard event on Windows for H-shifter gear keys."""
    if sys.platform != "win32" or not key_char:
        return False
    ch = key_char.strip()
    if not ch:
        return False
    try:
        user32 = ctypes.windll.user32
        vk = user32.VkKeyScanW(ord(ch[0])) & 0xFF
        if vk == 0xFF:
            return False
        scan = user32.MapVirtualKeyW(vk, 0) & 0xFF
        flags = _KEYEVENTF_SCANCODE | (0 if pressed else _KEYEVENTF_KEYUP)
        inp = _INPUT(
            type=_INPUT_KEYBOARD,
            u=_INPUT_UNION(ki=_KEYBDINPUT(wVk=0, wScan=scan, dwFlags=flags, time=0, dwExtraInfo=0)),
        )
        return user32.SendInput(1, ctypes.byref(inp), ctypes.sizeof(_INPUT)) == 1
    except Exception:
        return False
