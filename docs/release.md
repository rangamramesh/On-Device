# Releasing Gemma Router (T27)

Everything below is **your** call: it makes code public. The build side is ready and checked in
CI (`publishToMavenLocal`).

## 0. Decide what goes public

JitPack only builds **public** GitHub repos. Two options:

| Option | How | Notes |
| --- | --- | --- |
| A. Make `On-Device` public | Repo Settings > General > Change visibility | Simplest. Check history for secrets first (none known: HF token and google-services.json were never committed). |
| B. Public library mirror (`gemma-router`) | New public repo with `gemma-router/`, `gemma-router-firebase/`, Gradle files, `jitpack.yml`, LICENSE, README, CHANGELOG | Keeps the app private. Use `git subtree split` or copy files. |

Before either: `git log -p | grep -iE "hf_[a-z0-9]{20}|AIza"` should print nothing.

## 1. Check the release locally

```bash
./gradlew clean assembleDebug testDebugUnitTest lintDebug
./gradlew :gemma-router:publishToMavenLocal :gemma-router-firebase:publishToMavenLocal
ls ~/.m2/repository/com/github/rangamramesh/
```

Then in a fresh Android project add `mavenLocal()` and
`implementation("com.github.rangamramesh:gemma-router:0.1.0")`, and build ("Library installs from
a fresh project").

## 2. Tag and release

1. Set the date in `CHANGELOG.md` (`## 0.1.0 — 2026-MM-DD`), merge to `main`.
2. `git tag v0.1.0 && git push origin v0.1.0` (on the public repo).
3. GitHub > Releases > Draft a new release > tag `v0.1.0`, title "Gemma Router 0.1.0",
   body = the 0.1.0 section of the changelog. Attach the sample `app-debug.apk` if you like.

## 3. JitPack

1. Open `https://jitpack.io/#<owner>/<repo>` and click **Get it** next to `v0.1.0`; wait for the log to go green.
2. Coordinates (multi-module repos):
   ```kotlin
   // settings.gradle.kts
   dependencyResolutionManagement { repositories { maven("https://jitpack.io") } }
   // app/build.gradle.kts
   implementation("com.github.<owner>.<repo>:gemma-router:v0.1.0")
   implementation("com.github.<owner>.<repo>:gemma-router-firebase:v0.1.0") // optional
   ```
3. Update the README "Once published" line with the real coordinates.

## 4. Later: Maven Central

- Claim a namespace at central.sonatype.com (`io.github.rangamramesh` via GitHub verification).
- Change `GROUP` in `gradle.properties` to that namespace.
- Add signing (GPG key) and the `com.vanniktech.maven.publish` plugin, or Sonatype's portal upload.
- Publish, then switch the README to the Central coordinates.

## Version bumps

Change `VERSION_NAME` in `gradle.properties`, add a CHANGELOG section, tag `vX.Y.Z`.
