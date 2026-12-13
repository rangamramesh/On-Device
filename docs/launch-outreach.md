# Launch outreach plan — DRAFTS (T29)

> **Nothing here has been posted.** Post yourself, after: repo/mirror public + JitPack green (T27),
> results page live (T23), real numbers in the launch post (T28). Re-read each community's rules on
> the day; they change. Replace `[LINK…]` and `[NUMBER…]`.

## Goal and the one ask

Get **device results from phones you don't own** (and early users). Every post ends with the same ask:
_"Run the Benchmark screen and paste the JSON in a 'Device results' issue"_ → issue template
`.github/ISSUE_TEMPLATE/device-results.yml` (lives in whichever repo goes public).

## Order and timing (Berlin time)

| Day | Channel | When | Why |
| --- | --- | --- | --- |
| 1 (Tue) | dev.to / blog post (T28) | 15:00 | The post everything else links to |
| 1 | LinkedIn (short version from T28) | 08:30–09:30 next morning works best for most B2B audiences; or same day 15:00 | Your network first |
| 2 (Wed) | r/androiddev | 15:00–17:00 (US morning) | Biggest Android dev audience |
| 2 | Google AI Edge GitHub discussions | any time | The people who build LiteRT-LM |
| 3 (Thu) | Kotlin Slack | working hours EU/US overlap | Smaller, high-quality |
| +7 days | Follow-up post: "results from N phones" | — | Shows traction, thanks contributors |

Spread over days so you can answer every comment within a few hours: replies matter more than the post.

## Channel by channel

### r/androiddev
- **Check first:** the sidebar rules on self-promotion and whether there's a weekly/pinned thread for
  sharing projects; flair the post correctly. Post from your own account, disclose it's yours.
- **Angle:** technical findings, not "check out my library". Lead with the numbers.
- **Draft — title:** "I benchmarked Gemma on [NUMBER] Android phones: [NUMBER] tok/s on the best, [NUMBER] on the worst, and GPU failed on [NUMBER]"
- **Draft — body:**
  > I've been running Google's Gemma models on-device with LiteRT-LM and kept hitting the same problem: the right model depends entirely on the phone. So I measured: time to first token, decode speed, peak memory and thermal state, median of 3 runs, CPU and GPU. Results: [LINK: results page].
  >
  > Things I didn't expect: [FINDING 1], [FINDING 2].
  >
  > I turned what I learned into an open-source Kotlin library (Gemma Router) that picks a model per device and falls back to the cloud only when the phone can't answer (low RAM, overheating, too slow, engine error); there's also an on-device-only mode. Code: [LINK: repo]. Happy to answer questions about the LiteRT-LM setup.
  >
  > If you have a phone that isn't in the table (especially low-end / Exynos / MediaTek), I'd really appreciate a benchmark run: [LINK: issue template].
- **Ask:** device results; feedback on the routing thresholds.

### Kotlin Slack (kotlinlang.slack.com)
- **Check first:** which channel allows project announcements (look for an announcements/feed-style
  channel vs. #android for questions); read the channel topic. Don't cross-post to many channels.
- **Draft:**
  > Hi all 👋 I've open-sourced Gemma Router, a small Kotlin library for running Google's Gemma models on Android with LiteRT-LM. It picks the model per device from real benchmarks and routes each prompt on-device or to the cloud (Flow-based API, coroutines throughout). Write-up with numbers from [NUMBER] phones: [LINK: post]. Repo: [LINK]. Feedback on the API very welcome, especially `GemmaRouter.generate(): Flow<RoutedChunk>`.
- **Ask:** API feedback.

### Google AI Edge GitHub discussions (LiteRT-LM)
- **Check first:** whether the LiteRT-LM repo has Discussions enabled and a "Show and tell"
  category; if not, don't open an issue for promotion. Be useful to the maintainers.
- **Draft — title:** "Show and tell: per-device model selection + benchmarks for LiteRT-LM on Android ([NUMBER] phones)"
- **Draft — body:**
  > Sharing in case it's useful: I benchmarked Gemma 3 1B / 3n / 4 `.litertlm` models with `litertlm-android` [NUMBER: version] on [NUMBER] phones (CPU and GPU, `enableBenchmark` + `getBenchmarkInfo()` for prefill/decode). Raw JSON and a table: [LINK].
  >
  > Observations that might be worth a look: [FINDING: e.g. GPU init failing on <chip> with <error>], [FINDING].
  >
  > The library on top (model choice per device, GPU→CPU retry, cloud fallback) is here: [LINK]. Happy to contribute numbers or a sample back if that helps.
- **Ask:** whether the numbers match theirs; known GPU issues.

### LinkedIn
- Use the short version from `docs/launch-post.md`. Add the demo GIF (native upload, not a link).
- Tag no one without asking. Reply to every comment the first day.
- **Ask:** "If you have an Android phone I haven't tested, I'd love your numbers."

## After posting
- Log every response in a table: channel, link, comments, stars, device results received.
- Turn each "it failed on my phone" into a row in `docs/device-issues.md`.
- One week later: follow-up with the bigger table and thank contributors by name (with permission).
