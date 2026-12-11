"""One continuous door listener, using exclusive 16 kHz sample ends."""

from pathlib import Path
import json

RATE = 16000
QUIET = 2 * RATE
VISIT_QUIET = 15 * RATE  # after a full alert the visit lasts until this long with no crossing
PAIR_HOPS = 300  # impacts of a taught knock pair up when no further apart than this
LONE = 1.25  # a lone impact has to be this much stronger than a pair before it ticks
POLICY = Path(__file__).resolve().parents[2] / "artifacts/v5_2-policy.json"


class DoorEvents:
    def __init__(self, window):
        self.window = window * RATE
        self.last = -QUIET
        self.pending = None
        self.full = False

    def cross(self, end, hard):
        """Call once per time with the strongest tier across all armed routes."""
        quiet = end - self.last
        new = quiet >= QUIET
        self.last = end
        # One full alert a visit: knocking that carries on says nothing new.
        if self.full and quiet < VISIT_QUIET:
            return None
        self.full = False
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


def severity(score, single, soft, hard, pairs, low=True):
    """0 nothing, 1 a tick, 2 the full alert. On a route that pairs impacts, a matching pair is
    already the whole visit, and a lone impact only ticks."""
    if pairs:
        if score >= (soft if low else hard):
            return 2
        return int(low and single >= LONE * hard)
    if score >= hard:
        return 2
    return int(low and score >= soft)


def events(points, window):
    state = DoorEvents(window)
    # Full alert wins a simultaneous crossing.
    for end, hard in sorted(points, key=lambda p: (p[0], not p[1])):
        tier = state.cross(end, hard)
        if tier:
            yield end, tier


def cuts():
    return json.loads(POLICY.read_text())
