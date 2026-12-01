"""Makes the launcher icons for Careva Plus CRM from the Careva Plus mark.

usage: python3 make_icons.py <careva_mark.png> <res dir>
Writes mipmap-*/ic_launcher.png (white rounded square with the mark, for Android 7.x)
and mipmap-*/ic_launcher_foreground.png (the mark in the adaptive-icon safe zone, Android 8+).
"""
import sys
from PIL import Image, ImageDraw

DENSITIES = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}


def fit(mark, box):
    m = mark.crop(mark.getbbox())
    scale = min(box / m.width, box / m.height)
    return m.resize((max(1, round(m.width * scale)), max(1, round(m.height * scale))), Image.LANCZOS)


def main(src, res):
    mark = Image.open(src).convert("RGBA")
    for name, d in DENSITIES.items():
        folder = f"{res}/mipmap-{name}"
        import os
        os.makedirs(folder, exist_ok=True)

        # Legacy icon: 48dp white rounded square, mark at ~72% of it.
        size = round(48 * d)
        icon = Image.new("RGBA", (size, size), (0, 0, 0, 0))
        ImageDraw.Draw(icon).rounded_rectangle([0, 0, size - 1, size - 1], radius=round(size * 0.22), fill=(255, 255, 255, 255))
        m = fit(mark, round(size * 0.72))
        icon.alpha_composite(m, ((size - m.width) // 2, (size - m.height) // 2))
        icon.save(f"{folder}/ic_launcher.png")

        # Adaptive foreground: 108dp canvas, mark inside the 66dp safe zone (a little smaller to breathe).
        fsize = round(108 * d)
        fg = Image.new("RGBA", (fsize, fsize), (0, 0, 0, 0))
        m = fit(mark, round(fsize * 0.56))
        fg.alpha_composite(m, ((fsize - m.width) // 2, (fsize - m.height) // 2))
        fg.save(f"{folder}/ic_launcher_foreground.png")


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
