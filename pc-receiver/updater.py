"""GitHub Releases auto-update checker, verifier, and Windows self-updater."""

from __future__ import annotations

import hashlib
import json
import os
import re
import subprocess
import sys
import tempfile
import threading
import urllib.error
import urllib.request
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Callable

from version import APP_VERSION, GITHUB_REPO

AUTO_CHECK_INTERVAL_SEC = 6 * 3600
GITHUB_RELEASES_WEB_URL = f"https://github.com/{GITHUB_REPO}/releases/latest"


@dataclass(frozen=True)
class ReleaseInfo:
    tag_name: str
    title: str
    release_notes: str
    html_url: str
    asset_name: str
    download_url: str
    size_bytes: int
    sha256_hex: str | None


@dataclass(frozen=True)
class UpdateCheckResult:
    status: str  # "update_available", "up_to_date", "error"
    release: ReleaseInfo | None = None
    latest_tag: str = ""
    error_message: str | None = None


class UpdateCancelledError(Exception):
    """Raised when an in-progress update download is cancelled by the user."""


def parse_semver(raw: str) -> tuple[int, ...] | None:
    """Parse a semantic version string (with optional leading 'v') into an int tuple."""
    cleaned = raw.strip()
    if cleaned.lower().startswith("v"):
        cleaned = cleaned[1:]
    if not cleaned:
        return None
    core = cleaned.split("-", 1)[0].split("+", 1)[0]
    if not core:
        return None
    parts: list[int] = []
    for seg in core.split("."):
        if not seg or not seg.isdigit():
            return None
        parts.append(int(seg))
    return tuple(parts)


def is_newer_version(latest_tag: str, current_version: str = APP_VERSION) -> bool:
    """Return True when latest_tag is strictly newer than current_version."""
    latest = parse_semver(latest_tag)
    current = parse_semver(current_version)
    if latest is None or current is None:
        return False
    max_len = max(len(latest), len(current))
    latest_pad = latest + (0,) * (max_len - len(latest))
    current_pad = current + (0,) * (max_len - len(current))
    return latest_pad > current_pad


def format_release_notes(raw_body: str) -> str:
    """Clean Markdown release notes into readable plain text."""
    normalized = raw_body.replace("\r\n", "\n").replace("\r", "\n")
    lines: list[str] = []
    for line in normalized.splitlines():
        stripped = line.strip()
        if not stripped:
            lines.append("")
            continue
        stripped = re.sub(r"^#{1,6}\s+", "", stripped)
        stripped = stripped.replace("**", "").replace("`", "").replace("\\", "")
        lines.append(stripped)
    text = re.sub(r"\n{3,}", "\n\n", "\n".join(lines)).strip()
    if len(text) > 1200:
        text = text[:1200].rstrip() + "..."
    return text


def format_bytes_mb(size_bytes: int) -> str:
    if size_bytes <= 0:
        return ""
    return f"{size_bytes / (1024 * 1024):.1f} MB"


def parse_github_release(payload: dict[str, Any]) -> ReleaseInfo | None:
    """Extract release metadata and matching Windows .exe asset from GitHub API JSON."""
    if payload.get("draft") is True or payload.get("prerelease") is True:
        return None
    tag_name = str(payload.get("tag_name") or "").strip()
    if not tag_name or parse_semver(tag_name) is None:
        return None

    title = str(payload.get("name") or "").strip() or tag_name
    release_notes = format_release_notes(str(payload.get("body") or ""))
    html_url = str(payload.get("html_url") or "").strip() or GITHUB_RELEASES_WEB_URL

    assets = payload.get("assets")
    if not isinstance(assets, list):
        return None

    chosen: dict[str, Any] | None = None
    for asset in assets:
        if not isinstance(asset, dict):
            continue
        name = str(asset.get("name") or "")
        if name.lower().startswith("phonewheelreceiver") and name.lower().endswith(".exe"):
            chosen = asset
            break
    if chosen is None:
        for asset in assets:
            if not isinstance(asset, dict):
                continue
            name = str(asset.get("name") or "")
            if name.lower().endswith(".exe"):
                chosen = asset
                break
    if chosen is None:
        return None

    asset_name = str(chosen.get("name") or "").strip()
    download_url = str(chosen.get("browser_download_url") or "").strip()
    if not asset_name or not download_url:
        return None

    size_raw = chosen.get("size")
    size_bytes = int(size_raw) if isinstance(size_raw, (int, float)) and size_raw > 0 else 0

    digest_raw = str(chosen.get("digest") or "").strip()
    sha256_hex: str | None = None
    if digest_raw.lower().startswith("sha256:"):
        candidate = digest_raw.split(":", 1)[1].strip().lower()
        if len(candidate) == 64 and all(c in "0123456789abcdef" for c in candidate):
            sha256_hex = candidate

    return ReleaseInfo(
        tag_name=tag_name,
        title=title,
        release_notes=release_notes,
        html_url=html_url,
        asset_name=asset_name,
        download_url=download_url,
        size_bytes=size_bytes,
        sha256_hex=sha256_hex,
    )


