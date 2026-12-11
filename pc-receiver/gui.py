"""Phone Wheel Windows Receiver Tkinter GUI matching the Android dark zinc + Inter + Lucide aesthetic."""

from __future__ import annotations

import base64
import ctypes
import math
import subprocess
import sys
import tempfile
import threading
import time
import tkinter as tk
from tkinter import messagebox, simpledialog
import urllib.request
import webbrowser
from pathlib import Path
from typing import Any

import qrcode
from PIL import Image, ImageTk

from gamepad_backend import XUSB_BUTTON_CHOICES
from lucide_icons import draw_lucide_icon
from presets import is_modified_builtin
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
    GP_LB,
    GP_LS,
    GP_RB,
    GP_START,
    GP_X,
    GP_Y,
)
from receiver import ReceiverSnapshot, ReceiverWorker, save_config_keys
from ui_widgets import RoundedButton, RoundedCard, apply_windows_rounded_frame, rounded_rect_points
from updater import (
    AUTO_CHECK_INTERVAL_SEC,
    ReleaseInfo,
    UpdateCancelledError,
    UpdateCheckResult,
    download_and_verify_exe,
    fetch_latest_release,
    format_bytes_mb,
    launch_windows_self_update,
)
from version import APP_VERSION

BG = "#09090B"
SURFACE = "#121216"
TONAL = "#1C1C22"
PRESSED_BG = "#282830"
ACCENT = "#3B82F6"
ACCENT_TINT = "#17253B"
ACCENT_HOVER = "#2563EB"
TEXT_PRIMARY = "#F4F4F5"
TEXT_SECONDARY = "#A1A1AA"
BORDER_SUBTLE = "#262630"
WARN_BG = "#2A1618"
WARN_FG = "#F87171"

VIGEMBUS_URL = "https://github.com/nefarius/ViGEmBus/releases/download/v1.22.0/ViGEmBus_1.22.0_x64_x86_arm64.exe"

BUTTON_DEFS = [
    ("Handbrake", BTN_HANDBRAKE, "#292114", "#F59E0B"),
    ("Lock", BTN_HANDBRAKE_LOCK, "#2A1E15", "#FB923C"),
    ("Clutch", BTN_CLUTCH, "#23192D", "#A855F7"),
    ("Horn", BTN_HORN, "#292513", "#EAB308"),
    ("Lights", BTN_LIGHTS, "#12262B", "#06B6D4"),
    ("Camera", BTN_CAMERA, "#1B1D30", "#6366F1"),
    ("Engine", BTN_ENGINE, "#122620", "#10B981"),
    ("Exit", BTN_EXIT_CAR, "#2B1719", "#EF4444"),
    ("Menu", BTN_MENU, "#122624", "#14B8A6"),
]


def _load_private_inter_fonts() -> str:
    """Register bundled Inter TTFs privately for this process on Windows, else fall back cleanly."""
    if sys.platform == "win32":
        meipass = getattr(sys, "_MEIPASS", None)
        candidates = []
        if meipass:
            candidates.append(Path(meipass) / "assets" / "fonts")
        candidates.append(Path(__file__).resolve().parent / "assets" / "fonts")
        candidates.append(
            Path(__file__).resolve().parents[1] / "android-app" / "app" / "src" / "main" / "res" / "font"
        )
        for font_dir in candidates:
            if not font_dir.exists():
                continue
            loaded = 0
            for name in ("inter_regular.ttf", "inter_medium.ttf", "inter_semibold.ttf", "inter_bold.ttf"):
                path = font_dir / name
                if path.exists():
                    res = ctypes.windll.gdi32.AddFontResourceExW(str(path), 0x10, 0)
                    if res > 0:
                        loaded += 1
            if loaded > 0:
                return "Inter"
    return "Segoe UI"


def _find_asset(filename: str) -> Path | None:
    meipass = getattr(sys, "_MEIPASS", None)
    candidates = ([Path(meipass) / "assets" / filename] if meipass else []) + [
        Path(__file__).resolve().parent / "assets" / filename
    ]
    for path in candidates:
        if path.exists():
            return path
    return None


