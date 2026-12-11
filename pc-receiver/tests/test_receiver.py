"""Unit tests for Phone Wheel protocol, sequence wraparound, gamepad mode, and failsafe."""

from __future__ import annotations

import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from presets import (
    BUILTIN_ARCADE_ID,
    BUILTIN_GAME_AC_ID,
    BUILTIN_GAME_CPM2_ID,
    BUILTIN_SIM_ID,
    PresetManager,
    built_in_presets,
    is_modified_builtin,
)
from protocol import (
    BTN_ENGINE,
    BTN_HANDBRAKE,
    BTN_HORN,
    FLAG_MANUAL_GEAR,
    FLAG_NEUTRAL,
    FLAG_PING,
    GP_A,
    GP_DPAD_UP,
    GP_START,
    PACKET_SIZE,
    PACKET_SIZE_GAMEPAD,
    VERSION_GAMEPAD,
    decode_packet,
    derive_token,
    encode_gamepad_packet,
    encode_packet,
    is_newer_seq,
)
from receiver import ManualGearTranslator, ReceiverSession, ReceiverWorker, build_discover_reply


class FakeBackend:
    def __init__(self) -> None:
        self.calls: list[tuple[int, int, int, int, int]] = []
        self.gamepad_calls: list[tuple[int, int, int, int, int, int, int]] = []
        self.resets: int = 0

    def set_state(self, steer: int, gas: int, brake: int, buttons: int, shift: int) -> None:
        self.calls.append((steer, gas, brake, buttons, shift))

    def set_gamepad_state(
        self, lx: int, ly: int, rx: int, ry: int, lt: int, rt: int, buttons: int
    ) -> None:
        self.gamepad_calls.append((lx, ly, rx, ry, lt, rt, buttons))

    def reset(self) -> None:
        self.resets += 1

    def close(self) -> None:
        self.reset()


def test_packet_roundtrip_and_exact_bytes() -> None:
    token = derive_token("123456")
    raw = encode_packet(
        seq=0x01020304,
        steer=-16384,
        gas=200,
        brake=55,
        buttons=BTN_HANDBRAKE | BTN_HORN | BTN_ENGINE,
        shift=-1,
        token=token,
        flags=FLAG_PING,
    )
    assert len(raw) == PACKET_SIZE
    assert raw[:2] == b"WH"
    assert raw[2] == 1
    assert raw[3] == FLAG_PING
    assert raw[4:8] == b"\x04\x03\x02\x01"
    assert raw[15] == 0

    decoded = decode_packet(raw)
    assert decoded is not None
    assert decoded.seq == 0x01020304
    assert decoded.steer == -16384
    assert decoded.gas == 200
    assert decoded.brake == 55
    assert decoded.buttons == (BTN_HANDBRAKE | BTN_HORN | BTN_ENGINE)
    assert decoded.shift == -1
    assert decoded.token == token
    assert decoded.is_ping is True
    assert decoded.is_neutral is False
    assert decoded.wheel_style == "vector"

    for code, expected in ((0, "vector"), (1, "realistic"), (2, "simple")):
        raw_style = encode_packet(
            seq=10,
            steer=0,
            gas=0,
            brake=0,
            buttons=0,
            shift=0,
            token=token,
            flags=FLAG_PING | (code << 4),
        )
        dec_style = decode_packet(raw_style)
        assert dec_style is not None
        assert dec_style.is_ping is True
        assert dec_style.wheel_style == expected


def test_gamepad_v2_roundtrip_and_routing() -> None:
    backend = FakeBackend()
    token = derive_token("123456")
    session = ReceiverSession(backend=backend, token=token, failsafe_s=0.3)

    raw = encode_gamepad_packet(
        seq=42,
        lx=-16000,
        ly=32767,
        rx=12000,
        ry=-32768,
        lt=128,
        rt=255,
        buttons=GP_A | GP_DPAD_UP | GP_START,
        token=token,
        flags=FLAG_PING,
    )
    assert len(raw) == PACKET_SIZE_GAMEPAD
    decoded = decode_packet(raw)
    assert decoded is not None
    assert decoded.version == VERSION_GAMEPAD
    assert decoded.is_gamepad_mode is True
    assert (decoded.lx, decoded.ly, decoded.rx, decoded.ry) == (-16000, 32767, 12000, -32768)
    assert (decoded.brake, decoded.gas) == (128, 255)
    assert decoded.buttons == (GP_A | GP_DPAD_UP | GP_START)

    echo = session.process_datagram(raw, ("10.0.0.5", 50000), 1.0)
    assert echo == raw
    assert backend.gamepad_calls[-1] == (-16000, 32767, 12000, -32768, 128, 255, GP_A | GP_DPAD_UP | GP_START)


