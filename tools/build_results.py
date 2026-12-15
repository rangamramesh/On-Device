#!/usr/bin/env python3
"""Merges results/*.json (benchmark files from the app) into site/results/results.json.

Usage: python3 tools/build_results.py [results_dir] [output_file]
Only timings, memory, heat and phone model are copied: nothing personal is in the files.
"""
import json
import pathlib
import sys

FIELDS = [
    "modelId", "backend", "promptId", "repeats", "initMs", "timeToFirstTokenMs",
    "prefillTokensPerSecond", "decodeTokensPerSecond", "peakMemoryMb", "worstThermal",
    "representative", "timestampMs",
]
DEVICE_FIELDS = ["manufacturer", "model", "socModel", "androidSdk", "totalRamMb"]


def load_rows(results_dir: pathlib.Path) -> list:
    rows = []
    for path in sorted(results_dir.glob("*.json")):
        data = json.loads(path.read_text(encoding="utf-8"))
        if data.get("schemaVersion") != 1:
            raise ValueError(f"{path.name}: unsupported schemaVersion {data.get('schemaVersion')}")
        for r in data.get("results", []):
            row = {k: r.get(k) for k in FIELDS}
            device = r.get("device") or {}
            row.update({k: device.get(k) for k in DEVICE_FIELDS})
            row["source"] = path.name
            row["submission"] = data.get("submission")  # Firestore id for community results (dedupes the live feed)
            row["origin"] = data.get("source", "maintainer")
            rows.append(row)
    # Fastest decode first, so the table reads as a ranking
    rows.sort(key=lambda r: -(r.get("decodeTokensPerSecond") or 0))
    return rows


def build(results_dir: pathlib.Path, out: pathlib.Path) -> dict:
    rows = load_rows(results_dir)
    doc = {
        "schemaVersion": 1,
        "devices": len({(r["manufacturer"], r["model"]) for r in rows}),
        "rows": rows,
    }
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(doc, indent=1) + "\n", encoding="utf-8")
    return doc


if __name__ == "__main__":
    root = pathlib.Path(__file__).resolve().parent.parent
    src = pathlib.Path(sys.argv[1]) if len(sys.argv) > 1 else root / "results"
    dst = pathlib.Path(sys.argv[2]) if len(sys.argv) > 2 else root / "site" / "results" / "results.json"
    doc = build(src, dst)
    print(f"{len(doc['rows'])} rows from {doc['devices']} devices -> {dst}")
