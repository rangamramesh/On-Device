# Privacy note — Gemma Router sample app

_Last updated: December 2026. Draft: review before publishing._

**Your chats stay on your phone.** With the default "Phone first" setting, answers are made by
a model running on your phone. If the phone can't answer and you have set up the optional cloud
fallback, that message is sent to Google's Gemini through Firebase AI Logic. Choose **Phone only**
in the drawer and nothing you type ever leaves the phone. Each answer shows whether it came from
the phone or the cloud.

**Chat history** is saved only in the app's private storage on your phone. "New Chat" deletes it.

**Model downloads** come from Hugging Face. Your Hugging Face token is encrypted with the
Android Keystore and used only for those downloads.

**Benchmark results** are saved on your phone. They contain timings, memory use, heat level and
your phone model; no prompts or personal data. They are only shared if you share them yourself, or
tap **Share anonymously** (or turn on "Share automatically after each run"). That is off by
default, lets you see the exact data first, and sends only: phone maker and model, chip, Android
version, RAM in whole GB, the month, and the speed numbers. No identifiers of any kind. Shared
results are stored in Google Cloud Firestore and published in the project's results table.

**No analytics, ads or tracking** are in the app.

Questions: open an issue in the project repository.

## Background benchmarks

The app measures the model the user already has when the phone is idle (not in use) and the
battery isn't low. It is on by default and can be turned off on the Benchmark screen. It never
downloads a model, never changes the user's model, and stops as soon as the phone is used.
Results stay on the phone until the user answers a one-time question ("Share the speeds
anonymously?"). Share sends them, and future ones, with the same anonymous payload as a manual
share (marked `-background` in `libraryVersion`); "Not now" deletes them and doesn't ask again.

## Crash reports and usage statistics

See `docs/telemetry.md` for the full list. In short:

- **Crash reports** (Firebase Crashlytics, on by default, switch in Privacy): crashes, native
  crashes in the AI engine, and runs that Android ended for memory or freezes. With the phone
  model, Android version, model id, backend, free memory and heat. No chats.
- **Usage statistics** (Google Analytics for Firebase, off until the user turns them on): seven
  events with short codes and numbers only. Advertising ID, ad storage and personalisation off.

