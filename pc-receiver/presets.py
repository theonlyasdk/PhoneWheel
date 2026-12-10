"""Driving preset store, built-in profiles, live auto-save, and PW_SYNC1 protocol handler."""

from __future__ import annotations

import copy
import json
import sys
import threading
import time
import uuid
from pathlib import Path
from typing import Any

BUILTIN_ARCADE_ID = "builtin_arcade"
BUILTIN_SIM_ID = "builtin_sim"
BUILTIN_DRIFT_ID = "builtin_drift"
BUILTIN_TRUCK_ID = "builtin_truck"

DEFAULT_X360_BUTTON_MAP: dict[str, str] = {
    "handbrake": "XUSB_GAMEPAD_B",
    "handbrake_lock": "XUSB_GAMEPAD_LEFT_SHOULDER",
    "clutch": "XUSB_GAMEPAD_RIGHT_SHOULDER",
    "horn": "XUSB_GAMEPAD_LEFT_THUMB",
    "lights": "XUSB_GAMEPAD_DPAD_LEFT",
    "camera": "XUSB_GAMEPAD_BACK",
    "engine": "XUSB_GAMEPAD_X",
    "exit_car": "XUSB_GAMEPAD_Y",
    "menu": "XUSB_GAMEPAD_START",
}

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

DEFAULT_BUTTON_MAPPINGS_STR = (
    "TOP_MENU:MENU;LEFT_1:CLUTCH;LEFT_2:HORN;LEFT_3:LIGHTS;"
    "RIGHT_1:SHIFT_UP;RIGHT_2:SHIFT_DOWN;RIGHT_3:CAMERA;"
    "BOTTOM_1:HANDBRAKE;BOTTOM_2:HANDBRAKE_LOCK;BOTTOM_3:ENGINE;BOTTOM_4:EXIT_CAR"
)

DEFAULT_PRESETS_PATH = (
    Path(sys.executable).with_name("presets.json")
    if getattr(sys, "frozen", False)
    else Path(__file__).with_name("presets.json")
)


def _now_ms() -> int:
    return int(time.time() * 1000)


