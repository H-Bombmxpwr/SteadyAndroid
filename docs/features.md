---
title: Features
summary: Everything Steady does, in one place — logging, goals, training, stats, and Android integrations.
---

# Features

{.lede}
The Android port’s features, grouped by what you would use them for. Some iPhone features are still being ported; the limits are called out below.

## Three apps in one

Setup's first question is what you're here for, and the answer changes the app — see [Modes](modes.md).

- **Weight loss** — an adaptive calorie budget, a smoothed weight trend, and a goal date.
- **Athlete** — today's training session leads, with the fuel built around it and carbs periodized to the day's load.
- **General health** — a day scored on how well you ate and how much you moved, with no number to chase.

You can switch modes at any time without losing anything you've logged.

## Your daily goals

- **Pick your goals** — calories, protein, water, a progress photo, your scheduled workout, and supplements. Switch off the ones you don't care about; everything else (score, streak and calendar) only counts what's on.
- **Streak your way** — a day counts when you *meet at least one goal* (the default), *meet all of them*, or *log anything at all*.
- **Backfill any day** — open the calendar, tap any past day (even from before you installed the app) and log it. Streaks and stats pick it up.
- **Daily targets that adapt** — the [calorie budget](calorie-budget.md) learns your real burn rate from what you eat versus how your weight trend moves.

## Food

See [Food logging](food-logging.md) and [AI features](ai-features.md).

- **Six ways to log** — describe a meal in a sentence, photograph the plate, paste a recipe link, scan a barcode, search Open Food Facts, or re-log a saved meal.
- **A full nutrition panel** on every food, with calorie-density colours and a daily nutrition report.
- **A day plan** — meals and training laid out on the clock, adjusting when the day starts late, a meal gets skipped, or one meal is the big one.

## Workouts

See [Workouts & fueling](workouts-and-fueling.md).

- **873 exercises** with step-by-step instructions and start/finish photos — or **build your own** when yours isn't there, with your own photo and steps.
- **A workout builder** with sets, reps, and weight, and set-by-set logging.
- **Progressive overload** — each exercise suggests the next step from your last session. Set a **rep range** (say 8–12) for double progression: add reps until every set hits the top, then add weight and drop back to the bottom. **Level Up** a whole workout at once, updating it or saving a heavier copy.
- **A weekly schedule**, including a built-in **Rest Day** you can put on any day.
- **Day-of changes** — check off a scheduled workout, call one off, delete a series, mark *I'm skipping today*, or **push everything back a day** (just today, the rest of the week, or every week from now on).
- **Fueling** — carbs per hour, fluids, sodium, and recovery around each session; training days add their burn back to the budget.

## Athlete tools

- **TrainingPeaks import** — your planned sessions, with type and intensity read from the plan.
- **Sweat testing** and **weather-aware hydration** from your own measured sweat rate and the local heat index.
- **Carb periodization** to each day's training load.

## Meal planning

See [Meal planning & prep](meal-planning.md): manual recipes and meal plans, prep and leftovers, grocery lists and purchase history. Planning and cooking never count as eating until you log the portion.

## Friends

[Friends](friends.md) on Android or iPhone see your goals and streak, message you, race through the week, run challenges, plan sessions with you and, if you agree, coach you. Everything shared is end-to-end encrypted.

## Tracking and stats

See [Tracking & stats](tracking-and-stats.md).

- **Weight, water, fasting, supplements, measurements, blood work**, and **cycle tracking** (on-device only, protected by biometrics).
- **Health Connect** imports weight and workouts on request. Sleep reading exists in the gateway, but the dashboard integration is incomplete.
- **Charts for everything** over today, 7 days, 30 days, 90 days, the year so far, all time.
- **Protected progress photos**, side-by-side compare, and an on-device timelapse.

## On your Android phone

See [Integrations](integrations.md).

- **Health Connect** with explicit import/write actions for supported records and per-category permissions.
- **Today, Protein and Groceries home-screen widgets**, built with Glance.
- **Launcher shortcuts**, local reminders and an optional ongoing status notification.
- **Five accent palettes** in light, dark or system appearance.
- **Android biometrics and a backup PIN** for protected areas.

## Still being ported

The current build does not include system-calendar export, complete AI meal planning and coaching screens, live recipe feeds, or the Month in Review poster. Android uses its own widgets and notifications rather than Siri, WidgetKit or Dynamic Island. Device-level checks for camera, biometrics, Health Connect, reminders and widgets are still listed as pending in the repository’s `docs/BUILD_STATUS.md`.

## Private by design

No account, no analytics and no advertising. The only Steady server is the one behind Friends, which is off until you turn it on and can't read what you share. What does leave your phone — and when — is all on one page: [Your data & privacy](your-data.md).

Requires **Android 9 or later**. [Install a signed APK](getting-started.md).

{.next}
Next: [Modes →](modes.md)
