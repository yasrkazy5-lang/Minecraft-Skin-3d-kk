#!/usr/bin/env python3
"""Generates launcher icons from the pixel-face reference logo (pure Python, no PIL).

Run: python3 tools/gen_icons.py
"""
import os
import struct
import zlib

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "app", "src", "main", "res")

BG = (0x16, 0xB8, 0xE8, 255)
BG_DARK = (0x10, 0x9C, 0xC8, 255)
FACE = (0x0B, 0x0F, 0x12, 255)
CLEAR = (0, 0, 0, 0)

# 12x12 pixel glyph inspired by the reference image (two square eyes + pixel smile)
GLYPH = [
    "............",
    "............",
    "..###..###..",
    "..###..###..",
    "..###..###..",
    "..###..###..",
    "............",
    "......###...",
    "....#####..#",
    "..##########",
    ".#########..",
    "............",
]


def write_png(path, px):
    h, w = len(px), len(px[0])
    raw = b"".join(b"\x00" + b"".join(bytes(p) for p in row) for row in px)

    def chunk(tag, data):
        c = struct.pack(">I", len(data)) + tag + data
        return c + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)

    png = b"\x89PNG\r\n\x1a\n"
    png += chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0))
    png += chunk(b"IDAT", zlib.compress(raw, 9))
    png += chunk(b"IEND", b"")
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "wb") as f:
        f.write(png)


def icon(size, round_icon=False, pad_ratio=0.0):
    px = [[CLEAR for _ in range(size)] for _ in range(size)]
    pad = int(size * pad_ratio)
    inner = size - 2 * pad
    radius = inner // 4
    c = (size - 1) / 2.0

    def inside(x, y):
        if x < pad or y < pad or x >= size - pad or y >= size - pad:
            return False
        if round_icon:
            dx, dy = x - c, y - c
            return dx * dx + dy * dy <= (inner / 2.0) ** 2
        # rounded rect: cut pixels outside the corner circle
        cx = min(max(x, pad + radius), size - pad - 1 - radius)
        cy = min(max(y, pad + radius), size - pad - 1 - radius)
        dx, dy = x - cx, y - cy
        return dx * dx + dy * dy <= radius * radius

    for y in range(size):
        for x in range(size):
            if inside(x, y):
                px[y][x] = BG_DARK if y > size * 0.82 else BG

    cell = inner / 12.0
    for j, row in enumerate(GLYPH):
        for i, ch in enumerate(row):
            if ch != "#":
                continue
            x0 = int(pad + i * cell)
            y0 = int(pad + j * cell)
            x1 = int(pad + (i + 1) * cell)
            y1 = int(pad + (j + 1) * cell)
            for y in range(y0, y1):
                for x in range(x0, x1):
                    if 0 <= x < size and 0 <= y < size and inside(x, y):
                        px[y][x] = FACE
    return px


def adaptive_foreground(size):
    """Transparent foreground for the adaptive icon (108dp layer): only the black pixel face,
    kept inside the 66dp safe zone. The launcher mask shapes the cyan background from colors.xml,
    so the icon looks like the reference logo (cyan rounded square + face) on every Android 8+ device."""
    px = [[CLEAR for _ in range(size)] for _ in range(size)]
    inner = size * 0.50           # 54dp glyph inside the 108dp layer
    pad = (size - inner) / 2.0
    cell = inner / 12.0
    for j, row in enumerate(GLYPH):
        for i, ch in enumerate(row):
            if ch != "#":
                continue
            x0 = int(round(pad + i * cell))
            x1 = int(round(pad + (i + 1) * cell))
            y0 = int(round(pad + j * cell))
            y1 = int(round(pad + (j + 1) * cell))
            for y in range(y0, y1):
                for x in range(x0, x1):
                    if 0 <= x < size and 0 <= y < size:
                        px[y][x] = FACE
    return px


if __name__ == "__main__":
    sizes = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
    for dpi, s in sizes.items():
        write_png(os.path.join(RES, f"mipmap-{dpi}", "ic_launcher.png"), icon(s))
        write_png(os.path.join(RES, f"mipmap-{dpi}", "ic_launcher_round.png"), icon(s, True))
        fg = adaptive_foreground(s * 108 // 48)
        write_png(os.path.join(RES, f"mipmap-{dpi}", "ic_launcher_foreground.png"), fg)
    anydpi = os.path.join(RES, "mipmap-anydpi-v26")
    os.makedirs(anydpi, exist_ok=True)
    adaptive = """<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/ic_launcher_background" />
    <foreground android:drawable="@mipmap/ic_launcher_foreground" />
</adaptive-icon>
"""
    for name in ("ic_launcher.xml", "ic_launcher_round.xml"):
        with open(os.path.join(anydpi, name), "w") as f:
            f.write(adaptive)
    print("icons written")
