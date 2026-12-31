---
title: Builds & downloads
summary: Signed APKs for every push to main, one-time signing secrets, versioning and the documentation site.
---

<!-- should be done already -->

# Builds & downloads

The **Signed Android APK** workflow runs for every push to `main`, with no path filter. Other branches and tags don't build by themselves; to get an APK from one, start the workflow manually and choose that branch. Each event builds the pushed tip; a push containing several commits produces one APK for the final commit. Local commits must be pushed to reach GitHub.

## Download a build

1. Open [Actions → Signed Android APK](https://github.com/H-Bombmxpwr/SteadyAndroid/actions/workflows/android-apk.yml).
2. Choose a successful run for the commit you want.
3. Download **Steady-Android-RUN-SHA** from Artifacts (GitHub sign-in required), or follow the link in the run summary.
4. Unzip it and open the APK on an Android 9+ phone. The ZIP also includes its SHA-256 checksum.

Artifacts are kept for 90 days, subject to repository retention limits. Save or share the extracted APK if you need a longer-lived copy. This workflow uploads Actions artifacts; it does not create a GitHub Release for every commit.

To verify a downloaded file on macOS, run this inside the extracted directory, replacing the example filename:

```bash
shasum -a 256 -c Steady-Android-RUN-SHA.apk.sha256
```

On Linux use `sha256sum -c` instead.

## The newest build on steady.hxr.life

A push to `main` also puts its APK on the front page of [steady.hxr.life](https://steady.hxr.life), where anyone can download it without a GitHub account. The site keeps only the newest one, so keep unfinished work on another branch: a build started manually there isn't uploaded.

It needs a repository secret named `STEADY_BUILD_TOKEN`, with the same value as `BUILD_TOKEN` on the server. Without it, builds stay on GitHub only.

## Waking the phone for friends' messages

Add a repository secret named `GOOGLE_SERVICES_JSON` holding the whole contents of Firebase's `google-services.json` for `com.hunter.steady.android`. Without it the app still builds and Friends still works, but a closed app looks for messages only about every 15 minutes.

## One-time signing setup

The existing `keystore/steady-release.jks` and `keystore.properties` are ignored by Git. **Use this same key** for CI so people who installed the existing APK can update without losing data. Back both files up privately.

In the [repository Actions secrets](https://github.com/H-Bombmxpwr/SteadyAndroid/settings/secrets/actions), add these four **repository secrets**:

| Secret | Value |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | Base64 encoding of the existing `keystore/steady-release.jks` |
| `ANDROID_KEYSTORE_PASSWORD` | `storePassword` from local `keystore.properties` |
| `ANDROID_KEY_ALIAS` | `keyAlias` from local `keystore.properties` |
| `ANDROID_KEY_PASSWORD` | `keyPassword` from local `keystore.properties` |

On this Mac, run the following from the repository root to copy the encoded keystore directly to the clipboard, then paste it into the secret's value field:

```bash
base64 -i keystore/steady-release.jks | tr -d '\n' | pbcopy
```

Read the other values locally; do not commit them or paste them into an issue. Base64 is an encoding, not encryption. The workflow passes passwords through environment variables, creates the keystore in the runner's temporary directory and removes it when the signing step exits. It disables Gradle configuration caching for CI so signing values are not persisted there.

Missing secrets fail the workflow with a setup message. It never substitutes a debug key or uploads an unsigned APK. Only push/manual builds receive release secrets; pull-request workflows do not sign releases. Anyone who can push workflow changes can affect the signing build, so keep repository write access limited to trusted contributors.

## What runs

The runner installs JDK 21, Android platform `android-37.2` and Build Tools `37.0.0`, uses the committed Gradle wrapper, runs domain and app JVM tests, builds the minified release, verifies it with `apksigner`, and uploads the APK with its checksum. The SDK versions match this project's current Gradle configuration; keep them aligned when upgrading it.

There is no cancellation group on APK builds, so a later push does not cancel an earlier one. The workflow builds one APK per triggered run, not one job for every commit inside a multi-commit push.

## Versions and local builds

CI assigns `versionCode = 1000 + github.run_number` and `versionName = 1.0.0-ci.RUN`. Re-running the same run uses the same version code. Later runs of this workflow receive larger numbers even across branches. These numbers order builds, not branch maturity; install the latest intended build rather than downgrading to an older run.

Local builds still default to `1.0.0` / code `1` and use `keystore.properties`. To install a local build over a CI build, pass a code higher than the installed one:

```bash
./gradlew --no-configuration-cache :app:assembleRelease \
  -Psteady.requireReleaseSigning=true \
  -Psteady.versionCode=2001 -Psteady.versionName=1.0.1
```

`2001` is only an example. If you distribute a local code above the CI counter, raise the workflow's `1000` offset before the next CI distribution. Keep the offset increasing if you replace the workflow and its run counter resets. `steady.requireReleaseSigning=true` rejects a build with no signing configuration; local builds without that flag retain their existing unsigned-build behavior.

## Documentation site

The guides and Sphinx theme were adapted from the iPhone repository's `75/docs`. The Android site uses the same layout, with Android branding, installation instructions, Health Connect, privacy practices and port limitations. The uppercase engineering notes in `docs/` remain repository-only records and are excluded from the public guide build.

Build locally:

```bash
python3 -m venv .venv
.venv/bin/pip install -r docs/requirements.txt
.venv/bin/sphinx-build -W --keep-going -b html docs docs/_build/html
```

Open `docs/_build/html/index.html`. The **Android documentation** workflow checks docs on relevant pushes to main and pull requests, and saves an HTML artifact.

To publish it with GitHub Pages:

1. Set repository **Settings → Pages → Source → GitHub Actions**.
2. Add an Actions **repository variable** named `ENABLE_GITHUB_PAGES` with the value `true`.
3. Run **Android documentation** manually on `main`, or push a docs change there.

The configured site address is `https://h-bombmxpwr.github.io/SteadyAndroid/`. It becomes available after Pages is enabled and a deployment succeeds. PR builds never deploy. Add new guides to the `toctree` in `docs/index.md` and keep links relative.

Workflow reference: [GitHub's Gradle guide](https://docs.github.com/en/actions/tutorials/build-and-test-code/java-with-gradle) and [Android command-line builds](https://developer.android.com/build/building-cmdline).
