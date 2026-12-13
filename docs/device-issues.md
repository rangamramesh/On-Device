# Device issues log (T22 → T25)

Log anything odd from benchmarking on other phones here, one row per issue. Fix, then link the PR.

| Phone | Android | Model / backend | What happened | Logcat hint | Status / PR |
| --- | --- | --- | --- | --- | --- |
| _example_ Galaxy A15 | 14 | gemma3-1b / GPU | GPU load fails | `Engine init failed` | Falls back to CPU (T25) |

Get logs with: `adb logcat -s LiteRtEngine LoadWithFallback GemmaRouter AiViewModel BenchmarkRunner`

## Already handled (T25 robustness pass, no phone needed)

| Risk | Where | Handling |
| --- | --- | --- |
| GPU can't run the model (no OpenCL, old GPU, GPU memory) | `loadWithCpuFallback` | Chat retries on CPU automatically (vision encoder too). Benchmark keeps CPU and GPU separate on purpose. |
| Native GPU library missing → `UnsatisfiedLinkError` crash | `LiteRtEngine.load` | Caught; becomes `EngineState.Error`, which triggers the CPU retry. |
| Model too big → `OutOfMemoryError` crash | `LiteRtEngine.load` | Caught; "not enough memory for this model". Router then uses the cloud if set up. |
| Thermal API missing below Android 10 | `AndroidThermalReader` | Returns UNKNOWN; router treats UNKNOWN as "not hot". |
| Low free RAM while chatting | `GemmaRouter` | Below 400 MB available → cloud (or a clear error). |
| Storage full during download | `ModelDownloader` | Checks free space + 200 MB margin before starting; resumable `.part`. |
| Low-RAM phones picking too big a model | `ModelSelector` / catalog `minRamGb` | Smallest model needs 6 GB; below that the router recommends cloud. |
| minSdk 24 API use | lint (`NewApi`) in CI | Lint errors fail the build. |

## Still to watch on real phones

- Exynos/Mali GPUs and older Adreno: does GPU load succeed? How slow is CPU?
- Android 7–9 phones: model download (WorkManager) and Keystore token storage.
- 4 GB phones: does even the 1B model load on CPU? (Expect "not enough memory".)
- Thermal throttling during the long prompt: is `representative` false on mid-range phones?
