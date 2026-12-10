#!/usr/bin/env python3
"""Open every setup step and main screen on lf_w2, screenshot it and audit the accessibility tree.

  a11y.py <font-scale> <outdir>

For each tappable node it checks there is something for TalkBack to say (own or child text) and that
it is at least 48 dp both ways. It prints the reading order too. Needs the debug build.
"""

import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

ADB = os.path.expanduser("~/Android/Sdk/platform-tools/adb")
SERIAL = "emulator-5564"
PKG = "com.littyl.listenfor"
APK = os.path.join(os.path.dirname(__file__), "../../../app/build/outputs/apk/debug/app-debug.apk")
TARGET = 126  # 48 dp at 420 dpi


def adb(*args, data=None, binary=False):
    out = subprocess.run(
        [ADB, "-s", SERIAL, *args], capture_output=True, timeout=90, input=data
    ).stdout
    return out if binary else out.decode("utf-8", "replace")


def tree():
    for _ in range(4):
        if "dumped to" in adb("shell", "uiautomator", "dump", "/sdcard/lf-ui.xml"):
            return ET.fromstring(adb("exec-out", "cat", "/sdcard/lf-ui.xml", binary=True))
        time.sleep(1)
    raise SystemExit("could not dump the screen")


def said(node):
    words = [n.get("text") or n.get("content-desc") for n in node.iter("node")]
    return " / ".join(w for w in words if w)


def seed(step, strong=False):
    xml = "<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map>"
    if step:
        xml += f'<string name="setup-step">{step}</string>'
    else:
        xml += '<boolean name="onboarded" value="true" />'
    if strong:
        xml += '<boolean name="strong" value="true" />'
    xml += "</map>"
    adb("shell", "am", "force-stop", PKG)
    adb("shell", f"run-as {PKG} sh -c 'mkdir -p shared_prefs; cat > shared_prefs/settings.xml'", data=xml.encode())
    adb("shell", "am", "start", "-W", "-n", f"{PKG}/.MainActivity")
    time.sleep(2.5)


def audit(name, out, report):
    root = tree()
    with open(os.path.join(out, f"{name}.png"), "wb") as f:
        f.write(adb("exec-out", "screencap", "-p", binary=True))
    app = [n for n in root.iter("node") if n.get("package") == PKG]
    scrolls = [bounds(n) for n in app if n.get("scrollable") == "true"]
    bad = []
    order = []
    for n in app:
        label = n.get("text") or n.get("content-desc")
        if label:
            order.append(label)
        if n.get("clickable") != "true" and n.get("checkable") != "true":
            continue
        x1, y1, x2, y2 = bounds(n)
        words = said(n)
        # A control cut off by the scroll edge reports only its visible part.
        cut = any(y1 <= s[1] or y2 >= s[3] for s in scrolls)
        if not words and not cut:
            bad.append(f"no label at {x1},{y1},{x2},{y2}")
        if (x2 - x1 < TARGET or y2 - y1 < TARGET) and not cut:
            bad.append(f"small target {x2 - x1}x{y2 - y1}px: {words}")
    report.append(f"## {name}\nreading order: {' | '.join(order)}")
    report.extend(f"PROBLEM: {b}" for b in bad)
    return len(bad)


def bounds(n):
    return tuple(map(int, re.findall(r"-?\d+", n.get("bounds"))))


def main():
    scale, out = sys.argv[1], sys.argv[2]
    os.makedirs(out, exist_ok=True)
    adb("uninstall", PKG)
    adb("install", APK)
    for k in ("window_animation_scale", "transition_animation_scale", "animator_duration_scale"):
        adb("shell", "settings", "put", "global", k, "0")
    adb("shell", "settings", "put", "system", "font_scale", scale)
    report, problems = [], 0
    try:
        for step in ("Welcome", "How", "Microphone", "Notifications"):
            seed(step)
            problems += audit(f"setup-{step}", out, report)
        for p in ("RECORD_AUDIO", "POST_NOTIFICATIONS"):
            adb("shell", "pm", "grant", PKG, f"android.permission.{p}")
        for step in ("Headphones", "Spot", "Teach", "Alerts", "FullScreen", "Battery", "TryIt", "Done"):
            seed(step, strong=step == "FullScreen")
            problems += audit(f"setup-{step}", out, report)
        seed(None)
        problems += audit("home", out, report)
        for tab in ("History", "Settings"):
            for n in tree().iter("node"):
                if n.get("text") == tab:
                    x1, y1, x2, y2 = bounds(n)
                    adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
                    break
            time.sleep(1.5)
            problems += audit(tab.lower(), out, report)
    finally:
        adb("shell", "settings", "put", "system", "font_scale", "1.0")
    with open(os.path.join(out, "audit.md"), "w") as f:
        f.write(f"# Accessibility tree, font scale {scale}: {problems} problems\n\n")
        f.write("\n".join(report) + "\n")
    print(f"font {scale}: {problems} problems")


main()