class PhoneWheelGui:
    def __init__(self, worker: ReceiverWorker, config: dict[str, Any]) -> None:
        self.worker = worker
        self.config = config
        self.font_family = _load_private_inter_fonts()

        self.root = tk.Tk()
        self.root.title("Phone Wheel Receiver")
        ico_path = _find_asset("phonewheel.ico")
        if ico_path is not None:
            try:
                self.root.iconbitmap(default=str(ico_path))
            except Exception:
                pass
        png_path = _find_asset("splash_wheel.png")
        self._window_icon_photo: tk.PhotoImage | None = None
        if png_path is not None:
            try:
                self._window_icon_photo = tk.PhotoImage(file=str(png_path))
                self.root.iconphoto(True, self._window_icon_photo)
            except Exception:
                pass

        self.root.geometry("1040x640")
        self.root.minsize(920, 580)
        self.root.configure(bg=BG)
        apply_windows_rounded_frame(self.root)

        self.active_tab = "monitor"
        self.wheel_style = "vector"
        self.visual_angle_deg = 0.0
        self._prev_target_deg = 0.0
        self._ui_gas_val = 0.0
        self._prev_gas_raw = 0
        self._ui_brake_val = 0.0
        self._prev_brake_raw = 0
        self.qr_ip_index = 0
        self._installing_vigem = False

        self._realistic_wheel_src: Image.Image | None = None
        if png_path is not None:
            try:
                self._realistic_wheel_src = (
                    Image.open(png_path).convert("RGBA").resize((174, 174), Image.Resampling.LANCZOS)
                )
            except Exception:
                self._realistic_wheel_src = None
        self._wheel_photo: ImageTk.PhotoImage | None = None

        self._nav_buttons: dict[str, RoundedButton] = {}
        self._btn_chips: dict[int, tuple[tk.Canvas, int, int, str, str, str]] = {}
        self._last_presets_version = 0
        self._suppress_map_save = False
        self.driver_card: RoundedCard | None = None
        self.driver_lbl: tk.Label | None = None
        self.install_btn: RoundedButton | None = None
        self.fixes_install_btn: RoundedButton | None = None
        self.fixes_fw_btn: RoundedButton | None = None
        self.fixes_update_lbl: tk.Label | None = None
        self.fixes_check_update_btn: RoundedButton | None = None
        self.fixes_auto_update_btn: RoundedButton | None = None
        self.sidebar_update_btn: RoundedButton | None = None
        self._checking_updates = False
        self._available_release: ReleaseInfo | None = None
        self._update_dialog: tk.Toplevel | None = None

        self.worker.start(allow_monitor_fallback=True)
        self._build_layout()
        self.root.protocol("WM_DELETE_WINDOW", self._on_close)
        self._schedule_tick()
        self.root.after(1200, self._maybe_auto_check_updates)

    def _font(self, size: int, weight: str = "normal") -> tuple[str, int, str]:
        return (self.font_family, size, weight)

    def _build_layout(self) -> None:
        container = tk.Frame(self.root, bg=BG, padx=14, pady=14)
        container.pack(fill="both", expand=True)

        # Left-side Rounded Navigation Rail (matching Android SettingsScreen)
        sidebar_card = RoundedCard(container, SURFACE, BG, radius=18, padx=12, pady=14, width=224)
        sidebar_card.pack(side="left", fill="y")
        sidebar = sidebar_card.inner

        # Header with Lucide icon
        header_row = tk.Frame(sidebar, bg=SURFACE)
        header_row.pack(fill="x", padx=6, pady=(2, 14))
        hdr_icon = tk.Canvas(header_row, width=20, height=20, bg=SURFACE, highlightthickness=0)
        hdr_icon.pack(side="left", padx=(0, 8))
        draw_lucide_icon(hdr_icon, "gamepad-2", 0, 0, 20, ACCENT, 1.8)
        tk.Label(
            header_row,
            text="Phone Wheel",
            bg=SURFACE,
            fg=TEXT_PRIMARY,
            font=self._font(14, "bold"),
            anchor="w",
        ).pack(side="left")

        for key, title, icon in (
            ("monitor", "Monitor & Pair", "monitor"),
            ("presets", "Presets", "layers"),
            ("mapping", "CPM 2 Mapping", "sliders-horizontal"),
            ("fixes", "Setup & Fixes", "wrench"),
        ):
            btn = RoundedButton(
                sidebar,
                text=title,
                icon_name=icon,
                command=lambda k=key: self._select_tab(k),
                bg_color=SURFACE,
                fg_color=TEXT_PRIMARY,
                outer_bg=SURFACE,
                hover_bg=TONAL,
                font=self._font(10, "bold"),
                radius=10,
                height=40,
                anchor="w",
            )
            btn.pack(fill="x", pady=2)
            self._nav_buttons[key] = btn

        spacer = tk.Frame(sidebar, bg=SURFACE)
        spacer.pack(fill="both", expand=True)

        tk.Label(
            sidebar,
            text="Active preset",
            bg=SURFACE,
            fg=TEXT_SECONDARY,
            font=self._font(9),
            anchor="w",
        ).pack(fill="x", padx=4, pady=(0, 3))
        self._sidebar_preset_btn = RoundedButton(
            sidebar,
            text=self.worker.preset_manager.get_active_preset().get("name", "Arcade / GTA"),
            icon_name="layers",
            command=lambda: self._select_tab("presets"),
            bg_color=TONAL,
            fg_color=TEXT_PRIMARY,
            outer_bg=SURFACE,
            hover_bg=PRESSED_BG,
            font=self._font(9, "bold"),
            radius=10,
            height=34,
            anchor="w",
        )
        self._sidebar_preset_btn.pack(fill="x", pady=(0, 10))

        tk.Label(
            sidebar,
            text="Virtual gamepad",
            bg=SURFACE,
            fg=TEXT_SECONDARY,
            font=self._font(9),
            anchor="w",
        ).pack(fill="x", padx=4, pady=(0, 5))

        backend_row = tk.Frame(sidebar, bg=SURFACE)
        backend_row.pack(fill="x", pady=(0, 8))
        self._x360_btn = RoundedButton(
            backend_row,
            text="X360",
            command=lambda: self._switch_backend("x360"),
            bg_color=TONAL,
            fg_color=TEXT_SECONDARY,
            outer_bg=SURFACE,
            hover_bg=PRESSED_BG,
            font=self._font(10, "bold"),
            radius=10,
            height=36,
        )
        self._x360_btn.pack(side="left", fill="x", expand=True, padx=(0, 4))
        self._ds4_btn = RoundedButton(
            backend_row,
            text="DS4",
            command=lambda: self._switch_backend("ds4"),
            bg_color=TONAL,
            fg_color=TEXT_SECONDARY,
            outer_bg=SURFACE,
            hover_bg=PRESSED_BG,
            font=self._font(10, "bold"),
            radius=10,
            height=36,
        )
        self._ds4_btn.pack(side="left", fill="x", expand=True, padx=(4, 0))

        RoundedButton(
            sidebar,
            text="Reset Virtual Pad",
            icon_name="rotate-ccw",
            command=self.worker.reset_pad,
            bg_color=ACCENT_TINT,
            fg_color=ACCENT,
            outer_bg=SURFACE,
            hover_bg="#1F3454",
            font=self._font(10, "bold"),
            radius=10,
            height=40,
        ).pack(fill="x")

        ver_row = tk.Frame(sidebar, bg=SURFACE)
        ver_row.pack(fill="x", pady=(8, 0))
        tk.Label(
            ver_row,
            text=f"v{APP_VERSION}",
            bg=SURFACE,
            fg=TEXT_SECONDARY,
            font=self._font(9),
            anchor="w",
        ).pack(side="left", padx=(4, 0))
        self.sidebar_update_btn = RoundedButton(
            ver_row,
            text="Update",
            icon_name="download",
            command=self._open_available_update_dialog,
            bg_color=ACCENT_TINT,
            fg_color=ACCENT,
            outer_bg=SURFACE,
            hover_bg="#1F3454",
            font=self._font(8, "bold"),
            radius=8,
            height=24,
            width=108,
        )

        # Main Content Area
        self.content = tk.Frame(container, bg=BG)
        self.content.pack(side="left", fill="both", expand=True, padx=(16, 0))

        self.pages: dict[str, tk.Frame] = {
            "monitor": self._build_monitor_page(),
            "presets": self._build_presets_page(),
            "mapping": self._build_mapping_page(),
            "fixes": self._build_fixes_page(),
        }
        self._select_tab("monitor")
        self._refresh_backend_buttons()
        self._refresh_presets_ui()

    def _build_monitor_page(self) -> tk.Frame:
        page = tk.Frame(self.content, bg=BG)

        # ViGEmBus / Port error banner (rounded card)
        self.driver_card = RoundedCard(page, WARN_BG, BG, radius=14, padx=14, pady=10, height=62)
        d_inner = self.driver_card.inner
        self.driver_lbl = tk.Label(
            d_inner,
            text="",
            bg=WARN_BG,
            fg=WARN_FG,
            font=self._font(9, "bold"),
            anchor="w",
            justify="left",
        )
        self.driver_lbl.pack(side="left", fill="x", expand=True)

        self.install_btn = RoundedButton(
            d_inner,
            text="Install ViGEmBus",
            icon_name="download",
            command=self._start_vigembus_install,
            bg_color=ACCENT,
            fg_color="#FFFFFF",
            outer_bg=WARN_BG,
            hover_bg=ACCENT_HOVER,
            font=self._font(9, "bold"),
            radius=9,
            height=34,
        )
        self.install_btn.configure(width=152)
        self.install_btn.pack(side="right", padx=(8, 0))

        retry_btn = RoundedButton(
            d_inner,
            text="Retry",
            icon_name="refresh-cw",
            command=self._retry_driver,
            bg_color=TONAL,
            fg_color=TEXT_PRIMARY,
            outer_bg=WARN_BG,
            hover_bg=PRESSED_BG,
            font=self._font(9, "bold"),
            radius=9,
            height=34,
        )
        retry_btn.configure(width=88)
        retry_btn.pack(side="right", padx=(8, 0))

        # vJoy warning banner if detected
        if self.worker.warnings:
            warn_card = RoundedCard(page, WARN_BG, BG, radius=14, padx=14, pady=10, height=44)
            warn_card.pack(fill="x", pady=(0, 10))
            tk.Label(
                warn_card.inner,
                text="vJoy detected — CPM 2 steering can lock unless vJoy Device is disabled in Device Manager.",
                bg=WARN_BG,
                fg=WARN_FG,
                font=self._font(9, "bold"),
                anchor="w",
            ).pack(fill="x")

        # Top telemetry / pairing card
        self.top_card = RoundedCard(page, SURFACE, BG, radius=16, padx=16, pady=12, height=74)
        self.top_card.pack(fill="x", pady=(0, 12))
        self._refresh_driver_banner()

        top_inner = self.top_card.inner
        ips_text = ", ".join(self.worker.lan_ips)
        left_info = tk.Frame(top_inner, bg=SURFACE)
        left_info.pack(side="left", fill="x", expand=True)

        ip_row = tk.Frame(left_info, bg=SURFACE)
        ip_row.pack(fill="x")
        wifi_ico = tk.Canvas(ip_row, width=16, height=16, bg=SURFACE, highlightthickness=0)
        wifi_ico.pack(side="left", padx=(0, 7))
        draw_lucide_icon(wifi_ico, "wifi", 0, 0, 16, ACCENT, 1.8)
        tk.Label(
            ip_row,
            text=f"LAN IP: {ips_text}   ·   UDP Port {self.worker.port}",
            bg=SURFACE,
            fg=TEXT_PRIMARY,
            font=self._font(11, "bold"),
            anchor="w",
        ).pack(side="left")

        self.status_lbl = tk.Label(
            left_info,
            text="Waiting for phone auto-connect or QR scan...",
            bg=SURFACE,
            fg=TEXT_SECONDARY,
            font=self._font(10),
            anchor="w",
        )
        self.status_lbl.pack(fill="x", pady=(3, 0))

        code_pill = RoundedCard(top_inner, ACCENT_TINT, SURFACE, radius=12, padx=14, pady=6, width=132, height=50)
        code_pill.pack(side="right")
        tk.Label(
            code_pill.inner,
            text="Pairing Code",
            bg=ACCENT_TINT,
            fg=TEXT_SECONDARY,
            font=self._font(8),
        ).pack()
        tk.Label(
            code_pill.inner,
            text=self.worker.pairing_code,
            bg=ACCENT_TINT,
            fg=ACCENT,
            font=self._font(14, "bold"),
        ).pack()

        # Middle split: Drive Monitor (Wheel + Pedals) on left | Quick Pair QR Card on right
        mid_row = tk.Frame(page, bg=BG)
        mid_row.pack(fill="both", expand=True, pady=(0, 12))

        drive_card = RoundedCard(mid_row, SURFACE, BG, radius=16, padx=16, pady=14)
        drive_card.pack(side="left", fill="both", expand=True)

        bars_row = tk.Frame(drive_card.inner, bg=SURFACE)
        bars_row.pack(fill="both", expand=True)

        self.brake_canvas, self.brake_pct_lbl, brake_wrap = self._build_pedal_meter(
            bars_row, "Brake", "#261618", "#EF4444"
        )
        brake_wrap.pack(side="left", fill="y", padx=(0, 12))

        wheel_col = tk.Frame(bars_row, bg=SURFACE)
        wheel_col.pack(side="left", fill="both", expand=True)

        self.wheel_canvas = tk.Canvas(
            wheel_col, width=220, height=205, bg=SURFACE, highlightthickness=0
        )
        self.wheel_canvas.pack(expand=True)
        self.deg_lbl = tk.Label(
            wheel_col,
            text="0°",
            bg=SURFACE,
            fg=TEXT_PRIMARY,
            font=self._font(14, "bold"),
        )
        self.deg_lbl.pack(pady=(2, 0))
        self.gear_lbl = tk.Label(
            wheel_col,
            text="DCT · N",
            bg=SURFACE,
            fg=TEXT_SECONDARY,
            font=self._font(10, "bold"),
        )
        self.gear_lbl.pack(pady=(2, 0))

        self.gas_canvas, self.gas_pct_lbl, gas_wrap = self._build_pedal_meter(
            bars_row, "Gas", "#13241E", "#10B981"
        )
        gas_wrap.pack(side="right", fill="y", padx=(12, 0))

        # Right column: Quick Pair QR Code card
        qr_card = RoundedCard(mid_row, SURFACE, BG, radius=16, padx=14, pady=14, width=228)
        qr_card.pack(side="right", fill="y", padx=(12, 0))

        qr_hdr = tk.Frame(qr_card.inner, bg=SURFACE)
        qr_hdr.pack(fill="x", pady=(0, 8))
        qr_ico = tk.Canvas(qr_hdr, width=16, height=16, bg=SURFACE, highlightthickness=0)
        qr_ico.pack(side="left", padx=(0, 6))
        draw_lucide_icon(qr_ico, "qr-code", 0, 0, 16, ACCENT, 1.8)
        tk.Label(
            qr_hdr,
            text="Quick Pair QR",
            bg=SURFACE,
            fg=TEXT_PRIMARY,
            font=self._font(11, "bold"),
        ).pack(side="left")

        self.qr_canvas = tk.Canvas(qr_card.inner, width=176, height=176, bg=SURFACE, highlightthickness=0)
        self.qr_canvas.pack(pady=(2, 8))

        self.qr_ip_lbl = tk.Label(
            qr_card.inner,
            text="",
            bg=SURFACE,
            fg=TEXT_SECONDARY,
            font=self._font(9),
        )
        self.qr_ip_lbl.pack(pady=(0, 6))

        if len(self.worker.lan_ips) > 1:
            RoundedButton(
                qr_card.inner,
                text="Switch IP",
                icon_name="refresh-cw",
                command=self._cycle_qr_ip,
                bg_color=TONAL,
                fg_color=TEXT_PRIMARY,
                outer_bg=SURFACE,
                hover_bg=PRESSED_BG,
                font=self._font(9, "bold"),
                radius=9,
                height=32,
            ).pack(fill="x")
        else:
            tk.Label(
                qr_card.inner,
                text="Scan from Phone Wheel Setup",
                bg=SURFACE,
                fg=TEXT_SECONDARY,
                font=self._font(8),
            ).pack()

        self._render_qr_code()

        # Bottom Button Activity Chips (rounded canvas pills)
        chips_card = RoundedCard(page, SURFACE, BG, radius=16, padx=12, pady=10, height=58)
        chips_card.pack(fill="x")

        chips_row = chips_card.inner
        for name, bit, faint_bg, bright_fg in BUTTON_DEFS:
            chip = tk.Canvas(chips_row, width=1, height=34, bg=SURFACE, highlightthickness=0, bd=0)
            chip.pack(side="left", expand=True, fill="x", padx=3)
            poly_id = chip.create_polygon(0, 0, 10, 0, 10, 10, 0, 10, smooth=True, fill=faint_bg, outline="")
            txt_id = chip.create_text(10, 17, text=name, fill=bright_fg, font=self._font(9, "bold"))
            chip.bind(
                "<Configure>",
                lambda e, c=chip, pid=poly_id, tid=txt_id: self._resize_chip(c, pid, tid, e.width, e.height),
            )
            self._btn_chips[bit] = (chip, poly_id, txt_id, faint_bg, bright_fg, name)

        return page

    @staticmethod
    def _resize_chip(c: tk.Canvas, poly_id: int, txt_id: int, w: int, h: int) -> None:
        if w < 10 or h < 10:
            return
        pts = rounded_rect_points(0, 0, w - 1, h - 1, 9)
        c.coords(poly_id, *pts)
        c.coords(txt_id, w / 2.0, h / 2.0)

    def _build_pedal_meter(
        self, parent: tk.Frame, title: str, bg_tint: str, fill_color: str
    ) -> tuple[tk.Canvas, tk.Label, RoundedCard]:
        card = RoundedCard(parent, bg_tint, SURFACE, radius=14, padx=10, pady=10, width=88)
        wrap = card.inner
        pct_lbl = tk.Label(
            wrap, text="0%", bg=bg_tint, fg=TEXT_PRIMARY, font=self._font(10, "bold")
        )
        pct_lbl.pack()
        canvas = tk.Canvas(wrap, width=64, bg=bg_tint, highlightthickness=0)
        canvas.pack(fill="both", expand=True, pady=6)
        canvas._fill_color = fill_color  # type: ignore[attr-defined]
        tk.Label(
            wrap, text=title, bg=bg_tint, fg=TEXT_PRIMARY, font=self._font(10, "bold")
        ).pack()
        return canvas, pct_lbl, card

    def _build_mapping_page(self) -> tk.Frame:
        page = tk.Frame(self.content, bg=BG)
        hdr = tk.Frame(page, bg=BG)
        hdr.pack(fill="x", pady=(0, 12))
        ico = tk.Canvas(hdr, width=18, height=18, bg=BG, highlightthickness=0)
        ico.pack(side="left", padx=(0, 8))
        draw_lucide_icon(ico, "sliders-horizontal", 0, 0, 18, ACCENT, 1.8)
        tk.Label(
            hdr,
            text="CPM 2 Xbox 360 Mapping (Editable)",
            bg=BG,
            fg=TEXT_PRIMARY,
            font=self._font(14, "bold"),
            anchor="w",
        ).pack(side="left")

        card = RoundedCard(page, SURFACE, BG, radius=16, padx=14, pady=14)
        card.pack(fill="x")

        current_map = dict(
            self.worker.x360_button_map
            or {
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
        )
        self._map_vars: dict[str, tk.StringVar] = {}

        rows_meta = [
            ("handbrake", "Handbrake", "Brake slide / tap release"),
            ("handbrake_lock", "Handbrake Lock", "Hold lock modifier"),
            ("clutch", "Clutch", "Manual clutch hold"),
            ("horn", "Horn", "Vehicle horn"),
            ("lights", "Lights", "Headlights toggle (try D-Left/Up/Right)"),
            ("camera", "Camera", "Cycle view (try Back/RS/D-Down)"),
            ("engine", "Engine", "Ignition on / off"),
            ("exit_car", "Exit Car", "Exit vehicle / doors"),
            ("menu", "Menu", "Pause / options menu"),
        ]

        grid_frame = tk.Frame(card.inner, bg=SURFACE)
        grid_frame.pack(fill="x")

        for col, title in enumerate(("App Button", "Xbox 360 Output", "Action", "Test")):
            tk.Label(
                grid_frame,
                text=title,
                bg=TONAL,
                fg=TEXT_PRIMARY,
                font=self._font(9, "bold"),
                anchor="w",
                padx=10,
                pady=7,
            ).grid(row=0, column=col, sticky="nsew", padx=(0, 2), pady=(0, 4))

        def on_map_change(*_args: object) -> None:
            if self._suppress_map_save:
                return
            updated = {k: var.get() for k, var in self._map_vars.items()}
            self.worker.update_x360_mapping(updated)

        for r_idx, (key, label, desc) in enumerate(rows_meta, start=1):
            tk.Label(
                grid_frame, text=label, bg=SURFACE, fg=TEXT_PRIMARY, font=self._font(10, "bold"), anchor="w", padx=10, pady=5
            ).grid(row=r_idx, column=0, sticky="nsew")

            var = tk.StringVar(value=current_map.get(key, "XUSB_GAMEPAD_A"))
            self._map_vars[key] = var
            opt = tk.OptionMenu(grid_frame, var, *XUSB_BUTTON_CHOICES, command=lambda _v: on_map_change())
            opt.configure(
                bg=TONAL,
                fg=TEXT_PRIMARY,
                activebackground=PRESSED_BG,
                activeforeground=TEXT_PRIMARY,
                highlightthickness=0,
                bd=0,
                font=self._font(9),
            )
            opt["menu"].configure(bg=SURFACE, fg=TEXT_PRIMARY, activebackground=ACCENT, activeforeground="#FFFFFF")
            opt.grid(row=r_idx, column=1, sticky="ew", padx=4, pady=2)

            tk.Label(
                grid_frame, text=desc, bg=SURFACE, fg=TEXT_SECONDARY, font=self._font(9), anchor="w", padx=8
            ).grid(row=r_idx, column=2, sticky="nsew")

            test_btn = RoundedButton(
                grid_frame,
                text="Pulse",
                command=lambda k=key: self.worker.test_xusb_button(self._map_vars[k].get()),
                bg_color=ACCENT_TINT,
                fg_color=ACCENT,
                outer_bg=SURFACE,
                hover_bg="#1F3454",
                font=self._font(9, "bold"),
                radius=8,
                height=28,
            )
            test_btn.configure(width=72)
            test_btn.grid(row=r_idx, column=3, padx=4, pady=2)

        grid_frame.grid_columnconfigure(0, weight=1)
        grid_frame.grid_columnconfigure(1, weight=2)
        grid_frame.grid_columnconfigure(2, weight=2)

        manual_card = RoundedCard(page, SURFACE, BG, radius=16, padx=14, pady=12)
        manual_card.pack(fill="x", pady=(10, 0))
        m_inner = manual_card.inner

        m_hdr = tk.Frame(m_inner, bg=SURFACE)
        m_hdr.pack(fill="x", pady=(0, 8))
        tk.Label(
            m_hdr,
            text="Manual H-Shifter Output",
            bg=SURFACE,
            fg=TEXT_PRIMARY,
            font=self._font(11, "bold"),
        ).pack(side="left")

        sync_btn = RoundedButton(
            m_hdr,
            text="Sync N",
            command=self.worker.resync_manual_neutral,
            bg_color=ACCENT_TINT,
            fg_color=ACCENT,
            outer_bg=SURFACE,
            hover_bg="#1F3454",
            font=self._font(9, "bold"),
            radius=8,
            height=28,
        )
        sync_btn.configure(width=78)
        sync_btn.pack(side="right")

        mode_row = tk.Frame(m_inner, bg=SURFACE)
        mode_row.pack(fill="x", pady=(0, 6))
        self._manual_mode_btns: dict[str, RoundedButton] = {}
        mode_defs = [
            ("seq_pulse", "Xbox RS Shift Sync"),
            ("keys_hold", "Key Hold (H-Gate)"),
            ("keys_tap", "Direct Key Tap"),
        ]
        for idx, (m_key, m_label) in enumerate(mode_defs):
            btn = RoundedButton(
                mode_row,
                text=m_label,
                command=lambda k=m_key: self._select_manual_mode(k),
                bg_color=TONAL,
                fg_color=TEXT_PRIMARY,
                outer_bg=SURFACE,
                hover_bg=PRESSED_BG,
                font=self._font(9, "bold"),
                radius=8,
                height=32,
            )
            btn.pack(side="left", fill="x", expand=True, padx=(0 if idx == 0 else 4, 0 if idx == 2 else 4))
            self._manual_mode_btns[m_key] = btn

        self._refresh_manual_mode_buttons()

        tk.Label(
            m_inner,
            text="Uses virtual RS Up/Down pulses for CPM 2 / controllers, or hardware-scan keys (R, 1–8) for sim games.",
            bg=SURFACE,
            fg=TEXT_SECONDARY,
            font=self._font(9),
            anchor="w",
        ).pack(fill="x")
        return page

    def _build_presets_page(self) -> tk.Frame:
        page = tk.Frame(self.content, bg=BG)
        hdr = tk.Frame(page, bg=BG)
        hdr.pack(fill="x", pady=(0, 12))
        ico = tk.Canvas(hdr, width=18, height=18, bg=BG, highlightthickness=0)
        ico.pack(side="left", padx=(0, 8))
        draw_lucide_icon(ico, "layers", 0, 0, 18, ACCENT, 1.8)
        tk.Label(
            hdr,
            text="Driving Presets (2-Way Wi-Fi Sync)",
            bg=BG,
            fg=TEXT_PRIMARY,
            font=self._font(14, "bold"),
            anchor="w",
        ).pack(side="left")

        top_card = RoundedCard(page, SURFACE, BG, radius=16, padx=14, pady=12)
        top_card.pack(fill="x", pady=(0, 12))
        t_inner = top_card.inner

        top_row = tk.Frame(t_inner, bg=SURFACE)
        top_row.pack(fill="x")
        left_col = tk.Frame(top_row, bg=SURFACE)
        left_col.pack(side="left", fill="x", expand=True)
        title_row = tk.Frame(left_col, bg=SURFACE, cursor="hand2")
        title_row.pack(fill="x")
        self._preset_active_title = tk.Label(
            title_row,
            text="Arcade / GTA",
            bg=SURFACE,
            fg=TEXT_PRIMARY,
            font=self._font(13, "bold"),
            anchor="w",
            cursor="hand2",
        )
        self._preset_active_title.pack(side="left")
        edit_ico = tk.Canvas(title_row, width=14, height=14, bg=SURFACE, highlightthickness=0, cursor="hand2")
        edit_ico.pack(side="left", padx=(6, 0))
        draw_lucide_icon(edit_ico, "pencil", 0, 0, 14, TEXT_SECONDARY, 1.8)
        for w_item in (title_row, self._preset_active_title, edit_ico):
            w_item.bind("<Button-1>", lambda _e: self._pc_rename_active_preset())
        self._preset_active_sub = tk.Label(
            left_col,
            text="Click name to rename · Auto-saves & syncs with Android.",
            bg=SURFACE,
            fg=TEXT_SECONDARY,
            font=self._font(9),
            anchor="w",
        )
        self._preset_active_sub.pack(fill="x", pady=(2, 0))

        btn_row = tk.Frame(top_row, bg=SURFACE)
        btn_row.pack(side="right")
        new_btn = RoundedButton(
            btn_row,
            text="New Preset",
            icon_name="plus",
            command=self._pc_create_preset,
            bg_color=ACCENT,
            fg_color="#FFFFFF",
            outer_bg=SURFACE,
            hover_bg=ACCENT_HOVER,
            font=self._font(9, "bold"),
            radius=9,
            height=34,
        )
        new_btn.configure(width=118)
        new_btn.pack(side="left", padx=(0, 6))

        self._dup_preset_btn = RoundedButton(
            btn_row,
            text="Duplicate 'Arcade / GTA'",
            icon_name="copy",
            command=self._pc_duplicate_active,
            bg_color=TONAL,
            fg_color=TEXT_PRIMARY,
            outer_bg=SURFACE,
            hover_bg=PRESSED_BG,
            font=self._font(9, "bold"),
            radius=9,
            height=34,
        )
        self._dup_preset_btn.configure(width=190)
        self._dup_preset_btn.pack(side="left")

        list_card = RoundedCard(page, SURFACE, BG, radius=16, padx=14, pady=12)
        list_card.pack(fill="both", expand=True)
        self._presets_scroll_canvas = tk.Canvas(
            list_card.inner,
            bg=SURFACE,
            highlightthickness=0,
            bd=0,
        )
        scrollbar = tk.Scrollbar(
            list_card.inner,
            orient="vertical",
            command=self._presets_scroll_canvas.yview,
        )
        self._presets_scroll_canvas.configure(yscrollcommand=scrollbar.set)
        scrollbar.pack(side="right", fill="y")
        self._presets_scroll_canvas.pack(side="left", fill="both", expand=True)

        self._presets_list_frame = tk.Frame(self._presets_scroll_canvas, bg=SURFACE)
        self._presets_list_win = self._presets_scroll_canvas.create_window(
            (0, 0),
            window=self._presets_list_frame,
            anchor="nw",
        )
        self._presets_list_frame.bind(
            "<Configure>",
            lambda _e: self._presets_scroll_canvas.configure(
                scrollregion=self._presets_scroll_canvas.bbox("all")
            ),
        )
        self._presets_scroll_canvas.bind(
            "<Configure>",
            lambda e: self._presets_scroll_canvas.itemconfigure(
                self._presets_list_win, width=e.width
            ),
        )
        self._presets_scroll_canvas.bind(
            "<MouseWheel>",
            lambda e: self._presets_scroll_canvas.yview_scroll(int(-1 * (e.delta / 120)), "units"),
        )
        return page

    def _preset_summary_text(self, preset: dict[str, Any]) -> str:
        steer = preset.get("steer") or {}
        pg = preset.get("pedal_gear") or {}
        pc = preset.get("pc_mapping") or {}
        lock = int(round(float(steer.get("lock_to_lock_deg", 180))))
        mode = pg.get("gearbox_mode", "DCT")
        gear_txt = "Manual" if mode == "MANUAL" else "DCT"
        backend = str(pc.get("backend", "x360")).upper()
        kind = "Built-in" if preset.get("is_built_in") else "Custom"
        mod = " · Modified" if is_modified_builtin(preset) else ""
        return f"{lock}° · {gear_txt} · {backend} · {kind}{mod}"

    def _refresh_presets_ui(self) -> None:
        active = self.worker.preset_manager.get_active_preset()
        presets = self.worker.preset_manager.visible_presets()
        active_name = str(active.get("name", "Preset"))
        if hasattr(self, "_sidebar_preset_btn"):
            self._sidebar_preset_btn.configure_text(active_name)
        if hasattr(self, "_preset_active_title"):
            self._preset_active_title.configure(text=active_name)
            self._preset_active_sub.configure(
                text=f"{self._preset_summary_text(active)} · Click name to rename"
            )
        if hasattr(self, "_dup_preset_btn"):
            short_name = active_name if len(active_name) <= 18 else active_name[:16] + "…"
            self._dup_preset_btn.configure_text(f"Duplicate '{short_name}'")
        if hasattr(self, "_presets_list_frame"):
            for child in self._presets_list_frame.winfo_children():
                child.destroy()
            for p in presets:
                pid = str(p.get("id", ""))
                is_active = pid == active.get("id")
                row_bg = ACCENT_TINT if is_active else TONAL
                row = tk.Frame(self._presets_list_frame, bg=row_bg, padx=10, pady=8)
                row.pack(fill="x", pady=(0, 6))

                info = tk.Frame(row, bg=row_bg)
                info.pack(side="left", fill="x", expand=True)
                tk.Label(
                    info,
                    text=str(p.get("name", pid)),
                    bg=row_bg,
                    fg=ACCENT if is_active else TEXT_PRIMARY,
                    font=self._font(10, "bold"),
                    anchor="w",
                ).pack(fill="x")
                tk.Label(
                    info,
                    text=self._preset_summary_text(p),
                    bg=row_bg,
                    fg=TEXT_SECONDARY,
                    font=self._font(9),
                    anchor="w",
                ).pack(fill="x")

                actions = tk.Frame(row, bg=row_bg)
                actions.pack(side="right")

                if not is_active:
                    sel_btn = RoundedButton(
                        actions,
                        text="Activate",
                        command=lambda target_id=pid: self._pc_select_preset(target_id),
                        bg_color=ACCENT,
                        fg_color="#FFFFFF",
                        outer_bg=row_bg,
                        hover_bg=ACCENT_HOVER,
                        font=self._font(9, "bold"),
                        radius=8,
                        height=28,
                    )
                    sel_btn.configure(width=76)
                    sel_btn.pack(side="left", padx=(4, 0))
                else:
                    tk.Label(
                        actions,
                        text="Active",
                        bg=row_bg,
                        fg=ACCENT,
                        font=self._font(9, "bold"),
                        padx=8,
                    ).pack(side="left")

                if is_modified_builtin(p):
                    rst_btn = RoundedButton(
                        actions,
                        text="",
                        icon_name="rotate-ccw",
                        command=lambda target_id=pid: self.worker.reset_builtin_preset(target_id),
                        bg_color=SURFACE,
                        fg_color=TEXT_PRIMARY,
                        outer_bg=row_bg,
                        hover_bg=PRESSED_BG,
                        font=self._font(9, "bold"),
                        radius=8,
                        height=28,
                    )
                    rst_btn.configure(width=32)
                    rst_btn.pack(side="left", padx=(4, 0))

                if not p.get("is_built_in"):
                    ren_btn = RoundedButton(
                        actions,
                        text="Rename",
                        command=lambda target_id=pid, cur_name=str(p.get("name", "")): self._pc_rename_preset(target_id, cur_name),
                        bg_color=SURFACE,
                        fg_color=TEXT_PRIMARY,
                        outer_bg=row_bg,
                        hover_bg=PRESSED_BG,
                        font=self._font(9, "bold"),
                        radius=8,
                        height=28,
                    )
                    ren_btn.configure(width=70)
                    ren_btn.pack(side="left", padx=(4, 0))

                    del_btn = RoundedButton(
                        actions,
                        text="Delete",
                        command=lambda target_id=pid, cur_name=str(p.get("name", "")): self._pc_delete_preset(target_id, cur_name),
                        bg_color="#2B1719",
                        fg_color="#EF4444",
                        outer_bg=row_bg,
                        hover_bg="#3D2023",
                        font=self._font(9, "bold"),
                        radius=8,
                        height=28,
                    )
                    del_btn.configure(width=64)
                    del_btn.pack(side="left", padx=(4, 0))

        # Sync CPM 2 mapping controls with active preset without re-triggering save
        if hasattr(self, "_map_vars"):
            cur_map = self.worker.x360_button_map or {}
            self._suppress_map_save = True
            try:
                for k, var in self._map_vars.items():
                    if k in cur_map and var.get() != cur_map[k]:
                        var.set(cur_map[k])
            finally:
                self._suppress_map_save = False
        if hasattr(self, "_manual_mode_btns"):
            self._refresh_manual_mode_buttons()
        if hasattr(self, "_x360_btn"):
            self._refresh_backend_buttons()

    def _pc_select_preset(self, preset_id: str) -> None:
        self.worker.select_preset(preset_id)
        self._refresh_presets_ui()

    def _pc_create_preset(self) -> None:
        name = simpledialog.askstring("New Preset", "Enter preset name:", parent=self.root)
        if name and name.strip():
            self.worker.create_preset(name.strip(), copy_from_current=True)
            self._refresh_presets_ui()

    def _pc_duplicate_active(self) -> None:
        active = self.worker.preset_manager.get_active_preset()
        default_name = f"{active.get('name', 'Preset')} Copy"
        name = simpledialog.askstring(
            "Duplicate Preset",
            "New preset name:",
            initialvalue=default_name,
            parent=self.root,
        )
        if name and name.strip():
            self.worker.duplicate_preset(str(active["id"]), new_name=name.strip())
            self._refresh_presets_ui()

    def _pc_rename_active_preset(self) -> None:
        active = self.worker.preset_manager.get_active_preset()
        self._pc_rename_preset(str(active["id"]), str(active.get("name", "")))

    def _pc_rename_preset(self, preset_id: str, current_name: str) -> None:
        name = simpledialog.askstring(
            "Rename Preset",
            "New preset name:",
            initialvalue=current_name,
            parent=self.root,
        )
        if name and name.strip():
            self.worker.rename_preset(preset_id, name.strip())
            self._refresh_presets_ui()

    def _pc_delete_preset(self, preset_id: str, current_name: str) -> None:
        if messagebox.askyesno("Delete Preset", f"Delete preset '{current_name}'?", parent=self.root):
            self.worker.delete_preset(preset_id)
            self._refresh_presets_ui()

    def _build_fixes_page(self) -> tk.Frame:
        page = tk.Frame(self.content, bg=BG)
        hdr = tk.Frame(page, bg=BG)
        hdr.pack(fill="x", pady=(0, 12))
        ico = tk.Canvas(hdr, width=18, height=18, bg=BG, highlightthickness=0)
        ico.pack(side="left", padx=(0, 8))
        draw_lucide_icon(ico, "wrench", 0, 0, 18, ACCENT, 1.8)
        tk.Label(
            hdr,
            text="Windows Setup & CPM 2 Troubleshooting",
            bg=BG,
            fg=TEXT_PRIMARY,
            font=self._font(14, "bold"),
            anchor="w",
        ).pack(side="left")

        actions_card = RoundedCard(page, SURFACE, BG, radius=16, padx=12, pady=12, height=110)
        actions_card.pack(fill="x", pady=(0, 12))
        actions = actions_card.inner

        row1 = tk.Frame(actions, bg=SURFACE)
        row1.pack(fill="x", pady=(0, 8))
        row2 = tk.Frame(actions, bg=SURFACE)
        row2.pack(fill="x")

        self.fixes_install_btn = RoundedButton(
            row1,
            text="Install ViGEmBus 1.22.0",
            icon_name="download",
            command=self._start_vigembus_install,
            bg_color=ACCENT,
            fg_color="#FFFFFF",
            outer_bg=SURFACE,
            hover_bg=ACCENT_HOVER,
            font=self._font(9, "bold"),
            radius=10,
            height=38,
        )
        self.fixes_install_btn.pack(side="left", fill="x", expand=True, padx=(0, 4))

        self.fixes_fw_btn = RoundedButton(
            row1,
            text="Allow Firewall (UDP)",
            icon_name="shield-check",
            command=self._run_firewall_helper,
            bg_color=ACCENT_TINT,
            fg_color=ACCENT,
            outer_bg=SURFACE,
            hover_bg="#1F3454",
            font=self._font(9, "bold"),
            radius=10,
            height=38,
        )
        self.fixes_fw_btn.pack(side="left", fill="x", expand=True, padx=(4, 0))

        RoundedButton(
            row2,
            text="Open joy.cpl",
            icon_name="play",
            command=lambda: subprocess.Popen(["control", "joy.cpl"]),
            bg_color=TONAL,
            fg_color=TEXT_PRIMARY,
            outer_bg=SURFACE,
            hover_bg=PRESSED_BG,
            font=self._font(9, "bold"),
            radius=10,
            height=38,
        ).pack(side="left", fill="x", expand=True, padx=(0, 4))

        RoundedButton(
            row2,
            text="Open Device Manager",
            icon_name="info",
            command=lambda: subprocess.Popen(["mmc", "devmgmt.msc"]),
            bg_color=TONAL,
            fg_color=TEXT_PRIMARY,
            outer_bg=SURFACE,
            hover_bg=PRESSED_BG,
            font=self._font(9, "bold"),
            radius=10,
            height=38,
        ).pack(side="left", fill="x", expand=True, padx=(4, 0))

        self.fixes_status_lbl = tk.Label(
            page,
            text="",
            bg=BG,
            fg=ACCENT,
            font=self._font(9, "bold"),
            anchor="w",
        )
        self.fixes_status_lbl.pack(fill="x", pady=(0, 8))
        self._refresh_setup_button_states()

        updates_card = RoundedCard(page, SURFACE, BG, radius=16, padx=14, pady=10, height=58)
        updates_card.pack(fill="x", pady=(0, 12))
        u_inner = updates_card.inner

        u_left = tk.Frame(u_inner, bg=SURFACE)
        u_left.pack(side="left", fill="x", expand=True)
        tk.Label(
            u_left,
            text=f"App Updates · v{APP_VERSION}",
            bg=SURFACE,
            fg=TEXT_PRIMARY,
            font=self._font(10, "bold"),
            anchor="w",
        ).pack(fill="x")
        self.fixes_update_lbl = tk.Label(
            u_left,
            text="Checks GitHub Releases for PhoneWheelReceiver updates",
            bg=SURFACE,
            fg=TEXT_SECONDARY,
            font=self._font(9),
            anchor="w",
        )
        self.fixes_update_lbl.pack(fill="x")

        self.fixes_check_update_btn = RoundedButton(
            u_inner,
            text="Check Updates",
            icon_name="refresh-cw",
            command=lambda: self._start_update_check(manual=True),
            bg_color=TONAL,
            fg_color=TEXT_PRIMARY,
            outer_bg=SURFACE,
            hover_bg=PRESSED_BG,
            font=self._font(9, "bold"),
            radius=9,
            height=34,
            width=142,
        )
        self.fixes_check_update_btn.pack(side="right", padx=(6, 0))

        self.fixes_auto_update_btn = RoundedButton(
            u_inner,
            text="Auto-Check: On" if self.config.get("auto_update_check", True) else "Auto-Check: Off",
            command=self._toggle_auto_update_check,
            bg_color=ACCENT_TINT if self.config.get("auto_update_check", True) else TONAL,
            fg_color=ACCENT if self.config.get("auto_update_check", True) else TEXT_SECONDARY,
            outer_bg=SURFACE,
            hover_bg="#1F3454" if self.config.get("auto_update_check", True) else PRESSED_BG,
            font=self._font(9, "bold"),
            radius=9,
            height=34,
            width=126,
        )
        self.fixes_auto_update_btn.pack(side="right", padx=(6, 0))

        checklist_card = RoundedCard(page, SURFACE, BG, radius=16, padx=16, pady=14)
        checklist_card.pack(fill="both", expand=True)
        checklist = checklist_card.inner
        steps = [
            "1. Verify virtual Xbox 360 axis moves smoothly in joy.cpl.",
            "2. Remove/disable vJoy in Device Manager > Human Interface Devices, then reboot.",
            "3. Check CPM 2 Settings > Controls > Gamepad bindings and reset defaults.",
            "4. In Steam > CPM 2 > Properties > Controller, toggle Steam Input.",
            "5. Try launching CPM 2 through Steam Big Picture mode.",
            "6. Hide other physical gamepads with HidHide so CPM 2 sees only the virtual pad.",
            "7. Switch backend to DS4 in the left sidebar and restart CPM 2.",
            "8. Always restart CPM 2 after changing virtual gamepad drivers.",
        ]
        for step in steps:
            tk.Label(
                checklist,
                text=step,
                bg=SURFACE,
                fg=TEXT_SECONDARY,
                font=self._font(10),
                anchor="w",
                pady=4,
            ).pack(fill="x")
        return page

    def _cycle_qr_ip(self) -> None:
        self.qr_ip_index = (self.qr_ip_index + 1) % max(1, len(self.worker.lan_ips))
        self._render_qr_code()

    def _render_qr_code(self) -> None:
        ip = self.worker.lan_ips[self.qr_ip_index % len(self.worker.lan_ips)]
        payload = f"phonewheel://pair?ip={ip}&port={self.worker.port}&code={self.worker.pairing_code}"
        qr = qrcode.QRCode(border=2, box_size=1)
        qr.add_data(payload)
        qr.make(fit=True)
        matrix = qr.get_matrix()
        n = len(matrix)

        c = self.qr_canvas
        c.delete("all")
        w = 176
        pts = rounded_rect_points(0, 0, w - 1, w - 1, 14)
        c.create_polygon(*pts, smooth=True, fill="#F4F4F5", outline="")

        pad = 12
        cell = (w - pad * 2) / max(1, n)
        for r_idx, row in enumerate(matrix):
            for c_idx, val in enumerate(row):
                if val:
                    x1 = pad + c_idx * cell
                    y1 = pad + r_idx * cell
                    c.create_rectangle(x1, y1, x1 + cell + 0.4, y1 + cell + 0.4, fill="#09090B", outline="")

        self.qr_ip_lbl.configure(text=f"{ip}:{self.worker.port} · {self.worker.pairing_code}")

    def _start_vigembus_install(self) -> None:
        if self._installing_vigem:
            return
        self._installing_vigem = True
        if self.install_btn is not None:
            self.install_btn.configure_text("Downloading...")
        if self.driver_lbl is not None:
            self.driver_lbl.configure(text="Downloading ViGEmBus 1.22.0 from official GitHub release...")
        self.fixes_status_lbl.configure(text="Downloading ViGEmBus 1.22.0...")

        def worker_fn() -> None:
            installer = Path(tempfile.gettempdir()) / "ViGEmBus_1.22.0_x64_x86_arm64.exe"
            try:
                urllib.request.urlretrieve(VIGEMBUS_URL, installer)
                self.root.after(0, lambda: self._update_install_msg("Launching elevated ViGEmBus installer (accept UAC prompt)..."))
                if sys.platform == "win32":
                    ps_cmd = (
                        f"Start-Process -FilePath '{installer}' "
                        f"-ArgumentList '/passive','/norestart' -Verb RunAs -Wait"
                    )
                    res = subprocess.run(["powershell", "-NoProfile", "-Command", ps_cmd], check=False)
                    ok = self.worker.retry_driver() if res.returncode == 0 else False
                else:
                    ok = False

                def finish_ui() -> None:
                    self._installing_vigem = False
                    if self.install_btn is not None:
                        self.install_btn.configure_text("Install ViGEmBus")
                    self._refresh_backend_buttons()
                    self._refresh_driver_banner()
                    self._refresh_setup_button_states()
                    if ok:
                        self.fixes_status_lbl.configure(text="ViGEmBus 1.22.0 installed and active!")
                    else:
                        self.fixes_status_lbl.configure(
                            text="Installer finished — click Retry (or reboot once if Windows requires a restart)."
                        )

                self.root.after(0, finish_ui)
            except Exception as exc:
                def err_ui() -> None:
                    self._installing_vigem = False
                    if self.install_btn is not None:
                        self.install_btn.configure_text("Install ViGEmBus")
                    msg = f"ViGEmBus download/install failed: {exc}"
                    if self.driver_lbl is not None:
                        self.driver_lbl.configure(text=msg)
                    self.fixes_status_lbl.configure(text=msg)

                self.root.after(0, err_ui)

        threading.Thread(target=worker_fn, daemon=True).start()

    @staticmethod
    def _is_firewall_rule_present(port: int) -> bool:
        if sys.platform != "win32":
            return False
        try:
            proc = subprocess.run(
                ["netsh", "advfirewall", "firewall", "show", "rule", f"name=Phone Wheel UDP {port}"],
                capture_output=True,
                text=True,
                timeout=3,
                check=False,
            )
            return proc.returncode == 0
        except (OSError, subprocess.SubprocessError):
            return False

    def _refresh_setup_button_states(self) -> None:
        if self.fixes_install_btn is not None:
            if self.worker.driver_error is None:
                self.fixes_install_btn.set_enabled(
                    False,
                    text="ViGEmBus Active",
                    icon_name="circle-check",
                    bg_color="#13241E",
                    fg_color="#10B981",
                )
            elif not self._installing_vigem:
                self.fixes_install_btn.set_enabled(
                    True,
                    text="Install ViGEmBus 1.22.0",
                    icon_name="download",
                    bg_color=ACCENT,
                    fg_color="#FFFFFF",
                )

        if self.fixes_fw_btn is not None:
            if self._is_firewall_rule_present(self.worker.port):
                self.fixes_fw_btn.set_enabled(
                    False,
                    text="Firewall Allowed",
                    icon_name="circle-check",
                    bg_color="#13241E",
                    fg_color="#10B981",
                )
            else:
                self.fixes_fw_btn.set_enabled(
                    True,
                    text="Allow Firewall (UDP)",
                    icon_name="shield-check",
                    bg_color=ACCENT_TINT,
                    fg_color=ACCENT,
                )

    def _run_firewall_helper(self) -> None:
        rule_cmd = (
            f'netsh advfirewall firewall add rule name="Phone Wheel UDP {self.worker.port}" '
            f'dir=in action=allow protocol=UDP localport={self.worker.port} profile=private,public'
        )
        encoded = base64.b64encode(rule_cmd.encode("utf-16-le")).decode("ascii")
        self.fixes_status_lbl.configure(
            text=f"Waiting for UAC prompt to allow UDP {self.worker.port} (Private + Public)..."
        )

        def fw_worker() -> None:
            if sys.platform != "win32":
                return
            ps_launch = (
                f"Start-Process -FilePath 'powershell.exe' "
                f"-ArgumentList '-NoProfile','-EncodedCommand','{encoded}' -Verb RunAs -Wait"
            )
            res = subprocess.run(["powershell", "-NoProfile", "-Command", ps_launch], check=False)

            def done_ui() -> None:
                self._refresh_setup_button_states()
                if self._is_firewall_rule_present(self.worker.port):
                    self.fixes_status_lbl.configure(
                        text=f"Firewall rule 'Phone Wheel UDP {self.worker.port}' enabled for Private + Public."
                    )
                elif res.returncode != 0:
                    self.fixes_status_lbl.configure(text="Firewall rule cancelled or failed UAC.")

            self.root.after(0, done_ui)

        threading.Thread(target=fw_worker, daemon=True).start()

    def _select_tab(self, key: str) -> None:
        self.active_tab = key
        for k, page in self.pages.items():
            if k == key:
                page.pack(fill="both", expand=True)
            else:
                page.pack_forget()
        for k, btn in self._nav_buttons.items():
            if k == key:
                btn.configure_style(ACCENT_TINT, ACCENT, "#1F3454")
            else:
                btn.configure_style(SURFACE, TEXT_PRIMARY, TONAL)

    def _switch_backend(self, name: str) -> None:
        self.worker.switch_backend(name)
        self._refresh_backend_buttons()
        self._refresh_driver_banner()
        self._refresh_setup_button_states()

    def _retry_driver(self) -> None:
        self.worker.retry_driver()
        self._refresh_backend_buttons()
        self._refresh_driver_banner()
        self._refresh_setup_button_states()

    def _refresh_driver_banner(self) -> None:
        if self.driver_card is None or self.driver_lbl is None:
            return
        err = self.worker.bind_error or self.worker.driver_error
        if err:
            self.driver_lbl.configure(text=err)
            if not self.driver_card.winfo_ismapped():
                self.driver_card.pack(fill="x", pady=(0, 10), before=self.top_card)
        else:
            self.driver_card.pack_forget()

    def _update_install_msg(self, text: str) -> None:
        if self.driver_lbl is not None:
            self.driver_lbl.configure(text=text)
        self.fixes_status_lbl.configure(text=text)

    def _refresh_backend_buttons(self) -> None:
        current = self.worker.backend_name
        self._x360_btn.configure_style(
            ACCENT if current == "x360" else TONAL,
            "#FFFFFF" if current == "x360" else TEXT_SECONDARY,
            ACCENT_HOVER if current == "x360" else PRESSED_BG,
        )
        self._ds4_btn.configure_style(
            ACCENT if current == "ds4" else TONAL,
            "#FFFFFF" if current == "ds4" else TEXT_SECONDARY,
            ACCENT_HOVER if current == "ds4" else PRESSED_BG,
        )

    def _select_manual_mode(self, mode: str) -> None:
        self.worker.set_manual_output_mode(mode)
        self._refresh_manual_mode_buttons()

    def _refresh_manual_mode_buttons(self) -> None:
        current = self.worker.gear_translator.output_mode
        for k, btn in self._manual_mode_btns.items():
            active = k == current
            btn.configure_style(
                ACCENT if active else TONAL,
                "#FFFFFF" if active else TEXT_SECONDARY,
                ACCENT_HOVER if active else PRESSED_BG,
            )

    def _draw_wheel(self, angle_deg: float) -> None:
        c = self.wheel_canvas
        c.delete("all")
        cx, cy = 110.0, 102.0
        r = 76.0

        if self.wheel_style == "realistic" and self._realistic_wheel_src is not None:
            rotated = self._realistic_wheel_src.rotate(-angle_deg, resample=Image.Resampling.BILINEAR)
            self._wheel_photo = ImageTk.PhotoImage(rotated)
            c.create_image(cx, cy, image=self._wheel_photo)
            return

        rad = math.radians(angle_deg)
        cos_a = math.cos(rad)
        sin_a = math.sin(rad)

        def rot(x: float, y: float) -> tuple[float, float]:
            return cx + x * cos_a - y * sin_a, cy + x * sin_a + y * cos_a

        if self.wheel_style == "simple":
            s1, s2 = rot(-r, 0), rot(r, 0)
            v1, v2 = rot(0, 0), rot(0, r)
            c.create_line(*s1, *s2, fill="#2B2C34", width=13)
            c.create_line(*v1, *v2, fill="#2B2C34", width=13)
            c.create_oval(cx - r, cy - r, cx + r, cy + r, outline="#3E404B", width=15)
            m1, m2 = rot(0, -r - 7), rot(0, -r + 7)
            c.create_line(*m1, *m2, fill=ACCENT, width=5)
            c.create_oval(cx - r * 0.23, cy - r * 0.23, cx + r * 0.23, cy + r * 0.23, fill="#1A1B20", outline="")
            return

        # Horizontal spoke bar
        p1, p2, p3, p4 = rot(-r * 0.9, -9), rot(r * 0.9, -9), rot(r * 0.9, 9), rot(-r * 0.9, 9)
        c.create_polygon(*p1, *p2, *p3, *p4, fill="#1E1F25", outline="")

        # Brushed-silver V lower spoke
        v_pts = [
            rot(-r * 0.46, 10),
            rot(-r * 0.24, r * 0.86),
            rot(r * 0.24, r * 0.86),
            rot(r * 0.46, 10),
            rot(r * 0.30, 10),
            rot(r * 0.14, r * 0.66),
            rot(-r * 0.14, r * 0.66),
            rot(-r * 0.30, 10),
        ]
        c.create_polygon(*[coord for pt in v_pts for coord in pt], fill="#757B87", outline="")

        # Continuous outer wheel rim + seam ring
        c.create_oval(cx - r, cy - r, cx + r, cy + r, outline="#3E4049", width=16)
        c.create_oval(cx - r + 4, cy - r + 4, cx + r - 4, cy + r - 4, outline="#23242B", width=2)

        # 12-o'clock accent marker
        m1, m2 = rot(0, -r - 7), rot(0, -r + 7)
        c.create_line(*m1, *m2, fill=ACCENT, width=5)

        # Contoured center horn pad + generic hex center-lock cap (non-trademarked)
        pad_pts = [
            rot(-r * 0.34, -r * 0.34),
            rot(r * 0.34, -r * 0.34),
            rot(r * 0.42, 4),
            rot(r * 0.24, r * 0.44),
            rot(-r * 0.24, r * 0.44),
            rot(-r * 0.42, 4),
        ]
        c.create_polygon(*[coord for pt in pad_pts for coord in pt], fill="#212229", outline="#343640", width=2)

        cap_r = r * 0.21
        hex_pts = []
        for i in range(6):
            a = math.radians(i * 60 - 30)
            hex_pts.append(rot(cap_r * math.cos(a), cap_r * math.sin(a)))
        c.create_polygon(*[coord for pt in hex_pts for coord in pt], fill="#17181D", outline="#757B87", width=2)
        c.create_oval(cx - cap_r * 0.34, cy - cap_r * 0.34, cx + cap_r * 0.34, cy + cap_r * 0.34, outline=ACCENT, width=2)
        c.create_oval(cx - 2, cy - 2, cx + 2, cy + 2, fill=TEXT_PRIMARY, outline="")

    def _draw_pedal(self, canvas: tk.Canvas, pct_lbl: tk.Label, raw_val: float) -> None:
        frac = max(0.0, min(1.0, raw_val / 255.0))
        pct_lbl.configure(text=f"{round(frac * 100)}%")
        canvas.delete("all")
        w = max(1, canvas.winfo_width())
        h = max(1, canvas.winfo_height())
        fill_h = h * frac
        if fill_h > 1:
            pts = rounded_rect_points(0, max(0.0, h - fill_h), w - 1, h - 1, 8)
            canvas.create_polygon(
                *pts,
                smooth=True,
                fill=canvas._fill_color,  # type: ignore[attr-defined]
                outline="",
            )

    def _schedule_tick(self) -> None:
        snap: ReceiverSnapshot = self.worker.get_snapshot()
        if snap.presets_version != self._last_presets_version:
            self._last_presets_version = snap.presets_version
            self._refresh_presets_ui()
        norm = snap.steer / 32767.0 if snap.steer >= 0 else snap.steer / 32768.0
        target_deg = norm * 90.0
        delta_deg = abs(target_deg - self._prev_target_deg)
        if delta_deg > 0.08 or abs(target_deg) >= 1.8:
            self.visual_angle_deg = target_deg
        else:
            self.visual_angle_deg += (target_deg - self.visual_angle_deg) * 0.18
            if abs(target_deg - self.visual_angle_deg) < 0.15:
                self.visual_angle_deg = target_deg
        self._prev_target_deg = target_deg

        # Inactive reset lerp on desktop pedals cleanly matching Android
        if snap.brake > 0 and snap.brake != self._prev_brake_raw or snap.brake >= 3:
            self._ui_brake_val = float(snap.brake)
        else:
            self._ui_brake_val += (float(snap.brake) - self._ui_brake_val) * 0.22
            if abs(float(snap.brake) - self._ui_brake_val) < 0.5:
                self._ui_brake_val = float(snap.brake)
        self._prev_brake_raw = snap.brake

        if snap.gas > 0 and snap.gas != self._prev_gas_raw or snap.gas >= 3:
            self._ui_gas_val = float(snap.gas)
        else:
            self._ui_gas_val += (float(snap.gas) - self._ui_gas_val) * 0.22
            if abs(float(snap.gas) - self._ui_gas_val) < 0.5:
                self._ui_gas_val = float(snap.gas)
        self._prev_gas_raw = snap.gas

        if snap.failsafe_tripped:
            if self.worker.bind_error:
                self.status_lbl.configure(text=self.worker.bind_error, fg=WARN_FG)
            elif self.worker.driver_error:
                self.status_lbl.configure(
                    text="Monitor-only mode (click Install ViGEmBus above for Xbox 360 or PS4 output)",
                    fg=WARN_FG,
                )
            else:
                self.status_lbl.configure(
                    text="Waiting for phone auto-connect or QR scan (pad neutral)", fg=TEXT_SECONDARY
                )
        else:
            paired = snap.paired_ip or "connected"
            mode_tag = "Gamepad Mode" if snap.gamepad_mode else "Wheel Mode"
            self.status_lbl.configure(
                text=f"{mode_tag} · {paired} · {snap.hz:.1f} Hz · jitter {snap.jitter_ms:.1f} ms",
                fg=TEXT_PRIMARY,
            )

        if snap.wheel_style != self.wheel_style:
            self.wheel_style = snap.wheel_style

        self._draw_wheel(self.visual_angle_deg)
        rounded_deg = round(self.visual_angle_deg)
        if snap.gamepad_mode:
            lx_pct = round((snap.lx / 32767.0 if snap.lx >= 0 else snap.lx / 32768.0) * 100)
            ly_pct = round((snap.ly / 32767.0 if snap.ly >= 0 else snap.ly / 32768.0) * 100)
            self.deg_lbl.configure(text=f"LX {lx_pct:+d}%  LY {ly_pct:+d}%")
            self.gear_lbl.configure(text="Gamepad Mode", fg=TEXT_SECONDARY)
        else:
            self.deg_lbl.configure(
                text=f"+{rounded_deg}°" if rounded_deg > 0 else f"{rounded_deg}°"
            )
            if snap.manual_gear_mode:
                g_str = "R" if snap.manual_gear == -1 else ("N" if snap.manual_gear == 0 else str(snap.manual_gear))
                g_col = "#F59E0B" if snap.manual_gear == -1 else (ACCENT if snap.manual_gear > 0 else TEXT_SECONDARY)
                self.gear_lbl.configure(text=f"M/T {snap.manual_gear_count}-Spd · {g_str}", fg=g_col)
            else:
                s_str = "Shift +" if snap.shift > 0 else ("Shift -" if snap.shift < 0 else "Idle")
                s_col = ACCENT if snap.shift != 0 else TEXT_SECONDARY
                self.gear_lbl.configure(text=f"DCT · {s_str}", fg=s_col)
        self._draw_pedal(self.brake_canvas, self.brake_pct_lbl, self._ui_brake_val)
        self._draw_pedal(self.gas_canvas, self.gas_pct_lbl, self._ui_gas_val)

        gp_highlight = {
            BTN_HANDBRAKE: GP_B,
            BTN_HANDBRAKE_LOCK: GP_LB,
            BTN_CLUTCH: GP_RB,
            BTN_HORN: GP_LS,
            BTN_ENGINE: GP_X,
            BTN_EXIT_CAR: GP_Y,
            BTN_CAMERA: GP_BACK,
            BTN_MENU: GP_START,
            BTN_LIGHTS: GP_A,
        }
        for bit, (chip, poly_id, txt_id, faint_bg, bright_fg, _name) in self._btn_chips.items():
            check_bit = gp_highlight.get(bit, bit) if snap.gamepad_mode else bit
            if snap.buttons & check_bit:
                chip.itemconfigure(poly_id, fill=bright_fg)
                chip.itemconfigure(txt_id, fill=BG)
            else:
                chip.itemconfigure(poly_id, fill=faint_bg)
                chip.itemconfigure(txt_id, fill=bright_fg)

        self.root.after(16, self._schedule_tick)

    def _maybe_auto_check_updates(self) -> None:
        if not bool(self.config.get("auto_update_check", True)):
            return
        last_ts = float(self.config.get("last_update_check_ts", 0.0) or 0.0)
        if time.time() - last_ts < AUTO_CHECK_INTERVAL_SEC:
            return
        self._start_update_check(manual=False)

    def _toggle_auto_update_check(self) -> None:
        enabled = not bool(self.config.get("auto_update_check", True))
        self.config["auto_update_check"] = enabled
        save_config_keys({"auto_update_check": enabled})
        if self.fixes_auto_update_btn is not None:
            self.fixes_auto_update_btn.configure_text("Auto-Check: On" if enabled else "Auto-Check: Off")
            self.fixes_auto_update_btn.configure_style(
                ACCENT_TINT if enabled else TONAL,
                ACCENT if enabled else TEXT_SECONDARY,
                "#1F3454" if enabled else PRESSED_BG,
            )

    def _start_update_check(self, manual: bool) -> None:
        if self._checking_updates:
            return
        self._checking_updates = True
        if self.fixes_check_update_btn is not None:
            self.fixes_check_update_btn.set_enabled(False, text="Checking...")
        if self.fixes_update_lbl is not None and manual:
            self.fixes_update_lbl.configure(text="Checking GitHub Releases...", fg=TEXT_SECONDARY)

        def worker_fn() -> None:
            result = fetch_latest_release(current_version=APP_VERSION)
            self.root.after(0, lambda: self._handle_update_check_result(result, manual))

        threading.Thread(target=worker_fn, daemon=True).start()

    def _handle_update_check_result(self, result: UpdateCheckResult, manual: bool) -> None:
        self._checking_updates = False
        if self.fixes_check_update_btn is not None:
            self.fixes_check_update_btn.set_enabled(
                True,
                text="Check Updates",
                icon_name="refresh-cw",
                bg_color=TONAL,
                fg_color=TEXT_PRIMARY,
            )

        if result.status == "update_available" and result.release is not None:
            now_ts = time.time()
            self.config["last_update_check_ts"] = now_ts
            save_config_keys({"last_update_check_ts": now_ts})
            self._available_release = result.release
            if self.fixes_update_lbl is not None:
                self.fixes_update_lbl.configure(
                    text=f"Update available: {result.release.tag_name}",
                    fg=ACCENT,
                )
            if self.sidebar_update_btn is not None:
                self.sidebar_update_btn.configure_text(result.release.tag_name)
                if not self.sidebar_update_btn.winfo_ismapped():
                    self.sidebar_update_btn.pack(side="right", padx=(4, 0))
            skipped = str(self.config.get("skipped_update_version", "") or "")
            if manual or result.release.tag_name != skipped:
                self._open_update_dialog(result.release)
        elif result.status == "up_to_date":
            now_ts = time.time()
            self.config["last_update_check_ts"] = now_ts
            save_config_keys({"last_update_check_ts": now_ts})
            self._available_release = None
            if self.sidebar_update_btn is not None and self.sidebar_update_btn.winfo_ismapped():
                self.sidebar_update_btn.pack_forget()
            if self.fixes_update_lbl is not None:
                self.fixes_update_lbl.configure(
                    text=f"Up to date (latest: {result.latest_tag})",
                    fg="#34D399",
                )
        else:
            if manual and self.fixes_update_lbl is not None:
                self.fixes_update_lbl.configure(
                    text=result.error_message or "Unable to check for updates.",
                    fg=WARN_FG,
                )

    def _open_available_update_dialog(self) -> None:
        if self._available_release is not None:
            self._open_update_dialog(self._available_release)

    def _open_update_dialog(self, release: ReleaseInfo) -> None:
        if self._update_dialog is not None and self._update_dialog.winfo_exists():
            self._update_dialog.lift()
            self._update_dialog.focus_force()
            return

        is_frozen = bool(getattr(sys, "frozen", False))
        dlg = tk.Toplevel(self.root)
        self._update_dialog = dlg
        dlg.title(f"Phone Wheel Update · {release.tag_name}")
        dlg.configure(bg=BG)
        dlg.resizable(False, False)
        dlg.transient(self.root)
        dlg.grab_set()
        apply_windows_rounded_frame(dlg)

        w, h = 480, 390
        self.root.update_idletasks()
        x = self.root.winfo_rootx() + max(0, (self.root.winfo_width() - w) // 2)
        y = self.root.winfo_rooty() + max(0, (self.root.winfo_height() - h) // 2)
        dlg.geometry(f"{w}x{h}+{x}+{y}")

        outer = tk.Frame(dlg, bg=BG, padx=16, pady=16)
        outer.pack(fill="both", expand=True)

        card = RoundedCard(outer, SURFACE, BG, radius=16, padx=16, pady=14)
        card.pack(fill="both", expand=True)
        inner = card.inner

        tk.Label(
            inner,
            text="Update Available",
            bg=SURFACE,
            fg=TEXT_PRIMARY,
            font=self._font(14, "bold"),
            anchor="w",
        ).pack(fill="x")

        size_str = format_bytes_mb(release.size_bytes)
        meta_parts = [f"v{APP_VERSION}  ->  {release.tag_name}"]
        if size_str:
            meta_parts.append(size_str)
        if not is_frozen:
            meta_parts.append("Running from source")
        tk.Label(
            inner,
            text=" · ".join(meta_parts),
            bg=SURFACE,
            fg=ACCENT,
            font=self._font(10, "bold"),
            anchor="w",
            pady=4,
        ).pack(fill="x")

        notes_frame = tk.Frame(inner, bg=TONAL, padx=10, pady=8)
        notes_frame.pack(fill="both", expand=True, pady=(6, 10))
        notes_txt = tk.Text(
            notes_frame,
            bg=TONAL,
            fg=TEXT_SECONDARY,
            font=self._font(9),
            relief="flat",
            highlightthickness=0,
            wrap="word",
            height=9,
        )
        notes_txt.insert("1.0", release.release_notes or f"Phone Wheel {release.tag_name} is ready.")
        notes_txt.configure(state="disabled")
        notes_txt.pack(fill="both", expand=True)

        progress_canvas = tk.Canvas(inner, height=8, bg=TONAL, highlightthickness=0, bd=0)
        progress_canvas.pack(fill="x", pady=(0, 6))
        status_lbl = tk.Label(
            inner,
            text=(
                f"Ready to download {release.asset_name}"
                if is_frozen
                else "Source mode: download the .exe or open the GitHub Release page."
            ),
            bg=SURFACE,
            fg=TEXT_SECONDARY,
            font=self._font(9),
            anchor="w",
        )
        status_lbl.pack(fill="x", pady=(0, 10))

        def draw_progress(frac: float) -> None:
            if not dlg.winfo_exists():
                return
            progress_canvas.delete("all")
            pw = max(1, progress_canvas.winfo_width())
            ph = max(1, progress_canvas.winfo_height())
            fill_w = max(0.0, min(1.0, frac)) * pw
            if fill_w > 1:
                progress_canvas.create_rectangle(0, 0, fill_w, ph, fill=ACCENT, outline="")

        btn_row = tk.Frame(inner, bg=SURFACE)
        btn_row.pack(fill="x")

        cancel_event = threading.Event()
        downloading_state = {"active": False}

        def close_dialog() -> None:
            if downloading_state["active"]:
                cancel_event.set()
            if dlg.winfo_exists():
                dlg.grab_release()
                dlg.destroy()
            self._update_dialog = None

        def skip_version() -> None:
            self.config["skipped_update_version"] = release.tag_name
            save_config_keys({"skipped_update_version": release.tag_name})
            close_dialog()

        def start_download() -> None:
            if downloading_state["active"]:
                return
            downloading_state["active"] = True
            primary_btn.set_enabled(False, text="Downloading...")
            skip_btn.set_enabled(False)
            later_btn.configure_text("Cancel")
            status_lbl.configure(text=f"Downloading {release.asset_name}...", fg=TEXT_SECONDARY)

            def dl_worker() -> None:
                try:
                    dest_dir = Path.home() / "Downloads" if not is_frozen else None

                    def on_prog(done: int, total: int) -> None:
                        frac = (done / total) if total > 0 else 0.0
                        msg = (
                            f"Downloading... {round(frac * 100)}% ({format_bytes_mb(done)} / {format_bytes_mb(total)})"
                            if total > 0
                            else f"Downloading... {format_bytes_mb(done)}"
                        )
                        self.root.after(0, lambda f=frac, m=msg: (draw_progress(f), status_lbl.configure(text=m)))

                    downloaded_path = download_and_verify_exe(
                        release=release,
                        dest_dir=dest_dir,
                        current_version=APP_VERSION,
                        progress_cb=on_prog,
                        cancel_event=cancel_event,
                    )

                    def on_done() -> None:
                        downloading_state["active"] = False
                        if is_frozen:
                            status_lbl.configure(text="Applying update and restarting...", fg="#34D399")
                            try:
                                launch_windows_self_update(downloaded_path)
                            except Exception as exc:
                                status_lbl.configure(text=f"Restart failed: {exc}", fg=WARN_FG)
                                primary_btn.set_enabled(True, text="Retry Update")
                                later_btn.configure_text("Later")
                                return
                            close_dialog()
                            self._on_close()
                        else:
                            status_lbl.configure(
                                text=f"Saved to {downloaded_path}",
                                fg="#34D399",
                            )
                            primary_btn.set_enabled(True, text="Open Folder")
                            primary_btn.configure_command(
                                lambda p=downloaded_path: subprocess.Popen(["explorer", f"/select,{p}"])
                            )
                            skip_btn.set_enabled(True)
                            later_btn.configure_text("Close")

                    self.root.after(0, on_done)
                except UpdateCancelledError:
                    self.root.after(
                        0,
                        lambda: (
                            downloading_state.update({"active": False}),
                            draw_progress(0.0),
                            status_lbl.configure(text="Download cancelled.", fg=TEXT_SECONDARY),
                            primary_btn.set_enabled(True, text="Update & Restart" if is_frozen else "Download .exe"),
                            skip_btn.set_enabled(True),
                            later_btn.configure_text("Later"),
                        ),
                    )
                except Exception as exc:
                    self.root.after(
                        0,
                        lambda err=str(exc): (
                            downloading_state.update({"active": False}),
                            status_lbl.configure(text=f"Download failed: {err}", fg=WARN_FG),
                            primary_btn.set_enabled(True, text="Retry"),
                            skip_btn.set_enabled(True),
                            later_btn.configure_text("Later"),
                        ),
                    )

            threading.Thread(target=dl_worker, daemon=True).start()

        primary_btn = RoundedButton(
            btn_row,
            text="Update & Restart" if is_frozen else "Download .exe",
            icon_name="download",
            command=start_download,
            bg_color=ACCENT,
            fg_color="#FFFFFF",
            outer_bg=SURFACE,
            hover_bg=ACCENT_HOVER,
            font=self._font(9, "bold"),
            radius=9,
            height=36,
            width=150,
        )
        primary_btn.pack(side="right", padx=(6, 0))

        if not is_frozen:
            RoundedButton(
                btn_row,
                text="Release Page",
                command=lambda: webbrowser.open(release.html_url),
                bg_color=TONAL,
                fg_color=TEXT_PRIMARY,
                outer_bg=SURFACE,
                hover_bg=PRESSED_BG,
                font=self._font(9, "bold"),
                radius=9,
                height=36,
                width=105,
            ).pack(side="right", padx=(6, 0))

        later_btn = RoundedButton(
            btn_row,
            text="Later",
            command=close_dialog,
            bg_color=TONAL,
            fg_color=TEXT_SECONDARY,
            outer_bg=SURFACE,
            hover_bg=PRESSED_BG,
            font=self._font(9, "bold"),
            radius=9,
            height=36,
            width=76,
        )
        later_btn.pack(side="right", padx=(6, 0))

        skip_btn = RoundedButton(
            btn_row,
            text=f"Skip {release.tag_name}",
            command=skip_version,
            bg_color=SURFACE,
            fg_color=TEXT_SECONDARY,
            outer_bg=SURFACE,
            hover_bg=TONAL,
            font=self._font(9),
            radius=9,
            height=36,
            width=96,
        )
        skip_btn.pack(side="left")

        dlg.protocol("WM_DELETE_WINDOW", close_dialog)

    def _on_close(self) -> None:
        self.worker.stop()
        self.root.destroy()

    def run(self) -> int:
        self.root.mainloop()
        return 0


def run_gui(worker: ReceiverWorker, config: dict[str, Any]) -> int:
    return PhoneWheelGui(worker, config).run()
