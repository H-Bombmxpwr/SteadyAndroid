---
title: Privacy policy
summary: Privacy practices of the current Steady for Android build.
---

# Privacy policy

Effective date: **December 31, 2026**. This page covers **Steady for Android**, not the separate iPhone app.

## Local journal

Steady stores your journal, profile, food, weight, training, planning data and progress photos in its private Android app storage. It does not require a Steady account. There is no advertising or analytics service.

Android automatic cloud backup and device transfer are disabled. You control manual exports and imports. Uninstalling or clearing app storage deletes the local copy.

## Optional network requests

**AI estimates:** using Describe, food-photo analysis or recipe-link analysis sends the supplied text, selected food photo, notes or URL to Google Gemini. The app does not bundle a shared key. A user key is stored encrypted on the device. If the owner configures an AI proxy for a particular build, requests routed through it are received by that service as well. Google's handling of requests follows its [API terms](https://developers.google.com/terms) and [privacy policy](https://policies.google.com/privacy).

**Food search:** search words and barcode numbers go to [Open Food Facts](https://world.openfoodfacts.org/) to retrieve nutrition data.

**Training plans:** syncing reads the private iCalendar URL you supply. Your Steady journal is not uploaded to that provider. The private URL remains sensitive; disconnect it or revoke it with the provider to stop access.

**Weather:** asking for current conditions sends approximate coordinates, rounded to two decimal places, to [Open-Meteo](https://open-meteo.com/). Manual temperature and humidity entry avoids that request. The app does not use background location access.

**External links:** opening recipe sources, exercise resources or other web links contacts their providers. Network services receive ordinary connection information, including the requesting IP address. Their handling of it follows their own policies.

## Friends

Friends is off until you turn it on. It uses a server we run at steady.hxr.life, hosted by Railway in the United States.

**What we can't read.** Your name, photo, messages, pictures, posts, goals, streak, workouts, and anything you share with a coach are encrypted on your phone. Only the people you share them with hold the keys.

**What the server holds.** A random ID and public keys for you and each of your phones, whether each is an iPhone or Android, your list of friends, groups and blocked people, read positions, notification choices and the notification address Google or Apple gave your phone, the encrypted items themselves, and the time, size and kind of each. Requests also carry your IP address, which is used to limit abuse and is not stored with your account.

**Notifications.** Google's Firebase Cloud Messaging, or Apple's push service for a friend's iPhone, carries the signal that wakes the phone. The message inside stays encrypted. Firebase is not used for anything else.

**Coaching.** A friend you accept as a coach sees your training calendar and how the workouts they set went. Planned meals, food eaten, and sleep are shared only if you turn on each one. Sleep comes from Health Connect. You can turn these off or end coaching at any time.

**Steps and distance** are shared only with the people in a steps or distance challenge you started or joined, for its days.

**Reports and feedback.** If you report someone or write to us in the app, we receive what you send in readable form, and use it only to deal with that.

**How long.** Messages, photos and posts are deleted after 90 days. Turning off Friends deletes your account and everything in it from the server at once. Copies in our hosting backups go as those expire.

We don't sell or share any of this, or use it for advertising.

## Health Connect

With your permission, Steady reads weight, steps, sleep and exercise records, and writes its own weight, hydration, nutrition energy/protein and exercise records. The current user flow runs import/export when you request it in Settings; it does not perform background sync.

Health Connect data is used for your tracking features, not advertising. Steady does not send Health Connect records to AI services. Steps and sleep reach friends only as described under Friends. Cycle data, photos and lab records are not written to Health Connect. You can review or revoke access in Android's Health Connect settings and manage records already exported there.

## Protected areas

Progress photos and cycle tracking can be protected with Android biometrics and a backup PIN. Private areas re-lock when the app backgrounds. The cycle log is not automatically transmitted to a server, AI or Health Connect.

Manual backup exports exclude photos and cycle data by default. If you explicitly enable either inclusion and unlock, the resulting file contains that data.

## Permissions

Camera access supports photos, barcode scanning and friends' invite codes. Approximate location supports requested weather lookups. Notification access supports reminders, messages from friends and optional ongoing status. Biometric authentication unlocks protected areas. Health Connect has per-category permissions. Android document and photo pickers handle selected imports and exports.

Declining an optional permission leaves other tracking features available.

## Exports, deletion and retention

You choose where exported files go. A password-protected backup is available; without a password, the file's contents are readable by anyone who obtains it. AI keys, PINs and permission grants are excluded from backups. The key to your Friends is included only in a password-protected one.

Erase the local journal in **Settings → Backup, import & erase**, or uninstall the app. Files you exported and records you wrote to Health Connect remain at their destinations until you remove them there. Optional network providers' retention practices are governed by their own policies.

## Changes and contact

Updates to these practices will be reflected here with a revised date. Questions: [support@hxr.life](mailto:support@hxr.life).
