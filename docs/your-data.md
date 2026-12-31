---
title: Your data & privacy
summary: Android storage, protected photos, manual backups, optional network requests and iPhone import.
---

# Your data & privacy

{.lede}
Your journal lives in Steady's private Android app storage. No account is required. [Friends](friends.md) is the one part with a server, and it is off until you turn it on. Optional integrations send the inputs needed for the feature you choose.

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
| Friends, if you turn it on | Encrypted messages, photos and progress, plus what is listed under [Friends](#friends) below | steady.hxr.life |
| Notifications from friends | A signal to wake the app, with the message still encrypted | Google Firebase Cloud Messaging |
| Health Connect write | Permitted weight, water, energy/protein and workout records | Android Health Connect on your device |
| Export / share | The file you selected, with the optional contents you enabled | The app or storage destination you choose |

Opening an external recipe source or exercise link also contacts that site's provider. Network providers receive ordinary connection information such as your IP address.

## Friends

What you share is encrypted on your phone, and only the friends it's for can open it. The server can't read your name, messages, photos, goals or workouts. To pass things on, it does know:

- a random ID and the public keys for each of your phones, and whether each is an iPhone or Android
- who is friends with whom, who is in which group, and who you've blocked
- when things were sent, how big they were, and what sort they were, such as a message or a nudge
- how far you've read in each conversation
- the address Google or Apple gives your phone for notifications, and which kinds you want

Feedback you write to us, and anything you report, can be read by us so we can answer it. Messages, photos and posts are deleted after 90 days. **Turn off Friends** deletes everything the server has about you.

Cycle logs and progress photos are not included in AI, Friends or Health Connect requests. They can be included in an explicit backup export after unlocking; both export switches start off.

## Backups

Open **Settings → Backup, import & erase → Export backup**. Choose whether to include photos and cycle data, optionally set a password, and save the file using Android's document picker.

A password protects the archive, and only an archive with one includes the key to your Friends. Without one, anyone who obtains it can read its contents. Keep the password separately; the app cannot recover it.

Backups do not carry your AI key, PIN, Health Connect grants or reminder choices. Set those up again after restoring. Import displays a preview and asks before replacing the journal; it is not a merge operation.

## Moving from iPhone

The same import screen accepts supported Steady iPhone JSON backups. Set the **iPhone backup time zone** to the zone used when that backup was made, so midnight dates do not shift.

Read the preview's missing-data report before confirming. Older iPhone exports omit settings and some feature data, and the Android importer does not yet import the iPhone food-planning section. Keep the original backup and recheck mode, targets, privacy and integrations after importing. There is no automatic cross-device sync.

## Deleting data

**Erase everything on this phone** removes the journal, photos, recipes, plans, reminders, settings, AI key and PIN. If Friends is on and this is your only phone, it also deletes everything the Friends server has. Uninstalling or clearing Android app storage also removes local data. Exported files and records already written to Health Connect are separate copies; manage those at their destinations.

{.next}
Next: [Privacy policy →](privacy-policy.md)
