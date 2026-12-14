# Opt-in anonymous result sharing — design (T24)

Status: **built (Firebase).** The Benchmark screen offers "Share anonymously" when the app has a
Firebase config; uploads go to Cloud Firestore and a nightly GitHub Action turns them into a PR.
Setup: [result-sharing-setup.md](result-sharing-setup.md).

## Goal

Grow the device table (T23 page, router defaults in T16) with results from phones we don't own,
without collecting anything that identifies a person.

## Principles

1. **Off by default.** Sharing happens only after the user turns it on, per app install.
2. **Show before send.** The Benchmark screen shows the exact JSON that would be sent, and the
   user taps "Share these numbers". No background or automatic uploads.
3. **Allowlist, not blocklist.** `ResultSharing.payload()` writes named fields only; a new field in
   `BenchmarkResult` is never shared unless someone adds it to the allowlist (a test fails if the
   keys change).
4. **Coarsen what can link.** Month instead of timestamp; RAM rounded to whole GB; timings to 0.1.
5. **No identifiers.** No install ID, account, IP logging on our side, advertising ID, or cookies.
6. **Library apps decide for themselves.** The library never shares; only the sample app offers it.
   Apps that embed Gemma Router get the builder and choose their own consent flow.

## What is shared

| Group | Fields |
| --- | --- |
| Envelope | payloadVersion, libraryVersion, month (e.g. 2026-12) |
| Device | manufacturer, model, socModel, androidSdk, ramGb |
| Per result | modelId, backend, promptId, repeats, initMs, timeToFirstTokenMs, prefill and decode tokens/second, peakMemoryMb, worstThermal, representative |

## Never shared

Prompts, answers, chat history, images, file paths, Hugging Face token, exact timestamps, ABI
list, installed apps, location, any account or device identifier.

## Flow (sample app, when an endpoint exists)

1. Benchmark finishes → card "Help others pick a model?" with **Show what's shared**.
2. Sheet shows the pretty-printed payload and the privacy note link.
3. **Share these numbers** (one-time) / **Always share after a benchmark** (sets `SharingConsent`) / **No thanks**.
4. Drawer > Settings shows the switch; turning it off stops future sharing.

## Transport options (pick later)

| Option | Pros | Cons |
| --- | --- | --- |
| GitHub issue via pre-filled URL (user submits in browser) | No backend; fully transparent; public | Needs a GitHub account; manual |
| Firebase (Firestore + App Check) | Already used for cloud fallback; anonymous | Google backend; needs retention rule |
| Tiny serverless endpoint writing to a repo | Results land as JSON files in results/ | Something to run and secure |

Recommendation: start with the **pre-filled GitHub issue** (zero backend, the user sees and sends it
themselves), move to Firebase if volume grows.

## Abuse and quality

- Server-side: reject payloads that fail the schema, impossible values (e.g. decode > 500 tok/s),
  and duplicates within a month from the same device + model + backend.
- Page shows only representative runs by default.

## Retention

Raw payloads deleted after 12 months; aggregated numbers kept.
