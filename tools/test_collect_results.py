"""Tests for collect_results.py (no Firestore needed). Run: python3 -m unittest discover -s tools"""
import copy
import json
import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import collect_results as cr  # noqa: E402

GOOD = {
    "payloadVersion": 1, "libraryVersion": "app-1.0", "month": "2026-12",
    "device": {"manufacturer": "samsung", "model": "SM-S721B", "socModel": "s5e9945", "androidSdk": 37, "ramGb": 7},
    "results": [{"modelId": "gemma3-1b-it-int4.litertlm", "backend": "GPU", "promptId": "short", "repeats": 3,
                 "initMs": 3001.8, "timeToFirstTokenMs": 845.7, "prefillTokensPerSecond": 0.0,
                 "decodeTokensPerSecond": 21.4, "peakMemoryMb": 590, "worstThermal": "NONE", "representative": True}],
}


class CollectResultsTest(unittest.TestCase):
    def test_valid_payload_passes(self):
        cr.validate(copy.deepcopy(GOOD))

    def test_unexpected_or_missing_keys_are_rejected(self):
        for mutate in (lambda p: p.update(extra=1), lambda p: p["device"].update(abi="x"),
                       lambda p: p["results"][0].update(prompt="hello"), lambda p: p["results"][0].pop("backend")):
            p = copy.deepcopy(GOOD); mutate(p)
            with self.assertRaises(cr.Invalid):
                cr.validate(p)

    def test_impossible_values_and_unsafe_strings_are_rejected(self):
        for mutate in (lambda p: p["results"][0].update(decodeTokensPerSecond=900),
                       lambda p: p["results"][0].update(backend="TPU"),
                       lambda p: p["device"].update(model="<script>"),
                       lambda p: p.update(month="2026-13"),
                       lambda p: p["results"][0].update(representative="yes")):
            p = copy.deepcopy(GOOD); mutate(p)
            with self.assertRaises(cr.Invalid):
                cr.validate(p)

    def test_conversion_matches_the_results_folder_schema(self):
        out = cr.to_results_file(copy.deepcopy(GOOD), "AbCd1234xyz")
        self.assertEqual(out["schemaVersion"], 1)
        r = out["results"][0]
        for k in ("modelId", "backend", "promptId", "timeToFirstTokenMs", "prefillTokensPerSecond",
                  "decodeTokensPerSecond", "worstThermal", "representative", "device"):
            self.assertIn(k, r)
        self.assertEqual(r["device"]["totalRamMb"], 7 * 1024)
        self.assertEqual(cr.file_name(GOOD, "AbCd1234xyz"), "community-2026-12-samsung-sm-s721b-AbCd1234.json")

    def test_collect_writes_good_and_marks_bad(self):
        with tempfile.TemporaryDirectory() as d:
            docs = [("good1", {"payload": json.dumps(GOOD)}), ("bad1", {"payload": "{}"}), ("bad2", {"payload": "not json"})]
            written, used, rejected = cr.collect(docs, pathlib.Path(d))
            self.assertEqual(len(written), 1)
            self.assertEqual(set(used), {"good1", "bad1", "bad2"})
            self.assertEqual({i for i, _ in rejected}, {"bad1", "bad2"})
            self.assertTrue((pathlib.Path(d) / written[0]).exists())

    def test_without_credentials_main_does_nothing(self):
        import os
        old = os.environ.pop("FIREBASE_SERVICE_ACCOUNT", None)
        try:
            sys.argv = ["collect_results.py"]
            self.assertEqual(cr.main(), 0)
        finally:
            if old is not None:
                os.environ["FIREBASE_SERVICE_ACCOUNT"] = old


if __name__ == "__main__":
    unittest.main()
