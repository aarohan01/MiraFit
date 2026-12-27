"""Swipes back from the edge on a real Android with gesture navigation, slowly, and looks while the finger is down."""
import sys, traceback
from phone import *

def must(what, **k):
    if not tap(what, **k):
        texts(); raise LookupError("stopped at " + what)

def ev(what, x, y): sh(f"input motionevent {what} {x} {y}")

def pull(name, end="UP", y=1300, right=False):
    e = (lambda x: 1079 - x) if right else (lambda x: x)
    ev("DOWN", e(1), y)
    for x in (40, 90, 150, 220, 300, 380, 460): ev("MOVE", e(x), y)
    time.sleep(.6); shot(name + "-held"); texts()
    if end == "back":
        for x in (380, 300, 220, 150, 90, 40, 5): ev("MOVE", e(x), y)
        ev("UP", e(5), y)
    else: ev("UP", e(460), y)
    time.sleep(1.2); shot(name + "-after"); texts()

def step(f):
    try: f(); say("STEP DONE", f.__name__)
    except Exception:
        say("STEP FAILED", f.__name__); traceback.print_exc(file=sys.stdout); shot("failed-" + f.__name__)

def ready():
    sh("cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.gestural"); sh("settings put global enable_back_animation 1"); time.sleep(5)
    say(adb("install", "-r", sys.argv[1]).strip()); start()
    for _ in range(3):
        if find("Not now"): tap("Not now"); break
        time.sleep(2)
    shot("start"); texts(); say("NAV", sh("settings get secure navigation_mode"), sh("getprop ro.build.version.sdk"))

def pages():
    must("Settings", scroll=False); must("Appearance"); pull("page", end="back"); pull("page"); pull("tab", right=True)

def add_food():
    must("Add to Breakfast"); time.sleep(2); shot("add"); n = next(n for n in nodes() if n["desc"].startswith("Change ")); l, t, r, b = n["box"]; at((l + r) // 2, (t + b) // 2, 2)
    pull("quantity"); pull("add")

def asks():
    must("Add to Breakfast"); time.sleep(2); must("Quick add", scroll=False); time.sleep(1); f = next(n for n in nodes() if "EditText" in n["cls"]); l, t, r, b = f["box"]; at(l + 60, (t + b) // 2, 2); type_("300", 1.5); shot("typed")
    pull("keyboard"); pull("question"); must("Discard", scroll=False); time.sleep(1); shot("discarded"); texts()

def recipe():
    must("Kitchen", scroll=False); must("Add to Kitchen", scroll=False); time.sleep(1); pull("sheet"); must("Add to Kitchen", scroll=False); must("New recipe", scroll=False); time.sleep(3); shot("recipe-keyboard"); pull("recipe-keyboard-away"); must("Add ingredient", scroll=False); time.sleep(3); pull("search-keyboard-away"); pull("search"); pull("recipe")

def scan():
    sh(f"pm grant {APP} android.permission.CAMERA"); must("Kitchen", scroll=False); must("Add to Kitchen", scroll=False); must("Scan package", scroll=False); time.sleep(4); pull("scan")

def quick():
    must("Settings", scroll=False); must("Appearance"); sh("input swipe 1 1300 500 1300 120"); sh("input swipe 1 1300 500 1300 120"); time.sleep(1.5); shot("two-fast-swipes"); texts()

def out():
    must("Diary", scroll=False); pull("home")
    say("IN FRONT", [l.strip() for l in sh("dumpsys activity activities").splitlines() if "ResumedActivity" in l][:2])

def still():
    start(); sh("settings put global animator_duration_scale 0"); sh(f"am force-stop {APP}"); start(); must("Settings", scroll=False); must("Appearance"); pull("still"); sh("settings put global animator_duration_scale 1")

for f in (ready, pages, add_food, asks, recipe, scan, quick, out, still): step(f)
finish()
