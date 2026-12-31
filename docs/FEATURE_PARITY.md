# Feature parity matrix

Status key: **V** implemented & verified (tests and/or emulator run) · **I** implemented, device verification
pending · **P** partial (what's missing is stated) · **N** not yet implemented · **S** external setup blocked ·
**D** genuine platform difference.

Emulator = Android 16 (API 36) arm64 AVD, debug and R8-minified release builds, 2026-11-29.

## Core

| Source | Android | Tests / evidence | Status |
|---|---|---|---|
| Persistence.swift (26 models) | data/db/Entities.kt, SteadyDatabase.kt, GraphMapper.kt, SteadyRepository.kt | GraphMapperTest (all 26 tables round-trip); emulator: data survives force-stop | V |
| Profile/AppMode/Plan/DayLog/models | domain/Models.kt, Plan.kt, PlanningModels.kt | ported tests | V |
| CalorieEngine | domain/CalorieEngine.kt | DailyGoalTests, AppModeTests; emulator budget 2474 matches hand calc | V |
| AthleteEngine | domain/CalorieEngine.kt | AthleteEngineTests, AthleteProteinTests; emulator 1866/222/140/46 matches | V |
| FuelingEngine, Sweat, Weather | domain/Fueling.kt | FuelingEngineTests, SweatEngineTests, WeatherContextTests | V |
| PlannedWorkout/TrainingSession/ScheduleShift | domain/Plan.kt | DailyGoalTests (push/skip), MealPlanEngineTests (pairing) | V |
| MealPlanEngine | domain/MealPlanEngine.kt | all 67 source cases pass | V |
| EatingRhythm, Fasting | domain/IronAndRhythm.kt, Fueling.kt | EatingRhythmTests | V |
| IronCoach | domain/IronAndRhythm.kt | IronCoachTests (incl. never-supplement) | V |
| Cycle | domain/Fueling.kt | CycleEngineTests | V |
| Progression, ExerciseDatabase, WorkoutTemplates, LevelUp naming | domain/Workouts.kt | ProgressionTests (incl. 873 bundled exercises with photos) | V |
| ICSParser, TrainingPeaksSync | domain/TrainingPeaks.kt, platform/TrainingFeed.kt | ICSParserTests, TrainingPeaksSyncTests + double-import/manual-survives test | V (live feed: I) |
| InsightsEngine | domain/Insights.kt | — | I |
| WidgetLayout | domain/Workouts.kt | WidgetLayoutTests | V |
| FoodDatabase (Open Food Facts) | domain/FoodDatabase.kt, platform/OpenFoodFacts.kt | emulator: live search + ranking in release build | V |
| FoodPlanningStore, GroceryPlanner, TripOptimizer, PrepPlanner, CookSplit, Readiness, agenda | domain/FoodPlanning.kt | 22 ported FoodPlanningTests; emulator: recipe → plan → log → counts once | V |
| FoodPlanningAI, PlanningCandidates, PlanInstaller, PlanningProgress | — | 4 source tests not ported (allergy-AI, assembler, portion fit, progress) | N |
| RecipeDiscovery (RSS feeds) | Discover tab uses bundled RecipeCatalog.json only | — | P (no live feeds) |
| StoreFinder / Places | typed stores only | — | P (S for Places) |
| FoodBackup (planning section of iOS backup) | LegacyBackup reports it; not imported | — | P |
| BackupService v3 (iOS) | domain/LegacyBackup.kt + Settings → Backup | LegacyBackupTests (epoch, zone, ids, photos, versions) | V (codec) / I (UI) |
| Android backup | data/Backup.kt | — (round-trip covered via GraphMapperTest) | I |
| AIFoodEstimator: describe / photo / recipe link | platform/Gemini.kt, AddFood.kt | — (no key in this environment) | I (S: needs key) |
| AI: estimate single food, missing protein, meal ideas, day/week review, restaurant suggestions, price estimates | — | — | N |
| HealthKitService → Health Connect | platform/HealthConnect.kt, HealthImport (domain) | HealthImportTests (origin filter, dedupe, no overwrite, sleep merge) | I (device) |
| CalendarSync (EventKit → CalendarContract) | — | — | N |
| NotificationManager | platform/Reminders.kt | — | I |
| LiveActivityManager | OngoingStatus (opt-in notification) | — | D/I |
| AppShortcuts (Siri) | res/xml/shortcuts.xml + steady:// deep links | — | D/I |
| Widgets: Today / Protein / Grocery | widget/Widgets.kt (Glance) | — | I (grocery check-off from widget: N) |
| AppLock / PrivacyShield | platform/AppLock.kt, Private.kt (FLAG_SECURE) | — | I |
| SocialService / Friends | friends module (Client, Seal, Wire) + platform/Social.kt, through SteadyServer | SealTest, SocialTest, LiveTest | done |
| TimelapseService | platform/Photos.kt (Media3) | — | I |
| WeatherService | platform/Services.kt (manual + Open-Meteo) | — | I |
| PlaceLocator | — | — | N |

## Screens

| Source view | Android | Status |
|---|---|---|
| OnboardingView (13 steps, mode-dependent) | Onboarding.kt | V (WL + athlete walked on emulator) |
| DashboardView / AthleteDashboardView / GeneralHealthDashboardView | Dashboards.kt | V (WL, athlete) / I (GH) |
| FastingCard, MilestonesCard (in StreakCard), SleepCard | Dashboards.kt | I / P (sleep card needs HC sleep wiring to dashboard) |
| DayPlanView, DayShapeSheet | DayPlan.kt | V |
| DayDetailView, MealDetailView, WorkoutFormView | DayDetail.kt, Workouts.kt | I |
| FoodSearchView, BarcodeScannerView, DescribeMealView, RecipeImportView, NutritionViews | AddFood.kt, Barcode.kt, Stats.kt | V (search/custom) / I (scan, AI) |
| MealIdeasView | — | N |
| Planning: MealPlanningSheet (manual path), GroceryListView, PrepAgendaView, RecipeLibraryView | PlanningTabs.kt, Planning.kt | P (AI plan path N; aisles/price entry UI N) |
| StatsView, MonthlyWrapView | Stats.kt | P (Month in Review poster N) |
| CalendarScreen, Photos (gallery/detail/compare) | Calendar.kt, Private.kt | V (calendar) / I (photos) |
| CycleViews | Private.kt | I |
| PresetsView, WorkoutLibrary, ExerciseExtras, ExerciseHistory, PlannedWorkoutFormView, SweatTestView | Workouts.kt | V (tab renders) / I |
| SettingsView + sub-settings | Settings.kt, DataSettings.kt, HealthSettings.kt, Reminders.kt | I |
| FriendsViews | Friends.kt, FriendsChat.kt, FriendsTraining.kt, FriendsSettings.kt | done |

## Source tests

| Suite | Cases | Ported |
|---|---|---|
| DailyGoalTests | 17 | 16 + WidgetLayout (placeholder once-only flag lives in DataStore; rule tested) |
| EatingRhythmTests | 8 | 8 |
| EngineTests | 42 | 42 |
| FoodPlanningTests | 28 | 22 (6 need AI planner / progress / widget journal / FoodBackup) |
| MealPlanEngineTests (+Iron, AthleteProtein) | 67 | 67 |
| ProgressionTests | 14 | 14 |
| SocialTests | 9 | 19, plus 7 for the format and 5 against a real server |
| WorkoutScheduleTests | 9 | 9 |
| UI tests (21) | 21 | 0 as instrumented tests; key journeys exercised manually on emulator (see BUILD_STATUS) |
