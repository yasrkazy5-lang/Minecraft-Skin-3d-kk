#!/usr/bin/env python3
"""Generates bundled pixel-art assets: default skins and launcher icons.

Run from the repository root:  python3 tools/gen_assets.py
"""
import os
import struct
import zlib

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS = os.path.join(ROOT, "app", "src", "main", "assets", "skins")
RES = os.path.join(ROOT, "app", "src", "main", "res")
os.makedirs(ASSETS, exist_ok=True)


def hex_rgba(h, a=255):
    h = h.lstrip("#")
    return (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), a)


class Tex:
    def __init__(self, w=64, h=64):
        self.w, self.h = w, h
        self.px = [[(0, 0, 0, 0) for _ in range(w)] for _ in range(h)]

    def rect(self, x, y, w, h, c):
        for yy in range(y, y + h):
            for xx in range(x, x + w):
                if 0 <= xx < self.w and 0 <= yy < self.h:
                    self.px[yy][xx] = c

    def pattern(self, x, y, rows, pal):
        for j, row in enumerate(rows):
            for i, ch in enumerate(row):
                if ch in pal:
                    self.px[y + j][x + i] = pal[ch]

    def save_png(self, path):
        raw = b"".join(b"\x00" + b"".join(bytes(p) for p in row) for row in self.px)

        def chunk(tag, data):
            c = struct.pack(">I", len(data)) + tag + data
            return c + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)

        png = b"\x89PNG\r\n\x1a\n"
        png += chunk(b"IHDR", struct.pack(">IIBBBBB", self.w, self.h, 8, 6, 0, 0, 0))
        png += chunk(b"IDAT", zlib.compress(raw, 9))
        png += chunk(b"IEND", b"")
        with open(path, "wb") as f:
            f.write(png)


def build_skin(slim, palette, legacy=False):
    """Draws a full Minecraft skin using the standard 64x64 (or legacy 64x32) UV layout."""
    t = Tex(64, 64 if not legacy else 32)
    P = {k: hex_rgba(v) for k, v in palette.items()}
    S, SD, H, HD = P["skin"], P["skin_shadow"], P["hair"], P["hair_dark"]
    SH, SHD, PANT, PANTD, SHOE, EYE_W, EYE_I, MOUTH = (
        P["shirt"], P["shirt_dark"], P["pant"], P["pant_dark"], P["shoe"], P["eye_white"], P["eye_iris"], P["mouth"])

    # ---------------- HEAD base (0,0) ----------------
    # front (8,8) 8x8
    t.rect(8, 8, 8, 8, S)
    t.rect(8, 8, 8, 2, H)
    t.pattern(8, 8, [
        "HHHHHHHH",
        "HHHHHHHH",
        "HHSSSSHH",
        "HSSSSSSH",
        "SwiSSwiS",
        "SwiSSwiS",
        "SSmmmmSS",
        "SSSSSSSS",
    ], {"H": H, "S": S, "w": EYE_W, "i": EYE_I, "m": MOUTH})
    t.rect(8, 15, 8, 1, SD)          # chin shadow
    t.rect(14, 14, 2, 1, SD)         # cheek shadow
    # right side (0,8) 8x8 -> faces -X (character right)
    t.rect(0, 8, 8, 8, S)
    t.rect(0, 8, 8, 3, H)
    t.rect(0, 11, 8, 1, HD)
    t.rect(0, 12, 3, 4, H)           # sideburn
    t.rect(2, 13, 2, 2, SD)          # ear
    # left side (16,8)
    t.rect(16, 8, 8, 8, S)
    t.rect(16, 8, 8, 3, H)
    t.rect(16, 11, 8, 1, HD)
    t.rect(21, 12, 3, 4, H)
    t.rect(20, 13, 2, 2, SD)
    # back (24,8)
    t.rect(24, 8, 8, 8, H)
    t.rect(24, 14, 8, 2, HD)
    t.rect(24, 8, 8, 1, HD)
    # top (8,0) 8x8, bottom (16,0) 8x8
    t.rect(8, 0, 8, 8, H)
    t.rect(10, 2, 4, 3, HD)
    t.rect(16, 0, 8, 8, SD)

    # head overlay / hat (32,0): hair layer that wraps slightly outside
    t.pattern(40, 8, [
        "HHHHHHHH",
        "H......H",
        "........",
        "........",
        "........",
        "........",
        "........",
        "........",
    ], {"H": H})
    t.rect(32, 8, 8, 2, H)
    t.rect(32, 10, 2, 5, H)
    t.rect(48, 8, 8, 2, H)
    t.rect(54, 10, 2, 5, H)
    t.rect(56, 8, 8, 3, H)
    t.rect(40, 0, 8, 8, H)
    t.rect(48, 0, 8, 8, HD)

    # ---------------- BODY base (16,16) 8x12x4 ----------------
    def body_face(x, y, w, h):
        t.rect(x, y, w, h, SH)
        # collar + hem
        t.rect(x, y, w, 1, SHD)
        t.rect(x, y + h - 2, w, 1, SHD)
        t.rect(x, y + h - 1, w, 1, PANTD)

    body_face(20, 20, 8, 12)  # front
    # pixel KK logo on chest (front)
    kk = hex_rgba(palette.get("logo", "#FFFFFF"))
    t.pattern(21, 23, [
        "K..K",
        "K.K.",
        "KK..",
        "K.K.",
        "K..K",
    ], {"K": kk})
    body_face(32, 20, 8, 12)  # back
    body_face(16, 20, 4, 12)  # right side
    body_face(28, 20, 4, 12)  # left side
    t.rect(20, 16, 8, 4, SH)  # top
    t.rect(28, 16, 8, 4, SHD)  # bottom
    if not legacy:
        # jacket overlay (16,32): collar and zip highlight
        t.rect(20, 32, 8, 1, SHD)
        t.rect(20, 43, 8, 1, SHD)
        t.rect(16, 32, 4, 1, SHD)
        t.rect(28, 32, 4, 1, SHD)
        t.rect(32, 32, 8, 2, SHD)
        t.rect(20, 32, 8, 1, SHD)
        t.rect(23, 34, 2, 6, hex_rgba(palette.get("logo", "#FFFFFF")))

    # ---------------- ARMS ----------------
    def arm(ux, uy, w, overlay_ux, overlay_uy, mirror):
        t.rect(ux, uy, w + 2 * 4 + w, 4 * 2 + 12, SH)  # rough fill
        # side faces
        t.rect(ux, uy + 4, 4, 12, SH)               # side A
        t.rect(ux + 4, uy + 4, w, 12, SH)           # front/back face
        t.rect(ux + 4 + w, uy + 4, 4, 12, SHD)      # side B
        t.rect(ux + 8 + w, uy + 4, w, 12, SH)       # other face
        t.rect(ux + 4, uy, w, 4, SH)                # top
        t.rect(ux + 4 + w, uy, w, 4, SHD)           # bottom
        # sleeve: first 8 rows shirt, last 4 rows skin (hand)
        t.rect(ux, uy + 12, 4, 4, S)
        t.rect(ux + 4, uy + 12, w, 4, S)
        t.rect(ux + 4 + w, uy + 12, 4, 4, SD)
        t.rect(ux + 8 + w, uy + 12, w, 4, S)
        t.rect(ux + 4, uy + 4, w, 1, SHD)
        if overlay_ux is not None:
            # cuff overlay
            for yy in range(overlay_uy + 4, overlay_uy + 12):
                for xx in range(overlay_ux, overlay_ux + 4 + w + 4 + w):
                    if (xx - overlay_ux) % 3 == 0 and yy >= overlay_uy + 9:
                        t.px[yy][xx] = SHD
            t.rect(overlay_ux + 4, overlay_uy + 4, w, 1, SHD)

    armW = 3 if slim else 4
    # right arm (40,16) base, (40,32) overlay
    arm(40, 16, armW, None if legacy else 40, 32, False)
    # left arm (32,48) base, (48,48) overlay -- mirrored in texture
    if not legacy:
        arm(32, 48, armW, 48, 48, True)

    # ---------------- LEGS ----------------
    def leg(ux, uy, overlay_uy, flip):
        t.rect(ux, uy + 4, 4, 12, PANT)
        t.rect(ux + 4, uy + 4, 4, 12, PANT)
        t.rect(ux + 8, uy + 4, 4, 12, PANTD)
        t.rect(ux + 12, uy + 4, 4, 12, PANT)
        t.rect(ux + 4, uy, 4, 4, PANT)
        t.rect(ux + 8, uy, 4, 4, PANTD)
        # shoes (bottom 2 rows) + pant cuff line
        for (fx, fy) in [(ux + 4, uy + 14), (ux + 8, uy + 14), (ux + 12, uy + 14)]:
            wdt = 4
            t.rect(fx, fy, wdt, 2, SHOE)
        t.rect(ux + 4, uy + 14, 4, 2, SHOE)
        t.rect(ux + 4, uy + 4, 4, 1, PANTD)
        if overlay_uy is not None:
            # sock/knee highlight overlay
            t.rect(ux + 4, overlay_uy + 12, 4, 1, PANTD)

    leg(0, 16, None if legacy else 32, False)       # right leg (0,16); overlay (0,32)
    if not legacy:
        leg(16, 48, 48, True)                      # left leg (16,48); overlay (0,48)
        t.rect(0, 48, 4, 12, PANTD)

    # subtle shade column on side faces so forms read better
    return t


