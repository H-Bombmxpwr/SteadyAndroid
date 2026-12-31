---
title: Getting started
summary: Installing Steady, setting up your plan, and what each permission is for.
---

# Getting started

{.lede}
Installing Steady, walking through onboarding, and understanding what each permission is actually used for.

## Installing

Steady for Android is distributed as a **signed APK** for Android 9 or newer.

1. Open the repository's [Signed Android APK workflow](https://github.com/H-Bombmxpwr/SteadyAndroid/actions/workflows/android-apk.yml).
2. Choose a successful run, download its **Steady-Android-…** artifact, and unzip it. GitHub requires sign-in to download Actions artifacts; you can also receive the extracted APK directly from the owner.
3. Transfer the `.apk` to your phone and open it in Files or Downloads.
4. If Android asks, allow **Install unknown apps** for the app opening the file, then tap **Install**. You can turn that permission off afterwards.
5. For later builds, tap **Update** over the installed app to preserve your data. Use an APK signed with the same key and a newer version code.

The ZIP also contains a SHA-256 checksum. See [Builds & downloads](ci-builds.md) for verification and owner setup. APKs do not have a TestFlight-style expiry; the GitHub download artifact is retained for 90 days, so keep any APK you need longer.

If Android rejects an update, **export a backup before considering an uninstall**. A differently signed APK cannot update the existing installation.

## Onboarding

The first launch walks through a short setup. Nothing here is permanent — every value can be changed later in **Settings**, and changing a goal never breaks your logged history.

**1 · How you'll use it.** Weight loss, athlete, or general health. This is the first question because it decides your dashboard, how your targets are worked out, and which of the questions below you're even asked. See [Modes](modes.md).

**2 · About you.** Age, height, current weight, and biological sex. These feed the Mifflin-St Jeor equation that estimates your starting metabolic rate. Choosing *Prefer not to say* uses the midpoint between the male and female formulas.

**3 · Activity level.** Roughly how much you move outside of workouts. This multiplies your BMR into a starting daily burn estimate. Don't agonize over it — the app corrects this number itself once you've logged for a couple of weeks.

**4 · Your goal.** Target weight and how fast you want to get there, in pounds per week. Steady shows the resulting daily calorie budget immediately, so you can see the trade-off between pace and how much you get to eat before committing. *Athlete mode* asks about your training and your sweat rate instead, and *general health* asks only for your current weight — neither has a goal weight.

**5 · Hydration.** Your daily water goal and the size of the bottle or glass you usually drink from, so logging water is one tap rather than typing an amount.

**6 · AI key** *(optional)*. Add your own Google Gemini key to enable AI food logging. No shared API key is bundled. Manual logging, saved foods and workouts work without it. See [AI features](ai-features.md).

**7 · Photo privacy.** Protect progress photos and cycle tracking with Android biometrics and an optional backup PIN. Recommended on — see [Your data & privacy](your-data.md).

Your week starts empty. When you're ready, build your workouts in the [Workouts tab](workouts-and-fueling.md) and add them to your weekly schedule — the Day Plan only ever shows workouts you've put there, with the same name and time.

### Units

**Settings → Appearance → Units** has one switch, **US** or **Metric**, for everything: recipes and groceries, weight, height, distance, water and temperature. You can still change any one of them underneath. What you've logged stays the same.

## Permissions

Permissions are optional and used for the feature you enable.

| Permission | What it's for |
|---|---|
| **Health Connect** | Import weight and workouts, read steps/sleep, and export your logged weight, water, calories/protein and workouts |
| **Camera** | Progress photos, food photos and barcode scanning |
| **Biometric authentication** | Unlock protected areas; a backup PIN is available |
| **Approximate location** | Fetch local weather when you ask in Training, weather & sweat |
| **Notifications** | Local reminders and the optional ongoing status notification |

Android's file picker handles backup import/export and selected photos. There is no calendar permission or calendar export in this build. Keyboard dictation depends on your Android keyboard; Steady does not provide Siri or an iOS speech service.

## Getting around

The five tabs are **Dashboard**, **Day Plan**, **Stats**, **Calendar**, and **Workouts**. The Dashboard gear opens Settings. Day Plan's **Food** menu opens planning, groceries and recipes; Calendar opens the protected photo area.

## Your first few days

The app is most useful once it has data to reason about, so the first week looks a little different from the rest:

- **Weigh in daily if you can.** Daily weight is noisy — water, salt, and timing move it pounds at a time — so Steady charts a smoothed trend line rather than reacting to any single morning. It needs a handful of readings before that trend means anything.
- **Log food even when it's ugly.** A rough estimate beats a blank day. The adaptive budget needs about two weeks of logs before it starts correcting your burn rate, and it only counts days you actually logged.
- **Don't chase the daily number.** One day over budget changes almost nothing. The weekly average is what moves the scale.

After roughly two weeks of consistent logging, Steady switches from *estimating* your metabolism to *measuring* it. That's when the budget starts getting personal — see [Your calorie budget](calorie-budget.md).

{.next}
Next: [Your calorie budget →](calorie-budget.md)
