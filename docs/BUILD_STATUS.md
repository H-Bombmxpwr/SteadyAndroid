# Build status — 2026-11-29

Environment: macOS (Apple Silicon), JDK 21.0.13 (brew openjdk@21), Android cmdline-tools (brew cask),
platforms android-37.0 / 37.2, build-tools 37.0.0, emulator + `system-images;android-36;google_apis;arm64-v8a`.

| Command | Result |
|---|---|
| `./gradlew :domain:test` | **198 tests, 0 failures** |
| `./gradlew :app:testDebugUnitTest` | **2 tests, 0 failures** (GraphMapper round-trip of all 26 tables) |
| `./gradlew :app:assembleDebug` | OK — `app/build/outputs/apk/debug/app-debug.apk` (~118 MB, unminified) |
| `./gradlew :app:assembleRelease` | OK, R8-minified, signed with local key — `dist/Steady-1.0.0.apk` (30.8 MB) |
| `apksigner verify` | Verifies (APK Signature Scheme v2); minSdk 28, targetSdk 37 |
| SHA-256 | see `dist/Steady-1.0.0.apk.sha256` |
| lint, `connectedDebugAndroidTest` | **not run** (no instrumented tests written yet) |
| Backend emulator tests | **not run** (backend not implemented) |

## Manual emulator verification (Android 16 / API 36 AVD)

Debug build: onboarding (weight loss) → dashboard budget 2474 ✓ → water +8 ×2 persisted ✓ → custom food 650 cal ✓
(goal ring met, 25%) → all five tabs render ✓ → force-stop + relaunch: data intact ✓ → no FATAL in logcat.
Found & fixed: keyboard covered onboarding's Continue (added IME insets).

Release (minified) build: athlete onboarding → athlete dashboard 1866 cal / 222 g carbs / 140 g protein / 46 g fat ✓
→ live Open Food Facts search with ranking ✓ → recipe → plan breakfast → Log → dashboard counts it once ✓ → no crashes.

Not verified on a device: camera/barcode, photo capture/timelapse, biometric prompt, Health Connect, widgets on a
launcher, reminders under Doze, Gemini calls (no key), TrainingPeaks live feed.
