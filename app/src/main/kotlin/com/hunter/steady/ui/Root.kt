package com.hunter.steady.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import kotlinx.coroutines.launch
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hunter.steady.DeepLinks
import com.hunter.steady.data.LoadState
import com.hunter.steady.domain.*
import com.hunter.steady.ui.components.*
import com.hunter.steady.ui.theme.SteadyIcons
import com.hunter.steady.ui.screens.*
import com.hunter.steady.ui.theme.SteadyTheme
import com.hunter.steady.ui.theme.ThemePalette
import com.hunter.steady.ui.theme.LocalSteady

val LocalActivity = staticCompositionLocalOf<FragmentActivity> { error("no activity") }

@Composable
fun SteadyRoot(activity: FragmentActivity) {
    val vm: AppViewModel = viewModel()
    val settings by vm.settings.collectAsState()
    val state by vm.state.collectAsState()
    ClockText.use24Hour = settings.use24Hour
    val units = settings.unitSettings ?: UnitSettings.US
    Units.use = units
    CompositionLocalProvider(LocalActivity provides activity) {
        SteadyTheme(ThemePalette.from(settings.palette), settings.appearance) {
            Surface(Modifier.fillMaxSize().imePadding(), color = LocalSteady.current.background) {
                when (val s = state) {
                    LoadState.Loading -> Splash()
                    is LoadState.Failed -> Recovery(s.message) { vm.launch { vm.repo.load() } }
                    is LoadState.Ready -> if (!s.graph.isOnboarded) key(units) { OnboardingScreen(vm) } else MainTabs(vm, s.graph, units)
                }
            }
        }
    }
}

@Composable private fun Splash() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Steady", fontSize = 40.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(16.dp)); CircularProgressIndicator()
        }
    }
}

@Composable private fun Recovery(message: String, retry: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
        Text("Your data couldn't be opened", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp)); Text(message)
        Spacer(Modifier.height(16.dp)); Button(onClick = retry) { Text("Try again") }
    }
}

enum class Tab(val label: String, val icon: String) {
    DASHBOARD("Dashboard", "home"), DAY_PLAN("Day Plan", "plan"), STATS("Stats", "stats"), CALENDAR("Calendar", "calendar"), WORKOUTS("Workouts", "lifting")
}

/** Overlay destinations reachable from several tabs (sheets in the source). */
sealed class Overlay {
    data class AddFood(val date: java.time.LocalDate, val meal: com.hunter.steady.domain.Meal? = null) : Overlay()
    data class Day(val date: java.time.LocalDate) : Overlay()
    /** [named] opens a new log on that built workout. */
    data class LogWorkout(val date: java.time.LocalDate, val editId: String? = null, val named: String? = null) : Overlay()
    /** [page] opens straight onto one page. */
    data class Settings(val page: SettingsPageId? = null) : Overlay()
    object Badges : Overlay()
    data class DayPlan(val date: java.time.LocalDate) : Overlay()
    /** Put a session on a day. */
    data class AddSession(val date: java.time.LocalDate) : Overlay()
    object SweatTest : Overlay()
    object Photos : Overlay()
    object WeightHistory : Overlay()
    /** [link] is what was tapped: "chat/p:…", "train". [n] tells two taps apart. */
    data class Friends(val link: String? = null, val n: Long = 0) : Overlay()
    object Cycle : Overlay()
    data class Planning(val tab: PlanningTab = PlanningTab.PLAN) : Overlay()
}

/**
 * Every amount on screen is worded by `Units`, so a change of [units] draws each screen again. All but Settings, where
 * it's changed: that stays open where it was.
 */