STEVE = {
    "skin": "#C99A7B", "skin_shadow": "#A97B60", "hair": "#3A2A1D", "hair_dark": "#2A1D13",
    "shirt": "#19B5E3", "shirt_dark": "#0E8AB0", "pant": "#2C3E8C", "pant_dark": "#1E2C66",
    "shoe": "#4A4A52", "eye_white": "#FFFFFF", "eye_iris": "#2B4FD0", "mouth": "#8A5A45",
    "logo": "#FFFFFF",
}
ALEX = {
    "skin": "#F0C29B", "skin_shadow": "#D19C76", "hair": "#E07B2A", "hair_dark": "#B85F1C",
    "shirt": "#28C76F", "shirt_dark": "#159A4F", "pant": "#6B4A2F", "pant_dark": "#4C331F",
    "shoe": "#5B5B5B", "eye_white": "#FFFFFF", "eye_iris": "#2E9E5B", "mouth": "#A86A4E",
    "logo": "#FFFFFF",
}
LEGACY = {
    "skin": "#B98A6E", "skin_shadow": "#956B53", "hair": "#4A3524", "hair_dark": "#33241A",
    "shirt": "#3C8DBC", "shirt_dark": "#2A6C93", "pant": "#3D3D5C", "pant_dark": "#2C2C44",
    "shoe": "#555555", "eye_white": "#FFFFFF", "eye_iris": "#3B3BB0", "mouth": "#7B5442",
    "logo": "#FFFFFF",
}

if __name__ == "__main__":
    build_skin(False, STEVE).save_png(os.path.join(ASSETS, "default_steve.png"))
    build_skin(True, ALEX).save_png(os.path.join(ASSETS, "default_alex.png"))
    build_skin(False, LEGACY, legacy=True).save_png(os.path.join(ASSETS, "legacy_classic.png"))
    print("skins written to", ASSETS)
