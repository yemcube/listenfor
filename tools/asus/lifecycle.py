#!/usr/bin/env python3
"""Rotate and process-kill each screen, and say what came back.

  lifecycle.py <worker> <out_dir> [screen...]

Needs animations off. Results go to stdout; landscape screenshots to out_dir.
"""

import os
import subprocess
import sys
import time

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import ui  # noqa: E402

PKG = "com.littyl.listenfor"
worker, out = sys.argv[1], sys.argv[2]


def sh(*cmd):
    return ui.adb(worker, "shell", *cmd).strip()


def texts():
    time.sleep(1.5)
    try:
        return [label for label, _, _ in ui.nodes(worker)]
    except SystemExit as e:
        return [f"<{e}>"]


def tap(text):
    time.sleep(0.8)
    hit = ui.find(worker, text)
    if not hit:
        raise LookupError(f"'{text}' not on screen")
    sh("input", "tap", str(hit[1]), str(hit[2]))


def type_name():
    tap("Teach a sound")
    time.sleep(1)
    sh("input", "tap", "540", "974")
    time.sleep(0.8)
    sh("input", "text", "Gate")
    sh("input", "keyevent", "KEYCODE_BACK")


def teach_record():
    type_name()
    tap("Continue")


SCREENS = {
    "home": (lambda: None, "to listen"),
    "history": (lambda: tap("History"), "History."),
    "settings": (lambda: tap("Settings"), "Settings."),
    "hearing": (lambda: tap("Hearing check"), "Knock now to test"),
    "seat": (lambda: tap("Train at your seat"), "Train at your seat"),
    "teach-name": (type_name, "Gate"),
    "teach-example": (teach_record, "Example 1 of 3"),
    "teach-recording": (lambda: (teach_record(), tap("Record")), "Example 1 of 3"),
    "missed": (lambda: (tap("History"), tap("Missed a sound")), "Which was it?"),
    "field-test": (lambda: (tap("Settings"), tap("Field test")), "Self-test"),
    "room-confirm": (lambda: (tap("Train at your seat"), tap("Start Room check")), "Use the phone speaker?"),
    "room-running": (lambda: (tap("Train at your seat"), tap("Start Room check"), tap("Use speaker")), "Room check"),
    "hearing-listening": (lambda: (tap("Hearing check"), tap("Start listening")), "Hearing check"),
}


def fresh():
    sh("am", "force-stop", PKG)
    sh("settings", "put", "system", "accelerometer_rotation", "0")
    sh("settings", "put", "system", "user_rotation", "0")
    sh("am", "start", "-n", f"{PKG}/.MainActivity")
    time.sleep(2)


def has(seen, marker):
    return any(marker.casefold() in s.casefold() for s in seen)


def crashed():
    said = ui.adb(worker, "logcat", "-d", "-b", "crash")
    return PKG in said


os.makedirs(out, exist_ok=True)
for name in sys.argv[3:] or SCREENS:
    go, marker = SCREENS[name]
    try:
        fresh()
        go()
        before = texts()
        if not has(before, marker):
            print(f"{name}: could not reach it, saw {before[:8]}")
            continue
        ui.adb(worker, "logcat", "-b", "all", "-c")
        sh("settings", "put", "system", "user_rotation", "1")
        side = texts()
        with open(f"{out}/{name}-landscape.png", "wb") as f:
            f.write(ui.adb(worker, "exec-out", "screencap", "-p", binary=True))
        sh("settings", "put", "system", "user_rotation", "0")
        back = texts()
        print(f"{name}: rotate: landscape_marker={has(side, marker)} portrait_again={has(back, marker)} crash={crashed()}")
        if not has(back, marker):
            print(f"    after rotating saw: {back[:10]}")

        fresh()
        go()
        time.sleep(1)
        ui.adb(worker, "logcat", "-b", "all", "-c")
        pid = sh("pidof", PKG)
        sh("input", "keyevent", "KEYCODE_HOME")
        time.sleep(2)
        sh("am", "kill", PKG)
        time.sleep(1)
        gone = sh("pidof", PKG)
        sh("am", "start", "-n", f"{PKG}/.MainActivity")
        time.sleep(2)
        after = texts()
        died = "yes" if gone != pid else "no (kept: foreground service or visible)"
        print(f"{name}: process death: killed={died} restored_marker={has(after, marker)} crash={crashed()}")
        if not has(after, marker):
            print(f"    came back to: {after[:10]}")
    except LookupError as e:
        print(f"{name}: {e}")
sh("am", "force-stop", PKG)
sh("settings", "put", "system", "user_rotation", "0")
