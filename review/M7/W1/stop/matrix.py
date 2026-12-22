#!/usr/bin/env python3
"""Stop-path matrix on a worker's emulator: python3 matrix.py <case> [<case> ...]

After every stop, at 5 s and at 65 s: no Listen For notification, no SessionService, mic free, no
overlay window; then the app is opened and Home must say "Start listening". Results are appended to
results.tsv and the raw state of each check to states.log, next to this file.
"""

import re
import struct
import subprocess
import sys
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
sys.path.insert(0, str(ROOT / "tools/asus"))
import ui  # noqa: E402

W = "w1"
P = "com.littyl.listenfor"
TILE = f"{P}/{P}.ListenTile"
CHIME = Path.home() / "lf-evidence/sounds/chime.wav"
API = None


def adb(*args):
    return ui.adb(W, *args)


def sh(command):
    return adb("shell", command)


def log(line):
    print(f"{time.strftime('%T')} {line}", flush=True)


def notes():
    """(id, title, when, flags) of every notification of ours that is showing."""
    dump = sh("dumpsys notification --noredact")
    start = dump.find("Notification List:")
    body = dump[start:] if start >= 0 else dump
    body = re.split(r"\n  (?:mArchive|Notification attention|mAttentionHelper|Zen|Snoozed)", body)[0]
    found = []
    for block in re.split(r"(?=NotificationRecord\()", body)[1:]:
        head = block.split("\n", 1)[0]
        if f"pkg={P} " not in head:
            continue
        if "leakcanary" in block.split("\n      ", 1)[0].lower() or "channel=leakcanary" in block:
            continue
        number = int(re.search(r" id=(\d+)", head).group(1))
        title = re.search(r"android\.title=\w+ \((.*)\)", block)
        when = re.search(r"\bwhen=(\d+)", block)
        flags = re.search(r"\bflags=(\S+)", block)
        found.append(
            (number, title.group(1) if title else "", int(when.group(1)) if when else 0,
             flags.group(1) if flags else "")
        )
    return found


def service():
    return "ServiceRecord" in sh(f"dumpsys activity services {P}/.SessionService")


def mic():
    ops = sh(f"dumpsys appops --package {P}")
    block = re.search(r"RECORD_AUDIO \(.*?(?=\n      \w+ \(|\Z)", ops, re.S)
    running = bool(block and "Running start at" in block.group(0))
    if API == "29":
        # The hotword app records too, so only our own active recording counts.
        active = re.search(r"(?m)^\s+session:\d+ .*pack:" + re.escape(P), sh("dumpsys audio"))
        return running or bool(active)
    flinger = sh("dumpsys media.audio_flinger")
    active = any(
        "Standby: no" in part.split("Output thread")[0]
        for part in flinger.split("Input thread")[1:]
    )
    return running or active


def overlays():
    return [
        line.strip()
        for line in sh("dumpsys window windows").splitlines()
        if re.search(r"Window #\d+ Window\{.*" + re.escape(P), line) and f"{P}/" not in line
    ]


def state():
    return {"notes": notes(), "service": service(), "mic": mic(), "overlays": overlays()}


def texts():
    for _ in range(3):
        try:
            return ui.nodes(W)
        except (SystemExit, Exception):
            time.sleep(1)
    return []


def find(text, exact=True):
    want = text.casefold()
    for label, x, y in texts():
        got = label.casefold()
        if got == want or (not exact and want in got):
            return x, y
    return None


def tap_xy(x, y):
    sh(f"input tap {x} {y}")


def tap(text, exact=True, tries=4):
    for _ in range(tries):
        hit = find(text, exact)
        if hit:
            tap_xy(*hit)
            return True
        time.sleep(1)
    return False


def need(text, exact=True):
    for _ in range(5):
        if tap(text, exact, tries=1):
            return
        sh("input swipe 540 1800 540 900 250")
        time.sleep(1)
    if not tap(text, exact):
        raise RuntimeError(f"not on screen: {text}; saw {[t[0] for t in texts()][:25]}")


def open_app():
    sh("cmd statusbar collapse")
    sh("input keyevent KEYCODE_WAKEUP")
    sh("wm dismiss-keyguard")
    sh(f"am start -n {P}/.MainActivity")
    time.sleep(2)


def background():
    sh("input keyevent KEYCODE_HOME")
    time.sleep(1)


