"""Phone Wheel Windows UDP receiver -> virtual Xbox 360 / DS4 controller."""

from __future__ import annotations

import argparse
import ctypes
import json
import secrets
import socket
import subprocess
import sys
import threading
import time
from collections import deque
from dataclasses import dataclass
from pathlib import Path
from typing import Any

from gamepad_backend import (
    GamepadBackend,
    MonitorOnlyBackend,
    VirtualGamepadError,
    X360Backend,
    create_backend,
    send_windows_key,
)
from presets import DEFAULT_PRESETS_PATH, PresetManager
from protocol import decode_packet, derive_token, is_newer_seq

DEFAULT_MANUAL_KEY_MAP: dict[str, str] = {
    "-1": "r",
    "0": "",
    "1": "1",
    "2": "2",
    "3": "3",
    "4": "4",
    "5": "5",
    "6": "6",
    "7": "7",
    "8": "8",
}

MANUAL_OUTPUT_MODES: tuple[str, ...] = ("seq_pulse", "keys_hold", "keys_tap")

DEFAULT_CONFIG_PATH = (
    Path(sys.executable).with_name("config.json")
    if getattr(sys, "frozen", False)
    else Path(__file__).with_name("config.json")
)
DISCOVER_PROBE = b"PW_DISCOVER_V1"


def build_discover_reply(port: int, pairing_code: str, hostname: str | None = None) -> bytes:
    """Build the UDP discovery response payload for auto-connecting phones."""
    host = (hostname or socket.gethostname()).replace("|", "_")
    return f"PW_HERE|{port}|{pairing_code}|{host}".encode("utf-8")


def enable_high_res_timer() -> bool:
    """Request 1 ms Windows multimedia timer resolution."""
    if sys.platform != "win32":
        return False
    try:
        winmm = ctypes.WinDLL("winmm")
        return winmm.timeBeginPeriod(1) == 0
    except OSError:
        return False


def disable_high_res_timer() -> None:
    """Release 1 ms Windows multimedia timer resolution."""
    if sys.platform != "win32":
        return
    try:
        winmm = ctypes.WinDLL("winmm")
        winmm.timeEndPeriod(1)
    except OSError:
        pass


def detect_conflicting_virtual_devices() -> list[str]:
    """Check for vJoy or other virtual joystick HID devices that break CPM 2 steering."""
    findings: list[str] = []
    if sys.platform != "win32":
        return findings

    if Path(r"C:\Program Files\vJoy").exists() or Path(r"C:\Program Files (x86)\vJoy").exists():
        findings.append("vJoy installation directory detected")

    try:
        proc = subprocess.run(
            [
                "powershell",
                "-NoProfile",
                "-Command",
                "Get-PnpDevice -Status OK -ErrorAction SilentlyContinue | "
                "Where-Object { $_.FriendlyName -match 'vJoy' } | "
                "Select-Object -ExpandProperty FriendlyName",
            ],
            capture_output=True,
            text=True,
            timeout=4,
            check=False,
        )
        for line in proc.stdout.splitlines():
            name = line.strip()
            if name:
                findings.append(f"Active PnP device: {name}")
    except (OSError, subprocess.SubprocessError):
        pass

    return findings


def get_lan_ipv4_addresses() -> list[str]:
    """Return non-loopback local IPv4 addresses for display to the user."""
    ips: list[str] = []
    try:
        hostname = socket.gethostname()
        for info in socket.getaddrinfo(hostname, None, socket.AF_INET, socket.SOCK_DGRAM):
            ip = info[4][0]
            if not ip.startswith("127.") and ip not in ips:
                ips.append(ip)
    except OSError:
        pass

    try:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
            s.connect(("10.255.255.255", 1))
            primary = s.getsockname()[0]
            if not primary.startswith("127.") and primary not in ips:
                ips.insert(0, primary)
    except OSError:
        pass

    return ips or ["127.0.0.1"]


