"""One continuous door listener, using exclusive 16 kHz sample ends."""

from pathlib import Path
import json

RATE = 16000
QUIET = 2 * RATE
VISIT_QUIET = 15 * RATE  # a knock visit that has alerted ends after this long without a knock,
VISIT_MAX = 30 * RATE  # or this long after its alert
RING_AGAIN = 4 * RATE  # a ring this long after the last bell alert is someone ringing again
RING_ANSWERED = RATE // 2  # a ring still sounding at an answer is new only after this much quiet
PAIR_HOPS = 300  # impacts of a taught knock pair up when no further apart than this
LONE = 1.25  # a lone impact has to be this much stronger than a pair before it ticks
POLICY = Path(__file__).resolve().parents[2] / "artifacts/v5_2-policy.json"


class DoorEvents:
    """A knock visit gets one full alert, until 15 s pass with no knock or 30 s pass since that
    alert. A bell is its own news and is never hidden by knocking, and ringing again alerts
    again. The owner's answer ends the visit."""

    def __init__(self, window):
        self.window = window * RATE
        self.last_knock = -VISIT_QUIET
        self.last_bell = -QUIET
        self.pending = None
        self.knocked = None
        self.rang = False
        self.rang_at = None
        self.ring_gap = QUIET

    def answered(self):
        """The owner has answered: whatever sounds next is news again."""
        self.knocked = None
        self.pending = None
        self.ring_gap = RING_ANSWERED

    def cross(self, end, hard, bell=False):
        """Call once per time with the strongest tier across all armed routes."""
        quiet = end - (self.last_bell if bell else self.last_knock)
        new = end - max(self.last_knock, self.last_bell) >= QUIET
        again = False
        if bell:
            self.last_bell = end
            again = self.rang_at is not None and RING_AGAIN <= end - self.rang_at <= self.window
            if again or quiet >= self.ring_gap:
                self.rang = False
            if self.rang:
                return None
        else:
            self.last_knock = end
            if self.knocked is not None and quiet < VISIT_QUIET and end - self.knocked < VISIT_MAX:
                return None
            self.knocked = None
            # The strikes of a ring that has just alerted are not a knock as well.
            if self.rang and end - self.last_bell < QUIET:
                return None
        if hard or again or (
            new and self.pending is not None and end - self.pending <= self.window
        ):
            if bell:
                self.rang = True
                self.rang_at = end
                self.ring_gap = QUIET
            else:
                self.knocked = end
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
