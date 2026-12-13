# Cloud fallback (Firebase AI Logic)

When the on-device model isn't loaded (not downloaded yet, failed to load), the sample app can answer
through Gemini in the cloud. The code is in `:gemma-router-firebase`; the core `:gemma-router` only has
the `CloudProvider` interface, so on-device-only apps don't pull in Firebase.

**No API key is in the app.** Firebase AI Logic keeps the Gemini key on Google's side; App Check
proves requests come from this app.

Without the steps below the app builds and runs exactly as before (on-device only).

## Turn it on (about 10 minutes)

1. **Create a Firebase project** at https://console.firebase.google.com (free Spark plan is enough
   for the Gemini Developer API).
2. **Add an Android app** with package name `com.ramesh.ondeviceai`. Download `google-services.json`
   and put it in `app/` (next to `app/build.gradle.kts`). It's git-ignored; keep it local.
   The Gradle build applies the Google Services plugin only when this file exists.
3. **Enable AI Logic:** console > Build > AI Logic > Get started > choose **Gemini Developer API**.
4. **App Check** (required for AI Logic since 2 Nov 2026):
   - console > App Check > register the Android app with **Play Integrity**.
   - Install a **debug** build, send one message with no on-device model loaded, then find
     `DebugAppCheckProvider` in Logcat and copy the debug secret.
   - console > App Check > Apps > overflow menu > **Manage debug tokens** > add it.
5. Rebuild and run. With no model on the phone the header shows **"Cloud fallback · Gemini"** and
   answers stream from the cloud.

## Notes

- Model: `FirebaseCloudProvider.DEFAULT_MODEL` (`gemini-3.5-flash-lite`). Pass another name to
  `FirebaseCloudProvider.ifConfigured(context, modelName)` if Google retires it.
- Release builds: `app/src/release/.../AppCheckSetup.kt` is a placeholder. Add the Play Integrity
  provider there before shipping.
- If the Google Services plugin (4.4.4) complains about AGP 9, bump `googleServices` in
  `gradle/libs.versions.toml`.
- Routing rules (low memory, heat, timeouts, privacy mode) come in T19 and T20.
