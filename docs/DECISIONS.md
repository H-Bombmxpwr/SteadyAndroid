# Decisions

D-1 **Two modules** (`:domain` pure Kotlin, `:app` Android) instead of the guide's ~25 modules. Same dependency
boundaries (engines have no Android/DB/network imports), far less build complexity. No DI framework: a small
`AppContainer`.

D-2 **Aggregate graph + diffed writes.** Domain models mirror the SwiftData graph so algorithms translate
line-for-line. `SteadyRepository.mutate` copies the graph, applies a block, and writes only changed rows (data-class
equality per table) in one Room transaction. Every entry point (screens, widgets, notification actions, imports)
uses it. Optional op ids make duplicate deliveries no-ops (`processed_op` table).

D-3 **Time contract.** `TimeContext(clock, zone, firstDayOfWeek)` replaces `Date()`/`Calendar.current`. Journal days
are `LocalDate`, events `Instant`. Swift weekday (Sun=1) helpers; `swiftRounded()` = `.toNearestOrAwayFromZero`.

D-4 **Week start** follows the device locale (`WeekFields.of(Locale)`), like iOS `Calendar.current`; schedule
"rest of week" tested for both Sunday- and Monday-first.

D-5 **Source behaviour kept even where questionable:** calorie override semantics (athlete override replaces
total, macros stay load-based; non-athlete override is the base before training add-back); fat floor can raise
athlete calories; `CycleEngine` phase ranges translated as an ordered `when` (the Swift `switch` would trap on a
degenerate range — the Kotlin version can't).

D-6 **salt loss** lived in UserDefaults and was read inside `Plan.sweatProfile()`; Android injects it into the
in-memory `Plan.saltLoss` from DataStore so the engine stays pure.

D-7 **FoodJSON dates** stay seconds-since-1970 (source `FoodJSON`), distinct from the iOS backup's 2001 epoch.

D-8 **Deep links** use `steady://` (paths identical to the source `seventyfive://` hosts).

D-9 **Backup policy (intentional difference from iOS):** Android cloud backup and device transfer exclude
everything (`data_extraction_rules.xml`, `backup_rules.xml`). Users move data with the explicit Settings → Backup
export (optional AES-GCM password). Cycle log excluded unless opted in with authentication; photos only when
chosen with authentication.

D-10 **PIN** uses random salt + PBKDF2-HMAC-SHA256 (210k iterations) with persistent throttling — stronger than the
source's single fast hash. No recovery; device-credential unlock can reset it.

D-11 **AI key:** never bundled (owner confirmed 2026-11-29: no developer key in the APK; each user follows the in-app setup — onboarding step, dashboard card until set or dismissed, Add Food, Settings). User's own Gemini key encrypted with an Android Keystore AES-GCM key; optional
owner proxy URL (`-Psteady.aiProxyUrl=…`, BuildConfig) for server-mediated AI. "Looked up" badge only when the
response actually carries grounding chunks. Recipe-link, describe, photo, estimate, review and suggestion prompts are verbatim from the source,
except that the recipe-link one also asks for each amount the way the recipe gives it, so cups can stay cups.


D-12 **Photos** are stored in `noBackupFilesDir/photos` (app-sandboxed, never MediaStore). They are gated, not
separately encrypted with a PIN-wrapped key; the UI says so (spec §9.2 allows a disclosed gate).

D-13 **Live Activity → opt-in ordinary notification** (`OngoingStatus`), not a foreground service. Lock-screen text is
redacted (`VISIBILITY_PRIVATE` + generic public version).

D-14 **Weather**: Open-Meteo free tier (non-commercial) with coordinates rounded to 2 decimals; manual conditions
always win. Commercial release needs a plan decision (OWNER_SETUP).

D-15 **Widgets never show the weight value** (WEIGHT metric renders streak) so hide-weight can't leak.

D-16 **Toolchain:** AGP 9.5.3 (built-in Kotlin), Kotlin 2.4.21, KSP 2.3.14, Gradle 9.9.3, JDK 21, compileSdk 37.2
(Compose 1.13 requires ≥37.1), targetSdk 37, minSdk 28. All installed via Homebrew per owner request.

D-17 **Source docs vs code:** five tabs and Photos-under-Calendar per `MainTabView`; six daily goals incl.
supplements; README's "shared key bundled" is not replicated (spec forbids extracting keys).
