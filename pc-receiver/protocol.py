"""Binary UDP protocol codec and pairing helpers for Phone Wheel (v1 Driving + v2 Gamepad)."""

from __future__ import annotations

import hashlib
import struct
from dataclasses import dataclass

MAGIC = b"WH"
VERSION_DRIVE = 1
VERSION_GAMEPAD = 2
VERSION = VERSION_DRIVE

PACKET_SIZE_DRIVE = 20
PACKET_SIZE_GAMEPAD = 24
PACKET_SIZE = PACKET_SIZE_DRIVE

PACKET_STRUCT_DRIVE = struct.Struct("<2sBBIhBBHbBI")
PACKET_STRUCT_GAMEPAD = struct.Struct("<2sBBIhhhhBBHI")

FLAG_PING = 0x01
FLAG_NEUTRAL = 0x02
FLAG_MANUAL_GEAR = 0x04
FLAG_WHEEL_STYLE_SHIFT = 4
FLAG_WHEEL_STYLE_MASK = 0x30
_WHEEL_STYLE_BY_CODE = {0: "vector", 1: "realistic", 2: "simple"}

# Driving mode (v1) button bits
BTN_HANDBRAKE = 1 << 0
BTN_HORN = 1 << 1
BTN_ENGINE = 1 << 2
BTN_EXIT_CAR = 1 << 3
BTN_CLUTCH = 1 << 4
BTN_HANDBRAKE_LOCK = 1 << 5
BTN_LIGHTS = 1 << 6
BTN_CAMERA = 1 << 7
BTN_MENU = 1 << 8

# Standard Xbox 360 Gamepad mode (v2) button bits
GP_A = 1 << 0
GP_B = 1 << 1
GP_X = 1 << 2
GP_Y = 1 << 3
GP_LB = 1 << 4
GP_RB = 1 << 5
GP_BACK = 1 << 6
GP_START = 1 << 7
GP_LS = 1 << 8
GP_RS = 1 << 9
GP_DPAD_UP = 1 << 10
GP_DPAD_DOWN = 1 << 11
GP_DPAD_LEFT = 1 << 12
GP_DPAD_RIGHT = 1 << 13


@dataclass(frozen=True, slots=True)
class WheelPacket:
    """Decoded Phone Wheel packet (v1 Driving or v2 Full Xbox 360 Gamepad)."""

    flags: int
    seq: int
    steer: int
    gas: int
    brake: int
    buttons: int
    shift: int
    token: int
    version: int = VERSION_DRIVE
    lx: int = 0
    ly: int = 0
    rx: int = 0
    ry: int = 0
    reserved: int = 0

    @property
    def is_ping(self) -> bool:
        return bool(self.flags & FLAG_PING)

    @property
    def is_neutral(self) -> bool:
        return bool(self.flags & FLAG_NEUTRAL)

    @property
    def is_gamepad_mode(self) -> bool:
        return self.version == VERSION_GAMEPAD

    @property
    def is_manual_gear(self) -> bool:
        return self.version == VERSION_DRIVE and bool(self.flags & FLAG_MANUAL_GEAR)

    @property
    def manual_gear_count(self) -> int:
        cnt = self.reserved & 0x0F
        return cnt if 4 <= cnt <= 8 else 6

    @property
    def wheel_style(self) -> str:
        code = (self.flags & FLAG_WHEEL_STYLE_MASK) >> FLAG_WHEEL_STYLE_SHIFT
        return _WHEEL_STYLE_BY_CODE.get(code, "vector")


def derive_token(code: str) -> int:
    """Derive a 32-bit unsigned pairing token from a 6-digit pairing code."""
    digest = hashlib.sha256(f"PhoneWheel:{code.strip()}".encode("utf-8")).digest()
    return int.from_bytes(digest[:4], "little", signed=False)


def encode_packet(
    seq: int,
    steer: int,
    gas: int,
    brake: int,
    buttons: int,
    shift: int,
    token: int,
    flags: int = 0,
    reserved: int = 0,
) -> bytes:
    """Pack a v1 Driving packet into 20 little-endian bytes."""
    clamped_steer = max(-32768, min(32767, steer))
    clamped_gas = max(0, min(255, gas))
    clamped_brake = max(0, min(255, brake))
    clamped_shift = max(-128, min(127, shift))
    return PACKET_STRUCT_DRIVE.pack(
        MAGIC,
        VERSION_DRIVE,
        flags & 0xFF,
        seq & 0xFFFFFFFF,
        clamped_steer,
        clamped_gas,
        clamped_brake,
        buttons & 0xFFFF,
        clamped_shift,
        reserved & 0xFF,
        token & 0xFFFFFFFF,
    )


def encode_gamepad_packet(
    seq: int,
    lx: int,
    ly: int,
    rx: int,
    ry: int,
    lt: int,
    rt: int,
    buttons: int,
    token: int,
    flags: int = 0,
) -> bytes:
    """Pack a v2 Full Standard Gamepad packet into 24 little-endian bytes."""
    return PACKET_STRUCT_GAMEPAD.pack(
        MAGIC,
        VERSION_GAMEPAD,
        flags & 0xFF,
        seq & 0xFFFFFFFF,
        max(-32768, min(32767, lx)),
        max(-32768, min(32767, ly)),
        max(-32768, min(32767, rx)),
        max(-32768, min(32767, ry)),
        max(0, min(255, lt)),
        max(0, min(255, rt)),
        buttons & 0xFFFF,
        token & 0xFFFFFFFF,
    )


def decode_packet(data: bytes) -> WheelPacket | None:
    """Unpack v1 (20B) or v2 (24B) bytes into a WheelPacket, returning None on invalid header/length."""
    if len(data) == PACKET_SIZE_DRIVE:
        magic, version, flags, seq, steer, gas, brake, buttons, shift, _reserved, token = (
            PACKET_STRUCT_DRIVE.unpack(data)
        )
        if magic != MAGIC or version != VERSION_DRIVE:
            return None
        return WheelPacket(
            flags=flags,
            seq=seq,
            steer=steer,
            gas=gas,
            brake=brake,
            buttons=buttons,
            shift=shift,
            token=token,
            version=VERSION_DRIVE,
            reserved=_reserved,
        )

    if len(data) == PACKET_SIZE_GAMEPAD:
        magic, version, flags, seq, lx, ly, rx, ry, lt, rt, buttons, token = (
            PACKET_STRUCT_GAMEPAD.unpack(data)
        )
        if magic != MAGIC or version != VERSION_GAMEPAD:
            return None
        return WheelPacket(
            flags=flags,
            seq=seq,
            steer=lx,
            gas=rt,
            brake=lt,
            buttons=buttons,
            shift=0,
            token=token,
            version=VERSION_GAMEPAD,
            lx=lx,
            ly=ly,
            rx=rx,
            ry=ry,
        )

    return None


def is_newer_seq(seq: int, last_seq: int | None) -> bool:
    """Return True if seq is strictly newer than last_seq under uint32 wraparound."""
    if last_seq is None:
        return True
    diff = (seq - last_seq) & 0xFFFFFFFF
    return 0 < diff < 0x80000000
