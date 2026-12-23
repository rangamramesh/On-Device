# `:care` — on-device documentation for home care

Phase 1 of the home-care app: a nurse dictates after a visit, and the phone turns the dictation
into a structured visit report. Nothing leaves the phone: speech recognition and report
extraction both run on the device.

```
microphone ──► AudioRecorder ──► SherpaSpeechEngine ──► transcript ──► VisitReportExtractor ──► VisitReportValidator ──► review
 (16 kHz PCM,     (in memory)     (Parakeet / Whisper,                  (Gemma 4 via LiteRT-LM,    (units, ranges, "was this
  no files)                        split at pauses)                      JSON-schema constrained)    value really said?")
```

## What is in the module

| Part | Where | Notes |
| --- | --- | --- |
| Speech engine interface | `core/speech/SpeechEngine.kt` | Same shape as gemma-router's `InferenceEngine` |
| Parakeet / Whisper | `android/SherpaSpeechEngine.kt` | sherpa-onnx 2.0.4; pieces ≤ 25 s cut at pauses (`AudioSegmenter`) |
| Model choice | `core/speech/SpeechModelSelector.kt` | Parakeet TDT 0.6B v3 first; Whisper small on phones under ~4 GB RAM or where Parakeet benchmarks too slow |
| Model downloads | `android/SpeechModelStore.kt`, `SpeechModelDownloads.kt` | Pinned revisions, SHA-256 from Hugging Face, resumable, Wi-Fi by default |
| Microphone | `android/AudioRecorder.kt` | `VOICE_RECOGNITION` source, kept in memory, level meter for the UI |
| Visit report | `core/report/VisitReport.kt` | Vitals, care tasks, observations, patient statements, follow-ups; every value has a source |
| Extraction | `core/report/VisitReportExtractor.kt` | German prompt + JSON schema; retry on cut-off answers |
| Constrained decoding | `gemma-router/.../LiteRtEngine.generateStructured` | LiteRT-LM `ResponseFormat.json` (LLGuidance) |
| Validation | `core/report/VisitReportValidator.kt` | Impossible values are errors; values not found in the dictation are flagged |
| Test set | `src/main/assets/care_eval_set_de.json` | 60 synthetic German dictations with expected reports |
| Scoring | `core/eval/` | Report precision/recall per field, word error rate |
| Bluetooth parsers | `core/ble/HealthGatt.kt` | Standard profiles: blood pressure 0x1810, glucose 0x1808, thermometer 0x1809, pulse oximeter 0x1822, scale 0x181D |
| Device values in the report | `core/ble/HealthGatt.kt` (`VitalsMerger`) | A device value replaces a spoken one of the same kind; values the nurse typed are never overwritten |
| Bluetooth on Android | `android/ble/` | Scan, pair, auto-connect while a visit is open, GATT queue, glucose "last record" request |
| Suggested fixes | `core/report/VitalSuggestions.kt` | "37,8 not in the dictation, 37,2 was said": one-tap fix on the review screen |

The system speech recognizer (`android.speech`) is not used anywhere in this module, because it
can send audio to Google. A unit test enforces this.

## Tests

On a laptop (no phone needed):

```bash
./gradlew :care:testDebugUnitTest
```

This checks the core: segmentation, catalog, model choice, German number parsing, parsing,
validation, extraction retries, scoring, and the test set itself (every expected value is
really said in its dictation; a perfect model scores 100%).

On a phone, with models copied over (each test skips itself if its model is missing):

```bash
# Report extraction accuracy with Gemma (60 dictations)
adb push gemma-4-E2B-it.litertlm /data/local/tmp/llm/model.litertlm
./gradlew :care:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.ramesh.care.android.CareOnDeviceEvalTest#reportExtraction

# Speech recognition accuracy (word error rate) with your own recordings
adb push encoder.int8.onnx decoder.int8.onnx joiner.int8.onnx tokens.txt /data/local/tmp/speech/parakeet-tdt-0.6b-v3-int8/
adb push recordings/ /data/local/tmp/care-eval-audio/   # name.wav (16 kHz mono) + name.txt
./gradlew :care:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.ramesh.care.android.CareOnDeviceEvalTest#speechRecognition
```

Results go to logcat with the tag `CareEval`. Run the extraction test after every change to the
model, `ExtractionPrompt` (bump its `VERSION`) or `VisitReportSchema`, and keep the numbers.

## The app (`:care-app`)

Jetpack Compose, Material 3, built from the design "Care app screens": today's visits, dictation
(live level, connected devices), report review (validation flags, one-tap fixes, device and
spoken values marked), models & privacy, and Bluetooth measuring devices.

Build and install on a phone from a laptop:

```bash
./gradlew :care-app:installDebug
```

Then in the app: *Modelle & Datenschutz* → load Parakeet (about 640 MB, Wi-Fi). For reports, put
Gemma 4 E2B on the phone, either through the Gemma Router sample app's download screen or with
`adb push gemma-4-E2B-it.litertlm /data/local/tmp/` and copying it into the care app's
`files/llm/model.litertlm` with `run-as com.ramesh.care`. Without Gemma, the dictation still becomes
text and the nurse fills in the report by hand. Each CI run also attaches the APK
(`app-debug-apk` artifact, `care-app-debug.apk`).

Bluetooth: *Messgeräte* → Suchen, press the device's Bluetooth or start button, Koppeln. During a
visit the app connects by itself when the device finishes a measurement.

## Known limits

- The test dictations are synthetic. Replace and extend them with real (anonymised) dictations
  from pilot partners as soon as possible; that is what the accuracy numbers should be based on.
- Speech accuracy needs real recordings: the audio test only runs on files you provide.
- Gemma 4 E2B needs a recent phone with about 8 GB RAM. On smaller phones the transcript is still
  produced and the nurse fills in the report by hand.
- Bluetooth covers devices that implement the standard health profiles; a brand with its own
  protocol needs a vendor adapter. Test with your pilot devices before rollout.
- The tour is sample data and saved reports stay in memory for the session: the tour plan from
  the care service's software, offline storage, export and alerts on critical values are Phase 2.