def load_config(path: Path) -> dict[str, Any]:
    """Load config.json with sensible defaults."""
    defaults: dict[str, Any] = {
        "port": 5555,
        "backend": "x360",
        "failsafe_ms": 300,
        "pairing_code": "",
        "auto_update_check": True,
        "last_update_check_ts": 0.0,
        "skipped_update_version": "",
    }
    if not path.exists():
        return defaults
    with path.open("r", encoding="utf-8") as fh:
        loaded = json.load(fh)
    if isinstance(loaded, dict):
        for k, v in defaults.items():
            loaded.setdefault(k, v)
        return loaded
    return defaults


def save_config_keys(updates: dict[str, Any], config_path: Path = DEFAULT_CONFIG_PATH) -> None:
    """Persist partial key updates into config.json safely."""
    cfg = load_config(config_path)
    cfg.update(updates)
    with config_path.open("w", encoding="utf-8") as fh:
        json.dump(cfg, fh, indent=2)


@dataclass(slots=True)
class ReceiverSnapshot:
    paired_ip: str | None = None
    hz: float = 0.0
    jitter_ms: float = 0.0
    steer: int = 0
    gas: int = 0
    brake: int = 0
    buttons: int = 0
    shift: int = 0
    failsafe_tripped: bool = True
    backend_name: str = "x360"
    gamepad_mode: bool = False
    lx: int = 0
    ly: int = 0
    rx: int = 0
    ry: int = 0
    wheel_style: str = "vector"
    manual_gear_mode: bool = False
    manual_gear: int = 0
    manual_gear_count: int = 6
    manual_output_mode: str = "seq_pulse"
    active_preset_id: str = "builtin_arcade"
    active_preset_name: str = "Arcade / GTA"
    presets_version: int = 0


class ManualGearTranslator:
    """Translates discrete H-pattern gear states (-1=R, 0=N, 1..8) into PC controller or key outputs."""

    def __init__(
        self,
        output_mode: str = "seq_pulse",
        key_map: dict[str, str] | None = None,
        key_sender: Any = send_windows_key,
    ) -> None:
        self.output_mode = output_mode if output_mode in MANUAL_OUTPUT_MODES else "seq_pulse"
        self.key_map = dict(DEFAULT_MANUAL_KEY_MAP)
        if key_map:
            self.key_map.update({str(k): str(v) for k, v in key_map.items()})
        self._send_key = key_sender

        self.last_target_gear: int = 0
        self.synced_gear: int = 0
        self._pulse_queue: deque[int] = deque()
        self._active_pulse_dir: int = 0
        self._phase_until: float = 0.0
        self._held_key: str = ""
        self._tap_until: float = 0.0

    def release_all(self) -> None:
        if self._held_key:
            self._send_key(self._held_key, False)
            self._held_key = ""
        self._pulse_queue.clear()
        self._active_pulse_dir = 0
        self._tap_until = 0.0

    def resync_neutral(self) -> None:
        self.release_all()
        self.synced_gear = 0
        self.last_target_gear = 0

    def set_output_mode(self, mode: str) -> None:
        if mode in MANUAL_OUTPUT_MODES and mode != self.output_mode:
            self.release_all()
            self.output_mode = mode

    def update(self, target_gear: int, now: float) -> int:
        """Update translator for current manual gear and return virtual controller shift (-1/0/+1)."""
        clamped = max(-1, min(8, int(target_gear)))

        # Finish any pending timed tap key release
        if self._held_key and self._tap_until > 0.0 and now >= self._tap_until:
            self._send_key(self._held_key, False)
            self._held_key = ""
            self._tap_until = 0.0

        if clamped != self.last_target_gear:
            prev = self.last_target_gear
            self.last_target_gear = clamped

            if self.output_mode == "seq_pulse":
                # Enqueue incremental sequential Shift+ / Shift- steps from current target delta
                steps = clamped - prev
                step_dir = 1 if steps > 0 else -1
                for _ in range(abs(steps)):
                    self._pulse_queue.append(step_dir)
                self.synced_gear = clamped
            elif self.output_mode == "keys_hold":
                if self._held_key:
                    self._send_key(self._held_key, False)
                    self._held_key = ""
                key = self.key_map.get(str(clamped), "").strip()
                if key:
                    if self._send_key(key, True):
                        self._held_key = key
                self.synced_gear = clamped
            elif self.output_mode == "keys_tap":
                if self._held_key:
                    self._send_key(self._held_key, False)
                    self._held_key = ""
                key = self.key_map.get(str(clamped), "").strip()
                if key:
                    if self._send_key(key, True):
                        self._held_key = key
                        self._tap_until = now + 0.065
                self.synced_gear = clamped

        if self.output_mode != "seq_pulse":
            return 0

        # Run state machine for Xbox/DS4 RS Up/Down pulse queue
        if self._active_pulse_dir != 0:
            if now < self._phase_until:
                return self._active_pulse_dir
            # Transition from active pulse into mandatory neutral gap so game sees an edge
            self._active_pulse_dir = 0
            self._phase_until = now + 0.055
            return 0

        if self._pulse_queue and now >= self._phase_until:
            self._active_pulse_dir = self._pulse_queue.popleft()
            self._phase_until = now + 0.095
            return self._active_pulse_dir

        return 0


