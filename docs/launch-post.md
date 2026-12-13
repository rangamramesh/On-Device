# Launch post — DRAFT (T28)

> **Not published.** Fill every `[NUMBER: …]` from your T22 results (`site/results/results.json`),
> replace `[LINK: …]`, read it aloud once, then post on dev.to and LinkedIn yourself.
> Search for `[` before posting: nothing in square brackets should remain except Markdown links.

---

## Long version (dev.to / Medium / your blog)

**Title:** Picking the right Gemma model for each phone
**Tags:** android, kotlin, ai, gemma

I'm an Android engineer in Berlin. Over the last month I built **Gemma Router**, a small open-source
Kotlin library that runs Google's Gemma models on the phone and decides, per device and per message,
whether the phone can answer or the cloud should. This post is what I learned from benchmarking it on
real phones.

### The problem nobody puts in the demo

On-device LLMs demo beautifully on a flagship. Then you ship, and your users have phones with 4 GB of
RAM, three-year-old GPUs and cases that trap heat. In my tests:

- Gemma 3 1B ran at **[NUMBER: decode tok/s, best phone, GPU]** tokens/second on a
  [NUMBER: best phone], but only **[NUMBER: decode tok/s, slowest phone that worked]** on a
  [NUMBER: slowest phone].
- The first token took **[NUMBER: TTFT ms, best]** ms on the best phone and
  **[NUMBER: TTFT ms, worst]** ms on the worst.
- On [NUMBER: how many] of [NUMBER: how many] phones the GPU backend failed to load at all.
- Peak memory for the 1B model was about **[NUMBER: peak MB]** MB: too much for a 4 GB phone that
  is also running everything else.

So "which model?" has no single answer. It depends on the phone in your user's hand.

### What Gemma Router does

1. **Profiles the phone:** RAM, GPU, chipset, Android version, low-RAM flag.
2. **Picks the largest model and backend that fit,** using limits from real benchmarks
   (≥ 8 tok/s decode, ≤ 2 s to first token, 1 GB RAM headroom), with an optional quick probe on the
   device. The choice is cached and re-checked after an OS, app or model update.
3. **Routes every message:** on-device when the model is ready, otherwise the cloud (Gemini through
   Firebase AI Logic, no API key in the app). It falls back when the model isn't downloaded, free
   memory drops below 400 MB, the phone is overheating, the first token doesn't arrive in time, or the
   engine fails. If the GPU can't load the model, it retries on CPU before giving up.
4. **Respects privacy:** an `ON_DEVICE_ONLY` policy never calls the cloud. Every answer carries a
   badge: on-device or cloud, and why.

```kotlin
val router = GemmaRouter(
    engine = LiteRtEngine().apply { loadWithCpuFallback(InferenceConfig(modelPath)) },
    cloud = FirebaseCloudProvider.ifConfigured(context),
    memory = AndroidAvailableMemory(context),
    thermal = AndroidThermalReader(context),
)
router.generate(Prompt("Summarise this note")).collect { show(it.text, it.source) }
```

### How I measured

Each run: one warm-up, then the median of three, for a short, medium and long prompt, on CPU and GPU.
I record time to first token, prefill and decode speed, peak memory and the worst thermal state; runs
where the phone throttled are flagged and excluded from the ranking. All numbers are on
[LINK: results page] and the raw JSON is in the repo.

| Phone | RAM | Model | Backend | Decode tok/s | First token |
| --- | --- | --- | --- | --- | --- |
| [NUMBER: phone 1] | [NUMBER] GB | [NUMBER: model] | GPU | [NUMBER] | [NUMBER] ms |
| [NUMBER: phone 2] | [NUMBER] GB | [NUMBER: model] | CPU | [NUMBER] | [NUMBER] ms |
| [NUMBER: phone 3] | [NUMBER] GB | [NUMBER: model] | [NUMBER] | [NUMBER] | [NUMBER] ms |

### What surprised me

- [NUMBER/FINDING: e.g. "CPU beat GPU on the mid-range phone for short prompts", fill from data]
- [NUMBER/FINDING: e.g. "the long prompt pushed the phone to SEVERE thermal after N seconds"]
- Loading the model takes longer than answering: **[NUMBER: init ms]** ms, so load early and keep it.

### Try it

- Library and sample app: [LINK: GitHub repo]
- Add it: `implementation("[LINK: JitPack coordinates from docs/release.md]")`
- Results page: [LINK: rangamramesh.github.io/gemma-router]

I'd love numbers from phones I don't have, especially low-end and non-Pixel devices: run the
Benchmark screen in the sample app and share the JSON (only timings, memory, heat and phone model;
no prompts). Issues and PRs welcome.

---

## Short version (LinkedIn)

On-device AI demos run on flagships. Your users don't.

I benchmarked Google's Gemma models on [NUMBER: how many] Android phones. The same 1B model ran at
[NUMBER: best] tokens/second on one and [NUMBER: worst] on another, and the GPU backend failed to load
on [NUMBER: how many] of them.

So I built Gemma Router, an open-source Kotlin library that:
→ picks the largest Gemma model each phone can actually run,
→ answers on-device when it can, and falls back to the cloud when the model is missing, memory is low,
the phone is hot or it's too slow,
→ has a privacy mode that never touches the cloud.

Every answer shows whether it came from the phone or the cloud, and why.

Numbers, code and a sample app: [LINK: GitHub repo]
If you have an Android phone I haven't tested, I'd love your benchmark results.

#Android #Kotlin #OnDeviceAI #Gemma #MobileDev

---

## Before posting — checklist

- [ ] All `[NUMBER…]`, `[LINK…]` and `[FINDING…]` replaced with real values from `results/`.
- [ ] Repo or library mirror is public and the JitPack build is green (T27).
- [ ] Results page is live (T23).
- [ ] Demo GIF recorded (docs/demo-gif.md) and added to the dev.to post.
- [ ] Gemma is a Google trademark: say "Google's Gemma models", don't imply endorsement.
