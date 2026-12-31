# Steady for Android

**A private, local-first nutrition and fitness tracker — adapted from Steady for iPhone.**

`Android 9+` · `Kotlin` · `Jetpack Compose` · `Room` · `Health Connect` · `Glance`

Three modes — **Weight Loss**, **Athlete**, and **General Health** — share food logging, an adaptive calorie budget, workout programming, training fuel, meal planning, groceries and progress tracking. The five tabs are Dashboard, Day Plan, Stats, Calendar and Workouts.

## Download a signed APK

Every push to `main` triggers [Signed Android APK](https://github.com/H-Bombmxpwr/SteadyAndroid/actions/workflows/android-apk.yml). Open a successful run, download the **Steady-Android-RUN-SHA** artifact, unzip it, and install the APK on Android 9 or newer. Each artifact includes a SHA-256 checksum and is retained for 90 days. GitHub sign-in is needed to download artifacts; the extracted APK can be shared directly.

**Owner: configure the four signing secrets once** using [Builds & downloads](docs/ci-builds.md#one-time-signing-setup). CI uses the existing release key and increasing version codes so updates preserve installed users' data. A missing signing secret fails the build rather than producing an unsigned download.

See [installation instructions](INSTALL_INSTRUCTIONS.md) for phone setup. Local APKs can still be built with the ignored `keystore.properties`; keep the key and passwords backed up privately.

## Highlights

- **Adaptive targets** from intake and weight trends, plus training-day calories and hydration.
- **Food logging** by description, photo, recipe link, barcode, database search, saved food or manual entry. Gemini needs your own key; manual logging works offline, while food search and barcode lookup need a connection.
- **Workout builder** with 873 bundled exercises, templates, set logging and progressive overload.
- **Athlete tools** for TrainingPeaks/iCalendar imports, sweat tests, weather and training fuel.
- **Manual meal planning** with recipes, prep, leftovers, groceries and purchase history.
- **Android integrations**: Health Connect import/write controls, home-screen widgets, launcher shortcuts and local reminders.
- **Privacy**: local storage, optional biometrics/PIN, and manual backups with optional password protection. Android automatic backup is disabled.

System-calendar export, complete AI planning/coaching and the Month in Review poster are not available yet. The [parity matrix](docs/FEATURE_PARITY.md) and [build status](docs/BUILD_STATUS.md) record implementation and device-verification limits.

## Documentation

Start at [the Android guide](docs/index.md): [modes](docs/modes.md), [getting started](docs/getting-started.md), [food logging](docs/food-logging.md), [meal planning](docs/meal-planning.md), [AI setup](docs/ai-features.md), [workouts](docs/workouts-and-fueling.md), [integrations](docs/integrations.md) and [privacy](docs/your-data.md).

The Sphinx site reuses the layout and guides from `75/docs`, adapted for Android. Its workflow builds an HTML artifact and can publish to GitHub Pages after the [one-time Pages setup](docs/ci-builds.md#documentation-site).

```bash
python3 -m venv .venv
.venv/bin/pip install -r docs/requirements.txt
.venv/bin/sphinx-build -W --keep-going -b html docs docs/_build/html
```

## Build

Use JDK 21, Android SDK platform `android-37.2`, Build Tools `37.0.0`, and the committed Gradle wrapper. Set `ANDROID_HOME` or an ignored `local.properties` with `sdk.dir`.

```bash
./gradlew :domain:test :app:testDebugUnitTest
./gradlew :app:assembleDebug
./gradlew --no-configuration-cache :app:assembleRelease -Psteady.requireReleaseSigning=true
./gradlew --no-configuration-cache :app:bundleRelease -Psteady.requireReleaseSigning=true
```

APKs are written under `app/build/outputs/apk/`. Release signing uses environment variables in CI and `keystore.properties` locally. For local updates over a CI build, pass a higher `-Psteady.versionCode=…`; see [versioning](docs/ci-builds.md#versions-and-local-builds). Google Play setup is separate; see [Owner setup](docs/OWNER_SETUP.md).

## Layout

- `domain/` — pure Kotlin engines, models and tests; explicit clock, time zone and Swift-compatible rounding.
- `app/` — Compose UI, Room persistence, Android integrations and backups. `SteadyRepository.mutate` is the transactional mutation path.
- `docs/` — Android user guides and theme, alongside the existing uppercase engineering records.
- `.github/workflows/` — signed APK builds and documentation checks/optional Pages deployment.
- `friends/` — end-to-end encrypted Friends: keys, sealing, and syncing with SteadyServer.

The iPhone source remains the separate `75` project (port baseline `53eab913d5756b650a652f2274e07daa2c8685b3`). See [data model mapping](docs/DATA_MODEL_MAP.md), [decisions](docs/DECISIONS.md), [iPhone import gaps](docs/IOS_EXPORT_GAPS.md), and [resume notes](docs/RESUME.md).
