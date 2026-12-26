# TESTING ONLY. Lists the pictures that differ between two folders, and puts the first ones in the log side by side.
import base64, io, os, sys
from PIL import Image, ImageChops
a, b = sys.argv[1:3]
names = sorted(set(os.listdir(a)) | set(os.listdir(b)))
pictures = [n for n in names if n.endswith('.png')]
same, different = 0, []
for n in pictures:
    if not (os.path.exists(f'{a}/{n}') and os.path.exists(f'{b}/{n}')):
        print('ONLY IN', 'before' if os.path.exists(f'{a}/{n}') else 'after', n)
        continue
    x, y = Image.open(f'{a}/{n}').convert('RGB'), Image.open(f'{b}/{n}').convert('RGB')
    if x.size != y.size:
        different.append((n, 1.0, None)); continue
    box = ImageChops.difference(x, y).getbbox()
    if box is None: same += 1
    else: different.append((n, (box[2] - box[0]) * (box[3] - box[1]) / x.size[0] / x.size[1], box))
print(f'SAME {same} of {len(pictures)}')
for n, share, box in different: print(f'DIFFERENT {n} {share:.4f} {box}')
shown = sorted(different, key=lambda d: -d[1])[:int(sys.argv[3])]
for n, _, _ in shown:
    x, y = Image.open(f'{a}/{n}').convert('RGB'), Image.open(f'{b}/{n}').convert('RGB')
    w = Image.new('RGB', (x.width + y.width + 20, max(x.height, y.height)), 'red')
    w.paste(x, (0, 0)); w.paste(y, (x.width + 20, 0))
    w.thumbnail((1100, 1200))
    f = io.BytesIO(); w.save(f, 'PNG')
    print('PICTURE ' + n)
    s = base64.b64encode(f.getvalue()).decode()
    for i in range(0, len(s), 4000): print(s[i:i + 4000])
print('PICTURE end')
def lines(d): return sorted(l for l in open(f'{d}/probe.txt', errors='replace').read().split('\n') if l)
import difflib
diff = [l for l in difflib.unified_diff(lines(a), lines(b), 'before', 'after', n=0, lineterm='')]
print('NOTES', 'same' if not diff else 'different')
for l in diff[:60]: print(l[:600])
