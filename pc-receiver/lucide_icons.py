"""Lightweight pure-Python Lucide SVG renderer for Tkinter Canvas."""

from __future__ import annotations

import math
import re
import sys
import tkinter as tk
import xml.etree.ElementTree as ET
from pathlib import Path

_BASE_DIR = Path(getattr(sys, "_MEIPASS", Path(__file__).resolve().parent))
ASSETS_DIR = _BASE_DIR / "assets" / "lucide"
_TOKEN_RE = re.compile(r"[MmLlHhVvCcQqAaZz]|[-+]?(?:\d*\.\d+|\d+)(?:[eE][-+]?\d+)?")


def _sample_cubic(
    p0: tuple[float, float],
    p1: tuple[float, float],
    p2: tuple[float, float],
    p3: tuple[float, float],
    steps: int = 8,
) -> list[tuple[float, float]]:
    pts = []
    for i in range(1, steps + 1):
        t = i / steps
        mt = 1.0 - t
        x = (mt**3) * p0[0] + 3 * (mt**2) * t * p1[0] + 3 * mt * (t**2) * p2[0] + (t**3) * p3[0]
        y = (mt**3) * p0[1] + 3 * (mt**2) * t * p1[1] + 3 * mt * (t**2) * p2[1] + (t**3) * p3[1]
        pts.append((x, y))
    return pts


def _sample_quad(
    p0: tuple[float, float],
    p1: tuple[float, float],
    p2: tuple[float, float],
    steps: int = 6,
) -> list[tuple[float, float]]:
    pts = []
    for i in range(1, steps + 1):
        t = i / steps
        mt = 1.0 - t
        x = (mt**2) * p0[0] + 2 * mt * t * p1[0] + (t**2) * p2[0]
        y = (mt**2) * p0[1] + 2 * mt * t * p1[1] + (t**2) * p2[1]
        pts.append((x, y))
    return pts


def _sample_arc(
    p0: tuple[float, float],
    rx: float,
    ry: float,
    x_rot_deg: float,
    large_arc: int,
    sweep: int,
    p1: tuple[float, float],
    steps: int = 14,
) -> list[tuple[float, float]]:
    """SVG elliptical arc to polyline approximation."""
    if rx == 0 or ry == 0 or p0 == p1:
        return [p1]
    rx = abs(rx)
    ry = abs(ry)
    phi = math.radians(x_rot_deg)
    cos_p, sin_p = math.cos(phi), math.sin(phi)
    dx2 = (p0[0] - p1[0]) / 2.0
    dy2 = (p0[1] - p1[1]) / 2.0
    x1p = cos_p * dx2 + sin_p * dy2
    y1p = -sin_p * dx2 + cos_p * dy2

    lam = (x1p**2) / (rx**2) + (y1p**2) / (ry**2)
    if lam > 1.0:
        s = math.sqrt(lam)
        rx *= s
        ry *= s

    num = max(0.0, (rx**2) * (ry**2) - (rx**2) * (y1p**2) - (ry**2) * (x1p**2))
    den = (rx**2) * (y1p**2) + (ry**2) * (x1p**2)
    factor = math.sqrt(num / den) if den > 1e-12 else 0.0
    if large_arc == sweep:
        factor = -factor

    cxp = factor * (rx * y1p) / ry
    cyp = factor * -(ry * x1p) / rx
    cx = cos_p * cxp - sin_p * cyp + (p0[0] + p1[0]) / 2.0
    cy = sin_p * cxp + cos_p * cyp + (p0[1] + p1[1]) / 2.0

    def vec_angle(ux: float, uy: float, vx: float, vy: float) -> float:
        dot = ux * vx + uy * vy
        mag = math.hypot(ux, uy) * math.hypot(vx, vy)
        val = max(-1.0, min(1.0, dot / mag)) if mag > 1e-12 else 1.0
        ang = math.acos(val)
        return -ang if (ux * vy - uy * vx) < 0 else ang

    theta1 = vec_angle(1.0, 0.0, (x1p - cxp) / rx, (y1p - cyp) / ry)
    dtheta = vec_angle((x1p - cxp) / rx, (y1p - cyp) / ry, (-x1p - cxp) / rx, (-y1p - cyp) / ry)
    if sweep == 0 and dtheta > 0:
        dtheta -= 2 * math.pi
    elif sweep == 1 and dtheta < 0:
        dtheta += 2 * math.pi

    pts = []
    for i in range(1, steps + 1):
        ang = theta1 + dtheta * (i / steps)
        ex = rx * math.cos(ang)
        ey = ry * math.sin(ang)
        pts.append((cos_p * ex - sin_p * ey + cx, sin_p * ex + cos_p * ey + cy))
    return pts