def built_in_presets() -> list[dict[str, Any]]:
    return [
        {
            "id": BUILTIN_ARCADE_ID,
            "name": "Arcade / GTA",
            "is_built_in": True,
            "updated_at_ms": 1,
            "deleted_at_ms": None,
            "steer": {
                "posture": "WHEEL",
                "lock_to_lock_deg": 180.0,
                "deadzone_deg": 1.5,
                "curve_exponent": 1.0,
                "smoothing_alpha": 0.15,
                "velocity_adaptive_smoothing": True,
                "invert": False,
                "full_lock_haptic_bump": True,
            },
            "pedal_gear": {
                "pedal_curve_exponent": 1.0,
                "max_gas_percent": 100,
                "swap_pedals": False,
                "auto_clutch_on_shift": False,
                "exit_hold_confirm": True,
                "gearbox_mode": "DCT",
                "manual_gear_count": "SIX",
            },
            "layout": {
                "offsets": "",
                "button_mappings": DEFAULT_BUTTON_MAPPINGS_STR,
            },
            "pc_mapping": {
                "backend": "x360",
                "manual_output_mode": "seq_pulse",
                "x360_button_map": dict(DEFAULT_X360_BUTTON_MAP),
                "manual_key_map": dict(DEFAULT_MANUAL_KEY_MAP),
            },
        },
        {
            "id": BUILTIN_SIM_ID,
            "name": "Sim Racing",
            "is_built_in": True,
            "updated_at_ms": 1,
            "deleted_at_ms": None,
            "steer": {
                "posture": "WHEEL",
                "lock_to_lock_deg": 540.0,
                "deadzone_deg": 0.5,
                "curve_exponent": 1.15,
                "smoothing_alpha": 0.10,
                "velocity_adaptive_smoothing": True,
                "invert": False,
                "full_lock_haptic_bump": True,
            },
            "pedal_gear": {
                "pedal_curve_exponent": 1.20,
                "max_gas_percent": 100,
                "swap_pedals": False,
                "auto_clutch_on_shift": False,
                "exit_hold_confirm": True,
                "gearbox_mode": "MANUAL",
                "manual_gear_count": "SIX",
            },
            "layout": {
                "offsets": "",
                "button_mappings": DEFAULT_BUTTON_MAPPINGS_STR,
            },
            "pc_mapping": {
                "backend": "x360",
                "manual_output_mode": "keys_hold",
                "x360_button_map": dict(DEFAULT_X360_BUTTON_MAP),
                "manual_key_map": dict(DEFAULT_MANUAL_KEY_MAP),
            },
        },
        {
            "id": BUILTIN_DRIFT_ID,
            "name": "Drift",
            "is_built_in": True,
            "updated_at_ms": 1,
            "deleted_at_ms": None,
            "steer": {
                "posture": "WHEEL",
                "lock_to_lock_deg": 900.0,
                "deadzone_deg": 1.0,
                "curve_exponent": 0.80,
                "smoothing_alpha": 0.12,
                "velocity_adaptive_smoothing": True,
                "invert": False,
                "full_lock_haptic_bump": True,
            },
            "pedal_gear": {
                "pedal_curve_exponent": 0.90,
                "max_gas_percent": 100,
                "swap_pedals": False,
                "auto_clutch_on_shift": False,
                "exit_hold_confirm": True,
                "gearbox_mode": "MANUAL",
                "manual_gear_count": "SIX",
            },
            "layout": {
                "offsets": "",
                "button_mappings": DEFAULT_BUTTON_MAPPINGS_STR,
            },
            "pc_mapping": {
                "backend": "x360",
                "manual_output_mode": "seq_pulse",
                "x360_button_map": dict(DEFAULT_X360_BUTTON_MAP),
                "manual_key_map": dict(DEFAULT_MANUAL_KEY_MAP),
            },
        },
        {
            "id": BUILTIN_TRUCK_ID,
            "name": "Trucking",
            "is_built_in": True,
            "updated_at_ms": 1,
            "deleted_at_ms": None,
            "steer": {
                "posture": "WHEEL",
                "lock_to_lock_deg": 720.0,
                "deadzone_deg": 2.0,
                "curve_exponent": 1.25,
                "smoothing_alpha": 0.22,
                "velocity_adaptive_smoothing": True,
                "invert": False,
                "full_lock_haptic_bump": True,
            },
            "pedal_gear": {
                "pedal_curve_exponent": 1.30,
                "max_gas_percent": 100,
                "swap_pedals": False,
                "auto_clutch_on_shift": True,
                "exit_hold_confirm": True,
                "gearbox_mode": "MANUAL",
                "manual_gear_count": "EIGHT",
            },
            "layout": {
                "offsets": "",
                "button_mappings": DEFAULT_BUTTON_MAPPINGS_STR,
            },
            "pc_mapping": {
                "backend": "x360",
                "manual_output_mode": "keys_hold",
                "x360_button_map": dict(DEFAULT_X360_BUTTON_MAP),
                "manual_key_map": dict(DEFAULT_MANUAL_KEY_MAP),
            },
        },
    ]


def _built_in_defaults_by_id() -> dict[str, dict[str, Any]]:
    return {p["id"]: p for p in built_in_presets()}


def is_modified_builtin(preset: dict[str, Any]) -> bool:
    if not preset.get("is_built_in"):
        return False
    base = _built_in_defaults_by_id().get(preset.get("id", ""))
    if base is None:
        return False
    return (
        preset.get("steer") != base.get("steer")
        or preset.get("pedal_gear") != base.get("pedal_gear")
        or preset.get("layout") != base.get("layout")
        or preset.get("pc_mapping") != base.get("pc_mapping")
    )


