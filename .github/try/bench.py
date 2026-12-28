"""TESTING ONLY, never on main: reads real label photos on the virtual phone, whole and with the closer look."""
from phone import *
import concurrent.futures as cf, gzip, json, os, pathlib, urllib.request
from PIL import ImageOps, ImageFilter

adb("install", "-r", "-g", sys.argv[1])
work = pathlib.Path(os.environ["RUNNER_TEMP"]) / "bench"
work.mkdir()
photos = json.load(open(pathlib.Path(__file__).with_name("bench-set.json")))


def get(p):
    u = f"https://openfoodfacts-images.s3.eu-west-3.amazonaws.com/data/{p['path']}/{p['img']}.jpg"
    try:
        (work / f"{p['code']}-a.jpg").write_bytes(urllib.request.urlopen(u, timeout=60).read())
        return p
    except Exception as e:
        say("no photo", p["code"], e)


with cf.ThreadPoolExecutor(8) as x:
    got = [p for p in x.map(get, photos) if p]


def part(i):
    """The same photo as a part of a larger scene, tilted, as when the phone is further away."""
    p, back = got[i], got[(i + 7) % len(got)]
    im = ImageOps.exif_transpose(Image.open(work / f"{p['code']}-a.jpg")).convert("RGB")
    scene = ImageOps.exif_transpose(Image.open(work / f"{back['code']}-a.jpg")).convert("RGB")
    # What is behind has text too, but no readable table.
    scene = ImageOps.fit(scene, (3000, 4000)).rotate(180).filter(ImageFilter.GaussianBlur(9))
    im.thumbnail((1700, 1700), Image.LANCZOS)
    im = im.convert("RGBA").rotate([10, -12, 0, 6][i % 4], Image.BICUBIC, expand=True)
    scene.paste(im, ((3000 - im.width) // 2 + [200, -250][i % 2], (4000 - im.height) // 2 + 150), im)
    scene.save(work / f"{p['code']}-b.jpg", quality=92)


with cf.ProcessPoolExecutor(4) as x:
    list(x.map(part, range(0, len(got), 2)))
say("photos", len(got))
adb("root")
time.sleep(3)
adb("wait-for-device")
d = f"/data/data/{APP}/files/bench"
sh(f"mkdir -p {d}")
subprocess.run(["adb", "push", str(work) + "/.", d], capture_output=True, timeout=200)
sh(f"chown -R $(stat -c %u:%g /data/data/{APP}) /data/data/{APP}/files; restorecon -R /data/data/{APP}/files")
t = time.time()
sh(f"am start -n {APP}/dev.mirafit.LabelBench")
while time.time() - t < 900 and "done" not in sh(f"ls {d}"):
    time.sleep(5)
say("seconds", round(time.time() - t))
subprocess.run(["adb", "pull", d, str(work / "out")], capture_output=True, timeout=200)
res = {f.name[:-9]: json.loads(f.read_text()) for f in (work / "out").glob("*.json")}
b = base64.b64encode(gzip.compress(json.dumps(res).encode())).decode()
for i in range(0, len(b), 3000):
    print("BENCH|" + b[i : i + 3000])
say("read", len(res))
