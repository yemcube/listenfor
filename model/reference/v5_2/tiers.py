"""One continuous door listener, using exclusive 16 kHz sample ends."""

from pathlib import Path
import json

RATE = 16000
QUIET = 2 * RATE
POLICY = Path(__file__).resolve().parents[2] / "artifacts/v5_2-policy.json"


class DoorEvents:
    def __init__(self, window):
        self.window = window * RATE
        self.last = -QUIET
        self.pending = None
        self.full = False

    def cross(self, end, hard):
        """Call once per time with the strongest tier across all armed routes."""
        new = end - self.last >= QUIET
        self.last = end
        if new:
            self.full = False
        if self.full:
            return None
        if hard or (
            new and self.pending is not None and end - self.pending <= self.window
        ):
            self.full = True
            self.pending = None
            return "alert"
        if new:
            self.pending = end
            return "heads-up"
        return None


def events(points, window):
    state = DoorEvents(window)
    # Full alert wins a simultaneous crossing.
    for end, hard in sorted(points, key=lambda p: (p[0], not p[1])):
        tier = state.cross(end, hard)
        if tier:
            yield end, tier


def cuts():
    return json.loads(POLICY.read_text())
