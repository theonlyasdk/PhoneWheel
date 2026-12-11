"""Rounded container & button widgets for Tkinter matching the Android Material 3 aesthetic."""

from __future__ import annotations

import ctypes
import sys
import tkinter as tk
from typing import Callable

from lucide_icons import draw_lucide_icon


def apply_windows_rounded_frame(root: tk.Tk) -> None:
    """Enable Windows 11 dark titlebar and native rounded window corners if supported."""
    if sys.platform != "win32":
        return
    try:
        root.update_idletasks()
        hwnd = ctypes.windll.user32.GetParent(root.winfo_id()) or root.winfo_id()
        dwmapi = ctypes.windll.dwmapi
        dark = ctypes.c_int(1)
        dwmapi.DwmSetWindowAttribute(hwnd, 20, ctypes.byref(dark), ctypes.sizeof(dark))
        round_pref = ctypes.c_int(2)  # DWMWCP_ROUND
        dwmapi.DwmSetWindowAttribute(hwnd, 33, ctypes.byref(round_pref), ctypes.sizeof(round_pref))
    except Exception:
        pass


def rounded_rect_points(x1: float, y1: float, x2: float, y2: float, r: float) -> list[float]:
    """Return polygon coordinates for a smooth rounded rectangle."""
    r = min(r, max(0.0, (x2 - x1) / 2.0), max(0.0, (y2 - y1) / 2.0))
    return [
        x1 + r, y1,
        x2 - r, y1,
        x2, y1,
        x2, y1 + r,
        x2, y2 - r,
        x2, y2,
        x2 - r, y2,
        x1 + r, y2,
        x1, y2,
        x1, y2 - r,
        x1, y1 + r,
        x1, y1,
    ]


class RoundedCard(tk.Canvas):
    """Canvas-backed container with genuine rounded corners and an inner Frame."""

    def __init__(
        self,
        master: tk.Misc,
        bg_color: str,
        outer_bg: str,
        radius: int = 16,
        padx: int = 14,
        pady: int = 12,
        width: int | None = None,
        height: int | None = None,
    ) -> None:
        kwargs: dict = {"bg": outer_bg, "highlightthickness": 0, "bd": 0}
        if width is not None:
            kwargs["width"] = width
        if height is not None:
            kwargs["height"] = height
        super().__init__(master, **kwargs)
        self.bg_color = bg_color
        self.radius = radius
        self.padx = padx
        self.pady = pady
        self._explicit_height = height
        self.inner = tk.Frame(self, bg=bg_color)
        self._win_id = self.create_window(padx, pady, window=self.inner, anchor="nw")
        self._rect_id: int | None = None
        self.bind("<Configure>", self._on_resize)
        self.inner.bind("<Configure>", self._sync_height)

    def set_bg(self, new_bg: str) -> None:
        self.bg_color = new_bg
        self.inner.configure(bg=new_bg)
        self._draw(self.winfo_width(), self.winfo_height())

    def _sync_height(self, _event: tk.Event) -> None:
        if self._explicit_height is None:
            req_h = self.inner.winfo_reqheight() + self.pady * 2
            cur_h = self.winfo_height()
            if req_h > 4 and abs(req_h - cur_h) > 2:
                self.configure(height=req_h)

    def _on_resize(self, event: tk.Event) -> None:
        self._draw(event.width, event.height)

    def _draw(self, w: int, h: int) -> None:
        if w <= 2 or h <= 2:
            return
        pts = rounded_rect_points(0, 0, w - 1, h - 1, self.radius)
        if self._rect_id is not None:
            self.delete(self._rect_id)
        self._rect_id = self.create_polygon(*pts, smooth=True, fill=self.bg_color, outline="")
        self.tag_lower(self._rect_id)
        self.itemconfigure(
            self._win_id,
            width=max(1, w - self.padx * 2),
            height=max(1, h - self.pady * 2),
        )


