# Results page (T23)

The page lives in `site/results/` of this (private) repo; publishing it is up to you.

## Update the data

```bash
python3 tools/build_results.py        # results/*.json -> site/results/results.json
```

Preview locally (fetch() needs a web server, not file://):

```bash
python3 -m http.server -d site/results 8000   # open http://localhost:8000
```

## Publish automatically to Firebase Hosting (recommended)

Every push to `main` that touches `results/` (for example a merged *Community benchmark results* PR)
runs **Publish results page**: it rebuilds `results.json` and deploys `site/results/` to
`https://<your-firebase-project-id>.web.app`. You can also run it by hand from the Actions tab.

One-time setup:
1. Firebase console → **Build → Hosting → Get started**. Click through; skip the CLI steps.
2. Google Cloud console → **IAM & Admin → IAM** for the same project → find the
   `firebase-adminsdk-…@….iam.gserviceaccount.com` account (the one in `FIREBASE_SERVICE_ACCOUNT`)
   → edit (pencil) → **Add another role** → **Firebase Hosting Admin** → also add **API Keys Viewer**
   → Save.
3. GitHub → Actions → **Publish results page** → Run workflow. The run summary shows the address.

The page is public once deployed. Only reviewed, merged results appear on it.

## Publish to rangamramesh.github.io instead (manual; it's a public repo)

```bash
cd ../rangamramesh.github.io
mkdir -p gemma-router
cp ../On-Device/site/results/index.html ../On-Device/site/results/results.json gemma-router/
git add gemma-router && git commit -m "Gemma on real phones: benchmark results" && git push
```

The page is then at `https://rangamramesh.github.io/gemma-router/`.
Check the numbers first: everything in `results.json` becomes public (timings, memory, heat,
phone model; no prompts or personal data).

## What it shows

- Headline stats: phones, models, measurements, best decode speed.
- Bar chart: mean decode tokens/second per phone + model + backend (GPU teal, CPU amber).
- Sortable, filterable table of every measurement; heat-throttled runs are marked red.
- Works with zero results (shows a "No results yet" note) and in dark mode.
