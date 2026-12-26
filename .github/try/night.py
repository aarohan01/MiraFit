"""Midnight on the home screen: with the phone in use, asleep, in power saving, and after a restart or an update."""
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


def clock():
    return sh("date '+%m-%d %H:%M:%S'").strip()


def widget_page():
    home()
    for _ in range(4):
        if today(): return
        sh("input swipe 940 1500 140 1500 200"); time.sleep(1.2)
    say("NO WIDGET ON ANY PAGE")


def today():
    """What the Today widget says."""
    n = next((n for n in nodes() if ". Calories " in n["desc"]), None)
    return n and n["desc"][:60]


def set_clock(day, time_):
    sh(f"date {day}{time_[:2]}{time_[3:5]}2026.{time_[6:]}; am broadcast -a android.intent.action.TIME_SET")
    time.sleep(6)


def filling():
    sh("wm density 420"); say(adb("root")); time.sleep(3); adb("wait-for-device")
    sh("settings put global auto_time 0"); sh("settings put system screen_off_timeout 1800000")
    sh(HELP + "--ez seed true"); time.sleep(4)
    if find("Wait"): tap("Wait", scroll=False)
    start(); tap("Not now", scroll=False); home()
    sh(HELP + "--es pin Today"); time.sleep(3)
    for word in ("Add automatically", "Add to home screen", "Add to Home screen"):
        n = find(word)
        if n:
            l, t, r, b = n["box"]; at((l + r) // 2, (t + b) // 2, 2.5); break
    home(); home()
    for _ in range(3):
        if today(): break
        sh("input swipe 940 1500 140 1500 200"); time.sleep(1.2)
    say(clock(), today()); shot("placed")


def larger():
    n = next(n for n in nodes() if ". Calories " in n["desc"])
    l, t, r, b = n["box"]; x, y = (l + r) // 2, (t + b) // 2
    say("before", n["box"])
    sh(f"input swipe {x} {y} {x} {y} 1200"); time.sleep(1.5); shot("held"); texts()
    sh(f"input swipe {x} {b} {x} {min(b + 700, 1900)} 900"); time.sleep(2); shot("pulled")
    back(); back(); time.sleep(1)
    n = next((n for n in nodes() if ". Calories " in n["desc"]), None); say("after", n and n["box"]); shot("larger")


def light():
    sh(HELP + "--ei corners 12 --ei mode 0 --ei day 6"); time.sleep(3); home(); shot("light")
    sh(HELP + "--ei corners 3 --ei mode 1 --ei night 0"); time.sleep(3); home()


def tapping():
    """Presses every part of the widget that says it can be pressed."""
    widget_page()
    parts = [n for n in nodes() if n["click"] and n["box"][3] < 1800 and n["box"][1] > 200]
    say([(n["desc"][:40], n["box"]) for n in parts])
    for n in parts:
        word = n["desc"]; widget_page()
        l, t, r, b = n["box"]; say("PRESS", word[:70], n["box"]); at((l + r) // 2, (t + b) // 2, 4)
        shot("tap-" + word.split(".")[0].replace(" ", "-")[:20]); texts()
        for _ in range(3): back(.6)
    home()


def others():
    for name in ("Macros", "Activity"):
        sh(HELP + f"--es pin {name}"); time.sleep(3)
        for word in ("Add automatically", "Add to home screen", "Add to Home screen"):
            n = find(word)
            if n:
                l, t, r, b = n["box"]; at((l + r) // 2, (t + b) // 2, 2.5); break
        home()
    home(); sh("input swipe 940 1500 140 1500 200"); time.sleep(1.5); shot("macros-and-steps"); texts()
    sh("input swipe 940 1500 140 1500 200"); time.sleep(1.5); shot("macros-and-steps-2"); home(); home()


def watch(day, seconds):
    """Waits until the widget shows a day without food."""
    end = time.time() + seconds
    while time.time() < end:
        said = today()
        if said and ". Calories 0 of" in said:
            say(clock(), "NEW DAY SHOWN", said); return True
        time.sleep(1)
    say(clock(), "STILL THE OLD DAY", today())
    return False


def fill_today():
    sh(HELP + "--ez seed true"); time.sleep(5); home(1)
    if not today():
        home()
    for _ in range(3):
        if today(): break
        sh("input swipe 940 1500 140 1500 200"); time.sleep(1.2)
    sh(f"am kill {APP}"); time.sleep(1)
    say(clock(), "process", repr(sh(f"pidof {APP}").strip()), today())


def jobs():
    say(sh(f"dumpsys jobscheduler {APP} | grep -E 'JOB #|Required constraints|Unsatisfied|minimum latency|Minimum latency|Run time|ready' | head -20"))


def midnight_in_use():
    set_clock("1229", "23:58:40"); fill_today(); jobs()
    watch("1230", 150); shot("in-use")


def midnight_asleep():
    set_clock("1228", "23:58:00"); fill_today()
    sh("dumpsys battery unplug; input keyevent 223"); time.sleep(2)
    say(sh("dumpsys deviceidle force-idle deep"), clock())
    time.sleep(170); say(clock()); jobs()
    sh("dumpsys deviceidle unforce; input keyevent 224; wm dismiss-keyguard"); say(clock(), "awake"); shot("first-look")
    watch("1229", 120); shot("asleep")
    sh("dumpsys battery reset")


def midnight_saving_power():
    set_clock("1227", "23:58:00"); fill_today()
    sh("dumpsys battery unplug"); say(sh("cmd power set-mode 1"), sh("settings get global low_power"))
    watch("1228", 240); jobs(); shot("saving-power")
    sh("cmd power set-mode 0; dumpsys battery reset"); say("power saving off", clock()); time.sleep(5)
    say("tree", len(nodes()), today()); shot("saving-off"); widget_page(); say(clock(), today()); shot("saving-off-page")


def after_an_update():
    fill_today(); say(adb("install", "-r", "app/build/outputs/apk/debug/app-debug.apk")); time.sleep(6)
    say(clock(), today()); shot("updated")


def after_a_restart():
    fill_today(); adb("reboot"); time.sleep(20); subprocess.run(["adb", "wait-for-device"], timeout=200)
    for _ in range(90):
        if sh("getprop sys.boot_completed").strip() == "1": break
        time.sleep(2)
    time.sleep(12); sh("wm dismiss-keyguard; input keyevent 82"); home(); home()
    for _ in range(3):
        if today(): break
        sh("input swipe 940 1500 140 1500 200"); time.sleep(1.2)
    for _ in range(10):
        if today(): break
        time.sleep(3)
    say(clock(), today()); shot("restarted")


for f in (filling, larger, tapping, midnight_saving_power):
    step(f)
say(sh("logcat -d | grep -E 'MiraFit|TRY|RemoteViews|AppWidgetHostView|FATAL' | tail -40"))
finish()
