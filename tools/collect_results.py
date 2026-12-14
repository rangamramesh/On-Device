#!/usr/bin/env python3
"""Nightly: collect opt-in anonymous benchmark submissions from Firestore into results/.

Reads `benchmark_submissions` (documents without `collected`), validates each payload strictly,
writes it as a schema-1 results file `results/community-<month>-<device>-<id>.json`, and lists the
document ids it used. After the PR exists, `--mark-collected ids.txt` sets `collected = true`.

Env: FIREBASE_SERVICE_ACCOUNT = service account JSON (GitHub secret). Validation and conversion
are pure functions, unit-tested in test_collect_results.py without Firestore.
"""
import argparse
import json
import os
import pathlib
import re
import sys

COLLECTION = "benchmark_submissions"
RESULT_KEYS = {"modelId", "backend", "promptId", "repeats", "initMs", "timeToFirstTokenMs",
               "prefillTokensPerSecond", "decodeTokensPerSecond", "peakMemoryMb", "worstThermal", "representative"}
DEVICE_KEYS = {"manufacturer", "model", "socModel", "androidSdk", "ramGb"}
TOP_KEYS = {"payloadVersion", "libraryVersion", "month", "device", "results"}
THERMAL = {"NONE", "LIGHT", "MODERATE", "SEVERE", "CRITICAL", "EMERGENCY", "SHUTDOWN", "UNKNOWN"}
SAFE = re.compile(r"^[A-Za-z0-9 ._()+\-]{1,80}$")
RANGES = {"initMs": (0, 600_000), "timeToFirstTokenMs": (0, 120_000), "prefillTokensPerSecond": (0, 20_000),
          "decodeTokensPerSecond": (0, 500), "repeats": (1, 20)}


class Invalid(ValueError):
    pass


def _num(v, lo, hi, name):
    if isinstance(v, bool) or not isinstance(v, (int, float)) or not (lo <= v <= hi):
        raise Invalid(f"{name} out of range: {v!r}")


def _str(v, name, allow_none=False):
    if v is None and allow_none:
        return
    if not isinstance(v, str) or not SAFE.match(v):
        raise Invalid(f"{name} not a safe short string: {v!r}")


def validate(payload: dict) -> dict:
    """Raises Invalid unless the payload is exactly what ResultSharing.payload() produces."""
    if not isinstance(payload, dict) or set(payload) != TOP_KEYS:
        raise Invalid(f"top-level keys {sorted(payload) if isinstance(payload, dict) else type(payload)}")
    if payload["payloadVersion"] != 1:
        raise Invalid("payloadVersion")
    _str(payload["libraryVersion"], "libraryVersion")
    if not isinstance(payload["month"], str) or not re.match(r"^20\d\d-(0[1-9]|1[0-2])$", payload["month"]):
        raise Invalid("month")
    d = payload["device"]
    if not isinstance(d, dict) or set(d) != DEVICE_KEYS:
        raise Invalid("device keys")
    _str(d["manufacturer"], "manufacturer"); _str(d["model"], "model"); _str(d["socModel"], "socModel", allow_none=True)
    _num(d["androidSdk"], 21, 60, "androidSdk"); _num(d["ramGb"], 1, 64, "ramGb")
    rs = payload["results"]
    if not isinstance(rs, list) or not 1 <= len(rs) <= 12:
        raise Invalid("results count")
    for r in rs:
        if not isinstance(r, dict) or set(r) != RESULT_KEYS:
            raise Invalid("result keys")
        _str(r["modelId"], "modelId"); _str(r["promptId"], "promptId")
        if r["backend"] not in ("CPU", "GPU", "NPU"):
            raise Invalid("backend")
        if r["worstThermal"] not in THERMAL:
            raise Invalid("worstThermal")
        if not isinstance(r["representative"], bool):
            raise Invalid("representative")
        if r["peakMemoryMb"] is not None:
            _num(r["peakMemoryMb"], 0, 65_536, "peakMemoryMb")
        for k, (lo, hi) in RANGES.items():
            _num(r[k], lo, hi, k)
    return payload


def to_results_file(payload: dict, doc_id: str) -> dict:
    """Converts a validated payload to the schema-1 results file format used in results/."""
    d = payload["device"]
    device = {"manufacturer": d["manufacturer"], "model": d["model"], "socModel": d["socModel"],
              "androidSdk": d["androidSdk"], "totalRamMb": d["ramGb"] * 1024, "abi": "unknown"}
    results = [{**r, "timestampMs": 0, "device": device} for r in payload["results"]]
    return {"schemaVersion": 1, "source": "community", "submission": doc_id, "month": payload["month"],
            "libraryVersion": payload["libraryVersion"], "results": results}


def file_name(payload: dict, doc_id: str) -> str:
    d = payload["device"]
    slug = re.sub(r"[^a-z0-9]+", "-", f"{d['manufacturer']}-{d['model']}".lower()).strip("-") or "device"
    return f"community-{payload['month']}-{slug}-{re.sub(r'[^A-Za-z0-9]', '', doc_id)[:8]}.json"


def collect(docs, out_dir: pathlib.Path):
    """docs: iterable of (id, data). Returns (written file names, used ids, rejected [(id, reason)])."""
    written, used, rejected = [], [], []
    out_dir.mkdir(parents=True, exist_ok=True)
    for doc_id, data in docs:
        try:
            payload = validate(json.loads(data.get("payload", "")))
        except (Invalid, json.JSONDecodeError, TypeError) as e:
            rejected.append((doc_id, str(e)))
            used.append(doc_id)  # mark bad ones collected too, so they aren't retried every night
            continue
        name = file_name(payload, doc_id)
        (out_dir / name).write_text(json.dumps(to_results_file(payload, doc_id), indent=1) + "\n", encoding="utf-8")
        written.append(name)
        used.append(doc_id)
    return written, used, rejected


def _client():
    from google.cloud import firestore  # imported only when talking to Firestore
    from google.oauth2 import service_account
    info = json.loads(os.environ["FIREBASE_SERVICE_ACCOUNT"])
    creds = service_account.Credentials.from_service_account_info(info)
    return firestore.Client(project=info["project_id"], credentials=creds)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default="results")
    ap.add_argument("--ids-file", default="collected_ids.txt")
    ap.add_argument("--mark-collected", metavar="IDS_FILE")
    a = ap.parse_args()
    if not os.environ.get("FIREBASE_SERVICE_ACCOUNT"):
        print("FIREBASE_SERVICE_ACCOUNT not set: nothing to collect"); return 0
    db = _client()
    if a.mark_collected:
        ids = [l.strip() for l in pathlib.Path(a.mark_collected).read_text().splitlines() if l.strip()]
        for i in ids:
            db.collection(COLLECTION).document(i).update({"collected": True})
        print(f"marked {len(ids)} collected"); return 0
    docs = [(d.id, d.to_dict()) for d in db.collection(COLLECTION).limit(500).stream() if not d.to_dict().get("collected")]
    written, used, rejected = collect(docs, pathlib.Path(a.out))
    pathlib.Path(a.ids_file).write_text("\n".join(used) + ("\n" if used else ""))
    for i, why in rejected:
        print(f"rejected {i}: {why}")
    print(f"{len(written)} new results files, {len(rejected)} rejected")
    return 0


if __name__ == "__main__":
    sys.exit(main())
