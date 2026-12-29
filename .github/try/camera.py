"""TESTING ONLY: a label in front of the emulator's camera, from the scan to the numbers."""
from phone import *
import os, cam

FRAME = os.environ["RUNNER_TEMP"] + "/frame.png"


def show(what):
    cam.draw(what).save(FRAME + ".new", "PNG")
    os.replace(FRAME + ".new", FRAME)


def wait(what, seconds=25):
    t = time.time()
    while time.time() - t < seconds:
        if find(what, exact=False):
            say("SEEN", what, "after", round(time.time() - t), "s")
            return True
    say("NEVER SEEN", what, [n["text"] for n in nodes() if n["text"]])
    shot("never")
    print(sh("logcat -d -t 400 | grep -i camera | tail -60"))
    failed.append(what)


adb("install", "-r", "-g", sys.argv[1])
sh(f"pm grant {APP} android.permission.CAMERA")
start()
time.sleep(12)
if find("Not now"):
    tap("Not now")


def kitchen(what):
    sh(f"am force-stop {APP}")
    start()
    time.sleep(6)
    tap("Kitchen", scroll=False)
    tap("Add to Kitchen", scroll=False)
    tap(what, scroll=False, wait=3)


for what in ("label", "part"):
    show("wall")
    kitchen("Scan package")
    shot("scan-wall")
    show(what)
    wait("New ingredient")
    shot("just-after-" + what)
    wait("Read ")
    say("TEXT", [n["text"] for n in nodes() if n["text"]])
    say("WINDOWS", sh("dumpsys activity activities | grep -i 'mlkit\\|docscan\\|ResumedActivity'"))
    shot("read-" + what)
    say("FILES", sh(f"run-as {APP} ls -l cache/label-capture"))
show("wall")
kitchen("New ingredient")
tap("Scan label", scroll=False, wait=1)
for mode in ("no", "yes"):
    sh("cmd uimode night " + mode)
    tap("Camera", scroll=False, wait=3)
    shot("camera-night-" + mode)
    tap("Close camera", scroll=False)
tap("Camera", scroll=False, wait=3)
show("part")
wait("Read ")
shot("read-in-form")
finish()