class ReceiverSession:
    """Stateful packet validator, pairing gate, and 300 ms failsafe controller."""

    def __init__(
        self,
        backend: GamepadBackend,
        token: int,
        failsafe_s: float = 0.3,
        gear_translator: ManualGearTranslator | None = None,
    ) -> None:
        self.backend = backend
        self.token = token
        self.failsafe_s = failsafe_s
        self.gear_translator = gear_translator or ManualGearTranslator()
        self.paired_ip: str | None = None
        self.last_seq: int | None = None
        self.last_packet_time: float | None = None
        self.failsafe_tripped: bool = True
        self.packets_in_window: int = 0
        self.jitter_ema_ms: float = 0.0
        self._last_arrival: float | None = None

    def process_datagram(
        self,
        data: bytes,
        sender_addr: tuple[str, int],
        now: float,
    ) -> bytes | None:
        """Validate packet, update gamepad, and return optional echo payload for ping."""
        pkt = decode_packet(data)
        if pkt is None or pkt.token != self.token:
            return None

        sender_ip = sender_addr[0]
        if self.paired_ip is None or self.failsafe_tripped:
            if self.paired_ip != sender_ip:
                self.last_seq = None
            self.paired_ip = sender_ip
        elif self.paired_ip != sender_ip:
            return None

        # Allow fresh restart handshake (seq <= 3 with PING) even within <300ms of previous session
        if not (pkt.is_ping and pkt.seq <= 3) and not is_newer_seq(pkt.seq, self.last_seq):
            return None

        self.last_seq = pkt.seq
        self.last_packet_time = now
        self.failsafe_tripped = False
        self.packets_in_window += 1

        if self._last_arrival is not None:
            dt_ms = (now - self._last_arrival) * 1000.0
            dev = abs(dt_ms - 10.0)
            self.jitter_ema_ms = 0.9 * self.jitter_ema_ms + 0.1 * dev
        self._last_arrival = now

        if pkt.is_neutral:
            self.gear_translator.release_all()
            self.backend.reset()
        elif pkt.is_gamepad_mode:
            self.gear_translator.release_all()
            self.backend.set_gamepad_state(
                lx=pkt.lx,
                ly=pkt.ly,
                rx=pkt.rx,
                ry=pkt.ry,
                lt=pkt.brake,
                rt=pkt.gas,
                buttons=pkt.buttons,
            )
        else:
            effective_shift = (
                self.gear_translator.update(pkt.shift, now)
                if pkt.is_manual_gear
                else pkt.shift
            )
            if not pkt.is_manual_gear:
                self.gear_translator.release_all()
            self.backend.set_state(
                steer=pkt.steer,
                gas=pkt.gas,
                brake=pkt.brake,
                buttons=pkt.buttons,
                shift=effective_shift,
            )

        if pkt.is_ping:
            return data
        return None

    def check_failsafe(self, now: float) -> bool:
        """Reset virtual controller if no valid packet arrived within failsafe_s."""
        if self.last_packet_time is None or self.failsafe_tripped:
            return False
        if (now - self.last_packet_time) >= self.failsafe_s:
            self.gear_translator.release_all()
            self.backend.reset()
            self.failsafe_tripped = True
            self.last_seq = None
            self._last_arrival = None
            return True
        return False