class PresetManager:
    """Thread-safe preset store persisted to presets.json with PW_SYNC1 2-way LAN sync."""

    def __init__(
        self,
        presets_path: Path = DEFAULT_PRESETS_PATH,
        initial_backend: str = "x360",
        initial_x360_map: dict[str, str] | None = None,
        initial_manual_mode: str = "seq_pulse",
        initial_manual_keys: dict[str, str] | None = None,
    ) -> None:
        self.path = presets_path
        self._lock = threading.Lock()
        self._store = self._load_or_seed(
            initial_backend=initial_backend,
            initial_x360_map=initial_x360_map,
            initial_manual_mode=initial_manual_mode,
            initial_manual_keys=initial_manual_keys,
        )

    def _normalize(self, raw: dict[str, Any]) -> dict[str, Any]:
        by_id: dict[str, dict[str, Any]] = {}
        for p in raw.get("presets", []):
            pid = p.get("id")
            if isinstance(pid, str) and pid:
                by_id[pid] = p
        for default_p in built_in_presets():
            if default_p["id"] not in by_id:
                by_id[default_p["id"]] = default_p
        presets = list(by_id.values())
        visible = [p for p in presets if p.get("deleted_at_ms") is None]
        active_id = raw.get("active_preset_id", BUILTIN_ARCADE_ID)
        if not any(p["id"] == active_id for p in visible):
            active_id = visible[0]["id"] if visible else BUILTIN_ARCADE_ID
        return {
            "active_preset_id": active_id,
            "active_updated_at_ms": int(raw.get("active_updated_at_ms", 0)),
            "presets": presets,
        }

    def _load_or_seed(
        self,
        initial_backend: str,
        initial_x360_map: dict[str, str] | None,
        initial_manual_mode: str,
        initial_manual_keys: dict[str, str] | None,
    ) -> dict[str, Any]:
        if self.path.exists():
            try:
                with self.path.open("r", encoding="utf-8") as fh:
                    raw = json.load(fh)
                if isinstance(raw, dict):
                    return self._normalize(raw)
            except (OSError, ValueError):
                pass

        presets = built_in_presets()
        x360_map = dict(initial_x360_map or DEFAULT_X360_BUTTON_MAP)
        key_map = dict(initial_manual_keys or DEFAULT_MANUAL_KEY_MAP)
        has_custom_pc = (
            initial_backend not in ("x360", "monitor")
            or x360_map != DEFAULT_X360_BUTTON_MAP
            or initial_manual_mode != "seq_pulse"
            or key_map != DEFAULT_MANUAL_KEY_MAP
        )
        if has_custom_pc:
            # Preserve existing PC mappings on the initial Arcade preset if customized
            presets[0]["pc_mapping"] = {
                "backend": initial_backend,
                "manual_output_mode": initial_manual_mode,
                "x360_button_map": x360_map,
                "manual_key_map": key_map,
            }
            presets[0]["updated_at_ms"] = _now_ms()

        store = self._normalize(
            {
                "active_preset_id": BUILTIN_ARCADE_ID,
                "active_updated_at_ms": 1,
                "presets": presets,
            }
        )
        self._save_locked(store)
        return store

    def _save_locked(self, store: dict[str, Any]) -> None:
        try:
            self.path.parent.mkdir(parents=True, exist_ok=True)
            with self.path.open("w", encoding="utf-8") as fh:
                json.dump(store, fh, indent=2)
        except OSError:
            pass

    def get_snapshot(self) -> dict[str, Any]:
        with self._lock:
            return copy.deepcopy(self._store)

    def get_active_preset(self) -> dict[str, Any]:
        with self._lock:
            active_id = self._store["active_preset_id"]
            for p in self._store["presets"]:
                if p["id"] == active_id and p.get("deleted_at_ms") is None:
                    return copy.deepcopy(p)
            return copy.deepcopy(self._store["presets"][0])

    def visible_presets(self) -> list[dict[str, Any]]:
        with self._lock:
            return [copy.deepcopy(p) for p in self._store["presets"] if p.get("deleted_at_ms") is None]

    def select_preset(self, preset_id: str, now_ms: int | None = None) -> dict[str, Any] | None:
        ts = now_ms if now_ms is not None else _now_ms()
        with self._lock:
            target = next(
                (p for p in self._store["presets"] if p["id"] == preset_id and p.get("deleted_at_ms") is None),
                None,
            )
            if target is None:
                return None
            self._store["active_preset_id"] = preset_id
            self._store["active_updated_at_ms"] = ts
            self._save_locked(self._store)
            return copy.deepcopy(target)

    def create_preset(self, name: str, copy_from_current: bool = True, now_ms: int | None = None) -> dict[str, Any]:
        clean = name.strip() or "Custom Preset"
        ts = now_ms if now_ms is not None else _now_ms()
        with self._lock:
            if copy_from_current:
                active_id = self._store["active_preset_id"]
                base = next((p for p in self._store["presets"] if p["id"] == active_id), built_in_presets()[0])
            else:
                base = built_in_presets()[0]
            created = copy.deepcopy(base)
            created["id"] = f"custom_{uuid.uuid4().hex[:12]}"
            created["name"] = clean
            created["is_built_in"] = False
            created["updated_at_ms"] = ts
            created["deleted_at_ms"] = None
            self._store["presets"].append(created)
            self._store["active_preset_id"] = created["id"]
            self._store["active_updated_at_ms"] = ts
            self._save_locked(self._store)
            return copy.deepcopy(created)

    def duplicate_preset(self, preset_id: str, new_name: str | None = None, now_ms: int | None = None) -> dict[str, Any] | None:
        ts = now_ms if now_ms is not None else _now_ms()
        with self._lock:
            src = next(
                (p for p in self._store["presets"] if p["id"] == preset_id and p.get("deleted_at_ms") is None),
                None,
            )
            if src is None:
                return None
            dup = copy.deepcopy(src)
            dup["id"] = f"custom_{uuid.uuid4().hex[:12]}"
            dup["name"] = (new_name or f"{src['name']} Copy").strip()
            dup["is_built_in"] = False
            dup["updated_at_ms"] = ts
            dup["deleted_at_ms"] = None
            self._store["presets"].append(dup)
            self._store["active_preset_id"] = dup["id"]
            self._store["active_updated_at_ms"] = ts
            self._save_locked(self._store)
            return copy.deepcopy(dup)

    def rename_preset(self, preset_id: str, new_name: str, now_ms: int | None = None) -> bool:
        clean = new_name.strip()
        if not clean:
            return False
        ts = now_ms if now_ms is not None else _now_ms()
        with self._lock:
            for p in self._store["presets"]:
                if p["id"] == preset_id and not p.get("is_built_in") and p.get("deleted_at_ms") is None:
                    p["name"] = clean
                    p["updated_at_ms"] = ts
                    self._save_locked(self._store)
                    return True
            return False

    def reset_builtin(self, preset_id: str, now_ms: int | None = None) -> dict[str, Any] | None:
        base = _built_in_defaults_by_id().get(preset_id)
        if base is None:
            return None
        ts = now_ms if now_ms is not None else _now_ms()
        with self._lock:
            restored = copy.deepcopy(base)
            restored["updated_at_ms"] = ts
            for idx, p in enumerate(self._store["presets"]):
                if p["id"] == preset_id:
                    self._store["presets"][idx] = restored
                    break
            self._save_locked(self._store)
            return copy.deepcopy(restored)

    def delete_preset(self, preset_id: str, now_ms: int | None = None) -> dict[str, Any] | None:
        ts = now_ms if now_ms is not None else _now_ms()
        with self._lock:
            target = next((p for p in self._store["presets"] if p["id"] == preset_id), None)
            if target is None or target.get("is_built_in"):
                return None
            target["deleted_at_ms"] = ts
            target["updated_at_ms"] = ts
            if self._store["active_preset_id"] == preset_id:
                self._store["active_preset_id"] = BUILTIN_ARCADE_ID
                self._store["active_updated_at_ms"] = ts
            self._store = self._normalize(self._store)
            self._save_locked(self._store)
            active_id = self._store["active_preset_id"]
            return copy.deepcopy(next(p for p in self._store["presets"] if p["id"] == active_id))

    def update_active_pc_mapping(
        self,
        *,
        backend: str | None = None,
        x360_button_map: dict[str, str] | None = None,
        manual_output_mode: str | None = None,
        manual_key_map: dict[str, str] | None = None,
        now_ms: int | None = None,
    ) -> None:
        ts = now_ms if now_ms is not None else _now_ms()
        with self._lock:
            active_id = self._store["active_preset_id"]
            target = next((p for p in self._store["presets"] if p["id"] == active_id), None)
            if target is None:
                return
            pc_map = target.setdefault("pc_mapping", {})
            changed = False
            if backend is not None and pc_map.get("backend") != backend:
                pc_map["backend"] = backend
                changed = True
            if x360_button_map is not None and pc_map.get("x360_button_map") != x360_button_map:
                pc_map["x360_button_map"] = dict(x360_button_map)
                changed = True
            if manual_output_mode is not None and pc_map.get("manual_output_mode") != manual_output_mode:
                pc_map["manual_output_mode"] = manual_output_mode
                changed = True
            if manual_key_map is not None and pc_map.get("manual_key_map") != manual_key_map:
                pc_map["manual_key_map"] = dict(manual_key_map)
                changed = True
            if changed:
                target["updated_at_ms"] = ts
                self._save_locked(self._store)

    def handle_sync_datagram(
        self,
        text: str,
        expected_token_hex: str,
    ) -> tuple[bytes | None, dict[str, Any] | None]:
        """Process a PW_SYNC1| datagram and return (optional_reply_bytes, optional_active_preset_to_apply)."""
        parts = text.split("|", 3)
        if len(parts) < 4 or parts[0] != "PW_SYNC1" or parts[2] != expected_token_hex:
            return None, None
        cmd, payload = parts[1], parts[3]

        if cmd == "MANIFEST":
            try:
                remote = json.loads(payload)
            except ValueError:
                return None, None
            with self._lock:
                local_by_id = {p["id"]: p for p in self._store["presets"]}
                remote_entries = {
                    e["id"]: e for e in remote.get("entries", []) if isinstance(e, dict) and "id" in e
                }

                pull_from_phone: list[str] = []
                push_to_phone: list[str] = []

                for pid, r_entry in remote_entries.items():
                    r_upd = int(r_entry.get("updated_at_ms", 0))
                    l_preset = local_by_id.get(pid)
                    if l_preset is None or r_upd > int(l_preset.get("updated_at_ms", 0)):
                        pull_from_phone.append(pid)

                for pid, l_preset in local_by_id.items():
                    l_upd = int(l_preset.get("updated_at_ms", 0))
                    r_entry = remote_entries.get(pid)
                    if r_entry is None:
                        if l_upd > 1 or not l_preset.get("is_built_in"):
                            push_to_phone.append(pid)
                    elif l_upd > int(r_entry.get("updated_at_ms", 0)):
                        push_to_phone.append(pid)

                active_to_apply: dict[str, Any] | None = None
                remote_active_id = remote.get("active_preset_id", BUILTIN_ARCADE_ID)
                remote_active_upd = int(remote.get("active_updated_at_ms", 0))
                if remote_active_upd > int(self._store.get("active_updated_at_ms", 0)):
                    self._store["active_updated_at_ms"] = remote_active_upd
                    if remote_active_id in local_by_id and local_by_id[remote_active_id].get("deleted_at_ms") is None:
                        self._store["active_preset_id"] = remote_active_id
                        if remote_active_id not in pull_from_phone:
                            active_to_apply = copy.deepcopy(local_by_id[remote_active_id])
                    else:
                        self._store["active_preset_id"] = remote_active_id
                    self._save_locked(self._store)

                resp_obj = {
                    "active_preset_id": self._store["active_preset_id"],
                    "active_updated_at_ms": self._store["active_updated_at_ms"],
                    "pull_from_phone": pull_from_phone,
                    "push_to_phone": push_to_phone,
                }
                reply = f"PW_SYNC1|MANIFEST_RESP|{expected_token_hex}|{json.dumps(resp_obj, separators=(',', ':'))}"
                return reply.encode("utf-8"), active_to_apply

        if cmd == "GET":
            preset_id = payload.strip()
            with self._lock:
                found = next((p for p in self._store["presets"] if p["id"] == preset_id), None)
                if found is None:
                    return None, None
                reply = f"PW_SYNC1|PUT|{expected_token_hex}|{json.dumps(found, separators=(',', ':'))}"
                return reply.encode("utf-8"), None

        if cmd == "PUT":
            try:
                incoming = json.loads(payload)
            except ValueError:
                return None, None
            pid = incoming.get("id")
            if not isinstance(pid, str) or not pid:
                return None, None
            with self._lock:
                inc_upd = int(incoming.get("updated_at_ms", 0))
                idx = next((i for i, p in enumerate(self._store["presets"]) if p["id"] == pid), None)
                if idx is None:
                    self._store["presets"].append(incoming)
                elif inc_upd >= int(self._store["presets"][idx].get("updated_at_ms", 0)):
                    self._store["presets"][idx] = incoming
                self._store = self._normalize(self._store)
                self._save_locked(self._store)

                active_to_apply = None
                if self._store["active_preset_id"] == pid and incoming.get("deleted_at_ms") is None:
                    active_to_apply = copy.deepcopy(incoming)

                ack = f"PW_SYNC1|ACK|{expected_token_hex}|{pid}|{inc_upd}"
                return ack.encode("utf-8"), active_to_apply

        return None, None
