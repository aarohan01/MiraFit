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


def naming():
    type_("Greek yogurt"); shot("name-typed")
    enter(); focus(); type_("Acme"); enter(); focus(); shot("details")
    enter(); focus(); shot("source"); enter(); focus(); shot("after-source"); texts()


def numbers():
    for v in ("60", "10", "4", "0"):
        type_(v); enter(); focus()
    shot("numbers-typed"); texts()
    enter(); shot("after-fiber")
    if keyboard(): back()
    shot("first-done"); texts()


def wheels():
    a, u = find("Amount"), find("Unit")
    y = u["box"][3] + 190
    say("the middle of the wheels is at", y)
    return y


def scrolling_over_the_wheels():
    # A person scrolls the page with a finger that starts anywhere, also on a wheel.
    y = wheels(); swipe(800, y, -500); shot("scrolled-from-the-unit"); texts()
    y = wheels(); swipe(300, y, -500); shot("scrolled-from-the-amount"); texts()
    y = wheels(); swipe(800, y, 500); y = wheels(); shot("unit-back"); texts()


def second_unit():
    must("Add another unit", exact=False); shot("sheet"); texts()
    tap("Calories in 1 cup"); shot("sheet-calories-focused")
    type_("150"); shot("sheet-calories"); texts()
    enter(); focus(); shot("sheet-after-enter")
    if keyboard(): back(); shot("sheet-keyboard-closed")
    texts()
    tap("Add 1 cup", scroll=False); shot("cup-added"); texts()


def own_unit():
    tap("Add another unit", exact=False); shot("own-sheet"); texts()
    n = find("Unit")
    if n:
        x, y = (n["box"][0] + n["box"][2]) // 2, n["box"][3] + 190
        swipe(x, y, -500, 200); shot("own-wheel"); texts()
        tap("your own", scroll=False); shot("own-chosen"); texts()
    tap("Name of the unit, e.g. slice", scroll=False); type_("tub"); shot("own-named")
    enter(); focus(); type_("90"); shot("own-calories"); texts()
    if keyboard(): back()
    shot("own-ready")
    tap("Add 1 tub", scroll=False); shot("own-added"); texts()


def change_unit():
    tap("1 cup", scroll=False); shot("change-cup"); texts()
    n = find("Calories in 1 cup", exact=False)
    tap("Calories in 1 cup", exact=False)
    sh("input keyevent 123"); [sh("input keyevent 67") for _ in range(6)]
    type_("200"); shot("change-cup-typed"); texts()
    if keyboard(): back()
    shot("change-cup-ready"); tap("Save 1 cup", scroll=False); shot("cup-changed"); texts()


def saving():
    must("Save ingredient"); time.sleep(1); shot("saved")
    must("Greek Yogurt. Acme.", exact=False, scroll=False); shot("food-page"); texts()
    swipe_edge(-900); shot("food-page-below"); texts()
    must("1 cup", scroll=False); shot("saved-cup"); texts()
    tap("Calories in 1 cup", exact=False)
    sh("input keyevent 123"); [sh("input keyevent 67") for _ in range(6)]
    type_("300"); shot("saved-cup-typed"); texts()
    if keyboard(): back()
    shot("saved-cup-ready"); texts(); tap("Save 1 cup", scroll=False); shot("saved-cup-changed"); texts()


def logging():
    swipe_edge(900); texts(); tap("Log portion", exact=False); shot("log"); texts()
    n = find("Unit")
    if n:
        x, y = (n["box"][0] + n["box"][2]) // 2, n["box"][3] + 190
        swipe(x, y, -200, 400); shot("log-wheel"); texts()
        swipe(x, y, -600, 300); shot("log-wheel-far"); texts()
    back(); shot("after-log"); texts()


def editing():
    texts(); tap("Edit"); shot("edit"); texts()
    swipe_edge(-1000); shot("edit-below"); texts()
    back(); shot("edit-left"); texts()


for f in (opening, naming, numbers, second_unit, own_unit, saving, logging, editing):
    step(f)
finish()
