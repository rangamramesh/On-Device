# Talking to 5 Android developers who ship on-device AI (T30)

> Prep only; nothing has been sent. Goal: learn their real problems before planning v0.2,
> not to sell Gemma Router. Listen 80%, talk 20%.

## Who to talk to

People who have **shipped** (or are about to ship) an Android feature using an on-device model:
LiteRT/TFLite, LiteRT-LM, MediaPipe LLM Inference, ML Kit GenAI / Gemini Nano, ONNX Runtime, llama.cpp.

| Where to find them | How |
| --- | --- |
| Your network (ex-colleagues, Berlin Android meetups, GDG Berlin) | Warmest; start here |
| Authors of LiteRT-LM / MediaPipe GitHub issues and discussions | They hit real problems recently |
| Android devs posting about on-device AI on LinkedIn / Medium / dev.to | Comment first, then DM |
| Speakers at Droidcon Berlin / Android Makers on on-device ML | Short, specific ask |
| Respondents to the T29 launch posts | Already interested |

Aim for a mix: 2 at product companies with millions of users, 2 at small startups/agencies, 1 indie.

## Message template (adapt; keep it short)

> Hi [name], I saw your [post/issue/talk] about [specific thing]. I'm an Android engineer in Berlin
> working on on-device LLMs (Gemma on LiteRT-LM) and trying to understand how teams decide what runs
> on the phone vs in the cloud. Would you have 20 minutes in the next two weeks for a call? I'm not
> selling anything; I'll share my benchmark numbers from [N] phones in return.

## 20-minute script

**Intro (2 min):** thanks; recording OK?; "no wrong answers, I'm learning".

**Context (3 min)**
1. What on-device AI feature have you shipped or are building? For which users / devices?
2. Which runtime and model? Why those?

**The last time (8 min): ask about real past events, not opinions**
3. Tell me about the last time on-device inference didn't work as expected on a user's phone. What happened?
4. How did you find out? How long did it take to fix? What did you do?
5. How do you decide which devices get the feature (or which model)? Who decides? Where does that rule live?
6. When the phone can't run it, what happens today? (hidden feature / cloud / error)
7. How do you measure speed or quality on real devices today? Which devices do you test on?

**Cost and priority (4 min)**
8. Roughly how much time did your team spend on device compatibility in the last quarter?
9. If that problem disappeared tomorrow, what would change for you?
10. Have you looked for a tool or library for this? What did you try, and why did/didn't it stick?

**Close (3 min)**
11. Anything I should have asked?
12. Who else should I talk to?
13. Can I send you something to try in a few weeks?

Avoid: "Would you use…?", "Do you think X is a good idea?", explaining Gemma Router before minute 17.

## Notes table

| # | Who / company / role | Runtime + model | Devices targeted | Biggest pain (their words) | What they do today | Would they try it? | Follow-up |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 1 | | | | | | | |
| 2 | | | | | | | |
| 3 | | | | | | | |
| 4 | | | | | | | |
| 5 | | | | | | | |

After 5: highlight pains mentioned by ≥ 3 people; those decide v0.2 (see docs/v0.2-plan.md).
