"""512 px export of the adaptive icon (same shapes as res/drawable/ic_launcher_foreground.xml): python tools/build_icon.py out.png"""
import sys
from PIL import Image, ImageDraw

S = 512
k = S / 108.0
img = Image.new("RGBA", (S, S), "#4457B8")
d = ImageDraw.Draw(img)
def R(x0, y0, x1, y1, c): d.rectangle([x0 * k, y0 * k, x1 * k, y1 * k], fill=c)
def E(cx, cy, rx, ry, c): d.ellipse([(cx - rx) * k, (cy - ry) * k, (cx + rx) * k, (cy + ry) * k], fill=c)
d.ellipse([17 * k, 17 * k, 91 * k, 91 * k], outline="#D8B24A", width=int(2.5 * k))
R(38, 31, 66, 35.5, "#5A2416"); R(52.5, 35, 55.5, 45, "#5A2416"); E(54, 40, 3.5, 3.5, "#7A2F1C")
E(54, 52, 23, 9, "#5A2416"); E(54, 63, 28, 15, "#7A2F1C"); R(26, 60, 82, 62, "#5A2416")
d.rounded_rectangle([41 * k, 67 * k, 67 * k, 71 * k], radius=int(2 * k), fill="#F1D9A8")
R(68, 33, 78, 36, "#D8B24A"); R(71.5, 29.5, 74.5, 39.5, "#D8B24A"); R(81, 29, 84, 40, "#D8B24A")
d.polygon([(78.5 * k, 31.5 * k), (81 * k, 29 * k), (81 * k, 32 * k), (78.5 * k, 33.5 * k)], fill="#D8B24A")
mask = Image.new("L", (S, S), 0)
ImageDraw.Draw(mask).rounded_rectangle([0, 0, S - 1, S - 1], radius=int(S * 0.22), fill=255)
out = Image.new("RGBA", (S, S), (0, 0, 0, 0))
out.paste(img, (0, 0), mask)
out.save(sys.argv[1])
