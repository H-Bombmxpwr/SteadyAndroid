---
title: Support & FAQ
summary: Android installation, signing, AI, Health Connect, backups and troubleshooting.
---

# Support & FAQ

Contact [hunter.baisden@gmail.com](mailto:hunter.baisden@gmail.com), or open an issue in the [Android repository](https://github.com/H-Bombmxpwr/SteadyAndroid/issues). Include your phone model, Android version, Steady version, steps to reproduce, expected result and actual result. Do not attach API keys or private backups.

## Installation and updates

**Where do I download it?** Open a successful [Signed Android APK run](https://github.com/H-Bombmxpwr/SteadyAndroid/actions/workflows/android-apk.yml), download its artifact and unzip it. Install the `.apk`, not the ZIP. GitHub sign-in is required to download Actions artifacts; the owner can share the APK directly.

**App not installed / update rejected:** confirm Android 9 or newer, a complete download and enough storage. An update must use the same signing key and package and a compatible version code. Export your data before considering an uninstall. The debug app is a separate package and does not update the release app.

**Android blocked this source:** allow the specific app opening the APK under **Install unknown apps**. You can revoke this after installation. Obtain the file from a source you trust and review any Play Protect message before proceeding.

**No account?** Correct. The local tracker has no sign-up. Friends is not available yet.

## Food and AI

**AI does nothing:** open **Settings → AI & estimates**, paste your complete Gemini key and use **Save & test**. There is no bundled fallback key. Check the connection and the quota for your Google account.

**The calories look wrong:** check the portion assumption and serving count, then edit the food. Grounded estimates still need review. Database searches and barcodes depend on the community-maintained Open Food Facts catalog.

**A recipe link fails:** paste the ingredients into Describe instead. Some websites and videos do not expose usable recipe content.

**A barcode fails:** allow camera access, improve lighting and hold the package steady. Search or enter the item manually if it is not in the database.

## Health Connect

**Weight or workouts are missing:** open **Settings → Health Connect**, review permissions and tap **Import last 30 days**. Imports are manual. First confirm the source app wrote the data to Health Connect.

**Steps or sleep are incomplete:** the gateway can read them, but the full dashboard integration is still in progress. Do not expect all iPhone Health screens to be present.

**Duplicate workouts:** repeated import of the same record should be deduplicated. Two source apps can create different records for the same activity. Include the sources in a bug report.

## Widgets and reminders

Open Steady to refresh the home-screen widgets; if necessary, remove and add the widget again. Launcher behavior varies. For reminders, check Android's notification permission and **Settings → Reminders & status** in Steady. Battery restrictions may delay delivery.

The ongoing status notification is optional. Android does not use the iPhone Dynamic Island, Siri or WidgetKit implementation.

## Progress and streaks

Streaks are recomputed from your logs. Backfilling a date reconnects it only when that day meets your chosen rule: at least one goal, all goals, or any logging. Check **Settings → Daily goals & streak**.

Daily weight fluctuates. The trend helps you compare a longer span; see [Your calorie budget](calorie-budget.md) for how the app computes it.

## Backups and privacy

**Is there automatic backup?** No. Export manually from **Settings → Backup, import & erase**. Android automatic backup and transfer are disabled.

**Can I import from iPhone?** Supported JSON exports can be imported after reviewing the missing-data report and selecting the original time zone. Some settings and planning data do not transfer. Keep the original backup.

**What leaves the phone?** See [Your data & privacy](your-data.md) and the [privacy policy](privacy-policy.md). AI estimates, food lookups, feed sync and weather make requests only for their relevant features. Protected photos and cycle logs can leave in a backup only when explicitly included.
