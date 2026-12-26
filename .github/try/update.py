"""Updates 0.6.16 to the new version with a filled diary, then damages the diary file, the way a phone could."""
import sys, traceback
from phone import *

OLD, NEW = sys.argv[1:]
RUN = f"run-as {APP} "


def must(what, **k):
    if not tap(what, **k):
        finish()
        sys.exit("stopped at " + what)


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


def saving():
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


step(fill_old)
step(update)
step(damage, "damaged", "head -c 20000 /dev/urandom > databases/mirafit.db; rm -f databases/mirafit.db-wal databases/mirafit.db-shm")
step(recover)
step(damage, "gone", "rm -f databases/mirafit.db*")
step(recover)
step(saving)
finish()
