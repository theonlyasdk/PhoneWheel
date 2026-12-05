"""Simulate the Android Phone Wheel sender for testing receiver.py and joy.cpl."""

from __future__ import annotations

import argparse
import math
import socket
import time

from protocol import BTN_HANDBRAKE, BTN_HORN, FLAG_NEUTRAL, derive_token, encode_packet


def main() -> int:
    parser = argparse.ArgumentParser(description="Simulate Phone Wheel UDP stream")
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=5555)
    parser.add_argument("--code", required=True, help="6-digit pairing code shown by receiver.py")
    parser.add_argument("--hz", type=float, default=100.0)
    parser.add_argument("--duration", type=float, default=10.0, help="Seconds to run (0 = forever)")
    args = parser.parse_args()

    token = derive_token(args.code)
    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    period = 1.0 / args.hz
    start = time.monotonic()
    seq = 1

    print(f"Sending simulated wheel stream to {args.host}:{args.port} at {args.hz:.0f} Hz...")
    try:
        while args.duration <= 0 or (time.monotonic() - start) < args.duration:
            t = time.monotonic() - start
            steer = int(math.sin(t * 1.5) * 32767)
            gas = int((0.5 + 0.5 * math.sin(t * 2.0)) * 255)
            brake = int((0.5 + 0.5 * math.cos(t * 2.0)) * 255)
            buttons = 0
            if int(t) % 4 == 2:
                buttons |= BTN_HORN
            if int(t) % 6 == 4:
                buttons |= BTN_HANDBRAKE

            pkt = encode_packet(
                seq=seq,
                steer=steer,
                gas=gas,
                brake=brake,
                buttons=buttons,
                shift=0,
                token=token,
            )
            sock.sendto(pkt, (args.host, args.port))
            seq = (seq + 1) & 0xFFFFFFFF
            time.sleep(period)
    except KeyboardInterrupt:
        pass
    finally:
        neutral = encode_packet(
            seq=seq,
            steer=0,
            gas=0,
            brake=0,
            buttons=0,
            shift=0,
            token=token,
            flags=FLAG_NEUTRAL,
        )
        sock.sendto(neutral, (args.host, args.port))
        sock.close()
    print("Simulation finished (neutral packet sent).")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
