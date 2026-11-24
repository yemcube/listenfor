"""Choose a threshold for one profile and verify response windows on its continuous clock."""

import numpy as np

from .frontend import RATE
from .trainer import calibrate


def replay_alarms(clock, scores, threshold):
    last = -10 * RATE
    alerts = []
    for end in clock[scores >= threshold]:
        if end - last >= 2 * RATE:
            alerts.append(int(end))
            last = end
    return alerts


def calibrate_stream(clock, scores, positives, negatives, default):
    """Window tuples are (prompt id, start sample inclusive, end sample exclusive)."""

    def maxima(windows):
        return [float(scores[(clock >= a) & (clock < z)].max(initial=0)) for _, a, z in windows]

    decision = calibrate(maxima(positives), maxima(negatives), default)
    alerts = replay_alarms(clock, scores, decision["threshold"])

    def conflicts(times):
        def heard(a, z):
            return any(a <= t < z for t in times)

        return [k for k, a, z in positives if not heard(a, z)] + [
            k for k, a, z in negatives if heard(a, z)
        ]

    failed = conflicts(alerts)
    if decision["status"] == "separated" and failed:
        decision.update(
            status="cooldown-conflict",
            proposed_threshold=decision["threshold"],
            proposal_conflicts=failed,
            threshold=default,
        )
        alerts = replay_alarms(clock, scores, default)
    decision["replay_conflicts"] = conflicts(alerts)
    return decision, alerts
