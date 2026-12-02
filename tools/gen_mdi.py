#!/usr/bin/env python3
"""Generate the compact MDI icon lookup table used by the app.

Usage: gen_mdi.py <path/to/@mdi/font/package> <assets dir>

Output files:
  mdi.ttf  - the Material Design Icons font (copied as-is)
  mdi.bin  - lookup table, big endian:
             int count
             int nameOffset[count]   (offset into the name blob, sorted by name)
             int codepoint[count]
             byte names[]            (ASCII, each name terminated by 0)
"""
import re
import shutil
import struct
import sys
from pathlib import Path

pkg = Path(sys.argv[1])
out = Path(sys.argv[2])
out.mkdir(parents=True, exist_ok=True)

css = (pkg / "css" / "materialdesignicons.css").read_text(encoding="utf-8")
pairs = {}
for name, cp in re.findall(r'\.mdi-([a-z0-9-]+)::before\s*\{\s*content:\s*"\\([0-9A-Fa-f]+)"', css):
    pairs[name] = int(cp, 16)

names = sorted(pairs)
blob = bytearray()
offsets = []
for n in names:
    offsets.append(len(blob))
    blob += n.encode("ascii") + b"\0"

data = struct.pack(">i", len(names))
data += struct.pack(">%di" % len(names), *offsets)
data += struct.pack(">%di" % len(names), *[pairs[n] for n in names])
data += bytes(blob)
(out / "mdi.bin").write_bytes(data)
shutil.copy(pkg / "fonts" / "materialdesignicons-webfont.ttf", out / "mdi.ttf")
print("icons:", len(names), "table bytes:", len(data))