def waiting(what, done, seconds=20):
    end = time.time() + seconds
    while time.time() < end:
        if done():
            return
        time.sleep(0.5)
    raise RuntimeError(what)


def listening():
    return service() and any(n[0] == 101 for n in notes())


def to_home():
    open_app()
    for _ in range(4):
        sh("input swipe 540 700 540 2000 120")
        time.sleep(1)
        if not find("Back") and (find("Start listening") or find("Stop listening")):
            return
        sh("input keyevent KEYCODE_BACK")
        time.sleep(1)
        open_app()
    raise RuntimeError("could not reach Home")


def start():
    to_home()
    if find("Stop listening"):
        return
    need("Start listening")
    waiting("listening did not start", listening)
    time.sleep(2)


def home_stop():
    to_home()
    need("Stop listening")


def tile():
    """A real tap on the tile, which `add-tile` put first; by command with the screen off."""
    if API == "29":
        sh("cmd statusbar expand-settings")
        time.sleep(2)
        tap_xy(196, 604)
        time.sleep(1)
        sh("cmd statusbar collapse")
        return
    if "mWakefulness=Awake" not in sh("dumpsys power"):
        sh(f"cmd statusbar click-tile {TILE}")
        return
    sh("cmd statusbar expand-notifications")
    time.sleep(2)
    tap_xy(158, 226)
    time.sleep(1)
    sh("cmd statusbar collapse")


def screen():
    """(width, pixel function) of what is on screen."""
    raw = ui.adb(W, "exec-out", "screencap", binary=True)
    width, height = struct.unpack("<II", raw[:8])
    head = len(raw) - width * height * 4

    def pixel(x, y):
        at = head + (y * width + x) * 4
        return raw[at], raw[at + 1], raw[at + 2]

    return height, pixel


