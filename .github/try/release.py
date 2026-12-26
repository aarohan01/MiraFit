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


def appearance(name=None):
    """Opens the themes, chooses one if asked, and says what is saved."""
    must("Diary", scroll=False); must("Settings", scroll=False); must("Appearance"); time.sleep(1)
    if name: must(name); time.sleep(1)
    say("APPEARANCE", sh(f"run-as {APP} cat shared_prefs/appearance.xml").replace("\n", " "))
    shot("themes-" + (name or "kept").replace(" ", "-")); texts(); back()


def new_themes():
    for name in ("Paper", "Wallpaper light", "Wallpaper dark", "Graphite", "Sky"):
        appearance(name); must("Diary", scroll=False); shot("diary-" + name.replace(" ", "-"))


def old():
    say(adb("install", "-r", OLD).strip()); start(); quiet(); appearance("Sky"); must("Diary", scroll=False); log("Breakfast"); shot("old-diary"); texts(); save("old")


def update():
    say(adb("install", "-r", NEW).strip()); start(); quiet(); shot("new-diary"); texts()
    must("Settings", scroll=False); must("Version"); shot("version"); texts(); back(); appearance(); must("Diary", scroll=False)


def second():
    log("Lunch"); shot("two-meals"); texts(); save("new"); fresh(); log("Dinner"); swipe_edge(-900); shot("three-meals"); texts()


def killed():
    """Android ends the app behind another one. What was typed has to be there on the way back."""
    fresh(); must("Kitchen", scroll=False); must("Add to Kitchen"); must("New ingredient"); time.sleep(2)
    fields(["Greek yogurt"]); shot("ingredient-typed")
    was = sh(f"pidof {APP}").strip()
    sh("settings put system font_scale 1.3"); time.sleep(4); shot("ingredient-large-text")
    say("TEXT AFTER LARGER TYPE", bool(find("Greek yogurt")), "same process", sh(f"pidof {APP}").strip() == was)
    sh("settings put system font_scale 1.0"); sh("cmd uimode night yes"); time.sleep(4); shot("ingredient-night")
    say("TEXT AFTER NIGHT", bool(find("Greek yogurt"))); sh("cmd uimode night no"); time.sleep(3)
    sh("input keyevent 3"); time.sleep(3); sh(f"am kill {APP}"); time.sleep(3)
    say("ENDED", repr(sh(f"pidof {APP}").strip()), "before", was)
    sh(f"am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -f 0x10200000 -n {APP}/dev.mirafit.MainActivity")
    time.sleep(6); shot("ingredient-after-the-end"); texts()
    say("TEXT AFTER THE END", bool(find("Greek yogurt")))


def vibration(age):
    """Drags along the week strip and asks Android what reached the motor."""
    fresh(); say("VIBRATOR", sh("cmd vibrator_manager list"), sh("settings get system haptic_feedback_enabled"))
    sh("settings put system haptic_feedback_enabled 1")
    n = [n for n in nodes() if re.fullmatch(r"2026-12-\d\d", n["desc"])]
    a, b = n[-1]["box"], n[0]["box"]; y = (a[1] + a[3]) // 2
    sh(f"input swipe {(a[0]+a[2])//2} {y} {(b[0]+b[2])//2} {y} 2500"); time.sleep(1)
    out = sh("dumpsys vibrator_manager")
    say("VIBRATIONS", age); print("\n".join(l for l in out.splitlines() if "mirafit" in l or "Supported" in l or "supported" in l or "capabilit" in l.lower())[:6000], flush=True)


def tree(age):
    """What a screen reader finds on a new ingredient."""
    fresh(); must("Kitchen", scroll=False); must("Add to Kitchen", scroll=False); must("New ingredient"); time.sleep(4)
    for wait in (0, 3):
        time.sleep(wait); sh("uiautomator dump /sdcard/w.xml")
        x = adb("exec-out", "cat", "/sdcard/w.xml")
        for m in re.findall(r"<node [^>]*>", x):
            say("NODE", age, wait, " ".join(re.findall(r'(?:text|class|content-desc|hint|focused|bounds)="[^"]+"', m)))
    shot("tree-" + age)


def starting():
    """What Android shows before MiraFit is there, in a light and in a dark theme."""
    for name in ("Sky", "Graphite"):
        appearance(name); sh("am force-stop " + APP); time.sleep(1)
        sh(f"am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n {APP}/dev.mirafit.MainActivity; for i in 1 2 3 4 5 6; do screencap -p /sdcard/s$i.png; done")
        for i in range(1, 7):
            adb("pull", f"/sdcard/s{i}.png", f"/tmp/s{i}.png")
            from PIL import Image
            im = Image.open(f"/tmp/s{i}.png").convert("RGB")
            say("START", name, i, im.size, "corner", im.getpixel((60, im.size[1] - 300)), "top", im.getpixel((60, 400)))
        time.sleep(3)


def still():
    """Android's setting Remove animations."""
    for k in ("window_animation_scale", "transition_animation_scale", "animator_duration_scale"): sh(f"settings put global {k} 0")
    fresh(); must("Settings", scroll=False); must("Appearance"); time.sleep(1)
    for _ in range(3): swipe_edge(-900)
    say("STILL", bool(find("Your phone removes all animations"))); shot("still"); texts(); back(); must("Diary", scroll=False)
    log("Dinner"); must("Kitchen", scroll=False); must("Add to Kitchen"); shot("still-sheet"); must("New ingredient"); time.sleep(2); shot("still-ingredient"); texts()
    for k in ("window_animation_scale", "transition_animation_scale", "animator_duration_scale"): sh(f"settings put global {k} 1")


def moving():
    """The parts that open and close, on a real Android."""
    fresh(); must("Kitchen", scroll=False); must("Search your kitchen"); time.sleep(2); shot("kitchen-keyboard"); texts(); type_("egg", 2); shot("kitchen-typed"); back(); time.sleep(1); shot("kitchen-after")
    must("Add to Kitchen", scroll=False); must("New ingredient"); time.sleep(3); shot("after-sheet"); texts()
    fields(["Greek yogurt"]); say("TYPED AFTER A SHEET", bool(find("Greek yogurt")))


say(adb("install", "-r", OLD).strip()); start(); quiet()
step(tree, "released")
say(adb("install", "-r", NEW).strip())
step(tree, "new")
step(starting)
step(still)
step(moving)
finish()
