"""Puts the widgets on the home screen of an emulator and uses them there, the way a person does."""
import sys, traceback
from phone import *

HELP = f"am start -W -n {APP}/dev.mirafit.PinWidgets "


def step(f):
    try:
        say("STEP", f.__name__)
        f()
    except Exception:
        say("STEP FAILED", f.__name__)
        traceback.print_exc(file=sys.stdout)
        shot("failed-" + f.__name__)


def home(wait=1.5):
    sh("input keyevent 3")
    time.sleep(wait)


def page(dx=-800, wait=1.2):
    sh(f"input swipe {540 - dx // 2} 1500 {540 + dx // 2} 1500 200")
    time.sleep(wait)


def filling():
    sh("wm density 420")
    sh(HELP + "--ez seed true"); time.sleep(4)
    if find("Wait"): tap("Wait", scroll=False)
    start(); tap("Not now", scroll=False); shot("app"); texts(); home()


def pinning():
    for name in ("Today", "Foods", "Add", "Meals", "Macros", "Activity", "Week", "Weight"):
        sh(HELP + f"--es pin {name}")
        time.sleep(2.5)
        if name in ("Today", "Foods"): shot("ask-" + name); texts()
        done = False
        for word in ("Add automatically", "Add to home screen", "Add to Home screen"):
            n = find(word)
            if n:
                l, t, r, b = n["box"]; at((l + r) // 2, (t + b) // 2, 2.5); done = True
                break
        say("PINNED" if done else "NO BUTTON", name)
        if not done: texts()
        home()
    time.sleep(2)
    say(sh("dumpsys appwidget | grep -E 'dev.mirafit' | head -30"))


def pages(name):
    home(); home()
    for i in range(4):
        shot(f"{name}-{i}"); texts()
        page()
    home(); home()


def looking():
    pages("home")


def go_to(what):
    home(); home()
    for _ in range(5):
        n = find(what, exact=False)
        if n: return n
        page()
    say("NOT ON HOME", what); return None


def press(what, wait=2.5):
    n = go_to(what)
    if n:
        l, t, r, b = n["box"]; say("PRESS", n["desc"], n["box"]); at((l + r) // 2, (t + b) // 2, wait)
    return n


def logging_a_food():
    # Also when Android has put the app away.
    sh(f"am kill {APP}"); time.sleep(1); say("process", sh(f"pidof {APP}"))
    n = go_to("Usual"); say(n); texts()
    adds = [x for x in nodes() if x["desc"].startswith("Add ") and " kcal" in x["desc"]]
    say([x["desc"] for x in adds])
    l, t, r, b = adds[1]["box"]; at((l + r) // 2, (t + b) // 2, 0)
    for i in range(12):
        time.sleep(.5)
        if any(x["desc"].startswith("Undo") for x in nodes()): say("undo after", i); break
    shot("logged"); texts()


def undoing():
    press("Undo"); shot("undone"); texts()


def undo_goes_by_itself():
    n = go_to("Usual")
    adds = [x for x in nodes() if x["desc"].startswith("Add ") and " kcal" in x["desc"]]
    l, t, r, b = adds[0]["box"]; at((l + r) // 2, (t + b) // 2, 3); shot("logged-again")
    sh(f"am kill {APP}"); say("waiting for a minute")
    for i in range(10):
        time.sleep(10)
        if not any(x["desc"].startswith("Undo") for x in nodes()): say("undo gone after", i * 10 + 13); break
    shot("undo-over"); texts()


def opening_pages():
    for what in ("Scan", "Quick add"):
        press(what, 5); shot("open-" + what.replace(" ", "-")); texts(); back(); back(); home()


def corners_and_theme():
    sh(HELP + "--ei corners 12 --ei mode 0 --ei day 6"); time.sleep(3); home(); pages("round-light")


def day_and_night():
    sh(HELP + "--ei corners 3 --ei mode 2 --ei day 7 --ei night 3"); time.sleep(3); home()
    sh(f"am kill {APP}")
    go_to("kcal left"); shot("phone-day")
    sh("cmd uimode night yes"); time.sleep(4); shot("phone-night")
    sh("cmd uimode night no"); time.sleep(3)
    sh(HELP + "--ei mode 1 --ei night 0"); time.sleep(3)


def see_through():
    tap("See-through", scroll=False); tap("Corners of the app", scroll=False, wait=2); shot("own-look")
    tap("Close", scroll=False); home(); go_to("kcal left"); time.sleep(1); shot("own-look-home")


def its_settings():
    n = go_to("kcal left"); l, t, r, b = n["box"]; x, y = (l + r) // 2, (t + b) // 2
    sh(f"input swipe {x} {y} {x} {y} 1200"); time.sleep(1.5); shot("long-press"); texts()
    for word in ("Reconfigure", "Settings", "Widget settings", "Change widget settings", "Edit widget"):
        m = find(word, exact=False)
        if m: l, t, r, b = m["box"]; at((l + r) // 2, (t + b) // 2, 5); break
    shot("settings"); texts()


def another_meal():
    say(adb("root")); time.sleep(3); adb("wait-for-device")
    sh("settings put global auto_time 0"); say(sh("date"))
    home(); go_to("Usual"); shot("before-the-clock")
    sh("date 122519302026.00; am broadcast -a android.intent.action.TIME_SET"); time.sleep(4); say(sh("date"))
    shot("evening"); texts()


for f in (filling, pinning, looking, logging_a_food, undoing, opening_pages, corners_and_theme, day_and_night, its_settings, see_through,
          undo_goes_by_itself, another_meal):
    step(f)
say(sh("logcat -d | grep -E 'MiraFit|TRY|RemoteViews|AppWidgetHostView|FATAL' | tail -60"))
finish()
