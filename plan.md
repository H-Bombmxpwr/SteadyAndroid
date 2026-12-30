# Catching Android up with iOS: what's left

Source: the iOS repo at `../75`, read only. Ported up to commit `d4326bc` (Dec 29, 2026), except for the items below.
iOS had uncommitted edits at the time (data refresh, HealthKit, sleep card, friends, stats). Those were left out. Start the
next pass with `git -C ../75 log --oneline d4326bc..`.

Friends between iOS and Android is on hold. Don't change friends code as part of this.

Nothing in this pass is committed yet. The database is at version 4, which hasn't been released, so its schema
(`app/schemas/.../4.json`) can still be extended. After a release, any new field needs version 5 and a migration.

## 1. Engine done and tested, screens missing

These work in `domain/` with ported tests, but there's nothing to tap yet.

- [ ] **Race goals, 5K to marathon** (iOS `d4326bc`)
  - Engine: `RaceEngine.kt`, `RacePlan.kt`, `RaceFood.kt`. Use `plan.setRace`, `rebuildRace`, `endRace`, `raceStatus`, `raceWarnings`.
  - Build the setup screen (iOS `Views/Athlete/RaceSetupView.swift`): distance, date, start time, finish or goal time, days a
    week, long run day, current running from `plan.runningNow`, and the "is there time?" check from `RaceEngine.check`.
  - Build the card, week bars and food plan (iOS `Views/Athlete/RaceViews.swift`).
  - `DashCard.RACE` exists but draws nothing and isn't in the athlete card list. See the `when (card)` in `Dashboards.kt`.
  - Calendar: flag on race day, let the horizon reach the race (it stops at 120 days), and a race note on the day and week.
  - Day Plan: race note with the food plan.
- [ ] **Edit a workout** (iOS `07d2271`)
  - Engine: `PlanEdits.kt`. Moving a calendar workout already keeps its link and survives a sync.
  - Needs an edit form that calls `plan.edit(session, date, WorkoutFacts(...), tc)`. iOS: `Views/Athlete/PlannedWorkoutFormView.swift`.
  - Needs "Use the calendar's version" (`plan.useCalendarVersion`) for `session.isEdited`, and a line when `session.calendarHas`
    is set, meaning the calendar moved it too.
  - `session.lengthUnknown` shows as "Length not given". Tapping it should ask for the length.
  - Drag marks on the Day Plan timeline (iOS `Views/Fuel/TimelineDrag.swift`).
- [ ] **Sweat test from the Day Plan** (iOS `026c379`): offer it in the workout's menu, in every mode, with fluid numbers.

## 2. Features not started

- [ ] Copy food to several days at once
- [ ] Workout fuel in Day Detail, and logging fuel during a workout from there
- [ ] A screen for imported sessions
- [ ] Recipe editor: create one by hand, and one editor for every recipe
- [ ] Recipe import that always leaves something to edit, even when the page can't be read
- [ ] Share a link from another app into Steady to import a recipe (`ACTION_SEND`)
- [ ] Recipe books
- [ ] iOS files to read first: `Services/FoodPlanning/RecipeDiscovery.swift`, `Services/FoodPlanning/SharedRecipes.swift`,
  `Views/Food/Planning/{RecipeBookViews,RecipeLibraryView,RecipeSheet}.swift`, `Views/Settings/ConnectionsView`,
  `Views/Workouts/PresetsView`

Probably skip: the full Intervals.icu sign-in (its calendar link works), and on-device AI meal descriptions (Android uses
its own text reading plus USDA instead).

Gaps from before this pass: AI multi-day planner, FoodBackup import, checking off groceries from the widget, calendar sync,
Month in Review poster, RSS recipe feeds.

## 3. Polish

- [ ] `values/themes.xml`: the launch background is light (`#F2F4F7`). The app is dark by default, so use `#0A0D13`.
- [ ] `colors.xml`: `launcher_bg` is unused
- [ ] Settings says "Protein at 1 g per lb" even for people using kilograms
- [ ] The lifting progression tip is red, which looks like an error
- [ ] After restoring a backup, set the app icon to match the restored setting

- [ ] A workout timer that was never stopped keeps counting for weeks (seen at 389 hours). Offer to discard an old draft.

## 4. Check on a device

Checked on the emulator at the end of this pass: all 359 tests pass, and debug and release both build. An old install with 45
days of data upgraded with every day and the streak kept, the dashboard drew in all three modes, and the release build
opened over an existing install without crashing.

Not looked at yet:

- [ ] Light mode, the new onboarding, weight history, day detail, week calendar, planning screens
- [ ] Widgets, switching the app icon, supersets, the rest timer notification
- [ ] Importing from other apps, and the daily backup (Settings, Privacy & Data)
- [ ] Gemini with a real key, and the camera for barcodes and labels

## 5. Before a release

- [ ] Update `docs/FEATURE_PARITY.md`, `docs/DECISIONS.md`, `docs/RESUME.md` and the feature docs, and raise the version
- [ ] Play Console: Health Connect now asks for three more read permissions, so check the health declaration
- [ ] On a real phone, install the release build over the version people have now, and check that the home screen icon and widgets survive

## Things people will notice

- Calorie budgets change. Exercise was counted twice outside athlete mode. Rest days are now lower and each workout adds what
  it burns. Finished days keep their old targets, and a one-time dashboard note explains it.
- Each mode remembers its own pace and typed budget.
- Anyone who never changed the theme gets the new dark space look, and the launcher icon is new.
