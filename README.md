# Gemma On-Device AI Assistant

A premium, private, and fully offline AI assistant for Android. Built using **LiteRT-LM** (Gemma), this application performs Large Language Model (LLM) inference entirely on-device, ensuring data privacy and zero latency from network calls.

---

## 🚀 Key Features

*   **100% Offline Inference:** No data ever leaves your device.
*   **Multimodal Capabilities:** Supports text and image-based queries.
*   **Persistent Chat History:** Locally stored JSON history with context-aware memory.
*   **Voice Integration:** Real-time STT (Speech-to-Text) and TTS (Text-to-Speech) with visualizers.
*   **Gemma UI:** Gemini-inspired dark mode theme ("Arcane") with Markdown support.
*   **Hardware Accelerated:** Optimized for mobile GPUs using LiteRT.

---

## 🛠️ Prerequisites

*   **Android Studio:** Ladybug or newer.
*   **Physical Device:** Android 9.0 (API 28) or higher.
    *   *Note: High-end devices with 8GB+ RAM and strong GPU support are recommended for smooth inference.*
*   **LiteRT-LM Model:** You need a compatible `.litertlm` model file (e.g., Gemma 2b or Gemma 3n).

---

## 📦 Setup & Model Deployment

The app looks for the model file in the application's internal storage. Follow these steps to deploy the model:

### 1. Obtain the Model
Download a compatible Gemma model converted for LiteRT-LM. You will typically have a file named something like `gemma-2b-it-gpu-int4.bin`.

### 2. Prepare the Device
Connect your Android device via USB and ensure ADB is enabled.

### 3. Push the Model to the Device
Run the following commands in your terminal to create the directory and push the model file. 

> **Note:** Rename your model file to `model.litertlm` or update the path in `GemmaEngine.kt`.

```bash
# Create the directory in the app's internal files
adb shell "mkdir -p /data/local/tmp/llm"

# Push the model to a temporary location
adb push your_model_file.bin /data/local/tmp/llm/model.litertlm

# Move to the app's private internal storage (Requires app to be installed first)
# replace 'com.ramesh.ondeviceai' if you changed the package name
adb shell "run-as com.ramesh.ondeviceai mkdir -p files/llm"
adb shell "cp /data/local/tmp/llm/model.litertlm /data/data/com.ramesh.ondeviceai/files/llm/"
```

*Alternatively*, you can use the **Device Explorer** in Android Studio to manually create the `llm` folder under `/data/data/com.ramesh.ondeviceai/files/` and upload the file there.

---

## 🏗️ Project Architecture

*   **`ui/`**: Contains Jetpack Compose screens and components.
    *   `HomeScreen.kt`: The main chat interface.
    *   `AiViewModel.kt`: Manages UI state, TTS/STT lifecycle, and persistence.
*   **`engine/`**:
    *   `GemmaEngine.kt`: Singleton wrapper for the LiteRT-LM native engine. Handles GPU initialization.
    *   `AiTokenizer.kt`: (Optional) Logic for calculating context window pressure.
*   **`data/`**:
    *   `AiRepository.kt`: Bridges the UI and the Engine; handles system persona injection and multimodal prompt formatting.
    *   `ChatHistoryManager.kt`: Manages local JSON persistence for conversations.

---

## 🔧 Troubleshooting

1.  **Engine Init Failed:** 
    *   Ensure the model file is exactly at `/data/data/com.ramesh.ondeviceai/files/llm/model.litertlm`.
    *   Check if your device supports OpenCL/GPU acceleration.
2.  **Out of Memory (OOM):**
    *   Large models (e.g., 7B) may crash on devices with less than 12GB RAM. Use 2B quantized models for broader compatibility.
3.  **Permissions:**
    *   The app requires `CAMERA` and `RECORD_AUDIO` permissions for multimodal and voice features.

---

## 📜 License
This project is for educational purposes. Use of Gemma models is subject to the [Gemma Terms of Use](https://ai.google.dev/gemma/terms).
