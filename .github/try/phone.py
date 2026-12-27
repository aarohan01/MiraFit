"""Fingers and eyes for the emulator. Pictures go to the log, because the log can always be read afterwards."""
import base64, io, re, subprocess, sys, time, traceback
import xml.etree.ElementTree as ET
from PIL import Image

APP = "dev.mirafit.debug"
shots = []
failed = []


def adb(*a, raw=False):
    r = subprocess.run(["adb", *a], capture_output=True, timeout=60)
    return r.stdout if raw else r.stdout.decode(errors="replace")


def sh(cmd):
    return adb("shell", cmd)


def say(*a):
    print("TRY|", *a, flush=True)


def nodes():
    for _ in range(4):
        sh("uiautomator dump /sdcard/w.xml")
        x = adb("exec-out", "cat", "/sdcard/w.xml")
        try:
            tree = ET.fromstring(x[x.index("<") :])
            break
        except Exception:
            time.sleep(0.5)
    else:
        return []
    out = []
    for n in tree.iter("node"):
        l, t, r, b = map(int, re.findall(r"-?\d+", n.get("bounds")))
        out.append(dict(text=n.get("text") or "", desc=n.get("content-desc") or "", cls=n.get("class"),
                        box=(l, t, r, b), focused=n.get("focused") == "true", enabled=n.get("enabled") == "true",
                        click=n.get("clickable") == "true"))
    return out


def find(what, last=False, exact=True):
    hits = [n for n in nodes() if n["box"][3] > n["box"][1] and
            any((v == what) if exact else (what in v) for v in (n["text"], n["desc"]))]
    return (hits[-1] if last else hits[0]) if hits else None


def tap(what, last=False, exact=True, wait=0.8, scroll=True):
    n = find(what, last, exact)
    tries = 0
    while n is None and scroll and tries < 5:
        swipe_edge(-900)
        n = find(what, last, exact)
        tries += 1
    if n is None:
        say("NOT FOUND", what)
        shot("missing-" + re.sub(r"\W+", "-", what))
        return False
    l, t, r, b = n["box"]
    sh(f"input tap {(l + r) // 2} {(t + b) // 2}")
    time.sleep(wait)
    return True


def at(x, y, wait=0.8):
    sh(f"input tap {x} {y}")
    time.sleep(wait)


def type_(text, wait=0.5):
    sh("input text '" + text.replace(" ", "%s") + "'")
    time.sleep(wait)


def enter(wait=0.7):
    """The key at the bottom right of the keyboard. A hardware Enter would move on to buttons as well."""
    if keyboard():
        at(993, 2175, wait)
    else:
        say("no keyboard for the enter key")


def focus():
    ns = nodes()
    f = next((n for n in ns if n["focused"] and "EditText" in (n["cls"] or "")), None)
    if f is None:
        return say("no field has the cursor")
    l, t, r, b = f["box"]
    inside = [n["text"] or n["desc"] for n in ns if n is not f and n["box"][0] >= l - 5 and n["box"][1] >= t - 40 and
              n["box"][2] <= r + 5 and n["box"][3] <= b + 5 and (n["text"] or n["desc"])]
    say("cursor in", repr(f["text"]), f["desc"], inside, f["box"])


def back(wait=0.8):
    sh("input keyevent 4")
    time.sleep(wait)


def swipe(x, y, dy, ms=350, wait=0.9):
    sh(f"input swipe {x} {y} {x} {y + dy} {ms}")
    time.sleep(wait)


def swipe_edge(dy):
    """Scrolls in the gap between the two wheels, where nothing else reacts to a finger."""
    swipe(540, 1500 if dy < 0 else 700, dy)


def keyboard():
    return "mInputShown=true" in sh("dumpsys input_method | grep mInputShown")


def shot(name):
    im = Image.open(io.BytesIO(adb("exec-out", "screencap", "-p", raw=True))).convert("RGB")
    im = im.resize((540, im.height * 540 // im.width), Image.LANCZOS)
    b = io.BytesIO()
    im.save(b, "PNG")
    shots.append((f"{len(shots) + 1:02}-{name}.png", b.getvalue()))
    say("PICTURE", shots[-1][0], "keyboard" if keyboard() else "")


def texts(limit=60):
    say(" | ".join((n["text"] or n["desc"]).replace("\n", " / ") for n in nodes() if n["text"] or n["desc"])[:1500])


def start():
    sh(f"am start -W -n {APP}/dev.mirafit.MainActivity")
    time.sleep(4)


def must(what, **k):
    if not tap(what, **k):
        texts()
        raise LookupError("stopped at " + what)


def until(what, seconds, exact=False):
    """Seconds until it shows, or an error."""
    began = time.time()
    while time.time() - began < seconds:
        if find(what, exact=exact):
            return round(time.time() - began, 1)
        time.sleep(0.5)
    shot("never-" + re.sub(r"\W+", "-", what))
    texts()
    raise LookupError("never came: " + what)


def step(f, *a):
    began = time.time()
    try:
        f(*a)
        say("STEP DONE", f.__name__, *a, f"in {time.time() - began:.0f} s")
    except Exception:
        failed.append(f.__name__)
        say("STEP FAILED", f.__name__, *a)
        traceback.print_exc(file=sys.stdout)
        shot("failed-" + f.__name__)


def finish():
    """Prints the pictures, and fails the run if a step failed or an app crashed."""
    crash = sh("logcat -d -b crash")
    if APP in crash:
        failed.append("crash")
        say("CRASH")
        print(crash[:4000])
    for name, data in shots:
        print("PICTURE", name)
        s = base64.b64encode(data).decode()
        for i in range(0, len(s), 4000):
            print(s[i : i + 4000])
    print("PICTURE end", flush=True)
    if failed:
        print("::error::Failed on the virtual phone: " + ", ".join(failed))
        sys.exit(1)
