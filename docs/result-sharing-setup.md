# Turning on anonymous result sharing

How it flows: **phone → Cloud Firestore → nightly GitHub Action → PR adding `results/community-*.json`.**

- The app only offers sharing when it has a Firebase config (same `google-services.json` as the
  cloud fallback). The user taps **Share anonymously** or turns on **Share automatically**; they can
  view the exact JSON first. Nothing is sent otherwise.
- Clients can only *create* documents with three fields; nobody can read them from a phone
  (`firebase/firestore.rules`). App Check protects the writes.
- The Action validates every submission strictly (`tools/collect_results.py`: exact keys, safe
  strings, realistic ranges), writes good ones to `results/`, and marks all processed ones
  `collected` so they aren't read again. You review and merge the PR.

## One-time setup (about 10 minutes)

1. **Create the database:** Firebase console → Build → **Firestore Database** → Create database →
   *Production mode*, location e.g. `eur3 (europe-west)`.
2. **Rules:** Firestore → **Rules** tab → replace everything with the contents of
   `firebase/firestore.rules` → **Publish**.
3. **App Check for Firestore:** App Check → **APIs** → Cloud Firestore → **Enforce** (do this once
   your debug token is registered, or debug builds can't write).
4. **Service account for the Action:** Project settings → **Service accounts** → *Generate new
   private key* → it downloads a JSON file.
   GitHub → repo → Settings → Secrets and variables → Actions → **New repository secret**:
   name `FIREBASE_SERVICE_ACCOUNT`, value = the whole JSON. Then delete the downloaded file.
5. **Let Actions open PRs:** GitHub → Settings → Actions → General → Workflow permissions →
   tick **Allow GitHub Actions to create and approve pull requests**.
6. **Test:** run Benchmark on the phone → Share anonymously → GitHub → Actions →
   *Collect shared results* → **Run workflow**. A PR with `results/community-…json` should appear.

## Costs and retention

The free Spark plan covers this comfortably (each submission is one small document). Processed
documents stay in Firestore marked `collected`; delete them after 12 months (design doc).
