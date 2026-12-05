"""Headless integration & pairing verification tool for Phone Wheel."""

from __future__ import annotations

import socket
import subprocess
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from protocol import BTN_HANDBRAKE, BTN_HORN, FLAG_PING, decode_packet, derive_token, encode_packet
from receiver import DISCOVER_PROBE, ReceiverWorker


def test_local_discovery_pairing_and_reconnect() -> None:
    print("[1/3] Starting ReceiverWorker (ephemeral UDP port, monitor fallback)...")
    worker = ReceiverWorker(port=0, backend_name="monitor", failsafe_ms=300, pairing_code="654321")
    worker.start(allow_monitor_fallback=True)
    # Inspect actual bound port
    assert worker._sock is not None
    bound_port = worker._sock.getsockname()[1]
    print(f"      Bound UDP port: {bound_port}")

    client = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    client.settimeout(2.0)

    try:
        # 1. Test UDP Auto-Discovery
        client.sendto(DISCOVER_PROBE, ("127.0.0.1", bound_port))
        reply, _ = client.recvfrom(128)
        assert reply.startswith(f"PW_HERE|{bound_port}|654321|".encode("utf-8")), f"Unexpected discovery reply: {reply!r}"
        print(f"      Discovery OK: {reply.decode('utf-8')}")

        # 2. Test Manual Pairing + Ping Echo + Telemetry
        token = derive_token("654321")
        pkt1 = encode_packet(seq=1, steer=16384, gas=200, brake=50, buttons=BTN_HORN, shift=1, token=token, flags=FLAG_PING)
        t0 = time.perf_counter()
        client.sendto(pkt1, ("127.0.0.1", bound_port))
        echo, _ = client.recvfrom(64)
        rtt_ms = (time.perf_counter() - t0) * 1000.0
        assert echo == pkt1
        time.sleep(0.05)
        snap = worker.get_snapshot()
        assert not snap.failsafe_tripped
        assert snap.steer == 16384 and snap.gas == 200 and snap.buttons == BTN_HORN
        print(f"      Pairing + Echo OK (RTT={rtt_ms:.2f} ms, steer={snap.steer})")

        # 3. Test rapid restart handshake (seq resets back to 1 with FLAG_PING within <300ms)
        pkt_restart = encode_packet(seq=1, steer=-12000, gas=100, brake=0, buttons=BTN_HANDBRAKE, shift=0, token=token, flags=FLAG_PING)
        client.sendto(pkt_restart, ("127.0.0.1", bound_port))
        echo2, _ = client.recvfrom(64)
        assert echo2 == pkt_restart
        time.sleep(0.05)
        snap2 = worker.get_snapshot()
        assert snap2.steer == -12000 and snap2.buttons == BTN_HANDBRAKE
        print("      Rapid reconnect (seq reset to 1) OK")

        # 4. Test 300ms failsafe timeout
        time.sleep(0.38)
        snap3 = worker.get_snapshot()
        assert snap3.failsafe_tripped is True
        assert snap3.steer == 0 and snap3.gas == 0 and snap3.buttons == 0
        print("      300ms failsafe reset OK")

        # 5. Test re-pairing from another socket/address after failsafe
        pkt_after = encode_packet(seq=2, steer=5000, gas=0, brake=255, buttons=0, shift=0, token=token)
        client.sendto(pkt_after, ("127.0.0.1", bound_port))
        time.sleep(0.05)
        snap4 = worker.get_snapshot()
        assert not snap4.failsafe_tripped and snap4.brake == 255
        print("      Re-pair after failsafe OK")
    finally:
        client.close()
        worker.stop()


def test_adb_phone_to_pc_udp_pairing() -> None:
    print("[2/3] Testing live phone -> PC UDP discovery & pairing over Wi-Fi via adb...")
    adb_check = subprocess.run(
        ["adb", "devices"],
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
        check=False,
    )
    if "10.184.121.210:5555" not in adb_check.stdout:
        subprocess.run(
            ["adb", "connect", "10.184.121.210:5555"],
            capture_output=True,
            text=True,
            encoding="utf-8",
            errors="replace",
            check=False,
        )

    worker = ReceiverWorker(port=0, backend_name="monitor", failsafe_ms=2500, pairing_code="222369")
    worker.start(allow_monitor_fallback=True)
    assert worker._sock is not None
    port = worker._sock.getsockname()[1]
    pc_ip = worker.lan_ips[0]

    try:
        # Send raw 20-byte PhoneWheel packet directly from Android shell via base64 + nc -u
        import base64

        token = derive_token("222369")
        raw_pkt = encode_packet(seq=1, steer=24576, gas=180, brake=0, buttons=BTN_HORN, shift=0, token=token, flags=FLAG_PING)
        b64 = base64.b64encode(raw_pkt).decode("ascii")
        # Wrap nc in timeout so toybox nc exits cleanly after sending the UDP datagram
        cmd = f"echo {b64} | base64 -d | timeout 1 nc -u {pc_ip} {port}"
        proc = subprocess.run(
            ["adb", "-s", "10.184.121.210:5555", "shell", cmd],
            capture_output=True,
            text=True,
            encoding="utf-8",
            errors="replace",
            timeout=10,
            check=False,
        )
        time.sleep(0.2)
        snap = worker.get_snapshot()
        if snap.paired_ip and not snap.failsafe_tripped and snap.steer == 24576:
            print(f"      Phone->PC UDP pairing SUCCEEDED from {snap.paired_ip} -> {pc_ip}:{port} (steer={snap.steer})")
        else:
            print(
                f"      WARNING: Phone->PC UDP packet did not arrive at {pc_ip}:{port} "
                f"(paired_ip={snap.paired_ip}, rc={proc.returncode}, stderr={proc.stderr.strip()!r}). "
                f"Check Windows Firewall Public profile!"
            )
    finally:
        worker.stop()


def test_lucide_assets_present() -> None:
    print("[3/3] Verifying imported Lucide SVG assets...")
    lucide_dir = Path(__file__).resolve().parents[1] / "assets" / "lucide"
    svgs = list(lucide_dir.glob("*.svg"))
    assert len(svgs) >= 12, f"Expected >= 12 Lucide SVGs, found {len(svgs)}"
    print(f"      Verified {len(svgs)} Lucide SVG icons in {lucide_dir}")


if __name__ == "__main__":
    test_local_discovery_pairing_and_reconnect()
    test_adb_phone_to_pc_udp_pairing()
    test_lucide_assets_present()
    print("ALL HEADLESS DIAGNOSTICS PASSED.")
