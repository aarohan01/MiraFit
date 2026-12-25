"""Adds an ingredient with several units from start to finish, the way a person does it."""
import sys, traceback
from phone import *


def must(what, **k):
    if not tap(what, **k):
        finish()
        sys.exit("stopped at " + what)


def step(f):
    try:
        f()
    except Exception:
        say("STEP FAILED", f.__name__)
        traceback.print_exc(file=sys.stdout)
        shot("failed-" + f.__name__)


def opening():
    start(); shot("start")
    for _ in range(3):
        if find("Not now"):
            tap("Not now")
            break
        time.sleep(2)
    shot("diary"); texts()
    must("Kitchen", scroll=False); shot("kitchen"); texts()
    must("Add to Kitchen", scroll=False); shot("add-menu"); texts()
    must("New ingredient", scroll=False); shot("new"); texts()


def fill(*values):
    for v in values:
        type_(v); enter(); focus()


def clear():
    sh("input keyevent 123"); [sh("input keyevent 67") for _ in range(8)]


def first_unit():
    type_("Greek yogurt"); shot("name-typed"); enter(); shot("after-name"); must("Save ingredient", scroll=False); shot("no-unit"); texts()
    must("Weight", scroll=False); shot("weight-open"); texts()
    fill("60", "10", "4", "0", "0.4"); shot("numbers-typed"); texts()
    must("Save", scroll=False); shot("first-saved"); texts()


def cup():
    must("Volume"); shot("cup-open"); texts()
    type_("150"); shot("cup-typed"); texts(); enter(); shot("cup-after-enter")
    must("1 cup"); shot("amount"); texts(); tap("⅓"); shot("third"); tap("1"); tap("1 cup")
    # A finger that scrolls the page changes nothing in it.
    for x in (300, 540, 900): swipe(x, 1300, -400); swipe(x, 900, 400)
    shot("scrolled"); texts(); must("Save", scroll=False); shot("cup-saved"); texts()


def own_unit():
    must("Your own"); shot("own-open"); texts(); type_("tub"); enter(); focus(); shot("own-named"); type_("90"); shot("own-typed"); texts()
    must("Save", scroll=False); shot("own-saved"); texts()


def half_typed():
    must("Count"); type_("30"); must("1 cup"); shot("waiting"); texts(); tap("Cancel")
    must("Save ingredient", scroll=False); shot("save-first"); texts(); tap("Cancel"); shot("all-saved"); texts()


def change_unit():
    must("1 cup"); shot("change-cup"); tap("150"); clear(); type_("200"); shot("change-cup-typed"); texts()
    must("Save", scroll=False); shot("cup-changed"); texts()
    must("1 tub"); tap("Remove"); shot("tub-removed"); texts(); tap("Undo", scroll=False); shot("tub-back"); texts()


def saving():
    tap("Add brand, details or a photo"); type_("Acme"); shot("brand"); texts()
    must("Save ingredient", scroll=False); time.sleep(1); shot("saved")
    must("Greek Yogurt. Acme.", exact=False, scroll=False); shot("food-page"); texts()
    tap("1 cup"); shot("food-cup"); texts()


def logging():
    swipe_edge(900); tap("Log portion", exact=False); shot("log"); texts()
    n = find("Unit")
    if n:
        x, y = (n["box"][0] + n["box"][2]) // 2, n["box"][3] + 190
        swipe(x, y, -200, 400); shot("log-wheel"); texts()
    back(); shot("after-log"); texts()


def editing():
    texts(); tap("Add or change units"); shot("edit"); texts()
    must("1 cup"); tap("200"); clear(); type_("300"); shot("edit-cup"); texts(); must("Save", scroll=False)
    must("Save ingredient", scroll=False); time.sleep(1); shot("edit-saved"); texts()


def scanning():
    tap("Add to Kitchen", scroll=False); tap("New ingredient", scroll=False); back(); tap("Scan label", scroll=False); shot("scan"); texts()


for f in (opening, first_unit, cup, own_unit, half_typed, change_unit, saving, logging, editing, scanning):
    step(f)
finish()
