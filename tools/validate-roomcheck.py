"""Validate a v1 Room check ZIP or its unzipped directory. Requires jsonschema."""
import argparse
import csv
import io
import json
import math
import re
import wave
import zipfile
from pathlib import Path

import jsonschema


def require(condition, message):
    if not condition:
        raise ValueError(message)


def validate(path):
    if path.is_dir():
        files = {f.relative_to(path).as_posix(): f.read_bytes() for f in path.rglob("*") if f.is_file()}
    else:
        with zipfile.ZipFile(path) as z:
            root = path.stem.removeprefix("listenfor-")
            require(re.fullmatch(r"roomcheck-\d{8}-\d{6}", root) and path.stem == "listenfor-" + root, "ZIP name")
            names = [n for n in z.namelist() if not n.endswith("/")]
            require(len(names) == len(set(names)) and all(n.startswith(root + "/") for n in names), "ZIP root or duplicates")
            files = {n[len(root)+1:]: z.read(n) for n in names}
    data = {k: json.loads(files[k+".json"]) for k in ("manifest", "device", "prompts", "result")}
    data["detector"] = [json.loads(s) for s in files["detector.jsonl"].splitlines()]
    reader = csv.DictReader(io.StringIO(files["sensors.csv"].decode()))
    require(reader.fieldnames == ["t_s","accel_mag_max","touched"], "CSV header")
    data["sensors"] = [dict(t_s=float(r["t_s"]), accel_mag_max=float(r["accel_mag_max"]), touched=int(r["touched"])) for r in reader]
    schema = json.loads((Path(__file__).resolve().parents[1]/"docs/roomcheck-v1.schema.json").read_text())
    jsonschema.Draft202012Validator(schema, format_checker=jsonschema.Draft202012Validator.FORMAT_CHECKER).validate(data)
    duration = data["manifest"]["duration_s"]
    device = data["device"]
    def audio(name, rate, channels):
        with wave.open(io.BytesIO(files[name])) as w:
            require((w.getframerate(),w.getnchannels(),w.getsampwidth()) == (rate,channels,2), name+" format")
            frames = w.getnframes()
            require(len(w.readframes(frames)) == frames*channels*2, name+" truncated")
            return frames/rate
    require(abs(audio("audio_16k.wav",16000,1)-duration) < 1e-8, "duration")
    require(abs(audio("audio_raw.wav",device["sample_rate_hz"],device["channels"])-duration) <= 1/16000, "raw duration")
    allowed = {"manifest.json","device.json","audio_raw.wav","audio_16k.wav","prompts.json","detector.jsonl","sensors.csv","result.json"}
    selected = set(data["manifest"]["sounds_selected"])
    for profile in data["manifest"]["profiles"]:
        pid = profile["id"]
        require(pid in selected and re.fullmatch(r"[\w-]+",pid), "profile id")
        for name in files:
            if re.fullmatch(r"profiles/"+re.escape(pid)+r"/example_[1-9]\d*\.wav",name):
                require(audio(name,16000,1)>0, "empty example")
                allowed.add(name)
    require(set(files) == allowed, "unexpected or missing files")
    require(len(data["sensors"]) == math.ceil(round(duration*16000)/160), "10 ms sensor coverage")
    for i,row in enumerate(data["sensors"]):
        require(row["t_s"] == i/100 and math.isfinite(row["accel_mag_max"]), "sensor time or magnitude")
    hops = data["detector"]
    # Pausing removes audio while the ongoing listening detector retains its hop phase.
    boundaries = {p["window_end_s"] for p in data["prompts"] if p["user_flag"] == "skipped"}
    for i,row in enumerate(hops):
        now = row["t_s"]
        prev = hops[i-1]["t_s"] if i else 0
        crosses_pause = any(prev <= edge <= now for edge in boundaries)
        delta = now - prev
        cadence = abs(delta-.16)<1e-6
        if row.get("version")=="v5.2":
            cadence = 0 < delta <= .160001 and abs(delta*100-round(delta*100))<1e-5
        require(prev <= now <= duration and (not i or crosses_pause or cadence), "detector clock")
        if row.get("version")=="v5.2":
            soft=row["soft_thresholds"]
            require(set(soft)==set(row["thresholds"]) and all(0 < v <= row["thresholds"][k] for k,v in soft.items()), "tier lines")
            require(set(row["heads_up"]) <= set(soft), "heads-up keys")
        require(set(row["scores"]) == set(row["thresholds"]) and set(row["alerts"]) <= set(row["scores"]), "detector keys")
    ids = [r["id"] for r in data["prompts"]]
    require(len(ids)==len(set(ids)) and ids==[r["id"] for r in data["result"]], "prompt/result pairing")
    previous=0
    for p,r in zip(data["prompts"],data["result"]):
        a,b,c,d = [p[k+"_s"] for k in ("prompt_start","prompt_end","window_start","window_end")]
        require(previous<=a<=b==c<=d<=duration, "prompt clock")
        previous=d
        inside=[h for h in hops if c<=h["t_s"]<d]
        # A hop ending exactly when the instruction finishes may still belong to speech.
        required=[h for h in inside if h["t_s"]>c]
        require(all(c<=v["t_s"]<=d for v in r["alerts"]), "result alert time")
        actual={(v["t_s"],v["id"]) for v in r["alerts"]}
        expected={(h["t_s"],n) for h in required for n in h["alerts"]}
        require(expected <= actual and actual <= {(h["t_s"],n) for h in hops if c<=h["t_s"]<=d for n in h["alerts"]}, "result alerts")
        for key in {k for h in required for k in h["scores"]}:
            lower = max(h["scores"].get(key,0) for h in required)
            upper = max((h["scores"].get(key,0) for h in hops if c <= h["t_s"] <= d),default=0)
            value = r["max_score"].get(key,-1)
            require(lower-1e-6 <= value <= upper+1e-6, "window peak for "+key)
        kinds = {"knock":"knock","bell":"bell", **{p["id"]: ("knock" if p["kind"]=="knock" else "bell") for p in data["manifest"]["profiles"]}}
        target = {n for n in selected if kinds.get(n) == p["kind"]}
        require(r["heard"] == any(n in target for _,n in actual), "heard does not match selected sound")
    return f"{duration:.2f} s, {len(ids)} prompts, {len(hops)} detector hops, {len(data['sensors'])} sensor rows"


if __name__ == "__main__":
    parser=argparse.ArgumentParser()
    parser.add_argument("bundle",type=Path)
    print(validate(parser.parse_args().bundle))
