#!/usr/bin/env python3
"""Drive a worker's emulator by what is on screen.

  ui.py <worker> texts                 list visible texts and where they are
  ui.py <worker> tap <text>            tap the first element whose text or description matches
  ui.py <worker> wait <text> [secs]    wait until it appears
  ui.py <worker> shot <out.png>        screenshot

Matching is exact first, then substring, ignoring case. uiautomator cannot dump a screen that
never settles (the live door animation), so start the emulator with --no-anim for scripted runs.
"""

import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PORTS = {"w0": 5560, "w1": 5562, "w2": 5564, "w3": 5566}
ADB = os.path.expanduser("~/Android/Sdk/platform-tools/adb")


def adb(worker, *args, binary=False):
    out = subprocess.run(
        [ADB, "-s", f"emulator-{PORTS[worker]}", *args], capture_output=True, timeout=60
    )
    return out.stdout if binary else out.stdout.decode("utf-8", "replace")


def nodes(worker):
    for _ in range(3):
        said = adb(worker, "shell", "uiautomator", "dump", "/sdcard/lf-ui.xml")
        if "dumped to" in said:
            break
        time.sleep(1)
    else:
        raise SystemExit("uiautomator could not dump the screen (still animating?)")
    root = ET.fromstring(adb(worker, "exec-out", "cat", "/sdcard/lf-ui.xml", binary=True))
    found = []
    for node in root.iter("node"):
        label = node.get("text") or node.get("content-desc")
        if label:
            x1, y1, x2, y2 = map(int, re.findall(r"-?\d+", node.get("bounds")))
            found.append((label, (x1 + x2) // 2, (y1 + y2) // 2))
    return found


def find(worker, text):
    seen = nodes(worker)
    want = text.casefold()
    for test in (lambda s: s == want, lambda s: want in s):
        for label, x, y in seen:
            if test(label.casefold()):
                return label, x, y
    return None


def main():
    if len(sys.argv) < 3:
        raise SystemExit(__doc__)
    worker, command, rest = sys.argv[1], sys.argv[2], sys.argv[3:]
    if command == "texts":
        for label, x, y in nodes(worker):
            print(f"{x:5d} {y:5d}  {label}")
    elif command == "tap":
        hit = find(worker, rest[0])
        if not hit:
            raise SystemExit(f"not on screen: {rest[0]}")
        adb(worker, "shell", "input", "tap", str(hit[1]), str(hit[2]))
        print(f"tapped '{hit[0]}' at {hit[1]},{hit[2]}")
    elif command == "wait":
        end = time.time() + float(rest[1] if len(rest) > 1 else 20)
        while time.time() < end:
            if find(worker, rest[0]):
                return
            time.sleep(0.5)
        raise SystemExit(f"timed out waiting for: {rest[0]}")
    elif command == "shot":
        with open(rest[0], "wb") as out:
            out.write(adb(worker, "exec-out", "screencap", "-p", binary=True))
        print(rest[0])
    else:
        raise SystemExit(__doc__)


if __name__ == "__main__":
    main()
