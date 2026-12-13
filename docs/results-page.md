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

## Publish to rangamramesh.github.io (you do this; it's a public repo)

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