def _parse_path_polylines(d: str) -> list[list[tuple[float, float]]]:
    tokens = _TOKEN_RE.findall(d)
    polylines: list[list[tuple[float, float]]] = []
    current: list[tuple[float, float]] = []
    cur = (0.0, 0.0)
    start = (0.0, 0.0)
    cmd = ""
    i = 0

    def next_f() -> float:
        nonlocal i
        val = float(tokens[i])
        i += 1
        return val

    while i < len(tokens):
        tok = tokens[i]
        if tok.isalpha():
            cmd = tok
            i += 1
            if cmd in ("Z", "z"):
                if current:
                    current.append(start)
                    polylines.append(current)
                    current = []
                cur = start
            continue

        if cmd in ("M", "m"):
            x, y = next_f(), next_f()
            if cmd == "m":
                x, y = cur[0] + x, cur[1] + y
            if current:
                polylines.append(current)
            cur = (x, y)
            start = cur
            current = [cur]
            cmd = "L" if cmd == "M" else "l"
        elif cmd in ("L", "l"):
            x, y = next_f(), next_f()
            if cmd == "l":
                x, y = cur[0] + x, cur[1] + y
            cur = (x, y)
            current.append(cur)
        elif cmd in ("H", "h"):
            x = next_f()
            if cmd == "h":
                x += cur[0]
            cur = (x, cur[1])
            current.append(cur)
        elif cmd in ("V", "v"):
            y = next_f()
            if cmd == "v":
                y += cur[1]
            cur = (cur[0], y)
            current.append(cur)
        elif cmd in ("C", "c"):
            x1, y1, x2, y2, x, y = next_f(), next_f(), next_f(), next_f(), next_f(), next_f()
            if cmd == "c":
                x1, y1 = cur[0] + x1, cur[1] + y1
                x2, y2 = cur[0] + x2, cur[1] + y2
                x, y = cur[0] + x, cur[1] + y
            pts = _sample_cubic(cur, (x1, y1), (x2, y2), (x, y))
            current.extend(pts)
            cur = (x, y)
        elif cmd in ("Q", "q"):
            x1, y1, x, y = next_f(), next_f(), next_f(), next_f()
            if cmd == "q":
                x1, y1 = cur[0] + x1, cur[1] + y1
                x, y = cur[0] + x, cur[1] + y
            pts = _sample_quad(cur, (x1, y1), (x, y))
            current.extend(pts)
            cur = (x, y)
        elif cmd in ("A", "a"):
            rx, ry, rot = next_f(), next_f(), next_f()
            large_arc, sweep = int(next_f()), int(next_f())
            x, y = next_f(), next_f()
            if cmd == "a":
                x, y = cur[0] + x, cur[1] + y
            pts = _sample_arc(cur, rx, ry, rot, large_arc, sweep, (x, y))
            current.extend(pts)
            cur = (x, y)
        else:
            i += 1

    if current:
        polylines.append(current)
    return polylines


def draw_lucide_icon(
    canvas: tk.Canvas,
    icon_name: str,
    x: float,
    y: float,
    size: float,
    color: str,
    stroke_width: float = 1.8,
) -> None:
    """Render an imported Lucide SVG icon onto a Tkinter Canvas at (x, y) top-left."""
    svg_path = ASSETS_DIR / f"{icon_name}.svg"
    if not svg_path.exists():
        return
    tree = ET.parse(svg_path)
    root = tree.getroot()
    scale = size / 24.0

    def sc(px: float, py: float) -> tuple[float, float]:
        return x + px * scale, y + py * scale

    for elem in root:
        tag = elem.tag.split("}")[-1]
        if tag == "line":
            x1, y1 = sc(float(elem.attrib["x1"]), float(elem.attrib["y1"]))
            x2, y2 = sc(float(elem.attrib["x2"]), float(elem.attrib["y2"]))
            canvas.create_line(x1, y1, x2, y2, fill=color, width=stroke_width, capstyle=tk.ROUND)
        elif tag == "circle":
            cx, cy = float(elem.attrib["cx"]), float(elem.attrib["cy"])
            r = float(elem.attrib["r"])
            p1, p2 = sc(cx - r, cy - r), sc(cx + r, cy + r)
            canvas.create_oval(*p1, *p2, outline=color, width=stroke_width)
        elif tag == "rect":
            rx = float(elem.attrib.get("x", 0))
            ry = float(elem.attrib.get("y", 0))
            rw = float(elem.attrib["width"])
            rh = float(elem.attrib["height"])
            rad = float(elem.attrib.get("rx", 0))
            if rad <= 0:
                p1, p2 = sc(rx, ry), sc(rx + rw, ry + rh)
                canvas.create_rectangle(*p1, *p2, outline=color, width=stroke_width)
            else:
                # Rounded rect polyline
                pts = [
                    (rx + rad, ry),
                    (rx + rw - rad, ry),
                    (rx + rw, ry),
                    (rx + rw, ry + rad),
                    (rx + rw, ry + rh - rad),
                    (rx + rw, ry + rh),
                    (rx + rw - rad, ry + rh),
                    (rx + rad, ry + rh),
                    (rx, ry + rh),
                    (rx, ry + rh - rad),
                    (rx, ry + rad),
                    (rx, ry),
                ]
                flat = [c for p in pts for c in sc(*p)]
                canvas.create_polygon(*flat, smooth=True, fill="", outline=color, width=stroke_width)
        elif tag == "path":
            for poly in _parse_path_polylines(elem.attrib.get("d", "")):
                if len(poly) == 1:
                    px, py = sc(*poly[0])
                    r = max(1.0, stroke_width * 0.55)
                    canvas.create_oval(px - r, py - r, px + r, py + r, fill=color, outline="")
                elif len(poly) >= 2:
                    flat = [c for p in poly for c in sc(*p)]
                    canvas.create_line(
                        *flat,
                        fill=color,
                        width=stroke_width,
                        capstyle=tk.ROUND,
                        joinstyle=tk.ROUND,
                    )