def test_decode_rejects_bad_magic_version_or_length() -> None:
    token = derive_token("000000")
    valid = bytearray(encode_packet(1, 0, 0, 0, 0, 0, token))
    assert decode_packet(bytes(valid[:19])) is None

    bad_magic = bytearray(valid)
    bad_magic[0] = ord("X")
    assert decode_packet(bytes(bad_magic)) is None

    bad_ver = bytearray(valid)
    bad_ver[2] = 3
    assert decode_packet(bytes(bad_ver)) is None


def test_seq_wraparound() -> None:
    assert is_newer_seq(1, None) is True
    assert is_newer_seq(2, 1) is True
    assert is_newer_seq(1, 1) is False
    assert is_newer_seq(1, 2) is False
    assert is_newer_seq(0, 0xFFFFFFFF) is True
    assert is_newer_seq(5, 0xFFFFFFFE) is True
    assert is_newer_seq(0xFFFFFFFE, 5) is False


def test_session_pairing_token_and_failsafe() -> None:
    backend = FakeBackend()
    token = derive_token("654321")
    session = ReceiverSession(backend=backend, token=token, failsafe_s=0.3)

    bad_pkt = encode_packet(1, 1000, 128, 0, 0, 0, derive_token("111111"))
    assert session.process_datagram(bad_pkt, ("192.168.1.50", 40000), 10.0) is None
    assert len(backend.calls) == 0

    good_pkt = encode_packet(1, 12345, 255, 10, BTN_HORN, 1, token, flags=FLAG_PING)
    echo = session.process_datagram(good_pkt, ("192.168.1.50", 40000), 10.0)
    assert echo == good_pkt
    assert backend.calls[-1] == (12345, 255, 10, BTN_HORN, 1)

    # Different IP is rejected while active
    pkt2 = encode_packet(2, 0, 0, 0, 0, 0, token)
    assert session.process_datagram(pkt2, ("192.168.1.99", 40000), 10.05) is None

    # Failsafe triggers at >= 300ms
    assert session.check_failsafe(10.20) is False
    assert session.check_failsafe(10.31) is True
    assert backend.resets == 1

    # Different IP can re-pair after failsafe
    pkt3 = encode_packet(1, 500, 0, 0, 0, 0, token, flags=FLAG_PING)
    assert session.process_datagram(pkt3, ("192.168.1.99", 40000), 10.35) == pkt3
    assert session.paired_ip == "192.168.1.99"

    # Neutral flag resets immediately
    pkt_neutral = encode_packet(2, 0, 0, 0, 0, 0, token, flags=FLAG_NEUTRAL)
    session.process_datagram(pkt_neutral, ("192.168.1.99", 40000), 10.40)
    assert backend.resets == 2


def test_discover_reply_format() -> None:
    reply = build_discover_reply(5555, "654321", hostname="GAMING-PC")
    assert reply == b"PW_HERE|5555|654321|GAMING-PC"


def test_worker_monitor_fallback_handles_missing_driver_and_cleanup(tmp_path: Path) -> None:
    worker = ReceiverWorker(
        port=0,
        backend_name="monitor",
        failsafe_ms=300,
        pairing_code="123456",
        presets_path=tmp_path / "presets.json",
    )
    worker.start(allow_monitor_fallback=True)
    snap = worker.get_snapshot()
    assert snap.failsafe_tripped is True
    worker.stop()


