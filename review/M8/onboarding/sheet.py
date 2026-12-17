#!/usr/bin/env python3
"""Drive the debug app on the emulator through the new first run and save the screens.

    python review/M8/onboarding/sheet.py [way-in] [refused] [large]   # shots into review/M8/onboarding/shots/

Needs one booted emulator (adb finds it) with the debug APK built. It clears the app's data, so run it
on a throwaway AVD. Animations are turned off so uiautomator can read each screen; the app treats that
as reduced motion, so the pictures are the still versions.
"""

import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.abspath(os.path.join(HERE, "..", "..", ".."))
SHOTS = os.path.join(HERE, "shots")
APK = os.path.join(ROOT, "app", "build", "outputs", "apk", "debug", "app-debug.apk")
ADB = os.path.join(os.environ.get("LOCALAPPDATA", ""), "Android", "Sdk", "platform-tools", "adb.exe")
PKG = "com.littyl.listenfor"


def adb(*args, binary=False, check=True):
    out = subprocess.run([ADB, *args], capture_output=True, timeout=120)
    if check and out.returncode != 0:
        raise SystemExit(f"adb {' '.join(args)} failed: {out.stderr.decode('utf-8', 'replace')}")
    return out.stdout if binary else out.stdout.decode("utf-8", "replace")


def sh(*args):
    return adb("shell", *args)


def nodes():
    for _ in range(5):
        said = sh("uiautomator", "dump", "/sdcard/vinu-ui.xml")
        if "dumped to" in said:
            break
        time.sleep(1)
    else:
        raise SystemExit("uiautomator could not read the screen")
    root = ET.fromstring(adb("exec-out", "cat", "/sdcard/vinu-ui.xml", binary=True))
    found = []
    for node in root.iter("node"):
        label = node.get("text") or node.get("content-desc")
        if label:
            x1, y1, x2, y2 = map(int, re.findall(r"-?\d+", node.get("bounds")))
            found.append((label, (x1 + x2) // 2, (y1 + y2) // 2, y1, y2))
    return found


def find(pattern):
    rx = re.compile(pattern, re.I)
    exact = re.compile("^" + pattern + "$", re.I)
    seen = nodes()
    for test in (exact, rx):
        for label, x, y, *_ in seen:
            if test.search(label):
                return label, x, y
    return None


def wait(pattern, secs=20):
    end = time.time() + secs
    while time.time() < end:
        if find(pattern):
            return
        time.sleep(0.6)
    raise SystemExit(f"timed out waiting for: {pattern}")


def scroll_down():
    sh("input", "swipe", "540", "1900", "540", "700", "350")
    time.sleep(0.5)


def nudge(pixels):
    """A short scroll, for when a whole page jump skips the part to show."""
    sh("input", "swipe", "540", "1800", "540", str(1800 - pixels), "500")
    time.sleep(0.6)


def scroll_up():
    sh("input", "swipe", "540", "600", "540", "1900", "350")
    time.sleep(0.5)


def tap(pattern, scrolls=6):
    """Tap what matches. If it isn't on screen, look up the page first, then down it."""
    if find(pattern) is None:
        for _ in range(4):
            scroll_up()
            if find(pattern):
                break
    for _ in range(scrolls + 1):
        hit = find(pattern)
        if hit:
            sh("input", "tap", str(hit[1]), str(hit[2]))
            time.sleep(0.9)
            return
        scroll_down()
    raise SystemExit(f"not on screen: {pattern}")


def shot(name):
    time.sleep(0.8)
    os.makedirs(SHOTS, exist_ok=True)
    with open(os.path.join(SHOTS, name + ".png"), "wb") as out:
        out.write(adb("exec-out", "screencap", "-p", binary=True))
    print("shot", name)


def fresh(grant=False):
    sh("am", "force-stop", PKG)
    sh("pm", "clear", PKG)
    if grant:
        for permission in ("RECORD_AUDIO", "POST_NOTIFICATIONS"):
            sh("pm", "grant", PKG, "android.permission." + permission)
    sh("am", "start", "-n", f"{PKG}/.MainActivity")
    time.sleep(2)


def setup_device():
    adb("wait-for-device")
    adb("install", "-r", APK)
    for scale in ("animator_duration_scale", "transition_animation_scale", "window_animation_scale"):
        sh("settings", "put", "global", scale, "0")
    sh("cmd", "uimode", "night", "no")
    sh("settings", "put", "system", "font_scale", "1.0")


def main_way_in():
    # The main way in: one tap, two system dialogs, one answer.
    fresh()
    wait("Start listening")
    shot("01-welcome")
    tap("Start listening")
    wait("While using the app")
    shot("02-system-microphone")
    tap("While using the app")
    wait(r"^Allow$")
    shot("03-system-notifications")
    tap(r"^Allow$")
    wait("Does your door sound like most doors")
    shot("04-question")

    # An unusual door goes straight to Quick teach, and can be skipped.
    tap("No, it.s different")
    wait("Name your sound")
    shot("05-quick-teach")
    sh("input", "keyevent", "KEYCODE_BACK")
    wait("Does your door sound like most doors")

    tap("Yes, a normal knock")
    wait("Vinu is listening")
    shot("06-home-listening")
    scroll_down()
    shot("07-home-cards")
    scroll_up()

    # Try it is a card on Home.
    tap("Try it now")
    wait("Put the phone down")
    shot("08-try-it")
    tap("Not now")
    wait("Listening")

    # Settings keeps what setup used to ask.
    tap("^Settings$")
    wait("Alert strength")
    nudge(700)
    shot("09-settings-alerts")
    tap("^Strong$")
    nudge(300)
    shot("10-settings-lock-screen-row")
    tap("^Gentle$")
    tap("^Home$")
    wait("Stop listening")
    tap("Stop listening")



def refused():
    # The microphone refused: a short note, then Home says what is missing.
    fresh()
    wait("Start listening")
    tap("Start listening")
    wait(r"Don.t allow")
    tap(r"Don.t allow")
    wait(r"Don.t allow")
    tap(r"Don.t allow")
    wait("without the microphone")
    shot("11-welcome-microphone-refused")
    tap("^Not now$")
    wait("Does your door sound like most doors")
    tap("Yes, a normal knock")
    wait("Not ready yet")
    shot("12-home-microphone-off")



def large_text():
    # Large text on the two new screens.
    sh("settings", "put", "system", "font_scale", "2.0")
    fresh(grant=True)
    wait("Hear your door")
    shot("13-welcome-large-text")
    tap("Start listening")
    wait("Does your door sound like most doors")
    shot("14-question-large-text")
    scroll_down()
    scroll_down()
    shot("15-question-large-text-end")
    sh("settings", "put", "system", "font_scale", "1.0")


def main():
    only = sys.argv[1:] or ["way-in", "refused", "large"]
    setup_device()
    try:
        if "way-in" in only:
            main_way_in()
        if "refused" in only:
            refused()
        if "large" in only:
            large_text()
    finally:
        sh("settings", "put", "system", "font_scale", "1.0")
        sh("am", "force-stop", PKG)
        for scale in ("animator_duration_scale", "transition_animation_scale", "window_animation_scale"):
            sh("settings", "put", "global", scale, "1")
    print("done")


if __name__ == "__main__":
    main()
