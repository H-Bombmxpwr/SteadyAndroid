# Steady for Android

Native Kotlin + Jetpack Compose port of the Steady iPhone app (Xcode project `75`, read-only source at
`/Users/hunter/Swift/75`, revision `53eab913d5756b650a652f2274e07daa2c8685b3`).

Local-first nutrition, training, meal-planning and health tracker with three modes (Weight Loss, Athlete,
General Health) and five tabs (Dashboard, Day Plan, Stats, Calendar, Workouts).

## Give it to a friend (sideload)

1. Send `dist/Steady-1.0.0.apk` (SHA-256 in `dist/Steady-1.0.0.apk.sha256`).
2. On their Android phone (Android 9 or newer): open the file → allow "Install unknown apps" for the app they
   opened it from (Files, Gmail, Drive…) → Install. Play Protect may warn that the app is from an unknown
   developer; that's expected for apps not from the Play Store.
3. Updates: build a newer `versionCode` signed with the **same** key (`keystore/steady-release.jks` +
   `keystore.properties`). Back both up — a lost key means friends must uninstall (losing local data unless they
   export a backup first) to install a newly-signed build.

Everything works offline with no account. Optional: AI food estimates need the user's own free Gemini key
(Settings → AI & estimates). Friends is not available in this build (needs a backend — see `docs/OWNER_SETUP.md`).

## Build

```
export JAVA_HOME=/opt/homebrew/opt/openjdk@21          # brew install openjdk@21
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools   # brew install --cask android-commandlinetools
./gradlew :domain:test :app:testDebugUnitTest            # 198 + 2 JVM tests
./gradlew :app:assembleDebug                             # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleRelease                           # signed if keystore.properties exists
./gradlew :app:bundleRelease                             # AAB for Play (owner setup required to upload)
```

## Layout

- `domain/` — pure Kotlin/JVM. Every engine ported from `Shared/` and `Services/` with an injected `TimeContext`
  (clock, zone, week start) and Swift-compatible rounding. All source unit tests that don't need UI or AI are
  ported here.
- `app/` — Android: Room (one table per source model), single transactional mutation path
  (`SteadyRepository.mutate`), Compose UI, Health Connect, CameraX/ML Kit, Glance widgets, reminders, backup.
- `docs/` — parity matrix, data model map, decisions, build status, owner setup, resume checkpoint, iOS plans.
- `backend/` — reserved for the Friends Firebase backend (not yet implemented — see docs/RESUME.md).
