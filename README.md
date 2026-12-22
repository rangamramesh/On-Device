# Gemma Router — on-device Gemma for Android, with a cloud fallback

[![Android CI](https://github.com/rangamramesh/On-Device/actions/workflows/android-ci.yml/badge.svg)](https://github.com/rangamramesh/On-Device/actions/workflows/android-ci.yml)

## The problem

Running Gemma on the phone is private, free per request and works offline, but Android phones differ
by 10× in RAM, GPU and heat. A model that flies on a Pixel 9 Pro fails to load on a 4 GB phone, and a
GPU backend that works on one chip crashes on another. Apps end up either shipping cloud-only or
hard-coding one model and hoping.

**Gemma Router** picks the right Gemma model and backend for *this* phone from real benchmarks, runs it
with [LiteRT-LM](https://ai.google.dev/edge/litert-lm/overview), and falls back to the cloud (Gemini via
Firebase AI Logic) only when the phone can't answer: model missing, low memory, overheating, too slow,
or an engine error. A privacy mode never touches the cloud.

<!-- Demo GIF: record with docs/demo-gif.md, save as docs/demo.gif, then uncomment:
![Demo: on-device answer, then cloud fallback](docs/demo.gif)
-->
> 🎬 _Demo GIF coming soon (see [docs/demo-gif.md](docs/demo-gif.md))._

## Quickstart

```kotlin
val engine = LiteRtEngine()
engine.loadWithCpuFallback(InferenceConfig(modelPath = modelFile.path))   // GPU, else CPU
val router = GemmaRouter(
    engine = engine,
    cloud = FirebaseCloudProvider.ifConfigured(context),   // optional; null = on-device only
    memory = AndroidAvailableMemory(context),
    thermal = AndroidThermalReader(context),
    policy = RoutingPolicy.PREFER_ON_DEVICE,               // or ON_DEVICE_ONLY / PREFER_CLOUD
)
router.generate(Prompt("Plan a 3-day trip to Lisbon")).collect { ui.show(it.text, it.source) }
```

Add it to your app (not published yet, see T27). For now, include the modules from a checkout:

```kotlin
// settings.gradle.kts
includeBuild("../On-Device")   // or copy :gemma-router (and :gemma-router-firebase) into your project
// app/build.gradle.kts
implementation(project(":gemma-router"))
implementation(project(":gemma-router-firebase"))   // only if you want the cloud fallback
```

Once published: `implementation("com.github.rangamramesh.On-Device:gemma-router:0.1.0")`.

Pick a model for the phone with `ModelSelector` (uses device RAM, GPU and an optional speed probe) and
cache the choice with `SelectionCache`; download it with `ModelDownloads` (resumable, Wi-Fi only,
licence acceptance required).

## How it works

```mermaid
flowchart LR
    App["Your app"] -->|Prompt| Router["GemmaRouter<br/>policy · pre-checks · timeouts"]
    Router -->|ready, enough RAM, not hot| Engine["LiteRtEngine<br/>(LiteRT-LM, GPU → CPU)"]
    Router -->|missing model · low RAM · hot · timeout · error| Cloud["CloudProvider<br/>FirebaseCloudProvider (Gemini)"]
    Engine --> Model[("Gemma .litertlm")]
    Selector["ModelSelector + SelectionCache"] -->|which model / backend| Engine
    Profiler["DeviceProfiler"] --> Selector
    Bench["BenchmarkRunner"] -->|tok/s, TTFT, memory, heat| Selector
    Downloads["ModelDownloads<br/>(WorkManager, HF token in Keystore)"] --> Model
    Router -->|RoutedChunk: text + source + reason| App
```

## Benchmarks

Real-phone numbers live in [`results/`](results/) and render as a page from
[`site/results/`](site/results/) ([how](docs/results-page.md)).

Medium prompt, median of the submitted runs (December 2026):

| Phone | Model | Backend | Decode tok/s | First token |
| --- | --- | --- | --- | --- |
| Samsung Galaxy S24 FE (SM-S721B, 8 GB) | Gemma 4 E2B | GPU | 24.7 | 295 ms |
| Samsung Galaxy S24 FE | Gemma 3 1B (int4) | CPU | 30.8 | 406 ms |
| Samsung Galaxy S24 FE | Gemma 3 1B (int4) | GPU | 25.9 | 526 ms |
| Samsung Galaxy S24 FE | Gemma 3n E2B (int4) | GPU | 11.9 | 838 ms |
| Samsung Galaxy S24 FE | Gemma 3n E2B (int4) | CPU | 5.1 | 2,003 ms |
| vivo (model 2018, Android 11, 7 GB) | Gemma 3 1B (int4) | CPU | 7.5 | 1,528 ms |
| vivo (model 2018, Android 11, 7 GB) | Gemma 3 1B (int4) | GPU | 6.1 | 1,898 ms |

**Why a router is needed:** the same Gemma 3 1B model decodes about 4× slower on the older phone, and
there the CPU beats the GPU. On the S24 FE, Gemma 3n runs 2.3× faster on the GPU than on the CPU.
No single model and backend choice is right for every phone. More phones: see
[docs/benchmark-devices.md](docs/benchmark-devices.md).

## The sample app

A private, offline AI assistant built on the library.

- **On-device first:** answers run on the phone; each shows an **On-device** or **Cloud** badge.
- **Answer with:** Phone first, Phone only (nothing leaves the phone) or Cloud first, from the drawer.
- **Text and image input**, **voice** in and out, **chat history** saved locally, Markdown rendering.
- **Benchmark screen:** device profile, model downloads, CPU/GPU runs, share results as JSON.

## Requirements

- **Android Studio:** Ladybug or newer.
- **Device:** a physical phone with Android 7.0 (API 24) or higher, as set by `minSdk` in
  `app/build.gradle.kts`. A recent phone with 8 GB+ RAM and a capable GPU is recommended for smooth inference.
- **Model:** a Gemma model in LiteRT-LM format (`.litertlm`), for example from the
  [LiteRT Community on Hugging Face](https://huggingface.co/litert-community).

## Setup

The app loads the model from its private storage at:

```
/data/data/com.ramesh.ondeviceai/files/llm/model.litertlm
```

1. **Get a model.** Download a Gemma model converted for LiteRT-LM.
2. **Install the app** once from Android Studio, so its private storage exists.
3. **Copy the model to the phone** over USB, with USB debugging turned on:

   ```bash
   # Copy the model to a temporary folder on the phone
   adb shell "mkdir -p /data/local/tmp/llm"
   adb push your_model.litertlm /data/local/tmp/llm/model.litertlm

   # Move it into the app's private storage
   adb shell "run-as com.ramesh.ondeviceai mkdir -p files/llm"
   adb shell "run-as com.ramesh.ondeviceai cp /data/local/tmp/llm/model.litertlm files/llm/"
   ```

   You can also use **Device Explorer** in Android Studio: create the `llm` folder under
   `/data/data/com.ramesh.ondeviceai/files/` and upload the file there.

A file copied in this way wins over models downloaded in the app (`data/ModelFiles.kt`).

## Downloading Gemma models in the app

Gemma models are gated on Hugging Face, so the app needs your own access token. No token is bundled with the app.

1. **Accept the terms on Hugging Face.** Open the model's page (for example
   [litert-community/Gemma3-1B-IT](https://huggingface.co/litert-community/Gemma3-1B-IT)), sign in, and accept the
   Gemma terms. Do this once per model repository.
2. **Create a token.** At [huggingface.co/settings/tokens](https://huggingface.co/settings/tokens), create a
   **Read** token. It starts with `hf_`.
3. **Save it in the app.** Open the drawer, then **Benchmark**, then **Models**. Paste the token and tap **Save**.
   It is stored encrypted with a key in the Android Keystore, and it is only sent to Hugging Face.
4. **Download.** Tap **Download** next to a model and agree to the Gemma Terms of Use in the dialog. Downloads run
   in the background on Wi-Fi, resume after interruptions, and are checked before use.

If a download says **Access denied**, the token is missing or wrong, or the terms weren't accepted on the model's
Hugging Face page for that account.

## Project structure

| Module / folder | What it is |
| --- | --- |
| `:gemma-router` | The library: `InferenceEngine`/`LiteRtEngine`, `router/` (GemmaRouter, RoutingPolicy, ModelSelector, SelectionCache), `benchmark/` (runner, stats, resource monitor, JSON, anonymous sharing payload), `device/` (DeviceProfiler), `models/` (catalog, downloads, HF token), `cloud/` (CloudProvider) |
| `:gemma-router-firebase` | Optional cloud fallback: `FirebaseCloudProvider` (Firebase AI Logic, no API key in the app) |
| `:app` | Sample chat app + Benchmark screen |
| `results/` | Benchmark JSON files from real phones (validated in CI) |
| `site/results/` | Static results page; `tools/build_results.py` builds its data |
| `docs/` | Setup and design notes: cloud fallback, benchmarking phones, results page, device issues, result sharing, privacy note |

Key files:

| Path | What it does |
| --- | --- |
| `gemma-router/.../InferenceEngine.kt` | Public API: `load(config)`, `generate(prompt)` (streams text), `resetConversation()`, `close()` |
| `gemma-router/.../LiteRtEngine.kt` | `InferenceEngine` backed by LiteRT-LM; `loadWithCpuFallback()` retries GPU failures on CPU |
| `gemma-router/.../router/GemmaRouter.kt` | On-device vs cloud per answer, with fallback reasons and timeouts |
| `gemma-router/.../router/ModelSelector.kt` | Picks the largest model and backend that fit the phone |
| `app/.../ui/AiViewModel.kt` | Builds the router; chat, voice, history |
| `app/.../ui/screens/HomeScreen.kt` | Chat screen and drawer (routing policy) |
| `app/.../benchmark/BenchmarkScreen.kt` | Benchmark and model downloads |

Build and run the unit tests with:

```bash
./gradlew assembleDebug testDebugUnitTest lintDebug
```

## Troubleshooting

- **"Engine init failed" or "Model not found":** check that the model is at the path above. GPU load failures
  retry on CPU automatically (Logcat: "GPU failed, running on CPU").
- **"Not enough memory for this model":** use a smaller model (Gemma 3 1B needs about 6 GB RAM), or set up the
  cloud fallback ([docs/cloud-fallback.md](docs/cloud-fallback.md)).
- **Permissions:** the app needs `CAMERA` and `RECORD_AUDIO` for image and voice input.

## License

The code in this repository is licensed under the [Apache License 2.0](LICENSE).
Gemma models are not covered by this licence: their use is subject to the
[Gemma Terms of Use](https://ai.google.dev/gemma/terms).
