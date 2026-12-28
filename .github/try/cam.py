"""TESTING ONLY: what the emulator's camera sees. usage: cam.py wall|label|part out.png"""
import os, sys
from PIL import Image, ImageDraw, ImageFont

LINES = [("Nutrition Facts", 1.5), ("Serving size 1/4 cup (23g)", 1), ("Calories 80", 1.6), ("Total Fat 1g", 1), ("Sodium 125mg", 1),
         ("Total Carbohydrate 12g", 1), ("Dietary Fiber 2g", 1), ("Total Sugars 9g", 1), ("Protein 8g", 1), ("Calcium 300mg", 1)]


def table(size):
    im = Image.new("RGB", (size * 15, size * 16), "white")
    g = ImageDraw.Draw(im)
    y = size // 2
    for text, big in LINES:
        g.text((size // 2, y), text, fill="black", font=ImageFont.load_default(int(size * big)))
        y += int(size * big * 1.25)
    g.rectangle((3, 3, im.width - 4, im.height - 4), outline="black", width=3)
    return im


def draw(what):
    im = Image.new("RGB", (1280, 960), (120, 95, 72))
    g = ImageDraw.Draw(im)
    if what == "label":
        im.paste(table(34), (100, 200))
    elif what == "part":
        g.rectangle((90, 60, 640, 900), fill=(200, 60, 40))
        g.text((130, 90), "MILK POWDER", fill="white", font=ImageFont.load_default(60))
        t = table(22).convert("RGBA").rotate(8, Image.BICUBIC, expand=True)
        im.paste(t, (180, 420), t)
    return im


if __name__ == "__main__":
    draw(sys.argv[1]).save(sys.argv[2] + ".new", "PNG")
    os.replace(sys.argv[2] + ".new", sys.argv[2])