def icons(look):
    """Centres of our notification icons in the shade, top first: a disc of the app's blue."""
    height, pixel = look
    groups = []
    for y in range(500, height - 400, 4):
        n = sum(
            abs(r - 32) < 12 and abs(g - 75) < 12 and abs(b - 235) < 15
            for r, g, b in (pixel(x, y) for x in range(90, 190, 4))
        )
        if n > 5:
            if groups and y - groups[-1][-1] <= 40:
                groups[-1].append(y)
            else:
                groups.append([y])
    return [(g[0] + g[-1]) // 2 for g in groups if g[-1] - g[0] > 40]


def action_text(look, x, y):
    """Whether an action label (muted blue text) is drawn around this point."""
    height, pixel = look
    return sum(
        r < 130 and g < 140 and b - r > 40
        for r, g, b in (pixel(i, j) for i in range(x - 30, x + 30, 3) for j in range(y - 18, y + 18, 3))
        if True
    ) > 8


def shade():
    sh("cmd statusbar expand-notifications")
    time.sleep(2)


def shade_stop():
    """Taps Stop on the ongoing notification, the lowest of ours."""
    if API == "29":
        return shade_stop_29()
    shade()
    for _ in range(3):
        look = screen()
        rows = icons(look)
        if rows and action_text(look, 268, rows[-1] + 195):
            tap_xy(268, rows[-1] + 195)
            time.sleep(1)
            sh("cmd statusbar collapse")
            return
        if rows:
            tap_xy(961, rows[-1] - 28)
        time.sleep(1.5)
    lost("Stop")


def shade_stop_29():
    """By pixels: a UI dump never settles while the notification's timer runs."""
    shade()
    for _ in range(4):
        look = screen()
        height, pixel = look
        ys = [y for y in range(450, height - 400, 3)
              if sum(abs(r - 32) < 12 and abs(g - 75) < 12 and abs(b - 235) < 15
                     for r, g, b in (pixel(x, y) for x in range(58, 98, 2))) > 3]
        if ys:
            row = (min(ys) + max(y for y in ys if y - min(ys) < 60)) // 2
            log(f"shade row at {row}, Stop shown={action_text(look, 90, row + 238)}")
            if action_text(look, 90, row + 238):
                tap_xy(90, row + 238)
                time.sleep(1)
                sh("cmd statusbar collapse")
                return
            tap_xy(1008, row)
        time.sleep(1.5)
    lost("Stop")


def paused_stop():
    start()
    background()
    time.sleep(5)
    log(f"showing: {[n[1] for n in notes()]}")
    record("0 stop while paused (mic held by another app)", "was paused",
           any(n[1].startswith("Not hearing") for n in notes()), str([n[1] for n in notes()]))
    shade_stop()
    stopped("0 stop while paused (mic held by another app)")


def lost(what):
    shot = HERE / f"missing-{what.replace(' ', '-')}.png"
    shot.write_bytes(ui.adb(W, "exec-out", "screencap", "-p", binary=True))
    sh("cmd statusbar collapse")
    raise RuntimeError(f"no '{what}' in the shade")


def alert_row():
    """The alert, above the silent ongoing notification (only with the glow off)."""
    shade()
    rows = icons(screen())
    if len(rows) < 2:
        lost("alert")
    return rows[0]


def inject():
    subprocess.run([str(ROOT / "tools/asus/inject.sh"), W, str(CHIME)], check=True, timeout=60)


def ring():
    for _ in range(4):
        inject()
        if any(n[0] == 102 for n in notes()):
            return
        time.sleep(4)
    raise RuntimeError("the chime raised no alert")


def record(case, step, ok, detail):
    with open(HERE / "results.tsv", "a") as out:
        out.write(f"{API}\t{case}\t{step}\t{'PASS' if ok else 'FAIL'}\t{detail}\n")
    log(f"{case} {step}: {'PASS' if ok else 'FAIL'} {detail}")


def judge(case, step, allowed=()):
    now = state()
    with open(HERE / "states.log", "a") as out:
        out.write(f"{time.strftime('%T')} api{API} {case} {step} {now}\n")
    wrong = [f"notification {n[0]} '{n[1]}'" for n in now["notes"] if n[0] not in allowed]
    if now["service"]:
        wrong.append("service running")
    if now["mic"]:
        wrong.append("mic in use")
    if now["overlays"]:
        wrong.append(f"overlay {now['overlays']}")
    record(case, step, not wrong, "; ".join(wrong))


def stopped(case, allowed=()):
    """The checks after a stop. Opening the app comes last, as it sweeps leftovers itself."""
    begun = time.time()
    time.sleep(5)
    judge(case, "+5s", allowed)
    time.sleep(max(0, 65 - (time.time() - begun)))
    judge(case, "+65s", allowed)
    open_app()
    if not find("Start listening"):
        for _ in range(3):
            sh("input keyevent KEYCODE_BACK")
            time.sleep(1)
            open_app()
            if find("Start listening"):
                break
    record(case, "home", bool(find("Start listening")), "" if find("Start listening") else
           f"saw {[t[0] for t in texts()][:20]}")
    background()


# ---- cases -----------------------------------------------------------------

def c1_home_button():
    start()
    home_stop()
    stopped("1 Home Stop button")


def c2_notification():
    start()
    background()
    shade_stop()
    stopped("2 notification Stop")


def c3_tile():
    start()
    background()
    tile()
    stopped("3 Quick Settings tile")


def alert_then(case, glow, answer):
    settings_xml(prefs(glow))
    start()
    background()
    ring()
    shown = len(overlays())
    if glow:
        record(case, "glow was showing", shown > 0, f"overlay windows={shown}")
    if answer == "pill":
        tap_xy(757, 237)  # "False alert" on the pill
    elif answer:
        y = alert_row()
        if answer == "swipe":
            sh(f"input swipe 540 {y} 1070 {y} 120")
        else:
            tap_xy({"Done": 677, "False alert": 475}[answer], y + 117)
        time.sleep(1)
        sh("cmd statusbar collapse")
    if answer:
        time.sleep(1)
        gone = not any(n[0] == 102 for n in notes())
        record(case, "answer took the alert down", gone, "")
    tile()
    stopped(case)
    settings_xml(prefs(True))


def c4_showing():
    alert_then("4a stop while the glow and alert show", True, None)


def c4_pill():
    alert_then("4b False alert on the pill, then stop", True, "pill")


def c4_done():
    alert_then("4c Done (same button as Resume), then stop", False, "Done")


def c4_false():
    alert_then("4d False alert in the shade, then stop", False, "False alert")


def c4_swipe():
    alert_then("4e swiped away, then stop", False, "swipe")


def c5_hearing():
    start()
    to_home()
    need("Hearing check")
    time.sleep(2)
    tile()
    stopped("5a stop during Hearing check")


def c5_room(how):
    to_home()
    need("Train at your seat")
    time.sleep(1)
    for _ in range(4):
        if tap("Start Room check", tries=1):
            break
        sh("input swipe 500 1800 500 600 200")
        time.sleep(1)
    time.sleep(1)
    for word in ("Use speaker", "Start anyway", "Continue", "Start", "OK"):
        if tap(word, tries=1):
            break
    waiting("Room check did not start", listening)
    time.sleep(8)
    log(f"room check showing: {[n[1] for n in notes()]}")
    if how == "button":
        need("Stop and keep")
        stopped("5b Room check, Stop and keep")
    else:
        background()
        shade_stop()
        stopped("5c Room check, notification Stop")


def c5_room_button():
    c5_room("button")


def c5_room_notification():
    c5_room("notification")


def settings_xml(body):
    """Needs `adb root`: the release-code build is not debuggable."""
    sh(f"am force-stop {P}")
    xml = f'<?xml version="1.0" encoding="utf-8" standalone="yes" ?><map>{body}</map>'
    home = f"/data/data/{P}"
    subprocess.run(
        [ui.ADB, "-s", "emulator-5562", "shell",
         f"mkdir -p {home}/shared_prefs && cat > {home}/shared_prefs/settings.xml && "
         f"chown $(stat -c %u {home}):$(stat -c %g {home}) {home}/shared_prefs "
         f"{home}/shared_prefs/settings.xml && restorecon -R {home}/shared_prefs"],
        input=xml.encode(), check=True, timeout=30,
    )


def prefs(glow, onboarded=True):
    body = f'<boolean name="onboarded" value="{str(onboarded).lower()}" />'
    body += f'<boolean name="orb" value="{str(glow).lower()}" />'
    if not onboarded:
        body += '<string name="setup-step">TryIt</string>'
    return body


def c5_tryit():
    for how, name in (("tile", "5d Try it, tile"), ("shade", "5e Try it, notification Stop")):
        settings_xml(prefs(True, onboarded=False))
        sh(f"am start -n {P}/.MainActivity")
        time.sleep(3)
        if not listening():
            for word in ("Start listening", "Try it", "Start", "Allow microphone"):
                if tap(word, tries=1):
                    break
        waiting("Try it did not start listening", listening)
        time.sleep(3)
        inject()
        time.sleep(0.3)
        log(f"try it shows: {[n[:2] for n in notes()]}")
        if how == "tile":
            tile()
        else:
            shade_stop()
        time.sleep(5)
        judge(name, "+5s")
        time.sleep(60)
        judge(name, "+65s")
    settings_xml(prefs(True))


def c6_selftest_limit():
    """Start a self-test from the app and let its 20-minute limit end it."""
    settings_xml(prefs(True) + '<boolean name="fieldTest" value="true" />')
    open_app()
    need("Settings")
    time.sleep(1)
    need("Field test")
    time.sleep(1)
    need("Self-test")
    time.sleep(1)
    need("Start self-test")
    waiting("self-test did not start", listening)
    time.sleep(5)
    title = [n[1] for n in notes() if n[0] == 101]
    record("6 self-test time limit", "recording", title == ["Recording self-test"], str(title))
    background()
    time.sleep(20 * 60 - 60)
    record("6 self-test time limit", "still recording after 19 min", listening(), "")
    waiting("the time limit did not end it", lambda: not service(), 150)
    stopped("6 self-test time limit")


def c7_background_tile_screen_off():
    start()
    background()
    sh("input keyevent KEYCODE_SLEEP")
    time.sleep(3)
    tile()
    stopped("7a screen off, tile")


def c7_screen_off_notification():
    start()
    background()
    sh("input keyevent KEYCODE_SLEEP")
    time.sleep(10)
    sh("input keyevent KEYCODE_WAKEUP")
    sh("wm dismiss-keyguard")
    time.sleep(1)
    shade_stop()
    stopped("7b after screen off, notification Stop")


def c8_recents():
    start()
    sh("input keyevent KEYCODE_APP_SWITCH")
    time.sleep(2)
    sh("input swipe 540 1200 540 50 150")
    time.sleep(3)
    gone = f"{P}/.MainActivity" not in sh("dumpsys activity recents | grep -A3 'Recent #0'")
    sh("input keyevent KEYCODE_HOME")
    record("8 swiped from recents", "still listening", listening() and gone,
           f"listening={listening()} task_gone={gone}")
    shade_stop()
    stopped("8 swiped from recents, then notification Stop")


def settle_off():
    """After rapid toggling, leave it stopped with one more stop if it ended up on."""
    time.sleep(6)
    if service():
        log("ended listening; one more stop")
        tile()


def c9_button_toggles():
    to_home()
    off = find("Start listening")
    need("Start listening")
    waiting("listening did not start", listening)
    time.sleep(2)
    on = find("Stop listening")
    tap_xy(*on)
    time.sleep(2)
    off = find("Start listening")
    adb("logcat", "-c")
    for _ in range(30):
        tap_xy(*off)
        time.sleep(0.45)
        tap_xy(*on)
        time.sleep(0.45)
    starts = adb("logcat", "-d").count("ListenForMic: start route")
    log(f"button toggles: {starts} captures started")
    crash = "FATAL EXCEPTION" in adb("logcat", "-d")
    record("9a 30 fast toggles, button", "no crash", not crash, f"captures={starts}")
    settle_off()
    stopped("9a 30 fast toggles, button")


def c9_tile_toggles():
    start()
    background()
    adb("logcat", "-c")
    # Starting from the tile collapses the shade, so it is opened for each tap. The shell's
    # click-tile command is not used: SystemUI sometimes holds those clicks and delivers them late.
    for _ in range(60):
        sh("cmd statusbar expand-notifications")
        time.sleep(0.6)
        tap_xy(158, 226)
        time.sleep(0.5)
        sh("cmd statusbar collapse")
        time.sleep(0.2)
    seen = adb("logcat", "-d")
    starts = seen.count("ListenForMic: start route")
    record("9b 30 fast toggles, tile", "no crash", "FATAL EXCEPTION" not in seen,
           f"captures={starts}")
    record("9b 30 fast toggles, tile", "toggles reached the app", starts >= 20,
           f"captures={starts} of 30")
    settle_off()
    stopped("9b 30 fast toggles, tile")


def c10_restart():
    start()
    time.sleep(8)
    home_stop()
    time.sleep(5)
    start()
    mine = [n for n in notes() if n[0] == 101]
    age = float(sh("date +%s").strip()) - (mine[0][2] / 1000 if mine else 0)
    record("10 start, stop, start", "one notification, timer from 0",
           len(notes()) == 1 and len(mine) == 1 and 0 <= age < 10,
           f"count={len(notes())} age={age:.1f}s")
    home_stop()
    stopped("10 stop after a restart")


def c11_revoke():
    start()
    background()
    sh(f"pm revoke {P} android.permission.RECORD_AUDIO")
    for wait in (5, 60):
        time.sleep(wait)
        now = state()
        with open(HERE / "states.log", "a") as out:
            out.write(f"{time.strftime('%T')} api{API} revoke +{wait} {now}\n")
        stale = [n for n in now["notes"] if n[0] != 103]
        record("11 mic revoked", f"no stale notification +{wait}",
               not stale and not now["service"] and not now["mic"] and not now["overlays"],
               f"notes={[n[:2] for n in now['notes']]} service={now['service']}")
    open_app()
    problem = [n for n in notes() if n[0] == 103]
    record("11 mic revoked", "problem notice", bool(problem) and "stopped" in problem[0][1].lower(),
           f"notes={[n[:2] for n in notes()]}")
    record("11 mic revoked", "home", bool(find("Start listening")), "")
    sh(f"pm grant {P} android.permission.RECORD_AUDIO")


def main():
    global API
    API = sh("getprop ro.build.version.sdk").strip()
    for name in sys.argv[1:]:
        log(f"== {name}")
        try:
            globals()[name]()
        except Exception as e:  # keep going; a broken step is a failed case
            record(name, "run", False, f"{type(e).__name__}: {e}"[:400])
            try:
                (HERE / f"broken-{name}.png").write_bytes(
                    ui.adb(W, "exec-out", "screencap", "-p", binary=True))
                sh("cmd statusbar collapse")
                if service():
                    tile()
                    time.sleep(3)
            except Exception:
                pass


if __name__ == "__main__":
    main()
