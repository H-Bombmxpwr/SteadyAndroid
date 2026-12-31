package com.hunter.steady.ui.screens

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.hunter.steady.domain.*
import com.hunter.steady.ui.AppViewModel
import com.hunter.steady.ui.Overlay
import com.hunter.steady.ui.components.*
import com.hunter.steady.ui.theme.LocalSteady
import com.hunter.steady.ui.theme.SteadyIcons
import com.hunter.steady.ui.theme.Tints
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable

/** Badges already seen, so each is celebrated once and a streak badge outlives the streak. */
@Serializable
data class BadgeBook(val earned: Set<String> = emptySet(), val started: Boolean = false) {
    companion object {
        fun read(s: String) = runCatching { FoodJSON.json.decodeFromString(serializer(), s) }.getOrDefault(BadgeBook())
        fun write(b: BadgeBook) = FoodJSON.json.encodeToString(serializer(), b)
    }
}

@Composable
fun badges(vm: AppViewModel, g: SteadyGraph): List<Milestone> {
    val s by vm.settings.collectAsState()
    return remember(g, s.badges, s.units) { vm.book(g)?.let { Milestone.all(Milestone.counts(g, it, vm.tc), BadgeBook.read(s.badges).earned) }.orEmpty() }
}

fun badgeLook(m: Milestone): Pair<String, Color> = when (m.family) {
    "streak" -> "flame" to Tints.food; "tracked" -> "calendar" to Tints.sleep; "workouts" -> "run" to Tints.workout; "miles", "km" -> "ride" to Tints.workout
    "lifted", "liftedkg" -> "lifting" to Tints.workout; "records" -> "trophy" to Tints.warn; "perfect" -> "target" to Tints.food; "protein" -> "fuel" to Tints.supplement
    "water" -> "water" to Tints.water; "photos" -> "camera" to Tints.photo; "foods" -> "food" to Tints.food; "recipes" -> "recipe" to Tints.photo
    "cooked" -> "pan" to Tints.warn; "planned" -> "cart" to Tints.sleep; else -> "weight" to Tints.weight
}

@Composable
fun Medal(m: Milestone, modifier: Modifier = Modifier) {
    val (icon, tint) = badgeLook(m); val s = LocalSteady.current
    Column(modifier.width(84.dp).semantics(mergeDescendants = true) { contentDescription = "${m.label}, ${if (m.earned) "earned" else m.soFar}" }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.size(48.dp).drawBehind {
            if (m.earned) drawCircle(Brush.linearGradient(listOf(lerp(tint, Color.White, .3f), tint)))
            else {
                val st = Stroke(3.dp.toPx(), cap = StrokeCap.Round); val inset = Offset(st.width / 2, st.width / 2); val sz = Size(size.width - st.width, size.height - st.width)
                drawArc(s.surface2, 0f, 360f, false, inset, sz, style = st)
                if (m.progress > 0) drawArc(tint, -90f, (360 * m.progress).toFloat(), false, inset, sz, style = st)
            }
        }, contentAlignment = Alignment.Center) { Icon(SteadyIcons.get(icon), null, Modifier.size(22.dp), tint = if (m.earned) Color.Black.copy(alpha = .75f) else s.textDim) }
        Text(m.label, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, maxLines = 2, minLines = 2, color = if (m.earned) s.primary else s.textDim)
        if (!m.earned) Text(m.soFar, style = MaterialTheme.typography.labelSmall, color = s.textDim, maxLines = 1)
    }
}

@Composable
fun MilestonesCard(vm: AppViewModel, g: SteadyGraph, open: (Overlay) -> Unit) {
    val all = badges(vm, g); if (all.isEmpty()) return
    SteadyCard(tint = Tints.warn, onClick = { open(Overlay.Badges) }) {
        SectionHeader("Milestones", Icons.Default.EmojiEvents, Tints.warn, opens = true)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { Milestone.highlights(all).forEach { Medal(it) } }
        Dim("See all ${all.size}, ${all.count { it.earned }} earned")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BadgesScreen(vm: AppViewModel, g: SteadyGraph, close: () -> Unit) {
    val all = badges(vm, g)
    SkyScaffold(topBar = { BackTopBar("Milestones", close) }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Milestone.Group.entries.forEach { group ->
                val mine = all.filter { it.group == group }
                if (mine.isNotEmpty()) item(group.name) { SteadyCard {
                    SectionHeader(group.label, trailing = { Dim("${mine.count { it.earned }} of ${mine.size}") })
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(14.dp)) { mine.forEach { Medal(it) } }
                } }
            }
        }
    }
}

/** Says so, once, when a new badge comes in. The first look at an existing log is quiet: those were earned long ago. */
@Composable
fun BadgeWatch(vm: AppViewModel, g: SteadyGraph, modifier: Modifier = Modifier) {
    val s by vm.settings.collectAsState(); val all = badges(vm, g)
    var showing by remember { mutableStateOf<Milestone?>(null) }; val fall = remember { Animatable(1f) }
    LaunchedEffect(all) {
        if (all.isEmpty()) return@LaunchedEffect
        // Settings may still be loading right after launch.
        val book = BadgeBook.read(vm.settingsStore.current().badges); val now = all.filter { it.earned }.map { it.id }.toSet(); val fresh = now - book.earned
        if (fresh.isEmpty() && book.started) return@LaunchedEffect
        vm.updateSettings { it.copy(badges = BadgeBook.write(BadgeBook(BadgeBook.read(it.badges).earned + now, true))) }
        if (book.started) { showing = all.last { it.id in fresh }; vm.social.earned(all.filter { it.id in fresh && Shareable.ok(it) }.map { it.id }, vm.today) }
    }
    LaunchedEffect(showing) { if (showing != null) { fall.snapTo(0f); fall.animateTo(1f, tween(2100, easing = LinearEasing)); delay(1200); showing = null } }
    val m = showing ?: return; val (icon, tint) = badgeLook(m); val look = LocalSteady.current
    val still = android.provider.Settings.Global.getFloat(androidx.compose.ui.platform.LocalContext.current.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    Box(modifier.fillMaxSize()) {
        if (!still) Canvas(Modifier.fillMaxSize()) {
            val colors = listOf(Tints.food, Tints.workout, Tints.water, Tints.photo, Tints.warn, Tints.sleep); val t = fall.value; if (t >= 1f) return@Canvas
            for (i in 0 until 42) {
                val r = kotlin.random.Random(i); val x = size.width * (r.nextFloat() + (r.nextFloat() - .5f) * .3f * t); val y = size.height * (t * (0.7f + r.nextFloat() * .7f)) - 20.dp.toPx() * r.nextFloat()
                rotate(720 * t * (r.nextFloat() - .5f) + r.nextFloat() * 360, Offset(x, y)) { drawRect(colors[i % colors.size].copy(alpha = (1 - t * t)), Offset(x, y), Size(7.dp.toPx(), 4.dp.toPx())) }
            }
        }
        Row(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 8.dp).clip(CircleShape).background(look.surface2).padding(horizontal = 18.dp, vertical = 12.dp).semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.CenterVertically) {
            Icon(SteadyIcons.get(icon), null, Modifier.size(20.dp), tint = tint); Spacer(Modifier.width(10.dp)); Text(m.label, fontWeight = FontWeight.SemiBold)
        }
    }
}