def fetch_latest_release(
    repo: str = GITHUB_REPO,
    current_version: str = APP_VERSION,
    timeout: float = 8.0,
) -> UpdateCheckResult:
    """Query GitHub Releases API for the latest release and compare against current_version."""
    url = f"https://api.github.com/repos/{repo}/releases/latest"
    req = urllib.request.Request(
        url,
        headers={
            "Accept": "application/vnd.github+json",
            "User-Agent": f"PhoneWheelReceiver/{current_version}",
        },
    )
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            raw = resp.read().decode("utf-8")
        payload = json.loads(raw)
        if not isinstance(payload, dict):
            return UpdateCheckResult(status="error", error_message="Invalid release response.")
        release = parse_github_release(payload)
        if release is None:
            return UpdateCheckResult(
                status="error",
                error_message="No Windows executable found in latest release.",
            )
        if is_newer_version(release.tag_name, current_version):
            return UpdateCheckResult(
                status="update_available",
                release=release,
                latest_tag=release.tag_name,
            )
        return UpdateCheckResult(
            status="up_to_date",
            release=release,
            latest_tag=release.tag_name,
        )
    except urllib.error.HTTPError as exc:
        if exc.code in (403, 429):
            return UpdateCheckResult(
                status="error",
                error_message="GitHub API rate limit reached. Try again later or open Releases.",
            )
        return UpdateCheckResult(
            status="error",
            error_message=f"Update check failed (HTTP {exc.code}).",
        )
    except Exception as exc:
        return UpdateCheckResult(
            status="error",
            error_message=f"Update check failed: {exc}",
        )


def download_and_verify_exe(
    release: ReleaseInfo,
    dest_dir: Path | None = None,
    current_version: str = APP_VERSION,
    progress_cb: Callable[[int, int], None] | None = None,
    cancel_event: threading.Event | None = None,
    timeout: float = 20.0,
) -> Path:
    """Download the release .exe to dest_dir, verify size + optional SHA-256, and return path."""
    target_dir = dest_dir or (Path(tempfile.gettempdir()) / "PhoneWheelUpdate")
    target_dir.mkdir(parents=True, exist_ok=True)
    safe_name = re.sub(r"[^A-Za-z0-9._-]", "_", release.asset_name)
    part_path = target_dir / f"{safe_name}.part"
    final_path = target_dir / safe_name

    req = urllib.request.Request(
        release.download_url,
        headers={
            "Accept": "application/octet-stream",
            "User-Agent": f"PhoneWheelReceiver/{current_version}",
        },
    )

    hasher = hashlib.sha256()
    downloaded = 0
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            content_len = resp.headers.get("Content-Length")
            total_bytes = int(content_len) if content_len and content_len.isdigit() else release.size_bytes
            with part_path.open("wb") as fh:
                while True:
                    if cancel_event is not None and cancel_event.is_set():
                        raise UpdateCancelledError("Download cancelled")
                    chunk = resp.read(32 * 1024)
                    if not chunk:
                        break
                    fh.write(chunk)
                    hasher.update(chunk)
                    downloaded += len(chunk)
                    if progress_cb is not None:
                        progress_cb(downloaded, total_bytes)

        if downloaded <= 0:
            raise OSError("Downloaded executable file was empty.")
        if release.size_bytes > 0 and downloaded != release.size_bytes:
            raise OSError(f"Downloaded size mismatch ({downloaded} vs {release.size_bytes} bytes).")
        if release.sha256_hex is not None:
            actual_sha = hasher.hexdigest().lower()
            if actual_sha != release.sha256_hex.lower():
                raise OSError("Downloaded executable integrity check (SHA-256) failed.")

        if final_path.exists():
            final_path.unlink()
        part_path.replace(final_path)
        return final_path
    except Exception:
        if part_path.exists():
            part_path.unlink(missing_ok=True)
        if final_path.exists():
            final_path.unlink(missing_ok=True)
        raise


