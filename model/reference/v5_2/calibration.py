from .tiers import events


def calibrate(clock, scores, positives, negatives, soft, hard, window):
    """Fit on labelled windows, then replay both tiers on the continuous clock."""

    def maxima(rows):
        return [
            float(scores[(clock >= a) & (clock < z)].max(initial=0)) for _, a, z in rows
        ]

    def replay(low, high):
        return list(
            events(
                (
                    (int(t), bool(s >= high))
                    for t, s in zip(clock[scores >= low], scores[scores >= low])
                ),
                window,
            )
        )

    p, n = maxima(positives), maxima(negatives)
    before = replay(soft, hard)
    status = "insufficient"
    low, high = soft, hard
    if p and n:
        floor, top = max(n), min(p)
        status = "overlap"
        if floor < top:
            low = floor + (top - floor) * 0.25
            high = floor + (top - floor) * 0.5
            proposed = replay(low, high)
            if all(
                any(a <= t < z and tier == "alert" for t, tier in proposed)
                for _, a, z in positives
            ) and all(
                not any(a <= t < z for t, _ in proposed) for _, a, z in negatives
            ):
                status = "separated"
            else:
                status, low, high = "cooldown-conflict", soft, hard
    after = replay(low, high)
    return dict(
        status=status,
        soft=low,
        threshold=high,
        before_soft=soft,
        before_alert=hard,
        before=before,
        after=after,
    ), [t for t, tier in after if tier == "alert"]