class ReceiverWorker:
    """Runs the UDP receive loop + failsafe timer on a background thread for CLI or GUI."""

    def __init__(
        self,
        port: int,
        backend_name: str,
        failsafe_ms: int,
        pairing_code: str,
        x360_button_map: dict[str, str] | None = None,
        manual_output_mode: str = "seq_pulse",
        manual_key_map: dict[str, str] | None = None,
        presets_path: Path = DEFAULT_PRESETS_PATH,
    ) -> None:
        self.port = port
        self.backend_name = backend_name
        self.failsafe_ms = failsafe_ms
        self.pairing_code = pairing_code
        self.x360_button_map = x360_button_map
        self.gear_translator = ManualGearTranslator(
            output_mode=manual_output_mode,
            key_map=manual_key_map,
        )
        self.preset_manager = PresetManager(
            presets_path=presets_path,
            initial_backend=backend_name,
            initial_x360_map=x360_button_map,
            initial_manual_mode=self.gear_translator.output_mode,
            initial_manual_keys=self.gear_translator.key_map,
        )
        self._presets_version = 1
        active_p = self.preset_manager.get_active_preset()
        self.lan_ips = get_lan_ipv4_addresses()
        self.warnings = detect_conflicting_virtual_devices()
        self.driver_error: str | None = None
        self.bind_error: str | None = None

        self._lock = threading.Lock()
        self._stop_event = threading.Event()
        self._thread: threading.Thread | None = None
        self._snapshot = ReceiverSnapshot(
            backend_name=backend_name,
            manual_output_mode=self.gear_translator.output_mode,
            active_preset_id=str(active_p.get("id", "builtin_arcade")),
            active_preset_name=str(active_p.get("name", "Arcade / GTA")),
            presets_version=self._presets_version,
        )
        self._high_res = False
        self._backend: GamepadBackend | None = None
        self._session: ReceiverSession | None = None
        self._sock: socket.socket | None = None
        self._apply_pc_mapping_from_preset(active_p)
        if self.backend_name == "monitor":
            self._snapshot.backend_name = "monitor"

    def start(self, allow_monitor_fallback: bool = False) -> None:
        self._high_res = enable_high_res_timer()
        self.bind_error = None
        try:
            self._backend = create_backend(self.backend_name, x360_button_map=self.x360_button_map)
            self.driver_error = None
        except VirtualGamepadError as exc:
            if not allow_monitor_fallback:
                if self._high_res:
                    disable_high_res_timer()
                    self._high_res = False
                raise
            self.driver_error = str(exc)
            self._backend = MonitorOnlyBackend()
        except Exception as exc:
            if not allow_monitor_fallback:
                if self._high_res:
                    disable_high_res_timer()
                    self._high_res = False
                raise
            self.driver_error = f"Virtual gamepad error ({exc}); running in monitor-only mode."
            self._backend = MonitorOnlyBackend()

        token = derive_token(self.pairing_code)
        self._session = ReceiverSession(
            backend=self._backend,
            token=token,
            failsafe_s=self.failsafe_ms / 1000.0,
            gear_translator=self.gear_translator,
        )
        sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        try:
            sock.bind(("0.0.0.0", self.port))
            self.port = sock.getsockname()[1]
            sock.settimeout(0.05)
        except OSError as exc:
            sock.close()
            if not allow_monitor_fallback:
                self.stop()
                raise RuntimeError(f"Could not bind UDP port {self.port}: {exc}") from exc
            self.bind_error = f"UDP port {self.port} is already in use ({exc})."
            return

        self._sock = sock
        self._stop_event.clear()
        self._thread = threading.Thread(target=self._run_loop, name="PhoneWheel-Rx", daemon=True)
        self._thread.start()

    def retry_driver(self) -> bool:
        """Re-attempt initializing ViGEmBus after the user installs or restarts it."""
        self.switch_backend(self.backend_name)
        return self.driver_error is None

    def switch_backend(self, new_backend_name: str, save_to_preset: bool = True) -> None:
        with self._lock:
            if new_backend_name == self.backend_name and self.driver_error is None:
                if save_to_preset:
                    self.preset_manager.update_active_pc_mapping(backend=new_backend_name)
                return
            old = self._backend
            try:
                new_pad = create_backend(new_backend_name, x360_button_map=self.x360_button_map)
                self.driver_error = None
            except Exception as exc:
                self.driver_error = f"ViGEmBus unavailable ({exc}); running in monitor-only mode."
                new_pad = MonitorOnlyBackend()
            self.backend_name = new_backend_name
            self._backend = new_pad
            if self._session is not None:
                self._session.backend = new_pad
            if old is not None:
                old.close()
            self._snapshot.backend_name = new_backend_name
        if save_to_preset:
            self.preset_manager.update_active_pc_mapping(backend=new_backend_name)
            self._bump_presets_version()

    def _bump_presets_version(self) -> None:
        active_p = self.preset_manager.get_active_preset()
        with self._lock:
            self._presets_version += 1
            self._snapshot.presets_version = self._presets_version
            self._snapshot.active_preset_id = str(active_p.get("id", "builtin_arcade"))
            self._snapshot.active_preset_name = str(active_p.get("name", "Arcade / GTA"))

    def _apply_pc_mapping_from_preset(self, preset: dict[str, Any]) -> None:
        pc_map = preset.get("pc_mapping") or {}
        target_backend = str(pc_map.get("backend") or self.backend_name)
        target_x360 = pc_map.get("x360_button_map")
        target_mode = str(pc_map.get("manual_output_mode") or "seq_pulse")
        target_keys = pc_map.get("manual_key_map")

        with self._lock:
            if isinstance(target_x360, dict) and target_x360:
                self.x360_button_map = dict(target_x360)
                if isinstance(self._backend, X360Backend):
                    self._backend.update_button_map(self.x360_button_map)
            self.gear_translator.set_output_mode(target_mode)
            self._snapshot.manual_output_mode = self.gear_translator.output_mode
            if isinstance(target_keys, dict) and target_keys:
                self.gear_translator.release_all()
                self.gear_translator.key_map.update({str(k): str(v) for k, v in target_keys.items()})
            self._presets_version += 1
            self._snapshot.presets_version = self._presets_version
            self._snapshot.active_preset_id = str(preset.get("id", "builtin_arcade"))
            self._snapshot.active_preset_name = str(preset.get("name", "Arcade / GTA"))

        if target_backend in ("x360", "ds4") and target_backend != self.backend_name and self.backend_name != "monitor":
            if self._backend is not None:
                self.switch_backend(target_backend, save_to_preset=False)
            else:
                self.backend_name = target_backend
                with self._lock:
                    self._snapshot.backend_name = target_backend

    def select_preset(self, preset_id: str) -> dict[str, Any] | None:
        chosen = self.preset_manager.select_preset(preset_id)
        if chosen is not None:
            self._apply_pc_mapping_from_preset(chosen)
        return chosen

    def create_preset(self, name: str, copy_from_current: bool = True) -> dict[str, Any]:
        created = self.preset_manager.create_preset(name, copy_from_current=copy_from_current)
        self._apply_pc_mapping_from_preset(created)
        return created

    def duplicate_preset(self, preset_id: str, new_name: str | None = None) -> dict[str, Any] | None:
        dup = self.preset_manager.duplicate_preset(preset_id, new_name=new_name)
        if dup is not None:
            self._apply_pc_mapping_from_preset(dup)
        return dup

    def rename_preset(self, preset_id: str, new_name: str) -> bool:
        ok = self.preset_manager.rename_preset(preset_id, new_name)
        if ok:
            self._bump_presets_version()
        return ok

    def reset_builtin_preset(self, preset_id: str) -> dict[str, Any] | None:
        restored = self.preset_manager.reset_builtin(preset_id)
        if restored is not None:
            if self.preset_manager.get_active_preset().get("id") == preset_id:
                self._apply_pc_mapping_from_preset(restored)
            else:
                self._bump_presets_version()
        return restored

    def delete_preset(self, preset_id: str) -> dict[str, Any] | None:
        fallback = self.preset_manager.delete_preset(preset_id)
        if fallback is not None:
            self._apply_pc_mapping_from_preset(fallback)
        return fallback

    def reset_pad(self) -> None:
        with self._lock:
            if self._backend is not None:
                self._backend.reset()
            self._snapshot.steer = 0
            self._snapshot.gas = 0
            self._snapshot.brake = 0
            self._snapshot.buttons = 0
            self._snapshot.shift = 0

    def update_x360_mapping(self, custom_map: dict[str, str], config_path: Path = DEFAULT_CONFIG_PATH) -> None:
        self.x360_button_map = dict(custom_map)
        with self._lock:
            if isinstance(self._backend, X360Backend):
                self._backend.update_button_map(self.x360_button_map)
        save_config_keys({"x360_button_map": dict(custom_map)}, config_path)
        self.preset_manager.update_active_pc_mapping(x360_button_map=custom_map)
        self._bump_presets_version()

    def set_manual_output_mode(self, mode: str, config_path: Path = DEFAULT_CONFIG_PATH) -> None:
        with self._lock:
            self.gear_translator.set_output_mode(mode)
            self._snapshot.manual_output_mode = self.gear_translator.output_mode
        save_config_keys({"manual_output_mode": self.gear_translator.output_mode}, config_path)
        self.preset_manager.update_active_pc_mapping(manual_output_mode=self.gear_translator.output_mode)
        self._bump_presets_version()

    def update_manual_key_map(self, key_map: dict[str, str], config_path: Path = DEFAULT_CONFIG_PATH) -> None:
        with self._lock:
            self.gear_translator.release_all()
            self.gear_translator.key_map.update({str(k): str(v) for k, v in key_map.items()})
        save_config_keys({"manual_key_map": dict(self.gear_translator.key_map)}, config_path)
        self.preset_manager.update_active_pc_mapping(manual_key_map=self.gear_translator.key_map)
        self._bump_presets_version()

    def resync_manual_neutral(self) -> None:
        with self._lock:
            self.gear_translator.resync_neutral()
            self._snapshot.manual_gear = 0

    def test_xusb_button(self, xusb_name: str) -> None:
        with self._lock:
            backend = self._backend
        if isinstance(backend, X360Backend):
            threading.Thread(target=backend.pulse_xusb_button, args=(xusb_name,), daemon=True).start()

    def get_snapshot(self) -> ReceiverSnapshot:
        with self._lock:
            s = self._snapshot
            return ReceiverSnapshot(
                paired_ip=s.paired_ip,
                hz=s.hz,
                jitter_ms=s.jitter_ms,
                steer=s.steer,
                gas=s.gas,
                brake=s.brake,
                buttons=s.buttons,
                shift=s.shift,
                failsafe_tripped=s.failsafe_tripped,
                backend_name=s.backend_name,
                gamepad_mode=s.gamepad_mode,
                lx=s.lx,
                ly=s.ly,
                rx=s.rx,
                ry=s.ry,
                wheel_style=s.wheel_style,
                manual_gear_mode=s.manual_gear_mode,
                manual_gear=s.manual_gear,
                manual_gear_count=s.manual_gear_count,
                manual_output_mode=s.manual_output_mode,
                active_preset_id=s.active_preset_id,
                active_preset_name=s.active_preset_name,
                presets_version=s.presets_version,
            )

    def stop(self) -> None:
        self._stop_event.set()
        if self._thread is not None:
            self._thread.join(timeout=1.0)
        self.gear_translator.release_all()
        if self._backend is not None:
            self._backend.close()
            self._backend = None
        if self._sock is not None:
            self._sock.close()
            self._sock = None
        if self._high_res:
            disable_high_res_timer()
            self._high_res = False

    def _run_loop(self) -> None:
        assert self._sock is not None
        assert self._session is not None
        last_hz_time = time.monotonic()
        last_hz = 0.0
        token = derive_token(self.pairing_code)
        token_hex = f"{token:08x}"

        while not self._stop_event.is_set():
            try:
                data, addr = self._sock.recvfrom(8192)
                now = time.monotonic()
                if data == DISCOVER_PROBE:
                    self._sock.sendto(build_discover_reply(self.port, self.pairing_code), addr)
                    continue
                if data.startswith(b"PW_SYNC1|"):
                    reply, active_to_apply = self.preset_manager.handle_sync_datagram(
                        data.decode("utf-8", errors="ignore"),
                        token_hex,
                    )
                    if reply is not None:
                        self._sock.sendto(reply, addr)
                    if active_to_apply is not None:
                        self._apply_pc_mapping_from_preset(active_to_apply)
                    continue

                with self._lock:
                    echo = self._session.process_datagram(data, addr, now)
                    if echo is not None:
                        self._sock.sendto(echo, addr)
                    pkt = decode_packet(data)
                    if pkt is not None and pkt.token == token and self._session.paired_ip == addr[0]:
                        self._snapshot.steer = pkt.steer
                        self._snapshot.gas = pkt.gas
                        self._snapshot.brake = pkt.brake
                        self._snapshot.buttons = pkt.buttons
                        self._snapshot.shift = pkt.shift
                        self._snapshot.gamepad_mode = pkt.is_gamepad_mode
                        self._snapshot.lx = pkt.lx
                        self._snapshot.ly = pkt.ly
                        self._snapshot.rx = pkt.rx
                        self._snapshot.ry = pkt.ry
                        self._snapshot.wheel_style = pkt.wheel_style
                        self._snapshot.manual_gear_mode = pkt.is_manual_gear
                        self._snapshot.manual_gear = pkt.shift if pkt.is_manual_gear else 0
                        self._snapshot.manual_gear_count = pkt.manual_gear_count if pkt.is_manual_gear else self._snapshot.manual_gear_count
                        self._snapshot.paired_ip = self._session.paired_ip
                        self._snapshot.failsafe_tripped = False
                        self._snapshot.jitter_ms = self._session.jitter_ema_ms
            except socket.timeout:
                now = time.monotonic()
            except OSError:
                break

            with self._lock:
                if self._session.check_failsafe(now):
                    self._snapshot.steer = 0
                    self._snapshot.gas = 0
                    self._snapshot.brake = 0
                    self._snapshot.buttons = 0
                    self._snapshot.shift = 0
                    self._snapshot.manual_gear = 0
                    self._snapshot.failsafe_tripped = True

                elapsed = now - last_hz_time
                if elapsed >= 0.5:
                    last_hz = self._session.packets_in_window / elapsed
                    self._session.packets_in_window = 0
                    last_hz_time = now
                self._snapshot.hz = last_hz


