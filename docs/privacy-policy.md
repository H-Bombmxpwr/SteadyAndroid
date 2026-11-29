---
title: Privacy policy
summary: Privacy practices of the current Steady for Android build.
---

# Privacy policy

Effective date: **November 29, 2026**. This page covers **Steady for Android**, not the separate iPhone app.

## Local journal

Steady stores your journal, profile, food, weight, training, planning data and progress photos in its private Android app storage. It does not require a Steady account. The current build has no advertising or analytics service and no working Friends backend.

Android automatic cloud backup and device transfer are disabled. You control manual exports and imports. Uninstalling or clearing app storage deletes the local copy.

## Optional network requests

**AI estimates:** using Describe, food-photo analysis or recipe-link analysis sends the supplied text, selected food photo, notes or URL to Google Gemini. The app does not bundle a shared key. A user key is stored encrypted on the device. If the owner configures an AI proxy for a particular build, requests routed through it are received by that service as well. Google's handling of requests follows its [API terms](https://developers.google.com/terms) and [privacy policy](https://policies.google.com/privacy).

**Food search:** search words and barcode numbers go to [Open Food Facts](https://world.openfoodfacts.org/) to retrieve nutrition data.

**Training plans:** syncing reads the private iCalendar URL you supply. Your Steady journal is not uploaded to that provider. The private URL remains sensitive; disconnect it or revoke it with the provider to stop access.

**Weather:** asking for current conditions sends approximate coordinates, rounded to two decimal places, to [Open-Meteo](https://open-meteo.com/). Manual temperature and humidity entry avoids that request. The app does not use background location access.

**External links:** opening recipe sources, exercise resources or other web links contacts their providers. Network services receive ordinary connection information, including the requesting IP address. Their handling of it follows their own policies.

## Health Connect

With your permission, Steady reads weight, steps, sleep and exercise records, and writes its own weight, hydration, nutrition energy/protein and exercise records. The current user flow runs import/export when you request it in Settings; it does not perform background sync.

Health Connect data is used for your tracking features, not advertising. Steady does not send Health Connect records to AI services. Cycle data, photos and lab records are not written to Health Connect. You can review or revoke access in Android's Health Connect settings and manage records already exported there.

## Protected areas

Progress photos and cycle tracking can be protected with Android biometrics and a backup PIN. Private areas re-lock when the app backgrounds. The cycle log is not automatically transmitted to a server, AI or Health Connect.

Manual backup exports exclude photos and cycle data by default. If you explicitly enable either inclusion and unlock, the resulting file contains that data.

## Permissions

Camera access supports photos and barcode scanning. Approximate location supports requested weather lookups. Notification access supports reminders and optional ongoing status. Biometric authentication unlocks protected areas. Health Connect has per-category permissions. Android document and photo pickers handle selected imports and exports.

Declining an optional permission leaves other tracking features available.

## Exports, deletion and retention

You choose where exported files go. A password-protected backup is available; without a password, the file's contents are readable by anyone who obtains it. AI keys, PINs and permission grants are excluded from backups.

Erase the local journal in **Settings → Backup, import & erase**, or uninstall the app. Files you exported and records you wrote to Health Connect remain at their destinations until you remove them there. Optional network providers' retention practices are governed by their own policies.

## Changes and contact

Updates to these practices will be reflected here with a revised date. Questions: [hunter.baisden@gmail.com](mailto:hunter.baisden@gmail.com).
