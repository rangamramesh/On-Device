# Changelog

## 0.1.0 — unreleased

First public version of **Gemma Router**: run Gemma on Android with LiteRT-LM, pick the right
model for each phone, and fall back to the cloud when the phone can't answer.

### Library (`gemma-router`)
- `InferenceEngine` / `LiteRtEngine`: load a `.litertlm` model on GPU or CPU, stream answers,
  text + image prompts; `loadWithCpuFallback()` retries GPU failures on CPU; load crashes
  (missing native library, out of memory) become errors.
- `GemmaRouter`: on-device first, cloud on missing model, low memory, heat, timeout or engine
  error; `RoutingPolicy` PREFER_ON_DEVICE / ON_DEVICE_ONLY / PREFER_CLOUD; every chunk says where
  it came from and why.
- `ModelSelector` + `SelectionCache`: largest model and backend that fit the phone, re-checked
  after OS, app or model changes.
- `BenchmarkRunner`: warm-up + median of repeats; time to first token, prefill/decode speed,
  peak memory, worst thermal state; JSON export; anonymous sharing payload (opt-in, nothing sent).
- `DeviceProfiler`: RAM tier, GPU/NPU hints, emulator detection.
- `ModelCatalog` / `ModelDownloads`: Gemma 3 1B, Gemma 3n E2B, Gemma 4 E2B/E4B; resumable,
  Wi-Fi-only downloads with licence acceptance and an encrypted Hugging Face token.

### Cloud add-on (`gemma-router-firebase`)
- `FirebaseCloudProvider`: Gemini through Firebase AI Logic; no API key in the app; off until a
  `google-services.json` is added.

### Sample app
- Chat with on-device/cloud badges, routing toggle, voice, images, history; Benchmark screen.

### Known limits
- Model `sha256` values aren't in the catalog yet (downloads verify size only).
- The cloud gets only the current message, not earlier turns.
