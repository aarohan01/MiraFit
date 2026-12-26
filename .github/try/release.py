"""Updates 0.6.17 to the release with a filled diary, saves a new backup to its end, and restores it and the old one."""
import sys, traceback
from phone import *

OLD, NEW = sys.argv[1:]


def must(what, **k):
    if not tap(what, **k):
        texts()
        raise LookupError("stopped at " + what)


def quiet():
    for _ in range(3):
        if find("Not now"):
            tap("Not now")
            return
        time.sleep(2)


def until(what, seconds, exact=False):
    """Seconds until it shows, or an error."""
    began = time.time()
    while time.time() - began < seconds:
        if find(what, exact=exact): return round(time.time() - began, 1)
        time.sleep(1)
    shot("never-" + re.sub(r"\W+", "-", what)); texts()
    raise LookupError("never came: " + what)


def fresh():
    sh(f"am force-stop {APP}"); start(); quiet()


def log(meal):
    must("Diary", scroll=False); must("Add to " + meal); until("Add Protein oats", 30, True); must("Add Protein oats"); must("Log portion", scroll=False); time.sleep(2)


def fields(texts_):
    """Types into the fields one by one, with a tap on each, because the keyboard may come late."""
    for i, t in enumerate(texts_):
        n = [n for n in nodes() if "EditText" in n["cls"]][i]; l, t0, r, b = n["box"]
        at(l + (r - l) // 3, (t0 + b) // 2, 2); type_(t, 1.5)


def save(age):
    must("Settings", scroll=False); must("Backup"); must("Save a backup file"); time.sleep(1)
    fields(["sample-key-1", "sample-key-1"]); shot("typed-" + age); texts()
    must("Choose where to save", scroll=False)
    for _ in range(30):
        n = find("SAVE") or find("Save")
        if n: break
        time.sleep(1)
    l, t, r, b = n["box"]; shot("picker-" + age); at((l + r) // 2, (t + b) // 2, 0)
    say("SAVED", age, "after", until("Saved and checked", 180), "s"); shot("saved-" + age); texts()
    say("DOWNLOADS", sh("ls -la /sdcard/Download").replace("\n", " / "))


def restore(age, which):
    fresh(); must("Settings", scroll=False); must("Backup"); must("Restore from a backup"); until(".mfit", 60)
    names = sorted((n for n in nodes() if n["text"].startswith("MiraFit-") and n["text"].endswith(".mfit")), key=lambda n: n["text"])
    say("FILES THERE", [n["text"] for n in names]); l, t, r, b = names[which]["box"]; at((l + r) // 2, (t + b) // 2, 3)
    fields(["sample-key-1"]); must("Open the file", scroll=False, wait=0)
    say("OPENED", age, "after", until("Replace diary?", 180), "s"); shot("opened-" + age); texts()
    must("Replace diary", scroll=False, wait=0); time.sleep(6); shot("replaced-" + age); texts()
    fresh(); shot("diary-restored-" + age); texts(); swipe_edge(-900); shot("diary-restored-lower-" + age); texts()


def step(f, *a):
    try:
        f(*a); say("STEP DONE", f.__name__, *a)
    except Exception:
        say("STEP FAILED", f.__name__, *a)
        traceback.print_exc(file=sys.stdout)
        shot("failed-" + f.__name__)


def old():
    say(adb("install", "-r", OLD).strip()); start(); quiet(); log("Breakfast"); shot("old-diary"); texts(); save("old")


def update():
    say(adb("install", "-r", NEW).strip()); start(); quiet(); shot("new-diary"); texts()
    must("Settings", scroll=False); must("Version"); shot("version"); texts(); back(); must("Diary", scroll=False)


def second():
    log("Lunch"); shot("two-meals"); texts(); save("new"); fresh(); log("Dinner"); swipe_edge(-900); shot("three-meals"); texts()


step(old)
step(update)
step(second)
step(restore, "new", -1)
step(restore, "old", 0)
finish()
