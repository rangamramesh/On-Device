# Benchmarking on real phones (T22)

Goal: **3+ phones, low to high end**, each with a results file committed to `results/`.
Borrow from friends or colleagues; one run takes about 10 minutes per backend.

## 1. Get the APK

- GitHub > Actions > latest green **Android CI** run on `main` > Artifacts > **app-debug-apk**.
- Unzip, then install: `adb install -r app-debug.apk`
  (or send the APK to the phone and open it; allow "install unknown apps" once).

## 2. Get a model onto the phone

Pick one (Gemma 3 1B fits every phone with 6 GB+; use the bigger ones on 8 GB+/12 GB+ phones):
- In the app: drawer > **Benchmark** > Models: paste your Hugging Face token, accept the terms, download.
- Or with adb: `adb push gemma3-1b-it-int4.litertlm /data/local/tmp/` then copy into the app's
  `files/llm/model.litertlm` (see README "Setup").

## 3. Run

1. Charge above 50 %, unplug, close other apps, let the phone cool for a few minutes.
2. Drawer > **Benchmark** > choose **CPU** > **Run**. Wait until all three prompts finish.
3. Repeat with **GPU**.
4. If the result says **not representative** (the phone got hot), cool down and run again.

## 4. Collect the file

Either:
- **Share JSON** in the app (email/Drive to yourself), or
- `adb pull /sdcard/Android/data/com.ramesh.ondeviceai/files/benchmarks/ .`

Files are named `bench-<device-model>-<cpu|gpu>-<timestamp>.json`. Keep the name.

## 5. Commit

Put the files in `results/` and open a PR. CI checks every file in `results/` is a valid
schema-1 benchmark file (`ResultsFolderTest`), so a broken file fails the build.

## Checklist

| Tier | RAM | Example phones | Phone used | CPU file | GPU file |
| --- | --- | --- | --- | --- | --- |
| Low | < 6 GB | Galaxy A15, Redmi 13C, Moto G | | ☐ | ☐ |
| Mid | 6–10 GB | Pixel 7a/8a, Galaxy A55, Nothing Phone | | ☐ | ☐ |
| High | ≥ 10 GB | Pixel 9 Pro, Galaxy S24/S25, OnePlus 12 | | ☐ | ☐ |

Low-end phones may not fit any model: that is a useful result too. Note it in the PR
(the router should then pick the cloud).

## What not to share

The files hold only timings, memory, heat and the phone model. No prompts you typed, no account data.
