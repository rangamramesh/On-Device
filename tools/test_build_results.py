"""Tests for build_results.py. Run: python3 -m unittest discover -s tools"""
import json
import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import build_results  # noqa: E402


def result(model="Pixel 9", backend="GPU", decode=20.0, prompt="short"):
    return {
        "modelId": "gemma3-1b-it-int4", "backend": backend, "promptId": prompt, "repeats": 3,
        "initMs": 1500.0, "timeToFirstTokenMs": 300.0, "prefillTokensPerSecond": 400.0,
        "decodeTokensPerSecond": decode, "peakMemoryMb": 1500, "worstThermal": "NONE",
        "representative": True, "timestampMs": 1,
        "device": {"manufacturer": "Google", "model": model, "socModel": "Tensor G4",
                   "androidSdk": 35, "totalRamMb": 12000, "abi": "arm64-v8a"},
    }


class BuildResultsTest(unittest.TestCase):
    def test_empty_folder_gives_an_empty_page(self):
        with tempfile.TemporaryDirectory() as d:
            doc = build_results.build(pathlib.Path(d), pathlib.Path(d) / "out" / "results.json")
            self.assertEqual(doc["rows"], [])
            self.assertEqual(doc["devices"], 0)

    def test_files_are_merged_flattened_and_ranked(self):
        with tempfile.TemporaryDirectory() as d:
            src = pathlib.Path(d)
            (src / "bench-a.json").write_text(json.dumps(
                {"schemaVersion": 1, "results": [result(decode=10.0), result(backend="CPU", decode=5.0)]}))
            (src / "bench-b.json").write_text(json.dumps(
                {"schemaVersion": 1, "results": [result(model="Galaxy A15", decode=30.0)]}))
            out = src / "out.json"
            doc = build_results.build(src, out)
            self.assertEqual([r["decodeTokensPerSecond"] for r in doc["rows"]], [30.0, 10.0, 5.0])
            self.assertEqual(doc["devices"], 2)
            self.assertEqual(doc["rows"][0]["model"], "Galaxy A15")
            self.assertEqual(doc["rows"][0]["source"], "bench-b.json")
            self.assertNotIn("abi", doc["rows"][0])
            self.assertEqual(json.loads(out.read_text())["rows"], doc["rows"])

    def test_unknown_schema_is_rejected(self):
        with tempfile.TemporaryDirectory() as d:
            (pathlib.Path(d) / "x.json").write_text('{"schemaVersion": 2, "results": []}')
            with self.assertRaises(ValueError):
                build_results.load_rows(pathlib.Path(d))

    def test_committed_results_build(self):
        root = pathlib.Path(__file__).resolve().parent.parent
        with tempfile.TemporaryDirectory() as d:
            build_results.build(root / "results", pathlib.Path(d) / "results.json")


if __name__ == "__main__":
    unittest.main()
