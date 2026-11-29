package com.hunter.steady.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hunter.steady.DeepLinks
import com.hunter.steady.data.LoadState
import com.hunter.steady.domain.AppMode
import com.hunter.steady.domain.ClockText
import com.hunter.steady.domain.SteadyGraph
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
    CompositionLocalProvider(LocalActivity provides activity) {
        SteadyTheme(ThemePalette.from(settings.palette), settings.appearance) {
            Surface(Modifier.fillMaxSize().imePadding(), color = LocalSteady.current.background) {
                when (val s = state) {
                    LoadState.Loading -> Splash()
                    is LoadState.Failed -> Recovery(s.message) { vm.launch { vm.repo.load() } }
                    is LoadState.Ready -> if (!s.graph.isOnboarded) OnboardingScreen(vm) else MainTabs(vm, s.graph)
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

enum class Tab(val label: String, val icon: ImageVector) {
    DASHBOARD("Dashboard", Icons.Default.Home), DAY_PLAN("Day Plan", Icons.Default.Assignment),
    STATS("Stats", Icons.Default.ShowChart), CALENDAR("Calendar", Icons.Default.CalendarMonth),
    WORKOUTS("Workouts", Icons.Default.FitnessCenter)
}

/** Overlay destinations reachable from several tabs (sheets in the source). */
sealed class Overlay {
    data class AddFood(val date: java.time.LocalDate, val meal: com.hunter.steady.domain.Meal? = null) : Overlay()
    data class Day(val date: java.time.LocalDate) : Overlay()
    data class LogWorkout(val date: java.time.LocalDate, val editId: String? = null) : Overlay()
    object Settings : Overlay()
    object Photos : Overlay()
    object Friends : Overlay()
    object Cycle : Overlay()
    object Planning : Overlay()
}

@Composable
fun MainTabs(vm: AppViewModel, g: SteadyGraph) {
    var tab by rememberSaveable { mutableStateOf(Tab.DASHBOARD) }
    var overlay by remember { mutableStateOf<Overlay?>(null) }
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
    LaunchedEffect(link) {
        when (link) {
            "log-food" -> overlay = Overlay.AddFood(vm.today)
            "log-workout" -> overlay = Overlay.LogWorkout(vm.today)
            "today" -> overlay = Overlay.Day(vm.today)
            "day-plan" -> tab = Tab.DAY_PLAN
            "calendar" -> tab = Tab.CALENDAR
            "groceries", "planning" -> overlay = Overlay.Planning
            "photos" -> { tab = Tab.CALENDAR; overlay = Overlay.Photos } // still behind the photo lock
        }
        if (link != null) DeepLinks.pending.value = null
    }
    val open: (Overlay) -> Unit = { overlay = it }
    val current = overlay
    if (current != null) {
        androidx.activity.compose.BackHandler { overlay = null }
        val close = { overlay = null }
        when (current) {
            is Overlay.AddFood -> AddFoodScreen(vm, g, current.date, current.meal, close)
            is Overlay.Day -> DayDetailScreen(vm, g, current.date, open, close)
            is Overlay.LogWorkout -> LogWorkoutScreen(vm, g, current.date, current.editId, close)
            Overlay.Settings -> SettingsScreen(vm, g, open, close)
            Overlay.Photos -> PhotosScreen(vm, g, close)
            Overlay.Friends -> FriendsScreen(vm, g, close)
            Overlay.Cycle -> CycleScreen(vm, g, close)
            Overlay.Planning -> PlanningScreen(vm, g, close)
        }
        return
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(selected = t == tab, onClick = { tab = t }, icon = { Icon(t.icon, null) }, label = { Text(t.label, maxLines = 1) })
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                Tab.DASHBOARD -> when (g.profile!!.mode) {
                    AppMode.WEIGHT_LOSS -> DashboardScreen(vm, g, open)
                    AppMode.ATHLETE -> AthleteDashboardScreen(vm, g, open)
                    AppMode.GENERAL_HEALTH -> GeneralHealthDashboardScreen(vm, g, open)
                }
                Tab.DAY_PLAN -> DayPlanScreen(vm, g, open)
                Tab.STATS -> StatsScreen(vm, g)
                Tab.CALENDAR -> CalendarScreen(vm, g, open)
                Tab.WORKOUTS -> WorkoutsScreen(vm, g, open)
            }
        }
    }
}
