#!/usr/bin/env python3
"""Generate launcher and notification icons.

Usage: gen_icons.py <home-assistant logo png (512px)> <res dir> <mdi.bin dir>
"""
import struct
import sys
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

logo = Image.open(sys.argv[1]).convert("RGBA")
res = Path(sys.argv[2])
assets = Path(sys.argv[3])

DENSITIES = {"mdpi": 1.0, "hdpi": 1.5, "xhdpi": 2.0, "xxhdpi": 3.0}

# Launcher icon: 48dp with a small 2dp margin, like the official legacy icon.
for name, scale in DENSITIES.items():
    size = int(48 * scale)
    inner = int(44 * scale)
    canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    scaled = logo.resize((inner, inner), Image.LANCZOS)
    off = (size - inner) // 2
    canvas.paste(scaled, (off, off), scaled)
    d = res / ("mipmap-" + name)
    d.mkdir(parents=True, exist_ok=True)
    canvas.save(d / "ic_launcher.png", optimize=True)


def codepoint(icon):
    data = (assets / "mdi.bin").read_bytes()
    count = struct.unpack(">i", data[:4])[0]
    offs = struct.unpack(">%di" % count, data[4:4 + 4 * count])
    cps = struct.unpack(">%di" % count, data[4 + 4 * count:4 + 8 * count])
    blob = data[4 + 8 * count:]
    for i in range(count):
        end = blob.index(b"\0", offs[i])
        if blob[offs[i]:end].decode() == icon:
            return cps[i]
    raise KeyError(icon)


# Status bar icon: white glyph on transparent background, 24dp.
cp = codepoint("home-assistant")
for name, scale in DENSITIES.items():
    size = int(24 * scale)
    font = ImageFont.truetype(str(assets / "mdi.ttf"), size)
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    ImageDraw.Draw(img).text((size / 2, size / 2), chr(cp), font=font, fill=(255, 255, 255, 255), anchor="mm")
    d = res / ("drawable-" + name)
    d.mkdir(parents=True, exist_ok=True)
    img.save(d / "ic_stat_ha.png", optimize=True)
# Big logo for the onboarding screens.
nd = res / "drawable-nodpi"
nd.mkdir(parents=True, exist_ok=True)
logo.resize((192, 192), Image.LANCZOS).save(nd / "ha_logo.png", optimize=True)
print("ok")
