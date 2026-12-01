"""HUD menu art: a smooth circle (for rounded rectangles), module icons.

    py client-mod/tools/art.py
"""
import math
from pathlib import Path

from PIL import Image, ImageDraw

ASSETS = Path(__file__).resolve().parents[1] / "src/main/resources/assets/lumsmp"
GUI = ASSETS / "textures/gui"
S = 4            # supersampling
N = 48           # icon size in the atlas
W = (255, 255, 255, 255)


def smooth(size, paint):
    im = Image.new("RGBA", (size * S, size * S), (255, 255, 255, 0))
    paint(ImageDraw.Draw(im), size * S / 24)
    return im.resize((size, size), Image.LANCZOS)


def icon(paint):
    return smooth(N, paint)


def line(d, u, points, width=2.2):
    pts = [(x * u, y * u) for x, y in points]
    d.line(pts, fill=W, width=int(width * u), joint="curve")
    r = width * u / 2
    for x, y in (pts[0], pts[-1]):
        d.ellipse((x - r, y - r, x + r, y + r), fill=W)


def ring(d, u, cx, cy, r, width=2.2, start=0, end=360):
    d.arc(((cx - r) * u, (cy - r) * u, (cx + r) * u, (cy + r) * u), start, end, fill=W, width=int(width * u))


def dot(d, u, cx, cy, r):
    d.ellipse(((cx - r) * u, (cy - r) * u, (cx + r) * u, (cy + r) * u), fill=W)


def box(d, u, x0, y0, x1, y1, r=2, width=None):
    shape = (x0 * u, y0 * u, x1 * u, y1 * u)
    if width is None:
        d.rounded_rectangle(shape, r * u, fill=W)
    else:
        d.rounded_rectangle(shape, r * u, outline=W, width=int(width * u))


def gauge(d, u):
    ring(d, u, 12, 14, 9, start=160, end=380)
    line(d, u, [(12, 14), (16, 9)])
    dot(d, u, 12, 14, 2)


def ping(d, u):
    for i, h in enumerate((4, 8, 12, 16)):
        box(d, u, 3 + i * 5, 20 - h, 6.4 + i * 5, 20, 1.2)


def mouse(d, u):
    box(d, u, 6, 3, 18, 21, 6, 2.2)
    line(d, u, [(12, 7), (12, 10)])


def pin(d, u):
    ring(d, u, 12, 10, 7, start=130, end=410)
    line(d, u, [(7.4, 15), (12, 21), (16.6, 15)])
    dot(d, u, 12, 10, 2.4)


def clock(d, u):
    ring(d, u, 12, 12, 9)
    line(d, u, [(12, 7), (12, 12), (16, 14)])


def shield(d, u):
    line(d, u, [(12, 3), (20, 6), (19, 15), (12, 21), (5, 15), (4, 6), (12, 3)])


def keys(d, u):
    box(d, u, 9, 3, 15, 9, 1.4)
    for x in (2, 9, 16):
        box(d, u, x, 11, x + 6, 17, 1.4)
    box(d, u, 4, 19, 20, 22, 1.2)


def note(d, u):
    line(d, u, [(9, 17), (9, 5), (19, 3), (19, 15)])
    dot(d, u, 6.5, 17.5, 3.2)
    dot(d, u, 16.5, 15.5, 3.2)


def sprint(d, u):
    line(d, u, [(4, 7), (10, 12), (4, 17)], 2.6)
    line(d, u, [(12, 7), (18, 12), (12, 17)], 2.6)


def zoom(d, u):
    ring(d, u, 10, 10, 6.5)
    line(d, u, [(15, 15), (20, 20)], 2.8)
    line(d, u, [(7.5, 10), (12.5, 10)], 1.8)
    line(d, u, [(10, 7.5), (10, 12.5)], 1.8)


def sun(d, u):
    ring(d, u, 12, 12, 4.2)
    for k in range(8):
        a = k * math.pi / 4
        line(d, u, [(12 + 7.4 * math.cos(a), 12 + 7.4 * math.sin(a)), (12 + 9.6 * math.cos(a), 12 + 9.6 * math.sin(a))])


def crosshair(d, u):
    ring(d, u, 12, 12, 7)
    for a, b in (((12, 2), (12, 8)), ((12, 16), (12, 22)), ((2, 12), (8, 12)), ((16, 12), (22, 12))):
        line(d, u, [a, b])


def gear(d, u):
    ring(d, u, 12, 12, 5, 2.8)
    for k in range(8):
        a = k * math.pi / 4
        line(d, u, [(12 + 6.5 * math.cos(a), 12 + 6.5 * math.sin(a)), (12 + 9 * math.cos(a), 12 + 9 * math.sin(a))], 3)


def grid(d, u):
    for x in (3, 13.5):
        for y in (3, 13.5):
            box(d, u, x, y, x + 7.5, y + 7.5, 1.8, 2)


def move(d, u):
    line(d, u, [(12, 3), (12, 21)])
    line(d, u, [(3, 12), (21, 12)])
    for tip, a, b in (((12, 3), (9, 6), (15, 6)), ((12, 21), (9, 18), (15, 18)), ((3, 12), (6, 9), (6, 15)), ((21, 12), (18, 9), (18, 15))):
        line(d, u, [a, tip, b])


def previous(d, u):
    d.polygon([(19 * u, 5 * u), (9 * u, 12 * u), (19 * u, 19 * u)], fill=W)
    box(d, u, 5, 5, 8, 19, 1)


def play(d, u):
    d.polygon([(7 * u, 4 * u), (20 * u, 12 * u), (7 * u, 20 * u)], fill=W)


def pause(d, u):
    box(d, u, 6, 4, 10.5, 20, 1.4)
    box(d, u, 13.5, 4, 18, 20, 1.4)


def following(d, u):
    d.polygon([(5 * u, 5 * u), (15 * u, 12 * u), (5 * u, 19 * u)], fill=W)
    box(d, u, 16, 5, 19, 19, 1)


# Order must match ui/Icon.java.
ICONS = [gauge, ping, mouse, pin, clock, shield, keys, note, sprint, zoom, sun, crosshair, gear, grid, move, previous, play, pause,
         following]


def main():
    GUI.mkdir(parents=True, exist_ok=True)
    circle = Image.new("RGBA", (512, 512), (255, 255, 255, 0))
    ImageDraw.Draw(circle).ellipse((0, 0, 511, 511), fill=W)
    circle.resize((128, 128), Image.LANCZOS).save(GUI / "circle.png")
    atlas = Image.new("RGBA", (N * 8, N * 3), (255, 255, 255, 0))
    for i, paint in enumerate(ICONS):
        atlas.paste(icon(paint), ((i % 8) * N, (i // 8) * N))
    atlas.save(GUI / "icons.png")
    # bilinear sampling: the icons and the circle are drawn smaller than they are stored
    for name in ("circle", "icons"):
        (GUI / f"{name}.png.mcmeta").write_text('{"texture":{"blur":true,"clamp":true}}\n', encoding="utf-8")

    print("ok", len(ICONS), "icons")


if __name__ == "__main__":
    main()
