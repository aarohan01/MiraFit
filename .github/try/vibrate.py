"""Does everything that can be felt with a finger, and asks Android after each step what reached the vibration motor."""
import sys, traceback
from phone import *

known = set()


def felt(what):
    """The new entries of MiraFit in the list of vibrations that Android keeps."""
    global known
    time.sleep(0.6)
    now = [l.strip() for l in sh("dumpsys vibrator_manager").splitlines() if "mirafit" in l]
    new = list(dict.fromkeys(l for l in now if l not in known)); known |= set(now)
    say("FELT", what, len(new))
    for l in new[:14]: print("   ", l[:420], flush=True)


def scrollables():
    x = adb("exec-out", "cat", "/sdcard/w.xml")
    out = []
    for n in ET.fromstring(x[x.index("<"):]).iter("node"):
        if n.get("scrollable") == "true": out.append(tuple(map(int, re.findall(r"-?\d+", n.get("bounds")))))
    return out


def must(what, **k):
    if not tap(what, **k):
        texts(); raise LookupError("stopped at " + what)


def step(f):
    try:
        f(); say("STEP DONE", f.__name__)
    except Exception:
        say("STEP FAILED", f.__name__); traceback.print_exc(file=sys.stdout); shot("failed-" + f.__name__)


def fresh():
    sh(f"am force-stop {APP}"); start()
    for _ in range(3):
        if find("Not now"): tap("Not now"); break
        time.sleep(2)


def days():
    n = [n for n in nodes() if re.fullmatch(r"20\d\d-\d\d-\d\d", n["desc"])]
    return [((n["box"][0] + n["box"][2]) // 2, (n["box"][1] + n["box"][3]) // 2) for n in n]


def strip():
    fresh(); felt("nothing yet"); d = days(); y = d[0][1]
    sh(f"input swipe {d[1][0]} {y} {d[-1][0]} {y} 1500"); time.sleep(1.5); felt("week strip, slow scroll"); shot("strip")
    sh(f"input swipe {d[1][0]} {y} {d[-1][0]} {y} 120"); time.sleep(3); felt("week strip, fast scroll")
    fresh(); known_now(); d = days()
    sh(f"input swipe {d[-1][0]} {y} {d[1][0]} {y} 2500"); time.sleep(1); felt("week strip, drag from the selected day")


def known_now():
    global known
    known |= set(l.strip() for l in sh("dumpsys vibrator_manager").splitlines())


def pages():
    fresh(); known_now()
    sh("input swipe 150 1500 950 1500 300"); time.sleep(1); felt("Diary, swipe to yesterday")
    sh("input swipe 950 1500 150 1500 300"); time.sleep(1); felt("Diary, swipe back"); texts()


def calendar():
    fresh(); known_now(); must("Select date", scroll=False); time.sleep(1); shot("calendar"); texts(); felt("calendar opened")
    sh("input swipe 250 1200 850 1200 300"); time.sleep(1); felt("calendar, one month back")
    sh("input swipe 250 1200 850 1200 300"); time.sleep(1); felt("calendar, another month"); back()


def food():
    fresh(); known_now(); must("Add to Breakfast"); time.sleep(2); must("Add Protein oats"); felt("plus in Add food")
    must("Change Protein oats"); time.sleep(1.5); known_now(); shot("wheel"); texts(); nodes()
    s = [b for b in scrollables() if b[2] - b[0] < 800]; say("WHEELS", s)
    for l, t, r, b in s[:2]:
        x, y = (l + r) // 2, (t + b) // 2
        sh(f"input swipe {x} {y} {x} {y - 160} 900"); time.sleep(1.2); felt(f"wheel at {x} slowly")
        sh(f"input swipe {x} {y - 100} {x} {y + 60} 100"); time.sleep(2); felt(f"wheel at {x} quickly")
    shot("wheel-after")
    tap("Apply amount") or tap("Apply"); known_now(); must("Log portion", scroll=False); time.sleep(2); felt("logged"); shot("logged")


def delete():
    n = find("Protein oats")
    if n is None: swipe_edge(-600); n = find("Protein oats")
    l, t, r, b = n["box"]; y = (t + b) // 2; known_now()
    sh(f"input motionevent DOWN 900 {y}; " + "".join(f"input motionevent MOVE {x} {y}; " for x in range(850, 199, -50)) + "sleep 0.8")
    felt("bin red"); shot("bin")
    sh("".join(f"input motionevent MOVE {x} {y}; " for x in range(250, 851, 50))); felt("bin gray again")
    sh(f"input motionevent UP 850 {y}"); time.sleep(1); felt("let go")


def reports():
    must("Reports", scroll=False); time.sleep(2); known_now(); shot("reports"); texts()
    must("Week", scroll=False); felt("tap on Week, silent")
    sh("input swipe 150 700 950 700 300"); time.sleep(1); felt("Reports, swipe to another week"); shot("reports-earlier")
    must("Later", scroll=False); felt("arrow, silent")
    swipe_edge(-900); shot("charts"); texts(); known_now(); g = [n for n in nodes() if "graph" in n["desc"]][0]["box"]; y = (g[1] + g[3]) // 2
    sh(f"input swipe {g[0] + 40} {y} {g[2] - 40} {y} 1500"); time.sleep(1); felt("chart, slide")


def settings():
    must("Settings", scroll=False); must("Meals"); known_now(); must("Show Dinner in the Diary"); felt("switch off"); must("Show Dinner in the Diary"); felt("switch on"); back()
    must("Appearance"); time.sleep(1); swipe_edge(-1200); shot("vibration-setting"); texts(); known_now()
    must("Vibration"); felt("Vibration off, silent"); shot("vibration-off")
    say("SAVED", sh(f"run-as {APP} cat shared_prefs/appearance.xml").replace("\n", " "))
    fresh(); known_now(); d = days(); sh(f"input swipe {d[1][0]} {d[0][1]} {d[-1][0]} {d[0][1]} 1500"); time.sleep(1.5); felt("week strip while off, silent")
    must("Settings", scroll=False); must("Appearance"); time.sleep(1); swipe_edge(-1200); must("Vibration"); felt("Vibration on")


def weight():
    fresh(); must("Settings", scroll=False); must("Health Connect"); time.sleep(1); known_now(); shot("health"); texts()
    n = [n for n in nodes() if "EditText" in n["cls"]][0]; l, t, r, b = n["box"]; at((l + r) // 2, (t + b) // 2, 2); type_("81.5"); back()
    must("Save readings"); time.sleep(2); felt("readings saved")


say(adb("install", "-r", sys.argv[1]).strip())
sh("settings put system haptic_feedback_enabled 1")
say("VIBRATOR", sh("cmd vibrator_manager list"), sh("getprop ro.build.version.release"))
start()
for s in (strip, calendar, settings, weight, reports): step(s)
say("RAW"); print(sh("dumpsys vibrator_manager")[:3500], flush=True)
finish()
