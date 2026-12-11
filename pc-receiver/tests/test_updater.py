"""Unit tests for Phone Wheel Windows auto-update parser, verifier, and script builder."""

from __future__ import annotations

import hashlib
import http.server
import sys
import threading
from pathlib import Path

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from receiver import load_config
from updater import (
    ReleaseInfo,
    build_windows_update_script,
    download_and_verify_exe,
    is_newer_version,
    parse_github_release,
    parse_semver,
)


def test_semver_comparison() -> None:
    assert parse_semver("v1.2.3") == (1, 2, 3)
    assert parse_semver("1.10.2-rc1") == (1, 10, 2)
    assert parse_semver("not-a-ver") is None

    assert is_newer_version("v1.2.4", "1.2.3") is True
    assert is_newer_version("v1.10.0", "1.2.9") is True
    assert is_newer_version("v1.2.3", "1.2.3") is False
    assert is_newer_version("v1.2.2", "1.2.3") is False


def test_parse_github_release_picks_exe_and_sha256() -> None:
    payload = {
        "tag_name": "v1.3.0",
        "name": "Phone Wheel v1.3.0",
        "draft": False,
        "prerelease": False,
        "html_url": "https://github.com/theonlyasdk/PhoneWheel/releases/tag/v1.3.0",
        "body": "## What's New\n- **Auto Update** for `Windows`",
        "assets": [
            {
                "name": "PhoneWheel-v1.3.0.apk",
                "size": 3040659,
                "digest": "sha256:" + "a" * 64,
                "browser_download_url": "https://example.com/PhoneWheel-v1.3.0.apk",
            },
            {
                "name": "PhoneWheelReceiver-v1.3.0.exe",
                "size": 27514869,
                "digest": "sha256:" + "b" * 64,
                "browser_download_url": "https://example.com/PhoneWheelReceiver-v1.3.0.exe",
            },
        ],
    }

    info = parse_github_release(payload)
    assert info is not None
    assert info.tag_name == "v1.3.0"
    assert info.asset_name == "PhoneWheelReceiver-v1.3.0.exe"
    assert info.size_bytes == 27514869
    assert info.sha256_hex == "b" * 64
    assert "**" not in info.release_notes
    assert "`" not in info.release_notes


def test_parse_github_release_skips_prerelease_or_missing_exe() -> None:
    assert parse_github_release({"tag_name": "v1.3.0", "prerelease": True, "assets": []}) is None
    assert (
        parse_github_release(
            {
                "tag_name": "v1.3.0",
                "assets": [{"name": "PhoneWheel.apk", "browser_download_url": "https://example.com/a.apk"}],
            }
        )
        is None
    )


def test_build_windows_update_script_escapes_single_quotes() -> None:
    script = build_windows_update_script(
        new_exe=Path(r"C:\Temp\PhoneWheel's\new.exe"),
        target_exe=Path(r"C:\Users\O'Connor\Desktop\PhoneWheelReceiver.exe"),
        current_pid=4321,
    )
    assert "C:\\Temp\\PhoneWheel''s\\new.exe" in script
    assert "C:\\Users\\O''Connor\\Desktop\\PhoneWheelReceiver.exe" in script
    assert "$oldPid = 4321" in script
    assert "Copy-Item -LiteralPath $newExe -Destination $targetExe -Force" in script


def test_download_and_verify_exe_checks_sha256(tmp_path: Path) -> None:
    blob = b"MZ-fake-executable-payload" * 100
    expected_sha = hashlib.sha256(blob).hexdigest()

    class Handler(http.server.BaseHTTPRequestHandler):
        def do_GET(self) -> None:
            self.send_response(200)
            self.send_header("Content-Length", str(len(blob)))
            self.end_headers()
            self.wfile.write(blob)

        def log_message(self, format: str, *args: object) -> None:
            return

    server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Handler)
    port = server.server_address[1]
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    try:
        good_release = ReleaseInfo(
            tag_name="v1.3.0",
            title="v1.3.0",
            release_notes="",
            html_url="https://example.com",
            asset_name="PhoneWheelReceiver-v1.3.0.exe",
            download_url=f"http://127.0.0.1:{port}/PhoneWheelReceiver-v1.3.0.exe",
            size_bytes=len(blob),
            sha256_hex=expected_sha,
        )
        out = download_and_verify_exe(good_release, dest_dir=tmp_path)
        assert out.exists()
        assert out.read_bytes() == blob

        bad_release = ReleaseInfo(
            tag_name="v1.3.0",
            title="v1.3.0",
            release_notes="",
            html_url="https://example.com",
            asset_name="PhoneWheelReceiver-v1.3.0.exe",
            download_url=f"http://127.0.0.1:{port}/PhoneWheelReceiver-v1.3.0.exe",
            size_bytes=len(blob),
            sha256_hex="0" * 64,
        )
        with pytest.raises(OSError, match="SHA-256"):
            download_and_verify_exe(bad_release, dest_dir=tmp_path)
    finally:
        server.shutdown()
        server.server_close()


def test_load_config_merges_update_defaults(tmp_path: Path) -> None:
    cfg_path = tmp_path / "config.json"
    cfg_path.write_text('{"port": 6000}', encoding="utf-8")
    loaded = load_config(cfg_path)
    assert loaded["port"] == 6000
    assert loaded["auto_update_check"] is True
    assert loaded["last_update_check_ts"] == 0.0
    assert loaded["skipped_update_version"] == ""