def can_write_directory(directory: Path) -> bool:
    """Return True if the current process can create and remove a file in directory."""
    try:
        probe = directory / f".pw_write_test_{os.getpid()}.tmp"
        with probe.open("wb") as fh:
            fh.write(b"ok")
        probe.unlink(missing_ok=True)
        return True
    except OSError:
        return False


def _ps_single_quote(value: str) -> str:
    return "'" + value.replace("'", "''") + "'"


def build_windows_update_script(new_exe: Path, target_exe: Path, current_pid: int) -> str:
    """Build a PowerShell script that waits for target_exe unlock, replaces it, and relaunches."""
    new_q = _ps_single_quote(str(new_exe))
    target_q = _ps_single_quote(str(target_exe))
    workdir_q = _ps_single_quote(str(target_exe.parent))
    return (
        "$ErrorActionPreference = 'Stop'\n"
        f"$newExe = {new_q}\n"
        f"$targetExe = {target_q}\n"
        f"$workDir = {workdir_q}\n"
        f"$oldPid = {int(current_pid)}\n"
        "try { Wait-Process -Id $oldPid -Timeout 15 -ErrorAction SilentlyContinue } catch {}\n"
        "$deadline = (Get-Date).AddSeconds(20)\n"
        "while ((Get-Date) -lt $deadline) {\n"
        "    if (-not (Test-Path -LiteralPath $targetExe)) { break }\n"
        "    try {\n"
        "        $fs = [System.IO.File]::Open($targetExe, 'Open', 'ReadWrite', 'None')\n"
        "        $fs.Close()\n"
        "        break\n"
        "    } catch {\n"
        "        Start-Sleep -Milliseconds 250\n"
        "    }\n"
        "}\n"
        "Copy-Item -LiteralPath $newExe -Destination $targetExe -Force\n"
        "Remove-Item -LiteralPath $newExe -Force -ErrorAction SilentlyContinue\n"
        "Start-Process -FilePath $targetExe -WorkingDirectory $workDir\n"
        "Remove-Item -LiteralPath $PSCommandPath -Force -ErrorAction SilentlyContinue\n"
    )


def launch_windows_self_update(
    new_exe: Path,
    target_exe: Path | None = None,
    current_pid: int | None = None,
) -> Path:
    """Write and spawn a detached PowerShell updater to replace target_exe after this process exits."""
    if sys.platform != "win32":
        raise OSError("Self-update replacement is only supported on Windows.")
    target = target_exe or Path(sys.executable)
    pid = current_pid if current_pid is not None else os.getpid()
    script_path = new_exe.parent / "apply_update.ps1"
    script_path.write_text(build_windows_update_script(new_exe, target, pid), encoding="utf-8")

    creationflags = (
        getattr(subprocess, "CREATE_NO_WINDOW", 0)
        | getattr(subprocess, "CREATE_NEW_PROCESS_GROUP", 0)
    )
    if can_write_directory(target.parent):
        subprocess.Popen(
            [
                "powershell",
                "-NoProfile",
                "-ExecutionPolicy",
                "Bypass",
                "-WindowStyle",
                "Hidden",
                "-File",
                str(script_path),
            ],
            creationflags=creationflags,
            close_fds=True,
        )
    else:
        ps_elevate = (
            f"Start-Process -FilePath 'powershell.exe' "
            f"-ArgumentList '-NoProfile','-ExecutionPolicy','Bypass','-WindowStyle','Hidden','-File',{_ps_single_quote(str(script_path))} "
            f"-Verb RunAs"
        )
        subprocess.Popen(
            ["powershell", "-NoProfile", "-Command", ps_elevate],
            creationflags=creationflags,
            close_fds=True,
        )
    return script_path
