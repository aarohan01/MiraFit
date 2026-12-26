# TESTING ONLY. Puts the pictures of a folder into the log, several on one sheet. The ones of failed steps come first.
import base64, io, os, sys
from PIL import Image, ImageDraw
d, per = sys.argv[1], int(sys.argv[2])
names = sorted((n for n in os.listdir(d) if n.endswith('.png')), key=lambda n: (not n.startswith('failed'), n))
print('PICTURES', len(names), 'FAILED', sum(n.startswith('failed') for n in names))
for at in range(0, len(names), per):
    group = names[at:at + per]
    sheet = Image.new('RGB', (220 * per, 480), 'white')
    for i, n in enumerate(group):
        p = Image.open(f'{d}/{n}').convert('RGB'); p.thumbnail((214, 460))
        sheet.paste(p, (i * 220, 18)); ImageDraw.Draw(sheet).text((i * 220, 2), n[:-4][:36], 'black')
    f = io.BytesIO(); sheet.quantize(128).save(f, 'PNG')
    print(f'PICTURE sheet-{at // per:03}.png')
    s = base64.b64encode(f.getvalue()).decode()
    for i in range(0, len(s), 4000): print(s[i:i + 4000])
print('PICTURE end')
