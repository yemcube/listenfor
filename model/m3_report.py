"""Create release tables from frozen event ledgers and both audit populations."""

import csv
import hashlib
import json
from collections import Counter
from pathlib import Path
import numpy as np
from scipy.stats import chi2
from m2_evaluate import csvwrite, NEG

ROOT = Path(__file__).resolve().parent
MET = ROOT / "metrics"
KINDS = ("knock", "doorbell")
CONDITIONS = ("dry", "20", "15", "10", "5", "0", "-5")
AUDIT = list(csv.DictReader((ROOT / "m3-door-audit.csv").open(encoding="utf8")))
CURATED = {r["id"] for r in AUDIT if r["curated"] == "1"}


def read(path):
    with path.open(encoding="utf8") as f:
        return list(csv.DictReader(f))


def table(headers, rows):
    return "\n".join(
        ["| " + " | ".join(headers) + " |", "|" + "|".join(["---"] * len(headers)) + "|"]
        + ["| " + " | ".join(map(str, r)) + " |" for r in rows]
    )


def frac(hits, total):
    return f"{hits}/{total} ({100*hits/total:.1f}%)" if total else "—"


def correct(rs):
    return frac(sum(int(r["hit"]) for r in rs), len(rs))


def condition(r):
    return "dry" if r["condition"] == "close" else r["snr"] if r["condition"] == "snr" else None


def exposure(rs):
    neg = [r for r in rs if r["role"] in NEG]
    return (
        sum(int(r["knock"]) + int(r["doorbell"]) for r in neg),
        sum(float(r["duration"]) for r in neg) / 3600,
    )