def test_manual_gear_packet_and_translator_modes() -> None:
    token = derive_token("123456")
    raw = encode_packet(
        seq=5,
        steer=0,
        gas=0,
        brake=0,
        buttons=0,
        shift=-1,
        token=token,
        flags=FLAG_MANUAL_GEAR,
        reserved=7,
    )
    decoded = decode_packet(raw)
    assert decoded is not None
    assert decoded.is_manual_gear is True
    assert decoded.shift == -1
    assert decoded.manual_gear_count == 7

    # Sequential pulse sync: N (0) -> Gear 2 queues two +1 pulses cleanly spaced across timestamps
    seq_tx = ManualGearTranslator(output_mode="seq_pulse")
    assert seq_tx.update(2, 1.000) == 1
    assert seq_tx.update(2, 1.050) == 1
    assert seq_tx.update(2, 1.100) == 0  # Neutral gap
    assert seq_tx.update(2, 1.160) == 1  # Second +1 pulse to reach Gear 2
    assert seq_tx.update(2, 1.270) == 0  # Done

    # H-Gate Hold mode holds key cleanly while in gear and releases upon Neutral
    key_events: list[tuple[str, bool]] = []

    def fake_key(k: str, pressed: bool) -> bool:
        key_events.append((k, pressed))
        return True

    hold_tx = ManualGearTranslator(output_mode="keys_hold", key_sender=fake_key)
    assert hold_tx.update(3, 1.0) == 0
    assert hold_tx.update(0, 1.1) == 0
    assert hold_tx.update(-1, 1.2) == 0
    hold_tx.release_all()
    assert key_events == [("3", True), ("3", False), ("r", True), ("r", False)]


def test_preset_manager_live_autosave_and_sync_protocol(tmp_path: Path) -> None:
    mgr = PresetManager(presets_path=tmp_path / "presets.json")
    assert mgr.get_active_preset()["id"] == BUILTIN_ARCADE_ID

    # Live auto-save PC mapping onto active built-in + modified flag + reset
    mgr.update_active_pc_mapping(manual_output_mode="keys_hold", now_ms=500)
    active = mgr.get_active_preset()
    assert active["pc_mapping"]["manual_output_mode"] == "keys_hold"
    assert is_modified_builtin(active) is True

    restored = mgr.reset_builtin(BUILTIN_ARCADE_ID, now_ms=600)
    assert restored is not None
    assert restored["pc_mapping"]["manual_output_mode"] == "seq_pulse"
    assert is_modified_builtin(restored) is False

    # Create & sync via PW_SYNC1
    token_hex = f"{derive_token('123456'):08x}"
    bad_reply, _ = mgr.handle_sync_datagram(f"PW_SYNC1|MANIFEST|00000000|{{}}", token_hex)
    assert bad_reply is None

    # Phone pushes a newer custom preset + switches active preset
    phone_manifest = {
        "active_preset_id": BUILTIN_SIM_ID,
        "active_updated_at_ms": 2000,
        "entries": [
            {"id": BUILTIN_ARCADE_ID, "updated_at_ms": 600},
            {"id": "custom_rally", "updated_at_ms": 1900},
        ],
    }
    reply, to_apply = mgr.handle_sync_datagram(
        f"PW_SYNC1|MANIFEST|{token_hex}|{json.dumps(phone_manifest)}",
        token_hex,
    )
    assert reply is not None and to_apply is not None
    assert to_apply["id"] == BUILTIN_SIM_ID
    resp = json.loads(reply.decode("utf-8").split("|", 3)[3])
    assert "custom_rally" in resp["pull_from_phone"]

    custom_preset = {
        "id": "custom_rally",
        "name": "Rally",
        "is_built_in": False,
        "updated_at_ms": 1900,
        "deleted_at_ms": None,
        "pc_mapping": {"backend": "x360", "manual_output_mode": "keys_tap"},
    }
    ack, _ = mgr.handle_sync_datagram(
        f"PW_SYNC1|PUT|{token_hex}|{json.dumps(custom_preset)}",
        token_hex,
    )
    assert ack is not None and ack.startswith(f"PW_SYNC1|ACK|{token_hex}|custom_rally|1900".encode())

    get_resp, _ = mgr.handle_sync_datagram(f"PW_SYNC1|GET|{token_hex}|custom_rally", token_hex)
    assert get_resp is not None
    got = json.loads(get_resp.decode("utf-8").split("|", 3)[3])
    assert got["name"] == "Rally"

    # Built-in game presets count + renaming & resetting a built-in preset
    assert len(built_in_presets()) == 14
    ids = {p["id"] for p in mgr.visible_presets()}
    assert BUILTIN_GAME_CPM2_ID in ids
    assert BUILTIN_GAME_AC_ID in ids
    assert mgr.rename_preset(BUILTIN_GAME_CPM2_ID, "My CPM2") is True
    renamed = next(p for p in mgr.visible_presets() if p["id"] == BUILTIN_GAME_CPM2_ID)
    assert renamed["name"] == "My CPM2"
    assert is_modified_builtin(renamed) is True
    reset_cpm2 = mgr.reset_builtin(BUILTIN_GAME_CPM2_ID)
    assert reset_cpm2 is not None and reset_cpm2["name"] == "Car Parking Multiplayer 2"
