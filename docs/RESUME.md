# RESUME — Steady for Android

Source: /Users/hunter/Swift/75 @ 53eab913d5756b650a652f2274e07daa2c8685b3 (clean). **Read-only** — never write
there; never read 75/Resources/Secrets.plist. Spec: /Users/hunter/Swift/STEADY_ANDROID_PORT_SPEC.txt.

## Environment (Homebrew only, per owner)
```
export JAVA_HOME=/opt/homebrew/opt/openjdk@21
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools
./gradlew :domain:test :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease
```
AVD `steady36` (API 36 arm64): `$ANDROID_HOME/emulator/emulator -avd steady36 -no-window -no-audio -gpu swiftshader_indirect`.
UI driving helper used during verification: scratchpad `ui.py` (uiautomator dump + adb input) — recreate if needed.

## State (2026-11-29)
- Shareable APK: `dist/Steady-1.0.0.apk` (signed, release, verified on emulator). Key: `keystore/` + `keystore.properties` (gitignored; owner must back up).
- 198 domain tests + 2 app tests green. Status per feature: docs/FEATURE_PARITY.md. Evidence: docs/BUILD_STATUS.md.

## 2026-11-29 update
- Owner decided: no bundled Gemini key. Guided key setup (ui/screens/KeySetup.kt) shown in onboarding, as a dashboard
  card, in Add Food's AI tabs, and in Settings. Verified: key string absent from the release APK.
- platform/Coach.kt ports the rest of AIFoodEstimator (single-food estimate, protein/100 g, day & week review with
  opt-in labs, meal suggestions home/restaurant with local exclusion filtering). Not yet surfaced in UI.

## Remaining work, in priority order
1. **AI UI + planner**: surface Coach (MealIdeasView, Summarize day/week, estimate/missing-protein in editors); port FoodPlanningAI.swift,
   PlanningCandidates.swift, PlanInstaller.swift, PlanningProgress.swift): single-food estimate & missing protein,
   MealIdeasView ("What should I eat?") with local exclusion filter, day/week review (opt-in lab numbers), restaurant
   suggestions (grounded only — never invent), AI multi-day plan draft → review → install, price estimates (labeled).
   Then port the 4 remaining FoodPlanningTests (allergy blocking, assembler cook counts, PortionFit, progress).
2. **FoodBackup** (75/Services/FoodPlanning/FoodBackup.swift): import the iOS backup's `food` section in
   domain/LegacyBackup.kt (idempotent by uid) + port testBackupRestoresPlanningWithoutDuplicates.
3. **Widget grocery check-off** with command journal + `processed_op` idempotency (ShoppingSnapshot/Command already
   in domain) + testWidgetCommandsAreAppliedOnceAndDropStaleItems.
4. **Friends**: backend/ (Firebase: firestore.rules deny-by-default, indexes, Functions in TypeScript for invite
   create/accept (hashed expiring tokens), revoke/block, rate-limited messages (30/friend/day), challenges with
   member-only metric docs and TTL, account deletion; emulator tests with 3 users) + Android client gated on
   google-services.json; port Social.swift + SocialTests (9).
5. **Calendar sync** (CalendarSync.swift → CalendarContract, owned recurring events, cleanup on unschedule).
6. Month in Review poster (MonthlyWrapView.swift) with local render + share; sleep card from Health Connect;
   RecipeDiscovery RSS feeds; StoreFinder/Places (configurable); aisle/price entry UI in Groceries.
7. Tests: Room migration/transaction instrumented tests, Compose UI tests mirroring 75UITests (five tabs, Day Plan
   destinations, photos from calendar, friends entry, planning subflows); lint.
8. Device verification list in BUILD_STATUS.md (camera, biometrics, HC, widgets, reminders).

## Notes / gotchas
- AGP 9 built-in Kotlin: don't apply `org.jetbrains.kotlin.android`. compileSdk must be ≥37.1 for Compose 1.13
  (`compileSdk { version = release(37) { minorApiLevel = 2 } }`).
- `SavedMeal.correctYield()` is the source `setServings` (renamed: JVM signature clash with the property setter).
- Planning writes must go through `FoodPlanningStore(graph, tc)` inside `vm.mutate {}` (see PlanningTabs.kt `vm.food`).
- Text labels with leading spaces (" Food") — UI automation should match by substring.
