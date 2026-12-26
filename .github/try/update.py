"""Updates 0.6.17 to the new version with a filled diary, scans with the camera, then damages the diary file."""
import os, subprocess, sys, traceback
from phone import *

OLD, NEW, FRAME = sys.argv[1:]
RUN = f"run-as {APP} "


def must(what, **k):
    if not tap(what, **k):
        texts()
        raise LookupError("stopped at " + what)


def files():
    say("FILES", sh(RUN + "ls -la databases no_backup").replace("\n", " / "))


def quiet():
    for _ in range(3):
        if find("Not now"):
            tap("Not now")
            return
        time.sleep(2)


def fill_old():
    say(adb("install", "-r", OLD).strip())
    start(); quiet()
    must("Add to Breakfast"); must("Add Protein oats"); shot("old-choosing"); texts()
    must("Log portion", scroll=False); time.sleep(1); shot("old-diary"); texts()
    must("Settings", scroll=False); must("Goals"); shot("old-goals"); texts(); back(); must("Diary", scroll=False)
    sh(f"am force-stop {APP}"); files()


def update():
    say(adb("install", "-r", NEW).strip())
    start(); quiet(); shot("new-diary"); texts()
    sh("input keyevent 3"); time.sleep(3); files()
    start(); must("Settings", scroll=False); must("Backup"); shot("backup-page"); texts()


def damage(name, what):
    sh(f"am force-stop {APP}")
    sh(RUN + "sh -c '" + what + "'"); files()
    start(); shot(name); texts()


def recover():
    must("Second copy", exact=False); shot("asks"); texts()
    must("Restore diary", scroll=False); time.sleep(3); quiet(); shot("recovered"); texts()
    sh(f"am force-stop {APP}"); start(); shot("after-restart"); texts(); files()


def fresh():
    # The camera app stands on top of MiraFit when there is no scanner by Google.
    sh("am force-stop com.android.camera2"); sh(f"am force-stop {APP}"); start(); quiet()


def saving():
    fresh()
    must("Settings", scroll=False); must("Backup"); must("Save a backup file"); shot("passphrase"); texts()
    type_("sample-key-1"); enter(); type_("sample-key-1"); shot("typed-twice"); texts()
    must("Choose where to save", scroll=False); time.sleep(3); shot("picker"); texts()
    for word in ("SAVE", "Save"):
        if find(word):
            tap(word, scroll=False)
            break
    time.sleep(4); shot("saved"); texts()


def step(f, *a):
    try:
        f(*a)
    except Exception:
        say("STEP FAILED", f.__name__)
        traceback.print_exc(file=sys.stdout)
        shot("failed-" + f.__name__)


def camera(what):
    subprocess.run([sys.executable, ".github/try/cam.py", what, FRAME], check=True)
    time.sleep(2)


def allow():
    for word in ("While using the app", "Allow", "Only this time"):
        if find(word):
            tap(word, scroll=False, wait=3)
            return


def wait(what, seconds=40):
    for _ in range(seconds // 2):
        if find(what, exact=False): return True
        time.sleep(1.5)
    say("NEVER CAME", what)


def scan():
    camera("wall"); fresh()
    must("Add to Lunch"); must("Scan package", scroll=False); shot("camera-question"); texts()
    allow(); time.sleep(3); shot("camera-wall"); texts()
    camera("barcode"); shot("camera-aimed")
    if not wait("Select food"): camera("side"); wait("Select food")
    shot("camera-barcode"); texts()
    must("Select food", scroll=False); must("Log portion", scroll=False); time.sleep(1); shot("scanned-diary"); texts()
    must("Add to Dinner"); must("Scan package", scroll=False); wait("You already have", 20) or (camera("side"), wait("You already have", 20)); shot("camera-again"); texts(); back(); back(); time.sleep(1); texts()


def scan_label():
    camera("wall"); fresh(); must("Kitchen", scroll=False); must("Add to Kitchen"); must("Scan package", scroll=False); time.sleep(3)
    camera("label"); shot("camera-label-near"); time.sleep(4); shot("camera-label"); texts(); time.sleep(5); shot("label-next"); texts(); back(); time.sleep(2); shot("label-back"); texts()


def dishes():
    fresh(); must("Add to Dinner"); must("Search foods and recipes", scroll=False); type_("rajma", 3); shot("rajma"); texts()


def goals():
    """The choice of the calorie goal, on the diary from 0.6.17 with its typed goal."""
    fresh(); must("Settings", scroll=False); must("Goals"); shot("goal-fixed"); texts()
    must("By weight", scroll=False); shot("goal-asks"); texts(); must("Lose", scroll=False); time.sleep(1); shot("goal-by-weight"); texts()
    must("Fixed", scroll=False); time.sleep(1); shot("goal-fixed-again"); texts()


def privacy():
    fresh(); must("Settings", scroll=False); must("Privacy"); shot("privacy"); texts(); back()


def restore(age):
    """The file that was saved last, or the one from before the update."""
    fresh(); must("Settings", scroll=False); must("Backup"); must("Restore from a backup"); time.sleep(3); shot("restore-" + age); texts()
    names = [n for n in nodes() if n["text"].startswith("MiraFit-") and n["text"].endswith(".mfit")]
    say("FILES THERE", [n["text"] for n in names])
    if not names: return
    n = sorted(names, key=lambda n: n["text"])[0 if age == "old" else -1]
    l, t, r, b = n["box"]; at((l + r) // 2, (t + b) // 2, 3); shot("restore-key-" + age); texts()
    type_("sample-key-1"); enter(); tap("Open the file", scroll=False, wait=5); shot("restore-opened-" + age); texts()
    tap("Replace diary", scroll=False, wait=4); quiet(); must("Diary", scroll=False); shot("restored-" + age); texts()


def backup_takes():
    """How long a new backup takes, and whether it opens again."""
    say(adb("install", "-r", NEW).strip()); start(); quiet()
    must("Add to Breakfast"); must("Add Protein oats"); must("Log portion", scroll=False); time.sleep(1)
    must("Settings", scroll=False); must("Backup"); must("Save a backup file")
    type_("sample-key-1"); enter(); type_("sample-key-1")
    must("Choose where to save", scroll=False); time.sleep(3)
    save = find("SAVE") or find("Save"); l, t, r, b = save["box"]
    began = time.time(); at((l + r) // 2, (t + b) // 2, 0)
    done = wait("Saved and checked", 90); say("SAVED" if done else "NOT SAVED", "after", round(time.time() - began, 1), "s"); shot("saved-new"); texts()
    say(sh("ls -la /sdcard/Download").replace("\n", " / "))
    fresh(); must("Settings", scroll=False); must("Backup"); must("Restore from a backup"); time.sleep(3)
    n = next(n for n in nodes() if n["text"].endswith(".mfit")); l, t, r, b = n["box"]; at((l + r) // 2, (t + b) // 2, 3)
    type_("sample-key-1"); enter(); began = time.time(); tap("Open the file", scroll=False, wait=0)
    done = wait("Replace diary?", 60); say("OPENED" if done else "NOT OPENED", "after", round(time.time() - began, 1), "s"); shot("opened-new"); texts()
    tap("Replace diary", scroll=False, wait=5); fresh(); shot("restored-new"); texts()


def dishes_later():
    fresh(); must("Add to Dinner"); must("Search foods and recipes", scroll=False); type_("rajma", 3)
    began = time.time(); wait("Indian dishes", 90); say("DISHES after", round(time.time() - began, 1), "s"); shot("rajma"); texts()


step(backup_takes)
step(dishes_later)
finish()
