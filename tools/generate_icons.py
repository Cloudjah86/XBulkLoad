#!/usr/bin/env python3
"""Generate launcher icons from Images/a_Erstelle_mir_Logo_fü.png"""
import os
from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, "Images", "a_Erstelle_mir_Logo_fü.png")
RES = os.path.join(ROOT, "app", "src", "main", "res")
BG = (14, 127, 196, 255)

def ensure(p):
    os.makedirs(p, exist_ok=True)

def resize(img, size):
    return img.resize((size, size), Image.LANCZOS)

def main():
    src = Image.open(SRC).convert("RGBA")
    # Legacy mipmaps
    densities = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
    for name, size in densities.items():
        d = os.path.join(RES, f"mipmap-{name}")
        ensure(d)
        resize(src, size).save(os.path.join(d, "ic_launcher.png"))
        # round icon: mask into circle with blue background
        mask = Image.new("L", (size, size), 0)
        ImageDraw.Draw(mask).ellipse((0, 0, size - 1, size - 1), fill=255)
        bg = Image.new("RGBA", (size, size), BG)
        fg = resize(src, size)
        bg.paste(fg, (0, 0), mask)
        bg.save(os.path.join(d, "ic_launcher_round.png"))
    # Adaptive foreground (432x432 xxxhdpi)
    fd = os.path.join(RES, "mipmap-xxxhdpi")
    ensure(fd)
    fg_size = 432
    canvas = Image.new("RGBA", (fg_size, fg_size), (0, 0, 0, 0))
    scale = 0.68
    src_size = int(fg_size * scale)
    fg = resize(src, src_size)
    offset = (fg_size - src_size) // 2
    canvas.paste(fg, (offset, offset), fg)
    canvas.save(os.path.join(fd, "ic_launcher_foreground.png"))
    # anydpi xml
    anydpi = os.path.join(RES, "mipmap-anydpi-v26")
    ensure(anydpi)
    with open(os.path.join(anydpi, "ic_launcher.xml"), "w") as f:
        f.write("""<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/ic_launcher_background" />
    <foreground android:drawable="@mipmap/ic_launcher_foreground" />
</adaptive-icon>
""")
    with open(os.path.join(anydpi, "ic_launcher_round.xml"), "w") as f:
        f.write("""<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/ic_launcher_background" />
    <foreground android:drawable="@mipmap/ic_launcher_foreground" />
</adaptive-icon>
""")
    # Optional in-app logo
    ndpi = os.path.join(RES, "drawable-nodpi")
    ensure(ndpi)
    resize(src, 256).save(os.path.join(ndpi, "ic_logo.png"))
    print("Icons generated.")

if __name__ == "__main__":
    main()
