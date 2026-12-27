---
title: Integrations
summary: Health Connect, TrainingPeaks, Open-Meteo weather, Android widgets, shortcuts and reminders.
---

# Integrations

{.lede}
How Steady connects to your Android phone, training plan and home screen.

## TrainingPeaks

In athlete mode, Steady can read a private iCalendar training feed, so your planned sessions drive the day's fuel.

1. Get your private calendar-sync URL from TrainingPeaks on the web.
2. Open **Workouts → Dated plan** and paste the URL.
3. Use **Sync now** to fetch and reconcile the plan. You can also import a downloaded `.ics` file.

Treat the link like a password: anyone holding it may be able to read your training calendar. Disconnect it in Steady or regenerate the link with the provider to revoke access.

Each session brings its name, date, start time, duration and TSS where available. Steady infers the type and intensity, skips rest-day entries, and updates moved sessions instead of adding duplicates. Removed sessions are reconciled; manually entered sessions are preserved. Imported sessions take precedence over the recurring schedule for the days they cover.

This is a one-way read. Steady does not upload your logs to TrainingPeaks. The Android UI provides explicit sync; do not rely on the iPhone app's refresh schedule.

## Weather

In **Settings → Training, weather & sweat**, enter temperature and humidity yourself, or tap **Fetch current conditions** and grant approximate location access.

Android uses **Open-Meteo**, with coordinates rounded to two decimal places before sending. The result is cached briefly in memory. Manual conditions take precedence. Weather scales fluid and sodium guidance; it does not change carbohydrate targets.

There is no WeatherKit dependency or background location tracking. Manual entry works without a weather request.

## Health Connect

Open **Settings → Health Connect**, connect, and choose which data types to allow. If the provider is unavailable or needs an update, the app reports that state.

| Action | What it does |
|---|---|
| **Import last 30 days** | Imports permitted weight and exercise records, and reports today's steps where available |
| **Write last 30 days** | Writes Steady-authored weight, hydration, nutrition energy/protein, and workouts |
| **Review permissions** | Lets you adjust Health Connect access |

Importing runs when you tap; there is no background sync. The gateway can read sleep, but the sleep dashboard is not fully connected yet. Cycle data, progress photos and labs are never written to Health Connect.

Workouts are matched by record identifier so importing the same source record again does not add a second copy. Steady skips its own exported records when importing. External devices work only when their companion app writes the relevant records to Health Connect; there is no direct Garmin, Fitbit, Apple Watch or scale connection.

Use Android's Health Connect settings to revoke permissions or manage exported records. Availability depends on your Android version and device.

## Widgets

Long-press your home screen, choose **Widgets → Steady**, and add **Today**, **Protein** or **Groceries**. These are Android Glance home-screen widgets. Appearance and supported actions can be adjusted in **Settings → Appearance & widgets**.

Android and your launcher control background refresh. Open Steady to refresh its snapshot; remove and add a widget again if it remains stale. Grocery check-off inside the widget is not implemented yet.

## Launcher shortcuts

Long-press the app icon for supported shortcuts, including opening today and quick logging. These use Android launcher shortcuts and app links, rather than Siri. The available presentation depends on your launcher.

## Reminders and ongoing status

**Settings → Reminders & status** controls local reminders and an optional ongoing status notification. Allow notifications in Android settings if prompted. For on-time delivery, also tap **Allow on-time reminders** (Android's "Alarms & reminders" access); without it Android may hold them back, sometimes by an hour or so. Do Not Disturb silences reminders, and force-stopping Steady pauses them until you open it again.

The ongoing notification is the Android alternative to the iPhone Live Activity. It does not require a remote push server. Lock-screen visibility follows your Android notification settings.

## Calendar sync

Your workout schedule is available inside Steady. Writing it to the Android system calendar is **not implemented yet**.

{.next}
Next: [Your data & privacy →](your-data.md)