class RoundedButton(tk.Canvas):
    """Canvas-backed rounded button with Lucide icon, text, hover, and tonal colors."""

    def __init__(
        self,
        master: tk.Misc,
        text: str,
        command: Callable[[], None],
        bg_color: str,
        fg_color: str,
        outer_bg: str,
        hover_bg: str | None = None,
        icon_name: str | None = None,
        font: tuple[str, int, str] = ("Segoe UI", 10, "bold"),
        radius: int = 10,
        height: int = 38,
        width: int = 1,
        anchor: str = "center",
        enabled: bool = True,
    ) -> None:
        super().__init__(
            master,
            width=width,
            height=height,
            bg=outer_bg,
            highlightthickness=0,
            bd=0,
            cursor="hand2" if enabled else "arrow",
        )
        self._text = text
        self._command = command
        self._bg = bg_color
        self._fg = fg_color
        self._hover_bg = hover_bg or bg_color
        self._icon_name = icon_name
        self._font = font
        self._radius = radius
        self._anchor = anchor
        self._enabled = enabled
        self._hovered = False

        self.bind("<Configure>", lambda _e: self._redraw())
        self.bind("<Enter>", lambda _e: self._set_hover(True))
        self.bind("<Leave>", lambda _e: self._set_hover(False))
        self.bind("<ButtonRelease-1>", self._on_click)

    def configure_style(self, bg_color: str, fg_color: str, hover_bg: str | None = None) -> None:
        self._bg = bg_color
        self._fg = fg_color
        self._hover_bg = hover_bg or bg_color
        self._redraw()

    def configure_text(self, text: str) -> None:
        self._text = text
        self._redraw()

    def configure_command(self, command: Callable[[], None]) -> None:
        self._command = command

    def set_enabled(
        self,
        enabled: bool,
        text: str | None = None,
        icon_name: str | None = None,
        bg_color: str | None = None,
        fg_color: str | None = None,
    ) -> None:
        self._enabled = enabled
        if not enabled:
            self._hovered = False
        if text is not None:
            self._text = text
        if icon_name is not None:
            self._icon_name = icon_name
        if bg_color is not None:
            self._bg = bg_color
        if fg_color is not None:
            self._fg = fg_color
        self.configure(cursor="hand2" if enabled else "arrow")
        self._redraw()

    def _set_hover(self, hovering: bool) -> None:
        if not self._enabled:
            self._hovered = False
            return
        self._hovered = hovering
        self._redraw()

    def _on_click(self, event: tk.Event) -> None:
        if not self._enabled:
            return
        if 0 <= event.x <= self.winfo_width() and 0 <= event.y <= self.winfo_height():
            self._command()

    def _redraw(self) -> None:
        self.delete("all")
        w = max(40, self.winfo_width())
        h = max(28, self.winfo_height())
        fill = self._hover_bg if (self._hovered and self._enabled) else self._bg
        pts = rounded_rect_points(0, 0, w - 1, h - 1, self._radius)
        self.create_polygon(*pts, smooth=True, fill=fill, outline="")

        icon_size = 15.0
        if self._anchor == "w":
            x_cursor = 14.0
            if self._icon_name:
                draw_lucide_icon(
                    self, self._icon_name, x_cursor, (h - icon_size) / 2.0, icon_size, self._fg, 1.75
                )
                x_cursor += icon_size + 10.0
            self.create_text(
                x_cursor, h / 2.0, text=self._text, fill=self._fg, font=self._font, anchor="w"
            )
        else:
            cx = w / 2.0
            if self._icon_name:
                if not self._text:
                    ix = max(4.0, cx - icon_size / 2.0)
                    draw_lucide_icon(
                        self, self._icon_name, ix, (h - icon_size) / 2.0, icon_size, self._fg, 1.75
                    )
                else:
                    est_text_w = len(self._text) * 6.8
                    total_w = icon_size + 7.0 + est_text_w
                    ix = max(10.0, cx - total_w / 2.0)
                    draw_lucide_icon(
                        self, self._icon_name, ix, (h - icon_size) / 2.0, icon_size, self._fg, 1.75
                    )
                    self.create_text(
                        ix + icon_size + 7.0,
                        h / 2.0,
                        text=self._text,
                        fill=self._fg,
                        font=self._font,
                        anchor="w",
                    )
            else:
                self.create_text(cx, h / 2.0, text=self._text, fill=self._fg, font=self._font, anchor="center")
