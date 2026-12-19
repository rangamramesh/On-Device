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

## Known limits

- The test dictations are synthetic. Replace and extend them with real (anonymised) dictations
  from pilot partners as soon as possible; that is what the accuracy numbers should be based on.
- Speech accuracy needs real recordings: the audio test only runs on files you provide.
- Gemma 4 E2B needs a recent phone with about 8 GB RAM. On smaller phones the transcript is still
  produced and the nurse fills in the report by hand.
- Alerts on critical values, Bluetooth vitals and offline storage are Phase 2.
