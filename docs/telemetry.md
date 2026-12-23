# Crash reports and usage statistics

All of it goes through `app/.../telemetry/Telemetry.kt`. It never runs on the main thread, never
throws, and does nothing in a build without Firebase (`google-services.json`).

## Crash reports (Firebase Crashlytics)

On by default; the user can turn them off in **Privacy** (unsent reports are then deleted).
Debug builds report too, tagged `build_type = debug`, so test-phone crashes are visible: filter
them out in the Crashlytics console with that key.

| What | When |
|---|---|
| Kotlin/Java crashes | Crashlytics |
| Native crashes in LiteRT-LM | Crashlytics NDK (`firebase-crashlytics-ndk`) |
| `Previous run ended: low_memory / anr / signaled …` (non-fatal) | At the next start, from Android's exit records (Android 11+); Crashlytics doesn't see these |
| `Model load failed on GPU: …` (non-fatal) | A model failed to load (the app carries on, e.g. on CPU) |

Custom keys: `build_type`, `device_ram_gb`, and while a model loads or runs: `model`, `backend`,
`phase` (`chat_load`, `manual_benchmark`, `background_benchmark`), `free_ram_mb`, `thermal`;
for exit reports `exit_reason`, `exit_pss_mb`, `exit_during_load`. Breadcrumbs: one line per load.

**Crash guard.** A model is only paused ("closed the app on this phone") when Android records
that the run crashed or was killed for memory or a freeze, not when the user closed the app or
a background benchmark was still running in the same process.

## Usage statistics (Google Analytics for Firebase)

Off until the user ticks the box on the welcome screen or turns it on in Privacy
(`firebase_analytics_collection_enabled = false` in the manifest). Advertising ID, SSAID, ad
storage, ad user data, ad personalisation and automatic screen reporting are always off.

| Event | Parameters |
|---|---|
| `model_download_done` | `model`, `size_mb`, `seconds` |
| `model_deleted` | `model` |
| `model_load` | `model`, `backend`, `ok`, `seconds` |
| `answer` | `source` (ON_DEVICE / CLOUD), `reason`, `has_image` |
| `benchmark_done` | `model`, `backend`, `trigger` (manual / background), `decode_tps` |
| `mode_changed` | `mode` |
| `share_choice` | `choice` |

Any other event or parameter is dropped by `Events.params`; texts become short codes (no paths).

## Google Play "Data safety" answers

| Data type | Collected | Shared | Optional | Purpose |
|---|---|---|---|---|
| Crash logs | Yes | No | Yes (switch) | App functionality, analytics |
| Diagnostics (memory, model, backend) | Yes | No | Yes (switch) | App functionality |
| App interactions (usage statistics) | Yes | No | Yes (opt-in) | Analytics |
| Device or other IDs (Firebase installation ID) | Yes | No | Yes | Analytics, app functionality |
| Messages / photos | Only sent to the cloud model when an answer comes from the cloud | No | Yes (Phone only mode) | App functionality |

Data is encrypted in transit. Review with a lawyer before release.