def report():
    if any(p.is_file() for p in (ROOT / "data/real").rglob("*")):
        raise ValueError("Owner files present: review and score a separate Real flat holdout")
    release = json.loads((ROOT / "artifacts/deployment-v3.json").read_text())
    for key, digest in (("file", "sha256"), ("settings", "settings_sha256")):
        if (
            hashlib.sha256((ROOT / "artifacts" / release[key]).read_bytes()).hexdigest()
            != release[digest]
        ):
            raise ValueError("Release digest mismatch: " + key)
    for split in ("val", "test"):
        path = ROOT / f"data/m3/scores-{split}.npz"
        if path.exists():
            with np.load(path) as cache:
                assert (
                    str(cache["sha256"]) == release["sha256"]
                ), "Score cache belongs to another export"
    m1 = read(MET / "m2-matched-m1.csv")
    m2all = read(MET / "m2-test.csv")
    m2 = [r for r in m2all if r["model"] == "Balanced"]
    m3all = read(MET / "m3-test.csv")
    m3 = [r for r in m3all if r["model"] == "Balanced"]
    cp = [r for r in read(MET / "m3-compact-test.csv") if r["model"] == "Balanced"]
    models = {"M1": m1, "M2": m2, "Small student": cp, "M3": m3}
    sweeps = []

    def subset(rs, k, c, curated=True):
        return [
            r
            for r in rs
            if r["kind"] == k and condition(r) == c and (not curated or r["id"] in CURATED)
        ]

    for name, rs in models.items():
        for scope in ("raw", "curated"):
            for c in CONDITIONS:
                for k in KINDS:
                    group = subset(rs, k, c, scope == "curated")
                    sweeps.append(
                        dict(
                            model=name,
                            population=scope,
                            condition=c,
                            kind=k,
                            n=len(group),
                            hits=sum(int(r["hit"]) for r in group),
                        )
                    )
    csvwrite(MET / "m3-recall.csv", sweeps)

    def longest(rs):
        return max(
            float(r["latency"])
            for r in rs
            if r["id"] in CURATED and r["condition"] == "snr" and r["latency"] != ""
        )

    summary = []
    for k, c, target in [
        ("knock", "10", "≥90%"),
        ("knock", "5", "≥70%"),
        ("doorbell", "5", "≥95%"),
    ]:
        summary.append(
            [
                f"{k.capitalize()} +{c} dB",
                target,
                *[correct(subset(rs, k, c)) for rs in [m1, m2, m3]],
            ]
        )
    summary.append(
        [
            "False alerts / hour",
            "≤0.50",
            *[f"{n/h:.2f} ({n}/{h:.2f} h)" for n, h in map(exposure, [m1, m2, m3])],
        ]
    )
    summary.append(
        ["Latest curated ladder hit", "<1.50 s", *[f"{longest(rs):.2f} s" for rs in (m1, m2, m3)]]
    )
    overview = table(["Balanced operating point", "Target", "M1", "M2", "M3"], summary)
    bell_dry = correct(subset(m2, "doorbell", "dry"))
    knock_dry = correct(subset(m2, "knock", "dry"))
    raw_bell = correct(subset(m2, "doorbell", "dry", False))
    raw_knock = correct(subset(m2, "knock", "dry", False))
    sections = [
        "# M3 held-out evaluation",
        overview,
        f"M2 dry knock recall moves from {raw_knock} on raw positives to {knock_dry} on curated trials. Its dry bell recall moves from {raw_bell} to {bell_dry}. Weak labels and duplicate edits distort the former benchmark. Genuine installed bells and verified knocks still produce misses on dry audio.",
        "## Source audit and matched SNR ladder",
        "The source review rejected 9/32 knock and 23/46 bell recordings. Six more otherwise accepted knock schedules contain a second door. Each strict trial uses one accepted source, one vote per SNR. Twelve of the 23 retained bells are takes of one lever bell. The number of independent installations is smaller than the number of files. [Per-source audit](m3-door-audit.csv) · [Licenses and inclusion criteria](DATA.md)",
    ]
    diagnostic = []
    for mode in ("frame at 0.5", "mobile at 0.5", "Balanced"):
        rs = [r for r in m2all if r["model"] == mode]
        n, h = exposure(rs)
        diagnostic.append([mode, *[correct(subset(rs, k, "dry")) for k in KINDS], f"{n/h:.2f}"])
    sections.extend(
        [
            table(["M2 dry stage", "Curated knock", "Curated bell", "FA/h"], diagnostic),
            "On genuine clean bells the semantic stage sees more rings at 0.5 than Balanced can retain under false-alert control. Curating the labels alone cannot resolve this precision–recall tradeoff.",
        ]
    )
    for scope in ("raw", "curated"):
        tab = []
        for c in CONDITIONS:
            for k in KINDS:
                tab.append(
                    [
                        c,
                        k,
                        *[correct(subset(rs, k, c, scope == "curated")) for rs in models.values()],
                    ]
                )
        sections.extend(
            [
                f"### {scope.capitalize()} positives",
                table(["Condition (dB)", "Event", *models], tab),
            ]
        )
    sections.append(
        "Dry uses the direct path at +30 dB. The six noisy conditions use the same M2 schedule and receiving-path simulation with 20 dB source attenuation. The correct class must alert from the first attack through 480 ms beyond the labeled end. The full streams run causally from startup with cooldown and quiet rearm. [Matched counts](metrics/m3-recall.csv) · [M1 events](metrics/m2-matched-m1.csv) · [M2 events](metrics/m2-test.csv) · [M3 events](metrics/m3-test.csv)"
    )
    home_ids = {r["id"] for r in AUDIT if r["uploader"] == "maisonsonique" and r["curated"] == "1"}
    strata = []
    for label, ids in (
        ("1890-house lever bell", home_ids),
        ("Other curated bell recordings", CURATED - home_ids),
    ):
        strata.append(
            [
                label,
                *[
                    correct([r for r in subset(rs, "doorbell", "5") if r["id"] in ids])
                    for rs in (m1, m2, m3)
                ],
            ]
        )
    sections.extend(
        [
            "### Dependence on one installation",
            table(["Generic bell +5 dB", "M1", "M2", "M3"], strata),
        ]
    )
    accepted = {r["id"] for r in AUDIT if r["source_ok"] == "1"}
    native = []
    for k in KINDS:
        for group in ("raw", "accepted sources"):
            native.append(
                [
                    k,
                    group,
                    *[
                        correct(
                            [
                                r
                                for r in rs
                                if r["condition"] == "original"
                                and r["kind"] == k
                                and (group == "raw" or r["id"] in accepted)
                            ]
                        )
                        for rs in models.values()
                    ],
                ]
            )
    sections.extend(
        [
            "### Original recording timing",
            "Each source plays through with its own timing. All 23 accepted knock recordings qualify here, including six whose programmed schedules borrowed hits.",
            table(["Event", "Population", *models], native),
        ]
    )
    sections.append("## Zero-shot teachers")
    td, teacher_table = [], []
    for f in sorted(MET.glob("m3-teacher-*.csv")):
        rs = read(f)
        name = rs[0]["model"]
        for scope in ("raw", "curated"):
            for c in CONDITIONS:
                for k in KINDS:
                    group = [
                        r
                        for r in rs
                        if r["split"] == "test"
                        and r["kind"] == k
                        and r["condition"] == c
                        and (scope == "raw" or r["id"] in CURATED)
                    ]
                    td.append(
                        dict(
                            model=name,
                            population=scope,
                            condition=c,
                            kind=k,
                            n=len(group),
                            top5=sum(int(r["rank"]) <= 5 for r in group),
                            over_0_1=sum(float(r["score"]) >= 0.1 for r in group),
                            mean_probability=np.mean([float(r["score"]) for r in group]),
                        )
                    )
        d = [r for r in td if r["model"] == name and r["population"] == "curated"]
        teacher_table.append(
            [
                name,
                *[
                    f"{r['top5']}/{r['n']}"
                    for c in ("dry", "10", "5")
                    for r in d
                    if r["condition"] == c
                ],
            ]
        )
    csvwrite(MET / "m3-zero-shot.csv", td)
    names = {r["model"] for r in td}
    expected = {"mn10_as", "dymn10_as", "mn20_as", "MobileNetV2", "Cnn14"}
    assert names == expected | {name + "-10s" for name in expected} | {"YAMNet"}
    sections.extend(
        [
            table(
                [
                    "Model / context",
                    "Dry knock",
                    "Dry bell",
                    "+10 knock",
                    "+10 bell",
                    "+5 knock",
                    "+5 bell",
                ],
                teacher_table,
            ),
            "Cells count crops placing Knock, or the better of Doorbell and Ding-dong, in the top five AudioSet classes. Each pretrained tagger receives the same two-second clip beginning 200 ms before the scheduled attack (clamped at file boundaries). Audio is resampled from the 16 kHz benchmark. The 10s control tiles that identical clip five times to match AudioSet training context. MN10 saturates on short inputs. YAMNet uses its native 15,600-sample windows and max-pools four overlapping positions. These are oracle-localized tagging probes. The streaming detector must also localize the event and reject hours of confusers. The per-model ledgers include segment offsets and separate class probabilities for Knock, Doorbell, Ding-dong, Door, Tap, Wood, Chime, Buzzer and Ding. [Raw and curated class ranks, mean probabilities and 0.10 cutoff for every SNR](metrics/m3-zero-shot.csv)",
        ]
    )
    sections.extend(
        [
            "## Distillation and ablations",
            "EfficientAT MN20 supplied temperature-2 targets for 1,806 clean training sources. The 64-dimensional student learns the 527-way soft target on matched-source noisy windows alongside a three-class hard-label loss. It receives 9,414 household windows with only the soft loss. Source-level pairing preserves source identity but does not guarantee the exact same attack. Validation compared the student, adapted PANNs MobileNetV1 and a 50/50 probability blend. The blend won for both labels before final graph calibration. The compact-only test was inspected before this second validation comparison, so a fresh external or field holdout matters for shipping. [Validation selection](metrics/m3-validation-fusion.csv) · [Small student test](metrics/m3-compact-test.csv)",
            "On all 51,620 validation windows, the final graph's three class probabilities exactly matched the arithmetic mean of the two separately exported networks. Its seven acoustic and group outputs exactly matched the corresponding v2 outputs.",
            "Every ablation below receives its own validation threshold with the same false-alert budget. Physical uses impact pairing or tonal support alone. Mobile uses the averaged semantic probabilities. Semantic temporal adds temporal confirmation to that semantic score. Group fuses the impact or tonal evidence, semantic evidence and group verifier. Temporal adds background contrast and confirmation to group.",
        ]
    )
    ablat = []
    m3all.extend(read(MET / "m3-ablations.csv"))
    for m in (
        "physical",
        "mobile",
        "semantic temporal",
        "group",
        "temporal without physical",
        "temporal without group",
        "temporal",
        "Balanced",
    ):
        rs = [r for r in m3all if r["model"] == m]
        n, h = exposure(rs)
        ablat.append(
            [
                m,
                correct(subset(rs, "knock", "10")),
                correct(subset(rs, "knock", "5")),
                correct(subset(rs, "doorbell", "5")),
                f"{n/h:.2f}",
            ]
        )
    sections.append(table(["Path", "Knock +10", "Knock +5", "Bell +5", "FA/h"], ablat))
    sections.append(
        "Removing physical evidence drops the explicit impact pair or tonal-sustain factor while retaining the learned group verifier. Removing the group verifier retains the explicit physical and semantic factors. Both use geometric means and keep the same causal history. [Independent cuts and held-out ablations](metrics/m3-ablations.csv)"
    )
    n, h = exposure(m3)
    lo = chi2.ppf(0.025, 2 * n) / 2 / h if n else 0
    hi = chi2.ppf(0.975, 2 * (n + 1)) / 2 / h
    sections.extend(
        [
            "## Negative exposure and latency",
            f"The final graph produced {n} false alerts in {h:.3f} hours ({n/h:.2f}/h, descriptive 95% Poisson interval {lo:.2f}–{hi:.2f}/h). Reused snippets and bursts within a home limit the independence assumption. [Alert source and timestamp ledger](metrics/m3-test-alerts.csv)",
        ]
    )
    tab = []
    for role in ("reel", "field", "extra", "tv"):
        rs = [r for r in m3 if r["role"] == role]
        tab.append(
            [
                role,
                f"{sum(float(r['duration']) for r in rs)/3600:.3f}",
                sum(int(r["knock"]) for r in rs),
                sum(int(r["doorbell"]) for r in rs),
            ]
        )
    sections.append(table(["Negative material", "Hours", "Knock FAs", "Bell FAs"], tab))
    alert_rows = read(MET / "m3-test-alerts.csv")
    causes = Counter((r["alert"], r["cause"]) for r in alert_rows)
    if causes:
        sections.append(
            table(
                ["Alert class", "Source at decision time", "Alerts"],
                [[k, c, n] for (k, c), n in causes.most_common()],
            )
        )
    lat = []
    for k in KINDS:
        rs = [r for r in m3 if r["condition"] == "snr" and r["kind"] == k and r["id"] in CURATED]
        t = [float(r["latency"]) for r in rs if r["latency"] != ""]
        lat.append(
            [
                k,
                len(t),
                len(rs) - len(t),
                *[f"{v:.2f} s" for v in np.quantile(t, [0.5, 0.95, 1])],
                sum(v < 1.5 for v in t),
            ]
        )
    sections.append(
        table(["Curated ladder", "Hits", "Misses", "Median", "p95", "Max", "Hits <1.5 s"], lat)
    )
    sections.append(
        "Latency begins at the scheduled first impact and ends at the exclusive window end. Missed events have no finite latency. Notification delivery and handset capture add unmeasured time."
    )
    sections.append("## Same-door enrollment and wrong-alert feedback")
    pe = read(MET / "m3-personal-events.csv")
    px = read(MET / "m3-personal-exposure.csv")
    pt = []
    for k in KINDS:
        for shot, mode in [
            (1, "generic"),
            (1, "teach"),
            (3, "teach"),
            (1, "reviewed"),
            (3, "reviewed"),
        ]:
            rs = [r for r in pe if r["kind"] == k and int(r["shots"]) == shot and r["mode"] == mode]
            neg = [
                r for r in px if r["kind"] == k and int(r["shots"]) == shot and r["stage"] == mode
            ]
            rates = (
                [(int(r["knock"]) + int(r["doorbell"])) / float(r["hours"]) for r in neg]
                if neg
                else [n / h]
            )
            pt.append(
                [
                    k,
                    "0" if mode == "generic" else shot,
                    mode,
                    *[correct([r for r in rs if r["snr"] == s]) for s in ("10", "5", "0")],
                    f"{np.mean(rates):.2f} ({min(rates):.2f}–{max(rates):.2f})",
                    sum(int(r["wrong"]) for r in neg),
                ]
            )
    sections.extend(
        [
            table(
                [
                    "Query",
                    "Shots",
                    "Profile",
                    "+10 dB",
                    "+5 dB",
                    "0 dB",
                    "Mean FA/h (range)",
                    "No updates",
                ],
                pt,
            ),
            "Each query is a different unmodified source take embedded in a receiving-room mixture. The next one or three recordings in cyclic order provide clean enrollment. Queries retain original timing and use no donor hits. The knock series has four takes and the old-house mechanical bell has twelve. Each profile is replayed on the same 5.33 hours of negatives. The table averages the rates across profiles without counting the repeated audio as additional independent hours. Reviewed profiles receive up to five simulated No responses on true false alerts in separate validation streams, at most one per stream, before frozen testing. Generic refers to these same query mixtures. [Per-query hits and latency](metrics/m3-personal-events.csv) · [Per-profile exposure and feedback timing](metrics/m3-personal-exposure.csv)",
            "All enrollment and query recordings have distinct source hashes. The largest absolute lag-aligned full-waveform correlation between two source takes was 0.601 for the lever bell and 0.286 for the knock series. [Pairwise checks](metrics/m3-personal-pairs.csv)",
        ]
    )
    ex = read(MET / "m3-external-events.csv")
    ext = []
    for name in ("ESC-50", "Visualfy", "AID"):
        rs = [r for r in ex if r["dataset"] == name and r["independent"] == "1"]
        pos = [r for r in rs if r["hit"] != ""]
        neg = [r for r in rs if r["hit"] == ""]
        hours = sum(float(r["seconds"]) for r in neg) / 3600
        num = sum(int(r["knock"]) + int(r["doorbell"]) for r in neg)
        ext.append([name, correct(pos) if pos else "—", f"{hours:.3f}", num, f"{num/hours:.2f}"])
    vp = read(MET / "m3-visualfy-patterns.csv")
    vs = read(MET / "m3-visualfy-specificity.csv")
    specificity = []
    for shots in ("1", "3"):
        group = [r for r in vs if r["shots"] == shots]
        specificity.append(
            [
                shots,
                correct([r for r in vp if r["shots"] == shots]),
                frac(
                    sum(int(r["wrong_pattern_clips"]) for r in group),
                    sum(int(r["wrong_pattern_trials"]) for r in group),
                ),
                f"{np.mean([int(r['unwanted_alerts'])/float(r['unwanted_hours']) for r in group]):.2f}",
            ]
        )
    esc = read(MET / "m3-esc-baselines.csv")
    baseline_scores = [
        correct([r for r in esc if r["model"] == model and r["independent"] == "1"])
        for model in ("M1", "M2")
    ]
    sections.extend(
        [
            "## External and owner audio",
            table(
                ["Independent external slice", "Dry knock", "Negative hours", "FAs", "FA/h"], ext
            ),
            f"On the same 14 independent ESC-50 knock clips, M1 detected {baseline_scores[0]} and M2 detected {baseline_scores[1]}. [Baseline events](metrics/m3-esc-baselines.csv)",
            f"Across all 40 ESC-50 knock clips, including known uploader/source overlap, recall was {correct([r for r in ex if r['dataset']=='ESC-50' and r['hit']!=''])}. The independent slice above is the appropriate generalization check. Negatives are concatenated in category order and carry cooldown across joins.",
            f"Visualfy's anonymous pattern test gives {correct([r for r in vp if r['shots']=='1'])} with one example and {correct([r for r in vp if r['shots']=='3'])} with three, using personal matching alone on dry clips. All 24 alarm identities contribute 37 queries. A pattern match cannot establish that the source is a home doorbell. [External stream ledger](metrics/m3-external-events.csv) · [Pattern trials](metrics/m3-visualfy-patterns.csv)",
            table(
                [
                    "Shots",
                    "Same pattern recall",
                    "Wrong pattern alerted",
                    "Mean unwanted FA/h per profile",
                ],
                specificity,
            ),
            "Wrong-pattern trials present the other 23 alarm identities to the enrolled profile. The unwanted rate uses the same 0.444 hours for each profile and the shared alert state machine. [Specificity ledger](metrics/m3-visualfy-specificity.csv)",
            "The final scan found zero files in data/real/. No Real flat recall, false-alert exposure or end-to-end phone latency can be estimated.",
        ]
    )
    runtime = json.loads((MET / "m3-runtime.json").read_text())
    small = runtime["compact"]
    speed = f"The hybrid graph occupies {runtime['bytes']:,} bytes ({runtime['bytes']/1048576:.2f} MiB). On one i9-12900KS CPU thread, LiteRT took {runtime['median_ms']:.2f} ms median and {runtime['p95_ms']:.2f} ms p95 per 160 ms hop, averaging {runtime['mean_thread_cpu_ms']:.2f} ms of thread CPU. The standalone student with the acoustic heads occupies {small['bytes']:,} bytes and took {small['median_ms']:.2f} ms median, {small['p95_ms']:.2f} ms p95. The hybrid matched eager outputs within {runtime['parity_max_score']:.5f} for scores and {runtime['parity_max_embedding']:.5f} for embeddings on {runtime['windows']} windows including silence. No physical mid-range Android handset was available. Sustained handset time, power and capture-to-notification delay remain unmeasured."
    sections.extend(
        [
            "## Runtime and release decision",
            speed,
            "**Keep v3 in opt-in field testing and retain the current app default.** The hybrid reduced generic false alerts while missing the recall and false-alert targets. On the same twelve bell takes, one Teach example delivered the same +5 dB hit count as the generic detector and raised the false-alert rate. Reviewed profiles traded additional recall for fewer alerts. [V3 contract](CONTRACT.md) · [Runtime and digest](metrics/m3-runtime.json) · [M2 report](RESULTS-M2.md) · [M1 report](RESULTS-M1.md)",
        ]
    )
    (ROOT / "RESULTS.md").write_text("\n\n".join(sections) + "\n", encoding="utf8")
    personal_bell = next(r for r in pt if r[:3] == ["doorbell", 1, "teach"])
    status = [
        "# M3 release status",
        "**Keep Balanced experimental.** The curated test and same-door trial do not support a default-on release. V3 supplies generic scores, a 128-dimensional embedding, Teach matching and bounded feedback for opt-in field testing.",
        overview,
        f"Personal doorbell recall with one example at +5 dB was **{personal_bell[4]}** on separate takes of one installed bell. Its profiles averaged {personal_bell[6]} false alerts/hour (range in parentheses).",
        "The audit retained 17 single-source knock schedules and 23 bell schedules from the original 32 and 46. Nine knock and 23 bell sources failed provenance review. Six additional knock schedules borrowed hits from other sources.",
        speed,
        "No owner audio was present. [Full results, external tests and ablations](RESULTS.md) · [Data and licenses](DATA.md) · [V3 artifact](artifacts/listener-v3.tflite) · [V3 contract](CONTRACT.md) · [Reference CLI](reference/stream_detect.py)",
    ]
    (ROOT / "STATUS.md").write_text("\n\n".join(status) + "\n", encoding="utf8")


if __name__ == "__main__":
    report()
