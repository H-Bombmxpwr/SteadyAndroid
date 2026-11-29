---
title: Your data & privacy
summary: Android storage, protected photos, manual backups, optional network requests and iPhone import.
---

# Your data & privacy

{.lede}
Your journal lives in Steady's private Android app storage. No account is required. Optional integrations send the inputs needed for the feature you choose.

## Where your data lives

Food, weight, workouts, recipes and plans are stored locally with Room. Preferences use DataStore. Progress photos stay in the app's private files rather than appearing automatically in your photo gallery.

Android automatic cloud backup and device transfer are disabled for this app. **Export a backup yourself** before replacing your phone, clearing app storage or uninstalling. Installing a newer APK with the same signing key and package keeps your existing data.

## Progress photos and private areas

Open photos from Calendar. The gallery supports viewing, comparison and on-device timelapse generation. Photo and cycle locks use Android biometrics with an optional backup PIN; configure them under **Settings → Privacy & locks**. Protected areas re-lock when the app backgrounds. Secure-window protection is used for private screens.

Sharing a photo, video or backup is a deliberate export. The destination you choose then has its own copy.

## What leaves the phone

| Feature you use | Information sent | Destination |
|---|---|---|
| AI food estimate | Meal text, selected food image, notes or recipe URL | Google Gemini, or the owner-configured proxy for that build |
| Food search / barcode lookup | Search words or barcode | Open Food Facts |
| Training feed sync | Request to your saved private calendar URL | The feed's provider |
| Fetch current weather | Coordinates rounded to two decimal places | Open-Meteo |
| Health Connect write | Permitted weight, water, energy/protein and workout records | Android Health Connect on your device |
| Export / share | The file you selected, with the optional contents you enabled | The app or storage destination you choose |

Opening an external recipe source, exercise link or support page also contacts that site's provider. Network providers receive ordinary connection information such as your IP address. There is no Friends sharing in this build.

Cycle logs and progress photos are not included in AI or Health Connect requests. They can be included in an explicit backup export after unlocking; both export switches start off.

## Backups

Open **Settings → Backup, import & erase → Export backup**. Choose whether to include photos and cycle data, optionally set a password, and save the file using Android's document picker.

A password protects the archive. Without one, anyone who obtains it can read its contents. Keep the password separately; the app cannot recover it.

Backups do not carry your AI key, PIN, Health Connect grants or reminder choices. Set those up again after restoring. Import displays a preview and asks before replacing the journal; it is not a merge operation.

## Moving from iPhone

The same import screen accepts supported Steady iPhone JSON backups. Set the **iPhone backup time zone** to the zone used when that backup was made, so midnight dates do not shift.

Read the preview's missing-data report before confirming. Older iPhone exports omit settings and some feature data, and the Android importer does not yet import the iPhone food-planning section. Keep the original backup and recheck mode, targets, privacy and integrations after importing. There is no automatic cross-device sync.

## Deleting data

**Erase everything on this phone** removes the journal, photos, recipes, plans, reminders, settings, AI key and PIN. Uninstalling or clearing Android app storage also removes local data. Exported files and records already written to Health Connect are separate copies; manage those at their destinations.

{.next}
Next: [Support & FAQ →](support.md)
