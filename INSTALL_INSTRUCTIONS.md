# Installing Steady on your Android phone

Steady is a private nutrition, workout and health tracker. Your journal lives on your phone — no account needed. Optional network features are described in the [privacy guide](docs/your-data.md).

**You need:** an Android phone running Android 9 or newer, and a signed Steady `.apk` file.

## 1. Get the file onto your phone

Download an artifact from a successful [Signed Android APK run](https://github.com/H-Bombmxpwr/SteadyAndroid/actions/workflows/android-apk.yml), unzip it, and save the `.apk` to your phone. GitHub requires sign-in to download artifacts. You can also receive the extracted APK directly from the owner via email, Messages or Drive.

## 2. Install it

1. Open the Steady `.apk` file (tap it in your notifications, your Downloads folder, or the **Files** app).
2. If you see **"For your security, your phone is not allowed to install unknown apps from this source"**:
   - Tap **Settings** in that message.
   - Turn on **Allow from this source**.
   - Press back.
3. Tap **Install**.
4. Review any **Google Play Protect** message and confirm that the APK came from the owner or this repository’s successful build before continuing.
5. Tap **Open**, or find **Steady** in your app drawer.

Once it's installed, you can turn "Allow from this source" back off if you like.

## 3. First launch

Setup asks a few questions so it can work out your targets:

1. **How you'll use it:** Weight Loss, Athlete, or General Health. You can switch any time in Settings.
2. **About you:** birth year, sex, height and activity level. These are only used to estimate your calorie needs.
3. **Goals and hydration:** your current weight (and, for Weight Loss, a goal weight and pace).
4. **AI Assist (optional, but recommended):** see the next section.
5. **Privacy:** you can set an optional backup PIN for the locked areas (progress photos, cycle log).

## 4. Turning on AI food logging

AI lets you describe a meal in words, photograph your plate, or paste a recipe link, and get the calories and nutrition automatically. It uses your own Google Gemini key:

1. On the **AI Assist** screen, tap **Open Google AI Studio**.
2. Sign in with any Google account.
3. Tap **Get API key**, then **Create API key**. Any project is fine.
4. Copy the key it shows you (a long string of letters and numbers).
5. Go back to Steady, tap the clipboard icon (or paste into the box), then tap **Save & test**.

When you see **"Key saved and working"**, you're done. If you skip this step, a card on the dashboard will offer it again, and it's also in **Settings → AI & estimates**.

Your key is stored encrypted on your phone only. Manual entries, workouts and stats work offline without it. Food search and barcode lookup also work without a Gemini key, but need an internet connection.

## 5. Getting around

The bottom bar has five tabs:

- **Dashboard:** today at a glance, plus quick buttons for water, food and workouts.
- **Day Plan:** when and how much to eat today, built around your workouts. The **Food** button opens meal planning, groceries and saved recipes.
- **Stats:** charts for weight, calories, protein, water and more.
- **Calendar:** see and fill in past days. **Photos** is here, and it's locked.
- **Workouts:** build workouts, start a program, set your weekly schedule, and log sets.

Settings is the gear icon at the top of the Dashboard.

**Widgets:** long-press your home screen → **Widgets** → **Steady** to add the Today, Protein or Groceries widget.

## Good to know

- **Your data stays on your phone.** It isn't uploaded or synced anywhere, and it isn't included in Google's automatic phone backup.
- **Make your own backups:** go to **Settings → Backup, import & erase → Export backup**, and keep the file somewhere safe (setting a password is recommended). **Uninstalling the app deletes everything** unless you've exported a backup.
- **Updates:** open a newer signed APK and tap **Update**. It must use the same signing key and a compatible version code to preserve your existing installation.
- **Not available yet:** the Friends feature.
- **Health Connect** (to import weight and workouts from compatible apps, with partial steps/sleep support) is optional: **Settings → Health Connect**.

## Troubleshooting

- **"App not installed":** make sure the download finished, and that you're on Android 9 or newer. A differently signed copy or older version code cannot update the installed app. Export a backup before considering an uninstall.
- **Can't find the file:** open the **Files** app and check **Downloads**.
- **The AI key test fails:** copy the whole key again, with no extra spaces, and check that you're connected to the internet.