def run_cli(worker: ReceiverWorker, allow_monitor_fallback: bool = False) -> int:
    if worker.warnings:
        print("=" * 68)
        print("WARNING: Conflicting virtual joystick/HID device(s) detected:")
        for w in worker.warnings:
            print(f"  - {w}")
        print("CPM 2 steering is known to lock up when vJoy is active.")
        print("Disable/remove vJoy in Device Manager > Human Interface Devices.")
        print("=" * 68)

    try:
        worker.start(allow_monitor_fallback=allow_monitor_fallback)
    except (VirtualGamepadError, RuntimeError, OSError) as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        if isinstance(exc, VirtualGamepadError):
            print(
                "Tip: Install official ViGEmBus 1.22.0 (ViGEmBus_1.22.0_x64_x86_arm64.exe), "
                "or run with --monitor-only to test phone packets without a virtual pad.",
                file=sys.stderr,
            )
        worker.stop()
        return 1

    if worker.driver_error:
        print(f"WARNING: {worker.driver_error}")
    print(f"Phone Wheel Receiver ({worker.backend_name.upper()}) listening on UDP port {worker.port}")
    print(f"High-res 1ms timer: {'ON' if worker._high_res else 'OFF'}")
    print(f"LAN IP(s): {', '.join(worker.lan_ips)}")
    print(f"Pairing Code: {worker.pairing_code}")
    print("Waiting for Phone Wheel app (create virtual pad BEFORE launching CPM 2)...")

    last_tripped = True
    try:
        while True:
            time.sleep(0.5)
            snap = worker.get_snapshot()
            if snap.failsafe_tripped and not last_tripped:
                print("\n[FAILSAFE] No packet for 300ms -> virtual pad reset to neutral.")
            last_tripped = snap.failsafe_tripped
            paired = snap.paired_ip or "unpaired"
            steer_pct = (
                (snap.steer / 32767.0) * 100.0
                if snap.steer >= 0
                else (snap.steer / 32768.0) * 100.0
            )
            status = (
                f"\r[{paired}] {snap.hz:5.1f} Hz | jitter {snap.jitter_ms:4.1f} ms | "
                f"steer {steer_pct:+6.1f}% | gas {snap.gas * 100 // 255:3d}% | "
                f"brake {snap.brake * 100 // 255:3d}% | btn 0x{snap.buttons:04X}   "
            )
            sys.stdout.write(status)
            sys.stdout.flush()
    except KeyboardInterrupt:
        print("\nShutting down receiver...")
    finally:
        worker.stop()
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description="Phone Wheel PC Receiver")
    parser.add_argument("--config", type=Path, default=DEFAULT_CONFIG_PATH)
    parser.add_argument("--port", type=int, default=None)
    parser.add_argument("--backend", choices=["x360", "ds4"], default=None)
    parser.add_argument("--code", type=str, default=None, help="6-digit pairing code")
    parser.add_argument("--cli", action="store_true", help="Run headless terminal UI instead of Tkinter GUI")
    parser.add_argument("--monitor-only", action="store_true", help="Run without ViGEmBus (packet/UI test only)")
    args = parser.parse_args()

    cfg = load_config(args.config)
    port = args.port if args.port is not None else int(cfg.get("port", 5555))
    backend_name = args.backend or str(cfg.get("backend", "x360"))
    failsafe_ms = int(cfg.get("failsafe_ms", 300))
    code = args.code or str(cfg.get("pairing_code", "")).strip()
    if not code:
        code = f"{secrets.randbelow(1_000_000):06d}"

    worker = ReceiverWorker(
        port=port,
        backend_name=backend_name,
        failsafe_ms=failsafe_ms,
        pairing_code=code,
        x360_button_map=cfg.get("x360_button_map"),
        manual_output_mode=str(cfg.get("manual_output_mode", "seq_pulse")),
        manual_key_map=cfg.get("manual_key_map"),
    )

    if args.cli:
        return run_cli(worker, allow_monitor_fallback=args.monitor_only)

    from gui import run_gui

    return run_gui(worker, cfg)


if __name__ == "__main__":
    raise SystemExit(main())
