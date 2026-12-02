"""Generates the GitHub README banner in the Stardust style: the launcher icon, a dot-matrix
"SITE LOG" title with one planning-blue dot, and a spaced monospace tagline.
Writes .github/assets/banner-light.png and banner-dark.png (1600x400, transparent background).
Needs Pillow:  python3 -m pip install pillow  &&  python3 tools/make-banner.py"""
import os
from PIL import Image, ImageDraw, ImageFont

ROOT = os.path.join(os.path.dirname(__file__), "..")
BLUE = (46, 107, 230, 255)
SS = 2  # supersampling for smooth dots
W, H = 1600, 400

# The launcher icon's art, the same grid as tools/make-icon.py.
ICON = [
    "......#####.......",
    ".....#.....#......",
    "....#..ooo..#.....",
    "....#.o...o.#.....",
    "....#..ooo..#.....",
    ".....#.....#......",
    "......#...#.......",
    ".......#.#........",
    "........#.........",
    "..................",
    "#################.",
    "#.#..#..#..#..#.#.",
    "#################.",
]

# 5x7 dot-matrix letters for the title (filled squares, like Stardust's wordmark).
GLYPHS = {
    "S": [".####", "#....", "#....", ".###.", "....#", "....#", "####."],
    "I": ["#####", "..#..", "..#..", "..#..", "..#..", "..#..", "#####"],
    "T": ["#####", "..#..", "..#..", "..#..", "..#..", "..#..", "..#.."],
    "E": ["#####", "#....", "#....", "####.", "#....", "#....", "#####"],
    "L": ["#....", "#....", "#....", "#....", "#....", "#....", "#####"],
    "O": [".###.", "#...#", "#...#", "#...#", "#...#", "#...#", ".###."],
    "G": [".####", "#....", "#....", "#..##", "#...#", "#...#", ".###."],
    " ": ["..", "..", "..", "..", "..", "..", ".."],
}
TITLE = "SITE LOG"
TAGLINE = "SITE VISIT PHOTOS  ·  PDF REPORTS  ·  APPLICATION LOGGING"


def draw_banner(dark: bool) -> Image.Image:
    s = SS
    im = Image.new("RGBA", (W * s, H * s), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    ink = (237, 237, 237, 255) if dark else (17, 17, 17, 255)
    sub = (154, 154, 154, 255) if dark else (85, 85, 85, 255)

    # App icon: black rounded tile (the launcher background) with white and blue dots.
    tx, ty, ts = 70, 60, 280
    d.rounded_rectangle([tx * s, ty * s, (tx + ts) * s, (ty + ts) * s], radius=64 * s, fill=(0, 0, 0, 255),
                        outline=(58, 58, 58, 255) if dark else None, width=2 * s)
    # Centre on the dots actually drawn (the grid has an empty last column).
    cols = max(r.rstrip(".").__len__() for r in ICON)
    rows = len(ICON)
    pitch = ts * 0.67 / cols          # the art fills about two thirds of the tile, as on a phone
    rad = pitch * 0.36
    ox = tx + ts / 2 - (cols - 1) * pitch / 2
    oy = ty + ts / 2 - (rows - 1) * pitch / 2
    for j, row in enumerate(ICON):
        for i, c in enumerate(row):
            if c == ".":
                continue
            x, y = ox + i * pitch, oy + j * pitch
            d.ellipse([(x - rad) * s, (y - rad) * s, (x + rad) * s, (y + rad) * s],
                      fill=BLUE if c == "o" else (255, 255, 255, 255))

    # Dot-matrix title.
    cell, gap = 15, 3
    x, top = 420, 118
    for ch in TITLE:
        g = GLYPHS[ch]
        for j, row in enumerate(g):
            for i, c in enumerate(row):
                if c == "#":
                    px, py = x + i * cell, top + j * cell
                    d.rectangle([px * s, py * s, (px + cell - gap) * s, (py + cell - gap) * s], fill=ink)
        x += (len(g[0]) + 1) * cell
    # The single accent dot after the wordmark.
    cx, cy, r = x + 12, top + 3 * cell + 6, 9
    d.ellipse([(cx - r) * s, (cy - r) * s, (cx + r) * s, (cy + r) * s], fill=BLUE)

    # Tagline in Space Mono, letter-spaced.
    font = ImageFont.truetype(os.path.join(ROOT, "app/src/main/res/font/space_mono.ttf"), 25 * s)
    tx2, ty2 = 424, 268
    for ch in TAGLINE:
        d.text((tx2 * s, ty2 * s), ch, font=font, fill=sub)
        tx2 += font.getlength(ch) / s + 3.2

    return im.resize((W, H), Image.LANCZOS)


out = os.path.join(ROOT, ".github", "assets")
os.makedirs(out, exist_ok=True)
draw_banner(False).save(os.path.join(out, "banner-light.png"))
draw_banner(True).save(os.path.join(out, "banner-dark.png"))
print("Wrote .github/assets/banner-light.png and banner-dark.png")
