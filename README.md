# Gemma On-Device AI Assistant

[![Android CI](https://github.com/rangamramesh/On-Device/actions/workflows/android-ci.yml/badge.svg)](https://github.com/rangamramesh/On-Device/actions/workflows/android-ci.yml)

A private, fully offline AI assistant for Android. It runs Gemma models on the phone with
[LiteRT-LM](https://ai.google.dev/edge/litert-lm/overview), so prompts and answers never leave the device
and there is no network round trip.

## Features

- **Offline inference:** all processing happens on the device.
- **Text and image input:** ask about a photo from the camera or the gallery.
- **Chat history:** conversations are saved locally as JSON, with context-aware memory.
- **Voice:** speech-to-text input and text-to-speech output, with a level visualizer.
- **Compose UI:** dark theme with Markdown rendering.
- **GPU acceleration:** the engine runs on the GPU through LiteRT.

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

To use another file name or location, change `modelPath` in `ui/AiViewModel.kt`.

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

The project has two modules: **`:gemma-router`**, the reusable on-device inference library, and **`:app`**, the
chat app that uses it.

| Path | What it does |
| --- | --- |
| `gemma-router/.../InferenceEngine.kt` | Public API: `load(config)`, `generate(prompt)` (streams text), `resetConversation()`, `close()` |
| `gemma-router/.../LiteRtEngine.kt` | `InferenceEngine` backed by LiteRT-LM |
| `gemma-router/.../InferenceConfig.kt` | Model path, CPU/GPU backend, optional vision backend, token limit, sampling |
| `app/.../ui/HomeScreen.kt` | Main chat screen (Jetpack Compose) |
| `app/.../ui/AiViewModel.kt` | UI state, speech-to-text and text-to-speech, chat persistence, engine settings and model path |
| `app/.../data/AiRepository.kt` | Adds the system persona and sends text and image prompts to the engine |
| `app/.../data/ChatHistoryManager.kt` | Saves and loads conversations as local JSON |
| `app/.../engine/AiTokenizer.kt` | Estimates token use to show how full the context window is |
| `app/.../ui/theme/AppIcons.kt` | The 15 Material icons the app uses |

Build and run the unit tests with:

```bash
./gradlew assembleDebug testDebugUnitTest lintDebug
```

## Troubleshooting

- **"Engine init failed" or "Model not found":** check that the model is at the path above and that your phone supports GPU
  acceleration (OpenCL or OpenGL).
- **Out of memory:** large models can crash phones with little RAM. Use a smaller quantized Gemma model.
- **Permissions:** the app needs `CAMERA` and `RECORD_AUDIO` for image and voice input.

## License

The code in this repository is licensed under the [Apache License 2.0](LICENSE).
Gemma models are not covered by this licence: their use is subject to the
[Gemma Terms of Use](https://ai.google.dev/gemma/terms).
