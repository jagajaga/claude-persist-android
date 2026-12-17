#!/usr/bin/env python3
"""The Mac app icon, from the same art as the Android launcher icon
(app/src/main/res/drawable/ic_launcher_foreground.xml, itself the extension's
ext-icon.svg): drawn on macOS's icon grid -- an 824 px rounded square on a
1024 px canvas, with the soft shadow Mac icons have -- into an .iconset that
`iconutil -c icns` turns into app.icns.  Usage: make-icon.py <out.iconset>"""
import sys, os
from PIL import Image, ImageDraw, ImageFilter

S = 4  # supersampling
N = 1024 * S
INK, BLUE, RED, GOLD, PAPER = (0x19, 0x17, 0x14), (0x1F, 0x3A, 0x6E), (0xD9, 0x48, 0x3B), (0xE8, 0xB3, 0x3C), (0xED, 0xE6, 0xD6)

def icon():
    img = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    # Shadow under the tile, then the tile.
    shadow = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    ImageDraw.Draw(shadow).rounded_rectangle([100 * S, 112 * S, 924 * S, 936 * S], radius=186 * S, fill=(0, 0, 0, 90))
    img.alpha_composite(shadow.filter(ImageFilter.GaussianBlur(14 * S)))
    tile = ImageDraw.Draw(img)
    tile.rounded_rectangle([100 * S, 100 * S, 924 * S, 924 * S], radius=186 * S, fill=PAPER + (255,))
    # The art: 256 units, scaled to 560 px, centred.
    k = 560 / 256 * S
    ox = oy = (1024 - 560) / 2 * S
    p = lambda x, y: (ox + x * k, oy + y * k)
    def circle(cx, cy, r, fill=None, outline=None, width=0):
        (x0, y0), (x1, y1) = p(cx - r, cy - r), p(cx + r, cy + r)
        tile.ellipse([x0, y0, x1, y1], fill=fill, outline=outline, width=int(width * k))
    circle(150, 112, 72, fill=BLUE)
    circle(168, 94, 34, fill=RED)
    circle(62, 180, 22, fill=GOLD)
    circle(62, 180, 34, outline=INK, width=3)
    tile.line([p(34, 228), p(222, 52)], fill=INK, width=int(7 * k))
    for end in (p(34, 228), p(222, 52)):
        r = 3.5 * k
        tile.ellipse([end[0] - r, end[1] - r, end[0] + r, end[1] + r], fill=INK)
    tri = [p(46, 44), p(84, 32), p(62, 72)]
    tile.line(tri + [tri[0], tri[1]], fill=BLUE, width=int(5 * k), joint="curve")
    circle(214, 212, 9, fill=INK)
    return img.resize((1024, 1024), Image.LANCZOS)

if __name__ == "__main__":
    out = sys.argv[1]
    os.makedirs(out, exist_ok=True)
    big = icon()
    for size in (16, 32, 128, 256, 512):
        big.resize((size, size), Image.LANCZOS).save(f"{out}/icon_{size}x{size}.png")
        big.resize((size * 2, size * 2), Image.LANCZOS).save(f"{out}/icon_{size}x{size}@2x.png")
