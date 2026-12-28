"""The fixed check of a release: updates the version on main with a filled diary. After that, one phone saves a new backup
and restores it. The other one has Android end the app while something is typed, and restores the old backup."""
from phone import *

OLD, NEW, PART = sys.argv[1:]
MEALS = ("Breakfast", "Morning snack", "Lunch", "Evening snack", "Dinner", "Late snack")


asked = False


def fresh():
    """Starts the app. The first time it offers Health Connect, sometimes only seconds after the Diary is there."""
    global asked
    sh(f"am force-stop {APP}")
    start()
    for _ in range(3 if asked else 15):
        if find("Not now"):
            asked = True
            return tap("Not now")
        if asked and find("Diary"):
            return
        time.sleep(1)
    asked = True


def log(meal):
    must("Diary", scroll=False)
    must("Add to " + meal)
    until("Add Protein oats", 30, True)
    must("Add Protein oats")
    must("Log portion", scroll=False)
    time.sleep(2)


def fields(words):
    """Types into the fields one by one, with a tap on each. The keyboard comes by itself, sometimes late, and moves the
    fields. A tap before that could hit a key instead."""
    for _ in range(20):
        if keyboard():
            break
        time.sleep(0.5)
    time.sleep(1)
    for i, w in enumerate(words):
        l, t, r, b = [n for n in nodes() if "EditText" in n["cls"]][i]["box"]
        at(l + (r - l) // 3, (t + b) // 2, 1.5)
        type_(w, 1)
        typed = [n for n in nodes() if "EditText" in n["cls"]][i]["text"]
        if len(typed) != len(w):
            raise LookupError(f"{len(typed)} characters came for {len(w)} typed ones")


def save(age):
    must("Settings", scroll=False)
    must("Backup")
    must("Save a backup file")
    time.sleep(1)
    fields(["sample-key-1", "sample-key-1"])
    must("Choose where to save", scroll=False)
    until("SAVE", 30, True)
    shot("picker-" + age)
    must("SAVE", scroll=False, wait=0)
    say("SAVED", age, "after", until("Saved and checked", 180), "s")
    shot("saved-" + age)


def restore(age, meals):
    fresh()
    must("Settings", scroll=False)
    must("Backup")
    must("Restore from a backup")
    until(".mfit", 60)
    files = sorted((n for n in nodes() if re.fullmatch(r"MiraFit-.*\.mfit", n["text"])), key=lambda n: n["text"])
    say("FILES THERE", [n["text"] for n in files])
    if len(files) != (2 if age == "new" else 1):
        raise LookupError("a backup is missing")
    l, t, r, b = files[-1]["box"]
    at((l + r) // 2, (t + b) // 2, 3)
    fields(["sample-key-1"])
    must("Open the file", scroll=False, wait=0)
    say("OPENED", age, "after", until("Replace diary?", 180), "s")
    must("Replace diary", scroll=False, wait=6)
    fresh()
    diary("restored-" + age, meals)


def diary(name, meals):
    """Looks at the whole day. Exactly these meals should have food."""
    must("Diary", scroll=False)
    time.sleep(1)
    found = set()
    for part in ("top", "lower", "end"):
        shot(f"diary-{name}-{part}")
        words = [n["text"] or n["desc"] for n in nodes() if n["text"] or n["desc"]]
        found |= {a for a, b in zip(words, words[1:]) if a in MEALS and " kcal" in b}
        swipe_edge(-900)
    say("MEALS WITH FOOD", name, sorted(found))
    if found != set(meals):
        raise LookupError("expected food in " + ", ".join(meals))
    fresh()


def theme(name=None):
    must("Settings", scroll=False)
    must("Appearance")
    time.sleep(1)
    if name:
        must(name)
        time.sleep(1)
    saved = sh(f"run-as {APP} cat shared_prefs/appearance.xml").replace("\n", " ")
    shot("theme")
    back()
    must("Diary", scroll=False)
    return saved


def old():
    say(adb("install", "-r", OLD).strip())
    fresh()
    global chosen
    chosen = theme("Sky")
    log("Breakfast")
    diary("old", ["Breakfast"])
    save("old")


def update():
    result = adb("install", "-r", NEW).strip()
    say(result)
    if "Success" not in result:
        raise LookupError("the update was refused")
    fresh()
    diary("updated", ["Breakfast"])
    now = theme()
    say("THEME", now)
    if now != chosen:
        raise LookupError("the theme changed from " + chosen)


def second():
    log("Lunch")
    save("new")


def killed():
    """Android ends the app behind another one. What was typed has to be there on the way back."""
    fresh()
    must("Kitchen", scroll=False)
    must("Add to Kitchen")
    must("New ingredient")
    until("Save ingredient", 20)
    for _ in range(10):
        if keyboard():
            break
        time.sleep(1)
    type_("Greek yogurt", 1)  # The cursor is in the name already, but an empty field is not among the nodes.
    if not find("Greek yogurt"):
        raise LookupError("nothing was typed")
    was = sh(f"pidof {APP}").strip()
    sh("input keyevent 3")
    time.sleep(3)
    sh(f"am kill {APP}")
    time.sleep(2)
    if sh(f"pidof {APP}").strip() == was:
        raise LookupError("Android did not end the app")
    sh(f"am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -f 0x10200000 -n {APP}/dev.mirafit.MainActivity")
    until("Greek yogurt", 30)
    shot("typed-text-after-the-end")


step(old)
step(update)
if PART == "1":
    step(second)
    step(restore, "new", ["Breakfast", "Lunch"])
else:
    step(killed)
    step(restore, "old", ["Breakfast"])
finish()