@Composable
fun MainTabs(vm: AppViewModel, g: SteadyGraph, units: UnitSettings) {
    val pager = rememberPagerState { Tab.entries.size }
    val scope = rememberCoroutineScope()
    val tab = Tab.entries[pager.currentPage]
    fun go(t: Tab) { scope.launch { if (kotlin.math.abs(t.ordinal - pager.currentPage) == 1) pager.animateScrollToPage(t.ordinal) else pager.scrollToPage(t.ordinal) } }
    // Overlays stack: closing one returns to whatever opened it (Add food → that day's detail, not the dashboard).
    val overlays = remember { mutableStateListOf<Overlay>() }
    // Tabs keep their rememberSaveable state (e.g. Day Plan's selected date) while an overlay covers them.
    val tabStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val link by DeepLinks.pending.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.messages.flow.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(Unit) {
        // One-time source cleanup + rest-day preset (RootRouterView.task).
        val s = vm.settings.value
        vm.mutate { graph ->
            val p = graph.plan ?: return@mutate
            if (!s.placeholderCleanupDone) p.removeSetupPlaceholderWorkouts()
            p.ensureRestDayPreset(vm.tc.now()); p.ensureMealSchedule()
        }
        if (!s.placeholderCleanupDone) vm.updateSettings { it.copy(placeholderCleanupDone = true) }
    }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) {
        // Android killed the app mid-workout: reopen Log workout with everything entered so far.
        if (overlays.isEmpty() && link == null) com.hunter.steady.data.WorkoutDrafts.load(ctx)?.let { d ->
            runCatching { d.localDate }.getOrNull()?.let { overlays.add(Overlay.LogWorkout(it, d.editId)) }
        }
    }
    LaunchedEffect(link) {
        val to = link; if (to != null && to.startsWith("friends")) overlays.reset(Overlay.Friends(to.removePrefix("friends").removePrefix("/").ifEmpty { null }, System.nanoTime()))
        when (to) {
            "log-food" -> overlays.reset(Overlay.AddFood(vm.today))
            "log-workout" -> overlays.reset(Overlay.LogWorkout(vm.today))
            "today" -> overlays.reset(Overlay.Day(vm.today))
            "day-plan" -> { overlays.clear(); go(Tab.DAY_PLAN) }
            "calendar" -> { overlays.clear(); go(Tab.CALENDAR) }
            "groceries" -> overlays.reset(Overlay.Planning(PlanningTab.GROCERIES))
            "planning" -> overlays.reset(Overlay.Planning())
            "photos" -> { go(Tab.CALENDAR); overlays.reset(Overlay.Photos) } // still behind the photo lock
        }
        if (link != null) DeepLinks.pending.value = null
    }
    val open: (Overlay) -> Unit = { overlays.add(it) }
    val current = overlays.lastOrNull()
    val settings by vm.settings.collectAsState()
    vm.targets(g, vm.today)?.let { SkyGoalWatcher(g.plan!!.dayLog(vm.today), g.plan!!, it, vm.tc) }
    LaunchedEffect(Unit) { vm.syncOnOpen() }
    val onDashboard = current == null && tab == Tab.DASHBOARD
    Box(Modifier.fillMaxSize()) {
    SkyBackdrop(if (onDashboard) 216.dp else 176.dp, StarMovement.from(settings.starMovement), visitors = onDashboard)
    if (current != null) {
        // Each stacked overlay keeps its saveable state (e.g. which day Day detail is swiped to) while another covers it.
        val overlayKey = "overlay-${overlays.size}-$current"
        fun pop() { overlays.removeLastOrNull(); tabStates.removeState(overlayKey) }
        androidx.activity.compose.BackHandler { pop() }
        val close: () -> Unit = { pop() }
        tabStates.SaveableStateProvider(overlayKey) { key(if (current is Overlay.Settings) Unit else units) { when (current) {
            is Overlay.AddFood -> AddFoodScreen(vm, g, current.date, current.meal, close)
            is Overlay.Day -> DayDetailScreen(vm, g, current.date, open, close)
            is Overlay.LogWorkout -> LogWorkoutScreen(vm, g, current.date, current.editId, close, current.named)
            is Overlay.Settings -> SettingsScreen(vm, g, open, close, current.page)
            Overlay.Photos -> PhotosScreen(vm, g, close)
            Overlay.WeightHistory -> WeightHistoryScreen(vm, g, close)
            is Overlay.Friends -> FriendsScreen(vm, g, close, current.link)
            Overlay.Cycle -> CycleScreen(vm, g, close)
            is Overlay.Planning -> PlanningScreen(vm, g, close, current.tab)
            Overlay.Badges -> BadgesScreen(vm, g, close)
            is Overlay.DayPlan -> DayPlanScreen(vm, g, open, current.date, close)
            is Overlay.AddSession -> AddSessionScreen(vm, g, current.date, close)
            Overlay.SweatTest -> SweatTestScreen(vm, g, close)
        } } }
        Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding()) { UndoBar(vm); SnackbarHost(snackbar) }
        FriendBannerHost(vm, Modifier.align(Alignment.TopCenter)) { overlays.reset(Overlay.Friends(it, System.nanoTime())) }
        return@Box
    }
    // Back from any other tab returns to the Dashboard first; back from the Dashboard leaves the app.
    androidx.activity.compose.BackHandler(enabled = tab != Tab.DASHBOARD) { go(Tab.DASHBOARD) }
    val look = LocalSteady.current
    SkyScaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            Column {
                UndoBar(vm)
                HorizontalDivider(color = look.hairline)
                NavigationBar(containerColor = look.background, tonalElevation = 0.dp) {
                    Tab.entries.forEach { t ->
                        val on = t == tab
                        NavigationBarItem(selected = on, onClick = { go(t) },
                            icon = { Icon(SteadyIcons.twoTone(t.icon, if (on) look.primary else look.textDim, if (on) look.accent else look.textDim), null, tint = androidx.compose.ui.graphics.Color.Unspecified) },
                            label = { Text(t.label, maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall) },
                            colors = NavigationBarItemDefaults.colors(indicatorColor = look.accent.copy(alpha = 0.16f), selectedTextColor = look.primary, unselectedTextColor = look.textDim))
                    }
                }
            }
        },
    ) { pad ->
        // Swipe sideways between tabs; each keeps its place.
        HorizontalPager(pager, Modifier.padding(pad).fillMaxSize(), key = { Tab.entries[it].name }) { i ->
            val t = Tab.entries[i]
            tabStates.SaveableStateProvider(t.name) { key(units) { when (t) {
                Tab.DASHBOARD -> DashboardScreen(vm, g, open)
                Tab.DAY_PLAN -> DayPlanScreen(vm, g, open)
                Tab.STATS -> StatsScreen(vm, g, open)
                Tab.CALENDAR -> CalendarScreen(vm, g, open)
                Tab.WORKOUTS -> WorkoutsScreen(vm, g, open)
            } } }
        }
    }
    key(units) { BadgeWatch(vm, g) }
    FriendBannerHost(vm, Modifier.align(Alignment.TopCenter)) { overlays.reset(Overlay.Friends(it, System.nanoTime())) }
    }
}

private fun androidx.compose.runtime.snapshots.SnapshotStateList<Overlay>.reset(o: Overlay) { clear(); add(o) }
