"""Aggregate the fixed trial ledgers with their actual denominators."""

import csv
from collections import defaultdict
from pathlib import Path

ROOT = Path(__file__).resolve().parent / "metrics"


def read(name):
    with (ROOT / name).open(encoding="utf8") as f:
        return list(csv.DictReader(f))


def save(name, rows):
    with (ROOT / name).open("w", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=list(rows[0]))
        writer.writeheader()
        writer.writerows(rows)


def main():
    summary = []

    def add(task, axis, label, rows):
        grouped = defaultdict(list)
        for r in rows:
            grouped[r["ebr"], r.get("enroll", "none")].append(r)
        for (ebr, enroll), g in sorted(grouped.items()):
            hits = sum(int(r["hit"]) for r in g)
            summary.append(
                dict(
                    task=task,
                    axis=axis,
                    value=label,
                    ebr=ebr,
                    enroll=enroll,
                    hits=hits,
                    trials=len(g),
                    percent=round(100 * hits / len(g), 3),
                )
            )

    p = read("m5-personal.csv")
    k = [r for r in p if int(r["count"]) >= 2]
    for task, g in [
        ("knock 2+", k),
        ("single knock", [r for r in p if r["count"] == "1"]),
        ("tonal", [r for r in p if r["kind"] == "tonal"]),
        ("generic", read("m5-generic.csv")),
    ]:
        add(task, "all", "all", g)
        for axis in ("count", "gap", "force", "loss", "variant", "bed", "profile"):
            for v in sorted({r.get(axis, "") for r in g} - {""}):
                add(task, axis, v, [r for r in g if r.get(axis) == v])
    save("m5-recall.csv", summary)
    neg = defaultdict(lambda: [0, 0])
    for r in read("m5-negative.csv"):
        s = neg[r["profile"], r["teach_loss"]]
        s[0] += int(r["samples"])
        s[1] += int(r["alerts"])
    save(
        "m5-rates.csv",
        [
            dict(profile=k, teach_loss=l, hours=n / 57600000, alerts=a, per_hour=a / (n / 57600000))
            for (k, l), (n, a) in sorted(neg.items())
        ],
    )


if __name__ == "__main__":
    main()
