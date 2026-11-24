"""One SQLite file per partition and experiment. Keep exact clocks for threshold replay."""

import json
import sqlite3
import zlib

import numpy as np
import soundfile as sf
from m51_grid import CACHE, DATA, negatives, queries, series, LOSSES
from reference.v5.frontend import RATE


def profiles_for(meta):
    if meta["negative"]:
        for name, (kind, _) in series().items():
            for level in LOSSES:
                yield name, level, kind
        yield "generic", 0, "generic"
    else:
        if meta["name"] != "generic-only":
            for level in sorted({0, meta["loss"]}):
                yield meta["name"], level, meta["kind"]
        if meta["kind"] == "knock":
            yield "generic", 0, "generic"


class Store:
    def __init__(self, split, family):
        self.db = sqlite3.connect(CACHE / f"{split}-{family}.db")
        self.db.executescript(
            """
            CREATE TABLE IF NOT EXISTS scene(id integer PRIMARY KEY, meta text);
            CREATE TABLE IF NOT EXISTS trace(scene int,name text,level int,model text,data blob,
                PRIMARY KEY(scene,name,level,model));
            """
        )

    def put(self, idx, name, level, model, ends, scores):
        # Round once to the portable decision precision. Zero is a missing candidate.
        s = np.asarray(scores, np.float32)
        mask = s > 0
        record = np.empty((int(mask.sum()), 2), np.int32)
        record[:, 0] = np.asarray(ends)[mask]
        record[:, 1] = s[mask].view(np.int32)
        self.db.execute(
            "insert into trace values(?,?,?,?,?)",
            (idx, name, level, model, zlib.compress(record.tobytes(), 1)),
        )

    def done(self, idx, meta):
        self.db.execute("insert into scene values(?,?)", (idx, json.dumps(meta)))
        self.db.commit()

    def records(self):
        q = "select meta,name,level,model,data from trace join scene on scene.id=trace.scene order by trace.scene"
        for m, n, l, k, b in self.db.execute(q):
            a = np.frombuffer(zlib.decompress(b), np.int32).reshape(-1, 2)
            yield json.loads(m), n, l, k, a[:, 0], a[:, 1].view(np.float32)


def scenes(split):
    if split.endswith("-single"):
        for i, (m, x) in enumerate(queries(split[:-7], (0, 3, 6, 12, 18, 30), single_only=True)):
            yield i, dict(negative=False, **m), x
        return
    if split == "dev-speech":
        for i, r in enumerate(negatives("dev")):
            if r["role"] == "read-speech":
                x, _ = sf.read(DATA / r["path"])
                yield -1001 - i, dict(negative=True, source=r["path"], role=r["role"], n=len(x)), x
        return
    if split.endswith("-30"):
        for i, (m, x) in enumerate(queries(split[:-3], (30,))):
            yield i, dict(negative=False, **m), x
        return
    for i, r in enumerate(negatives(split, include_speech=False)):
        if r["role"] == "read-speech":
            continue
        x, sr = sf.read(DATA / r["path"])
        assert sr == RATE and x.ndim == 1
        yield -i - 1, dict(negative=True, source=r["path"], role=r["role"], n=len(x)), x
    for i, (m, x) in enumerate(queries(split)):
        yield i, dict(negative=False, **m), x


def run(split, family, scorer):
    store = Store(split, family)
    finished = {r[0] for r in store.db.execute("select id from scene")}
    for idx, m, x in scenes(split):
        if idx in finished:
            continue
        for name, level, model, ends, values in scorer(m, x):
            store.put(idx, name, level, model, ends, values)
        store.done(idx, m)
        if idx < 0 or idx % 250 == 0:
            print(family, split, idx, flush=True)
