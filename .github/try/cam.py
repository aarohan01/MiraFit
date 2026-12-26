"""Draws what the emulator's camera sees: a barcode or a nutrition label. usage: cam.py barcode|label|wall out.png"""
import os, sys
from PIL import Image, ImageDraw, ImageFont

CODE = "8901719134845"
L = "0001101 0011001 0010011 0111101 0100011 0110001 0101111 0111011 0110111 0001011".split()
P = "LLLLLL LLGLGG LLGGLG LLGGGL LGLLGG LGGLLG LGGGLL LGLGLG LGLGGL LGGLGL".split()
flip = lambda s: "".join("10"[int(c)] for c in s)


def bars(code):
    d = [int(c) for c in code]
    left = "".join(L[n] if p == "L" else flip(L[n])[::-1] for n, p in zip(d[1:7], P[d[0]]))
    return "101" + left + "01010" + "".join(flip(L[n]) for n in d[7:]) + "101"


def draw(what):
    im = Image.new("RGB", (640, 480), (120, 95, 72))
    g = ImageDraw.Draw(im)
    if what == "barcode":
        g.rectangle((90, 90, 550, 390), fill="white")
        for i, b in enumerate(bars(CODE)):
            if b == "1":
                g.rectangle((130 + i * 4, 120, 133 + i * 4, 340), fill="black")
        g.text((220, 348), CODE, fill="black", font=ImageFont.load_default(24))
    elif what == "label":
        pack = Image.open("app/src/test/resources/package.jpg").convert("RGB").crop((130, 210, 1010, 1110))
        pack.thumbnail((640, 470), Image.LANCZOS)
        im.paste(pack, ((640 - pack.width) // 2, 5))
    return im


if __name__ == "__main__":
    draw(sys.argv[1]).save(sys.argv[2] + ".new", "PNG")
    os.replace(sys.argv[2] + ".new", sys.argv[2])
