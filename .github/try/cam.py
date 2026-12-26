"""Draws what the emulator's camera sees: a barcode or a nutrition label. usage: cam.py barcode|side|label|wall out.png"""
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
    # The view shows only the left part of the frame, from 45 to 320.
    if what == "barcode":
        g.rectangle((56, 150, 306, 330), fill="white")
        for i, b in enumerate(bars(CODE)):
            if b == "1":
                g.rectangle((86 + i * 2, 165, 87 + i * 2, 295), fill="black")
        g.text((110, 300), CODE, fill="black", font=ImageFont.load_default(20))
    elif what == "side":
        g.rectangle((90, 20, 290, 460), fill="white")
        for i, b in enumerate(bars(CODE)):
            if b == "1":
                g.rectangle((110, 50 + i * 4, 270, 53 + i * 4), fill="black")
    elif what == "label":
        pack = Image.open("app/src/test/resources/package.jpg").convert("RGB").crop((130, 210, 1010, 1110))
        pack.thumbnail((270, 470), Image.LANCZOS)
        im.paste(pack, (48, 80))
    return im


if __name__ == "__main__":
    draw(sys.argv[1]).save(sys.argv[2] + ".new", "PNG")
    os.replace(sys.argv[2] + ".new", sys.argv[2])
