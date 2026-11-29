# Owner setup (only what needs you)

## Signing key (done locally — back it up)
`keystore/steady-release.jks` + `keystore.properties` were generated on this Mac (RSA 4096, 30 years). Both are
gitignored. Copy them somewhere safe (password manager / encrypted drive). Every update to the APK you shared must
be signed with this key. For Google Play, enroll in Play App Signing and use this as the upload key (or create a
separate upload key).

## GitHub Actions signing and docs

See [Builds & downloads](ci-builds.md) for the four repository signing secrets, per-push APK downloads, CI version codes, and optional GitHub Pages setup. Use the existing local key; do not generate a replacement for CI.

## Sharing with a friend
Send `dist/Steady-1.0.0.apk`. They enable "Install unknown apps" for the app they open it from. To update: use a successful signed CI build, or build locally with `-Psteady.versionCode=…` higher than the installed code and `-Psteady.requireReleaseSigning=true`, then send the new APK (same key).

## AI (optional)
Each user can paste their own free key (aistudio.google.com → Get API key) in Settings → AI & estimates.
Owner-funded AI: deploy a proxy that forwards `POST /v1/generate?model=…` bodies to Gemini with your server-side key,
budgets and abuse limits, then build with `./gradlew :app:assembleRelease -Psteady.aiProxyUrl=https://your-proxy`.
Never put a raw API key in the APK.

## Friends (not built yet)
Needs: a Firebase project (Auth email/password, Firestore, Functions, Storage, FCM), the Android app registered with
package `com.hunter.steady.android` + your signing SHA-256, `google-services.json` in `app/`, and an HTTPS domain for
invite App Links (`/.well-known/assetlinks.json`). Billing (Blaze) is required for Functions.

## Weather
Open-Meteo's free endpoint is non-commercial. For a commercial Play release, buy an Open-Meteo plan or swap the
provider in `platform/Services.kt`.

## Google Play (when you want it)
Developer account, privacy policy URL, Data safety form (health data, local-only, optional Gemini/Open Food Facts/
Open-Meteo network calls), Health apps declaration for Health Connect permissions, closed testing track.
`./gradlew :app:bundleRelease` produces the AAB.
