"""Join source review, independent tagger flags and segment measurements."""

import csv
import hashlib
import json
from collections import defaultdict
from pathlib import Path

import numpy as np
from scipy import signal
from m2_scenes import sources, read, DATA, RATE

ROOT = Path(__file__).resolve().parent
# Decisions from the uploader metadata; blind to production detections.
REASONS = {
    "94773": "ambiguous window/door foley substrate",
    "96838": "rasp on wood block",
    "127800": "stone and knuckle on turbine blade",
    "202231": "hammer or knock; no door provenance",
    "232848": "door opening struggle with alternator",
    "250539": "mixed pounding and wrenching hinges",
    "378742": "second version; independent performance unclear",
    "388270": "glass window in door",
    "414942": "hard surface; door substrate unspecified",
    "69386": "distance edit of original",
    "81072": "synthesized from tubular bell sample",
    "87151": "remix/faded recording",
    "319041": "shorter edit of same bell recording",
    "418867": "mixed ring and handset handling",
    "426594": "hammer hitting doorknob",
    "75337": "generic chime; installation unspecified",
}
for key in [275068, 275069, 275071, 275072, *range(275564, 275572)]:
    REASONS[str(key)] = "pitch-shifted derivative of one recording"
for key in (411515, 411517, 411519, 411521):
    REASONS[str(key)] = "melody played on keyboard"


def audit():
    meta = {}
    for subset in ("dev", "eval"):
        meta.update(
            json.loads((DATA / f"sources/{subset}_clips_info_FSD50K.json").read_text("utf8"))
        )
    test = {
        r["id"]: r
        for r in json.loads((DATA / "m2/test.json").read_text())
        if r["condition"] == "close"
    }
    probes = defaultdict(dict)
    for name in ("mn20_as", "dymn10_as", "Cnn14"):
        for r in csv.DictReader((ROOT / f"metrics/m3-teacher-{name}.csv").open()):
            if r["split"] == "test" and r["condition"] == "segment":
                key = r["id"]
                if name not in probes[key] or float(r["score"]) > probes[key][name][0]:
                    probes[key][name] = (float(r["score"]), int(r["start16k"]), int(r["rank"]))
    rows = []
    for r in sources():
        key = r["id"]
        if key not in test:
            continue
        x = read(r)
        starts = [int(d[1]) for d in test[key]["donors"] if d[0] == key]
        if not starts:
            starts = [max(0, int(np.argmax(abs(x))) - int(0.65 * RATE))]
        excerpt = x[starts[0] : starts[0] + (1920 if r["category"] == "knock" else 32000)]
        _, _, z = signal.stft(excerpt, fs=RATE, nperseg=min(256, len(excerpt)))
        power = abs(z) ** 2
        active = power.sum(0) > 0.01 * power.sum(0).max()
        fraction = (power.max(0) / (power.sum(0) + 1e-15))[active]
        same = all(d[0] == key for d in test[key]["donors"])
        m = meta[key]
        row = dict(
            id=key,
            kind=r["category"],
            title=r["title"],
            uploader=r["uploader"],
            source=r["source"],
            tags=" ".join(m["tags"]),
            source_ok=int(key not in REASONS),
            source_reason=REASONS.get(
                key, "uploader identifies door performance or installed bell"
            ),
            single_source=int(same),
            curated=int(key not in REASONS and same),
            donor_ids=" ".join(d[0] for d in test[key]["donors"]),
            segment_start16k=" ".join(map(str, starts)),
            segment_crest=float(abs(excerpt).max() / np.sqrt(np.mean(excerpt**2) + 1e-15)),
            peak_bin_power_fraction=float(np.median(fraction)),
            description_sha256=hashlib.sha256(m["description"].encode()).hexdigest(),
        )
        for name, (p, t, rank) in probes[key].items():
            row.update({name + "_score": p, name + "_best_start16k": t, name + "_rank": rank})
        row["flag_both_weak"] = int(
            all(probes[key][name][0] < 0.10 for name in ("mn20_as", "dymn10_as"))
        )
        row["flag_three_weak"] = int(all(v[0] < 0.10 for v in probes[key].values()))
        rows.append(row)
    assert len(rows) == 78
    with (ROOT / "m3-door-audit.csv").open("w", encoding="utf8", newline="") as f:
        w = csv.DictWriter(f, rows[0])
        w.writeheader()
        w.writerows(rows)


if __name__ == "__main__":
    audit()
